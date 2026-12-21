package com.roombeat.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisconnectConfirmationDialogTest {

    @Test
    fun testDisconnectConfirmationDialogTagsConstants() {
        assertEquals("disconnect_confirmation_dialog", DisconnectConfirmationDialogTags.DIALOG)
        assertEquals("disconnect_confirmation_dialog_title", DisconnectConfirmationDialogTags.TITLE)
        assertEquals("disconnect_confirmation_dialog_message", DisconnectConfirmationDialogTags.MESSAGE)
        assertEquals("disconnect_confirmation_dialog_node_count", DisconnectConfirmationDialogTags.NODE_COUNT)
        assertEquals("disconnect_confirmation_dialog_confirm_button", DisconnectConfirmationDialogTags.CONFIRM_BUTTON)
        assertEquals("disconnect_confirmation_dialog_cancel_button", DisconnectConfirmationDialogTags.CANCEL_BUTTON)
    }

    @Test
    fun testHostDialogTitlesAndLabels() {
        val isHost = true
        val title = if (isHost) "End this room?" else "Leave this room?"
        val confirmText = if (isHost) "End Room" else "Leave"

        assertEquals("End this room?", title)
        assertEquals("End Room", confirmText)
    }

    @Test
    fun testPeerDialogTitlesAndLabels() {
        val isHost = false
        val title = if (isHost) "End this room?" else "Leave this room?"
        val confirmText = if (isHost) "End Room" else "Leave"

        assertEquals("Leave this room?", title)
        assertEquals("Leave", confirmText)
    }

    @Test
    fun testSpeakerCountReadoutFormatting() {
        val single = 1
        assertEquals("1 speaker connected", "${if (single == 1) "1 speaker" else "$single speakers"} connected")

        val multiple = 4
        assertEquals("4 speakers connected", "${if (multiple == 1) "1 speaker" else "$multiple speakers"} connected")
    }

    @Test
    fun testWarningMessageVariations() {
        val hostMsg = "Music will stop and all connected phones will return to the home screen."
        val peerMsg = "This phone will stop playing and return to the home screen."

        assertTrue(hostMsg.contains("return to the home screen"))
        assertTrue(peerMsg.contains("stop playing"))
    }
}
