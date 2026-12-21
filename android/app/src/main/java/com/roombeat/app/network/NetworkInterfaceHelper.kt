package com.roombeat.app.network

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Collections
import java.util.Enumeration

/**
 * Helper to detect local network interfaces and extract the active LAN IPv4 address
 * for Wi-Fi or Portable Hotspot operation in RoomBeat.
 *
 * Strictly ignores loopback, cellular, VPN/tunnel, virtual, and link-local (169.254.x.x)
 * interfaces so RoomBeat never advertises an unreachable address.
 */
object NetworkInterfaceHelper {

    const val DEFAULT_SERVER_PORT = 8080
    val PORT_FALLBACK_RANGE = 8080..8089
    const val LIMITED_BROADCAST_ADDRESS = "255.255.255.255"

    /**
     * Information about a usable local LAN network address.
     */
    data class NetworkAddressInfo(
        val interfaceName: String,
        val ipAddress: String,
        val isHotspot: Boolean,
        val isWifi: Boolean,
        val broadcastAddress: String? = null
    )

    /**
     * Pure representation of a network interface to support deterministic unit testing.
     */
    data class DiscoveredInterface(
        val name: String,
        val isUp: Boolean,
        val isLoopback: Boolean,
        val addresses: List<InetAddress>,
        val broadcastAddresses: List<InetAddress> = emptyList()
    )

    // Regex patterns for mobile Hotspot / SoftAP interfaces (ap0, softap0, swlan0, p2p0, etc.)
    private val HOTSPOT_REGEX = Regex("^(ap|softap|swlan|p2p|wigig|rndis).*$", RegexOption.IGNORE_CASE)

    // Regex patterns for mobile Wi-Fi client interfaces (wlan0, tiwlan0, etc.)
    private val WIFI_REGEX = Regex("^(wlan|tiwlan).*$", RegexOption.IGNORE_CASE)

    // Regex patterns for cellular / mobile data interfaces that must never be used for LAN rooms
    private val CELLULAR_REGEX = Regex(
        "^(rmnet|v4-rmnet|ccmni|wwan|seth_w|svnet|qmi|clat|pdp|embms|epdg).*$",
        RegexOption.IGNORE_CASE
    )

    // Regex patterns for VPN, tunnel, loopback, and virtual interfaces
    private val VPN_OR_VIRTUAL_REGEX = Regex(
        "^(tun|tap|ppp|ipsec|wg|dummy|veth|sit|bond|bridge|virbr|docker|lo|ifb|gre).*$",
        RegexOption.IGNORE_CASE
    )

    /**
     * Checks if an interface name is a known cellular data interface.
     */
    fun isCellularInterface(name: String): Boolean {
        return CELLULAR_REGEX.matches(name.lowercase())
    }

    /**
     * Checks if an interface name is a VPN, tunnel, loopback, or virtual interface.
     */
    fun isVpnOrVirtualInterface(name: String): Boolean {
        return VPN_OR_VIRTUAL_REGEX.matches(name.lowercase())
    }

    /**
     * Checks if an interface should be excluded from local Wi-Fi/Hotspot LAN discovery.
     */
    fun isIgnoredInterface(name: String): Boolean {
        return isCellularInterface(name) || isVpnOrVirtualInterface(name)
    }

    /**
     * Checks if an interface name is a known hotspot/AP interface.
     */
    fun isHotspotInterface(name: String): Boolean {
        val lower = name.lowercase()
        if (isIgnoredInterface(lower)) return false
        return HOTSPOT_REGEX.matches(lower) || lower.contains("softap") || lower.startsWith("ap")
    }

    /**
     * Checks if an interface name is a known Wi-Fi client interface.
     */
    fun isWifiInterface(name: String): Boolean {
        val lower = name.lowercase()
        if (isIgnoredInterface(lower)) return false
        return (WIFI_REGEX.matches(lower) || lower.startsWith("wlan")) && !isHotspotInterface(name)
    }

    /**
     * Checks if an address is an IPv4 link-local address (169.254.0.0/16 APIPA).
     */
    fun isLinkLocalIpv4(address: InetAddress): Boolean {
        return address.isLinkLocalAddress || (address.hostAddress?.startsWith("169.254.") == true)
    }

    /**
     * Checks if a raw IPv4 string is loopback (`127.x.x.x`) or unspecified (`0.0.0.0`).
     */
    fun isLoopbackOrAnyLocal(ipAddress: String?): Boolean {
        if (ipAddress.isNullOrBlank()) return true
        val trimmed = ipAddress.trim()
        return trimmed.startsWith("127.") ||
            trimmed == "0.0.0.0" ||
            trimmed == "::1" ||
            trimmed.equals("localhost", ignoreCase = true)
    }

    /**
     * Validates whether an [InetAddress] is a usable local LAN IPv4 address:
     * - Must be an IPv4 address
     * - Must NOT be loopback (127.0.0.0/8)
     * - Must NOT be any-local (0.0.0.0)
     * - Must NOT be multicast (224.0.0.0/4)
     * - Must NOT be link-local (169.254.0.0/16)
     */
    fun isUsableIpv4(address: InetAddress): Boolean {
        if (address !is Inet4Address) return false
        if (address.isLoopbackAddress) return false
        if (address.isAnyLocalAddress) return false
        if (address.isMulticastAddress) return false
        if (isLinkLocalIpv4(address)) return false
        val host = address.hostAddress ?: return false
        if (host.startsWith("127.")) return false
        if (host == "0.0.0.0") return false
        return true
    }

    /**
     * Resolves the best active local LAN IPv4 address among discovered interfaces.
     * Priority:
     * 1. Active Hotspot / SoftAP interface with valid non-link-local IPv4
     * 2. Active Wi-Fi interface with valid non-link-local IPv4
     * 3. Any other active non-ignored, non-loopback interface (e.g. Ethernet) with valid IPv4
     * 4. null when Wi-Fi and Hotspot are unavailable
     */
    fun findBestHostAddress(interfaces: List<DiscoveredInterface>): NetworkAddressInfo? {
        val candidates = mutableListOf<NetworkAddressInfo>()

        for (iface in interfaces) {
            if (!iface.isUp || iface.isLoopback || isIgnoredInterface(iface.name)) continue

            val isHotspot = isHotspotInterface(iface.name)
            val isWifi = isWifiInterface(iface.name)
            val broadcastIp = iface.broadcastAddresses
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isAnyLocalAddress }
                ?.hostAddress

            for (addr in iface.addresses) {
                if (isUsableIpv4(addr)) {
                    val hostAddress = addr.hostAddress ?: continue
                    candidates.add(
                        NetworkAddressInfo(
                            interfaceName = iface.name,
                            ipAddress = hostAddress,
                            isHotspot = isHotspot,
                            isWifi = isWifi,
                            broadcastAddress = broadcastIp
                        )
                    )
                }
            }
        }

        if (candidates.isEmpty()) return null

        // 1. Hotspot / Portable AP
        candidates.firstOrNull { it.isHotspot }?.let { return it }

        // 2. Wi-Fi client
        candidates.firstOrNull { it.isWifi }?.let { return it }

        // 3. Other non-ignored LAN interface (e.g. Ethernet)
        return candidates.first()
    }

    /**
     * Collects subnet broadcast IPv4 addresses for active Wi-Fi/Hotspot interfaces,
     * falling back to [LIMITED_BROADCAST_ADDRESS] (`255.255.255.255`).
     */
    fun findBroadcastAddresses(interfaces: List<DiscoveredInterface>): List<String> {
        val result = linkedSetOf<String>()
        for (iface in interfaces) {
            if (!iface.isUp || iface.isLoopback || isIgnoredInterface(iface.name)) continue
            if (!isHotspotInterface(iface.name) && !isWifiInterface(iface.name)) continue
            for (bcast in iface.broadcastAddresses) {
                val host = bcast.hostAddress
                if (bcast is Inet4Address && !host.isNullOrBlank() && !isLoopbackOrAnyLocal(host)) {
                    result.add(host)
                }
            }
        }
        result.add(LIMITED_BROADCAST_ADDRESS)
        return result.toList()
    }

    /**
     * Reads system network interfaces and returns them as a pure data list.
     */
    fun collectSystemInterfaces(): List<DiscoveredInterface> {
        val result = mutableListOf<DiscoveredInterface>()
        try {
            val enumeration: Enumeration<NetworkInterface>? = NetworkInterface.getNetworkInterfaces()
            if (enumeration != null) {
                for (iface in Collections.list(enumeration)) {
                    val isUp = try { iface.isUp } catch (_: Exception) { false }
                    val isLoopback = try { iface.isLoopback } catch (_: Exception) { false }
                    val ifAddrs = try { iface.interfaceAddresses } catch (_: Exception) { emptyList() }
                    val addrs = if (ifAddrs.isNotEmpty()) {
                        ifAddrs.mapNotNull { it.address }
                    } else {
                        try { Collections.list(iface.inetAddresses) } catch (_: Exception) { emptyList() }
                    }
                    val broadcasts = ifAddrs.mapNotNull { it.broadcast }
                    result.add(
                        DiscoveredInterface(
                            name = iface.name,
                            isUp = isUp,
                            isLoopback = isLoopback,
                            addresses = addrs,
                            broadcastAddresses = broadcasts
                        )
                    )
                }
            }
        } catch (_: Exception) {
            // Defensive handling against system security or I/O exceptions
        }
        return result
    }

    /**
     * Gets the best active Wi-Fi or Hotspot network address info on the device,
     * or `null` if no usable LAN connection is active.
     */
    fun getActiveNetworkInfo(): NetworkAddressInfo? {
        return findBestHostAddress(collectSystemInterfaces())
    }

    /**
     * Resolves the best active local LAN IPv4 address to bind or advertise,
     * or `null` when Wi-Fi and Hotspot are disconnected.
     */
    fun resolveBestHostAddress(): String? {
        return getActiveNetworkInfo()?.ipAddress
    }

    /**
     * Convenience alias for [resolveBestHostAddress].
     */
    fun getActiveLanIpv4(): String? = resolveBestHostAddress()

    /**
     * Returns true when a usable Wi-Fi, Hotspot, or Ethernet LAN IPv4 address is active.
     */
    fun isLanAvailable(): Boolean = getActiveNetworkInfo() != null

    /**
     * Returns active subnet broadcast addresses for UDP LAN discovery, including
     * [LIMITED_BROADCAST_ADDRESS] (`255.255.255.255`) as fallback.
     */
    fun getBroadcastAddresses(): List<InetAddress> {
        return findBroadcastAddresses(collectSystemInterfaces()).mapNotNull { ip ->
            try {
                InetAddress.getByName(ip)
            } catch (_: Exception) {
                null
            }
        }
    }
}
