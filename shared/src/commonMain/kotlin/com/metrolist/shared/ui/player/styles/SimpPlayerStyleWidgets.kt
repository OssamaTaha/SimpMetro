package com.metrolist.shared.ui.player.styles

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.PlayerType
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.icons.MetrolistIcons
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
    playedColor: Color = Color(0xFFFF5500),
    unplayedColor: Color = Color.White.copy(alpha = 0.45f),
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
                color = Color.Black.copy(alpha = 0.78f),
            ) {
                val displayMs = ((progress * durationMs).roundToInt()).toLong().coerceAtLeast(0L)
                Text(
                    text = "${formatDuration(displayMs)} / ${formatDuration(durationMs.coerceAtLeast(0L))}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/**
 * Spotify-style Lyrics Preview Card rendered below transport controls.
 */
@Composable
fun SpotifyLyricsPreviewCard(
    currentLyricLine: String?,
    accentColor: Color = Color(0xFF1DB954),
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onOpenLyrics,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = accentColor.copy(alpha = 0.22f),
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
                    color = Color.White,
                )
                Text(
                    text = "Expand",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.8f),
                )
            }
            Text(
                text = currentLyricLine?.takeIf { it.isNotBlank() } ?: "Tap to view synced lyrics for this track",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Quick inline Now Playing Style switcher pill (Apple Music / SoundCloud / Spotify / M3 Expressive).
 */
@Composable
fun QuickPlayerStyleBar(
    currentStyle: PlayerType,
    onSelectStyle: (PlayerType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val styles =
        listOf(
            PlayerType.APPLE_MUSIC to "Apple Music",
            PlayerType.SPOTIFY to "Spotify",
            PlayerType.SOUNDCLOUD to "SoundCloud",
            PlayerType.M3_EXPRESSIVE to "M3 Expressive",
        )
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        styles.forEach { (type, label) ->
            FilterChip(
                selected = currentStyle == type,
                onClick = { onSelectStyle(type) },
                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
            )
        }
    }
}

/**
 * Share Lyrics as Styled Image Card Preview Dialog (SimpMusic style).
 */
@Composable
fun ShareLyricsCardDialog(
    songTitle: String,
    artistName: String,
    lyricText: String,
    accentColor: Color,
    onShareText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var themeIdx by remember { mutableStateOf(0) }
    val cardBg =
        when (themeIdx) {
            0 -> accentColor.copy(alpha = 0.92f)
            1 -> Color(0xFF121212)
            else -> Color(0xFFF5F2EB)
        }
    val cardText = if (themeIdx == 2) Color(0xFF141414) else Color.White

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share Lyrics Card") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cardBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = lyricText,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = cardText,
                        )
                        Column {
                            Text(
                                text = songTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = cardText,
                            )
                            Text(
                                text = artistName,
                                style = MaterialTheme.typography.labelMedium,
                                color = cardText.copy(alpha = 0.78f),
                            )
                        }
                        Text(
                            text = "SimpMetro",
                            style = MaterialTheme.typography.labelSmall,
                            color = cardText.copy(alpha = 0.6f),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Song Color", "Dark", "Cream").forEachIndexed { idx, label ->
                        FilterChip(
                            selected = themeIdx == idx,
                            onClick = { themeIdx = idx },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onShareText("\"$lyricText\"\n— $songTitle · $artistName")
                    onDismiss()
                },
            ) {
                Text("Share")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
