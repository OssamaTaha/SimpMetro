package com.metrolist.shared.equalizer

import com.metrolist.shared.settings.Settings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

enum class EightDDirection {
    LEFT_TO_RIGHT,
    RIGHT_TO_LEFT,
}

enum class ReverbPreset(
    val displayName: String,
    val rt60Seconds: Float,
    val predelayMs: Float,
    val damping: Float,
    val mix: Float,
) {
    ROOM("Room", 0.6f, 12f, 0.45f, 0.22f),
    HALL("Hall", 1.8f, 28f, 0.35f, 0.32f),
    PLATE("Plate", 1.2f, 6f, 0.25f, 0.28f),
    CATHEDRAL("Cathedral", 3.4f, 45f, 0.30f, 0.42f),
}

enum class DelayPreset(
    val displayName: String,
    val timeMs: Int,
    val feedback: Float,
    val mix: Float,
) {
    SLAPBACK("Slapback", 95, 0.18f, 0.24f),
    QUARTER("Quarter", 380, 0.36f, 0.28f),
    DUB("Dub", 520, 0.58f, 0.35f),
}

/**
 * Lightweight KMP PCM-16 stereo DSP processor providing:
 * - 8D Audio spatial panning
 * - Stereo Delay / Echo with feedback & mix
 * - Schroeder Comb/Allpass Reverb with RT60, predelay, damping & mix
 */
class AudioEffectsDsp(
    private val sampleRate: Int,
    private val channelCount: Int,
) {
    private var eightDPhase = 0.0

    // Delay buffers (max 2000ms stereo)
    private val maxDelaySamples = (sampleRate * 2).coerceAtLeast(1)
    private var delayLeft = FloatArray(maxDelaySamples)
    private var delayRight = FloatArray(maxDelaySamples)
    private var delayWriteIdx = 0

    // Reverb predelay + 4 parallel comb filters + 2 series allpass filters per channel
    private val maxPredelaySamples = ((sampleRate * 0.12f).toInt()).coerceAtLeast(1)
    private var predelayL = FloatArray(maxPredelaySamples)
    private var predelayR = FloatArray(maxPredelaySamples)
    private var predelayIdx = 0

    private val combDelaysL = intArrayOf(1116, 1188, 1277, 1356).map { ((it * sampleRate) / 44100).coerceAtLeast(16) }
    private val combDelaysR = intArrayOf(1139, 1211, 1300, 1379).map { ((it * sampleRate) / 44100).coerceAtLeast(16) }
    private val combBufL = combDelaysL.map { FloatArray(it) }
    private val combBufR = combDelaysR.map { FloatArray(it) }
    private val combIdxL = IntArray(4)
    private val combIdxR = IntArray(4)
    private val combFilterL = FloatArray(4)
    private val combFilterR = FloatArray(4)
    private var cachedReverbRt60 = -1f
    private val combDecayL = FloatArray(4)
    private val combDecayR = FloatArray(4)

    private val allpassDelays = intArrayOf(556, 441).map { ((it * sampleRate) / 44100).coerceAtLeast(16) }
    private val allpassBufL = allpassDelays.map { FloatArray(it) }
    private val allpassBufR = allpassDelays.map { FloatArray(it) }
    private val allpassIdxL = IntArray(2)
    private val allpassIdxR = IntArray(2)

    fun reset() {
        eightDPhase = 0.0
        delayLeft.fill(0f)
        delayRight.fill(0f)
        delayWriteIdx = 0
        predelayL.fill(0f)
        predelayR.fill(0f)
        predelayIdx = 0
        combBufL.forEach { it.fill(0f) }
        combBufR.forEach { it.fill(0f) }
        combIdxL.fill(0)
        combIdxR.fill(0)
        combFilterL.fill(0f)
        combFilterR.fill(0f)
        allpassBufL.forEach { it.fill(0f) }
        allpassBufR.forEach { it.fill(0f) }
        allpassIdxL.fill(0)
        allpassIdxR.fill(0)
    }

    fun processPcm16(
        samples: ShortArray,
        sampleCount: Int,
        settings: Settings = Settings.shared,
    ) {
        if (channelCount < 2 || sampleCount <= 0) return

        val eightDEnabled = settings.eightDAudioEnabled
        val eightDPeriodSec = settings.eightDAudioPeriodSeconds.coerceIn(3f, 30f).toDouble()
        val eightDDir =
            if (settings.eightDAudioDirection == EightDDirection.RIGHT_TO_LEFT.name) -1.0 else 1.0

        val delayEnabled = settings.delayEffectEnabled
        val delayTimeSamples = ((settings.delayTimeMs.coerceIn(40, 2000) / 1000f) * sampleRate).toInt().coerceIn(1, maxDelaySamples - 1)
        val delayFeedback = settings.delayFeedback.coerceIn(0f, 0.85f)
        val delayMix = settings.delayMix.coerceIn(0f, 1f)

        val reverbEnabled = settings.reverbEnabled
        val reverbRt60 = settings.reverbRt60.coerceIn(0.2f, 5.0f)
        val reverbPredelaySamples =
            ((settings.reverbPredelayMs.coerceIn(0f, 100f) / 1000f) * sampleRate).toInt().coerceIn(
                1,
                maxPredelaySamples - 1,
            )
        val reverbDamping = settings.reverbDamping.coerceIn(0.05f, 0.95f)
        val reverbMix = settings.reverbMix.coerceIn(0f, 1f)

        if (!eightDEnabled && !delayEnabled && !reverbEnabled) return

        if (reverbEnabled && reverbMix > 0.001f && reverbRt60 != cachedReverbRt60) {
            cachedReverbRt60 = reverbRt60
            for (c in 0 until 4) {
                combDecayL[c] = 10.0.pow((-3.0 * combDelaysL[c]) / (reverbRt60 * sampleRate)).toFloat().coerceIn(0.1f, 0.96f)
                combDecayR[c] = 10.0.pow((-3.0 * combDelaysR[c]) / (reverbRt60 * sampleRate)).toFloat().coerceIn(0.1f, 0.96f)
            }
        }

        val phaseStep = (2.0 * PI) / (sampleRate * eightDPeriodSec) * eightDDir

        var i = 0
        while (i + 1 < sampleCount) {
            var left = samples[i] / 32768f
            var right = samples[i + 1] / 32768f

            if (eightDEnabled) {
                val pan = sin(eightDPhase).toFloat() // -1..+1
                val angle = ((pan + 1f) * 0.25f) * PI.toFloat()
                val lGain = cos(angle.toDouble()).toFloat() * 1.15f
                val rGain = sin(angle.toDouble()).toFloat() * 1.15f
                val mono = 0.5f * (left + right)
                left = 0.35f * left + 0.65f * mono * lGain
                right = 0.35f * right + 0.65f * mono * rGain
                eightDPhase += phaseStep
                if (eightDPhase > 2.0 * PI) eightDPhase -= 2.0 * PI
                if (eightDPhase < 0.0) eightDPhase += 2.0 * PI
            }

            if (delayEnabled && delayMix > 0.001f) {
                val readIdx = (delayWriteIdx - delayTimeSamples + maxDelaySamples) % maxDelaySamples
                val dL = delayLeft[readIdx]
                val dR = delayRight[readIdx]
                delayLeft[delayWriteIdx] = (left + dL * delayFeedback).coerceIn(-1.5f, 1.5f)
                delayRight[delayWriteIdx] = (right + dR * delayFeedback).coerceIn(-1.5f, 1.5f)
                delayWriteIdx = (delayWriteIdx + 1) % maxDelaySamples
                left = left * (1f - delayMix * 0.5f) + dL * delayMix
                right = right * (1f - delayMix * 0.5f) + dR * delayMix
            }

            if (reverbEnabled && reverbMix > 0.001f) {
                val preReadIdx = (predelayIdx - reverbPredelaySamples + maxPredelaySamples) % maxPredelaySamples
                val preL = predelayL[preReadIdx]
                val preR = predelayR[preReadIdx]
                predelayL[predelayIdx] = left
                predelayR[predelayIdx] = right
                predelayIdx = (predelayIdx + 1) % maxPredelaySamples

                var wetL = 0f
                var wetR = 0f
                for (c in 0 until 4) {
                    val bufL = combBufL[c]
                    val idxL = combIdxL[c]
                    val outL = bufL[idxL]
                    combFilterL[c] = outL * (1f - reverbDamping) + combFilterL[c] * reverbDamping
                    bufL[idxL] = (preL + combFilterL[c] * combDecayL[c]).coerceIn(-1.5f, 1.5f)
                    combIdxL[c] = (idxL + 1) % bufL.size
                    wetL += outL

                    val bufR = combBufR[c]
                    val idxR = combIdxR[c]
                    val outR = bufR[idxR]
                    combFilterR[c] = outR * (1f - reverbDamping) + combFilterR[c] * reverbDamping
                    bufR[idxR] = (preR + combFilterR[c] * combDecayR[c]).coerceIn(-1.5f, 1.5f)
                    combIdxR[c] = (idxR + 1) % bufR.size
                    wetR += outR
                }
                wetL *= 0.25f
                wetR *= 0.25f

                for (a in 0 until 2) {
                    val apL = allpassBufL[a]
                    val iL = allpassIdxL[a]
                    val bOutL = apL[iL]
                    val outL = -wetL + bOutL
                    apL[iL] = (wetL + bOutL * 0.5f).coerceIn(-1.5f, 1.5f)
                    allpassIdxL[a] = (iL + 1) % apL.size
                    wetL = outL

                    val apR = allpassBufR[a]
                    val iR = allpassIdxR[a]
                    val bOutR = apR[iR]
                    val outR = -wetR + bOutR
                    apR[iR] = (wetR + bOutR * 0.5f).coerceIn(-1.5f, 1.5f)
                    allpassIdxR[a] = (iR + 1) % apR.size
                    wetR = outR
                }

                left = left * (1f - reverbMix * 0.45f) + wetL * reverbMix
                right = right * (1f - reverbMix * 0.45f) + wetR * reverbMix
            }

            samples[i] = (left.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            samples[i + 1] = (right.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            i += channelCount
        }
    }
}
