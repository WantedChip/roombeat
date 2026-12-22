package com.roombeat.app.ui.screens

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.ui.components.BeaconStatus
import com.roombeat.app.ui.components.CalibrationOscilloscope
import com.roombeat.app.ui.components.HotspotFallbackBanner
import com.roombeat.app.ui.components.RecessedPanel
import com.roombeat.app.ui.components.RouterWarningDialog
import com.roombeat.app.ui.components.StatusBeacon
import com.roombeat.app.ui.components.TactileButtonVariant
import com.roombeat.app.ui.components.TactileKeycapButton
import com.roombeat.app.ui.components.TelemetryReadout
import com.roombeat.app.ui.components.TelemetrySize
import com.roombeat.app.ui.components.launchHotspotSettings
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
import com.roombeat.app.ui.viewmodel.CalibrationStatus
import com.roombeat.app.ui.viewmodel.CalibrationUiState
import com.roombeat.app.ui.viewmodel.CalibrationViewModel
import com.roombeat.app.ui.viewmodel.PeerCalibrationUiModel
import java.util.Locale

/**
 * Sync Speakers screen — prepares multi-phone timing when speakers are connected,
 * or lets a solo listener jump straight to playback with honest status copy.
 */
@Composable
fun CalibrationScreen(
    viewModel: CalibrationViewModel,
    onProceedToAudioSource: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current

    LaunchedEffect(uiState.isSyncLocked) {
        if (uiState.isSyncLocked && uiState.peers.isNotEmpty()) {
            try {
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            } catch (_: Throwable) {}
            try {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            } catch (_: Throwable) {}
        }
    }

    CalibrationScreenContent(
        uiState = uiState,
        onStartCalibration = { viewModel.startCalibration() },
        onRecalibrate = { viewModel.recalibrate() },
        onProceedToAudioSource = {
            if (uiState.peers.isEmpty() && !uiState.canProceedToAudioSource) {
                viewModel.continueSolo()
                onProceedToAudioSource()
            } else if (viewModel.proceedToAudioSource()) {
                onProceedToAudioSource()
            }
        },
        onContinueSolo = {
            viewModel.continueSolo()
            onProceedToAudioSource()
        },
        onNavigateBack = onNavigateBack,
        onOpenHotspotSettings = { launchHotspotSettings(context) },
        onShowRouterWarning = { viewModel.showRouterWarning(true) },
        onDismissRouterWarning = { viewModel.showRouterWarning(false) },
        modifier = modifier
    )
}

@Composable
fun CalibrationScreenContent(
    uiState: CalibrationUiState,
    onStartCalibration: () -> Unit,
    onRecalibrate: () -> Unit,
    onProceedToAudioSource: () -> Unit,
    onNavigateBack: () -> Unit,
    onOpenHotspotSettings: () -> Unit,
    onShowRouterWarning: () -> Unit,
    onDismissRouterWarning: () -> Unit,
    modifier: Modifier = Modifier,
    onContinueSolo: () -> Unit = onProceedToAudioSource
) {
    val hasPeers = uiState.peers.isNotEmpty()
    val isSoloMode = uiState.isSoloMode || uiState.status == CalibrationStatus.SOLO_READY || !hasPeers
    val showLockedBanner = hasPeers && uiState.isSyncLocked && uiState.hasMeasuredPeers

    Surface(
        color = ChassisBase,
        modifier = modifier
            .fillMaxSize()
            .testTag("calibration_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TactileKeycapButton(
                    onClick = onNavigateBack,
                    variant = TactileButtonVariant.SURFACE,
                    cornerRadius = 10.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("calibration_cancel_button")
                ) {
                    Text(text = "Back", maxLines = 1, softWrap = false)
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Sync Speakers",
                        style = RoomBeatTheme.typography.headingMd,
                        color = TextBone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isSoloMode && uiState.isHost) {
                            "Solo listening"
                        } else if (uiState.isHost) {
                            "${uiState.peers.size} ${if (uiState.peers.size == 1) "speaker" else "speakers"} to sync"
                        } else {
                            "Syncing with host"
                        },
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                }

                StatusBeacon(
                    status = when {
                        showLockedBanner -> BeaconStatus.LOCKED
                        uiState.status == CalibrationStatus.CALIBRATING -> BeaconStatus.CALIBRATING
                        uiState.status == CalibrationStatus.MULTICAST_BLOCKED -> BeaconStatus.WARNING
                        uiState.status == CalibrationStatus.FAILED -> BeaconStatus.ERROR
                        else -> BeaconStatus.IDLE
                    },
                    size = 9.dp
                )
            }

            // Center Content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (uiState.isMulticastBlocked) {
                    HotspotFallbackBanner(
                        onOpenHotspotSettings = onOpenHotspotSettings,
                        onShowDetails = onShowRouterWarning,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }

                // Radar Pulse Visual
                Box(
                    modifier = Modifier
                        .size(210.dp)
                        .padding(top = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CalibrationOscilloscope(
                        isSyncLocked = showLockedBanner,
                        isMulticastBlocked = uiState.isMulticastBlocked,
                        offsetMs = uiState.averageOffsetMs,
                        jitterMs = uiState.averageJitterMs,
                        rttMs = uiState.averageRttMs,
                        progress = uiState.calibrationProgress,
                        rippleTrigger = uiState.lastPulseTimestamp
                    )
                }

                // Status Caption
                Text(
                    text = when {
                        uiState.isMulticastBlocked -> "Wi-Fi is blocking direct speaker sync"
                        uiState.status == CalibrationStatus.CALIBRATING -> {
                            if (uiState.isHost) {
                                String.format(
                                    Locale.US,
                                    "Syncing speakers… %ds left",
                                    uiState.countdownRemainingSeconds
                                )
                            } else {
                                "Syncing with host…"
                            }
                        }
                        showLockedBanner -> "All speakers are in sync"
                        uiState.status == CalibrationStatus.FAILED -> "Sync needs another try"
                        !hasPeers && uiState.isHost -> "Ready to play on this phone"
                        else -> "Tap Sync Speakers to match timing"
                    },
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        uiState.isMulticastBlocked || uiState.status == CalibrationStatus.FAILED -> SyncRed
                        uiState.status == CalibrationStatus.CALIBRATING -> SyncAmber
                        showLockedBanner -> SyncGreen
                        else -> TextBone
                    },
                    textAlign = TextAlign.Center
                )

                // Honest Sync Result Banner (ONLY when real peers were measured!)
                AnimatedVisibility(
                    visible = showLockedBanner,
                    enter = fadeIn(tween(150, easing = FastOutSlowInEasing)) + slideInVertically(),
                    exit = fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceRecessed,
                        border = BorderStroke(1.5.dp, SyncGreen),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sync_lock_stamp")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SyncGreen.copy(alpha = 0.08f))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StatusBeacon(status = BeaconStatus.LOCKED, size = 8.dp)
                                Text(
                                    text = "Speakers synced within ±${String.format(Locale.US, "%.1f", uiState.averageJitterMs)} ms",
                                    fontFamily = GeneralSansFontFamily,
                                    fontSize = 14.sp,
                                    color = SyncGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (uiState.networkIntegrityPercent != null) {
                                Text(
                                    text = "Connection quality: ${uiState.networkIntegrityPercent}%",
                                    fontFamily = GeneralSansFontFamily,
                                    fontSize = 12.sp,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }

                // Live Measurements Strip (shows dashes when no speakers have been measured yet)
                if (hasPeers) {
                    RecessedPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calibration_telemetry_strip"),
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceAround,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val measured = uiState.hasMeasuredPeers
                            TelemetryReadout(
                                label = "Delay",
                                value = if (measured) uiState.formattedAverageOffset else "—",
                                size = TelemetrySize.MEDIUM,
                                telemetryColor = if (showLockedBanner) SyncGreen else TextBone
                            )
                            TelemetryReadout(
                                label = "Stability",
                                value = if (measured) uiState.formattedAverageJitter else "—",
                                size = TelemetrySize.MEDIUM,
                                telemetryColor = if (measured) SyncAmber else TextMuted
                            )
                            TelemetryReadout(
                                label = "Ping",
                                value = if (measured) uiState.formattedAverageRtt else "—",
                                size = TelemetrySize.MEDIUM,
                                telemetryColor = TextBone
                            )
                            TelemetryReadout(
                                label = "Dropped",
                                value = if (measured) uiState.formattedAverageLoss else "—",
                                size = TelemetrySize.MEDIUM,
                                telemetryColor = if (measured && uiState.averagePacketLossPercent > 5.0) SyncRed else TextBone
                            )
                        }
                    }
                }

                // Speakers List or Honest Solo Card
                if (hasPeers) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("calibration_peers_list"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(uiState.peers, key = { it.peerId }) { peer ->
                            PeerCalibrationCard(peer = peer)
                        }
                    }
                } else {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = SurfacePanel,
                        border = BorderStroke(1.dp, BorderMilled)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                        ) {
                            Text(
                                text = when {
                                    uiState.isHost -> "Just this phone right now"
                                    uiState.status == CalibrationStatus.CALIBRATING -> "Matching timing with host…"
                                    uiState.status == CalibrationStatus.SYNC_LOCKED -> "Synced with host"
                                    uiState.status == CalibrationStatus.FAILED -> "Sync needs another try"
                                    else -> "Waiting for the host to start sync"
                                },
                                style = RoomBeatTheme.typography.headingMd.copy(fontSize = 18.sp),
                                color = when {
                                    !uiState.isHost && uiState.status == CalibrationStatus.SYNC_LOCKED -> SyncGreen
                                    !uiState.isHost && uiState.status == CalibrationStatus.FAILED -> SyncRed
                                    else -> TextBone
                                },
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = when {
                                    uiState.isHost -> "You can listen on this phone now, or go back to the room to invite friends before syncing."
                                    uiState.status == CalibrationStatus.CALIBRATING -> "Responding to timing checks from the room host. Stay on this screen."
                                    uiState.status == CalibrationStatus.SYNC_LOCKED -> "Ready to play together as soon as the host starts music."
                                    uiState.status == CalibrationStatus.FAILED -> "Stay on this screen — timing will update automatically when the host retries."
                                    else -> "Keep this screen open — timing will match automatically when the host starts."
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
            }

            // Bottom Action Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (uiState.isHost) {
                    when {
                        // Solo host: clear path straight to Playback
                        !hasPeers -> {
                            TactileKeycapButton(
                                onClick = onContinueSolo,
                                variant = TactileButtonVariant.PRIMARY,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("proceed_to_source_button")
                            ) {
                                Text(
                                    text = "Continue to Playback",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // Active sync burst in progress
                        uiState.status == CalibrationStatus.CALIBRATING -> {
                            TactileKeycapButton(
                                onClick = {},
                                enabled = false,
                                variant = TactileButtonVariant.SURFACE,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("proceed_to_source_button")
                            ) {
                                Text(
                                    text = "Syncing speakers…",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // Sync completed cleanly
                        showLockedBanner -> {
                            TactileKeycapButton(
                                onClick = onProceedToAudioSource,
                                variant = TactileButtonVariant.PRIMARY,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("proceed_to_source_button")
                            ) {
                                Text(
                                    text = "Continue to Playback",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            TactileKeycapButton(
                                onClick = onRecalibrate,
                                variant = TactileButtonVariant.SURFACE,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("recalibrate_button")
                            ) {
                                Text(
                                    text = "Sync Again",
                                    color = TextMuted,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // Idle / Failed / Blocked with peers connected
                        else -> {
                            TactileKeycapButton(
                                onClick = onStartCalibration,
                                variant = TactileButtonVariant.PRIMARY,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("recalibrate_button")
                            ) {
                                Text(
                                    text = if (uiState.status == CalibrationStatus.FAILED) {
                                        "Try Sync Again"
                                    } else {
                                        "Sync Speakers"
                                    },
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            TactileKeycapButton(
                                onClick = onContinueSolo,
                                variant = TactileButtonVariant.SURFACE,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("proceed_to_source_button")
                            ) {
                                Text(
                                    text = "Skip & Play Anyway",
                                    color = TextMuted,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfacePanel,
                        border = BorderStroke(1.dp, BorderMilled),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            StatusBeacon(
                                status = when {
                                    showLockedBanner || (!uiState.isHost && uiState.status == CalibrationStatus.SYNC_LOCKED) -> BeaconStatus.LOCKED
                                    uiState.status == CalibrationStatus.FAILED -> BeaconStatus.ERROR
                                    uiState.status == CalibrationStatus.CALIBRATING -> BeaconStatus.CALIBRATING
                                    else -> BeaconStatus.IDLE
                                },
                                size = 8.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when {
                                    showLockedBanner || (!uiState.isHost && uiState.status == CalibrationStatus.SYNC_LOCKED) ->
                                        "In sync · Waiting for host to start music"
                                    uiState.status == CalibrationStatus.CALIBRATING ->
                                        "Matching timing with the room host…"
                                    uiState.status == CalibrationStatus.FAILED ->
                                        "Waiting for host to retry sync…"
                                    else ->
                                        "Connected · Waiting for host to start sync"
                                },
                                fontFamily = GeneralSansFontFamily,
                                fontSize = 13.sp,
                                color = when {
                                    showLockedBanner || (!uiState.isHost && uiState.status == CalibrationStatus.SYNC_LOCKED) -> SyncGreen
                                    uiState.status == CalibrationStatus.FAILED -> SyncRed
                                    else -> TextBone
                                }
                            )
                        }
                    }
                }
            }
        }

        if (uiState.isRouterWarningVisible) {
            RouterWarningDialog(
                onDismiss = onDismissRouterWarning,
                onProceed = onDismissRouterWarning,
                onOpenHotspotSettings = onOpenHotspotSettings,
                jitterMs = uiState.averageJitterMs,
                packetLossRate = uiState.averagePacketLossPercent / 100.0
            )
        }
    }
}

@Composable
private fun PeerCalibrationCard(
    peer: PeerCalibrationUiModel,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceElevated,
        border = BorderStroke(1.dp, if (peer.isLocked) BorderActive else BorderMilled),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                StatusBeacon(
                    status = when {
                        peer.isLocked -> BeaconStatus.LOCKED
                        peer.samplesReceived > 0 -> BeaconStatus.CALIBRATING
                        else -> BeaconStatus.IDLE
                    },
                    size = 7.dp
                )
                Column {
                    Text(
                        text = peer.deviceName,
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 14.sp,
                        color = TextBone,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (peer.samplesReceived > 0) {
                            "Delay ${peer.formattedOffset} · Ping ${peer.formattedRtt}"
                        } else {
                            "Waiting to measure"
                        },
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = when {
                    peer.isLocked -> SyncGreen.copy(alpha = 0.14f)
                    peer.samplesReceived > 0 -> SyncAmber.copy(alpha = 0.14f)
                    else -> SurfacePanel
                }
            ) {
                Text(
                    text = when {
                        peer.isLocked -> "In sync"
                        peer.samplesReceived > 0 -> "Syncing"
                        else -> "Ready"
                    },
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 11.sp,
                    color = when {
                        peer.isLocked -> SyncGreen
                        peer.samplesReceived > 0 -> SyncAmber
                        else -> TextMuted
                    },
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Preview(name = "Sync Speakers - Solo", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun CalibrationScreenSoloPreview() {
    RoomBeatTheme {
        CalibrationScreenContent(
            uiState = CalibrationUiState(
                isHost = true,
                status = CalibrationStatus.IDLE,
                peers = emptyList()
            ),
            onStartCalibration = {},
            onRecalibrate = {},
            onProceedToAudioSource = {},
            onNavigateBack = {},
            onOpenHotspotSettings = {},
            onShowRouterWarning = {},
            onDismissRouterWarning = {}
        )
    }
}

@Preview(name = "Sync Speakers - Locked", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun CalibrationScreenLockedPreview() {
    RoomBeatTheme {
        CalibrationScreenContent(
            uiState = CalibrationUiState(
                isHost = true,
                status = CalibrationStatus.SYNC_LOCKED,
                isSyncLocked = true,
                hasMeasuredPeers = true,
                networkIntegrityPercent = 99,
                canProceedToAudioSource = true,
                averageOffsetMs = 0.22,
                maxOffsetMs = 0.3,
                averageJitterMs = 0.15,
                averageRttMs = 3.4,
                averagePacketLossPercent = 0.0,
                peers = listOf(
                    PeerCalibrationUiModel("p1", "Pixel 8 Pro", offsetMs = 0.18, rttMs = 3.2, jitterMs = 0.12, samplesReceived = 50, isLocked = true),
                    PeerCalibrationUiModel("p2", "Galaxy S24", offsetMs = 0.26, rttMs = 3.6, jitterMs = 0.18, samplesReceived = 50, isLocked = true)
                )
            ),
            onStartCalibration = {},
            onRecalibrate = {},
            onProceedToAudioSource = {},
            onNavigateBack = {},
            onOpenHotspotSettings = {},
            onShowRouterWarning = {},
            onDismissRouterWarning = {}
        )
    }
}
