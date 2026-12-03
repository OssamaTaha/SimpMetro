package com.metrolist.shared.ui.statistics

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.metrolist.shared.ui.screens.StatisticsItem
import com.metrolist.shared.ui.screens.StatisticsUiState
import kotlinx.coroutines.launch

@Composable
fun SimpWrappedBanner(
    onOpenWrapped: () -> Unit,
    onOpenReceipt: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            colors =
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.tertiaryContainer,
                                ),
                        ),
                    )
                    .padding(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "SimpMetro Wrapped & Receipt",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = "Explore your interactive listening story or generate a shareable music receipt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenWrapped,
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                    ) {
                        Text("Open Wrapped")
                    }
                    OutlinedButton(onClick = onOpenReceipt) {
                        Text("Listening Receipt")
                    }
                }
            }
        }
    }
}

@Composable
fun SimpWrappedDialog(
    state: StatisticsUiState,
    tasteProfile: MusicTasteProfile,
    onDismiss: () -> Unit,
) {
    val pageCount = 5
    val pagerState = rememberPagerState(pageCount = { pageCount })
    val scope = rememberCoroutineScope()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF0E1117),
            contentColor = Color.White,
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                // Story progress bar indicators
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    repeat(pageCount) { index ->
                        LinearProgressIndicator(
                            progress = { if (index <= pagerState.currentPage) 1f else 0f },
                            modifier = Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = Color(0xFF1DB954),
                            trackColor = Color.White.copy(alpha = 0.2f),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "SIMPMETRO WRAPPED",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1DB954),
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = Color.White)
                    }
                }

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { page ->
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .clickable {
                                    scope.launch {
                                        if (pagerState.currentPage < pageCount - 1) {
                                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                        } else {
                                            onDismiss()
                                        }
                                    }
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        when (page) {
                            0 -> WrappedOverviewSlide(state, tasteProfile)
                            1 -> WrappedListSlide("Your Top Tracks", state.tracks.take(5))
                            2 -> WrappedListSlide("Your Top Artists", state.artists.take(5))
                            3 -> WrappedListSlide("Your Top Albums", state.albums.take(5))
                            4 -> WrappedArchetypeSlide(state, tasteProfile)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        enabled = pagerState.currentPage > 0,
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                        },
                    ) {
                        Text("Previous", color = if (pagerState.currentPage > 0) Color.White else Color.Gray)
                    }
                    Text(
                        text = "${pagerState.currentPage + 1} / $pageCount",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                    TextButton(
                        onClick = {
                            scope.launch {
                                if (pagerState.currentPage < pageCount - 1) {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                } else {
                                    onDismiss()
                                }
                            }
                        },
                    ) {
                        Text(if (pagerState.currentPage < pageCount - 1) "Next" else "Done", color = Color(0xFF1DB954))
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedOverviewSlide(
    state: StatisticsUiState,
    profile: MusicTasteProfile,
) {
    val minutes = (state.totalTimeMs / 60_000L).coerceAtLeast(0L)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(16.dp),
    ) {
        Text(
            text = "You pressed play",
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White.copy(alpha = 0.8f),
        )
        Text(
            text = "${state.totalPlays} times",
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF1DB954),
            textAlign = TextAlign.Center,
        )
        Text(
            text = "That's $minutes minutes of pure music across ${state.artistCount} artists.",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            color = Color.White.copy(alpha = 0.9f),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Listener Vibe: ${profile.personalityTitle}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFFFB74D),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun WrappedListSlide(
    heading: String,
    items: List<StatisticsItem>,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = heading,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF1DB954),
        )
        if (items.isEmpty()) {
            Text("Not enough listening history yet.", color = Color.White.copy(alpha = 0.7f))
        } else {
            items.forEachIndexed { idx, item ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "#${idx + 1}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1DB954),
                            modifier = Modifier.width(42.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.subtitle?.let { sub ->
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedArchetypeSlide(
    state: StatisticsUiState,
    profile: MusicTasteProfile,
) {
    val peakHour = state.hourlyStats.maxByOrNull { it.value }?.key
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(16.dp),
    ) {
        Text(
            text = "Your Sound DNA",
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White.copy(alpha = 0.8f),
        )
        Text(
            text = profile.personalityTitle,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF1DB954),
            textAlign = TextAlign.Center,
        )
        if (peakHour != null) {
            Text(
                text = "Peak Listening Hour: ${peakHour.toString().padStart(2, '0')}:00",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.9f),
            )
        }
        Text(
            text = "Tracks: ${state.tracks.size} • Albums: ${state.albumCount} • Artists: ${state.artistCount}",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.75f),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun ListeningReceiptDialog(
    state: StatisticsUiState,
    tasteProfile: MusicTasteProfile,
    onDismiss: () -> Unit,
) {
    val minutes = (state.totalTimeMs / 60_000L).coerceAtLeast(0L)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFFF7F5EE),
        titleContentColor = Color(0xFF1B1B1B),
        textContentColor = Color(0xFF1B1B1B),
        title = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "SIMPMETRO RECEIPT",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = "ORDER #${state.totalPlays.toString().padStart(4, '0')}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HorizontalDivider(color = Color(0xFF1B1B1B))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("QTY  TRACK", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text("PLAYS", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = Color(0xFF1B1B1B))
                val topTracks = state.tracks.take(8)
                if (topTracks.isEmpty()) {
                    Text("No listening items yet.", fontFamily = FontFamily.Monospace)
                } else {
                    topTracks.forEachIndexed { index, track ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${(index + 1).toString().padStart(2, '0')}   ${track.title}",
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                            )
                            Text(
                                text = track.subtitle ?: "-",
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                            )
                        }
                    }
                }
                HorizontalDivider(color = Color(0xFF1B1B1B))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TOTAL PLAYS", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text("${state.totalPlays}", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TOTAL MINUTES", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text("$minutes min", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("VIBE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text(tasteProfile.personalityTitle, fontFamily = FontFamily.Monospace)
                }
                HorizontalDivider(color = Color(0xFF1B1B1B))
                Text(
                    text = "THANK YOU FOR LISTENING!",
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = Color(0xFF1B1B1B), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
        },
    )
}
