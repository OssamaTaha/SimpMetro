package com.metrolist.shared.sync

import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.constants.PlaylistSortType
import com.metrolist.shared.constants.SongSortType
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.AlbumEntity
import com.metrolist.shared.db.entities.ArtistEntity
import com.metrolist.shared.db.entities.Event
import com.metrolist.shared.db.entities.HistorySnapshot
import com.metrolist.shared.db.entities.PlaylistEntity
import com.metrolist.shared.db.entities.PlaylistSongMap
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.db.upsertHistorySong
import com.metrolist.shared.db.withDatabaseTransaction
import com.metrolist.shared.deviceconnect.createDeviceConnectHttpClient
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
    private val httpClient by lazy { createDeviceConnectHttpClient() }

    private val _lastSyncResult = MutableStateFlow<CrossDeviceSyncResult?>(null)
    val lastSyncResult = _lastSyncResult.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing = _isSyncing.asStateFlow()

    private val _syncProgress = MutableStateFlow(SyncProgress())
    val syncProgress = _syncProgress.asStateFlow()

    private val _pairedPeers = MutableStateFlow(loadPairedPeers())
    val pairedPeers = _pairedPeers.asStateFlow()

    private val _historySyncRevision = MutableStateFlow(0L)
    val historySyncRevision = _historySyncRevision.asStateFlow()

    var onNewDownloadsRequested: ((List<String>) -> Unit)? = null
    var onHistorySynced: (() -> Unit)? = null
    var localDatabaseProvider: (() -> MusicDatabase)? = null
    var localDownloadsProvider: (suspend () -> List<String>)? = null
    var localEndpointsProvider: (() -> List<String>)? = null
    var localAudioFileProvider: (suspend (String) -> SyncAudioFile?)? = null
    var onDownloadedFileReceived: (suspend (SongItem, ByteArray, String?) -> Boolean)? = null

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

    fun rememberPairedPeer(
        deviceId: String,
        deviceName: String,
        endpoint: String,
        extraEndpoints: List<String> = emptyList(),
    ) {
        val incomingEndpoints = sortEndpointsTailscaleFirst(listOf(endpoint) + extraEndpoints)
        val primaryIncoming = incomingEndpoints.firstOrNull().orEmpty()
        if (primaryIncoming.isBlank()) return
        val now = Clock.System.now().toEpochMilliseconds()
        val matchingExisting =
            _pairedPeers.value.filter { existing ->
                val existingAll = (existing.endpoints + existing.endpoint).map(::normalizeEndpoint).filter { it.isNotBlank() }
                (deviceId.isNotBlank() && existing.deviceId == deviceId) ||
                    existingAll.any { it in incomingEndpoints }
            }
        val mergedEndpoints =
            sortEndpointsTailscaleFirst(
                incomingEndpoints +
                    matchingExisting.flatMap { it.endpoints + it.endpoint },
            )
        val updated =
            _pairedPeers.value.filterNot { it in matchingExisting } +
                PairedSyncPeer(
                    deviceId = deviceId.ifBlank { primaryIncoming },
                    deviceName = deviceName.ifBlank { matchingExisting.firstOrNull()?.deviceName ?: primaryIncoming },
                    endpoint = mergedEndpoints.firstOrNull() ?: primaryIncoming,
                    endpoints = mergedEndpoints,
                    lastSyncedAt = now,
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
            scope.launch(Dispatchers.Default) {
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
            scope.launch(Dispatchers.Default) {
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

    private fun normalizeEndpoint(peerEndpoint: String): String {
        val clean =
            peerEndpoint
                .trim()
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

    private fun isTailscaleEndpoint(endpoint: String): Boolean {
        val authority =
            endpoint
                .trim()
                .removePrefix("http://")
                .removePrefix("https://")
                .substringBefore('/')
        val host =
            if (authority.startsWith("[")) {
                authority.substringAfter("[").substringBefore("]")
            } else {
                authority.substringBefore(':')
            }.lowercase()
        if (host.endsWith(".ts.net")) return true
        if (host.startsWith("fd7a:115c:a1e0:")) return true
        val parts = host.split('.')
        if (parts.size == 4) {
            val first = parts[0].toIntOrNull()
            val second = parts[1].toIntOrNull()
            if (first == 100 && second != null && second in 64..127) return true
        }
        return false
    }

    private fun sortEndpointsTailscaleFirst(endpoints: Iterable<String>): List<String> =
        endpoints
            .map(::normalizeEndpoint)
            .filter { it.isNotBlank() }
            .distinct()
            .sortedWith(
                compareBy<String>(
                    { if (isTailscaleEndpoint(it)) 0 else 1 },
                    { if (it.substringAfterLast(':').toIntOrNull() == 8765) 0 else 1 },
                ),
            )

    private fun candidateEndpoints(
        peerEndpoint: String,
        extraEndpoints: List<String> = emptyList(),
    ): List<String> {
        val primary = normalizeEndpoint(peerEndpoint)
        val storedPeerEndpoints =
            _pairedPeers.value
                .filter { peer ->
                    val normalizedStored = (peer.endpoints + peer.endpoint).map(::normalizeEndpoint)
                    primary.isNotBlank() && primary in normalizedStored
                }.flatMap { it.endpoints + it.endpoint }
        val allInputs = (listOf(peerEndpoint) + extraEndpoints + storedPeerEndpoints).map(::normalizeEndpoint).filter { it.isNotBlank() }
        if (allInputs.isEmpty()) return emptyList()
        val expanded =
            allInputs.flatMap { ep ->
                val authority = ep.removePrefix("http://")
                val host =
                    if (authority.startsWith("[")) {
                        authority.substringBefore("]:", authority) + if (authority.contains("]:")) "]" else ""
                    } else {
                        authority.substringBeforeLast(':', authority)
                    }
                val port = authority.substringAfterLast(':', "").toIntOrNull() ?: 8765
                buildList {
                    if (host.isNotBlank()) add("http://$host:8765")
                    if (port != 8765) add(ep)
                }
            }
        return sortEndpointsTailscaleFirst(expanded)
    }

    suspend fun exportPayload(
        database: MusicDatabase,
        deviceId: String,
        deviceName: String,
        downloadedIds: List<String> = emptyList(),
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

            val rawEvents = dao.events().first().take(10_000)
            val historySongIds = rawEvents.map { it.song.id }
            val songsMap = (librarySongs + likedSongs).distinctBy { it.id }.associateBy { it.id }.toMutableMap()
            val extraIds = (downloadedIds + allPlaylistSongIds + historySongIds).filterNot { it in songsMap }.distinct()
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
                rawEvents.map { e ->
                    val artistNames =
                        e.song.orderedArtists
                            .ifEmpty { e.song.artists }
                            .joinToString(", ") { it.name }
                    SyncHistoryEntry(
                        songId = e.song.id,
                        title = e.song.title,
                        artistsText = artistNames,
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
                if (Settings.shared.innerTubeCookie.isNotBlank()) {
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

            val advertisedEndpoints = sortEndpointsTailscaleFirst(localEndpointsProvider?.invoke().orEmpty())

            CrossDeviceSyncPayload(
                deviceId = deviceId,
                deviceName = deviceName,
                timestamp = now,
                senderEndpoint = advertisedEndpoints.firstOrNull(),
                senderEndpoints = advertisedEndpoints,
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

            val senderEndpoints = sortEndpointsTailscaleFirst(listOfNotNull(payload.senderEndpoint) + payload.senderEndpoints)
            if (senderEndpoints.isNotEmpty()) {
                rememberPairedPeer(
                    deviceId = payload.deviceId,
                    deviceName = payload.deviceName,
                    endpoint = senderEndpoints.first(),
                    extraEndpoints = senderEndpoints.drop(1),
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

                val existingHistoryBuckets =
                    dao
                        .events()
                        .first()
                        .mapTo(HashSet()) { it.song.id to (toEpochMillis(it.event.timestamp) / 2000L) }

                payload.history.forEach { h ->
                    val bucket = h.songId to (h.playedAt / 2000L)
                    if (bucket !in existingHistoryBuckets) {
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
                        val event =
                            Event(
                                songId = h.songId,
                                timestamp = toLocalDateTime(h.playedAt),
                                playTime = h.playTimeMs.coerceAtLeast(0),
                                playTimeKnown = h.playTimeMs > 0,
                                source = "LOCAL",
                            )
                        val eventId = dao.insert(event)
                        if (eventId > 0) {
                            val artistsList =
                                h.artistsText
                                    .split(", ")
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                            val songDuration =
                                dao
                                    .getSongById(h.songId)
                                    ?.song
                                    ?.duration
                                    ?.toLong()
                            dao.insert(
                                HistorySnapshot(
                                    eventId = eventId,
                                    title = h.title,
                                    artists = h.artistsText,
                                    album = h.albumText,
                                    duration = songDuration,
                                    thumbnailUrl = h.thumbnailUrl,
                                    remoteFeedbackToken = null,
                                    artistNamesJson = json.encodeToString(artistsList),
                                    albumId = null,
                                ),
                            )
                            existingHistoryBuckets.add(bucket)
                            historyCount++
                        }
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

            if (payload.downloadedSongIds.isNotEmpty() && onDownloadedFileReceived == null) {
                onDownloadsDiscovered(payload.downloadedSongIds)
            }
            if (historyCount > 0 || songsCount > 0) {
                _historySyncRevision.value += 1L
                onHistorySynced?.invoke()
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
                AuthManager().restorePersistedSession()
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
        extraEndpoints: List<String> = emptyList(),
    ): Result<CrossDeviceSyncResult> =
        withContext(Dispatchers.Default) {
            if (_isSyncing.value) {
                return@withContext Result.failure(IllegalStateException("Sync already in progress"))
            }
            _isSyncing.value = true
            val normalized = normalizeEndpoint(peerEndpoint)
            val displayTarget = normalized.ifBlank { peerEndpoint }
            try {
                _syncProgress.value =
                    SyncProgress(
                        active = true,
                        peerName = displayTarget,
                        stage = "Preparing library, history, and settings…",
                        fraction = 0.10f,
                    )
                val candidates = candidateEndpoints(peerEndpoint, extraEndpoints)
                if (candidates.isEmpty()) {
                    throw IllegalArgumentException("Enter a valid device IP address or scan QR code.")
                }
                val localPayload = exportPayload(database, deviceId, deviceName, downloadedIds)
                val bodyJson = json.encodeToString(localPayload)

                _syncProgress.value =
                    SyncProgress(
                        active = true,
                        peerName = displayTarget,
                        stage = "Connecting & exchanging metadata…",
                        detail =
                            "${localPayload.songs.size} songs • ${localPayload.playlists.size} playlists • " +
                                "${localPayload.history.size} history",
                        fraction = 0.25f,
                    )
                var connectedEndpoint: String? = null
                var responseText: String? = null
                var lastFailure: Throwable? = null
                for (baseUrl in candidates) {
                    val result =
                        runCatching {
                            val response =
                                httpClient.post("$baseUrl/sync/v1") {
                                    contentType(ContentType.Application.Json)
                                    setBody(bodyJson)
                                }
                            if (response.status.value !in 200..299) {
                                error("HTTP ${response.status.value}")
                            }
                            response.bodyAsText()
                        }
                    if (result.isSuccess) {
                        connectedEndpoint = baseUrl
                        responseText = result.getOrThrow()
                        break
                    } else {
                        lastFailure = result.exceptionOrNull()
                    }
                }
                val finalResponseText =
                    responseText
                        ?: throw IllegalStateException(
                            "Could not reach $displayTarget. Make sure both devices are on the same Wi-Fi or Tailscale and the app is open.",
                            lastFailure,
                        )
                val peerPayload = json.decodeFromString<CrossDeviceSyncPayload>(finalResponseText)
                val peerLabel = peerPayload.deviceName.ifBlank { displayTarget }

                _syncProgress.value =
                    SyncProgress(
                        active = true,
                        peerName = peerLabel,
                        stage = "Merging library & history…",
                        detail =
                            "${peerPayload.songs.size} songs • ${peerPayload.playlists.size} playlists • " +
                                "${peerPayload.history.size} history",
                        fraction = 0.45f,
                    )
                val mergeResult = mergePayload(database, peerPayload)

                val localDownloadedSet = downloadedIds.toSet()
                val peerDownloadedSet = peerPayload.downloadedSongIds.toSet()
                val toPull =
                    if (onDownloadedFileReceived != null) {
                        peerPayload.downloadedSongIds.filterNot { it in localDownloadedSet }.distinct()
                    } else {
                        emptyList()
                    }
                val toPush =
                    if (localAudioFileProvider != null) {
                        downloadedIds.filterNot { it in peerDownloadedSet }.distinct()
                    } else {
                        emptyList()
                    }
                val totalTransferCount = toPull.size + toPush.size
                var filesTransferred = 0
                var bytesTransferred = 0L

                if (totalTransferCount > 0 && connectedEndpoint != null) {
                    val peerSongsById = peerPayload.songs.associateBy { it.id }
                    val localSongsById = localPayload.songs.associateBy { it.id }
                    var index = 0

                    for (songId in toPull) {
                        index++
                        val syncSong = peerSongsById[songId]
                        val title = syncSong?.title ?: songId
                        _syncProgress.value =
                            SyncProgress(
                                active = true,
                                peerName = peerLabel,
                                stage = "Receiving downloaded files ($index/$totalTransferCount)…",
                                detail = title,
                                fraction = 0.50f + (0.45f * index / totalTransferCount),
                                currentFileIndex = index,
                                totalFiles = totalTransferCount,
                                currentFileName = title,
                                bytesTransferred = bytesTransferred,
                                filesTransferred = filesTransferred,
                            )
                        runCatching {
                            val fileResp = httpClient.get("$connectedEndpoint/sync/v1/file/${songId.encodeURLPathPart()}")
                            if (fileResp.status.value in 200..299) {
                                val bytes = fileResp.body<ByteArray>()
                                val mimeType = fileResp.headers["X-Sync-Mime-Type"]
                                val songItem =
                                    database.dao().getSongById(songId)?.toSongItem()
                                        ?: syncSong?.toSongItem()
                                        ?: SongItem(id = songId, title = title, thumbnail = null, artists = emptyList(), album = null)
                                if (onDownloadedFileReceived?.invoke(songItem, bytes, mimeType) == true) {
                                    filesTransferred++
                                    bytesTransferred += bytes.size.toLong()
                                }
                            }
                        }
                    }

                    for (songId in toPush) {
                        index++
                        val syncSong = localSongsById[songId]
                        val title = syncSong?.title ?: songId
                        _syncProgress.value =
                            SyncProgress(
                                active = true,
                                peerName = peerLabel,
                                stage = "Sending downloaded files ($index/$totalTransferCount)…",
                                detail = title,
                                fraction = 0.50f + (0.45f * index / totalTransferCount),
                                currentFileIndex = index,
                                totalFiles = totalTransferCount,
                                currentFileName = title,
                                bytesTransferred = bytesTransferred,
                                filesTransferred = filesTransferred,
                            )
                        runCatching {
                            val file = localAudioFileProvider?.invoke(songId) ?: return@runCatching
                            val pushResp =
                                httpClient.post("$connectedEndpoint/sync/v1/file/${songId.encodeURLPathPart()}") {
                                    header("X-Sync-Mime-Type", file.mimeType)
                                    header("X-Sync-Song-Title", title)
                                    header("X-Sync-Song-Artists", syncSong?.artistsText.orEmpty())
                                    setBody(file.bytes)
                                }
                            if (pushResp.status.value in 200..299) {
                                filesTransferred++
                                bytesTransferred += file.bytes.size.toLong()
                            }
                        }
                    }
                }

                val finalResult =
                    mergeResult.copy(
                        filesTransferred = filesTransferred,
                        bytesTransferred = bytesTransferred,
                    )

                rememberPairedPeer(
                    deviceId = peerPayload.deviceId,
                    deviceName = peerPayload.deviceName,
                    endpoint = connectedEndpoint ?: normalized,
                    extraEndpoints = listOfNotNull(peerPayload.senderEndpoint) + peerPayload.senderEndpoints,
                )

                _syncProgress.value =
                    SyncProgress(
                        active = false,
                        peerName = peerLabel,
                        stage = "Sync complete",
                        detail =
                            "${finalResult.songsMerged} songs • ${finalResult.playlistsMerged} playlists • " +
                                "${finalResult.historyMerged} history • $filesTransferred files",
                        fraction = 1f,
                        currentFileIndex = totalTransferCount,
                        totalFiles = totalTransferCount,
                        bytesTransferred = bytesTransferred,
                        filesTransferred = filesTransferred,
                    )
                _lastSyncResult.value = finalResult
                Result.success(finalResult)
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

    suspend fun syncAllPairedPeers(): CrossDeviceSyncResult {
        val db = localDatabaseProvider?.invoke() ?: return CrossDeviceSyncResult(isSuccess = false, errorMessage = "Database unavailable")
        val peers = _pairedPeers.value
        if (peers.isEmpty()) return CrossDeviceSyncResult(isSuccess = false, errorMessage = "No paired sync devices")

        val downloaded = localDownloadsProvider?.invoke().orEmpty()
        var totalSongs = 0
        var totalPlaylists = 0
        var totalHistory = 0
        var totalDownloads = 0
        var totalFiles = 0
        var totalBytes = 0L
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
                    extraEndpoints = peer.endpoints,
                )
            result
                .onSuccess { res ->
                    anySuccess = true
                    totalSongs += res.songsMerged
                    totalPlaylists += res.playlistsMerged
                    totalHistory += res.historyMerged
                    totalDownloads += res.downloadsQueued
                    totalFiles += res.filesTransferred
                    totalBytes += res.bytesTransferred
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
                filesTransferred = totalFiles,
                bytesTransferred = totalBytes,
                isSuccess = anySuccess,
                errorMessage = if (anySuccess) null else (lastError ?: "Sync failed"),
            )
        _lastSyncResult.value = aggregated
        return aggregated
    }

    fun updateIncomingFileProgress(
        peerLabel: String,
        songTitle: String,
        bytesSize: Long,
    ) {
        val current = _syncProgress.value
        val newFiles = current.filesTransferred + 1
        val newBytes = current.bytesTransferred + bytesSize
        _syncProgress.value =
            current.copy(
                active = true,
                peerName = peerLabel,
                stage = "Receiving file ($newFiles)…",
                detail = songTitle,
                filesTransferred = newFiles,
                bytesTransferred = newBytes,
            )
    }

    suspend fun handleIncomingSync(
        incomingJson: String,
        database: MusicDatabase,
        deviceId: String,
        deviceName: String,
        downloadedIds: List<String> = emptyList(),
    ): String =
        withContext(Dispatchers.Default) {
            val peerPayload = json.decodeFromString<CrossDeviceSyncPayload>(incomingJson)
            val peerLabel = peerPayload.deviceName.ifBlank { peerPayload.deviceId }
            _syncProgress.value =
                SyncProgress(
                    active = true,
                    peerName = peerLabel,
                    stage = "Receiving sync from $peerLabel…",
                    detail =
                        "${peerPayload.songs.size} songs • ${peerPayload.playlists.size} playlists • " +
                            "${peerPayload.history.size} history",
                    fraction = 0.4f,
                )
            val result = mergePayload(database, peerPayload)
            val responsePayload = exportPayload(database, deviceId, deviceName, downloadedIds)
            _lastSyncResult.value = result
            _syncProgress.value =
                SyncProgress(
                    active = false,
                    peerName = peerLabel,
                    stage = "Sync complete",
                    detail = "${result.songsMerged} songs • ${result.playlistsMerged} playlists • ${result.historyMerged} history",
                    fraction = 1f,
                )
            json.encodeToString(responsePayload)
        }

    private fun SyncSong.toSongItem(): SongItem =
        SongItem(
            id = id,
            title = title,
            thumbnail = thumbnailUrl,
            artists =
                artistsText
                    .split(", ")
                    .filter { it.isNotBlank() }
                    .map { ArtistTiny(id = null, name = it) },
            album = albumText?.let { AlbumTiny(id = null, name = it) },
            duration = durationSeconds?.toLong(),
        )

    private fun toLocalDateTime(epochMillis: Long): LocalDateTime =
        Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault())

    private fun toEpochMillis(dateTime: LocalDateTime): Long = dateTime.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()
}
