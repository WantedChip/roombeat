package com.roombeat.app.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.roombeat.app.ui.theme.BorderActive
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.CabinetGroteskFontFamily
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextMuted

/**
 * UI Test tags for [DisconnectConfirmationDialog].
 */
object DisconnectConfirmationDialogTags {
    const val DIALOG = "disconnect_confirmation_dialog"
    const val TITLE = "disconnect_confirmation_dialog_title"
    const val MESSAGE = "disconnect_confirmation_dialog_message"
    const val NODE_COUNT = "disconnect_confirmation_dialog_node_count"
    const val CONFIRM_BUTTON = "disconnect_confirmation_dialog_confirm_button"
    const val CANCEL_BUTTON = "disconnect_confirmation_dialog_cancel_button"
}

/**
 * Clean confirmation dialog when ending a room or leaving as a speaker.
 */
@Composable
fun DisconnectConfirmationDialog(
    isHost: Boolean,
    nodeCount: Int = 1,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dialogTag: String = DisconnectConfirmationDialogTags.DIALOG,
    confirmTag: String = DisconnectConfirmationDialogTags.CONFIRM_BUTTON,
    cancelTag: String = DisconnectConfirmationDialogTags.CANCEL_BUTTON
) {
    val speakerLabel = if (nodeCount == 1) "1 speaker" else "$nodeCount speakers"

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfacePanel,
            border = BorderStroke(1.dp, BorderActive),
            modifier = modifier
                .fillMaxWidth()
                .testTag(dialogTag)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = if (isHost) "End this room?" else "Leave this room?",
                    fontFamily = CabinetGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 21.sp,
                    color = TextBone,
                    modifier = Modifier.testTag(DisconnectConfirmationDialogTags.TITLE)
                )

                if (isHost && nodeCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceRecessed, RoundedCornerShape(10.dp))
                            .border(BorderStroke(1.dp, BorderMilled), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag(DisconnectConfirmationDialogTags.NODE_COUNT)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(if (nodeCount > 1) SyncGreen else SyncAmber, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$speakerLabel connected",
                                fontFamily = GeneralSansFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = TextBone
                            )
                        }
                    }
                }

                Text(
                    text = if (isHost) {
                        "Music will stop and all connected phones will return to the home screen."
                    } else {
                        "This phone will stop playing and return to the home screen."
                    },
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 14.sp,
                    color = TextMuted,
                    lineHeight = 20.sp,
                    modifier = Modifier.testTag(DisconnectConfirmationDialogTags.MESSAGE)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TactileKeycapButton(
                        onClick = onDismiss,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(cancelTag)
                    ) {
                        Text(
                            text = "Cancel",
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    TactileKeycapButton(
                        onClick = onConfirm,
                        variant = TactileButtonVariant.DESTRUCTIVE,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(confirmTag)
                    ) {
                        Text(
                            text = if (isHost) "End Room" else "Leave",
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "End Room Dialog", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun PreviewDisconnectConfirmationDialogHost() {
    RoomBeatTheme {
        DisconnectConfirmationDialog(
            isHost = true,
            nodeCount = 4,
            onConfirm = {},
            onDismiss = {}
        )
    }
}
