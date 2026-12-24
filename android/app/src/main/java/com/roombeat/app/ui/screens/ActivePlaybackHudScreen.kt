package com.roombeat.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.audio.ChannelLevels
import com.roombeat.app.session.PeerConnectionState
import com.roombeat.app.session.PeerNode
import com.roombeat.app.session.RecoveryState
import com.roombeat.app.session.TransportState
import com.roombeat.app.session.TransportStatus
import com.roombeat.app.ui.components.BeaconStatus
import com.roombeat.app.ui.components.DisconnectConfirmationDialog
import com.roombeat.app.ui.components.HostLossRecoveryBanner
import com.roombeat.app.ui.components.MultiChannelVuMeter
import com.roombeat.app.ui.components.SpotifyTrackSelectorSheet
import com.roombeat.app.ui.components.StatusBeacon
import com.roombeat.app.ui.components.StreamTelemetry
import com.roombeat.app.ui.components.TactileButtonVariant
import com.roombeat.app.ui.components.TactileFaderSlider
import com.roombeat.app.ui.components.TactileKeycapButton
import com.roombeat.app.ui.components.TelemetryHeaderBadge
import com.roombeat.app.ui.components.TransportControlBar
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.CabinetGroteskFontFamily
import com.roombeat.app.ui.theme.ChassisBase
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SignalOrange
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.SyncRed
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextMuted
import com.roombeat.app.ui.viewmodel.ActiveAudioSource
import com.roombeat.app.ui.viewmodel.ActivePlaybackHudUiState
import com.roombeat.app.ui.viewmodel.ActivePlaybackHudViewModel

/**
 * UI Test tags for [ActivePlaybackHudScreen].
 */
object ActivePlaybackHudTags {
    const val SCREEN = "active_playback_hud_screen"
    const val TOP_BAR = "active_playback_hud_top_bar"
    const val VU_METER_SECTION = "active_playback_hud_vu_meter_section"
    const val CHANNEL_STRIPS_SECTION = "active_playback_hud_channel_strips_section"
    const val CHANNEL_CARD_PREFIX = "active_playback_channel_card_"
    const val BOTTOM_DOCK = "active_playback_hud_bottom_dock"
    const val MASTER_FADER = "active_playback_hud_master_fader"
    const val TRANSPORT_BAR = "active_playback_hud_transport_bar"
    const val END_SESSION_BUTTON = "active_playback_hud_end_session_button"
    const val END_SESSION_DIALOG = "active_playback_hud_end_session_dialog"
    const val CONFIRM_END_BUTTON = "active_playback_hud_confirm_end_button"
    const val CANCEL_END_BUTTON = "active_playback_hud_cancel_end_button"
}

/**
 * Consumer-first Now Playing screen with album artwork, transport controls,
 * room volume, compact sound levels, and per-speaker controls.
 */
@Composable
fun ActivePlaybackHudScreen(
    viewModel: ActivePlaybackHudViewModel,
    onSessionEnded: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    var spotifyInputUri by remember { mutableStateOf("") }

    ActivePlaybackHudContent(
        uiState = uiState,
        onVolumeChange = { deviceId, vol -> viewModel.setDeviceVolume(deviceId, vol) },
        onMuteToggle = { deviceId -> viewModel.toggleMute(deviceId) },
        onSoloToggle = { deviceId -> viewModel.toggleSolo(deviceId) },
        onMasterVolumeChange = { vol -> viewModel.setMasterVolume(vol) },
        onPlay = { viewModel.onPlay() },
        onPause = { viewModel.onPause() },
        onSeek = { posMs -> viewModel.onSeek(posMs) },
        onStop = { viewModel.onStop() },
        onKickPeer = { peerId -> viewModel.kickPeer(peerId) },
        onShowEndSessionDialog = { viewModel.setEndSessionDialogVisible(true) },
        onDismissEndSessionDialog = { viewModel.setEndSessionDialogVisible(false) },
        onConfirmEndSession = {
            viewModel.endSession()
            onSessionEnded()
        },
        onRetryHostReconnect = { viewModel.retryHostReconnect() },
        onReturnToLobbyFromRecovery = {
            viewModel.returnToLobbyFromRecovery()
            onSessionEnded()
        },
        onOpenSpotifySheet = { viewModel.setSpotifySheetVisible(true) },
        onDismissPlaybackError = { viewModel.clearPlaybackError() },
        modifier = modifier
    )

    SpotifyTrackSelectorSheet(
        isOpen = uiState.isSpotifySheetVisible,
        inputUri = spotifyInputUri,
        onInputChanged = { spotifyInputUri = it },
        onPlayTriggered = { uri ->
            viewModel.playSpotifyTrack(uri)
            viewModel.setSpotifySheetVisible(false)
        },
        onDismiss = { viewModel.setSpotifySheetVisible(false) },
        isSpotifyConnected = uiState.isSpotifyConnected
    )
}

@Composable
fun ActivePlaybackHudContent(
    uiState: ActivePlaybackHudUiState,
    onVolumeChange: (String, Float) -> Unit = { _, _ -> },
    onMuteToggle: (String) -> Unit = {},
    onSoloToggle: (String) -> Unit = {},
    onMasterVolumeChange: (Float) -> Unit = {},
    onPlay: () -> Unit = {},
    onPause: () -> Unit = {},
    onSeek: (Long) -> Unit = {},
    onStop: () -> Unit = {},
    onKickPeer: (String) -> Unit = {},
    onShowEndSessionDialog: () -> Unit = {},
    onDismissEndSessionDialog: () -> Unit = {},
    onConfirmEndSession: () -> Unit = {},
    onRetryHostReconnect: () -> Unit = {},
    onReturnToLobbyFromRecovery: () -> Unit = {},
    onOpenSpotifySheet: () -> Unit = {},
    onDismissPlaybackError: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val totalSpeakers = uiState.totalDeviceCount
    val speakerLabel = if (totalSpeakers == 1) "1 speaker" else "$totalSpeakers speakers"

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ChassisBase)
            .testTag(ActivePlaybackHudTags.SCREEN)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Clean Room Status Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ActivePlaybackHudTags.TOP_BAR)
            ) {
                TelemetryHeaderBadge(
                    telemetry = uiState.streamTelemetry,
                    sourceLabel = uiState.sourceLabel
                )
            }

            // Host Reconnect Banner
            AnimatedVisibility(
                visible = uiState.recoveryState is RecoveryState.HostLost ||
                    uiState.recoveryState is RecoveryState.Reconnecting ||
                    uiState.recoveryState is RecoveryState.RecoveryFailed,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                val lost = uiState.recoveryState as? RecoveryState.HostLost
                val reconnecting = uiState.recoveryState is RecoveryState.Reconnecting
                val failed = uiState.recoveryState as? RecoveryState.RecoveryFailed
                HostLossRecoveryBanner(
                    attemptCount = lost?.attemptCount ?: (uiState.recoveryState as? RecoveryState.Reconnecting)?.attemptCount ?: 1,
                    maxAttempts = lost?.maxAttempts ?: (uiState.recoveryState as? RecoveryState.Reconnecting)?.maxAttempts ?: 3,
                    isReconnecting = reconnecting,
                    errorMessage = failed?.reason,
                    onRetry = onRetryHostReconnect,
                    onReturnToLobby = onReturnToLobbyFromRecovery
                )
            }

            // Error Banner (if any)
            if (!uiState.playbackErrorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SyncRed.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, SyncRed.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.playbackErrorMessage,
                            fontFamily = GeneralSansFontFamily,
                            fontSize = 13.sp,
                            color = TextBone,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        TactileKeycapButton(
                            onClick = onDismissPlaybackError,
                            variant = TactileButtonVariant.SURFACE,
                            cornerRadius = 8.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("OK", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            // Scrollable Main Feed
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag(ActivePlaybackHudTags.CHANNEL_STRIPS_SECTION),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                // 2. Prominent Now Playing Card
                item {
                    TransportControlBar(
                        state = uiState.transportState,
                        artworkBytes = uiState.trackArtworkBytes,
                        sourceLabel = uiState.sourceLabel,
                        onPlay = onPlay,
                        onPause = onPause,
                        onSeek = onSeek,
                        onStop = onStop,
                        modifier = Modifier.testTag(ActivePlaybackHudTags.TRANSPORT_BAR)
                    )
                }

                // Quick Spotify Picker CTA when Spotify is the active source
                if (uiState.isHost && uiState.activeSource == ActiveAudioSource.SPOTIFY) {
                    item {
                        TactileKeycapButton(
                            onClick = onOpenSpotifySheet,
                            variant = TactileButtonVariant.SURFACE,
                            cornerRadius = 12.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Pick a Spotify Song", maxLines = 1, softWrap = false)
                        }
                    }
                }

                // 3. Room Volume Card
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SurfacePanel,
                        border = BorderStroke(1.dp, BorderMilled),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        ) {
                            TactileFaderSlider(
                                value = uiState.masterVolume,
                                onValueChange = onMasterVolumeChange,
                                isMuted = uiState.isMasterMuted,
                                label = "Room Volume",
                                showMarkings = true,
                                showSnapChip = true,
                                modifier = Modifier.testTag(ActivePlaybackHudTags.MASTER_FADER)
                            )
                        }
                    }
                }

                // 4. Compact Sound Levels Visualizer
                item {
                    val levelsById = uiState.channelLevels.associateBy { it.channelId }
                    val channels = buildList {
                        add(
                            levelsById[uiState.localDeviceId]
                                ?: ChannelLevels(channelId = uiState.localDeviceId, name = "This phone")
                        )
                        uiState.peers.forEach { peer ->
                            add(
                                levelsById[peer.id]
                                    ?: ChannelLevels(channelId = peer.id, name = peer.name)
                            )
                        }
                        // Preserve any extra analyzed channels not yet mapped to local or peer IDs
                        uiState.channelLevels.forEach { ch ->
                            if (ch.channelId != uiState.localDeviceId && uiState.peers.none { it.id == ch.channelId }) {
                                add(ch)
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(ActivePlaybackHudTags.VU_METER_SECTION)
                    ) {
                        MultiChannelVuMeter(
                            channels = channels,
                            isReducedMotion = uiState.isReducedMotion,
                            meterHeight = 132.dp,
                            title = "Sound Levels"
                        )
                    }
                }

                // 5. Connected Speakers Section Header
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Connected Speakers ($speakerLabel)",
                            style = RoomBeatTheme.typography.headingMd.copy(fontSize = 16.sp),
                            color = TextBone
                        )

                        if (uiState.soloedDevices.isNotEmpty()) {
                            Surface(
                                color = SyncAmber.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "Solo on",
                                    fontFamily = GeneralSansFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.sp,
                                    color = SyncAmber,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }

                // Host Speaker Card
                if (uiState.isHost) {
                    item {
                        val isHostSoloed = uiState.soloedDevices.contains(uiState.localDeviceId)
                        val isHostMuted = uiState.isLocalMuted || (uiState.soloedDevices.isNotEmpty() && !isHostSoloed)

                        HudChannelCard(
                            monogram = "Host",
                            deviceName = "This phone",
                            telemetryText = "Main phone",
                            beaconStatus = BeaconStatus.LOCKED,
                            volume = uiState.localVolume,
                            isMuted = isHostMuted,
                            isSoloed = isHostSoloed,
                            onVolumeChange = { vol -> onVolumeChange(uiState.localDeviceId, vol) },
                            onMuteToggle = { onMuteToggle(uiState.localDeviceId) },
                            onSoloToggle = { onSoloToggle(uiState.localDeviceId) },
                            onKick = null,
                            modifier = Modifier.testTag("${ActivePlaybackHudTags.CHANNEL_CARD_PREFIX}host")
                        )
                    }
                }

                // Peer Speaker Cards
                itemsIndexed(
                    items = uiState.peers,
                    key = { _, peer -> peer.id }
                ) { _, peer ->
                    val isPeerSoloed = uiState.soloedDevices.contains(peer.id)
                    val isPeerMuted = peer.isMuted || (uiState.soloedDevices.isNotEmpty() && !isPeerSoloed)

                    val beaconStatus = when {
                        peer.state == PeerConnectionState.RECONNECTING -> BeaconStatus.WARNING
                        peer.state == PeerConnectionState.DISCONNECTED -> BeaconStatus.ERROR
                        peer.rttMs > 25.0 -> BeaconStatus.WARNING
                        else -> BeaconStatus.LOCKED
                    }

                    val statusText = when (peer.state) {
                        PeerConnectionState.RECONNECTING -> "Reconnecting…"
                        PeerConnectionState.DISCONNECTED -> "Offline"
                        PeerConnectionState.CONNECTED -> if (peer.rttMs > 25.0) "Weak signal" else "Connected"
                    }

                    HudChannelCard(
                        monogram = "Speaker",
                        deviceName = peer.name,
                        telemetryText = statusText,
                        beaconStatus = beaconStatus,
                        volume = peer.volume,
                        isMuted = isPeerMuted,
                        isSoloed = isPeerSoloed,
                        isEnabled = peer.state == PeerConnectionState.CONNECTED,
                        isDisconnected = peer.isDisconnectedOrReconnecting,
                        onVolumeChange = { vol -> onVolumeChange(peer.id, vol) },
                        onMuteToggle = { onMuteToggle(peer.id) },
                        onSoloToggle = { onSoloToggle(peer.id) },
                        onKick = if (uiState.isHost) { { onKickPeer(peer.id) } } else null,
                        modifier = Modifier.testTag("${ActivePlaybackHudTags.CHANNEL_CARD_PREFIX}${peer.id}")
                    )
                }
            }

            // 6. Sticky Bottom End/Leave Button
            TactileKeycapButton(
                onClick = onShowEndSessionDialog,
                variant = TactileButtonVariant.DESTRUCTIVE,
                cornerRadius = 12.dp,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag(ActivePlaybackHudTags.END_SESSION_BUTTON)
            ) {
                Text(
                    text = if (uiState.isHost) "End Room" else "Leave Room",
                    fontFamily = GeneralSansFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (uiState.isEndSessionDialogVisible) {
            DisconnectConfirmationDialog(
                isHost = uiState.isHost,
                nodeCount = uiState.totalDeviceCount,
                onConfirm = onConfirmEndSession,
                onDismiss = onDismissEndSessionDialog,
                dialogTag = ActivePlaybackHudTags.END_SESSION_DIALOG,
                confirmTag = ActivePlaybackHudTags.CONFIRM_END_BUTTON,
                cancelTag = ActivePlaybackHudTags.CANCEL_END_BUTTON
            )
        }
    }
}

/**
 * Consumer-friendly speaker card with Mute, Solo, optional Remove, and Volume slider.
 */
@Composable
fun HudChannelCard(
    monogram: String,
    deviceName: String,
    telemetryText: String,
    beaconStatus: BeaconStatus,
    volume: Float,
    isMuted: Boolean,
    isSoloed: Boolean,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    isDisconnected: Boolean = false,
    onVolumeChange: (Float) -> Unit = {},
    onMuteToggle: () -> Unit = {},
    onSoloToggle: () -> Unit = {},
    onKick: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (isDisconnected) 0.55f else 1.0f),
        shape = RoundedCornerShape(14.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, if (isSoloed) SyncAmber else BorderMilled)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = if (monogram.equals("Host", ignoreCase = true) || monogram == "[HOST]") {
                            SignalOrange.copy(alpha = 0.14f)
                        } else {
                            SurfaceRecessed
                        },
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = monogram,
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = if (monogram.equals("Host", ignoreCase = true) || monogram == "[HOST]") {
                                SignalOrange
                            } else {
                                SyncGreen
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    Text(
                        text = deviceName,
                        fontFamily = CabinetGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = TextBone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                StatusBeacon(
                    status = beaconStatus,
                    label = telemetryText,
                    size = 7.dp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TactileKeycapButton(
                    onClick = onSoloToggle,
                    variant = if (isSoloed) TactileButtonVariant.PRIMARY else TactileButtonVariant.SURFACE,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    cornerRadius = 8.dp
                ) {
                    Text(
                        text = if (isSoloed) "Soloed" else "Solo",
                        fontFamily = GeneralSansFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                TactileKeycapButton(
                    onClick = onMuteToggle,
                    variant = if (isMuted) TactileButtonVariant.DESTRUCTIVE else TactileButtonVariant.SURFACE,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    cornerRadius = 8.dp
                ) {
                    Text(
                        text = if (isMuted) "Muted" else "Mute",
                        fontFamily = GeneralSansFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (onKick != null) {
                    TactileKeycapButton(
                        onClick = onKick,
                        variant = TactileButtonVariant.DESTRUCTIVE,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        cornerRadius = 8.dp
                    ) {
                        Text(
                            text = "Remove",
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            TactileFaderSlider(
                value = volume,
                onValueChange = onVolumeChange,
                isMuted = isMuted,
                isEnabled = isEnabled,
                showMarkings = false,
                showSnapChip = true,
                label = "Volume"
            )
        }
    }
}

@Preview(name = "Now Playing Screen", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun PreviewActivePlaybackHudHost() {
    RoomBeatTheme {
        ActivePlaybackHudContent(
            uiState = ActivePlaybackHudUiState(
                roomName = "Living Room",
                isHost = true,
                streamTelemetry = StreamTelemetry(
                    roomName = "Living Room",
                    peerCount = 2,
                    driftMs = 0.4,
                    packetLossPercent = 0.0,
                    connectionStatus = "Live"
                ),
                peers = listOf(
                    PeerNode(id = "p1", name = "Pixel 8 Pro", ip = "192.168.1.101", rttMs = 2.1, volume = 1.0f)
                ),
                transportState = TransportState(
                    status = TransportStatus.PLAYING,
                    trackTitle = "Blue Hair",
                    artist = "TV Girl",
                    currentPositionMs = 84_000L,
                    durationMs = 216_000L,
                    isHost = true
                )
            )
        )
    }
}
