package com.roombeat.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.session.PeerConnectionState
import com.roombeat.app.session.PeerNode
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SignalOrange
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.SyncRed
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextDim
import com.roombeat.app.ui.theme.TextMuted
import kotlin.math.roundToInt

/**
 * Consumer-friendly speaker card shown inside the Room Lobby.
 * Displays speaker name, connection status, volume slider, mute toggle, and remove action.
 */
@Composable
fun ChannelStripCard(
    peer: PeerNode,
    channelTag: String,
    modifier: Modifier = Modifier,
    isHostControl: Boolean = true,
    onVolumeChange: (Float) -> Unit = {},
    onMuteToggle: () -> Unit = {},
    onKick: (() -> Unit)? = null
) {
    val cardAlpha by animateFloatAsState(
        targetValue = if (peer.isDisconnectedOrReconnecting) 0.55f else 1.0f,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "SpeakerCardAlpha"
    )

    val borderColor by animateColorAsState(
        targetValue = when {
            peer.state == PeerConnectionState.RECONNECTING || peer.rttMs > 25.0 -> SyncAmber.copy(alpha = 0.7f)
            peer.state == PeerConnectionState.DISCONNECTED -> SyncRed.copy(alpha = 0.7f)
            else -> BorderMilled
        },
        animationSpec = tween(durationMillis = 250),
        label = "SpeakerCardBorder"
    )

    val volumePercent = if (peer.isMuted) 0 else (peer.volume.coerceIn(0f, 1.5f) * 100f).roundToInt()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(cardAlpha),
        shape = RoundedCornerShape(14.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Speaker Name + Status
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
                        text = peer.name,
                        style = RoomBeatTheme.typography.headingMd.copy(fontSize = 17.sp),
                        color = TextBone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = channelTag,
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 12.sp,
                        color = TextDim
                    )
                }

                when (peer.state) {
                    PeerConnectionState.RECONNECTING -> {
                        StatusBeacon(
                            status = BeaconStatus.WARNING,
                            label = "Reconnecting…",
                            size = 7.dp
                        )
                    }
                    PeerConnectionState.DISCONNECTED -> {
                        StatusBeacon(
                            status = BeaconStatus.ERROR,
                            label = "Offline",
                            size = 7.dp
                        )
                    }
                    PeerConnectionState.CONNECTED -> {
                        StatusBeacon(
                            status = if (peer.rttMs > 25.0) BeaconStatus.WARNING else BeaconStatus.LOCKED,
                            label = if (peer.rttMs > 25.0) "Weak signal" else "Connected",
                            size = 7.dp
                        )
                    }
                }
            }

            // Volume Controls
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            text = "Volume",
                            fontFamily = GeneralSansFontFamily,
                            fontSize = 13.sp,
                            color = TextMuted
                        )
                        Text(
                            text = if (peer.isMuted) "Muted" else "$volumePercent%",
                            style = RoomBeatTheme.typography.codeMd,
                            color = if (peer.isMuted) SyncRed else TextBone,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (isHostControl) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TactileKeycapButton(
                                onClick = onMuteToggle,
                                variant = if (peer.isMuted) TactileButtonVariant.DESTRUCTIVE else TactileButtonVariant.SURFACE,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                cornerRadius = 8.dp
                            ) {
                                Text(
                                    text = if (peer.isMuted) "Muted" else "Mute",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            if (onKick != null) {
                                TactileKeycapButton(
                                    onClick = onKick,
                                    variant = TactileButtonVariant.DESTRUCTIVE,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    cornerRadius = 8.dp
                                ) {
                                    Text(
                                        text = "Remove",
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(isHostControl) {
                            if (isHostControl) {
                                detectTapGestures(
                                    onDoubleTap = { onVolumeChange(1.0f) }
                                )
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Slider(
                        value = if (peer.isMuted) 0.0f else peer.volume,
                        onValueChange = onVolumeChange,
                        valueRange = 0.0f..1.5f,
                        enabled = isHostControl && peer.state == PeerConnectionState.CONNECTED && !peer.isMuted,
                        colors = SliderDefaults.colors(
                            thumbColor = SignalOrange,
                            activeTrackColor = SignalOrange,
                            inactiveTrackColor = SurfaceRecessed,
                            disabledThumbColor = TextDim,
                            disabledActiveTrackColor = BorderMilled,
                            disabledInactiveTrackColor = SurfaceRecessed
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
