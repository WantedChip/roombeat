package com.roombeat.app.network.discovery

import android.content.Context
import android.util.Log
import com.roombeat.app.network.NetworkInterfaceHelper
import com.roombeat.app.session.PinGenerator
import com.roombeat.app.system.DefaultLockFactory
import com.roombeat.app.system.LockHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Typed error reasons when resolving or joining a room by 6-digit PIN.
 */
enum class PinLookupError {
    INVALID_PIN,
    NO_NETWORK,
    ROOM_NOT_FOUND,
    UNREACHABLE
}

/**
 * Result of resolving a 6-digit room PIN against discovered rooms or an optional direct endpoint.
 */
sealed class PinLookupResult {
    data class Found(val room: DiscoveredRoom) : PinLookupResult()
    data class Error(val error: PinLookupError, val message: String) : PinLookupResult()
}

/**
 * Unified local room discovery manager combining:
 * 1. Android mDNS/NSD (`_roombeat._tcp`)
 * 2. UDP LAN broadcast beacon/probe fallback
 *
 * Automatically merges duplicate rooms discovered by both mechanisms, manages
 * `WifiManager.MulticastLock` safely, and supports 6-digit PIN lookup with typed errors.
 */
class LanRoomDiscoveryManager(
    context: Context? = null,
    private val nsdDiscovery: NsdClientDiscovery = NsdClientDiscovery(context = context),
    private val udpScanner: LanDiscoveryScanner = LanDiscoveryScanner(context = context),
    private val lockHandle: LockHandle? = null,
    private val isLanAvailableProvider: () -> Boolean = { NetworkInterfaceHelper.isLanAvailable() },
    private val directProbe: suspend (host: String, port: Int, timeoutMs: Int) -> Boolean = ::defaultTcpProbe,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    private val timeProvider: () -> Long = { System.currentTimeMillis() }
) : AutoCloseable {

    companion object {
        private const val TAG = "LanRoomDiscoveryMgr"
        const val MULTICAST_LOCK_TAG = "RoomBeat:LanDiscovery"
        const val DEFAULT_PIN_LOOKUP_TIMEOUT_MS = 4000L

        /**
         * Merges mDNS and UDP room lists, deduplicating by sessionId or host:port
         * and preserving the freshest metadata across both sources.
         */
        fun mergeRooms(
            mdnsRooms: List<DiscoveredRoom>,
            udpRooms: List<DiscoveredRoom>
        ): List<DiscoveredRoom> {
            val byKey = LinkedHashMap<String, DiscoveredRoom>()

            fun keyFor(room: DiscoveredRoom): String {
                return if (room.sessionId.isNotBlank()) room.sessionId else room.endpoint
            }

            fun mergeTwo(existing: DiscoveredRoom, incoming: DiscoveredRoom): DiscoveredRoom {
                val fresher = if (incoming.discoveredAtMs >= existing.discoveredAtMs) incoming else existing
                val older = if (fresher === incoming) existing else incoming
                return fresher.copy(
                    hostDeviceModel = fresher.hostDeviceModel.ifBlank { older.hostDeviceModel },
                    roomPin = fresher.pin.ifBlank { older.pin },
                    peerCount = maxOf(fresher.effectivePeerCount, older.effectivePeerCount),
                    attributes = older.attributes + fresher.attributes
                )
            }

            for (room in mdnsRooms + udpRooms) {
                if (!room.isValid) continue
                val key = keyFor(room)
                val existing = byKey[key]
                if (existing != null) {
                    byKey[key] = mergeTwo(existing, room)
                } else {
                    // Also check if an entry with identical host:port already exists
                    val endpointMatch = byKey.entries.firstOrNull { it.value.endpoint == room.endpoint }
                    if (endpointMatch != null) {
                        byKey[endpointMatch.key] = mergeTwo(endpointMatch.value, room)
                    } else {
                        byKey[key] = room
                    }
                }
            }

            return byKey.values.sortedByDescending { it.discoveredAtMs }
        }

        private suspend fun defaultTcpProbe(host: String, port: Int, timeoutMs: Int): Boolean =
            withContext(Dispatchers.IO) {
                if (NetworkInterfaceHelper.isLoopbackOrAnyLocal(host) || port !in 1..65535) {
                    return@withContext false
                }
                try {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(host, port), timeoutMs)
                        true
                    }
                } catch (_: Exception) {
                    false
                }
            }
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

    private val _state = MutableStateFlow(ClientDiscoveryState.IDLE)
    val state: StateFlow<ClientDiscoveryState> = _state.asStateFlow()

    private val _discoveredRooms = MutableStateFlow<List<DiscoveredRoom>>(emptyList())
    val discoveredRooms: StateFlow<List<DiscoveredRoom>> = _discoveredRooms.asStateFlow()

    private var mergeJob: Job? = null

    init {
        mergeJob = scope.launch {
            combine(
                nsdDiscovery.discoveredRooms,
                udpScanner.discoveredRooms
            ) { mdns, udp ->
                mergeRooms(mdns, udp)
            }.collect { merged ->
                _discoveredRooms.value = merged
            }
        }
    }

    /**
     * Starts both mDNS/NSD discovery and UDP LAN broadcast scanning.
     * Returns true if at least one discovery mechanism started successfully.
     */
    @Synchronized
    fun startDiscovery(): Boolean {
        if (!isLanAvailableProvider()) {
            _state.value = ClientDiscoveryState.FAILED
            return false
        }
        acquireLock()
        val nsdOk = nsdDiscovery.startDiscovery()
        val udpOk = udpScanner.start()
        val anyStarted = nsdOk || udpOk
        _state.value = if (anyStarted) ClientDiscoveryState.DISCOVERING else ClientDiscoveryState.FAILED
        if (!anyStarted) {
            releaseLock()
        }
        return anyStarted
    }

    /**
     * Restarts scanning and fires an immediate UDP probe burst for fast room refresh.
     */
    @Synchronized
    fun refresh(): Boolean {
        if (!isLanAvailableProvider()) {
            _state.value = ClientDiscoveryState.FAILED
            return false
        }
        if (_state.value != ClientDiscoveryState.DISCOVERING) {
            return startDiscovery()
        }
        scope.launch {
            udpScanner.sendProbe()
        }
        return true
    }

    /**
     * Synchronously searches currently discovered rooms for a matching 6-digit PIN.
     */
    fun findRoomByPin(pin: String): DiscoveredRoom? {
        val clean = pin.trim().filter { it.isDigit() }
        if (!PinGenerator.isValidPin(clean)) return null
        return mergeRooms(nsdDiscovery.discoveredRooms.value, udpScanner.discoveredRooms.value)
            .firstOrNull { it.pin == clean }
    }

    /**
     * Resolves a 6-digit room PIN against live discovered rooms (mDNS + UDP broadcast),
     * waiting up to [timeoutMs] for late responses, with an optional direct LAN TCP probe
     * when [directHostHint] is supplied.
     */
    suspend fun resolveRoomByPin(
        pin: String,
        timeoutMs: Long = DEFAULT_PIN_LOOKUP_TIMEOUT_MS,
        directHostHint: String? = null,
        directPortHint: Int = NetworkInterfaceHelper.DEFAULT_SERVER_PORT
    ): PinLookupResult {
        val cleanPin = pin.trim().filter { it.isDigit() }
        if (!PinGenerator.isValidPin(cleanPin)) {
            return PinLookupResult.Error(
                PinLookupError.INVALID_PIN,
                "Enter a valid 6-digit room code."
            )
        }

        if (!isLanAvailableProvider()) {
            return PinLookupResult.Error(
                PinLookupError.NO_NETWORK,
                "Connect to Wi-Fi or a hotspot to find nearby rooms."
            )
        }

        // 1. Immediate cache check
        findRoomByPin(cleanPin)?.let { return PinLookupResult.Found(it) }

        // 2. Ensure discovery is active and trigger an immediate UDP probe
        if (_state.value != ClientDiscoveryState.DISCOVERING) {
            startDiscovery()
        } else {
            udpScanner.sendProbe()
        }

        val deadline = timeProvider() + timeoutMs.coerceAtLeast(0L)
        while (timeProvider() < deadline) {
            delay(150L)
            findRoomByPin(cleanPin)?.let { return PinLookupResult.Found(it) }
        }

        // 3. Optional direct host probe fallback if caller provided a known IP
        if (!directHostHint.isNullOrBlank()) {
            if (NetworkInterfaceHelper.isLoopbackOrAnyLocal(directHostHint) || directPortHint !in 1..65535) {
                return PinLookupResult.Error(
                    PinLookupError.UNREACHABLE,
                    "That room address is not reachable on your Wi-Fi network."
                )
            }
            val reachable = directProbe(directHostHint, directPortHint, 1500)
            return if (reachable) {
                PinLookupResult.Found(
                    DiscoveredRoom(
                        sessionId = "direct-$cleanPin",
                        serviceName = "RoomBeat ($directHostHint)",
                        hostAddress = directHostHint,
                        port = directPortHint,
                        roomPin = cleanPin,
                        discoverySource = DiscoveredRoom.SOURCE_DIRECT,
                        discoveredAtMs = timeProvider()
                    )
                )
            } else {
                PinLookupResult.Error(
                    PinLookupError.UNREACHABLE,
                    "Could not reach the room at $directHostHint. Make sure both devices are on the same Wi-Fi."
                )
            }
        }

        return PinLookupResult.Error(
            PinLookupError.ROOM_NOT_FOUND,
            "No room found with code ${PinGenerator.formatForDisplay(cleanPin)}. Check the code and make sure both phones are on the same Wi-Fi."
        )
    }

    /**
     * Stops both mDNS/NSD and UDP discovery scanners and releases multicast locks safely.
     */
    @Synchronized
    fun stopDiscovery() {
        try {
            nsdDiscovery.stopDiscovery()
        } catch (_: Exception) {}
        try {
            udpScanner.stop()
        } catch (_: Exception) {}
        releaseLock()
        _state.value = ClientDiscoveryState.STOPPED
    }

    fun clearDiscoveredRooms() {
        nsdDiscovery.clearDiscoveredRooms()
        udpScanner.clearRooms()
        _discoveredRooms.value = emptyList()
    }

    override fun close() {
        stopDiscovery()
        mergeJob?.cancel()
        mergeJob = null
        clearDiscoveredRooms()
        try {
            nsdDiscovery.close()
        } catch (_: Exception) {}
        try {
            udpScanner.close()
        } catch (_: Exception) {}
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
