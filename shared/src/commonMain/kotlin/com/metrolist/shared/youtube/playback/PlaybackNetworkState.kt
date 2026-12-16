package com.metrolist.shared.youtube.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlaybackNetworkState(
    val scope: String,
    val connected: Boolean = true,
    val isCellular: Boolean = false,
) {
    init {
        require(scope.length <= 128) { "Network scope is too long" }
        require(scope.none { it.isWhitespace() }) { "Network scope must be normalized" }
    }
}

object PlaybackNetworkStateStore {
    @kotlin.concurrent.Volatile
    private var rawState = PlaybackNetworkState(scope = "", connected = true)

    @kotlin.concurrent.Volatile
    private var forceOffline: Boolean = false

    @kotlin.concurrent.Volatile
    private var offlineOnCellular: Boolean = false

    private val _state = MutableStateFlow(rawState)
    val state: StateFlow<PlaybackNetworkState> = _state.asStateFlow()

    val current: PlaybackNetworkState
        get() = _state.value

    val rawCurrent: PlaybackNetworkState
        get() = rawState

    fun publish(state: PlaybackNetworkState) {
        rawState = state
        _state.value = effectiveState(state)
    }

    fun updateOfflineOverrides(
        offlineMode: Boolean,
        actOfflineOnCellular: Boolean,
    ) {
        forceOffline = offlineMode
        offlineOnCellular = actOfflineOnCellular
        _state.value = effectiveState(rawState)
    }

    private fun effectiveState(raw: PlaybackNetworkState): PlaybackNetworkState {
        val blocked = forceOffline || (offlineOnCellular && raw.isCellular)
        return if (blocked && raw.connected) raw.copy(connected = false) else raw
    }
}
