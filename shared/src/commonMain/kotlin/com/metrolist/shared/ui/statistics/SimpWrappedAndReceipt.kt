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
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.metrolist.shared.ui.components.images.AsyncImage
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
    exportLabel: String = "Share",
    onExport: (suspend (ImageBitmap) -> Boolean)? = null,
) {
    val pageCount = 5
    val pagerState = rememberPagerState(pageCount = { pageCount })
    val scope = rememberCoroutineScope()
    val captureLayer = rememberGraphicsLayer()
    var sharing by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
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
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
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
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (onExport != null) {
                            TextButton(
                                enabled = !sharing,
                                onClick = {
                                    sharing = true
                                    scope.launch {
                                        runCatching {
                                            val bitmap = captureLayer.toImageBitmap()
                                            onExport(bitmap)
                                        }
                                        sharing = false
                                    }
                                },
                            ) {
                                Text(exportLabel)
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Close")
                        }
                    }
                }

                val slideBg = MaterialTheme.colorScheme.surfaceContainerHigh
                HorizontalPager(
                    state = pagerState,
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .drawWithContent {
                                captureLayer.record {
                                    drawRect(slideBg)
                                    this@drawWithContent.drawContent()
                                }
                                drawLayer(captureLayer)
                            },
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
                        Text("Previous")
                    }
                    Text(
                        text = "${pagerState.currentPage + 1} / $pageCount",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        Text(if (pagerState.currentPage < pageCount - 1) "Next" else "Done")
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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "${state.totalPlays} times",
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "That's $minutes minutes of pure music across ${state.artistCount} artists.",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Listener Vibe: ${profile.personalityTitle}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.tertiary,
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
            color = MaterialTheme.colorScheme.primary,
        )
        if (items.isEmpty()) {
            Text("Not enough listening history yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            items.forEachIndexed { idx, item ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "#${idx + 1}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(36.dp),
                        )
                        if (!item.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                url = item.thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.subtitle?.let { sub ->
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = profile.personalityTitle,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
        )
        if (peakHour != null) {
            Text(
                text = "Peak Listening Hour: ${peakHour.toString().padStart(2, '0')}:00",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = "Tracks: ${state.tracks.size} • Albums: ${state.albumCount} • Artists: ${state.artistCount}",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun ListeningReceiptDialog(
    state: StatisticsUiState,
    tasteProfile: MusicTasteProfile,
    onDismiss: () -> Unit,
    exportLabel: String = "Share",
    onExport: (suspend (ImageBitmap) -> Boolean)? = null,
) {
    val minutes = (state.totalTimeMs / 60_000L).coerceAtLeast(0L)
    val captureLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }
    val paperBg = MaterialTheme.colorScheme.surfaceContainerLow
    val paperInk = MaterialTheme.colorScheme.onSurface
    val dividerColor = MaterialTheme.colorScheme.outlineVariant

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = paperBg,
        titleContentColor = paperInk,
        textContentColor = paperInk,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .drawWithContent {
                            captureLayer.record {
                                drawRect(paperBg)
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(captureLayer)
                        }.padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HorizontalDivider(color = dividerColor)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("QTY  TRACK", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    Text("PLAYS", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = dividerColor)
                val topTracks = state.tracks.take(8)
                if (topTracks.isEmpty()) {
                    Text("No listening items yet.", fontFamily = FontFamily.Monospace)
                } else {
                    topTracks.forEachIndexed { index, track ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
                HorizontalDivider(color = dividerColor)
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
                    Text(tasteProfile.personalityTitle, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider(color = dividerColor)
                Text(
                    text = "THANK YOU FOR LISTENING!",
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        },
        dismissButton =
            onExport?.let { export ->
                {
                    TextButton(
                        enabled = !sharing,
                        onClick = {
                            sharing = true
                            scope.launch {
                                runCatching {
                                    val bitmap = captureLayer.toImageBitmap()
                                    export(bitmap)
                                }
                                sharing = false
                            }
                        },
                    ) {
                        Text(exportLabel, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                }
            },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
        },
    )
}
