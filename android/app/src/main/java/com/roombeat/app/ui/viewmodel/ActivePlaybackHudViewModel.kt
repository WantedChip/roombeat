package com.roombeat.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.roombeat.app.audio.AudioRmsAnalyzer
import com.roombeat.app.audio.ChannelLevels
import com.roombeat.app.audio.NativeAudioEngine
import com.roombeat.app.session.PeerConnectionState
import com.roombeat.app.session.PeerNode
import com.roombeat.app.session.PeerSessionManager
import com.roombeat.app.session.PlaybackCoordinator
import com.roombeat.app.session.RecoveryState
import com.roombeat.app.session.SessionTeardownManager
import com.roombeat.app.session.TransportController
import com.roombeat.app.session.TransportState
import com.roombeat.app.session.TransportStatus
import com.roombeat.app.session.VolumeCoordinator
import com.roombeat.app.source.AudioTrackInfo
import com.roombeat.app.source.spotify.SpotifyAuthState
import com.roombeat.app.source.spotify.SpotifyCommandDispatcher
import com.roombeat.app.source.spotify.SpotifyDriftMonitor
import com.roombeat.app.source.spotify.SpotifyPlaybackState
import com.roombeat.app.source.spotify.SpotifyRemoteManager
import com.roombeat.app.sync.DriftCorrectionController
import com.roombeat.app.ui.components.StreamTelemetry
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Active audio source feeding the playback screen.
 */
enum class ActiveAudioSource {
    LOCAL_MUSIC,
    SYSTEM_CAPTURE,
    SPOTIFY
}

/**
 * Immutable UI State for the Active Playback screen.
 */
data class ActivePlaybackHudUiState(
    val roomName: String = "RoomBeat",
    val sessionId: String = "",
    val isHost: Boolean = true,
    val localDeviceId: String = "host_device",
    val activeSource: ActiveAudioSource = ActiveAudioSource.LOCAL_MUSIC,
    val selectedTrack: AudioTrackInfo? = null,
    val streamTelemetry: StreamTelemetry = StreamTelemetry(isLocked = false, driftMs = 0.0, connectionStatus = "SOLO"),
    val peers: List<PeerNode> = emptyList(),
    val soloedDevices: Set<String> = emptySet(),
    val masterVolume: Float = 1.0f,
    val isMasterMuted: Boolean = false,
    val localVolume: Float = 1.0f,
    val isLocalMuted: Boolean = false,
    val transportState: TransportState = TransportState(),
    val channelLevels: List<ChannelLevels> = emptyList(),
    val isEndSessionDialogVisible: Boolean = false,
    val isReducedMotion: Boolean = false,
    val recoveryState: RecoveryState = RecoveryState.Idle,
    val isSpotifyConnected: Boolean = false,
    val isSpotifySheetVisible: Boolean = false,
    val isCaptureActive: Boolean = false,
    val playbackErrorMessage: String? = null
) {
    val totalDeviceCount: Int
        get() = (if (isHost) 1 else 0) + peers.count { !it.isDisconnectedOrReconnecting }

    val activePeers: List<PeerNode>
        get() = peers.filter { it.state == PeerConnectionState.CONNECTED }

    val hasConnectedPeers: Boolean
        get() = activePeers.isNotEmpty()

    val trackArtworkBytes: ByteArray?
        get() = selectedTrack?.artworkBytes

    val sourceLabel: String
        get() = when (activeSource) {
            ActiveAudioSource.LOCAL_MUSIC -> "Local Music"
            ActiveAudioSource.SYSTEM_CAPTURE -> "Other Apps"
            ActiveAudioSource.SPOTIFY -> "Spotify"
        }
}

/**
 * ViewModel managing active playback state, real-time telemetry updates,
 * volume/mute/solo controls, audio levels, and transport dispatching across
 * Local Music, Other Apps capture, and Spotify App Remote.
 */
class ActivePlaybackHudViewModel(
    val volumeCoordinator: VolumeCoordinator = VolumeCoordinator(),
    var sessionManager: PeerSessionManager? = null,
    var audioRmsAnalyzer: AudioRmsAnalyzer? = null,
    var transportController: TransportController? = null,
    var playbackCoordinator: PlaybackCoordinator? = null,
    var driftController: DriftCorrectionController? = null,
    var teardownManager: SessionTeardownManager? = null,
    val autoStartTelemetry: Boolean = true
) : ViewModel() {

    companion object {
        const val TELEMETRY_REFRESH_INTERVAL_MS = 500L
        const val LEVEL_METER_REFRESH_INTERVAL_MS = 50L
    }

    private val _uiState = MutableStateFlow(ActivePlaybackHudUiState())
    val uiState: StateFlow<ActivePlaybackHudUiState> = _uiState.asStateFlow()

    var spotifyRemoteManager: SpotifyRemoteManager? = null
        private set

    var spotifyCommandDispatcher: SpotifyCommandDispatcher? = null
        private set

    var spotifyDriftMonitor: SpotifyDriftMonitor? = null
        private set

    // Host activity hooks for local decoder & capture control
    var onLocalPlayRequested: (() -> Unit)? = null
    var onLocalPauseRequested: (() -> Unit)? = null
    var onLocalSeekRequested: ((Long) -> Unit)? = null
    var onLocalStopRequested: (() -> Unit)? = null
    var onSessionEndRequested: (() -> Unit)? = null

    private var telemetryLoopJob: Job? = null
    private var levelMeterLoopJob: Job? = null
    private var nativeAudioEngine: NativeAudioEngine? = null
    private var peersCollectorJob: Job? = null
    private var masterVolCollectorJob: Job? = null
    private var transportCollectorJob: Job? = null
    private var rmsCollectorJob: Job? = null
    private var recoveryCollectorJob: Job? = null
    private var spotifyAuthCollectorJob: Job? = null
    private var spotifyStateCollectorJob: Job? = null

    init {
        initFlowSubscriptions()
        sessionManager?.let { bindSessionManager(it) }
        audioRmsAnalyzer?.let { bindAudioRmsAnalyzer(it) }
        transportController?.let { bindTransportController(it) }
        teardownManager?.let { setTeardownCoordinator(it) }
        if (autoStartTelemetry) {
            startTelemetryLoop()
        }
    }

    fun setRoomInfo(
        roomName: String,
        sessionId: String,
        isHost: Boolean,
        localDeviceId: String = "host_device"
    ) {
        volumeCoordinator.localDeviceId = localDeviceId
        _uiState.update { current ->
            current.copy(
                roomName = roomName,
                sessionId = sessionId,
                isHost = isHost,
                localDeviceId = localDeviceId,
                transportState = current.transportState.copy(isHost = isHost)
            )
        }
    }

    /**
     * Binds a [PeerSessionManager] to the playback screen.
     */
    fun bindSessionManager(manager: PeerSessionManager) {
        this.sessionManager = manager
        volumeCoordinator.attachSessionManager(manager)

        _uiState.update { current ->
            current.copy(
                isHost = manager.isHost,
                sessionId = manager.sessionId,
                peers = manager.peers.value,
                masterVolume = manager.masterVolume.value,
                transportState = current.transportState.copy(isHost = manager.isHost)
            )
        }

        peersCollectorJob?.cancel()
        peersCollectorJob = viewModelScope.launch {
            manager.peers.collect { peerList ->
                _uiState.update { it.copy(peers = peerList) }
            }
        }

        masterVolCollectorJob?.cancel()
        masterVolCollectorJob = viewModelScope.launch {
            manager.masterVolume.collect { masterVol ->
                _uiState.update { it.copy(masterVolume = masterVol) }
            }
        }
    }

    /**
     * Binds or rebinds a [TransportController] and preserves any already selected track metadata.
     */
    fun bindTransportController(controller: TransportController) {
        this.transportController = controller

        // Preserve selected track across navigation if controller doesn't have it yet
        val selected = _uiState.value.selectedTrack
        if (selected != null && controller.state.value.trackTitle.isBlank()) {
            controller.setTrack(
                title = selected.displayName,
                artist = selected.artist ?: "Unknown Artist",
                durationMs = selected.durationMs
            )
        }

        transportCollectorJob?.cancel()
        transportCollectorJob = viewModelScope.launch {
            controller.state.collect { tState ->
                _uiState.update { current ->
                    val merged = if (tState.trackTitle.isBlank() && current.selectedTrack != null) {
                        tState.copy(
                            trackTitle = current.selectedTrack.displayName,
                            artist = current.selectedTrack.artist ?: "Unknown Artist",
                            durationMs = current.selectedTrack.durationMs
                        )
                    } else {
                        tState
                    }
                    current.copy(transportState = merged)
                }
            }
        }
    }

    fun bindPlaybackCoordinator(coordinator: PlaybackCoordinator) {
        this.playbackCoordinator = coordinator
    }

    fun bindAudioRmsAnalyzer(analyzer: AudioRmsAnalyzer) {
        this.audioRmsAnalyzer = analyzer
        rmsCollectorJob?.cancel()
        rmsCollectorJob = viewModelScope.launch {
            analyzer.channelsFlow.collect { channelsMap ->
                _uiState.update { it.copy(channelLevels = channelsMap.values.toList()) }
            }
        }
        if (nativeAudioEngine != null && autoStartTelemetry) {
            startLevelMeterLoop()
        }
    }

    /**
     * Binds the [NativeAudioEngine] so the live Sound Levels (VU) meter polls real-time
     * RMS and peak values computed inside OboeAudioPlayer.
     */
    fun bindNativeAudioEngine(engine: NativeAudioEngine) {
        this.nativeAudioEngine = engine
        if (autoStartTelemetry) {
            startLevelMeterLoop()
        }
    }

    /**
     * Starts periodic 50ms polling of native audio engine RMS/peak levels into [audioRmsAnalyzer].
     */
    fun startLevelMeterLoop() {
        if (levelMeterLoopJob != null) return
        levelMeterLoopJob = viewModelScope.launch {
            while (isActive) {
                pollLocalAudioLevels()
                delay(LEVEL_METER_REFRESH_INTERVAL_MS)
            }
        }
    }

    fun stopLevelMeterLoop() {
        levelMeterLoopJob?.cancel()
        levelMeterLoopJob = null
    }

    internal fun pollLocalAudioLevels(timestampMs: Long = System.currentTimeMillis()) {
        val analyzer = audioRmsAnalyzer ?: return
        val engine = nativeAudioEngine ?: return
        analyzer.updateLocalFromEngine(
            engine = engine,
            channelId = _uiState.value.localDeviceId,
            name = "This phone",
            timestampMs = timestampMs
        )
    }

    /**
     * Clears bound session/engine references when the Activity tears down the session,
     * preventing duplicate teardown calls against already-closed native objects.
     */
    fun clearSessionBindings() {
        stopLevelMeterLoop()
        recoveryCollectorJob?.cancel()
        recoveryCollectorJob = null
        transportCollectorJob?.cancel()
        transportCollectorJob = null
        peersCollectorJob?.cancel()
        peersCollectorJob = null
        masterVolCollectorJob?.cancel()
        masterVolCollectorJob = null
        nativeAudioEngine = null
        audioRmsAnalyzer?.clearAll()
        teardownManager = null
        playbackCoordinator = null
        transportController = null
        driftController = null
        sessionManager = null
    }

    fun bindDriftController(controller: DriftCorrectionController) {
        this.driftController = controller
    }

    /**
     * Binds Spotify App Remote managers for track picking, command dispatch, and state tracking.
     */
    fun bindSpotify(
        manager: SpotifyRemoteManager,
        dispatcher: SpotifyCommandDispatcher?,
        driftMonitor: SpotifyDriftMonitor? = null
    ) {
        this.spotifyRemoteManager = manager
        this.spotifyCommandDispatcher = dispatcher
        this.spotifyDriftMonitor = driftMonitor

        spotifyAuthCollectorJob?.cancel()
        spotifyAuthCollectorJob = viewModelScope.launch {
            manager.authState.collect { authState ->
                _uiState.update { current ->
                    current.copy(isSpotifyConnected = authState is SpotifyAuthState.Connected)
                }
            }
        }

        spotifyStateCollectorJob?.cancel()
        if (dispatcher != null) {
            spotifyStateCollectorJob = viewModelScope.launch {
                dispatcher.playbackState.collect { spState ->
                    _uiState.update { current ->
                        if (current.activeSource != ActiveAudioSource.SPOTIFY) {
                            current
                        } else {
                            when (spState) {
                                is SpotifyPlaybackState.Idle -> current.copy(
                                    transportState = current.transportState.copy(status = TransportStatus.IDLE)
                                )
                                is SpotifyPlaybackState.Buffering -> current.copy(
                                    transportState = current.transportState.copy(
                                        status = TransportStatus.BUFFERING,
                                        trackTitle = current.transportState.trackTitle.ifBlank { spState.trackUri },
                                        artist = current.transportState.artist.ifBlank { "Spotify" }
                                    )
                                )
                                is SpotifyPlaybackState.Playing -> current.copy(
                                    playbackErrorMessage = null,
                                    transportState = current.transportState.copy(
                                        status = TransportStatus.PLAYING,
                                        currentPositionMs = spState.positionMs,
                                        trackTitle = current.transportState.trackTitle.ifBlank { spState.trackUri },
                                        artist = current.transportState.artist.ifBlank { "Spotify" }
                                    )
                                )
                                is SpotifyPlaybackState.Paused -> current.copy(
                                    transportState = current.transportState.copy(
                                        status = TransportStatus.PAUSED,
                                        currentPositionMs = spState.positionMs
                                    )
                                )
                                is SpotifyPlaybackState.Error -> current.copy(
                                    playbackErrorMessage = spState.message,
                                    transportState = current.transportState.copy(status = TransportStatus.STOPPED)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Persists a selected local audio track so metadata survives navigation
     * through Calibration to Active Playback.
     */
    fun loadLocalTrack(track: AudioTrackInfo) {
        val artist = track.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
        val title = track.displayName

        transportController?.setTrack(
            title = title,
            artist = artist,
            durationMs = track.durationMs
        )

        _uiState.update { current ->
            current.copy(
                activeSource = ActiveAudioSource.LOCAL_MUSIC,
                selectedTrack = track,
                isCaptureActive = false,
                playbackErrorMessage = null,
                transportState = current.transportState.copy(
                    status = TransportStatus.IDLE,
                    currentPositionMs = 0L,
                    durationMs = track.durationMs,
                    trackTitle = title,
                    artist = artist,
                    isHost = current.isHost
                )
            )
        }
    }

    /**
     * Updates playback metadata and source pill on participating speaker phones
     * when the room host starts playback.
     */
    fun handleRemoteSessionStart(sourceType: String, mediaId: String) {
        val resolvedSource = when (sourceType) {
            "SYSTEM_CAPTURE" -> ActiveAudioSource.SYSTEM_CAPTURE
            "SPOTIFY" -> ActiveAudioSource.SPOTIFY
            else -> ActiveAudioSource.LOCAL_MUSIC
        }
        val title = mediaId.ifBlank {
            when (resolvedSource) {
                ActiveAudioSource.LOCAL_MUSIC -> "Host Music"
                ActiveAudioSource.SYSTEM_CAPTURE -> "Other Apps Audio"
                ActiveAudioSource.SPOTIFY -> "Spotify"
            }
        }
        val artist = when (resolvedSource) {
            ActiveAudioSource.LOCAL_MUSIC -> "Playing from host"
            ActiveAudioSource.SYSTEM_CAPTURE -> "Host device audio"
            ActiveAudioSource.SPOTIFY -> "Spotify · Room host"
        }
        _uiState.update { current ->
            current.copy(
                activeSource = resolvedSource,
                playbackErrorMessage = null,
                transportState = current.transportState.copy(
                    trackTitle = title,
                    artist = artist,
                    isHost = current.isHost
                )
            )
        }
    }

    /**
     * Switches the active playback screen into Other Apps (system audio capture) mode.
     */
    fun setSystemCaptureMode(active: Boolean, label: String = "Other Apps Audio") {
        _uiState.update { current ->
            current.copy(
                activeSource = ActiveAudioSource.SYSTEM_CAPTURE,
                isCaptureActive = active,
                selectedTrack = null,
                playbackErrorMessage = null,
                transportState = current.transportState.copy(
                    status = if (active) TransportStatus.PLAYING else TransportStatus.IDLE,
                    trackTitle = label,
                    artist = if (active) "Capturing device audio" else "Capture paused",
                    currentPositionMs = 0L,
                    durationMs = 0L,
                    isHost = current.isHost
                )
            )
        }
    }

    /**
     * Switches the active playback screen into Spotify App Remote mode.
     */
    fun setSpotifyMode(isConnected: Boolean) {
        _uiState.update { current ->
            current.copy(
                activeSource = ActiveAudioSource.SPOTIFY,
                isSpotifyConnected = isConnected,
                isCaptureActive = false,
                selectedTrack = null,
                playbackErrorMessage = if (isConnected) null else current.playbackErrorMessage,
                transportState = current.transportState.copy(
                    trackTitle = current.transportState.trackTitle.ifBlank { "Choose a Spotify track" },
                    artist = current.transportState.artist.ifBlank { "Spotify" },
                    isHost = current.isHost
                )
            )
        }
    }

    fun setSpotifySheetVisible(visible: Boolean) {
        _uiState.update { it.copy(isSpotifySheetVisible = visible) }
    }

    fun playSpotifyTrack(uri: String) {
        val dispatcher = spotifyCommandDispatcher
        if (dispatcher == null) {
            setPlaybackError("Spotify is not connected yet. Open Spotify setup to connect.")
            return
        }
        _uiState.update {
            it.copy(
                activeSource = ActiveAudioSource.SPOTIFY,
                isSpotifySheetVisible = false,
                playbackErrorMessage = null,
                transportState = it.transportState.copy(
                    trackTitle = uri.substringAfterLast(':').ifBlank { "Spotify Track" },
                    artist = "Spotify",
                    status = TransportStatus.BUFFERING
                )
            )
        }
        dispatcher.dispatchPlay(uri)
    }

    fun setPlaybackError(message: String?) {
        _uiState.update { it.copy(playbackErrorMessage = message) }
    }

    fun clearPlaybackError() {
        _uiState.update { it.copy(playbackErrorMessage = null) }
    }

    private fun initFlowSubscriptions() {
        viewModelScope.launch {
            volumeCoordinator.soloedDevices.collect { solos ->
                _uiState.update { it.copy(soloedDevices = solos) }
            }
        }

        viewModelScope.launch {
            volumeCoordinator.masterGain.collect { gain ->
                _uiState.update { it.copy(masterVolume = gain) }
            }
        }

        viewModelScope.launch {
            volumeCoordinator.localGain.collect { gain ->
                _uiState.update { it.copy(localVolume = gain) }
            }
        }

        viewModelScope.launch {
            volumeCoordinator.isLocalMuted.collect { muted ->
                _uiState.update { it.copy(isLocalMuted = muted) }
            }
        }
    }

    /**
     * Periodic 500ms ticker updating real-time stream telemetry honestly.
     */
    fun startTelemetryLoop() {
        if (telemetryLoopJob != null) return
        telemetryLoopJob = viewModelScope.launch {
            while (isActive) {
                delay(TELEMETRY_REFRESH_INTERVAL_MS)
                updateTelemetryTick()
            }
        }
    }

    fun stopTelemetryLoop() {
        telemetryLoopJob?.cancel()
        telemetryLoopJob = null
    }

    /**
     * Evaluates and updates telemetry state for the current 500ms tick.
     * Avoids fake drift or fake "locked" status when playing solo (0 peers).
     */
    fun updateTelemetryTick() {
        val currentState = _uiState.value
        val connectedPeers = currentState.activePeers

        if (connectedPeers.isEmpty() && currentState.isHost) {
            val soloTelemetry = currentState.streamTelemetry.copy(
                driftMs = 0.0,
                packetLossPercent = 0.0,
                roomName = currentState.roomName,
                peerCount = currentState.totalDeviceCount,
                isLocked = false,
                connectionStatus = "SOLO"
            )
            _uiState.update { it.copy(streamTelemetry = soloTelemetry) }
            return
        }

        val controllerDrift = driftController?.maxDriftMs?.value
        val measuredDrift = controllerDrift ?: connectedPeers.maxOfOrNull { abs(it.offsetMs) } ?: 0.0
        val isInSync = driftController?.isOverallInSync?.value ?: (measuredDrift <= 2.0)
        val speedPpm = driftController?.localSpeedPpm?.value ?: 0

        val connStatus = when {
            speedPpm != 0 -> "ADJUSTING"
            !isInSync -> "RE-SYNCING"
            else -> "SYNCED"
        }

        val updatedTelemetry = currentState.streamTelemetry.copy(
            driftMs = measuredDrift,
            roomName = currentState.roomName,
            peerCount = currentState.totalDeviceCount,
            isLocked = isInSync && abs(measuredDrift) <= 2.0,
            connectionStatus = connStatus
        )

        _uiState.update { it.copy(streamTelemetry = updatedTelemetry) }
    }

    // ========================================================================
    // Channel Controls (Volume, Mute, Solo)
    // ========================================================================

    fun setDeviceVolume(deviceId: String, linearGain: Float) {
        volumeCoordinator.setDeviceVolume(deviceId, linearGain)
    }

    fun setMasterVolume(linearGain: Float) {
        volumeCoordinator.setMasterVolume(linearGain)
    }

    fun toggleMute(deviceId: String) {
        volumeCoordinator.toggleMute(deviceId)
    }

    fun toggleSolo(deviceId: String) {
        volumeCoordinator.toggleSolo(deviceId)
    }

    fun snapDeviceVolume(deviceId: String) {
        volumeCoordinator.setDeviceVolume(deviceId, 1.0f)
    }

    fun snapMasterVolume() {
        volumeCoordinator.snapMasterToUnityGain()
    }

    // ========================================================================
    // Transport Controls
    // ========================================================================

    fun onPlay() {
        when (_uiState.value.activeSource) {
            ActiveAudioSource.LOCAL_MUSIC -> {
                onLocalPlayRequested?.invoke()
                transportController?.play()
                if (transportController == null && onLocalPlayRequested == null) {
                    _uiState.update {
                        it.copy(transportState = it.transportState.copy(status = TransportStatus.PLAYING))
                    }
                }
            }
            ActiveAudioSource.SPOTIFY -> {
                val dispatcher = spotifyCommandDispatcher
                if (dispatcher == null) {
                    setPlaybackError("Spotify is not connected yet.")
                } else if (dispatcher.currentTrackUri.isNullOrBlank()) {
                    setSpotifySheetVisible(true)
                } else {
                    dispatcher.dispatchResume()
                }
            }
            ActiveAudioSource.SYSTEM_CAPTURE -> {
                onLocalPlayRequested?.invoke()
            }
        }
    }

    fun onPause() {
        when (_uiState.value.activeSource) {
            ActiveAudioSource.LOCAL_MUSIC -> {
                onLocalPauseRequested?.invoke()
                transportController?.pause()
                if (transportController == null && onLocalPauseRequested == null) {
                    _uiState.update {
                        it.copy(transportState = it.transportState.copy(status = TransportStatus.PAUSED))
                    }
                }
            }
            ActiveAudioSource.SPOTIFY -> {
                spotifyCommandDispatcher?.dispatchPause()
            }
            ActiveAudioSource.SYSTEM_CAPTURE -> {
                onLocalPauseRequested?.invoke()
            }
        }
    }

    fun onSeek(positionMs: Long) {
        when (_uiState.value.activeSource) {
            ActiveAudioSource.LOCAL_MUSIC -> {
                val controller = transportController
                if (controller != null) {
                    // TransportController owns seek orchestration (flush, re-anchor, single decoder seek, broadcast)
                    controller.seekTo(positionMs)
                } else {
                    onLocalSeekRequested?.invoke(positionMs)
                }
                _uiState.update {
                    it.copy(transportState = it.transportState.copy(currentPositionMs = positionMs.coerceAtLeast(0L)))
                }
            }
            ActiveAudioSource.SPOTIFY -> {
                spotifyCommandDispatcher?.dispatchSeek(positionMs.coerceAtLeast(0L))
            }
            ActiveAudioSource.SYSTEM_CAPTURE -> {
                // Live capture cannot seek
            }
        }
    }

    fun onStop() {
        when (_uiState.value.activeSource) {
            ActiveAudioSource.LOCAL_MUSIC -> {
                onLocalStopRequested?.invoke()
                transportController?.stop()
                _uiState.update {
                    it.copy(
                        transportState = it.transportState.copy(
                            status = TransportStatus.STOPPED,
                            currentPositionMs = 0L
                        )
                    )
                }
            }
            ActiveAudioSource.SPOTIFY -> {
                spotifyCommandDispatcher?.dispatchPause()
            }
            ActiveAudioSource.SYSTEM_CAPTURE -> {
                onLocalStopRequested?.invoke()
                _uiState.update {
                    it.copy(
                        isCaptureActive = false,
                        transportState = it.transportState.copy(status = TransportStatus.STOPPED)
                    )
                }
            }
        }
    }

    fun onSkipNext() {
        if (_uiState.value.activeSource == ActiveAudioSource.SPOTIFY) {
            spotifyCommandDispatcher?.dispatchNext()
        }
    }

    fun onSkipPrevious() {
        if (_uiState.value.activeSource == ActiveAudioSource.SPOTIFY) {
            spotifyCommandDispatcher?.dispatchPrevious()
        }
    }

    fun seekByDelta(deltaMs: Long) {
        val current = _uiState.value.transportState.currentPositionMs
        val duration = _uiState.value.transportState.durationMs
        val target = (current + deltaMs).coerceIn(0L, duration.coerceAtLeast(1L))
        onSeek(target)
    }

    // ========================================================================
    // Session Teardown
    // ========================================================================

    fun setEndSessionDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(isEndSessionDialogVisible = visible) }
    }

    fun kickPeer(peerId: String) {
        sessionManager?.kickPeer(peerId)
    }

    fun setTeardownCoordinator(manager: SessionTeardownManager) {
        this.teardownManager = manager
        recoveryCollectorJob?.cancel()
        recoveryCollectorJob = viewModelScope.launch {
            manager.recoveryState.collect { recState ->
                _uiState.update { it.copy(recoveryState = recState) }
            }
        }
    }

    fun retryHostReconnect() {
        viewModelScope.launch {
            teardownManager?.retryReconnect()
        }
    }

    fun returnToLobbyFromRecovery() {
        viewModelScope.launch {
            teardownManager?.returnToLobby()
            _uiState.update { it.copy(recoveryState = RecoveryState.ReturnedToLobby) }
        }
    }

    fun endSession() {
        telemetryLoopJob?.cancel()
        telemetryLoopJob = null
        stopLevelMeterLoop()
        val endHook = onSessionEndRequested
        val tm = teardownManager
        val sm = sessionManager
        val tc = transportController
        val pc = playbackCoordinator
        val isHostNow = _uiState.value.isHost

        // Detach before invoking teardown hooks so secondary callers cannot double-teardown
        teardownManager = null
        nativeAudioEngine = null
        audioRmsAnalyzer?.clearAll()

        if (endHook != null) {
            endHook.invoke()
        } else {
            sm?.leaveRoom()
            tc?.close()
            pc?.close()
            tm?.let { manager ->
                viewModelScope.launch {
                    if (isHostNow) {
                        manager.teardownHostSession()
                    } else {
                        manager.leaveSessionAsPeer()
                    }
                }
            }
        }
        _uiState.update { it.copy(isEndSessionDialogVisible = false) }
    }

    override fun onCleared() {
        super.onCleared()
        telemetryLoopJob?.cancel()
        stopLevelMeterLoop()
        peersCollectorJob?.cancel()
        masterVolCollectorJob?.cancel()
        transportCollectorJob?.cancel()
        rmsCollectorJob?.cancel()
        recoveryCollectorJob?.cancel()
        spotifyAuthCollectorJob?.cancel()
        spotifyStateCollectorJob?.cancel()
    }
}
