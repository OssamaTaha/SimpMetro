package com.metrolist.shared.playback.sponsorblock

import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

suspend fun observeSponsorBlockSkipping(
    currentSong: StateFlow<SongItem?>,
    currentPosition: StateFlow<Long>,
    duration: StateFlow<Long>,
    isPlaying: StateFlow<Boolean>,
    enabled: Flow<Boolean>,
    canSeek: () -> Boolean,
    seekTo: (Long) -> Unit,
    onSkipped: () -> Unit,
    client: SponsorBlockClient = SponsorBlockClient.shared,
    categories: Flow<Set<String>> = flowOf(sponsorBlockCategories),
) {
    combine(currentSong, enabled, categories) { song, active, activeCats -> Triple(song, active, activeCats) }
        .distinctUntilChanged()
        .collectLatest { (song, active, activeCats) ->
            val segments = client.segments(song, active, activeCats)
            if (segments.isEmpty()) return@collectLatest
            var pendingTarget: Long? = null
            combine(currentPosition, isPlaying) { position, playing -> position to playing }.collect { (position, playing) ->
                if (currentSong.value != song || !canSkipPodcastSegments(currentSong.value, active)) return@collect
                val target = segments.skipTarget(position, duration.value)
                if (target == null) pendingTarget = null
                if (playing && canSeek() && target != null && target != pendingTarget) {
                    pendingTarget = target
                    seekTo(target)
                    onSkipped()
                }
            }
        }
}
