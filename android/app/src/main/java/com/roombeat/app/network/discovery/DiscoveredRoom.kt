package com.roombeat.app.network.discovery

import kotlinx.serialization.Serializable

/**
 * Represents a RoomBeat host room discovered on the local Wi-Fi or hotspot network
 * via mDNS/NSD or UDP broadcast discovery.
 *
 * @property sessionId Unique identifier for the RoomBeat session.
 * @property serviceName The mDNS service instance name or room beacon label.
 * @property hostAddress IPv4 address of the host device (never loopback).
 * @property port Active TCP control plane socket port on the host.
 * @property hostDeviceModel Human-readable device manufacturer and model.
 * @property attributes Raw TXT record key-value pairs advertised by the host.
 * @property discoveredAtMs Timestamp (in ms) when the service was discovered or last seen.
 * @property roomPin Optional 6-digit room PIN advertised for discovery matching.
 * @property peerCount Number of currently connected peer devices in the room.
 * @property discoverySource Discovery mechanism that found this room ("mdns" or "udp").
 */
@Serializable
data class DiscoveredRoom(
    val sessionId: String,
    val serviceName: String,
    val hostAddress: String,
    val port: Int,
    val hostDeviceModel: String = "",
    val attributes: Map<String, String> = emptyMap(),
    val discoveredAtMs: Long = System.currentTimeMillis(),
    val roomPin: String = "",
    val peerCount: Int = 0,
    val discoverySource: String = SOURCE_MDNS
) {
    companion object {
        const val SOURCE_MDNS = "mdns"
        const val SOURCE_UDP = "udp"
        const val SOURCE_DIRECT = "direct"
    }

    /**
     * Endpoint formatted as "host:port".
     */
    val endpoint: String
        get() = "$hostAddress:$port"

    /**
     * Protocol or app version reported by the host, or empty string if not advertised.
     */
    val version: String
        get() = attributes["version"] ?: ""

    /**
     * 6-digit room PIN advertised by the host, if present.
     */
    val pin: String
        get() = roomPin.ifBlank { attributes["pin"].orEmpty() }

    /**
     * Friendly room name suitable for consumer display.
     */
    val displayName: String
        get() = attributes["roomName"]?.ifBlank { null }
            ?: hostDeviceModel.ifBlank { null }
            ?: serviceName

    /**
     * Connected peer count reported by the host.
     */
    val effectivePeerCount: Int
        get() = if (peerCount > 0) peerCount else attributes["peerCount"]?.toIntOrNull() ?: 0

    /**
     * Verifies if this discovered room has valid non-loopback connectivity coordinates.
     */
    val isValid: Boolean
        get() = sessionId.isNotBlank() &&
            hostAddress.isNotBlank() &&
            !hostAddress.startsWith("127.") &&
            hostAddress != "0.0.0.0" &&
            port in 1..65535
}
