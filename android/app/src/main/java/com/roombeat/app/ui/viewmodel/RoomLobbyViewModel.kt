package com.roombeat.app.ui.viewmodel

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.roombeat.app.network.NetworkInterfaceHelper
import com.roombeat.app.network.discovery.DiscoveredRoom
import com.roombeat.app.session.PeerNode
import com.roombeat.app.session.PeerSessionManager
import com.roombeat.app.session.PinGenerator
import com.roombeat.app.session.QrMatrixGenerator
import com.roombeat.app.session.QrParseResult
import com.roombeat.app.session.QrSessionPayload
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * State machine for joining an existing room as a speaker.
 */
enum class JoinRoomState {
    IDLE,
    SCANNING,
    CONNECTING,
    JOINED,
    ERROR
}

/**
 * Immutable UI state for the Room Lobby screen (both Host creation and Join Room flows).
 */
data class RoomLobbyUiState(
    val isHost: Boolean = true,
    val roomPin: String = "",
    val qrPayload: QrSessionPayload? = null,
    val qrBitmap: Bitmap? = null,
    val qrMatrix: Array<BooleanArray>? = null,
    val peers: List<PeerNode> = emptyList(),
    val masterVolume: Float = 1.0f,
    val isConnected: Boolean = false,
    val isQrModalVisible: Boolean = false,
    val currentStatusText: String = "Ready",
    val hostName: String = "My Phone",
    val localIp: String = "",
    val port: Int = NetworkInterfaceHelper.DEFAULT_SERVER_PORT,
    val sessionId: String = "",
    val canProceed: Boolean = false,
    val joinState: JoinRoomState = JoinRoomState.IDLE,
    val isNetworkAvailable: Boolean = true,
    val networkHintMessage: String? = null,
    val discoveredRooms: List<DiscoveredRoom> = emptyList(),
    val isScanning: Boolean = false,
    val isQrScannerVisible: Boolean = false,
    val pinInput: String = "",
    val joinErrorMessage: String? = null,
    val hasCameraPermission: Boolean = false
) {
    val connectedPeerCount: Int
        get() = peers.count { !it.isDisconnectedOrReconnecting }

    val formattedMasterVolumeDb: String
        get() = PeerNode.volumeToDbString(masterVolume)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as RoomLobbyUiState

        if (isHost != other.isHost) return false
        if (roomPin != other.roomPin) return false
        if (qrPayload != other.qrPayload) return false
        if (qrBitmap != other.qrBitmap) return false
        if (peers != other.peers) return false
        if (masterVolume != other.masterVolume) return false
        if (isConnected != other.isConnected) return false
        if (isQrModalVisible != other.isQrModalVisible) return false
        if (currentStatusText != other.currentStatusText) return false
        if (hostName != other.hostName) return false
        if (localIp != other.localIp) return false
        if (port != other.port) return false
        if (sessionId != other.sessionId) return false
        if (canProceed != other.canProceed) return false
        if (joinState != other.joinState) return false
        if (isNetworkAvailable != other.isNetworkAvailable) return false
        if (networkHintMessage != other.networkHintMessage) return false
        if (discoveredRooms != other.discoveredRooms) return false
        if (isScanning != other.isScanning) return false
        if (isQrScannerVisible != other.isQrScannerVisible) return false
        if (pinInput != other.pinInput) return false
        if (joinErrorMessage != other.joinErrorMessage) return false
        if (hasCameraPermission != other.hasCameraPermission) return false
        if (qrMatrix != null) {
            if (other.qrMatrix == null) return false
            if (!qrMatrix.contentDeepEquals(other.qrMatrix)) return false
        } else if (other.qrMatrix != null) return false

        return true
    }

    override fun hashCode(): Int {
        var result = isHost.hashCode()
        result = 31 * result + roomPin.hashCode()
        result = 31 * result + (qrPayload?.hashCode() ?: 0)
        result = 31 * result + (qrBitmap?.hashCode() ?: 0)
        result = 31 * result + peers.hashCode()
        result = 31 * result + masterVolume.hashCode()
        result = 31 * result + isConnected.hashCode()
        result = 31 * result + isQrModalVisible.hashCode()
        result = 31 * result + currentStatusText.hashCode()
        result = 31 * result + hostName.hashCode()
        result = 31 * result + localIp.hashCode()
        result = 31 * result + port
        result = 31 * result + sessionId.hashCode()
        result = 31 * result + canProceed.hashCode()
        result = 31 * result + joinState.hashCode()
        result = 31 * result + isNetworkAvailable.hashCode()
        result = 31 * result + (networkHintMessage?.hashCode() ?: 0)
        result = 31 * result + discoveredRooms.hashCode()
        result = 31 * result + isScanning.hashCode()
        result = 31 * result + isQrScannerVisible.hashCode()
        result = 31 * result + pinInput.hashCode()
        result = 31 * result + (joinErrorMessage?.hashCode() ?: 0)
        result = 31 * result + hasCameraPermission.hashCode()
        result = 31 * result + (qrMatrix?.contentDeepHashCode() ?: 0)
        return result
    }
}

/**
 * ViewModel managing Room Lobby state, live nearby-room discovery, 6-digit code joining,
 * QR sharing/scanning, connected speakers, and volume controls.
 */
class RoomLobbyViewModel(
    initialSessionManager: PeerSessionManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(RoomLobbyUiState())
    val uiState: StateFlow<RoomLobbyUiState> = _uiState.asStateFlow()

    var sessionManager: PeerSessionManager? = initialSessionManager
        private set

    // Host/Join action callbacks wired by MainActivity
    var onJoinRoomRequested: ((DiscoveredRoom) -> Unit)? = null
    var onJoinByPinRequested: ((String) -> Unit)? = null
    var onJoinByQrRequested: ((QrSessionPayload) -> Unit)? = null
    var onRefreshDiscoveryRequested: (() -> Unit)? = null
    var onLeaveRoomRequested: (() -> Unit)? = null

    private var peersCollectorJob: Job? = null
    private var masterVolCollectorJob: Job? = null

    init {
        if (initialSessionManager != null) {
            bindSessionManager(initialSessionManager)
        }
    }

    /**
     * Initializes the lobby as the Host device.
     * Never substitutes loopback (127.0.0.1); surfaces a friendly Wi-Fi/Hotspot-off hint instead.
     */
    fun initAsHost(
        pin: String,
        ip: String?,
        port: Int,
        sessionId: String,
        hostName: String = "My Phone",
        manager: PeerSessionManager? = null
    ) {
        val validIp = ip?.takeIf { !NetworkInterfaceHelper.isLoopbackOrAnyLocal(it) }
        val payload = if (validIp != null) {
            QrMatrixGenerator.createHostPayload(
                pin = pin,
                port = port,
                sessionId = sessionId,
                host = validIp
            )
        } else {
            null
        }

        val matrix = payload?.let { QrMatrixGenerator.generateMatrix(it) }
        val bitmap = payload?.let { runCatching { QrMatrixGenerator.generateBitmap(it) }.getOrNull() }

        val resolvedManager = manager ?: PeerSessionManager(
            isHost = true,
            sessionId = sessionId,
            roomPin = pin,
            scope = viewModelScope
        )
        bindSessionManager(resolvedManager)

        val networkReady = validIp != null
        _uiState.update { current ->
            current.copy(
                isHost = true,
                roomPin = pin,
                localIp = validIp ?: "",
                port = port,
                sessionId = sessionId,
                hostName = hostName,
                qrPayload = payload,
                qrMatrix = matrix,
                qrBitmap = bitmap,
                isConnected = networkReady,
                isNetworkAvailable = networkReady,
                networkHintMessage = if (networkReady) null else "Turn on Wi-Fi or Portable Hotspot so other phones can join.",
                currentStatusText = if (networkReady) "Waiting for speakers to join" else "Wi-Fi or Hotspot is off",
                canProceed = true,
                joinState = JoinRoomState.IDLE,
                isScanning = false,
                isQrScannerVisible = false,
                joinErrorMessage = null
            )
        }
    }

    /**
     * Initializes Join Room in a real Scanning / Disconnected state (never fake Joined).
     */
    fun initAsJoinLobby(
        isNetworkAvailable: Boolean = true,
        localIp: String? = null
    ) {
        peersCollectorJob?.cancel()
        masterVolCollectorJob?.cancel()
        sessionManager = null

        val cleanIp = localIp?.takeIf { !NetworkInterfaceHelper.isLoopbackOrAnyLocal(it) } ?: ""
        val hint = if (isNetworkAvailable) {
            null
        } else {
            "Connect to Wi-Fi or the host's Hotspot to find nearby rooms."
        }

        _uiState.update {
            RoomLobbyUiState(
                isHost = false,
                roomPin = "",
                localIp = cleanIp,
                port = NetworkInterfaceHelper.DEFAULT_SERVER_PORT,
                sessionId = "",
                hostName = "",
                isConnected = false,
                canProceed = false,
                joinState = if (isNetworkAvailable) JoinRoomState.SCANNING else JoinRoomState.IDLE,
                isNetworkAvailable = isNetworkAvailable,
                networkHintMessage = hint,
                discoveredRooms = emptyList(),
                isScanning = isNetworkAvailable,
                isQrScannerVisible = false,
                pinInput = "",
                joinErrorMessage = null,
                currentStatusText = if (isNetworkAvailable) "Looking for nearby rooms..." else "Wi-Fi or Hotspot is off"
            )
        }
    }

    /**
     * Transitions the lobby into a connected Client state after a real handshake succeeds.
     */
    fun initAsClient(
        hostIp: String,
        port: Int,
        pin: String,
        sessionId: String,
        hostName: String = "Host",
        manager: PeerSessionManager? = null
    ) {
        val cleanIp = hostIp.takeIf { !NetworkInterfaceHelper.isLoopbackOrAnyLocal(it) } ?: ""
        val resolvedManager = manager ?: PeerSessionManager(
            isHost = false,
            sessionId = sessionId,
            roomPin = pin,
            scope = viewModelScope
        )
        bindSessionManager(resolvedManager)

        _uiState.update { current ->
            current.copy(
                isHost = false,
                localIp = cleanIp,
                port = port,
                sessionId = sessionId,
                roomPin = pin,
                hostName = hostName,
                isConnected = true,
                joinState = JoinRoomState.JOINED,
                isScanning = false,
                isQrScannerVisible = false,
                joinErrorMessage = null,
                isNetworkAvailable = true,
                networkHintMessage = null,
                currentStatusText = "Joined $hostName",
                canProceed = false
            )
        }
    }

    /**
     * Updates the host's detected LAN IPv4 address (e.g. after toggling Wi-Fi or Hotspot).
     */
    fun updateLocalNetwork(
        ip: String?,
        port: Int = _uiState.value.port,
        hint: String? = null
    ) {
        val validIp = ip?.takeIf { !NetworkInterfaceHelper.isLoopbackOrAnyLocal(it) }
        val networkReady = validIp != null

        _uiState.update { current ->
            val payload = if (current.isHost && networkReady && current.roomPin.isNotBlank()) {
                QrMatrixGenerator.createHostPayload(
                    pin = current.roomPin,
                    port = port,
                    sessionId = current.sessionId,
                    host = validIp
                )
            } else {
                current.qrPayload
            }
            val matrix = if (payload != null && payload != current.qrPayload) {
                QrMatrixGenerator.generateMatrix(payload)
            } else {
                if (networkReady) current.qrMatrix else null
            }
            val bitmap = if (payload != null && payload != current.qrPayload) {
                runCatching { QrMatrixGenerator.generateBitmap(payload) }.getOrNull()
            } else {
                if (networkReady) current.qrBitmap else null
            }

            current.copy(
                localIp = validIp ?: "",
                port = port,
                isNetworkAvailable = networkReady,
                networkHintMessage = hint ?: if (networkReady) null else {
                    if (current.isHost) {
                        "Turn on Wi-Fi or Portable Hotspot so other phones can join."
                    } else {
                        "Connect to Wi-Fi or the host's Hotspot to find nearby rooms."
                    }
                },
                qrPayload = if (networkReady) payload else null,
                qrMatrix = matrix,
                qrBitmap = bitmap,
                isConnected = if (current.isHost) networkReady else current.isConnected,
                currentStatusText = when {
                    !networkReady -> "Wi-Fi or Hotspot is off"
                    current.isHost -> "Waiting for speakers to join"
                    current.isConnected -> "Joined ${current.hostName}"
                    else -> "Looking for nearby rooms..."
                }
            )
        }
    }

    /**
     * Binds state collectors from the session manager to the UI state.
     */
    fun bindSessionManager(manager: PeerSessionManager) {
        this.sessionManager = manager
        peersCollectorJob?.cancel()
        masterVolCollectorJob?.cancel()

        peersCollectorJob = viewModelScope.launch {
            manager.peers.collect { peerList ->
                _uiState.update { current ->
                    current.copy(peers = peerList)
                }
            }
        }
        masterVolCollectorJob = viewModelScope.launch {
            manager.masterVolume.collect { volume ->
                _uiState.update { current ->
                    current.copy(masterVolume = volume)
                }
            }
        }
    }

    // ========================================================================
    // Join Room Discovery, PIN Entry, and QR Scanning
    // ========================================================================

    fun setDiscoveredRooms(rooms: List<DiscoveredRoom>) {
        _uiState.update { current ->
            current.copy(discoveredRooms = rooms.filter { it.isValid })
        }
    }

    fun setScanning(scanning: Boolean) {
        _uiState.update { current ->
            val nextJoinState = when {
                current.isConnected -> JoinRoomState.JOINED
                current.joinState == JoinRoomState.CONNECTING -> JoinRoomState.CONNECTING
                current.joinState == JoinRoomState.ERROR && !scanning -> JoinRoomState.ERROR
                scanning -> JoinRoomState.SCANNING
                else -> JoinRoomState.IDLE
            }
            current.copy(
                isScanning = scanning,
                joinState = nextJoinState,
                currentStatusText = if (scanning && !current.isConnected) "Looking for nearby rooms..." else current.currentStatusText
            )
        }
    }

    fun updatePinInput(pin: String) {
        val digitsOnly = pin.filter { it in '0'..'9' }.take(PinGenerator.PIN_LENGTH)
        _uiState.update { current ->
            current.copy(
                pinInput = digitsOnly,
                joinErrorMessage = if (current.joinState == JoinRoomState.ERROR) null else current.joinErrorMessage,
                joinState = if (current.joinState == JoinRoomState.ERROR) {
                    if (current.isScanning) JoinRoomState.SCANNING else JoinRoomState.IDLE
                } else {
                    current.joinState
                }
            )
        }
    }

    fun clearJoinError() {
        _uiState.update { current ->
            current.copy(
                joinErrorMessage = null,
                joinState = when {
                    current.isConnected -> JoinRoomState.JOINED
                    current.isScanning -> JoinRoomState.SCANNING
                    else -> JoinRoomState.IDLE
                }
            )
        }
    }

    fun setJoinError(message: String) {
        _uiState.update { current ->
            current.copy(
                joinState = JoinRoomState.ERROR,
                joinErrorMessage = message,
                currentStatusText = message
            )
        }
    }

    fun setConnecting(targetLabel: String) {
        _uiState.update { current ->
            current.copy(
                joinState = JoinRoomState.CONNECTING,
                joinErrorMessage = null,
                currentStatusText = "Joining $targetLabel..."
            )
        }
    }

    fun setCameraPermissionGranted(granted: Boolean) {
        _uiState.update { it.copy(hasCameraPermission = granted) }
    }

    fun setQrScannerVisible(visible: Boolean) {
        _uiState.update { current ->
            current.copy(
                isQrScannerVisible = visible,
                joinErrorMessage = if (visible) null else current.joinErrorMessage
            )
        }
    }

    fun refreshDiscovery() {
        if (!_uiState.value.isNetworkAvailable) {
            setJoinError("Connect to Wi-Fi or the host's Hotspot first.")
            return
        }
        _uiState.update {
            it.copy(
                isScanning = true,
                joinState = if (it.isConnected) JoinRoomState.JOINED else JoinRoomState.SCANNING,
                joinErrorMessage = null,
                currentStatusText = "Looking for nearby rooms..."
            )
        }
        onRefreshDiscoveryRequested?.invoke()
    }

    fun joinDiscoveredRoom(room: DiscoveredRoom) {
        if (!room.isValid) {
            setJoinError("That room's address is no longer valid. Refresh and try again.")
            return
        }
        setConnecting(room.displayName)
        onJoinRoomRequested?.invoke(room)
    }

    fun joinByPin(pin: String) {
        val clean = pin.filter { it in '0'..'9' }
        if (!PinGenerator.isValidPin(clean)) {
            setJoinError("Enter a valid 6-digit room code.")
            return
        }
        if (!_uiState.value.isNetworkAvailable) {
            setJoinError("Connect to Wi-Fi or the host's Hotspot to join.")
            return
        }
        _uiState.update { it.copy(pinInput = clean) }
        setConnecting("room ${PinGenerator.formatForDisplay(clean)}")
        onJoinByPinRequested?.invoke(clean)
    }

    fun handleQrCodeScanned(rawCode: String, payload: QrSessionPayload? = null) {
        val parsed = if (payload != null && !NetworkInterfaceHelper.isLoopbackOrAnyLocal(payload.host)) {
            QrParseResult.Success(payload)
        } else {
            QrMatrixGenerator.parseSessionPayloadResult(rawCode)
        }

        when (parsed) {
            is QrParseResult.Success -> {
                _uiState.update { it.copy(isQrScannerVisible = false, pinInput = parsed.payload.code) }
                setConnecting("room ${PinGenerator.formatForDisplay(parsed.payload.code)}")
                onJoinByQrRequested?.invoke(parsed.payload)
            }
            is QrParseResult.Error -> {
                _uiState.update {
                    it.copy(
                        isQrScannerVisible = false,
                        joinState = JoinRoomState.ERROR,
                        joinErrorMessage = parsed.message,
                        currentStatusText = parsed.message
                    )
                }
            }
        }
    }

    // ========================================================================
    // Speaker & Volume Controls
    // ========================================================================

    fun togglePeerMute(peerId: String) {
        sessionManager?.togglePeerMute(peerId) ?: run {
            _uiState.update { current ->
                current.copy(
                    peers = current.peers.map {
                        if (it.id == peerId) it.copy(isMuted = !it.isMuted) else it
                    }
                )
            }
        }
    }

    fun setPeerVolume(peerId: String, volume: Float) {
        val clamped = volume.coerceIn(0.0f, 2.0f)
        sessionManager?.setPeerVolume(peerId, clamped) ?: run {
            _uiState.update { current ->
                current.copy(
                    peers = current.peers.map {
                        if (it.id == peerId) it.copy(volume = clamped) else it
                    }
                )
            }
        }
    }

    fun setMasterVolume(volume: Float) {
        val clamped = volume.coerceIn(0.0f, 2.0f)
        sessionManager?.setMasterVolume(clamped) ?: run {
            _uiState.update { current ->
                current.copy(masterVolume = clamped)
            }
        }
    }

    fun setQrModalVisible(visible: Boolean) {
        _uiState.update { current ->
            current.copy(isQrModalVisible = visible)
        }
    }

    fun kickPeer(peerId: String) {
        sessionManager?.kickPeer(peerId) ?: run {
            _uiState.update { current ->
                current.copy(peers = current.peers.filterNot { it.id == peerId })
            }
        }
    }

    /**
     * Checks whether the host can proceed from the room lobby to choosing audio.
     */
    fun proceedToSourceSelection(): Boolean {
        return _uiState.value.isHost && _uiState.value.canProceed
    }

    /**
     * Gracefully leaves or terminates the active room session.
     */
    fun leaveRoom() {
        onLeaveRoomRequested?.invoke()
        sessionManager?.leaveRoom()
        _uiState.update { current ->
            current.copy(
                isConnected = false,
                isScanning = false,
                isQrModalVisible = false,
                isQrScannerVisible = false,
                joinState = JoinRoomState.IDLE,
                currentStatusText = "Left room",
                peers = emptyList()
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        peersCollectorJob?.cancel()
        masterVolCollectorJob?.cancel()
        sessionManager?.stopHeartbeat()
    }
}
