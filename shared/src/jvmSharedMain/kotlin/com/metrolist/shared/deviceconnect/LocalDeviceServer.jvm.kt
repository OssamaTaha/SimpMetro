/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * JVM local WebSocket server for DeviceConnect.
 */

package com.metrolist.shared.deviceconnect

import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.sync.CrossDeviceSyncEngine
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.application.serverConfig
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.utils.io.toByteArray
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking

actual class LocalDeviceServer {
    private val lock = Any()
    private var engine: EmbeddedServer<*, *>? = null
    private var serverScope: CoroutineScope? = null

    @Volatile
    private var generation = 0L

    actual fun start(
        port: Int,
        onFailure: (Throwable) -> Unit,
        onChannel: suspend (DeviceChannel) -> Unit,
    ): Int {
        stop()
        val currentGeneration = synchronized(lock) { ++generation }
        val scope =
            CoroutineScope(
                SupervisorJob() +
                    CoroutineExceptionHandler { _, error ->
                        if (generation == currentGeneration) onFailure(error)
                    },
            )
        val config =
            serverConfig {
                parentCoroutineContext = scope.coroutineContext
                developmentMode = false
                watchPaths = emptyList()
                module {
                    install(WebSockets) { maxFrameSize = DEVICE_CONNECT_MAX_FRAME_BYTES }
                    routing {
                        webSocket("/connect") {
                            val channel = ServerDeviceChannel(this)
                            if (!isDeviceConnectAllowedClientAddress(channel.remoteHost)) {
                                channel.close()
                                return@webSocket
                            }
                            onChannel(channel)
                        }
                        post("/sync/v1") {
                            val clientAddress = call.request.local.remoteAddress
                            if (!isDeviceConnectAllowedClientAddress(clientAddress)) {
                                call.respond(HttpStatusCode.Forbidden, "Forbidden")
                                return@post
                            }
                            val incomingText = call.receiveText()
                            val db = CrossDeviceSyncEngine.localDatabaseProvider?.invoke()
                            if (db == null) {
                                call.respond(HttpStatusCode.ServiceUnavailable, "Database unavailable")
                                return@post
                            }
                            val downloaded = CrossDeviceSyncEngine.localDownloadsProvider?.invoke().orEmpty()
                            val responseText =
                                CrossDeviceSyncEngine.handleIncomingSync(
                                    incomingJson = incomingText,
                                    database = db,
                                    deviceId = Settings.shared.deviceConnectDeviceId,
                                    deviceName = Settings.shared.deviceConnectDeviceName,
                                    downloadedIds = downloaded,
                                )
                            call.respondText(responseText, ContentType.Application.Json)
                        }
                        get("/sync/v1/file/{songId}") {
                            val clientAddress = call.request.local.remoteAddress
                            if (!isDeviceConnectAllowedClientAddress(clientAddress)) {
                                call.respond(HttpStatusCode.Forbidden, "Forbidden")
                                return@get
                            }
                            val songId = call.parameters["songId"]?.takeIf { it.isNotBlank() }
                            if (songId == null) {
                                call.respond(HttpStatusCode.BadRequest, "Missing songId")
                                return@get
                            }
                            val file = CrossDeviceSyncEngine.localAudioFileProvider?.invoke(songId)
                            if (file == null) {
                                call.respond(HttpStatusCode.NotFound, "File not available")
                                return@get
                            }
                            call.response.header("X-Sync-Mime-Type", file.mimeType)
                            call.respondBytes(
                                file.bytes,
                                runCatching { ContentType.parse(file.mimeType) }.getOrDefault(ContentType.Application.OctetStream),
                            )
                        }
                        post("/sync/v1/file/{songId}") {
                            val clientAddress = call.request.local.remoteAddress
                            if (!isDeviceConnectAllowedClientAddress(clientAddress)) {
                                call.respond(HttpStatusCode.Forbidden, "Forbidden")
                                return@post
                            }
                            val songId = call.parameters["songId"]?.takeIf { it.isNotBlank() }
                            if (songId == null) {
                                call.respond(HttpStatusCode.BadRequest, "Missing songId")
                                return@post
                            }
                            val db = CrossDeviceSyncEngine.localDatabaseProvider?.invoke()
                            val handler = CrossDeviceSyncEngine.onDownloadedFileReceived
                            if (db == null || handler == null) {
                                call.respond(HttpStatusCode.ServiceUnavailable, "File receiver unavailable")
                                return@post
                            }
                            val mimeType = call.request.headers["X-Sync-Mime-Type"]
                            val title = call.request.headers["X-Sync-Song-Title"] ?: songId
                            val artists =
                                call.request.headers["X-Sync-Song-Artists"]
                                    .orEmpty()
                                    .split(", ")
                                    .filter { it.isNotBlank() }
                                    .map { ArtistTiny(id = null, name = it) }
                            val song =
                                db.dao().getSongById(songId)?.toSongItem()
                                    ?: SongItem(id = songId, title = title, thumbnail = null, artists = artists, album = null)
                            val bytes = call.receiveChannel().toByteArray()
                            val saved = handler(song, bytes, mimeType)
                            if (saved) {
                                CrossDeviceSyncEngine.updateIncomingFileProgress("Peer", song.title, bytes.size.toLong())
                                call.respond(HttpStatusCode.OK, "Saved")
                            } else {
                                call.respond(HttpStatusCode.InternalServerError, "Failed to save file")
                            }
                        }
                    }
                }
            }
        val server =
            embeddedServer(CIO, config) {
                connector {
                    host = "::"
                    this.port = port
                }
            }
        try {
            server.start(wait = false)
            val actualPort =
                runBlocking {
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port
                }
            synchronized(lock) {
                check(generation == currentGeneration) { "Server start was cancelled." }
                engine = server
                serverScope = scope
            }
            return actualPort
        } catch (error: Throwable) {
            synchronized(lock) {
                if (generation == currentGeneration) generation++
            }
            runCatching { server.stop(0, 0) }
            scope.cancel()
            throw error
        }
    }

    actual fun stop() {
        val (stoppingEngine, stoppingScope) =
            synchronized(lock) {
                generation++
                (engine to serverScope).also {
                    engine = null
                    serverScope = null
                }
            }
        try {
            stoppingEngine?.stop(1000, 2000)
        } finally {
            stoppingScope?.cancel()
        }
    }

    private class ServerDeviceChannel(
        private val session: DefaultWebSocketServerSession,
    ) : DeviceChannel {
        override val remoteHost: String? =
            runCatching { session.call.request.local.remoteAddress }.getOrNull()

        override val incoming =
            flow {
                session.incoming.consumeEach { frame ->
                    if (frame is Frame.Text) emit(frame.readText())
                }
            }

        override suspend fun send(text: String) {
            session.send(Frame.Text(text))
        }

        override suspend fun close() {
            runCatching { session.close() }
        }
    }
}
