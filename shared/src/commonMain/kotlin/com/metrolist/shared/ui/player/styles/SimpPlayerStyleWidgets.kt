package com.metrolist.shared.ui.player.styles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.utils.formatDuration
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * SoundCloud-style mirrored waveform seekbar modeled after SimpMusic's SoundCloudWaveform.
 */
@Composable
fun SoundCloudWaveformSeekbar(
    songId: String,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    playedColor: Color = MaterialTheme.colorScheme.primary,
    unplayedColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val barCount = 72
    val bars =
        remember(songId) {
            val seed = songId.hashCode()
            FloatArray(barCount) { idx ->
                val x = (idx + 1) * 0.43f + (seed and 0xFF) * 0.05f
                val wave = 0.35f + 0.55f * abs(sin(x) * kotlin.math.cos(x * 0.37f))
                wave.coerceIn(0.18f, 0.96f)
            }
        }
    var dragFraction by remember(songId) { mutableStateOf<Float?>(null) }
    val progress =
        dragFraction
            ?: if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .pointerInput(songId, durationMs) {
                        detectTapGestures { offset ->
                            if (size.width > 0 && durationMs > 0L) {
                                onSeek((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                    .pointerInput(songId, durationMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                if (size.width > 0) dragFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                if (size.width > 0) {
                                    dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                }
                            },
                            onDragEnd = {
                                dragFraction?.let { onSeek(it) }
                                dragFraction = null
                            },
                            onDragCancel = { dragFraction = null },
                        )
                    },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                val totalW = size.width
                val step = totalW / barCount
                val barW = (step * 0.62f).coerceAtLeast(2f)
                val baselineY = size.height * 0.68f
                val topMaxH = size.height * 0.64f
                val reflMaxH = size.height * 0.28f

                for (i in 0 until barCount) {
                    val frac = i.toFloat() / barCount.toFloat()
                    val isPlayed = frac <= progress
                    val amp = if (isPlaying) bars[i] else bars[i] * 0.45f
                    val topH = topMaxH * amp
                    val reflH = reflMaxH * amp
                    val x = i * step

                    drawRoundRect(
                        color = if (isPlayed) playedColor else unplayedColor,
                        topLeft = Offset(x, baselineY - topH),
                        size = Size(barW, topH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                    )
                    drawRoundRect(
                        color = (if (isPlayed) playedColor else unplayedColor).copy(alpha = 0.25f),
                        topLeft = Offset(x, baselineY + 2f),
                        size = Size(barW, reflH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                    )
                }
            }

            // Center / current time pill
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
            ) {
                val displayMs = ((progress * durationMs).roundToInt()).toLong().coerceAtLeast(0L)
                Text(
                    text = "${formatDuration(displayMs)} / ${formatDuration(durationMs.coerceAtLeast(0L))}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/**
 * M3-themed Lyrics Preview Card rendered below transport controls.
 */
@Composable
fun SpotifyLyricsPreviewCard(
    currentLyricLine: String?,
    accentColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onOpenLyrics,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = accentColor.copy(alpha = 0.82f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "LYRICS",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = contentColor,
                )
                Text(
                    text = "Expand",
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.8f),
                )
            }
            Text(
                text = currentLyricLine?.takeIf { it.isNotBlank() } ?: "Tap to view synced lyrics for this track",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
