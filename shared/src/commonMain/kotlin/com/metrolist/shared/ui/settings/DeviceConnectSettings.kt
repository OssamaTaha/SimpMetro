/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.metrolist.shared.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.shared.deviceconnect.DcSyncState
import com.metrolist.shared.deviceconnect.DeviceConnectDirectConnection
import com.metrolist.shared.deviceconnect.DeviceConnectManager
import com.metrolist.shared.deviceconnect.DeviceConnectPlaybackStatus
import com.metrolist.shared.deviceconnect.deviceConnectDeviceMetadata
import com.metrolist.shared.deviceconnect.deviceConnectPeerStatus
import com.metrolist.shared.generated.resources.*
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.sync.CrossDeviceSyncEngine
import com.metrolist.shared.ui.components.QrCodeView
import com.metrolist.shared.ui.icons.MetrolistIcons
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

data class DeviceConnectSettingsHost(
    val state: StateFlow<DeviceConnectManager.State>,
    val playbackState: StateFlow<DcSyncState>,
    val permissionRequired: Boolean = false,
    val onEnabledChange: (Boolean) -> Unit,
    val onRequestPermission: () -> Unit = {},
    val onUpdateName: (String) -> Unit,
    val onRescan: () -> Unit,
    val onConnectDirect: (String) -> Unit,
    val onPair: (String) -> Unit,
    val onCancelPairing: (String) -> Unit,
    val onForget: (String) -> Unit,
    val onScanQr: (((String) -> Unit) -> Unit)? = null,
    val onPasteAddress: (() -> String?)? = null,
)

@Composable
@NonRestartableComposable
internal fun SettingsUiRegistryBuilder.deviceConnectPage(host: DeviceConnectSettingsHost) {
    // State changes must rebuild the registry that owns these rows.
    val state by host.state.collectAsState()
    val playbackState by host.playbackState.collectAsState()
    val enabled = Settings.shared.deviceConnectEnabled
    val uniquePeers = state.peers.distinctBy { it.id }
    val pairedIds = state.pairedDevices.mapTo(mutableSetOf()) { it.deviceId }
    val visiblePeerIds = uniquePeers.mapTo(mutableSetOf()) { it.id }
    val offlinePairedDevices = state.pairedDevices.distinctBy { it.deviceId }.filterNot { it.deviceId in visiblePeerIds }

    page(
        id = SettingsPageId.DEVICE_CONNECT,
        title = stringResource(Res.string.device_connect_title),
        subtitle = settingsPageSubtitle(stringResource(Res.string.settings_device_connect_overview), integrationStatus(enabled)),
        icon = MetrolistIcons.Outlined.AccountTree,
        tone = SettingsTone.BLUE,
    ) {
        group("deviceConnectMaster", "") {
            switch(
                id = "deviceConnectEnabled",
                title = stringResource(Res.string.device_connect_enable),
                checked = enabled,
                description = stringResource(Res.string.device_connect_summary),
                onCheckedChange = host.onEnabledChange,
            )
        }
        group("deviceConnectSettings", stringResource(Res.string.settings), enabled = enabled) {
            text(
                id = "deviceConnectName",
                title = stringResource(Res.string.device_connect_name_label),
                description = Settings.shared.deviceConnectDeviceName.ifBlank { state.localDeviceName },
                value = Settings.shared.deviceConnectDeviceName,
                placeholder = stringResource(Res.string.device_connect_name_hint),
            ) { host.onUpdateName(it.trim()) }
            if (state.serverRunning) {
                action(
                    id = "deviceConnectThisDevice",
                    title = stringResource(Res.string.device_connect_this_device_label),
                    description = deviceConnectDeviceMetadata(state.localDeviceType),
                    enabled = false,
                ) {}
            }
            if (host.permissionRequired) {
                action(
                    id = "deviceConnectPermission",
                    title = stringResource(Res.string.device_connect_grant_permission),
                    description = stringResource(Res.string.device_connect_permission_needed),
                    onClick = host.onRequestPermission,
                )
            }
            if (state.serverFailed) {
                action(
                    id = "deviceConnectRetry",
                    title = stringResource(Res.string.retry),
                    description = stringResource(Res.string.device_connect_server_failed),
                ) { host.onEnabledChange(true) }
            }
            action(
                id = "deviceConnectRescan",
                title = stringResource(Res.string.device_connect_rescan),
                description = if (state.discoveryFailed) stringResource(Res.string.device_connect_discovery_failed) else null,
                enabled = state.serverRunning,
                onClick = host.onRescan,
            )
            if (playbackState.error != null || (playbackState.sessionId != null && !playbackState.playbackAvailable)) {
                custom("deviceConnectPlaybackStatus", stringResource(Res.string.device_connect_title)) {
                    Column(Modifier.padding(16.dp)) { DeviceConnectPlaybackStatus(playbackState) }
                }
            }
            if (uniquePeers.isEmpty() && offlinePairedDevices.isEmpty() && !state.serverFailed && !state.discoveryFailed) {
                action(
                    id = "deviceConnectNoDevices",
                    title = stringResource(Res.string.device_connect_no_devices),
                    enabled = false,
                ) {}
            }
            uniquePeers.forEach { peer ->
                val paired = peer.id in pairedIds
                val pairingRequest = state.pairingRequests.firstOrNull { it.deviceId == peer.id }
                val status =
                    deviceConnectPeerStatus(
                        peer,
                        paired,
                        pairingRequest,
                        showConnected = true,
                        showAvailable =
                            peer.state != DeviceConnectManager.PeerState.DISCONNECTED,
                    )
                action(
                    id = "deviceConnectPeer:${peer.id}",
                    title = peer.name.ifBlank { peer.id },
                    description =
                        stringResource(
                            Res.string.device_connect_peer_details,
                            deviceConnectDeviceMetadata(peer.deviceType, peer.model),
                            status,
                        ),
                    valueLabel = stringResource(if (paired) Res.string.device_connect_forget else Res.string.device_connect_pair),
                    enabled =
                        paired || (
                            pairingRequest == null && peer.state != DeviceConnectManager.PeerState.CONNECTING &&
                                peer.state != DeviceConnectManager.PeerState.HANDSHAKING &&
                                peer.state != DeviceConnectManager.PeerState.CONNECTED &&
                                peer.state != DeviceConnectManager.PeerState.DISCONNECTED &&
                                peer.state != DeviceConnectManager.PeerState.ACCOUNT_MISMATCH
                        ),
                    confirmationMessage = if (paired) stringResource(Res.string.device_connect_forget_message) else null,
                ) {
                    if (paired) host.onForget(peer.id) else host.onPair(peer.id)
                }
                if (pairingRequest != null) {
                    action(
                        id = "deviceConnectCancel:${peer.id}",
                        title = stringResource(Res.string.cancel),
                        description = peer.name.ifBlank { peer.id },
                    ) { host.onCancelPairing(pairingRequest.requestId) }
                }
            }
            offlinePairedDevices.forEach { device ->
                action(
                    id = "deviceConnectOffline:${device.deviceId}",
                    title = device.deviceName.ifBlank { device.deviceId },
                    description =
                        stringResource(
                            Res.string.device_connect_peer_details,
                            deviceConnectDeviceMetadata(device.deviceType, device.model),
                            stringResource(Res.string.device_connect_offline),
                        ),
                    valueLabel = stringResource(Res.string.device_connect_forget),
                    confirmationMessage = stringResource(Res.string.device_connect_forget_message),
                ) { host.onForget(device.deviceId) }
            }
        }
        group("librarySyncGroup", stringResource(Res.string.library_sync)) {
            val syncResult by CrossDeviceSyncEngine.lastSyncResult.collectAsState()
            val isSyncing by CrossDeviceSyncEngine.isSyncing.collectAsState()
            val syncProgress by CrossDeviceSyncEngine.syncProgress.collectAsState()
            val pairedSyncPeers by CrossDeviceSyncEngine.pairedPeers.collectAsState()

            var syncAddressInput by remember { mutableStateOf("") }
            var syncSecretInput by remember { mutableStateOf("") }
            var showQrCode by remember { mutableStateOf(false) }
            val syncScope = rememberCoroutineScope()
            val localSyncSecret = remember { CrossDeviceSyncEngine.localSyncSecret() }
            LaunchedEffect(Unit) {
                CrossDeviceSyncEngine.onSyncServerNeeded?.invoke()
            }

            LaunchedEffect(uniquePeers, state.pairedDevices) {
                uniquePeers.forEach { peer ->
                    if (peer.host.isNotBlank() && peer.id in pairedIds) {
                        CrossDeviceSyncEngine.rememberPairedPeer(
                            deviceId = peer.id,
                            deviceName = peer.name.ifBlank { peer.id },
                            endpoint = formatSyncEndpoint(peer.host, peer.port),
                        )
                    }
                }
            }

            val discoveredSyncPeers =
                uniquePeers.filter { peer ->
                    peer.host.isNotBlank() && pairedSyncPeers.none { it.deviceId == peer.id }
                }

            switch(
                id = "autoSyncPairedDevices",
                title = stringResource(Res.string.library_sync_auto_sync),
                description = stringResource(Res.string.library_sync_auto_sync_desc),
                checked = Settings.shared.autoSyncPairedDevices,
            ) {
                Settings.shared.autoSyncPairedDevices = it
            }

            fun triggerSync(
                endpoint: String,
                secret: String = syncSecretInput,
            ) {
                val db = CrossDeviceSyncEngine.localDatabaseProvider?.invoke() ?: return
                Settings.shared.crossDeviceSyncEnabled = true
                CrossDeviceSyncEngine.onSyncServerNeeded?.invoke()
                syncScope.launch {
                    val downloaded = CrossDeviceSyncEngine.localDownloadsProvider?.invoke().orEmpty()
                    CrossDeviceSyncEngine.syncWithPeer(
                        peerEndpoint = endpoint,
                        database = db,
                        deviceId = Settings.shared.deviceConnectDeviceId,
                        deviceName = Settings.shared.deviceConnectDeviceName,
                        downloadedIds = downloaded,
                        manualSecret = secret,
                    )
                }
            }

            custom("librarySyncCustomDirect", stringResource(Res.string.library_sync)) {
                val localEndpoints =
                    remember(state.serverRunning, uniquePeers) {
                        CrossDeviceSyncEngine.localEndpointsProvider?.invoke().orEmpty()
                    }
                val primaryEndpoint = localEndpoints.firstOrNull()
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(Res.string.library_sync_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (primaryEndpoint != null) {
                        Text(
                            stringResource(Res.string.library_sync_host_address, primaryEndpoint),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            "Sync key: $localSyncSecret",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (localEndpoints.size > 1) {
                            Text(
                                stringResource(
                                    Res.string.library_sync_other_ips,
                                    localEndpoints.drop(1).joinToString(", "),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    val canSyncNow =
                        !isSyncing &&
                            (
                                pairedSyncPeers.isNotEmpty() ||
                                    discoveredSyncPeers.isNotEmpty() ||
                                    syncAddressInput.isNotBlank()
                            )
                    Button(
                        onClick = {
                            when {
                                pairedSyncPeers.isNotEmpty() ->
                                    syncScope.launch { CrossDeviceSyncEngine.syncAllPairedPeers() }
                                syncAddressInput.isNotBlank() ->
                                    triggerSync(syncAddressInput)
                                discoveredSyncPeers.isNotEmpty() -> {
                                    val firstPeer = discoveredSyncPeers.first()
                                    triggerSync(formatSyncEndpoint(firstPeer.host, firstPeer.port))
                                }
                            }
                        },
                        enabled = canSyncNow,
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(
                            if (isSyncing) {
                                stringResource(Res.string.library_sync_syncing)
                            } else {
                                stringResource(Res.string.library_sync_rerun)
                            },
                        )
                    }

                    if (isSyncing || syncProgress.active) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            LinearProgressIndicator(
                                progress = { syncProgress.fraction.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "${syncProgress.stage} (${(syncProgress.fraction * 100).toInt()}%)",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (syncProgress.detail.isNotBlank() || syncProgress.bytesTransferred > 0L) {
                                val bytesText =
                                    if (syncProgress.bytesTransferred > 0L) {
                                        val mb = syncProgress.bytesTransferred / (1024.0 * 1024.0)
                                        " • ${((mb * 10).toInt() / 10.0)} MB"
                                    } else {
                                        ""
                                    }
                                Text(
                                    "${syncProgress.detail}$bytesText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (pairedSyncPeers.isNotEmpty() || discoveredSyncPeers.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                        Text(
                            stringResource(Res.string.library_sync_paired_devices),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        pairedSyncPeers.forEach { peer ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        peer.deviceName.ifBlank { peer.endpoint },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        peer.endpoint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = { triggerSync(peer.endpoint) },
                                        enabled = !isSyncing,
                                        shapes = ButtonDefaults.shapes(),
                                    ) {
                                        Text(stringResource(Res.string.library_sync_sync_device), maxLines = 1)
                                    }
                                    TextButton(
                                        onClick = { CrossDeviceSyncEngine.forgetPairedPeer(peer.deviceId) },
                                        enabled = !isSyncing,
                                    ) {
                                        Text(stringResource(Res.string.device_connect_forget), maxLines = 1)
                                    }
                                }
                            }
                        }
                        discoveredSyncPeers.forEach { peer ->
                            val peerEndpoint = formatSyncEndpoint(peer.host, peer.port)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        peer.name.ifBlank { peer.id },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        peerEndpoint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(
                                    onClick = { triggerSync(peerEndpoint) },
                                    enabled = !isSyncing,
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Text(stringResource(Res.string.library_sync_sync_device), maxLines = 1)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (host.onScanQr != null) {
                            Button(
                                onClick = {
                                    host.onScanQr.invoke { decoded ->
                                        syncAddressInput = decoded
                                        triggerSync(decoded)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Text(stringResource(Res.string.library_sync_scan_qr), maxLines = 1)
                            }
                        }
                        if (host.onPasteAddress != null) {
                            Button(
                                onClick = {
                                    host.onPasteAddress.invoke()?.let { syncAddressInput = it }
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Text(stringResource(Res.string.library_sync_paste), maxLines = 1)
                            }
                        }
                        if (primaryEndpoint != null) {
                            Button(
                                onClick = { showQrCode = !showQrCode },
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Text(
                                    if (showQrCode) {
                                        stringResource(Res.string.library_sync_hide_qr)
                                    } else {
                                        stringResource(Res.string.library_sync_show_qr)
                                    },
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    if (showQrCode && primaryEndpoint != null) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            QrCodeView(content = CrossDeviceSyncEngine.buildShareableSyncUri(primaryEndpoint), sizeDp = 180.dp)
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                    Text(
                        stringResource(Res.string.library_sync_peer_address),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    OutlinedTextField(
                        value = syncAddressInput,
                        onValueChange = { syncAddressInput = it },
                        placeholder = { Text(stringResource(Res.string.library_sync_peer_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = syncSecretInput,
                        onValueChange = { syncSecretInput = it },
                        placeholder = { Text("Peer sync key (included automatically in QR)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { triggerSync(syncAddressInput, syncSecretInput) },
                        enabled = syncAddressInput.isNotBlank() && !isSyncing,
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(
                            if (isSyncing) {
                                stringResource(Res.string.library_sync_syncing)
                            } else {
                                stringResource(Res.string.library_sync_connect_and_sync)
                            },
                        )
                    }
                    syncResult?.let { res ->
                        if (res.isSuccess) {
                            val mb = res.bytesTransferred / (1024.0 * 1024.0)
                            val sizeLabel = "${((mb * 10).toInt() / 10.0)} MB"
                            Text(
                                stringResource(
                                    Res.string.library_sync_history_success,
                                    res.songsMerged,
                                    res.playlistsMerged,
                                    res.historyMerged,
                                    res.filesTransferred,
                                    sizeLabel,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        } else {
                            Text(
                                res.errorMessage ?: stringResource(Res.string.library_sync_failed),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
        group("deviceConnectAdvanced", stringResource(Res.string.advanced), enabled = enabled) {
            custom("deviceConnectDirect", stringResource(Res.string.device_connect_direct_title), enabled = state.serverRunning) {
                if (enabled) {
                    Column(Modifier.padding(16.dp)) {
                        if (state.serverRunning) {
                            DeviceConnectDirectConnection(state, host.onConnectDirect)
                        } else {
                            Text(stringResource(Res.string.device_connect_direct_title))
                        }
                    }
                }
            }
            action(
                id = "deviceConnectInfo",
                title = stringResource(Res.string.device_connect_beta),
                description = if (state.anonymous) stringResource(Res.string.device_connect_signed_out_pairing) else null,
                enabled = false,
            ) {}
        }
    }
}

private fun formatSyncEndpoint(
    host: String,
    port: Int,
): String {
    val trimmed = host.trim()
    val formattedHost = if (':' in trimmed && !trimmed.startsWith("[")) "[$trimmed]" else trimmed
    return "http://$formattedHost:$port"
}
