package com.metrolist.shared.ui.equalizer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.shared.equalizer.DelayPreset
import com.metrolist.shared.equalizer.EightDDirection
import com.metrolist.shared.equalizer.ReverbPreset
import com.metrolist.shared.settings.Settings
import kotlin.math.roundToInt

@Composable
fun AudioEffectsSection(modifier: Modifier = Modifier) {
    val settings = Settings.shared

    var eightDEnabled by remember { mutableStateOf(settings.eightDAudioEnabled) }
    var eightDPeriod by remember { mutableFloatStateOf(settings.eightDAudioPeriodSeconds) }
    var eightDDirection by remember { mutableStateOf(settings.eightDAudioDirection) }

    var delayEnabled by remember { mutableStateOf(settings.delayEffectEnabled) }
    var delayTimeMs by remember { mutableIntStateOf(settings.delayTimeMs) }
    var delayFeedback by remember { mutableFloatStateOf(settings.delayFeedback) }
    var delayMix by remember { mutableFloatStateOf(settings.delayMix) }

    var reverbEnabled by remember { mutableStateOf(settings.reverbEnabled) }
    var reverbRt60 by remember { mutableFloatStateOf(settings.reverbRt60) }
    var reverbPredelay by remember { mutableFloatStateOf(settings.reverbPredelayMs) }
    var reverbDamping by remember { mutableFloatStateOf(settings.reverbDamping) }
    var reverbMix by remember { mutableFloatStateOf(settings.reverbMix) }

    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Spatial & Studio Effects",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        // 8D Audio Card
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("8D Audio", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Spatial 360° panning around your head",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = eightDEnabled,
                        onCheckedChange = {
                            eightDEnabled = it
                            settings.eightDAudioEnabled = it
                        },
                    )
                }
                AnimatedVisibility(visible = eightDEnabled) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = eightDDirection == EightDDirection.LEFT_TO_RIGHT.name,
                                onClick = {
                                    eightDDirection = EightDDirection.LEFT_TO_RIGHT.name
                                    settings.eightDAudioDirection = eightDDirection
                                },
                                label = { Text("Left → Right") },
                            )
                            FilterChip(
                                selected = eightDDirection == EightDDirection.RIGHT_TO_LEFT.name,
                                onClick = {
                                    eightDDirection = EightDDirection.RIGHT_TO_LEFT.name
                                    settings.eightDAudioDirection = eightDDirection
                                },
                                label = { Text("Right → Left") },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        EffectSliderRow(
                            label = "Rotation Period",
                            valueText = "${eightDPeriod.roundToInt()}s",
                            value = eightDPeriod,
                            range = 3f..30f,
                            onValueChange = {
                                eightDPeriod = it
                                settings.eightDAudioPeriodSeconds = it
                            },
                        )
                    }
                }
            }
        }

        // Reverb Card
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Reverb", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Room, Hall, Plate & Cathedral acoustics",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = reverbEnabled,
                        onCheckedChange = {
                            reverbEnabled = it
                            settings.reverbEnabled = it
                        },
                    )
                }
                AnimatedVisibility(visible = reverbEnabled) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ReverbPreset.entries.forEach { preset ->
                                val selected =
                                    kotlin.math.abs(reverbRt60 - preset.rt60Seconds) < 0.05f &&
                                        kotlin.math.abs(reverbMix - preset.mix) < 0.02f
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        reverbRt60 = preset.rt60Seconds
                                        reverbPredelay = preset.predelayMs
                                        reverbDamping = preset.damping
                                        reverbMix = preset.mix
                                        settings.reverbRt60 = preset.rt60Seconds
                                        settings.reverbPredelayMs = preset.predelayMs
                                        settings.reverbDamping = preset.damping
                                        settings.reverbMix = preset.mix
                                    },
                                    label = { Text(preset.displayName) },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        EffectSliderRow(
                            label = "Decay (RT60)",
                            valueText = "${((reverbRt60 * 10).roundToInt() / 10.0)}s",
                            value = reverbRt60,
                            range = 0.2f..5.0f,
                            onValueChange = {
                                reverbRt60 = it
                                settings.reverbRt60 = it
                            },
                        )
                        EffectSliderRow(
                            label = "Pre-delay",
                            valueText = "${reverbPredelay.roundToInt()} ms",
                            value = reverbPredelay,
                            range = 0f..100f,
                            onValueChange = {
                                reverbPredelay = it
                                settings.reverbPredelayMs = it
                            },
                        )
                        EffectSliderRow(
                            label = "Damping",
                            valueText = "${(reverbDamping * 100).roundToInt()}%",
                            value = reverbDamping,
                            range = 0.05f..0.95f,
                            onValueChange = {
                                reverbDamping = it
                                settings.reverbDamping = it
                            },
                        )
                        EffectSliderRow(
                            label = "Mix",
                            valueText = "${(reverbMix * 100).roundToInt()}%",
                            value = reverbMix,
                            range = 0f..1f,
                            onValueChange = {
                                reverbMix = it
                                settings.reverbMix = it
                            },
                        )
                    }
                }
            }
        }

        // Delay / Echo Card
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Delay / Echo", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Slapback, Quarter & Dub stereo echo",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = delayEnabled,
                        onCheckedChange = {
                            delayEnabled = it
                            settings.delayEffectEnabled = it
                        },
                    )
                }
                AnimatedVisibility(visible = delayEnabled) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DelayPreset.entries.forEach { preset ->
                                val selected =
                                    delayTimeMs == preset.timeMs &&
                                        kotlin.math.abs(delayMix - preset.mix) < 0.02f
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        delayTimeMs = preset.timeMs
                                        delayFeedback = preset.feedback
                                        delayMix = preset.mix
                                        settings.delayTimeMs = preset.timeMs
                                        settings.delayFeedback = preset.feedback
                                        settings.delayMix = preset.mix
                                    },
                                    label = { Text(preset.displayName) },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        EffectSliderRow(
                            label = "Time",
                            valueText = "$delayTimeMs ms",
                            value = delayTimeMs.toFloat(),
                            range = 40f..2000f,
                            onValueChange = {
                                val snapped = ((it / 10f).roundToInt() * 10).coerceIn(40, 2000)
                                delayTimeMs = snapped
                                settings.delayTimeMs = snapped
                            },
                        )
                        EffectSliderRow(
                            label = "Feedback",
                            valueText = "${(delayFeedback * 100).roundToInt()}%",
                            value = delayFeedback,
                            range = 0f..0.85f,
                            onValueChange = {
                                delayFeedback = it
                                settings.delayFeedback = it
                            },
                        )
                        EffectSliderRow(
                            label = "Mix",
                            valueText = "${(delayMix * 100).roundToInt()}%",
                            value = delayMix,
                            range = 0f..1f,
                            onValueChange = {
                                delayMix = it
                                settings.delayMix = it
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EffectSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
        )
    }
}
