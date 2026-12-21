package com.roombeat.app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.session.TransportState
import com.roombeat.app.session.TransportStatus
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.CabinetGroteskFontFamily
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.JetBrainsMonoFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SignalOrange
import com.roombeat.app.ui.theme.SurfaceElevated
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextDim
import com.roombeat.app.ui.theme.TextMuted
import java.util.Locale

/**
 * UI Test tags for the [TransportControlBar].
 */
object TransportControlBarTags {
    const val CONTAINER = "transport_control_bar_container"
    const val TRACK_TITLE = "transport_track_title"
    const val TRACK_ARTIST = "transport_track_artist"
    const val STATUS_BADGE = "transport_status_badge"
    const val PROGRESS_SLIDER = "transport_progress_slider"
    const val PROGRESS_BAR = "transport_progress_bar"
    const val TIME_READOUT = "transport_time_readout"
    const val PLAY_PAUSE_BUTTON = "transport_play_pause_button"
    const val STOP_BUTTON = "transport_stop_button"
    const val SEEK_BACKWARD_BUTTON = "transport_seek_backward_button"
    const val SEEK_FORWARD_BUTTON = "transport_seek_forward_button"
    const val CLIENT_SYNC_BADGE = "transport_client_sync_badge"
}

/**
 * Formats a duration in milliseconds to `mm:ss`.
 */
fun formatDurationMs(millis: Long): String {
    if (millis <= 0L) return "00:00"
    val totalSeconds = millis / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

/**
 * Clean consumer Now Playing card with album artwork, seek scrubber,
 * and single-line tactile Play/Pause, -10s, +10s, and Stop buttons.
 */
@Composable
fun TransportControlBar(
    state: TransportState,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeek: (positionMs: Long) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    artworkBytes: ByteArray? = null,
    sourceLabel: String? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TransportControlBarTags.CONTAINER),
        color = SurfacePanel,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderMilled)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // Row 1: Artwork + Track Metadata + Status Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val artworkBitmap = remember(artworkBytes) {
                    artworkBytes?.let { bytes ->
                        runCatching {
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }.getOrNull()
                    }
                }

                if (artworkBitmap != null) {
                    Image(
                        bitmap = artworkBitmap,
                        contentDescription = "Album artwork",
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, BorderMilled, RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SignalOrange.copy(alpha = 0.14f))
                            .border(1.dp, SignalOrange.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "♫",
                            fontSize = 24.sp,
                            color = SignalOrange,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (!sourceLabel.isNullOrBlank()) {
                        Text(
                            text = sourceLabel,
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = SignalOrange,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = state.trackTitle.ifBlank { "No track selected" },
                        fontFamily = CabinetGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = TextBone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(TransportControlBarTags.TRACK_TITLE)
                    )

                    Text(
                        text = state.artist.ifBlank {
                            if (state.trackTitle.isBlank()) "Choose a song to begin" else "Unknown artist"
                        },
                        fontFamily = GeneralSansFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.sp,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(TransportControlBarTags.TRACK_ARTIST)
                    )
                }

                PlaybackStatusBadge(
                    status = state.status,
                    isHost = state.isHost,
                    modifier = Modifier.testTag(TransportControlBarTags.STATUS_BADGE)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Row 2: Seek Scrubber / Progress Bar
            val durationMs = state.durationMs.coerceAtLeast(0L)
            val currentPosMs = state.currentPositionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))

            var isUserDragging by remember { mutableStateOf(false) }
            var dragPositionRatio by remember { mutableFloatStateOf(0f) }

            val progressRatio = if (durationMs > 0L) {
                if (isUserDragging) dragPositionRatio else currentPosMs.toFloat() / durationMs.toFloat()
            } else {
                0f
            }.coerceIn(0f, 1f)

            if (state.isHost) {
                Slider(
                    value = progressRatio,
                    onValueChange = { newRatio ->
                        isUserDragging = true
                        dragPositionRatio = newRatio
                    },
                    onValueChangeFinished = {
                        isUserDragging = false
                        onSeek((dragPositionRatio * durationMs).toLong())
                    },
                    enabled = durationMs > 0L,
                    colors = SliderDefaults.colors(
                        thumbColor = SignalOrange,
                        activeTrackColor = SignalOrange,
                        inactiveTrackColor = SurfaceRecessed,
                        disabledThumbColor = TextDim,
                        disabledActiveTrackColor = BorderMilled,
                        disabledInactiveTrackColor = SurfaceRecessed
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .testTag(TransportControlBarTags.PROGRESS_SLIDER)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(SurfaceRecessed)
                        .testTag(TransportControlBarTags.PROGRESS_BAR)
                ) {
                    LinearProgressIndicator(
                        progress = { progressRatio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = SyncGreen,
                        trackColor = Color.Transparent
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val displayPosMs = if (isUserDragging) (dragPositionRatio * durationMs).toLong() else currentPosMs
                Text(
                    text = "${formatDurationMs(displayPosMs)} / ${formatDurationMs(durationMs)}",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    color = TextMuted,
                    modifier = Modifier.testTag(TransportControlBarTags.TIME_READOUT)
                )

                if (!state.isHost) {
                    Text(
                        text = "Synced with host",
                        fontFamily = GeneralSansFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = SyncGreen
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Row 3: Playback Buttons (single-line labels, >=48dp touch targets)
            if (state.isHost) {
                val isPlaying = state.isPlaying
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TactileKeycapButton(
                        onClick = { if (isPlaying) onPause() else onPlay() },
                        variant = TactileButtonVariant.PRIMARY,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1.6f)
                            .height(48.dp)
                            .testTag(TransportControlBarTags.PLAY_PAUSE_BUTTON)
                    ) {
                        Text(
                            text = if (isPlaying) "Pause" else "Play",
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    TactileKeycapButton(
                        onClick = { onSeek((state.currentPositionMs - 10_000L).coerceAtLeast(0L)) },
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(0.95f)
                            .height(48.dp)
                            .testTag(TransportControlBarTags.SEEK_BACKWARD_BUTTON)
                    ) {
                        Text(
                            text = "-10s",
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    TactileKeycapButton(
                        onClick = { onSeek((state.currentPositionMs + 10_000L).coerceAtMost(durationMs)) },
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(0.95f)
                            .height(48.dp)
                            .testTag(TransportControlBarTags.SEEK_FORWARD_BUTTON)
                    ) {
                        Text(
                            text = "+10s",
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    TactileKeycapButton(
                        onClick = onStop,
                        variant = TactileButtonVariant.DESTRUCTIVE,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1.0f)
                            .height(48.dp)
                            .testTag(TransportControlBarTags.STOP_BUTTON)
                    ) {
                        Text(
                            text = "Stop",
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            } else {
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderMilled),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TransportControlBarTags.CLIENT_SYNC_BADGE)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(SyncGreen)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Playback is controlled by the room host",
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                            color = TextBone
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact status pill for playback state.
 */
@Composable
fun PlaybackStatusBadge(
    status: TransportStatus,
    isHost: Boolean,
    modifier: Modifier = Modifier
) {
    val (label, accentColor) = when {
        !isHost && (status == TransportStatus.PLAYING || status == TransportStatus.SYNCED_TO_HOST) -> {
            "Synced" to SyncGreen
        }
        status == TransportStatus.PLAYING -> "Playing" to SyncGreen
        status == TransportStatus.PAUSED -> "Paused" to SyncAmber
        status == TransportStatus.BUFFERING -> "Loading" to SyncAmber
        status == TransportStatus.STOPPED -> "Stopped" to TextDim
        else -> "Ready" to TextMuted
    }

    Surface(
        color = accentColor.copy(alpha = 0.14f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                fontFamily = GeneralSansFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                color = accentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Preview(name = "Now Playing - Host", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun PreviewTransportControlBarHostPlaying() {
    RoomBeatTheme {
        TransportControlBar(
            state = TransportState(
                status = TransportStatus.PLAYING,
                currentPositionMs = 84_000L,
                durationMs = 215_000L,
                trackTitle = "Blue Hair",
                artist = "TV Girl",
                isHost = true
            ),
            sourceLabel = "Local Music",
            onPlay = {},
            onPause = {},
            onSeek = {},
            onStop = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
