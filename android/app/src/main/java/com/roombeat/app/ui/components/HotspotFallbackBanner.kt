package com.roombeat.app.ui.components

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextMuted

/**
 * Action string for opening Android Tethering and Portable Hotspot settings.
 */
const val ACTION_TETHER_SETTINGS = "android.settings.TETHER_SETTINGS"

/**
 * Safely launches Android Tethering & Portable Hotspot settings with fallback intents.
 */
fun launchHotspotSettings(context: Context) {
    val intents = listOf(
        Intent(ACTION_TETHER_SETTINGS),
        Intent(Settings.ACTION_WIRELESS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS)
    )
    for (intent in intents) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        } catch (_: Exception) {
            // Try next fallback
        }
    }
}

/**
 * Friendly guidance card shown when the Wi-Fi router blocks phones from talking directly.
 */
@Composable
fun HotspotFallbackBanner(
    modifier: Modifier = Modifier,
    onOpenHotspotSettings: (() -> Unit)? = null,
    onShowDetails: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null
) {
    val context = LocalContext.current

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, SyncAmber.copy(alpha = 0.65f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("hotspot_fallback_banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(SyncAmber, CircleShape)
                )
                Text(
                    text = "This Wi-Fi blocks speaker sync",
                    style = RoomBeatTheme.typography.headingMd.copy(fontSize = 16.sp),
                    color = SyncAmber,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = "Turn on your phone's hotspot and connect the other phones to it for a fast, direct connection.",
                fontFamily = GeneralSansFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = TextBone
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TactileKeycapButton(
                    onClick = {
                        if (onOpenHotspotSettings != null) {
                            onOpenHotspotSettings()
                        } else {
                            launchHotspotSettings(context)
                        }
                    },
                    variant = TactileButtonVariant.PRIMARY,
                    cornerRadius = 10.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp)
                        .testTag("hotspot_settings_button")
                ) {
                    Text(
                        text = "Open Hotspot",
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (onShowDetails != null) {
                    TactileKeycapButton(
                        onClick = onShowDetails,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 10.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("hotspot_details_button")
                    ) {
                        Text(
                            text = "Why?",
                            color = TextMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                if (onDismiss != null) {
                    TactileKeycapButton(
                        onClick = onDismiss,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 10.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("hotspot_dismiss_button")
                    ) {
                        Text(
                            text = "Hide",
                            color = TextMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Hotspot Fallback Banner", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
fun HotspotFallbackBannerPreview() {
    RoomBeatTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            HotspotFallbackBanner(
                onOpenHotspotSettings = {},
                onShowDetails = {},
                onDismiss = {}
            )
        }
    }
}
