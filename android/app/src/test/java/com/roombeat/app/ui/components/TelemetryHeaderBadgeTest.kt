package com.roombeat.app.ui.components

import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.SyncRed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryHeaderBadgeTest {

    @Test
    fun testDefaultStreamTelemetryValues() {
        val telemetry = StreamTelemetry()
        assertEquals("HD Audio", telemetry.codec)
        assertEquals(48_000, telemetry.sampleRateHz)
        assertEquals(20, telemetry.frameDurationMs)
        assertEquals(0.0, telemetry.driftMs, 0.001)
        assertEquals(0.0, telemetry.packetLossPercent, 0.001)
        assertEquals("RoomBeat", telemetry.roomName)
        assertEquals(1, telemetry.peerCount)
        assertTrue(telemetry.isLocked)
        assertEquals("Live", telemetry.connectionStatus)
    }

    @Test
    fun testSpeakerCountPluralization() {
        assertEquals("1 speaker", StreamTelemetry(peerCount = 1).speakerCountLabel)
        assertEquals("2 speakers", StreamTelemetry(peerCount = 2).speakerCountLabel)
        assertEquals("5 speakers", StreamTelemetry(peerCount = 5).speakerCountLabel)
    }

    @Test
    fun testFormattedStreamTelemetrySoloAndMultiSpeaker() {
        assertEquals(
            "Playing on this phone",
            StreamTelemetry(peerCount = 1).formattedStreamTelemetry
        )
        assertEquals(
            "Speakers in sync · ±0.4 ms",
            StreamTelemetry(peerCount = 3, driftMs = 0.4, packetLossPercent = 0.0).formattedStreamTelemetry
        )
        assertEquals(
            "Re-syncing speakers…",
            StreamTelemetry(peerCount = 3, driftMs = 2.0, packetLossPercent = 0.0).formattedStreamTelemetry
        )
        assertEquals(
            "Weak Wi-Fi signal · Move closer or use Hotspot",
            StreamTelemetry(peerCount = 3, driftMs = 0.3, packetLossPercent = 3.5).formattedStreamTelemetry
        )
    }

    @Test
    fun testFormattedDriftOutput() {
        assertEquals("±0.4ms", StreamTelemetry(driftMs = 0.4).formattedDrift)
        assertEquals("±1.2ms", StreamTelemetry(driftMs = -1.2).formattedDrift)
    }

    @Test
    fun testDriftStatusColorMapping() {
        assertEquals(SyncGreen, StreamTelemetry(peerCount = 1, driftMs = 5.0, packetLossPercent = 10.0).driftStatusColor)
        assertEquals(SyncGreen, StreamTelemetry(peerCount = 3, driftMs = 0.3, packetLossPercent = 0.0).driftStatusColor)
        assertEquals(SyncAmber, StreamTelemetry(peerCount = 3, driftMs = 1.8, packetLossPercent = 0.0).driftStatusColor)
        assertEquals(SyncRed, StreamTelemetry(peerCount = 3, driftMs = 0.3, packetLossPercent = 2.5).driftStatusColor)
    }

    @Test
    fun testTestTagsConstants() {
        assertEquals("telemetry_header_badge_container", TelemetryHeaderBadgeTags.CONTAINER)
        assertEquals("telemetry_room_name", TelemetryHeaderBadgeTags.ROOM_NAME)
        assertEquals("telemetry_peer_count", TelemetryHeaderBadgeTags.PEER_COUNT)
        assertEquals("telemetry_connection_status", TelemetryHeaderBadgeTags.CONNECTION_STATUS)
        assertEquals("telemetry_stream_telemetry", TelemetryHeaderBadgeTags.STREAM_TELEMETRY)
        assertEquals("telemetry_codec_badge", TelemetryHeaderBadgeTags.CODEC_BADGE)
        assertEquals("telemetry_sync_beacon", TelemetryHeaderBadgeTags.SYNC_BEACON)
        assertEquals("telemetry_drift_readout", TelemetryHeaderBadgeTags.DRIFT_READOUT)
    }
}
