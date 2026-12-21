package com.roombeat.app.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.ui.components.TactileButtonVariant
import com.roombeat.app.ui.components.TactileKeycapButton
import com.roombeat.app.ui.theme.BorderActive
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.ChassisBase
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SignalOrange
import com.roombeat.app.ui.theme.SurfaceElevated
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextDim
import com.roombeat.app.ui.theme.TextMuted

/**
 * Home screen letting the listener create a new room or join a nearby room
 * on the same Wi-Fi network or mobile hotspot.
 */
@Composable
fun ModeSelectScreen(
    onCreateRoom: () -> Unit = {},
    onJoinRoom: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ChassisBase)
            .padding(horizontal = 20.dp, vertical = 28.dp)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Brand Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "RoomBeat",
                    style = RoomBeatTheme.typography.displayLg,
                    color = TextBone
                )
                Text(
                    text = "Sync music across phones nearby",
                    style = RoomBeatTheme.typography.bodyMd,
                    color = TextMuted
                )
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SyncGreen.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, SyncGreen.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(SyncGreen)
                    )
                    Text(
                        text = "Ready",
                        style = RoomBeatTheme.typography.labelSm,
                        color = SyncGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Primary Action Card: Local Wi-Fi or Hotspot
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = SurfacePanel,
            border = BorderStroke(1.dp, BorderActive)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SignalOrange.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, SignalOrange.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "Nearby Listening",
                        style = RoomBeatTheme.typography.labelSm,
                        color = SignalOrange,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Same Wi-Fi or Hotspot",
                        style = RoomBeatTheme.typography.headingMd.copy(fontSize = 22.sp),
                        color = TextBone
                    )
                    Text(
                        text = "Turn nearby phones into one big speaker over your Wi-Fi or phone hotspot. No internet or account needed.",
                        style = RoomBeatTheme.typography.bodyMd.copy(lineHeight = 22.sp),
                        color = TextMuted
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TactileKeycapButton(
                        onClick = onCreateRoom,
                        variant = TactileButtonVariant.PRIMARY,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                    ) {
                        Text(text = "Create Room", maxLines = 1, softWrap = false)
                    }

                    TactileKeycapButton(
                        onClick = onJoinRoom,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                    ) {
                        Text(text = "Join Room", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Secondary Card: Remote Listening (Coming Soon)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(0.65f),
            shape = RoundedCornerShape(16.dp),
            color = SurfacePanel,
            border = BorderStroke(1.dp, BorderMilled)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Listen Over the Internet",
                        style = RoomBeatTheme.typography.headingMd,
                        color = TextBone
                    )

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceElevated,
                        border = BorderStroke(1.dp, BorderMilled)
                    ) {
                        Text(
                            text = "Coming Soon",
                            style = RoomBeatTheme.typography.labelSm,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = "Share synced playback with friends on different networks, anywhere in the world.",
                    style = RoomBeatTheme.typography.bodyMd.copy(lineHeight = 20.sp),
                    color = TextDim
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f, fill = false))

        // Friendly Trust Highlights Row
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = SurfaceRecessed,
            border = BorderStroke(1.dp, BorderMilled)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TrustChip(title = "Local Wi-Fi", subtitle = "No cloud")
                TrustChip(title = "No Account", subtitle = "Just open & play")
                TrustChip(title = "Private", subtitle = "Zero tracking")
            }
        }
    }
}

@Composable
private fun TrustChip(
    title: String,
    subtitle: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = RoomBeatTheme.typography.labelSm,
            color = TextBone,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = subtitle,
            style = RoomBeatTheme.typography.bodyMd.copy(fontSize = 11.sp),
            color = TextDim
        )
    }
}

@Preview(name = "Home Screen", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
fun ModeSelectScreenPreview() {
    RoomBeatTheme {
        ModeSelectScreen()
    }
}
