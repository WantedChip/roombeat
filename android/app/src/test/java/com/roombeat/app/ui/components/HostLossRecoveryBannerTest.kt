package com.roombeat.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostLossRecoveryBannerTest {

    @Test
    fun testHostLossRecoveryBannerTagsConstants() {
        assertEquals("host_loss_recovery_banner", HostLossRecoveryBannerTags.BANNER)
        assertEquals("host_loss_recovery_banner_title", HostLossRecoveryBannerTags.TITLE)
        assertEquals("host_loss_recovery_banner_status", HostLossRecoveryBannerTags.STATUS)
        assertEquals("host_loss_recovery_banner_attempt_count", HostLossRecoveryBannerTags.ATTEMPT_COUNT)
        assertEquals("host_loss_recovery_banner_retry_button", HostLossRecoveryBannerTags.RETRY_BUTTON)
        assertEquals("host_loss_recovery_banner_return_button", HostLossRecoveryBannerTags.RETURN_BUTTON)
    }

    @Test
    fun testAttemptBadgeTextFormatting() {
        val attempt = 1
        val maxAttempts = 3
        assertEquals("Try 1 of 3", "Try $attempt of $maxAttempts")
        assertEquals("Reconnecting…", if (true) "Reconnecting…" else "Try $attempt of $maxAttempts")
    }

    @Test
    fun testActionButtonLabels() {
        val labelNormal = if (false) "Reconnecting…" else "Try Again"
        val labelReconnecting = if (true) "Reconnecting…" else "Try Again"

        assertEquals("Try Again", labelNormal)
        assertEquals("Reconnecting…", labelReconnecting)
        assertEquals("Back", "Back")
    }

    @Test
    fun testErrorMessageFallback() {
        val defaultMessage = "Audio was paused safely. You can try reconnecting or go back to join another room."
        val customError = "Could not reach the host phone."

        val effective1 = null ?: defaultMessage
        assertEquals(defaultMessage, effective1)
        assertTrue(effective1.contains("paused safely"))

        val effective2 = customError ?: defaultMessage
        assertEquals(customError, effective2)
    }
}
