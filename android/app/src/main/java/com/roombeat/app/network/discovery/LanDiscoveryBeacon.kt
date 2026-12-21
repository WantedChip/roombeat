package com.roombeat.app.network.discovery

import android.content.Context
import android.util.Log
import com.roombeat.app.network.NetworkInterfaceHelper
import com.roombeat.app.system.DefaultLockFactory
import com.roombeat.app.system.LockHandle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * UDP LAN broadcast payload exchanged during automatic room discovery.
 * Serves as a resilient fallback alongside mDNS/NSD on routers that filter multicast traffic.
 */
@Serializable
data class LanBeaconPayload(
    val type: String = TYPE_BEACON,
    val sessionId: String = "",
    val roomName: String = "",
    val hostAddress: String = "",
    val port: Int = 0,
    val pin: String = "",
    val peerCount: Int = 0,
    val hostDeviceModel: String = "",
    val version: String = NsdHostService.DEFAULT_VERSION,
    val timestampMs: Long = 0L
) {
    companion object {
        const val TYPE_BEACON = "ROOMBEAT_BEACON"
        const val TYPE_PROBE = "ROOMBEAT_PROBE"
        const val DEFAULT_BEACON_PORT = 42420

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
        }

        fun encode(payload: LanBeaconPayload): ByteArray {
            return json.encodeToString(payload).toByteArray(StandardCharsets.UTF_8)
        }

        fun decode(bytes: ByteArray): LanBeaconPayload? {
            if (bytes.isEmpty()) return null
            return try {
                val text = String(bytes, StandardCharsets.UTF_8).trim()
                if (!text.startsWith("{")) return null
                json.decodeFromString<LanBeaconPayload>(text)
            } catch (_: Throwable) {
                null
            }
        }
    }

    /**
     * Converts a beacon payload into a [DiscoveredRoom] if it represents a valid host room.
     */
    fun toDiscoveredRoom(receivedAtMs: Long = System.currentTimeMillis()): DiscoveredRoom? {
        if (type != TYPE_BEACON) return null
        if (sessionId.isBlank() || NetworkInterfaceHelper.isLoopbackOrAnyLocal(hostAddress) || port !in 1..65535) {
            return null
        }
        val attrs = buildMap {
            put(NsdHostService.ATTRIBUTE_SESSION_ID, sessionId)
            put(NsdHostService.ATTRIBUTE_VERSION, version)
            if (hostDeviceModel.isNotBlank()) put(NsdHostService.ATTRIBUTE_HOST_MODEL, hostDeviceModel)
            if (roomName.isNotBlank()) put(NsdHostService.ATTRIBUTE_ROOM_NAME, roomName)
            if (pin.isNotBlank()) put(NsdHostService.ATTRIBUTE_PIN, pin)
            put(NsdHostService.ATTRIBUTE_PEER_COUNT, peerCount.coerceAtLeast(0).toString())
        }
        val label = roomName.ifBlank { hostDeviceModel.ifBlank { "RoomBeat-$sessionId" } }
        return DiscoveredRoom(
            sessionId = sessionId,
            serviceName = label,
            hostAddress = hostAddress,
            port = port,
            hostDeviceModel = hostDeviceModel,
            attributes = attrs,
            discoveredAtMs = receivedAtMs,
            roomPin = pin,
            peerCount = peerCount.coerceAtLeast(0),
            discoverySource = DiscoveredRoom.SOURCE_UDP
        )
    }
}

/**
 * Datagram packet model decoupling UDP sockets from JVM tests.
 */
data class UdpDatagram(
    val data: ByteArray,
    val address: String,
    val port: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as UdpDatagram
        return data.contentEquals(other.data) && address == other.address && port == other.port
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + address.hashCode()
        result = 31 * result + port
        return result
    }
}

/**
 * Socket abstraction for UDP broadcast discovery advertiser/scanner.
 */
interface UdpSocketWrapper : AutoCloseable {
    val isClosed: Boolean
    fun bind(port: Int)
    fun send(data: ByteArray, targetAddress: String, port: Int)
    fun receive(bufferSize: Int = 2048, timeoutMs: Int = 300): UdpDatagram?
    override fun close()
}

/**
 * Production [UdpSocketWrapper] backed by [DatagramSocket] with broadcast enabled.
 */
class RealUdpSocketWrapper : UdpSocketWrapper {
    companion object {
        private const val TAG = "RealUdpSocketWrapper"
    }

    private var socket: DatagramSocket? = null
    private val closed = AtomicBoolean(false)

    override val isClosed: Boolean get() = closed.get() || socket?.isClosed == true

    private fun getOrCreateSocket(bindPort: Int? = null): DatagramSocket {
        synchronized(this) {
            val existing = socket
            if (existing != null && !existing.isClosed) {
                return existing
            }
            val newSocket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                if (bindPort != null && bindPort > 0) {
                    bind(InetSocketAddress(bindPort))
                } else {
                    bind(InetSocketAddress(0))
                }
            }
            socket = newSocket
            return newSocket
        }
    }

    override fun bind(port: Int) {
        if (isClosed) return
        getOrCreateSocket(bindPort = port)
    }

    override fun send(data: ByteArray, targetAddress: String, port: Int) {
        if (isClosed) throw IOException("UDP socket is closed")
        val s = getOrCreateSocket()
        val target = InetAddress.getByName(targetAddress)
        s.send(DatagramPacket(data, data.size, target, port))
    }

    override fun receive(bufferSize: Int, timeoutMs: Int): UdpDatagram? {
        if (isClosed) return null
        return try {
            val s = getOrCreateSocket()
            s.soTimeout = timeoutMs
            val buffer = ByteArray(bufferSize)
            val packet = DatagramPacket(buffer, buffer.size)
            s.receive(packet)
            UdpDatagram(
                data = buffer.copyOf(packet.length),
                address = packet.address?.hostAddress.orEmpty(),
                port = packet.port
            )
        } catch (_: SocketTimeoutException) {
            null
        } catch (e: Exception) {
            if (!isClosed) {
                Log.w(TAG, "UDP receive error: ${e.message}")
            }
            null
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            try {
                socket?.close()
            } catch (_: Exception) {}
            socket = null
        }
    }
}

/**
 * Deterministic in-memory test double for [UdpSocketWrapper].
 */
class FakeUdpSocketWrapper(
    val localAddress: String = "192.168.1.50"
) : UdpSocketWrapper {
    private val closed = AtomicBoolean(false)
    var boundPort: Int = 0
        private set
    val sentDatagrams = CopyOnWriteArrayList<UdpDatagram>()
    val incomingQueue = LinkedBlockingQueue<UdpDatagram>()
    private val peers = CopyOnWriteArrayList<FakeUdpSocketWrapper>()

    override val isClosed: Boolean get() = closed.get()

    override fun bind(port: Int) {
        if (!isClosed) boundPort = port
    }

    override fun send(data: ByteArray, targetAddress: String, port: Int) {
        if (isClosed) throw IOException("Fake UDP socket is closed")
        sentDatagrams.add(UdpDatagram(data, targetAddress, port))
        val delivered = UdpDatagram(data, localAddress, if (boundPort > 0) boundPort else port)
        for (peer in peers) {
            if (!peer.isClosed) {
                peer.incomingQueue.offer(delivered)
            }
        }
    }

    override fun receive(bufferSize: Int, timeoutMs: Int): UdpDatagram? {
        if (isClosed) return null
        return try {
            incomingQueue.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            null
        }
    }

    fun link(other: FakeUdpSocketWrapper) {
        if (!peers.contains(other)) peers.add(other)
        if (!other.peers.contains(this)) other.peers.add(this)
    }

    fun enqueue(datagram: UdpDatagram) {
        if (!isClosed) incomingQueue.offer(datagram)
    }

    override fun close() {
        closed.set(true)
        incomingQueue.clear()
    }
}

/**
 * Host-side UDP LAN broadcast advertiser.
 * Periodically broadcasts room info (name, host IPv4, TCP port, 6-digit PIN, peer count)
 * to local subnet broadcast addresses and replies immediately to active discovery probes.
 */
class LanDiscoveryAdvertiser(
    private val context: Context? = null,
    private val beaconPort: Int = LanBeaconPayload.DEFAULT_BEACON_PORT,
    private val beaconIntervalMs: Long = DEFAULT_BEACON_INTERVAL_MS,
    private val socketWrapper: UdpSocketWrapper = RealUdpSocketWrapper(),
    private val lockHandle: LockHandle? = null,
    private val broadcastAddressesProvider: () -> List<String> = {
        NetworkInterfaceHelper.getBroadcastAddresses().mapNotNull { it.hostAddress }
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val timeProvider: () -> Long = { System.currentTimeMillis() }
) : AutoCloseable {

    companion object {
        private const val TAG = "LanDiscoveryAdvertiser"
        const val DEFAULT_BEACON_INTERVAL_MS = 1500L
        const val MULTICAST_LOCK_TAG = "RoomBeat:LanAdvertiser"
    }

    private val effectiveLock: LockHandle? = lockHandle ?: context?.let {
        try {
            DefaultLockFactory(it).createMulticastLock(MULTICAST_LOCK_TAG)?.apply {
                setReferenceCounted(false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to create MulticastLock: ${e.message}")
            null
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val isRunning = AtomicBoolean(false)
    private val isClosed = AtomicBoolean(false)
    private var beaconJob: Job? = null
    private var probeListenJob: Job? = null

    @Volatile
    private var currentBeacon: LanBeaconPayload? = null

    val advertising: Boolean get() = isRunning.get() && !isClosed.get()

    /**
     * Starts advertising the room via UDP broadcast beacons and responding to probes.
     * Rejects loopback or empty host addresses.
     */
    @Synchronized
    fun start(
        sessionId: String,
        roomName: String,
        hostAddress: String,
        port: Int,
        pin: String,
        peerCount: Int = 0,
        hostDeviceModel: String = NsdHostService.defaultDeviceModel(),
        version: String = NsdHostService.DEFAULT_VERSION
    ): Boolean {
        if (isClosed.get()) return false
        if (sessionId.isBlank() || NetworkInterfaceHelper.isLoopbackOrAnyLocal(hostAddress) || port !in 1..65535) {
            Log.w(TAG, "Refusing to advertise invalid room coordinates: $hostAddress:$port")
            return false
        }

        currentBeacon = LanBeaconPayload(
            type = LanBeaconPayload.TYPE_BEACON,
            sessionId = sessionId,
            roomName = roomName,
            hostAddress = hostAddress,
            port = port,
            pin = pin,
            peerCount = peerCount.coerceAtLeast(0),
            hostDeviceModel = hostDeviceModel,
            version = version,
            timestampMs = timeProvider()
        )

        if (isRunning.get()) {
            return true
        }

        acquireLock()
        try {
            socketWrapper.bind(beaconPort)
        } catch (e: Exception) {
            Log.w(TAG, "Could not bind beacon listener port $beaconPort (will still broadcast): ${e.message}")
        }

        isRunning.set(true)

        beaconJob = scope.launch {
            while (isActive && isRunning.get() && !isClosed.get()) {
                broadcastCurrentBeacon()
                delay(beaconIntervalMs)
            }
        }

        probeListenJob = scope.launch {
            while (isActive && isRunning.get() && !isClosed.get()) {
                val datagram = try {
                    socketWrapper.receive(bufferSize = 1024, timeoutMs = 400)
                } catch (_: Exception) {
                    null
                } ?: continue

                val incoming = LanBeaconPayload.decode(datagram.data)
                if (incoming?.type == LanBeaconPayload.TYPE_PROBE && datagram.address.isNotBlank()) {
                    sendBeaconTo(datagram.address, datagram.port)
                }
            }
        }

        return true
    }

    /**
     * Updates the advertised connected peer count without restarting the advertiser.
     */
    fun updatePeerCount(peerCount: Int) {
        val current = currentBeacon ?: return
        currentBeacon = current.copy(
            peerCount = peerCount.coerceAtLeast(0),
            timestampMs = timeProvider()
        )
    }

    /**
     * Sends a single beacon burst immediately.
     */
    fun broadcastCurrentBeacon() {
        val beacon = currentBeacon ?: return
        val payloadBytes = LanBeaconPayload.encode(beacon.copy(timestampMs = timeProvider()))
        val targets = broadcastAddressesProvider().ifEmpty {
            listOf(NetworkInterfaceHelper.LIMITED_BROADCAST_ADDRESS)
        }
        for (addr in targets) {
            try {
                socketWrapper.send(payloadBytes, addr, beaconPort)
            } catch (e: Exception) {
                if (!isClosed.get()) {
                    Log.w(TAG, "Failed to broadcast room beacon to $addr:$beaconPort: ${e.message}")
                }
            }
        }
    }

    private fun sendBeaconTo(targetAddress: String, targetPort: Int) {
        val beacon = currentBeacon ?: return
        val payloadBytes = LanBeaconPayload.encode(beacon.copy(timestampMs = timeProvider()))
        try {
            socketWrapper.send(payloadBytes, targetAddress, targetPort)
        } catch (e: Exception) {
            if (!isClosed.get()) {
                Log.w(TAG, "Failed to reply to probe from $targetAddress:$targetPort: ${e.message}")
            }
        }
    }

    @Synchronized
    fun stop() {
        if (!isRunning.getAndSet(false)) {
            releaseLock()
            return
        }
        beaconJob?.cancel()
        beaconJob = null
        probeListenJob?.cancel()
        probeListenJob = null
        currentBeacon = null
        releaseLock()
    }

    override fun close() {
        if (isClosed.compareAndSet(false, true)) {
            stop()
            try {
                socketWrapper.close()
            } catch (_: Exception) {}
        }
    }

    private fun acquireLock() {
        try {
            effectiveLock?.let { if (!it.isHeld) it.acquire() }
        } catch (_: Exception) {}
    }

    private fun releaseLock() {
        try {
            effectiveLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
    }
}

/**
 * Client-side UDP LAN broadcast room scanner.
 * Actively probes the LAN and listens for [LanBeaconPayload] announcements from hosts.
 */
class LanDiscoveryScanner(
    private val context: Context? = null,
    private val beaconPort: Int = LanBeaconPayload.DEFAULT_BEACON_PORT,
    private val probeIntervalMs: Long = DEFAULT_PROBE_INTERVAL_MS,
    private val staleTimeoutMs: Long = DEFAULT_STALE_TIMEOUT_MS,
    private val socketWrapper: UdpSocketWrapper = RealUdpSocketWrapper(),
    private val lockHandle: LockHandle? = null,
    private val broadcastAddressesProvider: () -> List<String> = {
        NetworkInterfaceHelper.getBroadcastAddresses().mapNotNull { it.hostAddress }
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val timeProvider: () -> Long = { System.currentTimeMillis() }
) : AutoCloseable {

    companion object {
        private const val TAG = "LanDiscoveryScanner"
        const val DEFAULT_PROBE_INTERVAL_MS = 2000L
        const val DEFAULT_STALE_TIMEOUT_MS = 8000L
        const val MULTICAST_LOCK_TAG = "RoomBeat:LanScanner"
    }

    private val effectiveLock: LockHandle? = lockHandle ?: context?.let {
        try {
            DefaultLockFactory(it).createMulticastLock(MULTICAST_LOCK_TAG)?.apply {
                setReferenceCounted(false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to create MulticastLock: ${e.message}")
            null
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val isRunning = AtomicBoolean(false)
    private val isClosed = AtomicBoolean(false)
    private var listenJob: Job? = null
    private var probeJob: Job? = null

    private val rooms = ConcurrentHashMap<String, DiscoveredRoom>()
    private val _discoveredRooms = MutableStateFlow<List<DiscoveredRoom>>(emptyList())
    val discoveredRooms: StateFlow<List<DiscoveredRoom>> = _discoveredRooms.asStateFlow()

    val isScanning: Boolean get() = isRunning.get() && !isClosed.get()

    @Synchronized
    fun start(): Boolean {
        if (isClosed.get()) return false
        if (isRunning.get()) return true

        acquireLock()
        try {
            // Bind to beaconPort so passive broadcasts are received directly.
            socketWrapper.bind(beaconPort)
        } catch (e: Exception) {
            Log.w(TAG, "Could not bind beacon port $beaconPort, using ephemeral port: ${e.message}")
            try {
                socketWrapper.bind(0)
            } catch (ex: Exception) {
                Log.e(TAG, "Failed to bind UDP scanner socket: ${ex.message}")
                releaseLock()
                return false
            }
        }

        isRunning.set(true)

        listenJob = scope.launch {
            while (isActive && isRunning.get() && !isClosed.get()) {
                val datagram = try {
                    socketWrapper.receive(bufferSize = 2048, timeoutMs = 300)
                } catch (_: Exception) {
                    null
                }

                if (datagram != null) {
                    handleIncomingDatagram(datagram)
                }
                pruneStaleRooms()
            }
        }

        probeJob = scope.launch {
            while (isActive && isRunning.get() && !isClosed.get()) {
                sendProbe()
                delay(probeIntervalMs)
            }
        }

        return true
    }

    /**
     * Broadcasts an active discovery probe asking nearby RoomBeat hosts to respond immediately.
     */
    fun sendProbe() {
        val probeBytes = LanBeaconPayload.encode(
            LanBeaconPayload(
                type = LanBeaconPayload.TYPE_PROBE,
                timestampMs = timeProvider()
            )
        )
        val targets = broadcastAddressesProvider().ifEmpty {
            listOf(NetworkInterfaceHelper.LIMITED_BROADCAST_ADDRESS)
        }
        for (addr in targets) {
            try {
                socketWrapper.send(probeBytes, addr, beaconPort)
            } catch (e: Exception) {
                if (!isClosed.get()) {
                    Log.w(TAG, "Failed to send discovery probe to $addr:$beaconPort: ${e.message}")
                }
            }
        }
    }

    internal fun handleIncomingDatagram(datagram: UdpDatagram) {
        val payload = LanBeaconPayload.decode(datagram.data) ?: return
        val room = payload.toDiscoveredRoom(receivedAtMs = timeProvider()) ?: return
        rooms[room.sessionId] = room
        publishRooms()
    }

    private fun pruneStaleRooms() {
        val now = timeProvider()
        var changed = false
        val iterator = rooms.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value.discoveredAtMs > staleTimeoutMs) {
                iterator.remove()
                changed = true
            }
        }
        if (changed) {
            publishRooms()
        }
    }

    private fun publishRooms() {
        _discoveredRooms.value = rooms.values.sortedByDescending { it.discoveredAtMs }
    }

    fun clearRooms() {
        rooms.clear()
        _discoveredRooms.value = emptyList()
    }

    @Synchronized
    fun stop() {
        if (!isRunning.getAndSet(false)) {
            releaseLock()
            return
        }
        probeJob?.cancel()
        probeJob = null
        listenJob?.cancel()
        listenJob = null
        releaseLock()
    }

    override fun close() {
        if (isClosed.compareAndSet(false, true)) {
            stop()
            clearRooms()
            try {
                socketWrapper.close()
            } catch (_: Exception) {}
        }
    }

    private fun acquireLock() {
        try {
            effectiveLock?.let { if (!it.isHeld) it.acquire() }
        } catch (_: Exception) {}
    }

    private fun releaseLock() {
        try {
            effectiveLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
    }
}
