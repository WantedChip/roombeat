package com.roombeat.app.session

import android.util.Log
import com.roombeat.app.audio.PlaybackClockScheduler
import com.roombeat.app.audio.buffer.AudioJitterBuffer
import com.roombeat.app.protocol.RoomBeatPacket
import com.roombeat.app.source.local.LocalAudioDecoder
import com.roombeat.app.sync.MonotonicClock
import com.roombeat.app.sync.SystemMonotonicClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * High-level transport statuses for RoomBeat playback.
 */
enum class TransportStatus {
    IDLE,
    BUFFERING,
    PLAYING,
    PAUSED,
    STOPPED,
    SYNCED_TO_HOST
}

/**
 * Immutable transport state snapshot exposed to UI components and session monitors.
 */
data class TransportState(
    val status: TransportStatus = TransportStatus.IDLE,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val trackTitle: String = "",
    val artist: String = "",
    val isHost: Boolean = true
) {
    val isPlaying: Boolean get() = status == TransportStatus.PLAYING || status == TransportStatus.SYNCED_TO_HOST
    val isPaused: Boolean get() = status == TransportStatus.PAUSED
    val isStopped: Boolean get() = status == TransportStatus.STOPPED
    val isBuffering: Boolean get() = status == TransportStatus.BUFFERING
}

/**
 * Master transport state manager and distributor coordinating play, pause, seek, and stop
 * across host and peer nodes with microsecond presentation timestamps.
 *
 * Implements:
 * 1. Host Pause Flow: Calculates $T_{exec} = T_{now} + 100,000\mu\text{s}$, broadcasts [RoomBeatPacket.SessionPause],
 *    and schedules pause at $T_{exec}$ via [PlaybackClockScheduler].
 * 2. Peer Pause Flow: On receiving [RoomBeatPacket.SessionPause], translates $T_{exec}$ to local clock domain
 *    ($T_{exec, local} = T_{exec, host} + \theta$) and schedules pause at $T_{exec, local}$.
 * 3. Host Seek Flow: Pauses decoder, calculates new presentation time ($T_{target} = T_{now} + 350,000\mu\text{s}$),
 *    flushes host jitter buffer via [AudioJitterBuffer.flushAndSeek], broadcasts [RoomBeatPacket.SessionSeek],
 *    seeks decoder to requested offset, and resumes streaming at $T_{target}$.
 * 4. Peer Seek Flow: On receiving [RoomBeatPacket.SessionSeek], translates $T_{target}$ to local clock domain
 *    ($T_{target, local} = T_{target, host} + \theta$), flushes local jitter buffer, and awaits $T_{target, local}$.
 * 5. State Tracking: Exposes real-time [TransportState] via [StateFlow].
 */
class TransportController(
    val isHost: Boolean,
    val coordinator: PlaybackCoordinator,
    val scheduler: PlaybackClockScheduler = PlaybackClockScheduler(),
    val clock: MonotonicClock = SystemMonotonicClock,
    val jitterBuffer: AudioJitterBuffer = coordinator.jitterBuffer,
    var decoder: LocalAudioDecoder? = null,
    var transport: PeerSessionTransport? = coordinator.transport,
    var sessionManager: PeerSessionManager? = coordinator.sessionManager,
    var clockOffsetMicros: Long = coordinator.clockOffsetMicros,
    var clockOffsetProvider: (() -> Long)? = coordinator.clockOffsetProvider,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
) : AutoCloseable {

    companion object {
        private const val TAG = "TransportController"

        /**
         * 100ms execution lead time for synchronous pause and play commands across all nodes.
         */
        const val COMMAND_EXECUTION_DELAY_MICROS = 100_000L

        /**
         * 350ms lead time for seek operations allowing full decoder pipeline flush and network re-buffering.
         */
        const val SEEK_LEAD_TIME_MICROS = 350_000L

        /**
         * Periodic position ticker update interval in milliseconds.
         */
        private const val POSITION_TICK_INTERVAL_MS = 100L
    }

    private val _state = MutableStateFlow(
        TransportState(
            status = TransportStatus.IDLE,
            isHost = isHost
        )
    )
    val state: StateFlow<TransportState> = _state.asStateFlow()

    private var scheduledJob: Job? = null
    private var tickerJob: Job? = null

    /**
     * Resolves the current clock offset $\theta$ in microseconds to convert host timestamps
     * into the local monotonic clock domain.
     */
    val currentClockOffsetMicros: Long
        get() = clockOffsetProvider?.invoke() ?: coordinator.currentClockOffsetMicros

    /**
     * Updates track metadata displayed in the transport bar.
     */
    fun setTrack(title: String, artist: String, durationMs: Long) {
        _state.update {
            it.copy(
                trackTitle = title,
                artist = artist,
                durationMs = durationMs
            )
        }
    }

    /**
     * Manually updates the current playback position in milliseconds.
     */
    fun updatePosition(positionMs: Long) {
        _state.update {
            it.copy(currentPositionMs = positionMs.coerceIn(0L, it.durationMs.coerceAtLeast(0L)))
        }
    }

    // ========================================================================
    // Host Transport Triggers
    // ========================================================================

    /**
     * Host Play Flow:
     * Schedules synchronized playback initiation or resumption at $T_{exec} = T_{now} + 100\text{ms}$.
     */
    fun play() {
        if (!isHost) {
            Log.w(TAG, "play() called on peer node; only host can initiate play")
            return
        }

        scheduledJob?.cancel()

        val coordState = coordinator.state.value
        val coordTargetUs = coordinator.targetPresentationTimeUs.value
        if ((coordState == PlaybackState.SCHEDULING || coordState == PlaybackState.BUFFERING) && coordTargetUs > 0L) {
            Log.i(TAG, "play(): already $coordState with targetUs=$coordTargetUs, awaiting trigger")
            _state.update { it.copy(status = TransportStatus.BUFFERING) }
            scheduledJob = scheduler.scheduleTrigger(coordTargetUs, scope) {
                decoder?.resume()
                coordinator.resume()
                _state.update { it.copy(status = TransportStatus.PLAYING) }
                startPositionTicker()
            }
            return
        }

        // Duplicate Play while already playing should be a safe no-op so we don't clobber targetStartTimeUs.
        if (coordState == PlaybackState.PLAYING && _state.value.isPlaying) {
            Log.d(TAG, "play(): already PLAYING, ignoring duplicate play request")
            return
        }

        val nowUs = clock.nowMicros()

        // Resuming from pause: re-anchor timeline & flush jitter buffer so resumed frames
        // are not dropped as late (>40ms past old targetPresentationTimeUs).
        if (coordState == PlaybackState.PAUSED || _state.value.isPaused) {
            val resumePosMs = (decoder?.positionUs?.value?.div(1_000L) ?: _state.value.currentPositionMs)
                .coerceAtLeast(0L)
            val newSeq = (resumePosMs * 1_000L) / PlaybackCoordinator.FRAME_DURATION_MICROS
            val tTarget = nowUs + SEEK_LEAD_TIME_MICROS

            Log.i(TAG, "play(resume): posMs=$resumePosMs newSeq=$newSeq targetUs=$tTarget leadMs=${SEEK_LEAD_TIME_MICROS / 1_000L}")

            coordinator.reanchor(newStartSeq = newSeq, newTargetPresentationTimeUs = tTarget, reason = "resume")
            jitterBuffer.flushAndSeek(newSeq, tTarget)

            // Use SessionSeek so both host and existing peer builds flush stale buffers
            // and re-arm their jitter buffer for the fresh presentation timestamp.
            val resumePacket = RoomBeatPacket.SessionSeek(
                positionMs = resumePosMs,
                targetPresentationTime = tTarget
            )
            broadcastControlPacket(resumePacket)

            _state.update { it.copy(status = TransportStatus.BUFFERING, currentPositionMs = resumePosMs) }

            // Resume decoder immediately so frames pre-buffer during the 350ms lead window.
            decoder?.resume()

            scheduledJob = scheduler.scheduleTrigger(tTarget, scope) {
                coordinator.resume()
                _state.update { it.copy(status = TransportStatus.PLAYING) }
                startPositionTicker()
            }
            return
        }

        val tExec = nowUs + COMMAND_EXECUTION_DELAY_MICROS
        val mediaId = _state.value.trackTitle.ifEmpty { "roombeat_track" }
        Log.i(TAG, "play(start): media=$mediaId targetUs=$tExec leadMs=${COMMAND_EXECUTION_DELAY_MICROS / 1_000L}")

        val packet = RoomBeatPacket.SessionStart(
            mediaId = mediaId,
            targetPresentationTime = tExec,
            sourceType = "LOCAL_FILE"
        )
        broadcastControlPacket(packet)

        jitterBuffer.targetStartTimeUs = tExec
        _state.update { it.copy(status = TransportStatus.BUFFERING) }

        scheduledJob = scheduler.scheduleTrigger(tExec, scope) {
            decoder?.resume()
            coordinator.resume()
            _state.update { it.copy(status = TransportStatus.PLAYING) }
            startPositionTicker()
        }
    }

    /**
     * Host Pause Flow:
     * Calculates execution time: $T_{exec} = T_{now} + 100,000\mu\text{s}$, broadcasts [RoomBeatPacket.SessionPause],
     * and schedules pause at $T_{exec}$ via [PlaybackClockScheduler].
     */
    fun pause() {
        if (!isHost) {
            Log.w(TAG, "pause() called on peer node; only host can initiate pause")
            return
        }

        scheduledJob?.cancel()

        val nowUs = clock.nowMicros()
        val tExec = nowUs + COMMAND_EXECUTION_DELAY_MICROS
        Log.i(TAG, "pause(): posMs=${_state.value.currentPositionMs} execUs=$tExec")

        val packet = RoomBeatPacket.SessionPause(atPresentationTime = tExec)
        broadcastControlPacket(packet)

        scheduledJob = scheduler.scheduleTrigger(tExec, scope) {
            stopPositionTicker()
            decoder?.pause()
            coordinator.handleSessionPause(packet)
            _state.update { it.copy(status = TransportStatus.PAUSED) }
        }
    }

    /**
     * Host Seek Flow:
     * 1. Calculates target presentation time: $T_{target} = T_{now} + 350,000\mu\text{s}$.
     * 2. Re-anchors [PlaybackCoordinator] and flushes host jitter buffer via [AudioJitterBuffer.flushAndSeek].
     * 3. Broadcasts [RoomBeatPacket.SessionSeek] to all peers.
     * 4. Seeks decoder to requested position and resumes immediately so frames pre-buffer
     *    before $T_{target}$ arrives.
     */
    fun seekTo(positionMs: Long) {
        if (!isHost) {
            Log.w(TAG, "seekTo() called on peer node; only host can initiate seek")
            return
        }

        scheduledJob?.cancel()
        stopPositionTicker()

        val durationMs = _state.value.durationMs
        val clampedPosMs = if (durationMs > 0L) {
            positionMs.coerceIn(0L, durationMs)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        val positionUs = clampedPosMs * 1_000L
        val nowUs = clock.nowMicros()
        val tTarget = nowUs + SEEK_LEAD_TIME_MICROS

        // 1. Bump decoder seek generation first so no stale pre-seek frames sneak in
        val newSeq = positionUs / PlaybackCoordinator.FRAME_DURATION_MICROS
        val d = decoder
        d?.seekTo(positionUs)

        // 2. Align sequence number and presentation clock across coordinator + jitter buffer
        coordinator.reanchor(newStartSeq = newSeq, newTargetPresentationTimeUs = tTarget, reason = "seek(${clampedPosMs}ms)")
        jitterBuffer.flushAndSeek(newSeq, tTarget)

        // 3. Keep decoder running immediately to pre-buffer frames for tTarget.
        //    (Waiting until tTarget to resume causes frame 0 to arrive late and be dropped.)
        d?.resume()

        Log.i(TAG, "seekTo(): posMs=$clampedPosMs newSeq=$newSeq targetUs=$tTarget hasDecoder=${d != null}")

        // 3. Broadcast SESSION_SEEK packet
        val packet = RoomBeatPacket.SessionSeek(
            positionMs = clampedPosMs,
            targetPresentationTime = tTarget
        )
        broadcastControlPacket(packet)

        _state.update {
            it.copy(
                status = TransportStatus.BUFFERING,
                currentPositionMs = clampedPosMs
            )
        }

        // 4. Transition UI/state to PLAYING when T_target arrives
        scheduledJob = scheduler.scheduleTrigger(tTarget, scope) {
            coordinator.resume()
            _state.update { it.copy(status = TransportStatus.PLAYING) }
            startPositionTicker()
        }
    }

    /**
     * Host Stop Flow:
     * Stops playback immediately, resets jitter buffer, broadcasts [RoomBeatPacket.SessionStop],
     * and resets position to 0.
     */
    fun stop() {
        if (!isHost) {
            Log.w(TAG, "stop() called on peer node; only host can initiate stop")
            return
        }

        scheduledJob?.cancel()
        stopPositionTicker()

        val nowUs = clock.nowMicros()
        Log.i(TAG, "stop(): atUs=$nowUs")
        val packet = RoomBeatPacket.SessionStop(atPresentationTime = nowUs)
        broadcastControlPacket(packet)

        decoder?.stop()
        coordinator.handleSessionStop(packet)
        runCatching { jitterBuffer.reset() }

        _state.update {
            it.copy(
                status = TransportStatus.STOPPED,
                currentPositionMs = 0L
            )
        }
    }

    // ========================================================================
    // Peer / Network Packet Ingestion Handlers
    // ========================================================================

    /**
     * Ingests [RoomBeatPacket.SessionStart], translating $T_{target}$ to local clock frame
     * ($T_{target, local} = T_{target, host} + \theta$) and awaiting presentation unblocking.
     */
    fun handleSessionStart(packet: RoomBeatPacket.SessionStart) {
        scheduledJob?.cancel()

        val theta = currentClockOffsetMicros
        val tTargetLocal = if (isHost) packet.targetPresentationTime else packet.targetPresentationTime + theta

        Log.i(TAG, "handleSessionStart: isHost=$isHost media=${packet.mediaId} localTargetUs=$tTargetLocal offsetUs=$theta")

        jitterBuffer.reset()
        coordinator.handleSessionStart(packet)
        jitterBuffer.targetStartTimeUs = tTargetLocal
        val title = packet.mediaId.ifBlank { _state.value.trackTitle }
        val artist = when (packet.sourceType) {
            "SYSTEM_CAPTURE" -> "Host device audio"
            "SPOTIFY" -> "Spotify · Room host"
            else -> if (isHost) _state.value.artist else "Playing from host"
        }
        _state.update {
            it.copy(
                status = TransportStatus.BUFFERING,
                trackTitle = title,
                artist = artist
            )
        }

        scheduledJob = scheduler.scheduleTrigger(tTargetLocal, scope) {
            _state.update {
                it.copy(status = if (isHost) TransportStatus.PLAYING else TransportStatus.SYNCED_TO_HOST)
            }
            startPositionTicker()
        }
    }

    /**
     * Peer Pause Flow:
     * On receiving [RoomBeatPacket.SessionPause], adjusts $T_{exec}$ to local clock frame
     * ($T_{exec, local} = T_{exec, host} + \theta$) and schedules pause at $T_{exec, local}$ via [PlaybackClockScheduler].
     */
    fun handleSessionPause(packet: RoomBeatPacket.SessionPause) {
        scheduledJob?.cancel()

        val theta = currentClockOffsetMicros
        val tExecLocal = if (isHost) packet.atPresentationTime else packet.atPresentationTime + theta

        scheduledJob = scheduler.scheduleTrigger(tExecLocal, scope) {
            stopPositionTicker()
            coordinator.handleSessionPause(packet)
            _state.update { it.copy(status = TransportStatus.PAUSED) }
        }
    }

    /**
     * Peer Seek Flow:
     * On receiving [RoomBeatPacket.SessionSeek], translates $T_{target}$ to local clock domain
     * ($T_{target, local} = T_{target, host} + \theta$), flushes local jitter buffer via
     * [AudioJitterBuffer.flushAndSeek], and awaits $T_{target, local}$ via [PlaybackClockScheduler].
     */
    fun handleSessionSeek(packet: RoomBeatPacket.SessionSeek) {
        scheduledJob?.cancel()
        stopPositionTicker()

        val theta = currentClockOffsetMicros
        val tTargetLocal = if (isHost) packet.targetPresentationTime else packet.targetPresentationTime + theta

        // Flush local jitter buffer aligned with target seek frame sequence
        val targetPositionUs = packet.positionMs.coerceAtLeast(0L) * 1_000L
        val newSeq = targetPositionUs / PlaybackCoordinator.FRAME_DURATION_MICROS
        Log.i(TAG, "handleSessionSeek: isHost=$isHost posMs=${packet.positionMs} newSeq=$newSeq localTargetUs=$tTargetLocal offsetUs=$theta")
        jitterBuffer.flushAndSeek(newSeq, tTargetLocal)

        _state.update {
            it.copy(
                status = TransportStatus.BUFFERING,
                currentPositionMs = packet.positionMs
            )
        }

        scheduledJob = scheduler.scheduleTrigger(tTargetLocal, scope) {
            _state.update {
                it.copy(status = if (isHost) TransportStatus.PLAYING else TransportStatus.SYNCED_TO_HOST)
            }
            startPositionTicker()
        }
    }

    /**
     * Handles [RoomBeatPacket.SessionStop]: resets buffers, updates state to STOPPED,
     * and resets position to 0.
     */
    fun handleSessionStop(packet: RoomBeatPacket.SessionStop) {
        scheduledJob?.cancel()
        stopPositionTicker()

        coordinator.handleSessionStop(packet)
        jitterBuffer.reset()

        _state.update {
            it.copy(
                status = TransportStatus.STOPPED,
                currentPositionMs = 0L
            )
        }
    }

    /**
     * Dispatches any incoming [RoomBeatPacket] to its respective transport handler.
     * Returns true if handled, false otherwise.
     */
    fun handlePacket(packet: RoomBeatPacket): Boolean {
        return when (packet) {
            is RoomBeatPacket.SessionStart -> {
                handleSessionStart(packet)
                true
            }
            is RoomBeatPacket.SessionPause -> {
                handleSessionPause(packet)
                true
            }
            is RoomBeatPacket.SessionSeek -> {
                handleSessionSeek(packet)
                true
            }
            is RoomBeatPacket.SessionStop -> {
                handleSessionStop(packet)
                true
            }
            else -> false
        }
    }

    // ========================================================================
    // Position Ticker & Cleanup
    // ========================================================================

    private fun startPositionTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                delay(POSITION_TICK_INTERVAL_MS)
                val d = decoder
                if (d != null) {
                    val posMs = d.positionUs.value / 1_000L
                    _state.update { it.copy(currentPositionMs = posMs) }
                } else {
                    _state.update {
                        val duration = it.durationMs
                        val nextPos = it.currentPositionMs + POSITION_TICK_INTERVAL_MS
                        if (duration > 0 && nextPos >= duration) {
                            it.copy(currentPositionMs = duration)
                        } else {
                            it.copy(currentPositionMs = nextPos)
                        }
                    }
                }
            }
        }
    }

    private fun stopPositionTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun broadcastControlPacket(packet: RoomBeatPacket) {
        val t = transport ?: coordinator.transport
        if (t != null) {
            t.broadcastToAll(packet)
        } else {
            (sessionManager ?: coordinator.sessionManager)?.transport?.broadcastToAll(packet)
        }
    }

    override fun close() {
        scheduledJob?.cancel()
        scheduledJob = null
        stopPositionTicker()
    }
}
