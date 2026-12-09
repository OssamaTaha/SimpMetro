package com.metrolist.shared.sync

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.constants.PlaylistSortType
import com.metrolist.shared.constants.SongSortType
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.AlbumEntity
import com.metrolist.shared.db.entities.ArtistEntity
import com.metrolist.shared.db.entities.Event
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.PlaylistSongMap
import com.metrolist.shared.db.upsertHistorySong
import com.metrolist.shared.db.withDatabaseTransaction
import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.network.createHttpClient
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.Clock

object CrossDeviceSyncEngine {
    private const val AUTO_SYNC_INTERVAL_MS = 5 * 60 * 1000L
    private const val CHANGE_DEBOUNCE_MS = 15_000L

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient by lazy { createHttpClient() }

    private val _lastSyncResult = MutableStateFlow<CrossDeviceSyncResult?>(null)
    val lastSyncResult = _lastSyncResult.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing = _isSyncing.asStateFlow()

    private val _syncProgress = MutableStateFlow(SyncProgress())
    val syncProgress = _syncProgress.asStateFlow()

    private val _pairedPeers = MutableStateFlow(loadPairedPeers())
    val pairedPeers = _pairedPeers.asStateFlow()

    var onNewDownloadsRequested: ((List<String>) -> Unit)? = null
    var onSyncServerNeeded: (() -> Unit)? = null
    var localDatabaseProvider: (() -> MusicDatabase)? = null
    var localDownloadsProvider: (suspend () -> List<String>)? = null
    var localEndpointsProvider: (() -> List<String>)? = null

    private val syncMutex = Mutex()
    private var autoSyncScope: CoroutineScope? = null
    private var periodicSyncJob: Job? = null
    private var debouncedSyncJob: Job? = null

    private fun loadPairedPeers(): List<PairedSyncPeer> =
        runCatching {
            json.decodeFromString<List<PairedSyncPeer>>(Settings.shared.pairedSyncPeersJson)
        }.getOrDefault(emptyList())

    private fun savePairedPeers(peers: List<PairedSyncPeer>) {
        Settings.shared.pairedSyncPeersJson = json.encodeToString(peers)
        _pairedPeers.value = peers
    }

    fun localSyncSecret(): String {
        val existing = Settings.shared.crossDeviceSyncSecret.trim()
        if (existing.length >= 12) return existing
        val generated =
            DeviceCrypto
                .secureRandomBytes(8)
                .joinToString("") { byte ->
                    ((byte.toInt() and 0xFF) + 0x100).toString(16).substring(1)
                }
        Settings.shared.crossDeviceSyncSecret = generated
        return generated
    }

    fun verifyIncomingSecret(provided: String): Boolean {
        val candidate = provided.trim()
        if (candidate.isBlank()) return false
        val expected = localSyncSecret()
        if (constantTimeEquals(candidate, expected)) return true
        return _pairedPeers.value.any { it.syncSecret.isNotBlank() && constantTimeEquals(candidate, it.syncSecret) }
    }

    fun buildShareableSyncUri(endpoint: String): String =
        "${normalizeEndpoint(endpoint)}?token=${localSyncSecret()}"

    private fun constantTimeEquals(
        a: String,
        b: String,
    ): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }

    fun rememberPairedPeer(
        deviceId: String,
        deviceName: String,
        endpoint: String,
        syncSecret: String = "",
    ) {
        val (normalizedEndpoint, parsedSecret) = parseEndpointAndSecret(endpoint)
        val effectiveSecret = syncSecret.ifBlank { parsedSecret }
        if (normalizedEndpoint.isBlank()) return
        val now = Clock.System.now().toEpochMilliseconds()
        val previous =
            _pairedPeers.value.firstOrNull {
                (deviceId.isNotBlank() && it.deviceId == deviceId) ||
                    normalizeEndpoint(it.endpoint) == normalizedEndpoint
            }
        val updated =
            _pairedPeers.value
                .filterNot {
                    (deviceId.isNotBlank() && it.deviceId == deviceId) ||
                        normalizeEndpoint(it.endpoint) == normalizedEndpoint
                } +
                PairedSyncPeer(
                    deviceId = deviceId.ifBlank { normalizedEndpoint },
                    deviceName = deviceName.ifBlank { normalizedEndpoint },
                    endpoint = normalizedEndpoint,
                    lastSyncedAt = now,
                    syncSecret = effectiveSecret.ifBlank { previous?.syncSecret.orEmpty() },
                )
        savePairedPeers(updated)
    }

    fun forgetPairedPeer(deviceIdOrEndpoint: String) {
        val updated =
            _pairedPeers.value.filterNot {
                it.deviceId == deviceIdOrEndpoint || normalizeEndpoint(it.endpoint) == normalizeEndpoint(deviceIdOrEndpoint)
            }
        savePairedPeers(updated)
    }

    fun startAutoSync(scope: CoroutineScope) {
        autoSyncScope = scope
        if (periodicSyncJob?.isActive == true) return
        periodicSyncJob =
            scope.launch(Dispatchers.IO) {
                delay(20_000L)
                while (isActive) {
                    if (shouldRunAutoSync()) {
                        runCatching { syncAllPairedPeers() }
                    }
                    delay(AUTO_SYNC_INTERVAL_MS)
                }
            }
    }

    fun notifyLocalChange() {
        val scope = autoSyncScope ?: return
        if (!shouldRunAutoSync()) return
        debouncedSyncJob?.cancel()
        debouncedSyncJob =
            scope.launch(Dispatchers.IO) {
                delay(CHANGE_DEBOUNCE_MS)
                if (shouldRunAutoSync()) {
                    runCatching { syncAllPairedPeers() }
                }
            }
    }

    private fun shouldRunAutoSync(): Boolean {
        if (!Settings.shared.autoSyncPairedDevices) return false
        if (_pairedPeers.value.isEmpty()) return false
        if (Settings.shared.offlineMode) return false
        val network = PlaybackNetworkStateStore.current
        if (!network.connected) return false
        if (Settings.shared.isDataSaverActive() && network.isCellular) return false
        return true
    }

    private fun parseEndpointAndSecret(raw: String): Pair<String, String> {
        val trimmed = raw.trim()
        val secret =
            when {
                "token=" in trimmed -> trimmed.substringAfter("token=").substringBefore('&').substringBefore('#').trim()
                "#" in trimmed -> trimmed.substringAfter("#").trim()
                else -> ""
            }
        val cleanEndpoint = normalizeEndpoint(trimmed.substringBefore('?').substringBefore('#'))
        return cleanEndpoint to secret
    }

    private fun normalizeEndpoint(peerEndpoint: String): String {
        val clean =
            peerEndpoint
                .trim()
                .substringBefore('?')
                .substringBefore('#')
                .removePrefix("http://")
                .removePrefix("https://")
                .substringBefore('/')
        if (clean.isBlank()) return ""
        val host =
            if (clean.startsWith("[")) {
                clean.substringAfter("[").substringBefore("]")
            } else {
                clean.substringBefore(':')
            }
        if (host.isBlank()) return ""
        val port = if (clean.contains(":")) clean.substringAfterLast(':').toIntOrNull() ?: 8765 else 8765
        return "http://$host:$port"
    }

    suspend fun exportPayload(
        database: MusicDatabase,
        deviceId: String,
        deviceName: String,
        downloadedIds: List<String> = emptyList(),
        includeAuth: Boolean = true,
    ): CrossDeviceSyncPayload =
        withContext(Dispatchers.Default) {
            val dao = database.dao()
            val now = Clock.System.now().toEpochMilliseconds()

            val librarySongs = dao.songs(SongSortType.CREATE_DATE, descending = false).first()
            val likedSongs = dao.likedSongs(SongSortType.CREATE_DATE, descending = false).first()

            val rawPlaylists = dao.playlists(PlaylistSortType.CREATE_DATE, descending = false).first()
            val allPlaylistSongIds = mutableSetOf<String>()
            val playlistsList =
                rawPlaylists.map { p ->
                    val songs = dao.playlistSongMaps(p.playlist.id, 0).map { it.songId }
                    allPlaylistSongIds.addAll(songs)
                    SyncPlaylist(
                        id = p.playlist.id,
                        name = p.playlist.name,
                        browseId = p.playlist.browseId,
                        isLocal = p.playlist.isLocal,
                        songIds = songs,
                        description = p.playlist.description,
                        thumbnailUrl = p.playlist.thumbnailUrl,
                    )
                }

            val songsMap = (librarySongs + likedSongs).distinctBy { it.id }.associateBy { it.id }.toMutableMap()
            val extraIds = (downloadedIds + allPlaylistSongIds).filterNot { it in songsMap }.distinct()
            extraIds.forEach { id ->
                dao.getSongById(id)?.let { songsMap[id] = it }
            }

            val songsList =
                songsMap.values.map { s ->
                    SyncSong(
                        id = s.id,
                        title = s.title,
                        artistsText = s.orderedArtists.joinToString(", ") { it.name },
                        albumText = s.album?.title,
                        thumbnailUrl = s.thumbnailUrl,
                        durationSeconds = s.song.duration,
                        liked = s.song.liked,
                        likedAt = s.song.likedDate?.let { toEpochMillis(it) },
                        inLibrary = s.song.inLibrary != null,
                        inLibraryAt = s.song.inLibrary?.let { toEpochMillis(it) },
                        totalPlayTimeMs = s.song.totalPlayTime,
                        isDownloaded = downloadedIds.contains(s.id),
                    )
                }

            val eventsList =
                dao.events().first().take(1500).map { e ->
                    SyncHistoryEntry(
                        songId = e.song.id,
                        title = e.song.title,
                        artistsText = e.song.artists.joinToString(", ") { it.name },
                        albumText = e.song.album?.title,
                        thumbnailUrl = e.song.thumbnailUrl,
                        playedAt = toEpochMillis(e.event.timestamp),
                        playTimeMs = e.event.playTime,
                    )
                }

            val artistsList =
                dao.artistsBookmarkedByCreateDateAsc().first().map { a ->
                    SyncBookmark(
                        id = a.id,
                        title = a.artist.name,
                        thumbnailUrl = a.artist.thumbnailUrl,
                        bookmarkedAt = a.artist.bookmarkedAt?.let { toEpochMillis(it) } ?: now,
                    )
                }

            val albumsList =
                dao.albumsLikedByCreateDateAsc(includeSaved = true).first().map { a ->
                    SyncBookmark(
                        id = a.id,
                        title = a.album.title,
                        thumbnailUrl = a.album.thumbnailUrl,
                        bookmarkedAt = a.album.bookmarkedAt?.let { toEpochMillis(it) } ?: now,
                    )
                }

            val authSession =
                if (includeAuth && Settings.shared.innerTubeCookie.isNotBlank()) {
                    SyncAuthSession(
                        cookie = Settings.shared.innerTubeCookie,
                        visitorData = Settings.shared.visitorData,
                        dataSyncId = Settings.shared.dataSyncId,
                        authUser = Settings.shared.innerTubeAuthUser,
                        accountName = Settings.shared.accountName,
                        accountEmail = Settings.shared.accountEmail,
                        accountChannelHandle = Settings.shared.accountChannelHandle,
                        accountThumbnail = Settings.shared.accountThumbnail,
                    )
                } else {
                    null
                }

            val prefs =
                SyncPreferences(
                    audioQuality = Settings.shared.audioQuality,
                    smartDownloadEnabled = Settings.shared.smartDownloadEnabled,
                    smartDownloadQuota = Settings.shared.smartDownloadQuota,
                    smartDownloadStorageLimitGb = Settings.shared.smartDownloadStorageLimitGb,
                    smartDownloadIncludePlaylists = Settings.shared.smartDownloadIncludePlaylists,
                    smartDownloadWifiOnly = Settings.shared.smartDownloadWifiOnly,
                    songCacheEnabled = Settings.shared.songCacheEnabled,
                    preCacheNextSong = Settings.shared.preCacheNextSong,
                    dataSaverEnabled = Settings.shared.dataSaverEnabled,
                    autoDataSaverOnCellular = Settings.shared.autoDataSaverOnCellular,
                    actOfflineOnCellular = Settings.shared.actOfflineOnCellular,
                )

            CrossDeviceSyncPayload(
                deviceId = deviceId,
                deviceName = deviceName,
                timestamp = now,
                senderEndpoint = localEndpointsProvider?.invoke()?.firstOrNull(),
                songs = songsList,
                playlists = playlistsList,
                history = eventsList,
                artists = artistsList,
                albums = albumsList,
                downloadedSongIds = downloadedIds,
                authCookie = authSession?.cookie,
                authSession = authSession,
                preferences = prefs,
            )
        }

    suspend fun mergePayload(
        database: MusicDatabase,
        payload: CrossDeviceSyncPayload,
        onDownloadsDiscovered: (List<String>) -> Unit = { onNewDownloadsRequested?.invoke(it) },
    ): CrossDeviceSyncResult =
        withContext(Dispatchers.Default) {
            var songsCount = 0
            var playlistCount = 0
            var historyCount = 0
            val now = Clock.System.now().toEpochMilliseconds()

            if (!payload.senderEndpoint.isNullOrBlank()) {
                rememberPairedPeer(
                    deviceId = payload.deviceId,
                    deviceName = payload.deviceName,
                    endpoint = payload.senderEndpoint,
                )
            }

            database.withDatabaseTransaction {
                val dao = database.dao()
                payload.songs.forEach { s ->
                    val existing = dao.getSongById(s.id)
                    if (existing == null) {
                        dao.upsertHistorySong(
                            SongItem(
                                id = s.id,
                                title = s.title,
                                thumbnail = s.thumbnailUrl,
                                artists =
                                    s.artistsText
                                        .split(", ")
                                        .filter { it.isNotBlank() }
                                        .map { ArtistTiny(id = null, name = it) },
                                album = s.albumText?.let { AlbumTiny(id = null, name = it) },
                                duration = s.durationSeconds?.toLong(),
                            ),
                        )
                    }
                    val stored = checkNotNull(dao.getSongById(s.id)).song
                    val likedAt = s.likedAt ?: now
                    val merged =
                        stored.copy(
                            liked = stored.liked || s.liked,
                            likedDate = stored.likedDate ?: likedAt.takeIf { s.liked }?.let { toLocalDateTime(it) },
                            inLibrary =
                                stored.inLibrary ?: (
                                    s.inLibraryAt ?: likedAt.takeIf {
                                        s.liked || s.inLibrary
                                    }
                                )?.let { toLocalDateTime(it) },
                            totalPlayTime = maxOf(stored.totalPlayTime, s.totalPlayTimeMs),
                        )
                    if (merged != stored) {
                        dao.update(merged)
                        songsCount++
                    }
                }

                val seenEvents =
                    dao
                        .events()
                        .first()
                        .mapTo(mutableSetOf()) { existing ->
                            Triple(existing.event.songId, toEpochMillis(existing.event.timestamp) / 1000L, existing.event.playTime)
                        }
                payload.history.forEach { h ->
                    val existing = dao.getSongById(h.songId)
                    if (existing == null) {
                        dao.upsertHistorySong(
                            SongItem(
                                id = h.songId,
                                title = h.title,
                                thumbnail = h.thumbnailUrl,
                                artists =
                                    h.artistsText
                                        .split(", ")
                                        .filter { it.isNotBlank() }
                                        .map { ArtistTiny(id = null, name = it) },
                                album = h.albumText?.let { AlbumTiny(id = null, name = it) },
                            ),
                        )
                    }
                    val normalizedPlayTime = h.playTimeMs.coerceAtLeast(0)
                    val dedupKey = Triple(h.songId, h.playedAt / 1000L, normalizedPlayTime)
                    if (seenEvents.add(dedupKey)) {
                        val event =
                            Event(
                                songId = h.songId,
                                timestamp = toLocalDateTime(h.playedAt),
                                playTime = normalizedPlayTime,
                            )
                        val eventId = dao.insert(event)
                        if (eventId > 0) historyCount++
                    }
                }

                payload.playlists.forEach { p ->
                    val name = p.name.trim()
                    if (name.isNotEmpty() || p.browseId != null) {
                        val existing =
                            if (p.browseId != null) {
                                dao.findPlaylistEntity(p.browseId)
                            } else {
                                dao.findEditableLocalPlaylistByName(name)
                            }
                        val target =
                            existing ?: PlaylistEntity(
                                id = p.id,
                                name = name.ifEmpty { checkNotNull(p.browseId) },
                                browseId = p.browseId,
                                isEditable = p.browseId == null || !p.isLocal,
                                isLocal = p.isLocal,
                                description = p.description,
                                thumbnailUrl = p.thumbnailUrl,
                                createdAt = toLocalDateTime(now),
                                lastUpdateTime = toLocalDateTime(now),
                            ).also { dao.insert(it) }

                        var position = dao.nextPlaylistPosition(target.id)
                        val existingSongIds = dao.playlistSongMaps(target.id, 0).map { it.songId }.toSet()
                        p.songIds.forEach { songId ->
                            if (songId !in existingSongIds) {
                                dao.insert(PlaylistSongMap(playlistId = target.id, songId = songId, position = position++))
                            }
                        }
                        playlistCount++
                    }
                }

                payload.artists.forEach { a ->
                    if (dao.getArtistById(a.id) == null) {
                        dao.upsert(
                            ArtistEntity(
                                id = a.id,
                                name = a.title,
                                thumbnailUrl = a.thumbnailUrl,
                                bookmarkedAt = toLocalDateTime(a.bookmarkedAt.takeIf { it > 0 } ?: now),
                            ),
                        )
                    }
                }

                payload.albums.forEach { a ->
                    val existing = dao.album(a.id).first()
                    if (existing == null) {
                        dao.upsert(
                            AlbumEntity(
                                id = a.id,
                                title = a.title,
                                thumbnailUrl = a.thumbnailUrl,
                                songCount = 0,
                                duration = 0,
                                bookmarkedAt = toLocalDateTime(a.bookmarkedAt.takeIf { it > 0 } ?: now),
                            ),
                        )
                    } else if (existing.album.bookmarkedAt == null) {
                        dao.update(
                            existing.album.copy(
                                bookmarkedAt = toLocalDateTime(a.bookmarkedAt.takeIf { it > 0 } ?: now),
                            ),
                        )
                    }
                }
            }

            if (payload.downloadedSongIds.isNotEmpty()) {
                onDownloadsDiscovered(payload.downloadedSongIds)
            }

            payload.preferences?.let { remotePrefs ->
                val s = Settings.shared
                runCatching { AudioQuality.valueOf(remotePrefs.audioQuality) }.getOrNull()?.let { q ->
                    s.audioQuality = q.name
                }
                s.smartDownloadIncludePlaylists = remotePrefs.smartDownloadIncludePlaylists
                s.smartDownloadWifiOnly = remotePrefs.smartDownloadWifiOnly
                s.songCacheEnabled = remotePrefs.songCacheEnabled
                s.preCacheNextSong = remotePrefs.preCacheNextSong
            }

            val auth = payload.authSession
            if (auth != null && auth.cookie.isNotBlank() && Settings.shared.innerTubeCookie.isBlank()) {
                Settings.shared.applyStringBatch(
                    mapOf(
                        "innerTubeCookie" to auth.cookie,
                        "visitorData" to auth.visitorData,
                        "dataSyncId" to auth.dataSyncId,
                        "innerTubeAuthUser" to auth.authUser,
                        "accountName" to auth.accountName,
                        "accountEmail" to auth.accountEmail,
                        "accountChannelHandle" to auth.accountChannelHandle,
                        "accountThumbnail" to auth.accountThumbnail,
                    ),
                )
                GlobalYouTube.updateSession(
                    cookie = auth.cookie,
                    visitorData = auth.visitorData.takeIf { it.isNotBlank() },
                    dataSyncId = auth.dataSyncId.takeIf { it.isNotBlank() },
                    authUser = auth.authUser.ifBlank { "0" },
                    useLoginForBrowse = true,
                )
            }

            CrossDeviceSyncResult(
                songsMerged = songsCount,
                playlistsMerged = playlistCount,
                historyMerged = historyCount,
                downloadsQueued = payload.downloadedSongIds.size,
                isSuccess = true,
            )
        }

    suspend fun syncWithPeer(
        peerEndpoint: String,
        database: MusicDatabase,
        deviceId: String,
        deviceName: String,
        downloadedIds: List<String> = emptyList(),
        manualSecret: String = "",
    ): Result<CrossDeviceSyncResult> =
        syncMutex.withLock {
            withContext(Dispatchers.IO) {
                _isSyncing.value = true
                val (normalized, uriSecret) = parseEndpointAndSecret(peerEndpoint)
                val storedSecret =
                    manualSecret.ifBlank { uriSecret }.ifBlank {
                        _pairedPeers.value.firstOrNull { normalizeEndpoint(it.endpoint) == normalized }?.syncSecret.orEmpty()
                    }
                val displayTarget = normalized.ifBlank { peerEndpoint }
                try {
                    _syncProgress.value =
                        SyncProgress(
                            active = true,
                            peerName = displayTarget,
                            stage = "Preparing library, history, and settings…",
                            fraction = 0.15f,
                        )
                    val url = "$normalized/sync/v1"
                    val localPayload = exportPayload(database, deviceId, deviceName, downloadedIds, includeAuth = storedSecret.isNotBlank())

                    _syncProgress.value =
                        SyncProgress(
                            active = true,
                            peerName = displayTarget,
                            stage = "Syncing with $displayTarget…",
                            fraction = 0.45f,
                        )
                    val response =
                        httpClient.post(url) {
                            contentType(ContentType.Application.Json)
                            if (storedSecret.isNotBlank()) {
                                header("X-SimpMetro-Sync-Secret", storedSecret)
                            }
                            setBody(json.encodeToString(localPayload))
                        }
                    if (!response.status.isSuccess()) {
                        error("Peer returned HTTP ${response.status.value}: ${response.bodyAsText().take(120)}")
                    }
                    val responseText = response.bodyAsText()
                    val peerPayload = json.decodeFromString<CrossDeviceSyncPayload>(responseText)

                    _syncProgress.value =
                        SyncProgress(
                            active = true,
                            peerName = peerPayload.deviceName.ifBlank { displayTarget },
                            stage = "Merging songs, playlists, history & downloads…",
                            fraction = 0.80f,
                        )
                    val mergeResult = mergePayload(database, peerPayload)

                    rememberPairedPeer(
                        deviceId = peerPayload.deviceId,
                        deviceName = peerPayload.deviceName,
                        endpoint = normalized,
                        syncSecret = storedSecret,
                    )

                    _syncProgress.value =
                        SyncProgress(
                            active = false,
                            peerName = peerPayload.deviceName.ifBlank { displayTarget },
                            stage = "Sync complete",
                            fraction = 1f,
                        )
                    _lastSyncResult.value = mergeResult
                    Result.success(mergeResult)
                } catch (e: Exception) {
                    val errorResult =
                        CrossDeviceSyncResult(
                            isSuccess = false,
                            errorMessage = e.message ?: "Sync connection failed",
                        )
                    _syncProgress.value = SyncProgress(active = false, peerName = displayTarget, stage = "", fraction = 0f)
                    _lastSyncResult.value = errorResult
                    Result.failure(e)
                } finally {
                    _isSyncing.value = false
                }
            }
        }

    suspend fun syncAllPairedPeers(): CrossDeviceSyncResult {
        val db = localDatabaseProvider?.invoke() ?: return CrossDeviceSyncResult(isSuccess = false, errorMessage = "Database unavailable")
        val peers = _pairedPeers.value
        if (peers.isEmpty()) return CrossDeviceSyncResult(isSuccess = false, errorMessage = "No paired sync devices")

        val downloaded = localDownloadsProvider?.invoke().orEmpty()
        var totalSongs = 0
        var totalPlaylists = 0
        var totalHistory = 0
        var totalDownloads = 0
        var anySuccess = false
        var lastError: String? = null

        for (peer in peers) {
            val result =
                syncWithPeer(
                    peerEndpoint = peer.endpoint,
                    database = db,
                    deviceId = Settings.shared.deviceConnectDeviceId,
                    deviceName = Settings.shared.deviceConnectDeviceName,
                    downloadedIds = downloaded,
                )
            result.onSuccess { res ->
                anySuccess = true
                totalSongs += res.songsMerged
                totalPlaylists += res.playlistsMerged
                totalHistory += res.historyMerged
                totalDownloads += res.downloadsQueued
            }.onFailure { err ->
                lastError = err.message
            }
        }

        val aggregated =
            CrossDeviceSyncResult(
                songsMerged = totalSongs,
                playlistsMerged = totalPlaylists,
                historyMerged = totalHistory,
                downloadsQueued = totalDownloads,
                isSuccess = anySuccess,
                errorMessage = if (anySuccess) null else (lastError ?: "Sync failed"),
            )
        _lastSyncResult.value = aggregated
        return aggregated
    }

    suspend fun handleIncomingSync(
        incomingJson: String,
        database: MusicDatabase,
        deviceId: String,
        deviceName: String,
        downloadedIds: List<String> = emptyList(),
        includeAuth: Boolean = true,
    ): String =
        syncMutex.withLock {
            withContext(Dispatchers.Default) {
                val peerPayload = json.decodeFromString<CrossDeviceSyncPayload>(incomingJson)
                mergePayload(database, peerPayload)
                val responsePayload = exportPayload(database, deviceId, deviceName, downloadedIds, includeAuth = includeAuth)
                json.encodeToString(responsePayload)
            }
        }

    private fun toLocalDateTime(epochMillis: Long): LocalDateTime =
        Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.UTC)

    private fun toEpochMillis(dateTime: LocalDateTime): Long = dateTime.toInstant(TimeZone.UTC).toEpochMilliseconds()
}
