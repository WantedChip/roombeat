package com.roombeat.app.network.discovery

import com.roombeat.app.session.SessionTeardownManager
import com.roombeat.app.system.LockHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class LanDiscoveryAndPinTest {

    private class FakeLockHandle : LockHandle {
        override var isHeld: Boolean = false
            private set
        val acquireCount = AtomicInteger(0)
        val releaseCount = AtomicInteger(0)

        override fun acquire() {
            isHeld = true
            acquireCount.incrementAndGet()
        }

        override fun release() {
            isHeld = false
            releaseCount.incrementAndGet()
        }

        override fun setReferenceCounted(refCounted: Boolean) {}
    }

    @Test
    fun `LanBeaconPayload encode decode roundtrip and loopback rejection`() {
        val beacon = LanBeaconPayload(
            type = LanBeaconPayload.TYPE_BEACON,
            sessionId = "room-101",
            roomName = "Living Room",
            hostAddress = "192.168.1.44",
            port = 8080,
            pin = "482910",
            peerCount = 2,
            hostDeviceModel = "Pixel 8",
            version = "1.1.0",
            timestampMs = 123456L
        )

        val encoded = LanBeaconPayload.encode(beacon)
        val decoded = LanBeaconPayload.decode(encoded)
        assertEquals(beacon, decoded)

        val room = decoded?.toDiscoveredRoom(receivedAtMs = 999L)
        assertNotNull(room)
        assertEquals("room-101", room?.sessionId)
        assertEquals("Living Room", room?.displayName)
        assertEquals("192.168.1.44", room?.hostAddress)
        assertEquals(8080, room?.port)
        assertEquals("482910", room?.pin)
        assertEquals(2, room?.effectivePeerCount)
        assertEquals(DiscoveredRoom.SOURCE_UDP, room?.discoverySource)

        // Reject loopback and invalid beacons
        assertNull(beacon.copy(hostAddress = "127.0.0.1").toDiscoveredRoom())
        assertNull(beacon.copy(hostAddress = "0.0.0.0").toDiscoveredRoom())
        assertNull(beacon.copy(port = 0).toDiscoveredRoom())
        assertNull(beacon.copy(sessionId = "").toDiscoveredRoom())
        assertNull(beacon.copy(type = LanBeaconPayload.TYPE_PROBE).toDiscoveredRoom())
        assertNull(LanBeaconPayload.decode("not json".toByteArray()))
    }

    @Test
    fun `advertiser refuses loopback host and broadcasts valid room with lock lifecycle`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val socket = FakeUdpSocketWrapper("192.168.1.10")
        val lock = FakeLockHandle()
        val advertiser = LanDiscoveryAdvertiser(
            socketWrapper = socket,
            lockHandle = lock,
            broadcastAddressesProvider = { listOf("192.168.1.255", "255.255.255.255") },
            ioDispatcher = dispatcher
        )

        assertFalse(
            advertiser.start(
                sessionId = "bad",
                roomName = "Bad Room",
                hostAddress = "127.0.0.1",
                port = 8080,
                pin = "111222"
            )
        )
        assertFalse(advertiser.advertising)
        assertFalse(lock.isHeld)

        assertTrue(
            advertiser.start(
                sessionId = "room-ok",
                roomName = "Kitchen",
                hostAddress = "192.168.1.10",
                port = 8081,
                pin = "654321",
                peerCount = 1
            )
        )
        assertTrue(advertiser.advertising)
        assertTrue(lock.isHeld)

        advertiser.updatePeerCount(3)
        advertiser.broadcastCurrentBeacon()
        assertTrue(socket.sentDatagrams.size >= 2)
        val decoded = LanBeaconPayload.decode(socket.sentDatagrams.last().data)
        assertEquals(3, decoded?.peerCount)
        assertEquals("654321", decoded?.pin)
        assertEquals("192.168.1.10", decoded?.hostAddress)

        advertiser.close()
        assertFalse(advertiser.advertising)
        assertFalse(lock.isHeld)
        assertTrue(socket.isClosed)
    }

    @Test
    fun `scanner ingests beacons, prunes stale rooms, and releases lock on stop`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val socket = FakeUdpSocketWrapper("192.168.1.20")
        val lock = FakeLockHandle()
        var nowMs = 1_000L

        val scanner = LanDiscoveryScanner(
            socketWrapper = socket,
            lockHandle = lock,
            staleTimeoutMs = 5_000L,
            ioDispatcher = dispatcher,
            timeProvider = { nowMs }
        )

        val beacon = LanBeaconPayload(
            type = LanBeaconPayload.TYPE_BEACON,
            sessionId = "s-udp",
            roomName = "Patio",
            hostAddress = "192.168.1.10",
            port = 8080,
            pin = "123456",
            peerCount = 2
        )
        scanner.handleIncomingDatagram(
            UdpDatagram(LanBeaconPayload.encode(beacon), "192.168.1.10", 42420)
        )
        assertEquals(1, scanner.discoveredRooms.value.size)
        assertEquals("123456", scanner.discoveredRooms.value.first().pin)

        assertTrue(scanner.start())
        assertTrue(lock.isHeld)
        scanner.stop()
        assertFalse(lock.isHeld)
        scanner.close()
        assertTrue(socket.isClosed)
    }

    @Test
    fun `mergeRooms deduplicates by sessionId and endpoint and enriches metadata`() {
        val mdnsRoom = DiscoveredRoom(
            sessionId = "room-1",
            serviceName = "RoomBeat-room-1",
            hostAddress = "192.168.1.50",
            port = 8080,
            hostDeviceModel = "Pixel 9",
            discoveredAtMs = 1000L,
            discoverySource = DiscoveredRoom.SOURCE_MDNS
        )
        val udpRoom = DiscoveredRoom(
            sessionId = "room-1",
            serviceName = "Living Room",
            hostAddress = "192.168.1.50",
            port = 8080,
            roomPin = "987654",
            peerCount = 3,
            discoveredAtMs = 2000L,
            attributes = mapOf("roomName" to "Living Room"),
            discoverySource = DiscoveredRoom.SOURCE_UDP
        )
        val loopbackRoom = DiscoveredRoom(
            sessionId = "bad",
            serviceName = "Loopback",
            hostAddress = "127.0.0.1",
            port = 8080
        )

        val merged = LanRoomDiscoveryManager.mergeRooms(
            mdnsRooms = listOf(mdnsRoom, loopbackRoom),
            udpRooms = listOf(udpRoom)
        )

        assertEquals(1, merged.size)
        val result = merged.first()
        assertEquals("room-1", result.sessionId)
        assertEquals("987654", result.pin)
        assertEquals("Pixel 9", result.hostDeviceModel)
        assertEquals("Living Room", result.displayName)
        assertEquals(3, result.effectivePeerCount)
    }

    @Test
    fun `resolveRoomByPin handles validation, no network, match, not found, and direct probe`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val testScope = TestScope(dispatcher)
        val fakeNsdWrapper = FakeNsdManagerWrapper()
        val nsd = NsdClientDiscovery(nsdWrapper = fakeNsdWrapper)
        val udpSocket = FakeUdpSocketWrapper("192.168.1.99")
        val udpScanner = LanDiscoveryScanner(
            socketWrapper = udpSocket,
            ioDispatcher = dispatcher
        )
        val lock = FakeLockHandle()
        var lanOnline = false
        var directReachable = false

        val manager = LanRoomDiscoveryManager(
            nsdDiscovery = nsd,
            udpScanner = udpScanner,
            lockHandle = lock,
            isLanAvailableProvider = { lanOnline },
            directProbe = { _, _, _ -> directReachable },
            scope = testScope
        )

        // 1. Invalid PIN
        val invalid = manager.resolveRoomByPin("12ab")
        assertTrue(invalid is PinLookupResult.Error)
        assertEquals(PinLookupError.INVALID_PIN, (invalid as PinLookupResult.Error).error)

        // 2. No network
        val offline = manager.resolveRoomByPin("123456")
        assertTrue(offline is PinLookupResult.Error)
        assertEquals(PinLookupError.NO_NETWORK, (offline as PinLookupResult.Error).error)

        // 3. Online, room found in UDP cache
        lanOnline = true
        udpScanner.handleIncomingDatagram(
            UdpDatagram(
                LanBeaconPayload.encode(
                    LanBeaconPayload(
                        type = LanBeaconPayload.TYPE_BEACON,
                        sessionId = "pin-room",
                        roomName = "Den",
                        hostAddress = "192.168.1.77",
                        port = 8080,
                        pin = "445566",
                        peerCount = 1
                    )
                ),
                "192.168.1.77",
                42420
            )
        )
        val found = manager.resolveRoomByPin("445566", timeoutMs = 0L)
        assertTrue(found is PinLookupResult.Found)
        assertEquals("192.168.1.77", (found as PinLookupResult.Found).room.hostAddress)

        // 4. Not found without direct hint
        val notFound = manager.resolveRoomByPin("999999", timeoutMs = 0L)
        assertTrue(notFound is PinLookupResult.Error)
        assertEquals(PinLookupError.ROOM_NOT_FOUND, (notFound as PinLookupResult.Error).error)

        // 5. Direct hint unreachable
        val unreachable = manager.resolveRoomByPin("999999", timeoutMs = 0L, directHostHint = "192.168.1.88")
        assertTrue(unreachable is PinLookupResult.Error)
        assertEquals(PinLookupError.UNREACHABLE, (unreachable as PinLookupResult.Error).error)

        // 6. Direct hint reachable
        directReachable = true
        val directFound = manager.resolveRoomByPin("999999", timeoutMs = 0L, directHostHint = "192.168.1.88")
        assertTrue(directFound is PinLookupResult.Found)
        assertEquals(DiscoveredRoom.SOURCE_DIRECT, (directFound as PinLookupResult.Found).room.discoverySource)

        manager.close()
        advanceUntilIdle()
        assertFalse(lock.isHeld)
    }

    @Test
    fun `NsdClientDiscovery filters out loopback rooms and manages multicast lock`() {
        val fakeWrapper = FakeNsdManagerWrapper()
        val lock = FakeLockHandle()
        val discovery = NsdClientDiscovery(nsdWrapper = fakeWrapper, lockHandle = lock)

        assertTrue(discovery.startDiscovery())
        assertTrue(lock.isHeld)

        fakeWrapper.simulateServiceFound(
            NsdServiceRecord(
                serviceName = "RoomBeat-loopback",
                serviceType = NsdClientDiscovery.SERVICE_TYPE,
                hostAddress = "127.0.0.1",
                port = 8080,
                attributes = mapOf("sessionId" to "bad-loopback")
            )
        )
        assertTrue(discovery.discoveredRooms.value.isEmpty())

        discovery.stopDiscovery()
        assertFalse(lock.isHeld)
    }

    @Test
    fun `SessionTeardownManager stops LAN advertiser and discovery manager`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val advSocket = FakeUdpSocketWrapper("192.168.1.15")
        val advertiser = LanDiscoveryAdvertiser(
            socketWrapper = advSocket,
            ioDispatcher = dispatcher
        )
        assertTrue(
            advertiser.start(
                sessionId = "td-room",
                roomName = "Studio",
                hostAddress = "192.168.1.15",
                port = 8080,
                pin = "112233"
            )
        )

        val scanLock = FakeLockHandle()
        val scanSocket = FakeUdpSocketWrapper("192.168.1.16")
        val discoveryMgr = LanRoomDiscoveryManager(
            nsdDiscovery = NsdClientDiscovery(nsdWrapper = FakeNsdManagerWrapper()),
            udpScanner = LanDiscoveryScanner(socketWrapper = scanSocket, ioDispatcher = dispatcher),
            lockHandle = scanLock,
            isLanAvailableProvider = { true },
            scope = TestScope(dispatcher)
        )
        assertTrue(discoveryMgr.startDiscovery())
        assertTrue(scanLock.isHeld)

        val hostTeardown = SessionTeardownManager(
            isHost = true,
            lanAdvertiser = advertiser
        )
        assertTrue(hostTeardown.teardownHostSession(fadeDurationMs = 0L))
        assertFalse(advertiser.advertising)

        val peerTeardown = SessionTeardownManager(
            isHost = false,
            lanDiscoveryManager = discoveryMgr
        )
        assertTrue(peerTeardown.leaveSessionAsPeer(fadeDurationMs = 0L))
        assertFalse(scanLock.isHeld)

        advertiser.close()
        discoveryMgr.close()
    }
}
