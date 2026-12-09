package com.metrolist.shared.utils

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Instant

enum class AppLogLevel(val shortCode: String, val label: String) {
    DEBUG("D", "Debug"),
    INFO("I", "Info"),
    WARN("W", "Warn"),
    ERROR("E", "Error"),
}

data class AppLogEntry(
    val id: Long,
    val timestampMs: Long,
    val level: AppLogLevel,
    val tag: String,
    val message: String,
    val throwable: String? = null,
) {
    fun formatLine(): String {
        val ts =
            try {
                Instant.fromEpochMilliseconds(timestampMs).toString().substringAfter('T').substringBefore('Z').take(12)
            } catch (_: Throwable) {
                timestampMs.toString()
            }
        val base = "[$ts] ${level.shortCode}/$tag: $message"
        return if (throwable.isNullOrBlank()) base else "$base\n$throwable"
    }
}

object AppLogStore {
    private const val MAX_ENTRIES = 1200

    @Volatile
    var enabled: Boolean = true

    @Volatile
    var verboseDebug: Boolean = false

    private val buffer = ArrayDeque<AppLogEntry>(MAX_ENTRIES)
    private var nextId: Long = 1L

    private val _entries = MutableStateFlow<List<AppLogEntry>>(emptyList())
    val entries: StateFlow<List<AppLogEntry>> = _entries.asStateFlow()

    private val importantDebugTags =
        setOf(
            "SmartDownloadWorker",
            "SmartDownloadEngine",
            "SongDownloadManager",
            "BackupRestoreManager",
            "YouTubeSync",
            "PlaybackController",
            "Player",
            "AudioEffects",
            "Equalizer",
            "Lyrics",
        )

    fun record(
        level: AppLogLevel,
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        if (!enabled) return
        if (level == AppLogLevel.DEBUG && !verboseDebug && tag !in importantDebugTags) return

        val entry =
            AppLogEntry(
                id = nextId++,
                timestampMs = Clock.System.now().toEpochMilliseconds(),
                level = level,
                tag = tag.ifBlank { "App" },
                message = message,
                throwable = throwable?.stackTraceToString()?.take(2000),
            )

        val snapshot =
            try {
                if (buffer.size >= MAX_ENTRIES) {
                    buffer.removeFirst()
                }
                buffer.addLast(entry)
                buffer.toList()
            } catch (_: Throwable) {
                return
            }
        _entries.value = snapshot
    }

    fun clear() {
        try {
            buffer.clear()
        } catch (_: Throwable) {
        }
        _entries.value = emptyList()
    }

    fun exportText(
        levelFilter: AppLogLevel? = null,
        query: String = "",
    ): String {
        val trimmed = query.trim()
        val filtered =
            _entries.value.filter { entry ->
                val matchesLevel = levelFilter == null || entry.level == levelFilter
                val matchesQuery =
                    trimmed.isEmpty() ||
                        entry.tag.contains(trimmed, ignoreCase = true) ||
                        entry.message.contains(trimmed, ignoreCase = true) ||
                        (entry.throwable?.contains(trimmed, ignoreCase = true) == true)
                matchesLevel && matchesQuery
            }
        return buildString {
            appendLine("=== SimpMetro App Logs (${filtered.size} entries) ===")
            appendLine("Exported: ${Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds())}")
            appendLine()
            filtered.forEach { appendLine(it.formatLine()) }
        }
    }
}
