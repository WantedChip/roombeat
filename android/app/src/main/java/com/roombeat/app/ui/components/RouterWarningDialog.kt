package com.roombeat.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.window.Dialog
import com.roombeat.app.ui.theme.BorderActive
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SurfaceElevated
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextMuted

/**
 * Friendly help dialog explaining why some Wi-Fi networks interrupt speaker sync
 * and the easiest ways to fix it.
 */
@Composable
fun RouterWarningDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onProceed: (() -> Unit)? = null,
    onOpenHotspotSettings: (() -> Unit)? = null,
    jitterMs: Double? = null,
    packetLossRate: Double? = null
) {
    val context = LocalContext.current

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfacePanel,
            border = BorderStroke(1.dp, BorderActive),
            modifier = modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("router_warning_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Wi-Fi is blocking sync",
                    style = RoomBeatTheme.typography.headingMd.copy(fontSize = 20.sp),
                    color = TextBone
                )

                Text(
                    text = "Some public, guest, or home Wi-Fi routers stop phones from talking directly to each other. Here are three easy ways to fix it:",
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = TextMuted
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ResolutionStepItem(
                        stepNumber = "1",
                        title = "Use your phone's hotspot",
                        description = "Turn on Personal Hotspot on this phone and connect the other phones to it. Works without mobile data.",
                        isRecommended = true
                    )

                    ResolutionStepItem(
                        stepNumber = "2",
                        title = "Move to 5 GHz Wi-Fi",
                        description = "If your router has two Wi-Fi names, connect all phones to the 5 GHz one for a steadier signal.",
                        isRecommended = false
                    )

                    ResolutionStepItem(
                        stepNumber = "3",
                        title = "Avoid guest networks",
                        description = "Guest Wi-Fi usually isolates devices. Switch all phones to your main network.",
                        isRecommended = false
                    )
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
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
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("dialog_hotspot_settings_button")
                    ) {
                        Text(
                            text = "Open Hotspot Settings",
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onProceed != null) {
                            TactileKeycapButton(
                                onClick = onProceed,
                                variant = TactileButtonVariant.SURFACE,
                                cornerRadius = 12.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("dialog_proceed_button")
                            ) {
                                Text(
                                    text = "Continue",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        TactileKeycapButton(
                            onClick = onDismiss,
                            variant = TactileButtonVariant.SURFACE,
                            cornerRadius = 12.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dialog_dismiss_button")
                        ) {
                            Text(
                                text = "Close",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResolutionStepItem(
    stepNumber: String,
    title: String,
    description: String,
    isRecommended: Boolean
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceElevated,
        border = BorderStroke(1.dp, if (isRecommended) SyncAmber.copy(alpha = 0.7f) else BorderMilled),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stepNumber,
                    fontFamily = GeneralSansFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = if (isRecommended) SyncAmber else TextMuted
                )
                Text(
                    text = if (isRecommended) "$title (Best)" else title,
                    fontFamily = GeneralSansFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = TextBone
                )
            }
            Text(
                text = description,
                fontFamily = GeneralSansFontFamily,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = TextMuted
            )
        }
    }
}

@Preview(name = "Wi-Fi Help Dialog", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
fun RouterWarningDialogPreview() {
    RoomBeatTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            RouterWarningDialog(
                onDismiss = {},
                onProceed = {},
                onOpenHotspotSettings = {}
            )
        }
    }
}
