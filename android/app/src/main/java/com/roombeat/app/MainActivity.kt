package com.roombeat.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.roombeat.app.audio.AudioRmsAnalyzer
import com.roombeat.app.audio.NativeAudioEngine
import com.roombeat.app.audio.buffer.AudioJitterBuffer
import com.roombeat.app.capture.CaptureConsentResult
import com.roombeat.app.capture.CaptureFallbackHandler
import com.roombeat.app.capture.CaptureStreamingBridge
import com.roombeat.app.capture.FallbackEvent
import com.roombeat.app.capture.MediaProjectionContract
import com.roombeat.app.capture.MediaProjectionHelper
import com.roombeat.app.capture.SystemAudioCaptureEngine
import com.roombeat.app.network.NetworkInterfaceHelper
import com.roombeat.app.network.client.ClientSocketConnection
import com.roombeat.app.network.discovery.DiscoveredRoom
import com.roombeat.app.network.discovery.LanDiscoveryAdvertiser
import com.roombeat.app.network.discovery.LanRoomDiscoveryManager
import com.roombeat.app.network.discovery.NsdHostService
import com.roombeat.app.network.discovery.PinLookupResult
import com.roombeat.app.network.multicast.MulticastBroadcaster
import com.roombeat.app.network.multicast.MulticastHealthProbe
import com.roombeat.app.network.multicast.MulticastReceiver
import com.roombeat.app.network.server.HostSessionServer
import com.roombeat.app.permission.PermissionManager
import com.roombeat.app.protocol.PacketSerializer
import com.roombeat.app.protocol.RoomBeatPacket
import com.roombeat.app.service.CaptureServiceState
import com.roombeat.app.service.RoomBeatCaptureService
import com.roombeat.app.session.PeerSessionManager
import com.roombeat.app.session.PeerSessionTransport
import com.roombeat.app.session.PinGenerator
import com.roombeat.app.session.PlaybackCoordinator
import com.roombeat.app.session.QrSessionPayload
import com.roombeat.app.session.SessionTeardownManager
import com.roombeat.app.session.TransportController
import com.roombeat.app.source.AudioTrackInfo
import com.roombeat.app.source.capture.InstalledMediaApp
import com.roombeat.app.source.capture.InstalledMediaAppScanner
import com.roombeat.app.source.local.LocalAudioDecoder
import com.roombeat.app.source.local.LocalFilePicker
import com.roombeat.app.source.spotify.SpotifyCommandDispatcher
import com.roombeat.app.source.spotify.SpotifyConstants
import com.roombeat.app.source.spotify.SpotifyDriftMonitor
import com.roombeat.app.source.spotify.SpotifyRemoteManager
import com.roombeat.app.sync.CalibrationProbeEngine
import com.roombeat.app.sync.CalibrationTransport
import com.roombeat.app.sync.DriftCorrectionController
import com.roombeat.app.system.PowerLockManager
import com.roombeat.app.ui.screens.ActivePlaybackHudScreen
import com.roombeat.app.ui.screens.CalibrationScreen
import com.roombeat.app.ui.screens.ModeSelectScreen
import com.roombeat.app.ui.screens.RoomLobbyScreen
import com.roombeat.app.ui.screens.SourceMethodScreen
import com.roombeat.app.ui.theme.ChassisBase
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.viewmodel.ActivePlaybackHudViewModel
import com.roombeat.app.ui.viewmodel.CalibrationViewModel
import com.roombeat.app.ui.viewmodel.RoomLobbyViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Primary Android launcher activity for RoomBeat.
 *
 * Hosts the Jetpack Compose UI hierarchy and wires together:
 * - Room creation & discovery (TCP host server, mDNS/NSD, UDP LAN beacon, QR/PIN join).
 * - Audio sources: Local Music files, Other Apps system audio capture, and Spotify App Remote.
 * - Multi-speaker timing sync and live playback controls.
 * - Deterministic resource teardown across disconnect, back navigation, and activity destruction.
 */
class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
    }

    private lateinit var lobbyViewModel: RoomLobbyViewModel
    private lateinit var calibrationViewModel: CalibrationViewModel
    private lateinit var playbackViewModel: ActivePlaybackHudViewModel

    // Compose navigation & source selection state held at Activity scope so state persists cleanly
    private var backstack by mutableStateOf(listOf<AppScreen>(AppScreen.ModeSelect))
    private var selectedTrack by mutableStateOf<AudioTrackInfo?>(null)
    private var selectedSourceKind by mutableStateOf(SelectedSourceKind.LOCAL_MUSIC)
    private var installedMediaApps by mutableStateOf<List<InstalledMediaApp>>(emptyList())
    private var isCaptureActive by mutableStateOf(false)
    private var captureStatusMessage by mutableStateOf<String?>(null)

    // Shared runtime collaborators
    private val localDeviceId: String by lazy {
        "dev-${UUID.randomUUID().toString().take(8)}"
    }
    private val localDeviceName: String by lazy {
        NsdHostService.defaultDeviceModel()
    }

    private var powerLockManager: PowerLockManager? = null
    private var audioEngine: NativeAudioEngine? = null
    private var audioRmsAnalyzer: AudioRmsAnalyzer = AudioRmsAnalyzer()
    private var jitterBuffer: AudioJitterBuffer? = null
    private var sessionManager: PeerSessionManager? = null
    private var hostServer: HostSessionServer? = null
    private var clientSocket: ClientSocketConnection? = null
    private var nsdHostService: NsdHostService? = null
    private var lanAdvertiser: LanDiscoveryAdvertiser? = null
    private var lanDiscoveryManager: LanRoomDiscoveryManager? = null
    private var multicastBroadcaster: MulticastBroadcaster? = null
    private var multicastReceiver: MulticastReceiver? = null
    private var multicastHealthProbe: MulticastHealthProbe? = null
    private var calibrationEngine: CalibrationProbeEngine? = null
    private var playbackCoordinator: PlaybackCoordinator? = null
    private var transportController: TransportController? = null
    private var driftController: DriftCorrectionController? = null
    private var teardownManager: SessionTeardownManager? = null

    // Local audio playback
    private var localAudioDecoder: LocalAudioDecoder? = null

    // System app capture pipeline
    private var captureEngine: SystemAudioCaptureEngine? = null
    private var captureStreamingBridge: CaptureStreamingBridge? = null
    private var captureFallbackHandler: CaptureFallbackHandler? = null
    private var captureFallbackJob: Job? = null
    private var captureServiceStateJob: Job? = null
    private var captureService: RoomBeatCaptureService? = null
    private var isCaptureServiceBound = false
    private var pendingProjectionResult: Pair<Int, Intent>? = null

    // Spotify App Remote pipeline
    private var spotifyRemoteManager: SpotifyRemoteManager? = null
    private var spotifyCommandDispatcher: SpotifyCommandDispatcher? = null
    private var spotifyDriftMonitor: SpotifyDriftMonitor? = null

    // Discovery/peer observation jobs
    private var discoveryRoomsJob: Job? = null
    private var discoveryStateJob: Job? = null
    private var peerCountAdvertiserJob: Job? = null
    private var pendingJoinPin: String? = null
    private var pendingJoinHostName: String = "Host"
    private var pendingJoinHostIp: String = ""
    private var pendingJoinPort: Int = NetworkInterfaceHelper.DEFAULT_SERVER_PORT
    private var activeSessionId: String = ""
    private var activeRoomPin: String = ""
    private var isHostRole: Boolean = true

    private val captureServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? RoomBeatCaptureService.LocalBinder ?: return
            val boundService = binder.getService()
            captureService = boundService
            isCaptureServiceBound = true

            boundService.onProjectionStoppedListener = {
                runOnUiThread {
                    stopSystemCapturePipeline(stopService = false)
                    captureStatusMessage = "Audio capture stopped."
                }
            }

            captureServiceStateJob?.cancel()
            captureServiceStateJob = lifecycleScope.launch {
                val state = boundService.captureState.first {
                    it is CaptureServiceState.Active || it is CaptureServiceState.Error
                }
                when (state) {
                    is CaptureServiceState.Active -> {
                        val projection = boundService.activeMediaProjection
                        if (projection != null) {
                            startSystemCaptureEngine(projection)
                        } else {
                            captureStatusMessage = "Waiting for system capture permission."
                        }
                    }
                    is CaptureServiceState.Error -> {
                        isCaptureActive = false
                        playbackViewModel.setSystemCaptureMode(false)
                        captureStatusMessage = "Could not start audio capture: ${state.message}"
                    }
                    else -> Unit
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isCaptureServiceBound = false
            captureService = null
            if (isCaptureActive) {
                stopSystemCapturePipeline(stopService = false)
                captureStatusMessage = "Audio capture service ended."
            }
        }
    }

    // Activity Result Launchers
    private val onboardingPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        lobbyViewModel.setCameraPermissionGranted(PermissionManager.hasCameraPermission(this))
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        lobbyViewModel.setCameraPermissionGranted(granted)
        if (granted) {
            lobbyViewModel.setQrScannerVisible(true)
        } else {
            lobbyViewModel.setJoinError("Camera permission is needed to scan a room QR code.")
        }
    }

    private val recordAudioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchMediaProjectionConsent()
        } else {
            captureStatusMessage = "Microphone permission is required by Android to capture app audio."
        }
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        MediaProjectionContract()
    ) { result ->
        when (result) {
            is CaptureConsentResult.Granted -> {
                pendingProjectionResult = result.resultCode to result.data
                startCaptureForegroundService(result.resultCode, result.data)
            }
            is CaptureConsentResult.Denied -> {
                captureStatusMessage = "Audio capture permission was cancelled."
                isCaptureActive = false
            }
            is CaptureConsentResult.Error -> {
                captureStatusMessage = "Audio capture unavailable: ${result.message}"
                isCaptureActive = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        lobbyViewModel = ViewModelProvider(this)[RoomLobbyViewModel::class.java]
        calibrationViewModel = ViewModelProvider(this)[CalibrationViewModel::class.java]
        playbackViewModel = ViewModelProvider(this)[ActivePlaybackHudViewModel::class.java]

        spotifyRemoteManager = SpotifyRemoteManager(
            clientId = SpotifyConstants.DEFAULT_CLIENT_ID,
            redirectUri = SpotifyConstants.DEFAULT_REDIRECT_URI
        )
        powerLockManager = PowerLockManager(applicationContext)

        lobbyViewModel.setCameraPermissionGranted(PermissionManager.hasCameraPermission(this))
        wireLobbyCallbacks()
        wirePlaybackHooks()

        // Request progressive onboarding permissions
        val missingPermissions = PermissionManager.getMissingPermissions(
            this,
            PermissionManager.getRequiredOnboardingPermissions()
        )
        if (missingPermissions.isNotEmpty()) {
            onboardingPermissionLauncher.launch(missingPermissions.toTypedArray())
        }

        // Handle deep-link Spotify auth callback if launched via redirect URI
        intent?.data?.let { uri ->
            SpotifyRemoteManager.handleAuthRedirect(uri)
        }

        setContent {
            RoomBeatTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ChassisBase)
                        .safeDrawingPadding(),
                    color = ChassisBase
                ) {
                    RoomBeatApp(
                        backstack = backstack,
                        onBack = { navigateBack() },
                        lobbyViewModel = lobbyViewModel,
                        calibrationViewModel = calibrationViewModel,
                        playbackViewModel = playbackViewModel,
                        selectedTrack = selectedTrack,
                        installedMediaApps = installedMediaApps,
                        isCaptureActive = isCaptureActive,
                        captureStatusMessage = captureStatusMessage,
                        spotifyRemoteManager = spotifyRemoteManager ?: SpotifyRemoteManager.DEFAULT,
                        onCreateRoom = { startHostRoom() },
                        onJoinRoom = { startJoinRoomLobby() },
                        onRequestCameraPermission = { requestCameraAndOpenScanner() },
                        onOpenWifiSettings = { openWifiOrHotspotSettings() },
                        onProceedToSource = {
                            refreshInstalledMediaApps()
                            backstack = backstack + AppScreen.SourceMethod
                        },
                        onLeaveRoom = {
                            teardownActiveSession()
                            backstack = listOf(AppScreen.ModeSelect)
                        },
                        onTrackSelected = { track ->
                            selectedTrack = track
                            selectedSourceKind = SelectedSourceKind.LOCAL_MUSIC
                            playbackViewModel.loadLocalTrack(track)
                        },
                        onProceedWithLocalTrack = { track ->
                            selectedTrack = track
                            selectedSourceKind = SelectedSourceKind.LOCAL_MUSIC
                            playbackViewModel.loadLocalTrack(track)
                            prepareCalibrationAndNavigate(isSpotify = false)
                        },
                        onStartSystemCapture = { requestSystemCapture() },
                        onStopSystemCapture = { stopSystemCapturePipeline(stopService = true) },
                        onProceedWithCapture = {
                            selectedSourceKind = SelectedSourceKind.SYSTEM_CAPTURE
                            playbackViewModel.setSystemCaptureMode(active = isCaptureActive)
                            prepareCalibrationAndNavigate(isSpotify = false)
                        },
                        onOpenCaptureApp = { app -> launchMediaApp(app) },
                        onSpotifySelected = { handleSpotifySelection() },
                        onProceedWithSpotify = {
                            selectedSourceKind = SelectedSourceKind.SPOTIFY
                            val connected = spotifyRemoteManager?.isConnected == true
                            playbackViewModel.setSpotifyMode(isConnected = connected)
                            prepareCalibrationAndNavigate(isSpotify = true)
                        },
                        onProceedFromCalibrationToPlayback = {
                            enterActivePlayback()
                        },
                        onSessionEnded = {
                            teardownActiveSession()
                            backstack = listOf(AppScreen.ModeSelect)
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.let { uri ->
            SpotifyRemoteManager.handleAuthRedirect(uri)
        }
    }

    override fun onResume() {
        super.onResume()
        val current = backstack.lastOrNull()
        if (current is AppScreen.RoomLobby) {
            val lanIp = NetworkInterfaceHelper.getActiveLanIpv4()
            if (current.isHost && hostServer == null && lanIp != null && activeSessionId.isNotBlank()) {
                val manager = sessionManager ?: PeerSessionManager(
                    isHost = true,
                    sessionId = activeSessionId,
                    roomPin = activeRoomPin,
                    scope = lifecycleScope
                ).also { sessionManager = it }
                lobbyViewModel.updateLocalNetwork(ip = lanIp, port = NetworkInterfaceHelper.DEFAULT_SERVER_PORT)
                startHostNetworking(lanIp = lanIp, pin = activeRoomPin, sessionId = activeSessionId, manager = manager)
            } else if (!current.isHost && !lobbyViewModel.uiState.value.isConnected) {
                lobbyViewModel.updateLocalNetwork(lanIp)
                if (lanIp != null) {
                    val manager = ensureLanDiscoveryManager()
                    if (!lobbyViewModel.uiState.value.isScanning) {
                        manager.startDiscovery()
                    }
                }
            }
        }
    }

    private fun wireLobbyCallbacks() {
        lobbyViewModel.onJoinRoomRequested = { room ->
            connectToRoom(
                hostIp = room.hostAddress,
                port = room.port,
                pin = room.pin,
                sessionId = room.sessionId,
                hostName = room.displayName,
                useQrHandshake = false
            )
        }

        lobbyViewModel.onJoinByPinRequested = { pin ->
            val manager = ensureLanDiscoveryManager()
            lifecycleScope.launch {
                when (val result = manager.resolveRoomByPin(pin = pin)) {
                    is PinLookupResult.Found -> {
                        val room = result.room
                        connectToRoom(
                            hostIp = room.hostAddress,
                            port = room.port,
                            pin = pin,
                            sessionId = room.sessionId,
                            hostName = room.displayName,
                            useQrHandshake = false
                        )
                    }
                    is PinLookupResult.Error -> {
                        lobbyViewModel.setJoinError(result.message)
                    }
                }
            }
        }

        lobbyViewModel.onJoinByQrRequested = { payload ->
            connectToRoom(
                hostIp = payload.host,
                port = payload.port,
                pin = payload.code,
                sessionId = payload.session,
                hostName = "Room ${PinGenerator.formatForDisplay(payload.code)}",
                useQrHandshake = true
            )
        }

        lobbyViewModel.onRefreshDiscoveryRequested = {
            val lanIp = NetworkInterfaceHelper.getActiveLanIpv4()
            lobbyViewModel.updateLocalNetwork(lanIp)
            if (lanIp != null) {
                val manager = ensureLanDiscoveryManager()
                manager.refresh()
            } else {
                lobbyViewModel.setJoinError("Connect to Wi-Fi or the host's Hotspot first.")
            }
        }

        lobbyViewModel.onLeaveRoomRequested = {
            teardownActiveSession()
        }
    }

    private fun wirePlaybackHooks() {
        playbackViewModel.onLocalPlayRequested = {
            when (selectedSourceKind) {
                SelectedSourceKind.LOCAL_MUSIC -> startOrResumeLocalTrackPlayback()
                SelectedSourceKind.SYSTEM_CAPTURE -> {
                    if (!isCaptureActive) {
                        requestSystemCapture()
                    }
                }
                SelectedSourceKind.SPOTIFY -> Unit
            }
        }

        playbackViewModel.onLocalPauseRequested = {
            when (selectedSourceKind) {
                SelectedSourceKind.LOCAL_MUSIC -> localAudioDecoder?.pause()
                SelectedSourceKind.SYSTEM_CAPTURE -> captureStreamingBridge?.pause()
                SelectedSourceKind.SPOTIFY -> Unit
            }
        }

        playbackViewModel.onLocalSeekRequested = { positionMs ->
            if (selectedSourceKind == SelectedSourceKind.LOCAL_MUSIC) {
                localAudioDecoder?.seekTo(positionMs.coerceAtLeast(0L) * 1_000L)
            }
        }

        playbackViewModel.onLocalStopRequested = {
            when (selectedSourceKind) {
                SelectedSourceKind.LOCAL_MUSIC -> {
                    localAudioDecoder?.stop()
                    localAudioDecoder = null
                }
                SelectedSourceKind.SYSTEM_CAPTURE -> {
                    val shouldStopCaptureService = isCaptureServiceBound || isCaptureActive || pendingProjectionResult != null
        stopSystemCapturePipeline(stopService = shouldStopCaptureService)
                }
                SelectedSourceKind.SPOTIFY -> Unit
            }
        }

        playbackViewModel.onSessionEndRequested = {
            teardownActiveSession()
        }
    }

    // ========================================================================
    // Host Room Creation
    // ========================================================================

    private fun startHostRoom() {
        teardownActiveSession()

        isHostRole = true
        val pin = PinGenerator.generate()
        val sessionId = UUID.randomUUID().toString().take(8)
        activeSessionId = sessionId
        activeRoomPin = pin
        selectedTrack = null
        captureStatusMessage = null

        val lanIp = NetworkInterfaceHelper.resolveBestHostAddress()
        val defaultPort = NetworkInterfaceHelper.DEFAULT_SERVER_PORT

        val manager = PeerSessionManager(
            isHost = true,
            sessionId = sessionId,
            roomPin = pin,
            scope = lifecycleScope
        )
        sessionManager = manager
        playbackViewModel.setRoomInfo(
            roomName = localDeviceName,
            sessionId = sessionId,
            isHost = true,
            localDeviceId = localDeviceId
        )
        playbackViewModel.bindSessionManager(manager)

        lobbyViewModel.initAsHost(
            pin = pin,
            ip = lanIp,
            port = defaultPort,
            sessionId = sessionId,
            hostName = localDeviceName,
            manager = manager
        )

        backstack = backstack + AppScreen.RoomLobby(
            isHost = true,
            pin = pin,
            hostAddress = lanIp ?: "",
            port = defaultPort,
            sessionId = sessionId
        )

        if (lanIp != null) {
            startHostNetworking(lanIp = lanIp, pin = pin, sessionId = sessionId, manager = manager)
        } else {
            Log.i(TAG, "No active Wi-Fi/Hotspot detected; host lobby ready for solo testing or network setup")
        }
    }

    private fun startHostNetworking(
        lanIp: String,
        pin: String,
        sessionId: String,
        manager: PeerSessionManager
    ) {
        lifecycleScope.launch(Dispatchers.IO) {
            val server = HostSessionServer(scope = lifecycleScope)
            val boundPort = try {
                server.startServer(
                    bindHost = lanIp,
                    preferredPort = NetworkInterfaceHelper.DEFAULT_SERVER_PORT
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to start host server on $lanIp: ${e.message}")
                withContext(Dispatchers.Main) {
                    lobbyViewModel.updateLocalNetwork(
                        ip = null,
                        hint = "Could not start room on this network. Check Wi-Fi or Hotspot."
                    )
                }
                return@launch
            }

            hostServer = server

            val hostTransport = object : PeerSessionTransport {
                override fun sendToPeer(peerId: String, packet: RoomBeatPacket): Boolean {
                    val json = PacketSerializer.serialize(packet)
                    return server.sendMessage(peerId, json)
                }

                override fun broadcastToAll(packet: RoomBeatPacket): Int {
                    val json = PacketSerializer.serialize(packet)
                    return server.broadcastMessage(json)
                }

                override fun disconnectPeer(peerId: String, reason: String?) {
                    server.disconnectClient(peerId, reason)
                }
            }
            manager.transport = hostTransport
            manager.startHeartbeat()

            // Attach core audio/sync pipeline on host
            val engine = ensureNativeAudioEngine()
            val jb = ensureJitterBuffer()
            val broadcaster = MulticastBroadcaster(
                multicastAddress = manager.multicastAddress,
                port = manager.multicastPort
            )
            multicastBroadcaster = broadcaster

            val calibEng = CalibrationProbeEngine(
                isHost = true,
                transport = CalibrationTransport { peerId, packet ->
                    hostTransport.sendToPeer(peerId, packet)
                }
            )
            calibrationEngine = calibEng

            val mcProbe = MulticastHealthProbe(sessionId = sessionId, deviceId = localDeviceId)
            multicastHealthProbe = mcProbe

            val coordinator = PlaybackCoordinator(
                isHost = true,
                jitterBuffer = jb,
                broadcaster = broadcaster,
                transport = hostTransport,
                sessionManager = manager,
                scope = lifecycleScope
            )
            playbackCoordinator = coordinator

            val transportCtrl = TransportController(
                isHost = true,
                coordinator = coordinator,
                jitterBuffer = jb,
                transport = hostTransport,
                sessionManager = manager,
                scope = lifecycleScope
            )
            transportController = transportCtrl

            val drift = DriftCorrectionController(
                isHost = true,
                localDeviceId = localDeviceId,
                audioEngine = engine,
                jitterBuffer = jb,
                transport = hostTransport
            )
            driftController = drift

            val spManager = spotifyRemoteManager
            if (spManager != null) {
                spotifyCommandDispatcher = SpotifyCommandDispatcher(
                    isHost = true,
                    remoteManager = spManager,
                    broadcaster = { pkt -> hostTransport.broadcastToAll(pkt) }
                )
                spotifyDriftMonitor = SpotifyDriftMonitor(
                    isHost = true,
                    commandDispatcher = spotifyCommandDispatcher,
                    transport = hostTransport,
                    sessionManager = manager
                )
            }

            server.listener = object : HostSessionServer.HostSessionListener {
                override fun onMessageReceived(clientId: String, message: String) {
                    val packet = PacketSerializer.deserialize(message) ?: return
                    handleHostIncomingPacket(clientId, packet, manager)
                }

                override fun onClientDisconnected(clientId: String, reason: String?) {
                    manager.removePeer(clientId, reason)
                }

                override fun onError(error: Throwable) {
                    Log.w(TAG, "Host server error: ${error.message}")
                }
            }

            // Start mDNS registration
            val nsd = NsdHostService(context = applicationContext)
            nsdHostService = nsd
            nsd.registerService(
                port = boundPort,
                sessionId = sessionId,
                hostDeviceModel = localDeviceName,
                roomName = localDeviceName,
                pin = pin,
                peerCount = manager.getConnectedPeerCount()
            )

            // Start UDP LAN broadcast advertiser fallback
            val advertiser = LanDiscoveryAdvertiser(context = applicationContext)
            lanAdvertiser = advertiser
            advertiser.start(
                sessionId = sessionId,
                roomName = localDeviceName,
                hostAddress = lanIp,
                port = boundPort,
                pin = pin,
                peerCount = manager.getConnectedPeerCount(),
                hostDeviceModel = localDeviceName
            )

            peerCountAdvertiserJob?.cancel()
            peerCountAdvertiserJob = lifecycleScope.launch {
                manager.peers.collect { peers ->
                    advertiser.updatePeerCount(peers.count { !it.isDisconnectedOrReconnecting })
                }
            }

            teardownManager = SessionTeardownManager(
                isHost = true,
                localDeviceId = localDeviceId,
                powerLockManager = powerLockManager,
                audioEngine = engine,
                playbackCoordinator = coordinator,
                volumeCoordinator = playbackViewModel.volumeCoordinator,
                sessionManager = manager,
                hostServer = server,
                nsdHostService = nsd,
                lanAdvertiser = advertiser,
                multicastBroadcaster = broadcaster,
                onStopForegroundService = { MediaProjectionHelper.stopCaptureService(this@MainActivity) },
                onReleaseMediaProjection = { stopSystemCapturePipeline(stopService = false) },
                scope = lifecycleScope
            )

            powerLockManager?.acquireAll(PowerLockManager.DEFAULT_WAKE_LOCK_SAFETY_TIMEOUT_MS)

            withContext(Dispatchers.Main) {
                lobbyViewModel.updateLocalNetwork(ip = lanIp, port = boundPort)
                calibrationViewModel.bindEngine(calibEng)
                calibrationViewModel.bindMulticastProbe(mcProbe)
                calibrationViewModel.bindSessionManager(manager)
                playbackViewModel.bindPlaybackCoordinator(coordinator)
                playbackViewModel.bindTransportController(transportCtrl)
                playbackViewModel.bindDriftController(drift)
                playbackViewModel.bindAudioRmsAnalyzer(audioRmsAnalyzer)
                playbackViewModel.bindNativeAudioEngine(engine)
                teardownManager?.let { playbackViewModel.setTeardownCoordinator(it) }
                if (spManager != null) {
                    playbackViewModel.bindSpotify(spManager, spotifyCommandDispatcher, spotifyDriftMonitor)
                }
            }
        }
    }

    private fun handleHostIncomingPacket(
        clientId: String,
        packet: RoomBeatPacket,
        manager: PeerSessionManager
    ) {
        val remoteIp = hostServer?.getConnectedClients()?.firstOrNull { it.clientId == clientId }
            ?.remoteAddress
            ?.substringAfter('/')
            ?.substringBefore(':')
            ?: ""

        when (packet) {
            is RoomBeatPacket.RoomJoin,
            is RoomBeatPacket.RoomJoinQr,
            is RoomBeatPacket.PeerPing,
            is RoomBeatPacket.PeerPong,
            is RoomBeatPacket.SessionVolume,
            is RoomBeatPacket.RoomLeave -> {
                manager.handleIncomingPacket(packet, senderId = clientId, senderAddress = remoteIp)
            }
            is RoomBeatPacket.CalibEcho,
            is RoomBeatPacket.MulticastProbeReport -> {
                calibrationViewModel.handleIncomingPacket(clientId, packet)
            }
            is RoomBeatPacket.SpotifyStateReport -> {
                spotifyDriftMonitor?.handlePeerStateReport(packet)
            }
            else -> Unit
        }
    }

    // ========================================================================
    // Join Room & Live LAN Discovery
    // ========================================================================

    private fun startJoinRoomLobby() {
        teardownActiveSession()
        isHostRole = false

        val discoveryPermissions = PermissionManager.getMissingPermissions(
            this,
            PermissionManager.getRequiredDiscoveryPermissions()
        )
        if (discoveryPermissions.isNotEmpty()) {
            onboardingPermissionLauncher.launch(discoveryPermissions.toTypedArray())
        }

        val lanIp = NetworkInterfaceHelper.getActiveLanIpv4()
        val isLanReady = lanIp != null
        lobbyViewModel.initAsJoinLobby(isNetworkAvailable = isLanReady, localIp = lanIp)

        backstack = backstack + AppScreen.RoomLobby(
            isHost = false,
            pin = "",
            hostAddress = "",
            port = NetworkInterfaceHelper.DEFAULT_SERVER_PORT,
            sessionId = ""
        )

        if (isLanReady) {
            val manager = ensureLanDiscoveryManager()
            manager.startDiscovery()
        }
    }

    private fun ensureLanDiscoveryManager(): LanRoomDiscoveryManager {
        lanDiscoveryManager?.let { return it }

        val manager = LanRoomDiscoveryManager(context = applicationContext)
        lanDiscoveryManager = manager

        discoveryRoomsJob?.cancel()
        discoveryRoomsJob = lifecycleScope.launch {
            manager.discoveredRooms.collect { rooms ->
                lobbyViewModel.setDiscoveredRooms(rooms)
            }
        }

        discoveryStateJob?.cancel()
        discoveryStateJob = lifecycleScope.launch {
            manager.state.collect { state ->
                val isScanning = state == com.roombeat.app.network.discovery.ClientDiscoveryState.DISCOVERING
                lobbyViewModel.setScanning(isScanning)
            }
        }

        return manager
    }

    private fun connectToRoom(
        hostIp: String,
        port: Int,
        pin: String,
        sessionId: String,
        hostName: String,
        useQrHandshake: Boolean
    ) {
        if (NetworkInterfaceHelper.isLoopbackOrAnyLocal(hostIp)) {
            lobbyViewModel.setJoinError("Room address is invalid. Please try again.")
            return
        }

        pendingJoinHostIp = hostIp
        pendingJoinPort = port
        pendingJoinPin = pin
        pendingJoinHostName = hostName
        activeSessionId = sessionId
        activeRoomPin = pin

        clientSocket?.disconnect()
        val socket = ClientSocketConnection(scope = lifecycleScope)
        clientSocket = socket

        socket.listener = object : ClientSocketConnection.ClientConnectionListener {
            override fun onConnected() {
                val joinPacket = if (useQrHandshake && sessionId.isNotBlank()) {
                    RoomBeatPacket.RoomJoinQr(code = pin, sessionId = sessionId)
                } else {
                    RoomBeatPacket.RoomJoin(code = pin)
                }
                socket.sendMessage(PacketSerializer.serialize(joinPacket))
            }

            override fun onMessageReceived(message: String) {
                val packet = PacketSerializer.deserialize(message) ?: return
                if (packet is RoomBeatPacket.PeerPing) {
                    teardownManager?.notifyPacketReceived()
                    socket.sendMessage(
                        PacketSerializer.serialize(RoomBeatPacket.PeerPong(timestampMs = packet.timestampMs))
                    )
                    return
                }
                runOnUiThread {
                    handleClientIncomingPacket(packet, socket)
                }
            }

            override fun onDisconnected(reason: String?) {
                runOnUiThread {
                    if (!lobbyViewModel.uiState.value.isConnected) {
                        lobbyViewModel.setJoinError("Disconnected from room. Check Wi-Fi and try again.")
                    }
                }
            }

            override fun onError(error: Throwable) {
                runOnUiThread {
                    if (!lobbyViewModel.uiState.value.isConnected) {
                        lobbyViewModel.setJoinError("Could not reach that room. Make sure both phones are on the same Wi-Fi.")
                    }
                }
            }
        }

        lifecycleScope.launch {
            val ok = socket.connect(host = hostIp, port = port)
            if (!ok && !lobbyViewModel.uiState.value.isConnected) {
                lobbyViewModel.setJoinError("Could not connect to $hostName. Check the room code and Wi-Fi.")
            }
        }
    }

    private fun handleClientIncomingPacket(
        packet: RoomBeatPacket,
        socket: ClientSocketConnection
    ) {
        teardownManager?.notifyPacketReceived()

        when (packet) {
            is RoomBeatPacket.RoomJoinAck -> {
                lanDiscoveryManager?.stopDiscovery()
                activeSessionId = packet.sessionId

                // Clean up previous per-connection client instances (e.g. after reconnect)
                // to avoid leaking MulticastReceiver sockets and duplicate receive loops.
                teardownManager?.close()
                teardownManager = null
                transportController?.close()
                transportController = null
                playbackCoordinator?.close()
                playbackCoordinator = null
                driftController?.close()
                driftController = null
                calibrationEngine?.close()
                calibrationEngine = null
                multicastReceiver?.close()
                multicastReceiver = null
                sessionManager?.leaveRoom()
                sessionManager = null

                val clientTransport = object : PeerSessionTransport {
                    override fun sendToPeer(peerId: String, packet: RoomBeatPacket): Boolean {
                        return socket.sendMessage(PacketSerializer.serialize(packet))
                    }

                    override fun broadcastToAll(packet: RoomBeatPacket): Int {
                        return if (socket.sendMessage(PacketSerializer.serialize(packet))) 1 else 0
                    }

                    override fun disconnectPeer(peerId: String, reason: String?) {
                        socket.disconnect()
                    }
                }

                val manager = PeerSessionManager(
                    isHost = false,
                    sessionId = packet.sessionId,
                    roomPin = activeRoomPin,
                    multicastAddress = packet.multicastAddr,
                    multicastPort = packet.multicastPort,
                    transport = clientTransport,
                    scope = lifecycleScope
                )
                sessionManager = manager

                val engine = ensureNativeAudioEngine()
                val jb = ensureJitterBuffer()
                val receiver = MulticastReceiver(
                    multicastAddress = packet.multicastAddr,
                    port = packet.multicastPort,
                    context = applicationContext,
                    nativeEngine = null, // JitterBuffer is already attached to engine; avoid double-push
                    jitterBuffer = jb,
                    clockOffsetProvider = { playbackCoordinator?.currentClockOffsetMicros ?: 0L }
                )
                multicastReceiver = receiver
                receiver.start()

                val calibEng = CalibrationProbeEngine(
                    isHost = false,
                    transport = CalibrationTransport { _, p ->
                        socket.sendMessage(PacketSerializer.serialize(p))
                    }
                )
                calibrationEngine = calibEng

                val coordinator = PlaybackCoordinator(
                    isHost = false,
                    jitterBuffer = jb,
                    transport = clientTransport,
                    sessionManager = manager,
                    scope = lifecycleScope
                )
                playbackCoordinator = coordinator

                val transportCtrl = TransportController(
                    isHost = false,
                    coordinator = coordinator,
                    jitterBuffer = jb,
                    transport = clientTransport,
                    sessionManager = manager,
                    scope = lifecycleScope
                )
                transportController = transportCtrl

                val drift = DriftCorrectionController(
                    isHost = false,
                    localDeviceId = packet.clientId.ifBlank { localDeviceId },
                    audioEngine = engine,
                    jitterBuffer = jb,
                    transport = clientTransport
                )
                driftController = drift

                val spManager = spotifyRemoteManager
                if (spManager != null) {
                    spotifyCommandDispatcher = SpotifyCommandDispatcher(
                        isHost = false,
                        remoteManager = spManager
                    )
                }

                teardownManager = SessionTeardownManager(
                    isHost = false,
                    localDeviceId = packet.clientId.ifBlank { localDeviceId },
                    powerLockManager = powerLockManager,
                    audioEngine = engine,
                    playbackCoordinator = coordinator,
                    volumeCoordinator = playbackViewModel.volumeCoordinator,
                    sessionManager = manager,
                    clientSocket = socket,
                    lanDiscoveryManager = lanDiscoveryManager,
                    multicastReceiver = receiver,
                    scope = lifecycleScope
                )

                powerLockManager?.acquireAll(PowerLockManager.DEFAULT_WAKE_LOCK_SAFETY_TIMEOUT_MS)

                lobbyViewModel.initAsClient(
                    hostIp = pendingJoinHostIp,
                    port = pendingJoinPort,
                    pin = activeRoomPin,
                    sessionId = packet.sessionId,
                    hostName = pendingJoinHostName,
                    manager = manager
                )
                calibrationViewModel.initAsClient(
                    sessionId = packet.sessionId,
                    hostName = pendingJoinHostName,
                    engine = calibEng,
                    sessionManager = manager
                )
                playbackViewModel.setRoomInfo(
                    roomName = pendingJoinHostName,
                    sessionId = packet.sessionId,
                    isHost = false,
                    localDeviceId = packet.clientId.ifBlank { localDeviceId }
                )
                playbackViewModel.bindSessionManager(manager)
                playbackViewModel.bindPlaybackCoordinator(coordinator)
                playbackViewModel.bindTransportController(transportCtrl)
                playbackViewModel.bindDriftController(drift)
                playbackViewModel.bindAudioRmsAnalyzer(audioRmsAnalyzer)
                playbackViewModel.bindNativeAudioEngine(engine)
                teardownManager?.let { playbackViewModel.setTeardownCoordinator(it) }
                if (spManager != null) {
                    playbackViewModel.bindSpotify(spManager, spotifyCommandDispatcher, null)
                }
            }

            is RoomBeatPacket.RoomJoinErr -> {
                lobbyViewModel.setJoinError(packet.message ?: "Could not join room (${packet.errorCode}).")
                socket.disconnect()
            }

            is RoomBeatPacket.PeerPing -> {
                socket.sendMessage(PacketSerializer.serialize(RoomBeatPacket.PeerPong(timestampMs = packet.timestampMs)))
            }

            is RoomBeatPacket.CalibProbe,
            is RoomBeatPacket.CalibResult -> {
                if (packet is RoomBeatPacket.CalibResult) {
                    playbackCoordinator?.clockOffsetMicros = kotlin.math.round(packet.offsetMs * 1000.0).toLong()
                }
                if (backstack.lastOrNull() !is AppScreen.Calibration &&
                    backstack.lastOrNull() !is AppScreen.ActivePlayback
                ) {
                    backstack = backstack + AppScreen.Calibration
                }
                calibrationViewModel.handleIncomingPacket("host", packet)
            }

            is RoomBeatPacket.SessionStart -> {
                playbackViewModel.handleRemoteSessionStart(
                    sourceType = packet.sourceType,
                    mediaId = packet.mediaId
                )
                if (backstack.lastOrNull() !is AppScreen.ActivePlayback) {
                    backstack = backstack + AppScreen.ActivePlayback
                }
                transportController?.handlePacket(packet)
            }

            is RoomBeatPacket.SessionPause,
            is RoomBeatPacket.SessionSeek,
            is RoomBeatPacket.SessionStop -> {
                transportController?.handlePacket(packet)
            }

            is RoomBeatPacket.SessionVolume,
            is RoomBeatPacket.SessionMasterVolume -> {
                playbackViewModel.volumeCoordinator.handleIncomingPacket(packet)
            }

            is RoomBeatPacket.SessionDriftCorrect -> {
                driftController?.handleDriftCorrection(packet)
            }

            is RoomBeatPacket.SpotifyWarm -> {
                spotifyRemoteManager?.handleSpotifyWarmPacket(applicationContext, packet)
            }

            is RoomBeatPacket.SpotifyCmd -> {
                if (backstack.lastOrNull() !is AppScreen.ActivePlayback) {
                    backstack = backstack + AppScreen.ActivePlayback
                }
                spotifyCommandDispatcher?.handleSpotifyCmd(packet)
            }

            is RoomBeatPacket.SessionEnd -> {
                teardownActiveSession()
                backstack = listOf(AppScreen.ModeSelect)
            }

            else -> Unit
        }
    }

    // ========================================================================
    // Audio Pipeline Helpers (Local Music, Other Apps Capture, Spotify)
    // ========================================================================

    private fun ensureNativeAudioEngine(): NativeAudioEngine {
        audioEngine?.let { return it }
        val engine = NativeAudioEngine()
        runCatching {
            engine.initEngine()
            engine.startStream()
        }.onFailure { err ->
            Log.w(TAG, "Native audio engine startup skipped/failed: ${err.message}")
        }
        audioEngine = engine
        return engine
    }

    private fun ensureJitterBuffer(): AudioJitterBuffer {
        jitterBuffer?.let { return it }
        val jb = AudioJitterBuffer()
        runCatching {
            jb.attachToEngine()
        }.onFailure { err ->
            Log.w(TAG, "Failed to attach jitter buffer to engine: ${err.message}")
        }
        jitterBuffer = jb
        return jb
    }

    private fun prepareCalibrationAndNavigate(isSpotify: Boolean) {
        val spManager = spotifyRemoteManager
        if (spManager != null) {
            calibrationViewModel.bindSpotifyRemote(spManager, isSpotifySource = isSpotify)
        }
        calibrationViewModel.initAsHost(
            sessionId = activeSessionId,
            initialPeers = sessionManager?.peers?.value ?: emptyList(),
            engine = calibrationEngine,
            multicastProbe = multicastHealthProbe,
            sessionManager = sessionManager
        )
        backstack = backstack + AppScreen.Calibration
    }

    private fun enterActivePlayback() {
        when (selectedSourceKind) {
            SelectedSourceKind.LOCAL_MUSIC -> {
                selectedTrack?.let { playbackViewModel.loadLocalTrack(it) }
            }
            SelectedSourceKind.SYSTEM_CAPTURE -> {
                playbackViewModel.setSystemCaptureMode(active = isCaptureActive)
            }
            SelectedSourceKind.SPOTIFY -> {
                playbackViewModel.setSpotifyMode(isConnected = spotifyRemoteManager?.isConnected == true)
            }
        }
        backstack = backstack + AppScreen.ActivePlayback
    }

    private fun startOrResumeLocalTrackPlayback() {
        val track = selectedTrack ?: playbackViewModel.uiState.value.selectedTrack ?: run {
            playbackViewModel.setPlaybackError("Choose a song before pressing Play.")
            return
        }

        val uri = runCatching { Uri.parse(track.uri) }.getOrNull() ?: run {
            playbackViewModel.setPlaybackError("Could not open the selected audio file.")
            return
        }

        // Safely ensure persistent SAF read access if supported by provider
        LocalFilePicker.takePersistableReadPermission(contentResolver, uri)

        val existing = localAudioDecoder
        if (existing != null) {
            if (transportController == null) {
                // Solo fallback without TransportController: re-anchor locally before resuming
                val jb = ensureJitterBuffer()
                val coord = playbackCoordinator
                if (coord != null) {
                    val resumePosUs = existing.positionUs.value.coerceAtLeast(0L)
                    val newSeq = resumePosUs / PlaybackCoordinator.FRAME_DURATION_MICROS
                    val tTarget = (System.nanoTime() / 1_000L) + TransportController.SEEK_LEAD_TIME_MICROS
                    coord.reanchor(newSeq, tTarget, reason = "solo-resume")
                    jb.flushAndSeek(newSeq, tTarget)
                }
                existing.resume()
            } else {
                Log.d(TAG, "Local decoder already exists (state=${existing.state.value}); deferring resume to TransportController")
            }
            return
        }

        val engine = ensureNativeAudioEngine()
        playbackViewModel.bindAudioRmsAnalyzer(audioRmsAnalyzer)
        playbackViewModel.bindNativeAudioEngine(engine)
        val jb = ensureJitterBuffer()
        val coordinator = playbackCoordinator ?: PlaybackCoordinator(
            isHost = true,
            jitterBuffer = jb,
            broadcaster = multicastBroadcaster,
            sessionManager = sessionManager,
            scope = lifecycleScope
        ).also {
            playbackCoordinator = it
            playbackViewModel.bindPlaybackCoordinator(it)
        }

        val decoder = LocalAudioDecoder(
            context = applicationContext,
            uri = uri,
            paceToRealtime = true
        )
        decoder.onFrameListener = { frame ->
            coordinator.streamAudioFrame(frame.opusData)
        }
        decoder.onErrorListener = { err ->
            runOnUiThread {
                playbackViewModel.setPlaybackError("Playback error: ${err.message ?: "Unsupported audio file"}")
            }
        }
        decoder.onCompletionListener = {
            runOnUiThread {
                playbackViewModel.onStop()
            }
        }

        localAudioDecoder = decoder
        transportController?.decoder = decoder

        val prepared = decoder.prepare()
        if (!prepared) {
            playbackViewModel.setPlaybackError("Could not decode this audio file. Try MP3, FLAC, WAV, or M4A.")
            localAudioDecoder = null
            return
        }

        coordinator.startHostPlayback(mediaId = track.displayName, sourceType = "LOCAL_FILE")
        decoder.start()
    }

    private fun refreshInstalledMediaApps() {
        lifecycleScope.launch(Dispatchers.IO) {
            val apps = runCatching {
                InstalledMediaAppScanner(applicationContext).scanInstalledMediaApps()
            }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                installedMediaApps = apps
            }
        }
    }

    private fun requestSystemCapture() {
        if (!PermissionManager.hasAudioCapturePermission(this)) {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        launchMediaProjectionConsent()
    }

    private fun launchMediaProjectionConsent() {
        try {
            mediaProjectionLauncher.launch(Unit)
        } catch (e: Exception) {
            captureStatusMessage = "Audio capture is not available on this device."
            Log.w(TAG, "Failed to launch MediaProjection consent: ${e.message}")
        }
    }

    private fun startCaptureForegroundService(resultCode: Int, data: Intent) {
        try {
            MediaProjectionHelper.startCaptureService(this, resultCode, data)
            val intent = Intent(this, RoomBeatCaptureService::class.java)
            bindService(intent, captureServiceConnection, Context.BIND_AUTO_CREATE)
            captureStatusMessage = "Starting app audio capture..."
        } catch (e: Exception) {
            captureStatusMessage = "Could not start audio capture service: ${e.message}"
            isCaptureActive = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startSystemCaptureEngine(projection: android.media.projection.MediaProjection) {
        if (!PermissionManager.hasAudioCapturePermission(this)) {
            captureStatusMessage = "Microphone permission is required to capture app audio."
            return
        }

        stopCaptureEngineOnly()

        ensureNativeAudioEngine()
        val jb = ensureJitterBuffer()

        val engine = SystemAudioCaptureEngine()
        val bridge = CaptureStreamingBridge(
            broadcaster = multicastBroadcaster ?: MulticastBroadcaster(
                multicastAddress = sessionManager?.multicastAddress ?: PeerSessionManager.DEFAULT_MULTICAST_ADDR,
                port = sessionManager?.multicastPort ?: PeerSessionManager.DEFAULT_MULTICAST_PORT
            ).also { multicastBroadcaster = it },
            jitterBuffer = jb
        )
        val fallback = CaptureFallbackHandler(
            onFallbackTriggered = { event: FallbackEvent.SilenceWarningTriggered ->
                runOnUiThread {
                    captureStatusMessage = event.guidanceMessage
                }
            },
            onStreamRecovered = {
                runOnUiThread {
                    captureStatusMessage = "Capturing audio from your selected app."
                }
            }
        )

        engine.onError = { message, _ ->
            runOnUiThread {
                captureStatusMessage = "Capture paused: $message"
                isCaptureActive = false
                playbackViewModel.setSystemCaptureMode(false)
            }
        }

        bridge.attachCaptureEngine(engine)
        bridge.start()
        captureFallbackJob = fallback.attachStreamingBridge(bridge, lifecycleScope)

        val started = engine.startCapture(projection)
        if (started) {
            captureEngine = engine
            captureStreamingBridge = bridge
            captureFallbackHandler = fallback
            isCaptureActive = true
            captureStatusMessage = "Capturing app audio. Open a music app to start playing."
            playbackViewModel.setSystemCaptureMode(active = true)
            refreshInstalledMediaApps()
        } else {
            bridge.close()
            captureStatusMessage = "Could not start audio capture. Try again or use Local Music."
            isCaptureActive = false
            playbackViewModel.setSystemCaptureMode(false)
        }
    }

    private fun launchMediaApp(app: InstalledMediaApp) {
        val intent = app.launchIntent ?: return
        try {
            captureFallbackHandler?.onAppLaunched(app)
            startActivity(Intent(intent).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) {
            captureStatusMessage = "Could not open ${app.appName}."
        }
    }

    private fun stopCaptureEngineOnly() {
        captureFallbackJob?.cancel()
        captureFallbackJob = null
        captureFallbackHandler?.reset()
        captureFallbackHandler = null

        captureStreamingBridge?.close()
        captureStreamingBridge = null

        captureEngine?.stopCapture()
        captureEngine = null
    }

    private fun stopSystemCapturePipeline(stopService: Boolean) {
        captureServiceStateJob?.cancel()
        captureServiceStateJob = null
        stopCaptureEngineOnly()
        isCaptureActive = false
        if (selectedSourceKind == SelectedSourceKind.SYSTEM_CAPTURE) {
            playbackViewModel.setSystemCaptureMode(false)
        }

        if (isCaptureServiceBound) {
            runCatching { unbindService(captureServiceConnection) }
            isCaptureServiceBound = false
            captureService = null
        }

        if (stopService) {
            runCatching { MediaProjectionHelper.stopCaptureService(this) }
        }
        pendingProjectionResult = null
    }

    private fun handleSpotifySelection() {
        val manager = spotifyRemoteManager ?: return
        if (!SpotifyConstants.isClientIdConfigured) {
            playbackViewModel.setPlaybackError(
                "Spotify isn't configured in this build yet. Try Local Music or Other Apps instead."
            )
            return
        }
        manager.initiateWarmUp(this, showAuthView = true)
    }

    private fun requestCameraAndOpenScanner() {
        if (PermissionManager.hasCameraPermission(this)) {
            lobbyViewModel.setCameraPermissionGranted(true)
            lobbyViewModel.setQrScannerVisible(true)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun openWifiOrHotspotSettings() {
        val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(intent) }
    }

    // ========================================================================
    // Navigation & Teardown
    // ========================================================================

    private fun navigateBack() {
        val current = backstack.lastOrNull()
        if (current is AppScreen.RoomLobby) {
            teardownActiveSession()
            backstack = listOf(AppScreen.ModeSelect)
            return
        }
        if (current is AppScreen.ActivePlayback) {
            teardownActiveSession()
            backstack = listOf(AppScreen.ModeSelect)
            return
        }
        if (backstack.size > 1) {
            backstack = backstack.dropLast(1)
        }
    }

    private fun teardownActiveSession() {
        val hasActiveResources =
            localAudioDecoder != null ||
                isCaptureServiceBound ||
                isCaptureActive ||
                pendingProjectionResult != null ||
                spotifyCommandDispatcher != null ||
                spotifyDriftMonitor != null ||
                transportController != null ||
                playbackCoordinator != null ||
                driftController != null ||
                calibrationEngine != null ||
                multicastHealthProbe != null ||
                lanAdvertiser != null ||
                lanDiscoveryManager != null ||
                nsdHostService != null ||
                multicastBroadcaster != null ||
                multicastReceiver != null ||
                hostServer != null ||
                clientSocket != null ||
                sessionManager != null ||
                jitterBuffer != null ||
                audioEngine != null ||
                teardownManager != null

        if (!hasActiveResources) {
            return
        }

        playbackViewModel.clearSessionBindings()

        discoveryRoomsJob?.cancel()
        discoveryRoomsJob = null
        discoveryStateJob?.cancel()
        discoveryStateJob = null
        peerCountAdvertiserJob?.cancel()
        peerCountAdvertiserJob = null

        localAudioDecoder?.stop()
        localAudioDecoder = null

        val shouldStopCaptureService = isCaptureServiceBound || isCaptureActive || pendingProjectionResult != null
        stopSystemCapturePipeline(stopService = shouldStopCaptureService)

        spotifyCommandDispatcher?.close()
        spotifyCommandDispatcher = null
        spotifyDriftMonitor?.close()
        spotifyDriftMonitor = null

        transportController?.close()
        transportController = null
        playbackCoordinator?.close()
        playbackCoordinator = null
        driftController?.close()
        driftController = null
        calibrationEngine?.close()
        calibrationEngine = null
        multicastHealthProbe?.close()
        multicastHealthProbe = null

        lanAdvertiser?.close()
        lanAdvertiser = null
        lanDiscoveryManager?.close()
        lanDiscoveryManager = null
        nsdHostService?.close()
        nsdHostService = null

        multicastBroadcaster?.close()
        multicastBroadcaster = null
        multicastReceiver?.close()
        multicastReceiver = null

        hostServer?.stopServer()
        hostServer = null
        clientSocket?.disconnect()
        clientSocket = null

        sessionManager?.leaveRoom()
        sessionManager = null

        jitterBuffer?.close()
        jitterBuffer = null

        runCatching {
            audioEngine?.stopStream()
            audioEngine?.teardownEngine()
        }
        audioEngine = null

        powerLockManager?.releaseAll()
        teardownManager?.close()
        teardownManager = null
    }

    override fun onDestroy() {
        teardownActiveSession()
        spotifyRemoteManager?.close()
        spotifyRemoteManager = null
        powerLockManager?.close()
        powerLockManager = null
        super.onDestroy()
    }
}

private enum class SelectedSourceKind {
    LOCAL_MUSIC,
    SYSTEM_CAPTURE,
    SPOTIFY
}

/**
 * Top-level application navigation destinations.
 */
sealed interface AppScreen {
    data object ModeSelect : AppScreen
    data class RoomLobby(
        val isHost: Boolean,
        val pin: String,
        val hostAddress: String = "",
        val port: Int = NetworkInterfaceHelper.DEFAULT_SERVER_PORT,
        val sessionId: String = ""
    ) : AppScreen
    data object SourceMethod : AppScreen
    data object Calibration : AppScreen
    data object ActivePlayback : AppScreen
}

@Composable
fun RoomBeatApp(
    backstack: List<AppScreen>,
    onBack: () -> Unit,
    lobbyViewModel: RoomLobbyViewModel,
    calibrationViewModel: CalibrationViewModel,
    playbackViewModel: ActivePlaybackHudViewModel,
    selectedTrack: AudioTrackInfo?,
    installedMediaApps: List<InstalledMediaApp>,
    isCaptureActive: Boolean,
    captureStatusMessage: String?,
    spotifyRemoteManager: SpotifyRemoteManager,
    onCreateRoom: () -> Unit,
    onJoinRoom: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onProceedToSource: () -> Unit,
    onLeaveRoom: () -> Unit,
    onTrackSelected: (AudioTrackInfo) -> Unit,
    onProceedWithLocalTrack: (AudioTrackInfo) -> Unit,
    onStartSystemCapture: () -> Unit,
    onStopSystemCapture: () -> Unit,
    onProceedWithCapture: () -> Unit,
    onOpenCaptureApp: (InstalledMediaApp) -> Unit,
    onSpotifySelected: () -> Unit,
    onProceedWithSpotify: () -> Unit,
    onProceedFromCalibrationToPlayback: () -> Unit,
    onSessionEnded: () -> Unit
) {
    val currentScreen = backstack.lastOrNull() ?: AppScreen.ModeSelect

    BackHandler(enabled = backstack.size > 1) {
        onBack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (currentScreen) {
            is AppScreen.ModeSelect -> {
                ModeSelectScreen(
                    onCreateRoom = onCreateRoom,
                    onJoinRoom = onJoinRoom
                )
            }

            is AppScreen.RoomLobby -> {
                RoomLobbyScreen(
                    viewModel = lobbyViewModel,
                    onProceedToSource = onProceedToSource,
                    onLeaveRoom = onLeaveRoom,
                    onRequestCameraPermission = onRequestCameraPermission,
                    onOpenWifiSettings = onOpenWifiSettings
                )
            }

            is AppScreen.SourceMethod -> {
                SourceMethodScreen(
                    onNavigateBack = onBack,
                    onProceedToPlayback = onProceedWithLocalTrack,
                    initialTrackInfo = selectedTrack,
                    spotifyRemoteManager = spotifyRemoteManager,
                    onProceedToSpotify = onProceedWithSpotify,
                    onStartSystemCapture = onStartSystemCapture,
                    onStopSystemCapture = onStopSystemCapture,
                    onProceedWithCapture = onProceedWithCapture,
                    isCaptureActive = isCaptureActive,
                    captureStatusMessage = captureStatusMessage,
                    installedMediaApps = installedMediaApps,
                    onOpenCaptureApp = onOpenCaptureApp,
                    onSelectedTrackChanged = onTrackSelected,
                    onSpotifySelected = onSpotifySelected
                )
            }

            is AppScreen.Calibration -> {
                CalibrationScreen(
                    viewModel = calibrationViewModel,
                    onProceedToAudioSource = onProceedFromCalibrationToPlayback,
                    onNavigateBack = onBack
                )
            }

            is AppScreen.ActivePlayback -> {
                ActivePlaybackHudScreen(
                    viewModel = playbackViewModel,
                    onSessionEnded = onSessionEnded
                )
            }
        }
    }
}
