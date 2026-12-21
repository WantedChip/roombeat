package com.roombeat.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.CabinetGroteskFontFamily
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
import com.roombeat.app.ui.theme.TextMuted
import java.util.Locale
import kotlin.math.abs

/**
 * UI Test tags for the [TelemetryHeaderBadge].
 */
object TelemetryHeaderBadgeTags {
    const val CONTAINER = "telemetry_header_badge_container"
    const val ROOM_NAME = "telemetry_room_name"
    const val PEER_COUNT = "telemetry_peer_count"
    const val CONNECTION_STATUS = "telemetry_connection_status"
    const val STREAM_TELEMETRY = "telemetry_stream_telemetry"
    const val CODEC_BADGE = "telemetry_codec_badge"
    const val SYNC_BEACON = "telemetry_sync_beacon"
    const val DRIFT_READOUT = "telemetry_drift_readout"
}

/**
 * Immutable snapshot describing the room's current playback and sync status.
 */
data class StreamTelemetry(
    val codec: String = "HD Audio",
    val sampleRateHz: Int = 48_000,
    val frameDurationMs: Int = 20,
    val driftMs: Double = 0.0,
    val packetLossPercent: Double = 0.0,
    val roomName: String = "RoomBeat",
    val peerCount: Int = 1,
    val isLocked: Boolean = true,
    val connectionStatus: String = "Live"
) {
    val speakerCountLabel: String
        get() = if (peerCount == 1) "1 speaker" else "$peerCount speakers"

    val formattedStreamTelemetry: String
        get() = when {
            peerCount <= 1 -> "Playing on this phone"
            packetLossPercent > 2.0 -> "Weak Wi-Fi signal · Move closer or use Hotspot"
            abs(driftMs) > 1.5 -> "Re-syncing speakers…"
            else -> "Speakers in sync · ${String.format(Locale.US, "±%.1f ms", abs(driftMs))}"
        }

    val formattedDrift: String
        get() = String.format(Locale.US, "±%.1fms", abs(driftMs))

    val driftStatusColor: Color
        get() = when {
            peerCount <= 1 -> SyncGreen
            packetLossPercent > 2.0 -> SyncRed
            abs(driftMs) > 1.5 -> SyncAmber
            else -> SyncGreen
        }
}

/**
 * Clean room status header showing the room name, active speaker count,
 * and honest sync/connection status without clipping or developer jargon.
 */
@Composable
fun TelemetryHeaderBadge(
    telemetry: StreamTelemetry,
    modifier: Modifier = Modifier,
    refreshIntervalMs: Long = 500L,
    sourceLabel: String? = null
) {
    var activeTelemetry by remember { mutableStateOf(telemetry) }

    LaunchedEffect(telemetry) {
        activeTelemetry = telemetry
    }

    val infiniteTransition = rememberInfiniteTransition(label = "SyncStatusBreathing")
    val beaconPulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.68f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "BeaconPulseAlpha"
    )

    val statusLabel = when {
        activeTelemetry.connectionStatus.equals("ACTIVE", ignoreCase = true) -> "Live"
        activeTelemetry.connectionStatus.equals("SOLO", ignoreCase = true) -> "Solo"
        activeTelemetry.connectionStatus.contains("RECOVER", ignoreCase = true) -> "Re-syncing"
        activeTelemetry.connectionStatus.contains("DRIFT", ignoreCase = true) -> "Adjusting"
        else -> activeTelemetry.connectionStatus
    }

    val isSolo = activeTelemetry.peerCount <= 1

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TelemetryHeaderBadgeTags.CONTAINER),
        color = SurfacePanel,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderMilled)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Row 1: Room Name, Status Pill, Speaker Count
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = activeTelemetry.roomName,
                        fontFamily = CabinetGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = TextBone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag(TelemetryHeaderBadgeTags.ROOM_NAME)
                    )

                    Surface(
                        color = if (activeTelemetry.isLocked) {
                            SyncGreen.copy(alpha = 0.14f)
                        } else {
                            SyncAmber.copy(alpha = 0.14f)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag(TelemetryHeaderBadgeTags.CONNECTION_STATUS)
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag(TelemetryHeaderBadgeTags.DRIFT_READOUT),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .alpha(if (activeTelemetry.isLocked) beaconPulseAlpha else 1.0f)
                                    .background(activeTelemetry.driftStatusColor)
                                    .testTag(TelemetryHeaderBadgeTags.SYNC_BEACON)
                            )
                            Text(
                                text = statusLabel,
                                fontFamily = GeneralSansFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                color = activeTelemetry.driftStatusColor,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderMilled),
                    modifier = Modifier.testTag(TelemetryHeaderBadgeTags.PEER_COUNT)
                ) {
                    Text(
                        text = activeTelemetry.speakerCountLabel,
                        fontFamily = GeneralSansFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = TextMuted,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Row 2: Source Badge + Honest Sync Status (wraps safely instead of truncating)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = SurfaceRecessed,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, BorderMilled)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = SignalOrange.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.testTag(TelemetryHeaderBadgeTags.CODEC_BADGE)
                    ) {
                        Text(
                            text = sourceLabel ?: if (isSolo) "Solo" else "Room Sync",
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = SignalOrange,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }

                    Text(
                        text = activeTelemetry.formattedStreamTelemetry,
                        fontFamily = GeneralSansFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        color = if (isSolo) TextMuted else activeTelemetry.driftStatusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(TelemetryHeaderBadgeTags.STREAM_TELEMETRY)
                    )
                }
            }
        }
    }
}

@Preview(name = "Room Header Synced", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun PreviewTelemetryHeaderBadgeLocked() {
    RoomBeatTheme {
        TelemetryHeaderBadge(
            telemetry = StreamTelemetry(
                driftMs = 0.4,
                packetLossPercent = 0.0,
                roomName = "Living Room",
                peerCount = 3,
                isLocked = true,
                connectionStatus = "Live"
            ),
            sourceLabel = "Local Music",
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(name = "Room Header Solo", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun PreviewTelemetryHeaderBadgeSolo() {
    RoomBeatTheme {
        TelemetryHeaderBadge(
            telemetry = StreamTelemetry(
                driftMs = 0.0,
                packetLossPercent = 0.0,
                roomName = "My Room",
                peerCount = 1,
                isLocked = true,
                connectionStatus = "Solo"
            ),
            sourceLabel = "Spotify",
            modifier = Modifier.padding(16.dp)
        )
    }
}
