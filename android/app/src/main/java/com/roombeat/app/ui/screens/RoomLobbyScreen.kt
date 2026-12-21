package com.roombeat.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.roombeat.app.network.discovery.DiscoveredRoom
import com.roombeat.app.session.PeerConnectionState
import com.roombeat.app.session.PeerNode
import com.roombeat.app.session.PinGenerator
import com.roombeat.app.session.QrSessionPayload
import com.roombeat.app.ui.components.BeaconStatus
import com.roombeat.app.ui.components.ChannelStripCard
import com.roombeat.app.ui.components.PinEntryKeypad
import com.roombeat.app.ui.components.QrScannerView
import com.roombeat.app.ui.components.RecessedPanel
import com.roombeat.app.ui.components.StatusBeacon
import com.roombeat.app.ui.components.TactileButtonVariant
import com.roombeat.app.ui.components.TactileKeycapButton
import com.roombeat.app.ui.theme.BorderActive
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.ChassisBase
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SignalOrange
import com.roombeat.app.ui.theme.SurfaceElevated
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.SyncRed
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextDim
import com.roombeat.app.ui.theme.TextMuted
import com.roombeat.app.ui.viewmodel.JoinRoomState
import com.roombeat.app.ui.viewmodel.RoomLobbyUiState
import com.roombeat.app.ui.viewmodel.RoomLobbyViewModel
import kotlin.math.roundToInt

private fun speakerCountText(count: Int): String =
    if (count == 1) "1 speaker" else "$count speakers"

private fun isUsableLanAddress(ip: String): Boolean =
    ip.isNotBlank() && !ip.startsWith("127.") && ip != "0.0.0.0"

/**
 * Room Lobby screen for both Host (create room / share code / manage speakers)
 * and Guest (discover nearby rooms / enter 6-digit code / scan QR).
 */
@Composable
fun RoomLobbyScreen(
    viewModel: RoomLobbyViewModel,
    onProceedToSource: () -> Unit = {},
    onLeaveRoom: () -> Unit = {},
    modifier: Modifier = Modifier,
    onRequestCameraPermission: () -> Unit = {},
    onOpenWifiSettings: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()

    RoomLobbyContent(
        uiState = uiState,
        onShowQrModal = { viewModel.setQrModalVisible(true) },
        onDismissQrModal = { viewModel.setQrModalVisible(false) },
        onVolumeChange = { peerId, vol -> viewModel.setPeerVolume(peerId, vol) },
        onMuteToggle = { peerId -> viewModel.togglePeerMute(peerId) },
        onKickPeer = { peerId -> viewModel.kickPeer(peerId) },
        onMasterVolumeChange = { vol -> viewModel.setMasterVolume(vol) },
        onProceedToSource = {
            if (viewModel.proceedToSourceSelection()) {
                onProceedToSource()
            }
        },
        onLeaveRoom = {
            viewModel.leaveRoom()
            onLeaveRoom()
        },
        onPinInputChange = { pin -> viewModel.updatePinInput(pin) },
        onJoinByPin = { pin -> viewModel.joinByPin(pin) },
        onJoinDiscoveredRoom = { room -> viewModel.joinDiscoveredRoom(room) },
        onRefreshDiscovery = { viewModel.refreshDiscovery() },
        onOpenQrScanner = {
            if (uiState.hasCameraPermission) {
                viewModel.setQrScannerVisible(true)
            } else {
                onRequestCameraPermission()
            }
        },
        onCloseQrScanner = { viewModel.setQrScannerVisible(false) },
        onQrCodeScanned = { raw, payload -> viewModel.handleQrCodeScanned(raw, payload) },
        onClearJoinError = { viewModel.clearJoinError() },
        onRequestCameraPermission = onRequestCameraPermission,
        onOpenWifiSettings = onOpenWifiSettings,
        modifier = modifier
    )
}

@Composable
fun RoomLobbyContent(
    uiState: RoomLobbyUiState,
    onShowQrModal: () -> Unit = {},
    onDismissQrModal: () -> Unit = {},
    onVolumeChange: (String, Float) -> Unit = { _, _ -> },
    onMuteToggle: (String) -> Unit = {},
    onKickPeer: (String) -> Unit = {},
    onMasterVolumeChange: (Float) -> Unit = {},
    onProceedToSource: () -> Unit = {},
    onLeaveRoom: () -> Unit = {},
    onPinInputChange: (String) -> Unit = {},
    onJoinByPin: (String) -> Unit = {},
    onJoinDiscoveredRoom: (DiscoveredRoom) -> Unit = {},
    onRefreshDiscovery: () -> Unit = {},
    onOpenQrScanner: () -> Unit = {},
    onCloseQrScanner: () -> Unit = {},
    onQrCodeScanned: (String, QrSessionPayload?) -> Unit = { _, _ -> },
    onClearJoinError: () -> Unit = {},
    onRequestCameraPermission: () -> Unit = {},
    onOpenWifiSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val showJoinBrowser = !uiState.isHost && uiState.joinState != JoinRoomState.JOINED

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ChassisBase)
    ) {
        if (showJoinBrowser) {
            JoinRoomContent(
                uiState = uiState,
                onLeaveRoom = onLeaveRoom,
                onPinInputChange = onPinInputChange,
                onJoinByPin = onJoinByPin,
                onJoinDiscoveredRoom = onJoinDiscoveredRoom,
                onRefreshDiscovery = onRefreshDiscovery,
                onOpenQrScanner = onOpenQrScanner,
                onClearJoinError = onClearJoinError,
                onOpenWifiSettings = onOpenWifiSettings
            )
        } else {
            ConnectedLobbyContent(
                uiState = uiState,
                onShowQrModal = onShowQrModal,
                onVolumeChange = onVolumeChange,
                onMuteToggle = onMuteToggle,
                onKickPeer = onKickPeer,
                onMasterVolumeChange = onMasterVolumeChange,
                onProceedToSource = onProceedToSource,
                onLeaveRoom = onLeaveRoom,
                onOpenWifiSettings = onOpenWifiSettings
            )
        }

        // High-Contrast QR Code Modal (Host)
        if (uiState.isQrModalVisible) {
            QrCodeDialog(
                uiState = uiState,
                onDismiss = onDismissQrModal
            )
        }

        // In-App QR Scanner Overlay (Guest)
        if (uiState.isQrScannerVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ChassisBase)
            ) {
                if (uiState.hasCameraPermission) {
                    QrScannerView(
                        onQrCodeScanned = onQrCodeScanned,
                        isLocked = uiState.joinState == JoinRoomState.CONNECTING || uiState.joinState == JoinRoomState.JOINED
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)
                    ) {
                        Text(
                            text = "Camera access needed",
                            style = RoomBeatTheme.typography.headingMd,
                            color = TextBone,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Allow camera access so RoomBeat can scan the host's room QR code.",
                            fontFamily = GeneralSansFontFamily,
                            fontSize = 14.sp,
                            color = TextMuted,
                            textAlign = TextAlign.Center
                        )
                        TactileKeycapButton(
                            onClick = onRequestCameraPermission,
                            variant = TactileButtonVariant.PRIMARY,
                            cornerRadius = 12.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Allow Camera", maxLines = 1, softWrap = false)
                        }
                    }
                }

                TactileKeycapButton(
                    onClick = onCloseQrScanner,
                    variant = TactileButtonVariant.SURFACE,
                    cornerRadius = 10.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .height(48.dp)
                ) {
                    Text("Close", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun JoinRoomContent(
    uiState: RoomLobbyUiState,
    onLeaveRoom: () -> Unit,
    onPinInputChange: (String) -> Unit,
    onJoinByPin: (String) -> Unit,
    onJoinDiscoveredRoom: (DiscoveredRoom) -> Unit,
    onRefreshDiscovery: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onClearJoinError: () -> Unit,
    onOpenWifiSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ChassisBase)
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfacePanel)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Join Room",
                    style = RoomBeatTheme.typography.displayLg,
                    color = TextBone
                )
                Text(
                    text = when (uiState.joinState) {
                        JoinRoomState.CONNECTING -> "Connecting to room…"
                        JoinRoomState.SCANNING -> "Looking for nearby rooms…"
                        JoinRoomState.ERROR -> "Could not connect"
                        else -> "Find a room on your Wi-Fi"
                    },
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 13.sp,
                    color = when (uiState.joinState) {
                        JoinRoomState.ERROR -> SyncRed
                        JoinRoomState.CONNECTING -> SyncAmber
                        else -> TextMuted
                    }
                )
            }

            TactileKeycapButton(
                onClick = onLeaveRoom,
                variant = TactileButtonVariant.SURFACE,
                cornerRadius = 10.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text("Back", maxLines = 1, softWrap = false)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Wi-Fi / Hotspot Offline Card
            if (!uiState.isNetworkAvailable) {
                WifiOfflineCard(
                    hintMessage = uiState.networkHintMessage
                        ?: "Connect to the same Wi-Fi network or the host's hotspot to find nearby rooms.",
                    onOpenWifiSettings = onOpenWifiSettings
                )
            }

            // Scan QR Action Button
            TactileKeycapButton(
                onClick = onOpenQrScanner,
                variant = TactileButtonVariant.PRIMARY,
                cornerRadius = 12.dp,
                enabled = uiState.joinState != JoinRoomState.CONNECTING,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = "Scan QR Code",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Nearby Rooms Section
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = SurfacePanel,
                border = BorderStroke(1.dp, BorderMilled)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Nearby Rooms",
                                style = RoomBeatTheme.typography.headingMd.copy(fontSize = 17.sp),
                                color = TextBone
                            )
                            if (uiState.isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = SignalOrange
                                )
                            }
                        }

                        TactileKeycapButton(
                            onClick = onRefreshDiscovery,
                            variant = TactileButtonVariant.SURFACE,
                            cornerRadius = 8.dp,
                            enabled = uiState.joinState != JoinRoomState.CONNECTING,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Refresh", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }

                    if (uiState.discoveredRooms.isEmpty()) {
                        RecessedPanel(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 12.dp,
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (uiState.isScanning) {
                                        "Scanning your Wi-Fi…"
                                    } else {
                                        "No nearby rooms found yet"
                                    },
                                    fontFamily = GeneralSansFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = TextBone,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Ask the host to open Create Room on the same Wi-Fi or hotspot, or enter their 6-digit code below.",
                                    fontFamily = GeneralSansFontFamily,
                                    fontSize = 12.sp,
                                    color = TextMuted,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            uiState.discoveredRooms.forEach { room ->
                                NearbyRoomRow(
                                    room = room,
                                    isConnecting = uiState.joinState == JoinRoomState.CONNECTING,
                                    onJoin = { onJoinDiscoveredRoom(room) }
                                )
                            }
                        }
                    }
                }
            }

            // Enter 6-Digit Room Code Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = SurfacePanel,
                border = BorderStroke(
                    1.dp,
                    if (uiState.joinErrorMessage != null) SyncRed.copy(alpha = 0.7f) else BorderMilled
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Enter Room Code",
                        style = RoomBeatTheme.typography.headingMd.copy(fontSize = 17.sp),
                        color = TextBone,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Type the 6-digit code shown on the host's phone.",
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 13.sp,
                        color = TextMuted,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (uiState.joinErrorMessage != null) {
                        Surface(
                            color = SyncRed.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SyncRed.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = uiState.joinErrorMessage,
                                fontFamily = GeneralSansFontFamily,
                                fontSize = 13.sp,
                                color = SyncRed,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }

                    if (uiState.joinState == JoinRoomState.CONNECTING) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = SignalOrange
                            )
                            Text(
                                text = "Connecting to room…",
                                fontFamily = GeneralSansFontFamily,
                                fontSize = 14.sp,
                                color = TextBone
                            )
                        }
                    }

                    PinEntryKeypad(
                        pin = uiState.pinInput,
                        onPinChange = { next ->
                            if (uiState.joinErrorMessage != null) onClearJoinError()
                            onPinInputChange(next)
                        },
                        onPinComplete = { code -> onJoinByPin(code) },
                        isError = uiState.joinState == JoinRoomState.ERROR,
                        enabled = uiState.joinState != JoinRoomState.CONNECTING,
                        onErrorDismissed = {}
                    )
                }
            }
        }
    }
}

@Composable
private fun NearbyRoomRow(
    room: DiscoveredRoom,
    isConnecting: Boolean,
    onJoin: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = SurfaceElevated,
        border = BorderStroke(1.dp, BorderMilled)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = room.displayName,
                    fontFamily = GeneralSansFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = TextBone,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val codePart = if (room.pin.isNotBlank()) {
                    "Code ${PinGenerator.formatForDisplay(room.pin)}"
                } else {
                    "Same Wi-Fi"
                }
                val peerPart = speakerCountText(room.effectivePeerCount + 1)
                Text(
                    text = "$codePart · $peerPart",
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 12.sp,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.size(8.dp))

            TactileKeycapButton(
                onClick = onJoin,
                variant = TactileButtonVariant.PRIMARY,
                cornerRadius = 10.dp,
                enabled = !isConnecting,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text("Join", maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun ConnectedLobbyContent(
    uiState: RoomLobbyUiState,
    onShowQrModal: () -> Unit,
    onVolumeChange: (String, Float) -> Unit,
    onMuteToggle: (String) -> Unit,
    onKickPeer: (String) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onProceedToSource: () -> Unit,
    onLeaveRoom: () -> Unit,
    onOpenWifiSettings: () -> Unit
) {
    val hasValidLan = isUsableLanAddress(uiState.localIp)

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (uiState.isHost) 140.dp else 76.dp)
        ) {
        RoomLobbyHeader(
            uiState = uiState,
            hasValidLan = hasValidLan,
            onShowQr = onShowQrModal,
            onLeaveRoom = onLeaveRoom
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            if (uiState.isHost && !uiState.isNetworkAvailable) {
                item {
                    WifiOfflineCard(
                        hintMessage = uiState.networkHintMessage
                            ?: "Turn on Wi-Fi or Personal Hotspot so nearby phones can join your room.",
                        onOpenWifiSettings = onOpenWifiSettings
                    )
                }
            }

            if (uiState.isHost) {
                item {
                    HostInfoCard(
                        uiState = uiState,
                        hasValidLan = hasValidLan
                    )
                }
            } else {
                item {
                    ClientStatusCard(uiState = uiState)
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Connected Speakers",
                        style = RoomBeatTheme.typography.headingMd.copy(fontSize = 16.sp),
                        color = TextBone
                    )
                    Text(
                        text = speakerCountText(uiState.connectedPeerCount),
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextMuted
                    )
                }
            }

            if (uiState.peers.isEmpty()) {
                item {
                    EmptyPeersCard(isHost = uiState.isHost)
                }
            } else {
                itemsIndexed(
                    items = uiState.peers,
                    key = { _, peer -> peer.id }
                ) { index, peer ->
                    ChannelStripCard(
                        peer = peer,
                        channelTag = "Speaker ${index + 1}",
                        isHostControl = uiState.isHost,
                        onVolumeChange = { vol -> onVolumeChange(peer.id, vol) },
                        onMuteToggle = { onMuteToggle(peer.id) },
                        onKick = if (uiState.isHost) { { onKickPeer(peer.id) } } else null
                    )
                }
            }
        }
    }

    // Sticky Bottom Dock
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.BottomCenter),
        color = SurfaceElevated,
        border = BorderStroke(1.dp, BorderMilled)
    ) {
        if (uiState.isHost) {
            HostMasterControlDock(
                uiState = uiState,
                onMasterVolumeChange = onMasterVolumeChange,
                onProceedToSource = onProceedToSource
            )
        } else {
            ClientStandbyDock()
        }
    }
    }
}

@Composable
private fun WifiOfflineCard(
    hintMessage: String,
    onOpenWifiSettings: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, SyncAmber.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusBeacon(status = BeaconStatus.WARNING, size = 8.dp)
                Text(
                    text = "Connect to Wi-Fi or Hotspot",
                    style = RoomBeatTheme.typography.headingMd.copy(fontSize = 16.sp),
                    color = SyncAmber
                )
            }
            Text(
                text = hintMessage,
                fontFamily = GeneralSansFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = TextMuted
            )
            TactileKeycapButton(
                onClick = onOpenWifiSettings,
                variant = TactileButtonVariant.SURFACE,
                cornerRadius = 10.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Open Wi-Fi Settings", maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun RoomLobbyHeader(
    uiState: RoomLobbyUiState,
    hasValidLan: Boolean,
    onShowQr: () -> Unit,
    onLeaveRoom: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfacePanel)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (uiState.isHost) "Your Room" else "Joined Room",
                    style = RoomBeatTheme.typography.displayLg,
                    color = TextBone,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        uiState.isHost && hasValidLan -> "On Wi-Fi · ${uiState.localIp}"
                        uiState.isHost -> "Waiting for Wi-Fi or Hotspot"
                        hasValidLan -> "Connected to ${uiState.hostName}"
                        else -> "Connecting…"
                    },
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 12.sp,
                    color = if (uiState.isHost && !hasValidLan) SyncAmber else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.size(8.dp))

            TactileKeycapButton(
                onClick = onLeaveRoom,
                variant = TactileButtonVariant.SURFACE,
                cornerRadius = 10.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text(
                    text = if (uiState.isHost) "Close" else "Leave",
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        RecessedPanel(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 12.dp,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Room Code",
                        fontFamily = GeneralSansFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                    Text(
                        text = PinGenerator.formatForDisplay(uiState.roomPin.ifBlank { "------" }),
                        style = RoomBeatTheme.typography.codeXl.copy(fontSize = 32.sp),
                        color = TextBone,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (uiState.isHost) {
                    TactileKeycapButton(
                        onClick = onShowQr,
                        variant = TactileButtonVariant.PRIMARY,
                        cornerRadius = 10.dp,
                        enabled = uiState.isNetworkAvailable && hasValidLan,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Show QR", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun HostInfoCard(
    uiState: RoomLobbyUiState,
    hasValidLan: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, BorderMilled)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "Host · This phone",
                fontFamily = GeneralSansFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = SignalOrange
            )
            Text(
                text = uiState.hostName,
                style = RoomBeatTheme.typography.headingMd,
                color = TextBone,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusBeacon(
                    status = if (hasValidLan && uiState.isNetworkAvailable) BeaconStatus.LOCKED else BeaconStatus.WARNING,
                    size = 7.dp
                )
                Text(
                    text = if (hasValidLan && uiState.isNetworkAvailable) {
                        "Ready for friends to join"
                    } else {
                        "Connect to Wi-Fi or turn on Hotspot"
                    },
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 13.sp,
                    color = if (hasValidLan && uiState.isNetworkAvailable) SyncGreen else SyncAmber
                )
            }
        }
    }
}

@Composable
private fun ClientStatusCard(uiState: RoomLobbyUiState) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, BorderActive)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Connected",
                    fontFamily = GeneralSansFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = SyncGreen
                )
                StatusBeacon(status = BeaconStatus.LOCKED, size = 7.dp)
            }

            Text(
                text = uiState.hostName,
                style = RoomBeatTheme.typography.headingMd,
                color = TextBone
            )

            Text(
                text = "Waiting for the host to pick a song…",
                fontFamily = GeneralSansFontFamily,
                fontSize = 13.sp,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun EmptyPeersCard(isHost: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, BorderMilled)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusBeacon(status = BeaconStatus.CALIBRATING, size = 9.dp)

            Text(
                text = if (isHost) "Waiting for friends to join" else "Only you and the host so far",
                style = RoomBeatTheme.typography.headingMd.copy(fontSize = 18.sp),
                color = TextBone,
                textAlign = TextAlign.Center
            )

            Text(
                text = if (isHost) {
                    "Have friends tap Join Room on the same Wi-Fi or hotspot, then enter your room code or scan your QR code."
                } else {
                    "More phones can join using the same room code above."
                },
                fontFamily = GeneralSansFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = TextMuted,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun HostMasterControlDock(
    uiState: RoomLobbyUiState,
    onMasterVolumeChange: (Float) -> Unit,
    onProceedToSource: () -> Unit
) {
    val volumePercent = (uiState.masterVolume.coerceIn(0f, 1.5f) * 100f).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Room Volume",
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 13.sp,
                    color = TextMuted
                )
                Text(
                    text = "$volumePercent%",
                    style = RoomBeatTheme.typography.codeMd,
                    color = TextBone,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = speakerCountText(uiState.connectedPeerCount),
                fontFamily = GeneralSansFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (uiState.connectedPeerCount > 0) SyncGreen else TextDim
            )
        }

        Slider(
            value = uiState.masterVolume,
            onValueChange = onMasterVolumeChange,
            valueRange = 0.0f..1.5f,
            colors = SliderDefaults.colors(
                thumbColor = SignalOrange,
                activeTrackColor = SignalOrange,
                inactiveTrackColor = SurfaceRecessed
            ),
            modifier = Modifier.fillMaxWidth()
        )

        TactileKeycapButton(
            onClick = onProceedToSource,
            variant = TactileButtonVariant.PRIMARY,
            cornerRadius = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            contentPadding = PaddingValues(vertical = 14.dp)
        ) {
            Text(
                text = "Choose Music",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun ClientStandbyDock() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Ready to listen",
                fontFamily = GeneralSansFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = SyncGreen
            )
            Text(
                text = "Music will start when the host presses Play",
                fontFamily = GeneralSansFontFamily,
                fontSize = 12.sp,
                color = TextMuted
            )
        }

        StatusBeacon(status = BeaconStatus.LOCKED, size = 8.dp)
    }
}

@Composable
private fun QrCodeDialog(
    uiState: RoomLobbyUiState,
    onDismiss: () -> Unit
) {
    val hasValidLan = isUsableLanAddress(uiState.localIp)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = SurfacePanel,
            border = BorderStroke(1.dp, BorderActive),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Scan to Join",
                        style = RoomBeatTheme.typography.headingMd.copy(fontSize = 21.sp),
                        color = TextBone
                    )
                    Text(
                        text = "Open Join Room on another phone and scan this code",
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 12.sp,
                        color = TextMuted,
                        textAlign = TextAlign.Center
                    )
                }

                RecessedPanel(
                    cornerRadius = 12.dp,
                    backgroundColor = Color.White,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    val bitmap = uiState.qrBitmap
                    val matrix = uiState.qrMatrix

                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Room QR Code",
                            modifier = Modifier.size(210.dp)
                        )
                    } else if (matrix != null) {
                        Canvas(modifier = Modifier.size(210.dp)) {
                            val rows = matrix.size
                            val cols = matrix[0].size
                            val cellWidth = size.width / cols
                            val cellHeight = size.height / rows

                            drawRect(color = Color.White)
                            for (y in 0 until rows) {
                                for (x in 0 until cols) {
                                    if (matrix[y][x]) {
                                        drawRect(
                                            color = Color.Black,
                                            topLeft = Offset(x * cellWidth, y * cellHeight),
                                            size = Size(cellWidth, cellHeight)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(210.dp)
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Connect to Wi-Fi\nto generate QR",
                                fontFamily = GeneralSansFontFamily,
                                fontSize = 13.sp,
                                color = Color.Black,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Room Code",
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                    Text(
                        text = PinGenerator.formatForDisplay(uiState.roomPin),
                        style = RoomBeatTheme.typography.codeXl,
                        color = TextBone,
                        fontWeight = FontWeight.Bold
                    )
                    if (hasValidLan) {
                        Text(
                            text = uiState.localIp,
                            fontFamily = GeneralSansFontFamily,
                            fontSize = 12.sp,
                            color = TextDim
                        )
                    }
                }

                TactileKeycapButton(
                    text = "Close",
                    onClick = onDismiss,
                    variant = TactileButtonVariant.SURFACE,
                    cornerRadius = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                )
            }
        }
    }
}

@Preview(name = "Host Room Lobby", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
fun RoomLobbyScreenHostPreview() {
    RoomBeatTheme {
        RoomLobbyContent(
            uiState = RoomLobbyUiState(
                isHost = true,
                roomPin = "849201",
                hostName = "Living Room Phone",
                localIp = "192.168.1.100",
                port = 8080,
                peers = listOf(
                    PeerNode(
                        id = "peer-1",
                        name = "Pixel 8 Pro",
                        ip = "192.168.1.105",
                        rttMs = 1.8,
                        offsetMs = 0.2,
                        volume = 1.0f,
                        state = PeerConnectionState.CONNECTED
                    )
                ),
                masterVolume = 1.0f,
                isConnected = true
            )
        )
    }
}

@Preview(name = "Join Room Scanning", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
fun RoomLobbyScreenJoinPreview() {
    RoomBeatTheme {
        RoomLobbyContent(
            uiState = RoomLobbyUiState(
                isHost = false,
                joinState = JoinRoomState.SCANNING,
                isScanning = true,
                discoveredRooms = listOf(
                    DiscoveredRoom(
                        sessionId = "s1",
                        serviceName = "Alex's Room",
                        hostAddress = "192.168.1.42",
                        port = 8080,
                        roomPin = "847452",
                        peerCount = 1
                    )
                )
            )
        )
    }
}
