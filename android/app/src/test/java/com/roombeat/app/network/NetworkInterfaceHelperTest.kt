package com.roombeat.app.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class NetworkInterfaceHelperTest {

    @Test
    fun testIsHotspotInterface() {
        assertTrue(NetworkInterfaceHelper.isHotspotInterface("ap0"))
        assertTrue(NetworkInterfaceHelper.isHotspotInterface("ap1"))
        assertTrue(NetworkInterfaceHelper.isHotspotInterface("softap0"))
        assertTrue(NetworkInterfaceHelper.isHotspotInterface("swlan0"))
        assertTrue(NetworkInterfaceHelper.isHotspotInterface("p2p-wlan0-0"))
        assertTrue(NetworkInterfaceHelper.isHotspotInterface("rndis0"))

        assertFalse(NetworkInterfaceHelper.isHotspotInterface("wlan0"))
        assertFalse(NetworkInterfaceHelper.isHotspotInterface("eth0"))
        assertFalse(NetworkInterfaceHelper.isHotspotInterface("lo"))
        assertFalse(NetworkInterfaceHelper.isHotspotInterface("rmnet0"))
        assertFalse(NetworkInterfaceHelper.isHotspotInterface("tun0"))
    }

    @Test
    fun testIsWifiInterface() {
        assertTrue(NetworkInterfaceHelper.isWifiInterface("wlan0"))
        assertTrue(NetworkInterfaceHelper.isWifiInterface("wlan1"))
        assertTrue(NetworkInterfaceHelper.isWifiInterface("tiwlan0"))

        assertFalse(NetworkInterfaceHelper.isWifiInterface("eth0"))
        assertFalse(NetworkInterfaceHelper.isWifiInterface("ap0"))
        assertFalse(NetworkInterfaceHelper.isWifiInterface("softap0"))
        assertFalse(NetworkInterfaceHelper.isWifiInterface("lo"))
        assertFalse(NetworkInterfaceHelper.isWifiInterface("rmnet_data0"))
    }

    @Test
    fun testIsIgnoredInterfaces() {
        assertTrue(NetworkInterfaceHelper.isCellularInterface("rmnet0"))
        assertTrue(NetworkInterfaceHelper.isCellularInterface("rmnet_data1"))
        assertTrue(NetworkInterfaceHelper.isCellularInterface("v4-rmnet_data0"))
        assertTrue(NetworkInterfaceHelper.isCellularInterface("ccmni0"))
        assertTrue(NetworkInterfaceHelper.isCellularInterface("wwan0"))
        assertTrue(NetworkInterfaceHelper.isIgnoredInterface("rmnet_data0"))

        assertTrue(NetworkInterfaceHelper.isVpnOrVirtualInterface("tun0"))
        assertTrue(NetworkInterfaceHelper.isVpnOrVirtualInterface("tap0"))
        assertTrue(NetworkInterfaceHelper.isVpnOrVirtualInterface("wg0"))
        assertTrue(NetworkInterfaceHelper.isVpnOrVirtualInterface("ppp0"))
        assertTrue(NetworkInterfaceHelper.isVpnOrVirtualInterface("dummy0"))
        assertTrue(NetworkInterfaceHelper.isVpnOrVirtualInterface("veth123"))
        assertTrue(NetworkInterfaceHelper.isVpnOrVirtualInterface("lo"))
        assertTrue(NetworkInterfaceHelper.isIgnoredInterface("tun0"))

        assertFalse(NetworkInterfaceHelper.isIgnoredInterface("wlan0"))
        assertFalse(NetworkInterfaceHelper.isIgnoredInterface("ap0"))
        assertFalse(NetworkInterfaceHelper.isIgnoredInterface("eth0"))
    }

    @Test
    fun testIsUsableIpv4() {
        val validIp = InetAddress.getByName("192.168.1.100")
        assertTrue(NetworkInterfaceHelper.isUsableIpv4(validIp))

        val loopback = InetAddress.getByName("127.0.0.1")
        assertFalse(NetworkInterfaceHelper.isUsableIpv4(loopback))

        val anyLocal = InetAddress.getByName("0.0.0.0")
        assertFalse(NetworkInterfaceHelper.isUsableIpv4(anyLocal))

        val linkLocal = InetAddress.getByName("169.254.10.20")
        assertFalse(NetworkInterfaceHelper.isUsableIpv4(linkLocal))

        val multicast = InetAddress.getByName("239.255.42.99")
        assertFalse(NetworkInterfaceHelper.isUsableIpv4(multicast))

        val ipv6 = InetAddress.getByName("fe80::1")
        assertFalse(NetworkInterfaceHelper.isUsableIpv4(ipv6))
    }

    @Test
    fun testIsLoopbackOrAnyLocal() {
        assertTrue(NetworkInterfaceHelper.isLoopbackOrAnyLocal(null))
        assertTrue(NetworkInterfaceHelper.isLoopbackOrAnyLocal(""))
        assertTrue(NetworkInterfaceHelper.isLoopbackOrAnyLocal("127.0.0.1"))
        assertTrue(NetworkInterfaceHelper.isLoopbackOrAnyLocal("127.0.1.1"))
        assertTrue(NetworkInterfaceHelper.isLoopbackOrAnyLocal("0.0.0.0"))
        assertTrue(NetworkInterfaceHelper.isLoopbackOrAnyLocal("localhost"))
        assertFalse(NetworkInterfaceHelper.isLoopbackOrAnyLocal("192.168.1.50"))
        assertFalse(NetworkInterfaceHelper.isLoopbackOrAnyLocal("10.0.0.2"))
    }

    @Test
    fun testIsLinkLocalIpv4() {
        val linkLocal = InetAddress.getByName("169.254.10.20")
        assertTrue(NetworkInterfaceHelper.isLinkLocalIpv4(linkLocal))

        val normalIp = InetAddress.getByName("192.168.1.5")
        assertFalse(NetworkInterfaceHelper.isLinkLocalIpv4(normalIp))
    }

    @Test
    fun testFindBestHostAddressPrioritizesHotspotOverWifi() {
        val interfaces = listOf(
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "lo",
                isUp = true,
                isLoopback = true,
                addresses = listOf(InetAddress.getByName("127.0.0.1"))
            ),
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "wlan0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("192.168.1.150")),
                broadcastAddresses = listOf(InetAddress.getByName("192.168.1.255"))
            ),
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "ap0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("192.168.43.1")),
                broadcastAddresses = listOf(InetAddress.getByName("192.168.43.255"))
            )
        )

        val best = NetworkInterfaceHelper.findBestHostAddress(interfaces)
        assertNotNull(best)
        assertEquals("ap0", best!!.interfaceName)
        assertEquals("192.168.43.1", best.ipAddress)
        assertEquals("192.168.43.255", best.broadcastAddress)
        assertTrue(best.isHotspot)
        assertFalse(best.isWifi)
    }

    @Test
    fun testFindBestHostAddressSelectsWifiWhenNoHotspot() {
        val interfaces = listOf(
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "eth0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("10.0.0.50"))
            ),
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "wlan0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("192.168.1.200"))
            )
        )

        val best = NetworkInterfaceHelper.findBestHostAddress(interfaces)
        assertNotNull(best)
        assertEquals("wlan0", best!!.interfaceName)
        assertEquals("192.168.1.200", best.ipAddress)
        assertTrue(best.isWifi)
        assertFalse(best.isHotspot)
    }

    @Test
    fun testFindBestHostAddressFiltersLoopbackCellularVpnLinkLocalAndDown() {
        val interfaces = listOf(
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "lo",
                isUp = true,
                isLoopback = true,
                addresses = listOf(InetAddress.getByName("127.0.0.1"))
            ),
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "rmnet_data0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("10.42.88.19"))
            ),
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "tun0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("10.8.0.2"))
            ),
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "dummy0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("192.0.2.1"))
            ),
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "wlan0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("169.254.44.10"))
            ),
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "ap0",
                isUp = false,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("192.168.43.1"))
            )
        )

        assertNull(NetworkInterfaceHelper.findBestHostAddress(interfaces))
    }

    @Test
    fun testFindBestHostAddressFiltersIpv6Only() {
        val interfaces = listOf(
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "wlan0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(
                    InetAddress.getByName("fe80::20c:29ff:fe4a:3c05"),
                    InetAddress.getByName("2001:db8::1")
                )
            )
        )

        assertNull(NetworkInterfaceHelper.findBestHostAddress(interfaces))
    }

    @Test
    fun testFindBroadcastAddressesIncludesSubnetAndLimitedFallback() {
        val interfaces = listOf(
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "wlan0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("192.168.1.42")),
                broadcastAddresses = listOf(InetAddress.getByName("192.168.1.255"))
            ),
            NetworkInterfaceHelper.DiscoveredInterface(
                name = "rmnet0",
                isUp = true,
                isLoopback = false,
                addresses = listOf(InetAddress.getByName("10.10.10.5")),
                broadcastAddresses = listOf(InetAddress.getByName("10.10.10.255"))
            )
        )

        val broadcasts = NetworkInterfaceHelper.findBroadcastAddresses(interfaces)
        assertEquals(listOf("192.168.1.255", NetworkInterfaceHelper.LIMITED_BROADCAST_ADDRESS), broadcasts)
    }

    @Test
    fun testResolveBestHostAddressNeverReturnsLoopback() {
        val address = NetworkInterfaceHelper.resolveBestHostAddress()
        if (address != null) {
            assertFalse(NetworkInterfaceHelper.isLoopbackOrAnyLocal(address))
            assertTrue(address.contains("."))
        }
    }
}
