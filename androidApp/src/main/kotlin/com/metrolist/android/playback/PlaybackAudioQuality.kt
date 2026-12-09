package com.metrolist.android.playback

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.shared.settings.Settings

internal fun playbackAudioQuality(): AudioQuality = Settings.shared.effectiveAudioQuality()

internal fun downloadAudioQuality(): AudioQuality =
    if (Settings.shared.dataSaverEnabled) {
        AudioQuality.LOW
    } else {
        runCatching { AudioQuality.valueOf(Settings.shared.audioQuality) }.getOrDefault(AudioQuality.AUTO)
    }
