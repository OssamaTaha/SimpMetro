package com.metrolist.shared.sync

import kotlinx.serialization.Serializable

@Serializable
data class SyncSong(
    val id: String,
    val title: String,
    val artistsText: String = "",
    val albumText: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Int? = null,
    val liked: Boolean = false,
    val likedAt: Long? = null,
    val inLibrary: Boolean = false,
    val inLibraryAt: Long? = null,
    val totalPlayTimeMs: Long = 0L,
    val isDownloaded: Boolean = false,
)

@Serializable
data class SyncPlaylist(
    val id: String,
    val name: String,
    val browseId: String? = null,
    val isLocal: Boolean = true,
    val songIds: List<String> = emptyList(),
    val description: String? = null,
    val thumbnailUrl: String? = null,
)

@Serializable
data class SyncHistoryEntry(
    val songId: String,
    val title: String,
    val artistsText: String,
    val albumText: String? = null,
    val thumbnailUrl: String? = null,
    val playedAt: Long,
    val playTimeMs: Long = 0L,
)

@Serializable
data class SyncBookmark(
    val id: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val bookmarkedAt: Long = 0L,
)

@Serializable
data class SyncSearchEntry(
    val query: String,
    val timestamp: Long = 0L,
)

@Serializable
data class SyncPreferences(
    val audioQuality: String = "AUTO",
    val smartDownloadEnabled: Boolean = false,
    val smartDownloadQuota: Int = 100,
    val smartDownloadStorageLimitGb: Int = 2,
    val smartDownloadIncludePlaylists: Boolean = false,
    val smartDownloadWifiOnly: Boolean = true,
    val songCacheEnabled: Boolean = true,
    val preCacheNextSong: Boolean = true,
    val dataSaverEnabled: Boolean = false,
    val autoDataSaverOnCellular: Boolean = true,
    val actOfflineOnCellular: Boolean = false,
)

@Serializable
data class SyncAuthSession(
    val cookie: String = "",
    val visitorData: String = "",
    val dataSyncId: String = "",
    val authUser: String = "",
    val accountName: String = "",
    val accountEmail: String = "",
    val accountChannelHandle: String = "",
    val accountThumbnail: String = "",
)

@Serializable
data class CrossDeviceSyncPayload(
    val version: Int = 2,
    val deviceId: String,
    val deviceName: String,
    val timestamp: Long,
    val senderEndpoint: String? = null,
    val senderEndpoints: List<String> = emptyList(),
    val songs: List<SyncSong> = emptyList(),
    val playlists: List<SyncPlaylist> = emptyList(),
    val history: List<SyncHistoryEntry> = emptyList(),
    val artists: List<SyncBookmark> = emptyList(),
    val albums: List<SyncBookmark> = emptyList(),
    val searchHistory: List<SyncSearchEntry> = emptyList(),
    val downloadedSongIds: List<String> = emptyList(),
    val authCookie: String? = null,
    val authSession: SyncAuthSession? = null,
    val preferences: SyncPreferences? = null,
)

@Serializable
data class CrossDeviceSyncResult(
    val songsMerged: Int = 0,
    val playlistsMerged: Int = 0,
    val historyMerged: Int = 0,
    val downloadsQueued: Int = 0,
    val filesTransferred: Int = 0,
    val bytesTransferred: Long = 0L,
    val isSuccess: Boolean = true,
    val errorMessage: String? = null,
)

@Serializable
data class PairedSyncPeer(
    val deviceId: String,
    val deviceName: String,
    val endpoint: String,
    val endpoints: List<String> = emptyList(),
    val lastSyncedAt: Long = 0L,
    val syncSecret: String = "",
)

data class SyncAudioFile(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String,
)

data class SyncProgress(
    val active: Boolean = false,
    val peerName: String = "",
    val stage: String = "",
    val detail: String = "",
    val fraction: Float = 0f,
    val currentFileIndex: Int = 0,
    val totalFiles: Int = 0,
    val currentFileName: String? = null,
    val bytesTransferred: Long = 0L,
    val filesTransferred: Int = 0,
)
