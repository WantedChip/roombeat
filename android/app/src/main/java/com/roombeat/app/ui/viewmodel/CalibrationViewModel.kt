package com.roombeat.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.roombeat.app.network.multicast.MulticastHealthProbe
import com.roombeat.app.network.multicast.MulticastHealthStatus
import com.roombeat.app.protocol.RoomBeatPacket
import com.roombeat.app.session.PeerNode
import com.roombeat.app.session.PeerSessionManager
import com.roombeat.app.source.spotify.SpotifyAuthState
import com.roombeat.app.source.spotify.SpotifyRemoteManager
import com.roombeat.app.source.spotify.isConnected
import com.roombeat.app.sync.CalibrationProbeEngine
import com.roombeat.app.sync.CalibrationProbeListener
import com.roombeat.app.sync.MonotonicClock
import com.roombeat.app.sync.ProbeSample
import com.roombeat.app.sync.SystemMonotonicClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lifecycle status of the Speaker Sync & Calibration screen.
 */
enum class CalibrationStatus {
    IDLE,
    SOLO_READY,
    CALIBRATING,
    SYNC_LOCKED,
    MULTICAST_BLOCKED,
    FAILED
}

/**
 * Per-speaker synchronization and network quality displayed during calibration.
 */
data class PeerCalibrationUiModel(
    val peerId: String,
    val deviceName: String,
    val offsetMs: Double = 0.0,
    val rttMs: Double = 0.0,
    val jitterMs: Double = 0.0,
    val packetLossPercent: Double = 0.0,
    val samplesReceived: Int = 0,
    val totalProbes: Int = 0,
    val isLocked: Boolean = false
) {
    val hasMeasurements: Boolean
        get() = samplesReceived > 0

    val formattedOffset: String
        get() = if (hasMeasurements) String.format(Locale.US, "%+.1fms", offsetMs) else "--"

    val formattedRtt: String
        get() = if (hasMeasurements) String.format(Locale.US, "%.1fms", rttMs) else "--"

    val formattedJitter: String
        get() = if (hasMeasurements) String.format(Locale.US, "±%.1fms", jitterMs) else "--"

    val formattedLoss: String
        get() = if (hasMeasurements) String.format(Locale.US, "%.1f%%", packetLossPercent) else "--"
}

/**
 * Immutable UI state for the Speaker Sync & Calibration screen.
 */
data class CalibrationUiState(
    val isHost: Boolean = true,
    val status: CalibrationStatus = CalibrationStatus.IDLE,
    val countdownRemainingSeconds: Int = 5,
    val totalDurationSeconds: Int = 5,
    val calibrationProgress: Float = 0.0f,
    val currentProbeSequence: Int = 0,
    val totalExpectedProbes: Int = 50,
    val peers: List<PeerCalibrationUiModel> = emptyList(),
    val averageOffsetMs: Double = 0.0,
    val maxOffsetMs: Double = 0.0,
    val averageRttMs: Double = 0.0,
    val averageJitterMs: Double = 0.0,
    val averagePacketLossPercent: Double = 0.0,
    val isSyncLocked: Boolean = false,
    val syncLockStamp: String? = null,
    val canProceedToAudioSource: Boolean = false,
    val isMulticastBlocked: Boolean = false,
    val isRouterWarningVisible: Boolean = false,
    val statusMessage: String = "Ready to sync speakers",
    val lastPulseTimestamp: Long = 0L,
    val sessionId: String = "",
    val isSpotifyWarmed: Boolean = false,
    val isSoloMode: Boolean = false,
    val hasMeasuredPeers: Boolean = false,
    val networkIntegrityPercent: Int? = null
) {
    val peerCount: Int
        get() = peers.size

    val canProceedToPlayback: Boolean
        get() = canProceedToAudioSource

    val formattedAverageOffset: String
        get() = if (hasMeasuredPeers) String.format(Locale.US, "%+.2fms", averageOffsetMs) else "--"

    val formattedMaxOffset: String
        get() = if (hasMeasuredPeers) String.format(Locale.US, "±%.1fms", maxOffsetMs) else "--"

    val formattedAverageRtt: String
        get() = if (hasMeasuredPeers) String.format(Locale.US, "%.1fms", averageRttMs) else "--"

    val formattedAverageJitter: String
        get() = if (hasMeasuredPeers) String.format(Locale.US, "±%.2fms", averageJitterMs) else "--"

    val formattedAverageLoss: String
        get() = if (hasMeasuredPeers) String.format(Locale.US, "%.1f%%", averagePacketLossPercent) else "--"
}

/**
 * State holder ViewModel for speaker timing sync and calibration.
 *
 * Coordinates:
 * - Solo host playback readiness (no fake sync lock or fake metrics when 0 speakers are connected).
 * - Multi-device timing probes via [CalibrationProbeEngine] when speakers are connected.
 * - Router multicast / isolation detection via [MulticastHealthProbe].
 * - Dynamic peer lifecycle tracking via [PeerSessionManager].
 */
class CalibrationViewModel(
    initialEngine: CalibrationProbeEngine? = null,
    initialMulticastProbe: MulticastHealthProbe? = null,
    initialSessionManager: PeerSessionManager? = null,
    val clock: MonotonicClock = SystemMonotonicClock,
    val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    val totalDurationSeconds: Int = 5,
    val syncToleranceMs: Double = 2.0,
    val maxJitterMs: Double = 5.0
) : ViewModel() {

    var engine: CalibrationProbeEngine? = initialEngine
        private set

    var multicastProbe: MulticastHealthProbe? = initialMulticastProbe
        private set

    var sessionManager: PeerSessionManager? = initialSessionManager
        private set

    var isSpotifySource: Boolean = false
        private set

    var spotifyRemoteManager: SpotifyRemoteManager? = null
        private set

    private var spotifyCollectorJob: Job? = null

    private val _uiState = MutableStateFlow(
        CalibrationUiState(
            totalDurationSeconds = totalDurationSeconds,
            countdownRemainingSeconds = totalDurationSeconds
        )
    )
    val uiState: StateFlow<CalibrationUiState> = _uiState.asStateFlow()

    private var calibrationJob: Job? = null
    private var peerCollectorJob: Job? = null
    private var multicastCollectorJob: Job? = null

    init {
        initialEngine?.let { bindEngine(it) }
        initialMulticastProbe?.let { bindMulticastProbe(it) }
        initialSessionManager?.let { bindSessionManager(it) }
    }

    /**
     * Binds [SpotifyRemoteManager] and flags whether the active source is Spotify,
     * allowing background connection warm-up during speaker sync.
     */
    fun bindSpotifyRemote(manager: SpotifyRemoteManager, isSpotifySource: Boolean = true) {
        this.spotifyRemoteManager = manager
        this.isSpotifySource = isSpotifySource

        spotifyCollectorJob?.cancel()
        spotifyCollectorJob = viewModelScope.launch(defaultDispatcher) {
            manager.authState.collect { authState ->
                _uiState.update { current ->
                    current.copy(isSpotifyWarmed = authState is SpotifyAuthState.Connected)
                }
            }
        }
    }

    /**
     * Initializes the calibration screen for the Host device.
     * When no other speakers are connected, enters honest Solo Ready mode so the host
     * can test playback right away without fake sync metrics.
     */
    fun initAsHost(
        sessionId: String,
        initialPeers: List<PeerNode> = emptyList(),
        engine: CalibrationProbeEngine? = null,
        multicastProbe: MulticastHealthProbe? = null,
        sessionManager: PeerSessionManager? = null
    ) {
        calibrationJob?.cancel()
        engine?.let { bindEngine(it) }
        multicastProbe?.let { bindMulticastProbe(it) }
        sessionManager?.let { bindSessionManager(it) }

        val resolvedPeers = if (initialPeers.isNotEmpty()) {
            initialPeers
        } else {
            this.sessionManager?.peers?.value ?: emptyList()
        }

        val peerModels = resolvedPeers.map { node ->
            PeerCalibrationUiModel(
                peerId = node.id,
                deviceName = node.name
            )
        }
        val isSolo = peerModels.isEmpty()

        _uiState.update { current ->
            current.copy(
                isHost = true,
                sessionId = sessionId,
                peers = peerModels,
                status = if (isSolo) CalibrationStatus.SOLO_READY else CalibrationStatus.IDLE,
                statusMessage = if (isSolo) {
                    "No other speakers connected yet. Ready to play on this phone."
                } else {
                    "Tap Sync Speakers to align timing across ${peerModels.size} speaker${if (peerModels.size == 1) "" else "s"}."
                },
                countdownRemainingSeconds = totalDurationSeconds,
                calibrationProgress = 0.0f,
                currentProbeSequence = 0,
                averageOffsetMs = 0.0,
                maxOffsetMs = 0.0,
                averageRttMs = 0.0,
                averageJitterMs = 0.0,
                averagePacketLossPercent = 0.0,
                canProceedToAudioSource = isSolo,
                isSyncLocked = false,
                syncLockStamp = null,
                isMulticastBlocked = false,
                isSoloMode = isSolo,
                hasMeasuredPeers = false,
                networkIntegrityPercent = null
            )
        }
    }

    /**
     * Initializes the calibration screen for a joined listener device.
     */
    fun initAsClient(
        sessionId: String,
        hostName: String = "Host",
        engine: CalibrationProbeEngine? = null,
        multicastProbe: MulticastHealthProbe? = null,
        sessionManager: PeerSessionManager? = null
    ) {
        calibrationJob?.cancel()
        engine?.let { bindEngine(it) }
        multicastProbe?.let { bindMulticastProbe(it) }
        sessionManager?.let { bindSessionManager(it) }

        _uiState.update { current ->
            current.copy(
                isHost = false,
                sessionId = sessionId,
                status = CalibrationStatus.IDLE,
                statusMessage = "Connected to $hostName. Waiting for sync check...",
                countdownRemainingSeconds = totalDurationSeconds,
                calibrationProgress = 0.0f,
                currentProbeSequence = 0,
                averageOffsetMs = 0.0,
                maxOffsetMs = 0.0,
                averageRttMs = 0.0,
                averageJitterMs = 0.0,
                averagePacketLossPercent = 0.0,
                canProceedToAudioSource = false,
                isSyncLocked = false,
                syncLockStamp = null,
                isMulticastBlocked = false,
                isSoloMode = false,
                hasMeasuredPeers = false,
                networkIntegrityPercent = null
            )
        }
    }

    /**
     * Binds and configures [CalibrationProbeEngine] with this ViewModel.
     */
    fun bindEngine(newEngine: CalibrationProbeEngine) {
        this.engine = newEngine
        newEngine.listener = object : CalibrationProbeListener {
            override fun onProbeDispatched(peerId: String, sequenceNumber: Long, t0: Long) {
                _uiState.update { current ->
                    current.copy(
                        currentProbeSequence = (sequenceNumber + 1).toInt(),
                        lastPulseTimestamp = t0,
                        calibrationProgress = ((sequenceNumber + 1).toFloat() / current.totalExpectedProbes.coerceAtLeast(1)).coerceIn(0f, 1f)
                    )
                }
            }

            override fun onSampleReceived(sample: ProbeSample) {
                val metrics = newEngine.getSyncMetricsForPeer(sample.peerId)
                val stats = newEngine.getPeerStats(sample.peerId)
                updatePeerMetrics(
                    peerId = sample.peerId,
                    offsetMs = metrics.offsetMs,
                    rttMs = metrics.rttMs,
                    jitterMs = metrics.jitterMs,
                    packetLossPercent = stats.packetLossPercent,
                    samplesReceived = stats.samplesReceived,
                    totalProbes = stats.totalProbesSent
                )
            }

            override fun onBurstProgress(peerId: String, completed: Int, total: Int) {
                _uiState.update { current ->
                    current.copy(
                        calibrationProgress = (completed.toFloat() / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    )
                }
            }
        }
    }

    /**
     * Binds and observes [MulticastHealthProbe] state.
     */
    fun bindMulticastProbe(probe: MulticastHealthProbe) {
        this.multicastProbe = probe
        multicastCollectorJob?.cancel()
        multicastCollectorJob = viewModelScope.launch(defaultDispatcher) {
            probe.healthStatus.collect { health ->
                if (health == MulticastHealthStatus.BLOCKED) {
                    _uiState.update {
                        it.copy(
                            isMulticastBlocked = true,
                            status = CalibrationStatus.MULTICAST_BLOCKED,
                            canProceedToAudioSource = false,
                            isSyncLocked = false,
                            syncLockStamp = null,
                            statusMessage = "Your Wi-Fi router appears to block speaker sync. Try Hotspot instead."
                        )
                    }
                }
            }
        }
    }

    /**
     * Binds and observes [PeerSessionManager] for dynamic speaker join/leave events.
     */
    fun bindSessionManager(manager: PeerSessionManager) {
        this.sessionManager = manager
        peerCollectorJob?.cancel()
        peerCollectorJob = viewModelScope.launch(defaultDispatcher) {
            manager.peers.collect { activePeers ->
                handlePeersListUpdate(activePeers)
            }
        }
    }

    /**
     * Synchronizes UI speaker models with the latest connected speakers list.
     */
    fun handlePeersListUpdate(activePeers: List<PeerNode>) {
        _uiState.update { current ->
            val activeMap = activePeers.associateBy { it.id }
            val updatedList = mutableListOf<PeerCalibrationUiModel>()

            for (p in current.peers) {
                val active = activeMap[p.peerId]
                if (active != null) {
                    updatedList.add(p.copy(deviceName = active.name))
                }
            }

            val existingIds = current.peers.map { it.peerId }.toSet()
            for (active in activePeers) {
                if (!existingIds.contains(active.id)) {
                    updatedList.add(
                        PeerCalibrationUiModel(
                            peerId = active.id,
                            deviceName = active.name
                        )
                    )
                }
            }

            val summary = recalculateSummary(updatedList)
            val isSolo = updatedList.isEmpty() && current.isHost
            val nextStatus = when {
                current.isMulticastBlocked -> CalibrationStatus.MULTICAST_BLOCKED
                current.status == CalibrationStatus.CALIBRATING -> CalibrationStatus.CALIBRATING
                isSolo -> CalibrationStatus.SOLO_READY
                current.status == CalibrationStatus.SOLO_READY && updatedList.isNotEmpty() -> CalibrationStatus.IDLE
                else -> current.status
            }

            current.copy(
                peers = updatedList,
                status = nextStatus,
                isSoloMode = isSolo,
                hasMeasuredPeers = summary.hasMeasurements,
                networkIntegrityPercent = summary.networkIntegrityPercent,
                averageOffsetMs = summary.avgOffset,
                maxOffsetMs = summary.maxOffset,
                averageRttMs = summary.avgRtt,
                averageJitterMs = summary.avgJitter,
                averagePacketLossPercent = summary.avgLoss,
                isSyncLocked = if (isSolo) false else current.isSyncLocked,
                syncLockStamp = if (isSolo) null else current.syncLockStamp,
                canProceedToAudioSource = if (isSolo && !current.isMulticastBlocked) true else current.canProceedToAudioSource,
                statusMessage = when {
                    current.isMulticastBlocked -> current.statusMessage
                    current.status == CalibrationStatus.CALIBRATING -> current.statusMessage
                    isSolo -> "No other speakers connected yet. Ready to play on this phone."
                    current.status == CalibrationStatus.SOLO_READY && updatedList.isNotEmpty() ->
                        "${updatedList.size} speaker${if (updatedList.size == 1) "" else "s"} joined. Tap Sync Speakers."
                    else -> current.statusMessage
                }
            )
        }
    }

    /**
     * Allows a solo host (0 connected speakers) to proceed directly to playback
     * without running multi-device probes or displaying fake sync telemetry.
     */
    fun continueSolo() {
        calibrationJob?.cancel()
        _uiState.update { current ->
            current.copy(
                status = CalibrationStatus.SOLO_READY,
                isSoloMode = true,
                isSyncLocked = false,
                syncLockStamp = null,
                hasMeasuredPeers = false,
                networkIntegrityPercent = null,
                canProceedToAudioSource = current.isHost && !current.isMulticastBlocked,
                statusMessage = "Playing on this phone only. Speakers can join later."
            )
        }
    }

    /**
     * Alias for [continueSolo] when the user chooses to skip timing alignment.
     */
    fun skipCalibration() {
        continueSolo()
    }

    /**
     * Starts timing calibration across connected speakers.
     * In solo mode (0 peers), keeps the state honest as [CalibrationStatus.SOLO_READY]
     * while still warming Spotify if Spotify is the selected source.
     */
    fun startCalibration(peerIds: Collection<String>? = null) {
        calibrationJob?.cancel()

        val targetPeers = (peerIds ?: _uiState.value.peers.map { it.peerId }).toList()
        val isSolo = targetPeers.isEmpty() && _uiState.value.isHost

        if (isSolo) {
            _uiState.update { current ->
                current.copy(
                    status = CalibrationStatus.SOLO_READY,
                    isSoloMode = true,
                    isSyncLocked = false,
                    syncLockStamp = null,
                    hasMeasuredPeers = false,
                    networkIntegrityPercent = null,
                    calibrationProgress = 0.0f,
                    currentProbeSequence = 0,
                    countdownRemainingSeconds = 0,
                    canProceedToAudioSource = !current.isMulticastBlocked,
                    statusMessage = "No other speakers connected yet. Ready to play on this phone."
                )
            }

            if (isSpotifySource) {
                spotifyRemoteManager?.let { manager ->
                    calibrationJob = viewModelScope.launch(defaultDispatcher) {
                        try {
                            if (!manager.isConnected) {
                                manager.initiateWarmUp(null, showAuthView = false)
                            }
                            if (_uiState.value.isHost) {
                                sessionManager?.broadcast(manager.createSpotifyWarmPacket())
                            }
                        } catch (_: Exception) {}
                    }
                }
            }
            return
        }

        _uiState.update { current ->
            current.copy(
                status = CalibrationStatus.CALIBRATING,
                isSoloMode = false,
                countdownRemainingSeconds = totalDurationSeconds,
                calibrationProgress = 0.0f,
                currentProbeSequence = 0,
                isSyncLocked = false,
                syncLockStamp = null,
                canProceedToAudioSource = false,
                isMulticastBlocked = false,
                statusMessage = "Syncing speakers..."
            )
        }

        calibrationJob = viewModelScope.launch(defaultDispatcher) {
            // 1. Check multicast reachability asynchronously
            multicastProbe?.let { probe ->
                launch(ioDispatcher) {
                    try {
                        probe.broadcastProbeBurst()
                    } catch (_: Exception) {}
                }
            }

            // 2. Run timing probe bursts against connected speakers
            val probeBurstJob = launch {
                engine?.let { eng ->
                    if (targetPeers.isNotEmpty()) {
                        eng.runCalibrationBurstAll(targetPeers)
                    }
                }
            }

            // 3. Pre-warm Spotify App Remote connection if Spotify is the selected source
            if (isSpotifySource) {
                spotifyRemoteManager?.let { manager ->
                    launch(defaultDispatcher) {
                        try {
                            if (!manager.isConnected) {
                                manager.initiateWarmUp(null, showAuthView = false)
                            }
                            if (_uiState.value.isHost) {
                                sessionManager?.broadcast(manager.createSpotifyWarmPacket())
                            }
                        } catch (_: Exception) {}
                    }
                }
            }

            // 4. Countdown timer
            for (sec in totalDurationSeconds downTo 1) {
                _uiState.update { it.copy(countdownRemainingSeconds = sec) }
                delay(1000L)
            }
            _uiState.update { it.copy(countdownRemainingSeconds = 0) }

            probeBurstJob.join()

            // 5. Evaluate real measured sync results
            evaluateSyncQuality()
        }
    }

    /**
     * Reruns speaker sync from scratch.
     */
    fun recalibrate() {
        startCalibration()
    }

    /**
     * Resets calibration state for a fresh session.
     */
    fun resetCalibration() {
        calibrationJob?.cancel()
        calibrationJob = null
        _uiState.update {
            CalibrationUiState(
                totalDurationSeconds = totalDurationSeconds,
                countdownRemainingSeconds = totalDurationSeconds
            )
        }
    }

    /**
     * Evaluates measured speaker timing telemetry and multicast health.
     * Never reports fake SYNC_LOCKED / ±0.0ms / 100% when 0 speakers are connected
     * or when no real measurements have arrived.
     */
    fun evaluateSyncQuality() {
        val currentState = _uiState.value

        val isMulticastPassed = multicastProbe?.healthStatus?.value?.isBlocked != true && !currentState.isMulticastBlocked
        if (!isMulticastPassed) {
            _uiState.update {
                it.copy(
                    status = CalibrationStatus.MULTICAST_BLOCKED,
                    isMulticastBlocked = true,
                    isSyncLocked = false,
                    syncLockStamp = null,
                    canProceedToAudioSource = false,
                    statusMessage = "Your Wi-Fi router appears to block speaker sync. Try Hotspot instead."
                )
            }
            return
        }

        val peers = currentState.peers
        if (peers.isEmpty()) {
            _uiState.update {
                it.copy(
                    status = if (it.isHost) CalibrationStatus.SOLO_READY else CalibrationStatus.IDLE,
                    isSoloMode = it.isHost,
                    isSyncLocked = false,
                    syncLockStamp = null,
                    hasMeasuredPeers = false,
                    networkIntegrityPercent = null,
                    canProceedToAudioSource = it.isHost,
                    statusMessage = if (it.isHost) {
                        "No other speakers connected yet. Ready to play on this phone."
                    } else {
                        "Waiting for host to run sync check..."
                    }
                )
            }
            return
        }

        val allMeasured = peers.all { it.hasMeasurements }
        if (!allMeasured) {
            _uiState.update {
                it.copy(
                    status = CalibrationStatus.FAILED,
                    isSoloMode = false,
                    isSyncLocked = false,
                    syncLockStamp = null,
                    canProceedToAudioSource = it.isHost,
                    statusMessage = "Could not measure all speakers yet. Try syncing again."
                )
            }
            return
        }

        // Raw offset (theta) between two independent CLOCK_MONOTONIC boot clocks is expected to be
        // large and is compensated by PlaybackCoordinator.clockOffsetMicros. Sync lock quality is
        // determined by measured jitter stability rather than raw boot-clock offset.
        val allPeersWithinTolerance = peers.all { it.hasMeasurements && it.jitterMs <= maxJitterMs }
        val summary = recalculateSummary(peers)

        if (allPeersWithinTolerance) {
            val stamp = String.format(Locale.US, "Speakers synced · within ±%.1fms", summary.avgJitter)

            _uiState.update {
                it.copy(
                    status = CalibrationStatus.SYNC_LOCKED,
                    isSoloMode = false,
                    isSyncLocked = true,
                    syncLockStamp = stamp,
                    hasMeasuredPeers = true,
                    networkIntegrityPercent = summary.networkIntegrityPercent,
                    canProceedToAudioSource = it.isHost,
                    statusMessage = "All speakers are aligned and ready to play.",
                    peers = it.peers.map { p -> p.copy(isLocked = true) }
                )
            }

            engine?.broadcastAllCalibResults()
        } else {
            _uiState.update {
                it.copy(
                    status = CalibrationStatus.FAILED,
                    isSoloMode = false,
                    isSyncLocked = false,
                    syncLockStamp = null,
                    hasMeasuredPeers = true,
                    networkIntegrityPercent = summary.networkIntegrityPercent,
                    canProceedToAudioSource = false,
                    statusMessage = String.format(
                        Locale.US,
                        "Connection jitter is too high (%.1fms > %.1fms). Tap Sync Again.",
                        summary.avgJitter,
                        maxJitterMs
                    )
                )
            }
            // Still notify connected peers of the measured result so they exit CALIBRATING cleanly
            engine?.broadcastAllCalibResults()
        }
    }

    /**
     * Updates recorded metrics for a specific speaker and recalculates summary telemetry.
     */
    fun updatePeerMetrics(
        peerId: String,
        offsetMs: Double,
        rttMs: Double,
        jitterMs: Double,
        packetLossPercent: Double = 0.0,
        samplesReceived: Int = 1,
        totalProbes: Int = 50
    ) {
        _uiState.update { current ->
            val updated = current.peers.map { peer ->
                if (peer.peerId == peerId) {
                    peer.copy(
                        offsetMs = offsetMs,
                        rttMs = rttMs,
                        jitterMs = jitterMs,
                        packetLossPercent = packetLossPercent,
                        samplesReceived = samplesReceived,
                        totalProbes = totalProbes,
                        isLocked = samplesReceived > 0 && jitterMs <= maxJitterMs
                    )
                } else {
                    peer
                }
            }

            val summary = recalculateSummary(updated)
            current.copy(
                peers = updated,
                hasMeasuredPeers = summary.hasMeasurements,
                networkIntegrityPercent = summary.networkIntegrityPercent,
                averageOffsetMs = summary.avgOffset,
                maxOffsetMs = summary.maxOffset,
                averageRttMs = summary.avgRtt,
                averageJitterMs = summary.avgJitter,
                averagePacketLossPercent = summary.avgLoss
            )
        }
    }

    /**
     * Directly adds or updates a speaker in the calibration UI state.
     */
    fun addOrUpdatePeer(peer: PeerCalibrationUiModel) {
        _uiState.update { current ->
            val exists = current.peers.any { it.peerId == peer.peerId }
            val updated = if (exists) {
                current.peers.map { if (it.peerId == peer.peerId) peer else it }
            } else {
                current.peers + peer
            }
            val summary = recalculateSummary(updated)
            current.copy(
                peers = updated,
                isSoloMode = false,
                hasMeasuredPeers = summary.hasMeasurements,
                networkIntegrityPercent = summary.networkIntegrityPercent,
                averageOffsetMs = summary.avgOffset,
                maxOffsetMs = summary.maxOffset,
                averageRttMs = summary.avgRtt,
                averageJitterMs = summary.avgJitter,
                averagePacketLossPercent = summary.avgLoss
            )
        }
    }

    /**
     * Removes a speaker from the calibration UI state.
     */
    fun removePeer(peerId: String) {
        _uiState.update { current ->
            val updated = current.peers.filter { it.peerId != peerId }
            val summary = recalculateSummary(updated)
            val isSolo = updated.isEmpty() && current.isHost
            current.copy(
                peers = updated,
                isSoloMode = isSolo,
                status = if (isSolo && !current.isMulticastBlocked) CalibrationStatus.SOLO_READY else current.status,
                isSyncLocked = if (isSolo) false else current.isSyncLocked,
                syncLockStamp = if (isSolo) null else current.syncLockStamp,
                canProceedToAudioSource = if (isSolo && !current.isMulticastBlocked) true else current.canProceedToAudioSource,
                hasMeasuredPeers = summary.hasMeasurements,
                networkIntegrityPercent = summary.networkIntegrityPercent,
                averageOffsetMs = summary.avgOffset,
                maxOffsetMs = summary.maxOffset,
                averageRttMs = summary.avgRtt,
                averageJitterMs = summary.avgJitter,
                averagePacketLossPercent = summary.avgLoss
            )
        }
    }

    /**
     * Central message processor for calibration-related packets.
     */
    fun handleIncomingPacket(senderId: String, packet: RoomBeatPacket): Boolean {
        when (packet) {
            is RoomBeatPacket.CalibProbe -> {
                val handled = engine?.handleIncomingPacket(senderId, packet) ?: false
                _uiState.update { current ->
                    val nextSeq = if (current.status == CalibrationStatus.CALIBRATING) {
                        (current.currentProbeSequence + 1).coerceAtMost(current.totalExpectedProbes.coerceAtLeast(1))
                    } else {
                        1
                    }
                    val total = current.totalExpectedProbes.coerceAtLeast(1)
                    val progress = (nextSeq.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    current.copy(
                        lastPulseTimestamp = packet.t0,
                        currentProbeSequence = nextSeq,
                        calibrationProgress = if (current.isHost) current.calibrationProgress else progress,
                        countdownRemainingSeconds = if (current.isHost) current.countdownRemainingSeconds else 0,
                        status = if (!current.isSyncLocked && !current.isMulticastBlocked) CalibrationStatus.CALIBRATING else current.status,
                        statusMessage = if (!current.isSyncLocked && !current.isMulticastBlocked) "Syncing with host..." else current.statusMessage
                    )
                }
                return handled
            }
            is RoomBeatPacket.CalibEcho -> {
                return engine?.handleIncomingPacket(senderId, packet) ?: false
            }
            is RoomBeatPacket.CalibResult -> {
                handleCalibResult(packet)
                return true
            }
            is RoomBeatPacket.MulticastProbeReport -> {
                evaluateMulticastReport(packet)
                return true
            }
            else -> return false
        }
    }

    /**
     * Handles incoming calculated calibration results from the host (listener mode).
     */
    fun handleCalibResult(result: RoomBeatPacket.CalibResult) {
        val isSyncOk = result.jitterMs <= maxJitterMs
        val isMulticastOk = !_uiState.value.isMulticastBlocked
        val isLocked = isSyncOk && isMulticastOk
        val stamp = String.format(Locale.US, "Speakers synced · within ±%.1fms", abs(result.jitterMs))

        _uiState.update { current ->
            current.copy(
                averageOffsetMs = result.offsetMs,
                maxOffsetMs = abs(result.offsetMs),
                averageRttMs = result.rttMs,
                averageJitterMs = result.jitterMs,
                hasMeasuredPeers = true,
                isSyncLocked = isLocked,
                calibrationProgress = 1.0f,
                countdownRemainingSeconds = 0,
                status = if (isLocked) CalibrationStatus.SYNC_LOCKED else CalibrationStatus.FAILED,
                syncLockStamp = if (isLocked) stamp else null,
                statusMessage = if (isLocked) "Synced with host" else "Sync needs retry"
            )
        }
    }

    /**
     * Evaluates a multicast probe report, triggering hotspot guidance if blocked.
     */
    fun evaluateMulticastReport(report: RoomBeatPacket.MulticastProbeReport) {
        multicastProbe?.evaluateClientReport(report)
        if (report.isBlocked || report.receptionRate < MulticastHealthProbe.PASS_THRESHOLD_RATE) {
            _uiState.update {
                it.copy(
                    isMulticastBlocked = true,
                    status = CalibrationStatus.MULTICAST_BLOCKED,
                    canProceedToAudioSource = false,
                    isSyncLocked = false,
                    syncLockStamp = null,
                    statusMessage = "Your Wi-Fi router appears to block speaker sync. Try Hotspot instead."
                )
            }
        } else {
            evaluateSyncQuality()
        }
    }

    fun showRouterWarning(visible: Boolean) {
        _uiState.update { it.copy(isRouterWarningVisible = visible) }
    }

    fun setMulticastBlocked(blocked: Boolean) {
        _uiState.update {
            it.copy(
                isMulticastBlocked = blocked,
                status = if (blocked) CalibrationStatus.MULTICAST_BLOCKED else if (it.isHost && it.peers.isEmpty()) CalibrationStatus.SOLO_READY else CalibrationStatus.IDLE,
                canProceedToAudioSource = if (blocked) false else (it.isHost && it.peers.isEmpty()),
                isSyncLocked = if (blocked) false else it.isSyncLocked,
                syncLockStamp = if (blocked) null else it.syncLockStamp
            )
        }
    }

    /**
     * Returns true if the host is allowed to continue to playback.
     */
    fun proceedToAudioSource(): Boolean {
        return _uiState.value.canProceedToAudioSource
    }

    private data class TelemetrySummary(
        val avgOffset: Double,
        val maxOffset: Double,
        val avgRtt: Double,
        val avgJitter: Double,
        val avgLoss: Double,
        val hasMeasurements: Boolean,
        val networkIntegrityPercent: Int?
    )

    private fun recalculateSummary(peers: List<PeerCalibrationUiModel>): TelemetrySummary {
        val measured = peers.filter { it.hasMeasurements }
        if (measured.isEmpty()) {
            return TelemetrySummary(
                avgOffset = 0.0,
                maxOffset = 0.0,
                avgRtt = 0.0,
                avgJitter = 0.0,
                avgLoss = 0.0,
                hasMeasurements = false,
                networkIntegrityPercent = null
            )
        }
        val avgOffset = measured.map { it.offsetMs }.average()
        val maxOffset = measured.maxOf { abs(it.offsetMs) }
        val avgRtt = measured.map { it.rttMs }.average()
        val avgJitter = measured.map { it.jitterMs }.average()
        val avgLoss = measured.map { it.packetLossPercent }.average()
        val integrity = (100.0 - avgLoss).roundToInt().coerceIn(0, 100)
        return TelemetrySummary(
            avgOffset = avgOffset,
            maxOffset = maxOffset,
            avgRtt = avgRtt,
            avgJitter = avgJitter,
            avgLoss = avgLoss,
            hasMeasurements = true,
            networkIntegrityPercent = integrity
        )
    }

    override fun onCleared() {
        super.onCleared()
        calibrationJob?.cancel()
        peerCollectorJob?.cancel()
        multicastCollectorJob?.cancel()
        spotifyCollectorJob?.cancel()
    }
}
