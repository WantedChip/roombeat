package com.roombeat.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.SyncRed
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextMuted

/**
 * Operating mode for [CaptureConsentDialog].
 */
enum class CaptureConsentDialogMode {
    EXPLANATION,
    REJECTED
}

/**
 * State holder for managing [CaptureConsentDialog] visibility and mode.
 */
class CaptureConsentDialogState(
    initialOpen: Boolean = false,
    initialMode: CaptureConsentDialogMode = CaptureConsentDialogMode.EXPLANATION
) {
    var isOpen by mutableStateOf(initialOpen)
    var mode by mutableStateOf(initialMode)

    fun showExplanation() {
        mode = CaptureConsentDialogMode.EXPLANATION
        isOpen = true
    }

    fun showRejected() {
        mode = CaptureConsentDialogMode.REJECTED
        isOpen = true
    }

    fun dismiss() {
        isOpen = false
    }
}

@Composable
fun rememberCaptureConsentDialogState(
    initialOpen: Boolean = false,
    initialMode: CaptureConsentDialogMode = CaptureConsentDialogMode.EXPLANATION
): CaptureConsentDialogState {
    return remember { CaptureConsentDialogState(initialOpen, initialMode) }
}

/**
 * Friendly explanation dialog shown before Android asks to share audio from other apps.
 */
@Composable
fun CaptureConsentDialog(
    isOpen: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    mode: CaptureConsentDialogMode = CaptureConsentDialogMode.EXPLANATION,
    onSwitchToLocalPlayback: (() -> Unit)? = null
) {
    if (!isOpen) return

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfacePanel,
            border = BorderStroke(1.dp, if (mode == CaptureConsentDialogMode.REJECTED) SyncRed else BorderActive),
            modifier = modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("capture_consent_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = if (mode == CaptureConsentDialogMode.EXPLANATION) {
                        "Share audio from other apps"
                    } else {
                        "Permission needed"
                    },
                    style = RoomBeatTheme.typography.headingMd.copy(fontSize = 20.sp),
                    color = TextBone,
                    modifier = Modifier.testTag("capture_consent_title")
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(BorderMilled)
                )

                if (mode == CaptureConsentDialogMode.EXPLANATION) {
                    Text(
                        text = "RoomBeat can play sound from apps like YouTube, SoundCloud, or VLC on every phone in your room.",
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = TextMuted,
                        modifier = Modifier.testTag("capture_consent_explanation_text")
                    )

                    RecessedPanel(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 12.dp
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.testTag("capture_consent_technical_note")
                        ) {
                            Text(
                                text = "Privacy promise",
                                fontFamily = GeneralSansFontFamily,
                                fontSize = 13.sp,
                                color = SyncGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Android will ask for permission each time you start sharing. RoomBeat only shares music audio — never your screen, camera, microphone, or messages.",
                                fontFamily = GeneralSansFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = TextMuted
                            )
                        }
                    }
                } else {
                    Text(
                        text = "RoomBeat needs Android's audio sharing permission to stream sound from other apps.",
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = TextMuted,
                        modifier = Modifier.testTag("capture_consent_explanation_text")
                    )

                    RecessedPanel(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 12.dp
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.testTag("capture_consent_technical_note")
                        ) {
                            Text(
                                text = "You can try again and tap Allow, or pick songs from Local Music instead.",
                                fontFamily = GeneralSansFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = TextBone
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TactileKeycapButton(
                        onClick = onConfirm,
                        variant = TactileButtonVariant.PRIMARY,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("capture_consent_confirm_button")
                    ) {
                        Text(
                            text = if (mode == CaptureConsentDialogMode.EXPLANATION) "Continue" else "Try Again",
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    if (mode == CaptureConsentDialogMode.REJECTED && onSwitchToLocalPlayback != null) {
                        TactileKeycapButton(
                            onClick = onSwitchToLocalPlayback,
                            variant = TactileButtonVariant.SURFACE,
                            cornerRadius = 12.dp,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("capture_consent_switch_storage_button")
                        ) {
                            Text(
                                text = "Use Local Music Instead",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    TactileKeycapButton(
                        onClick = onDismiss,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("capture_consent_cancel_button")
                    ) {
                        Text(
                            text = "Cancel",
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Other Apps Consent", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
fun CaptureConsentDialogExplanationPreview() {
    RoomBeatTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            CaptureConsentDialog(
                isOpen = true,
                mode = CaptureConsentDialogMode.EXPLANATION,
                onConfirm = {},
                onDismiss = {}
            )
        }
    }
}
