package com.roombeat.app.ui.viewmodel

import com.roombeat.app.network.multicast.FakeMulticastSocketWrapper
import com.roombeat.app.network.multicast.MulticastHealthProbe
import com.roombeat.app.protocol.RoomBeatPacket
import com.roombeat.app.session.PeerNode
import com.roombeat.app.source.spotify.FakeSpotifyConnector
import com.roombeat.app.source.spotify.SpotifyRemoteManager
import com.roombeat.app.sync.CalibrationProbeEngine
import com.roombeat.app.sync.CalibrationTransport
import com.roombeat.app.sync.FakeMonotonicClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CalibrationViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val fakeClock = FakeMonotonicClock(initialNanos = 100_000_000_000L)
    private lateinit var fakeSocket: FakeMulticastSocketWrapper
    private lateinit var multicastProbe: MulticastHealthProbe
    private lateinit var probeEngine: CalibrationProbeEngine
    private lateinit var viewModel: CalibrationViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeSocket = FakeMulticastSocketWrapper()
        multicastProbe = MulticastHealthProbe(
            sessionId = "sess-calib-test",
            deviceId = "host-test",
            socketWrapper = fakeSocket,
            ioDispatcher = testDispatcher,
            timeProvider = { fakeClock.nowMillis() }
        )
        probeEngine = CalibrationProbeEngine(
            isHost = true,
            clock = fakeClock,
            transport = CalibrationTransport { _, _ -> true },
            defaultDispatcher = testDispatcher,
            probeCount = 10,
            probeIntervalMs = 50L,
            probeTimeoutMs = 150L
        )
        viewModel = CalibrationViewModel(
            initialEngine = probeEngine,
            initialMulticastProbe = multicastProbe,
            clock = fakeClock,
            defaultDispatcher = testDispatcher,
            ioDispatcher = testDispatcher,
            totalDurationSeconds = 5,
            syncToleranceMs = 2.0
        )
    }

    @After
    fun tearDown() {
        probeEngine.close()
        multicastProbe.close()
        Dispatchers.resetMain()
    }

    @Test
    fun testInitialUiState() {
        val state = viewModel.uiState.value
        assertTrue(state.isHost)
        assertEquals(CalibrationStatus.IDLE, state.status)
        assertEquals(5, state.totalDurationSeconds)
        assertEquals(5, state.countdownRemainingSeconds)
        assertEquals(0.0f, state.calibrationProgress, 0.001f)
        assertEquals(0, state.currentProbeSequence)
        assertTrue(state.peers.isEmpty())
        assertFalse(state.isSyncLocked)
        assertFalse(state.hasMeasuredPeers)
        assertNull(state.syncLockStamp)
        assertNull(state.networkIntegrityPercent)
        assertFalse(state.canProceedToAudioSource)
        assertFalse(state.isMulticastBlocked)
        assertFalse(state.isRouterWarningVisible)
        assertEquals("--", state.formattedAverageOffset)
    }

    @Test
    fun testInitAsHostWithNoPeersEntersHonestSoloReadyMode() {
        viewModel.initAsHost(sessionId = "sess-solo", initialPeers = emptyList())

        val state = viewModel.uiState.value
        assertTrue(state.isHost)
        assertTrue(state.isSoloMode)
        assertEquals(CalibrationStatus.SOLO_READY, state.status)
        assertFalse(state.isSyncLocked)
        assertFalse(state.hasMeasuredPeers)
        assertNull(state.syncLockStamp)
        assertNull(state.networkIntegrityPercent)
        assertTrue(state.canProceedToAudioSource)
        assertTrue(state.canProceedToPlayback)
    }

    @Test
    fun testInitAsHostAndClientWithPeers() {
        viewModel.initAsHost(
            sessionId = "sess-host-xyz",
            initialPeers = listOf(
                PeerNode("peer-1", "Pixel 8 Pro", "192.168.1.101"),
                PeerNode("peer-2", "Galaxy S24", "192.168.1.102")
            )
        )

        var state = viewModel.uiState.value
        assertTrue(state.isHost)
        assertFalse(state.isSoloMode)
        assertEquals(CalibrationStatus.IDLE, state.status)
        assertEquals("sess-host-xyz", state.sessionId)
        assertEquals(2, state.peers.size)
        assertEquals(2, state.peerCount)
        assertFalse(state.canProceedToAudioSource)

        viewModel.initAsClient(
            sessionId = "sess-client-xyz",
            hostName = "Living Room"
        )

        state = viewModel.uiState.value
        assertFalse(state.isHost)
        assertEquals("sess-client-xyz", state.sessionId)
        assertEquals(CalibrationStatus.IDLE, state.status)
        assertFalse(state.canProceedToAudioSource)
    }

    @Test
    fun testCalibrationStartCountdownAndTelemetryUpdates() = runTest(testDispatcher) {
        val peer = PeerCalibrationUiModel("peer-alpha", "Pixel 7")
        viewModel.addOrUpdatePeer(peer)

        viewModel.startCalibration(listOf("peer-alpha"))

        var state = viewModel.uiState.value
        assertEquals(CalibrationStatus.CALIBRATING, state.status)
        assertEquals(5, state.countdownRemainingSeconds)
        assertFalse(state.canProceedToAudioSource)

        advanceTimeBy(1001L)
        state = viewModel.uiState.value
        assertEquals(4, state.countdownRemainingSeconds)

        advanceTimeBy(2001L)
        state = viewModel.uiState.value
        assertEquals(2, state.countdownRemainingSeconds)

        advanceUntilIdle()
        state = viewModel.uiState.value
        assertEquals(0, state.countdownRemainingSeconds)
    }

    @Test
    fun testTransitionToSyncLockedWhenOffsetCriteriaMet() = runTest(testDispatcher) {
        viewModel.initAsHost(
            sessionId = "sess-lock-test",
            initialPeers = listOf(PeerNode("peer-1", "Pixel 8", "192.168.1.10"))
        )

        viewModel.updatePeerMetrics(
            peerId = "peer-1",
            offsetMs = 0.3,
            rttMs = 4.2,
            jitterMs = 0.15,
            packetLossPercent = 2.0,
            samplesReceived = 20,
            totalProbes = 20
        )

        viewModel.evaluateSyncQuality()

        val state = viewModel.uiState.value
        assertEquals(CalibrationStatus.SYNC_LOCKED, state.status)
        assertTrue(state.isSyncLocked)
        assertTrue(state.hasMeasuredPeers)
        assertEquals(98, state.networkIntegrityPercent)
        assertNotNull(state.syncLockStamp)
        assertTrue(state.syncLockStamp!!.contains("Speakers synced"))
        assertTrue(state.syncLockStamp!!.contains("0.2ms"))
        assertTrue(state.canProceedToAudioSource)
        assertTrue(viewModel.proceedToAudioSource())
        assertTrue(state.peers[0].isLocked)
    }

    @Test
    fun testEvaluateSyncQualityDoesNotFakeLockWhenPeerHasNoMeasurements() {
        viewModel.initAsHost(
            sessionId = "sess-unmeasured",
            initialPeers = listOf(PeerNode("peer-1", "Pixel 8", "192.168.1.10"))
        )

        viewModel.evaluateSyncQuality()

        val state = viewModel.uiState.value
        assertEquals(CalibrationStatus.FAILED, state.status)
        assertFalse(state.isSyncLocked)
        assertFalse(state.hasMeasuredPeers)
        assertNull(state.syncLockStamp)
        assertNull(state.networkIntegrityPercent)
    }

    @Test
    fun testContinueSoloSkipsProbesWithoutFakeLock() {
        viewModel.initAsHost(sessionId = "sess-solo-skip")
        viewModel.skipCalibration()

        val state = viewModel.uiState.value
        assertEquals(CalibrationStatus.SOLO_READY, state.status)
        assertTrue(state.isSoloMode)
        assertFalse(state.isSyncLocked)
        assertTrue(state.canProceedToAudioSource)
        assertNull(state.syncLockStamp)
    }

    @Test
    fun testNavigationGatingCanProceedToAudioSource() {
        viewModel.initAsHost(
            sessionId = "sess-gate-test",
            initialPeers = listOf(PeerNode("p1", "Speaker 1", "192.168.1.10"))
        )

        // With uncalibrated peer -> blocked
        assertFalse(viewModel.uiState.value.canProceedToAudioSource)
        assertFalse(viewModel.proceedToAudioSource())

        // Multicast blocked -> blocked
        viewModel.setMulticastBlocked(true)
        assertFalse(viewModel.uiState.value.canProceedToAudioSource)

        // Clear multicast block and supply real passing measurement -> allowed
        viewModel.setMulticastBlocked(false)
        viewModel.updatePeerMetrics("p1", offsetMs = 0.4, rttMs = 3.0, jitterMs = 0.2, samplesReceived = 10, totalProbes = 10)
        viewModel.evaluateSyncQuality()
        assertTrue(viewModel.uiState.value.canProceedToAudioSource)

        // Client mode -> host only
        viewModel.initAsClient(sessionId = "sess-client-gate")
        viewModel.evaluateSyncQuality()
        assertFalse(viewModel.uiState.value.canProceedToAudioSource)
    }

    @Test
    fun testTransitionToMulticastBlockedWhenMulticastFails() = runTest(testDispatcher) {
        viewModel.initAsHost(sessionId = "sess-mc-fail")

        val blockedReport = RoomBeatPacket.MulticastProbeReport(
            deviceId = "client-isolated",
            sessionId = "sess-mc-fail",
            receivedCount = 2,
            totalSent = 10,
            receptionRate = 0.20,
            isBlocked = true
        )

        viewModel.handleIncomingPacket("client-isolated", blockedReport)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(CalibrationStatus.MULTICAST_BLOCKED, state.status)
        assertTrue(state.isMulticastBlocked)
        assertFalse(state.isSyncLocked)
        assertFalse(state.canProceedToAudioSource)
        assertFalse(viewModel.proceedToAudioSource())
    }

    @Test
    fun testPeerLifecycleJoinLeaveUpdateDuringCalibration() {
        viewModel.initAsHost(sessionId = "sess-peer-lifecycle")
        assertTrue(viewModel.uiState.value.peers.isEmpty())
        assertTrue(viewModel.uiState.value.isSoloMode)

        val peer1 = PeerCalibrationUiModel(
            peerId = "dev-1",
            deviceName = "Phone 1",
            offsetMs = 0.2,
            rttMs = 3.0,
            jitterMs = 0.1,
            samplesReceived = 5
        )
        viewModel.addOrUpdatePeer(peer1)
        assertEquals(1, viewModel.uiState.value.peers.size)
        assertFalse(viewModel.uiState.value.isSoloMode)
        assertEquals(0.2, viewModel.uiState.value.averageOffsetMs, 0.001)

        val peer2 = PeerCalibrationUiModel(
            peerId = "dev-2",
            deviceName = "Phone 2",
            offsetMs = 0.4,
            rttMs = 5.0,
            jitterMs = 0.3,
            samplesReceived = 5
        )
        viewModel.addOrUpdatePeer(peer2)
        assertEquals(2, viewModel.uiState.value.peers.size)
        assertEquals(0.3, viewModel.uiState.value.averageOffsetMs, 0.001)
        assertEquals(4.0, viewModel.uiState.value.averageRttMs, 0.001)

        viewModel.updatePeerMetrics(peerId = "dev-1", offsetMs = 0.1, rttMs = 2.8, jitterMs = 0.05, samplesReceived = 6)
        assertEquals(0.25, viewModel.uiState.value.averageOffsetMs, 0.001)

        viewModel.removePeer("dev-2")
        assertEquals(1, viewModel.uiState.value.peers.size)
        assertEquals(0.1, viewModel.uiState.value.averageOffsetMs, 0.001)

        viewModel.removePeer("dev-1")
        assertTrue(viewModel.uiState.value.peers.isEmpty())
        assertTrue(viewModel.uiState.value.isSoloMode)
        assertEquals(CalibrationStatus.SOLO_READY, viewModel.uiState.value.status)
    }

    @Test
    fun testClientModeHandlesIncomingCalibProbeAndResult() {
        viewModel.initAsClient(sessionId = "sess-client-probe", hostName = "Living Room")
        assertFalse(viewModel.uiState.value.isHost)

        val probe = RoomBeatPacket.CalibProbe(t0 = 55_000L)
        val handled = viewModel.handleIncomingPacket("host-1", probe)
        assertTrue(handled)
        assertEquals(55_000L, viewModel.uiState.value.lastPulseTimestamp)
        assertEquals(CalibrationStatus.CALIBRATING, viewModel.uiState.value.status)
        assertEquals(1, viewModel.uiState.value.currentProbeSequence)
        assertEquals(0, viewModel.uiState.value.countdownRemainingSeconds)
        assertTrue(viewModel.uiState.value.calibrationProgress > 0f)

        val result = RoomBeatPacket.CalibResult(offsetMs = 0.42, rttMs = 3.8, jitterMs = 0.18)
        assertTrue(viewModel.handleIncomingPacket("host-1", result))

        val state = viewModel.uiState.value
        assertEquals(CalibrationStatus.SYNC_LOCKED, state.status)
        assertTrue(state.isSyncLocked)
        assertTrue(state.hasMeasuredPeers)
        assertEquals(1.0f, state.calibrationProgress, 0.001f)
        assertEquals(0.42, state.averageOffsetMs, 0.001)
        assertNotNull(state.syncLockStamp)
        assertTrue(state.syncLockStamp!!.contains("0.2ms"))
    }

    @Test
    fun testLargeMonotonicClockOffsetStillLocksWhenJitterIsLow() {
        viewModel.initAsHost(
            sessionId = "sess-boot-clock-diff",
            initialPeers = listOf(PeerNode("peer-1", "Device 1", "192.168.1.10"))
        )

        // Two phones booted hours apart have a huge raw CLOCK_MONOTONIC offset that gets compensated
        viewModel.updatePeerMetrics(
            peerId = "peer-1",
            offsetMs = 28_800_000.0,
            rttMs = 4.0,
            jitterMs = 0.8,
            packetLossPercent = 0.0,
            samplesReceived = 50,
            totalProbes = 50
        )

        viewModel.evaluateSyncQuality()

        val state = viewModel.uiState.value
        assertEquals(CalibrationStatus.SYNC_LOCKED, state.status)
        assertTrue(state.isSyncLocked)
        assertTrue(state.canProceedToAudioSource)
        assertTrue(state.peers[0].isLocked)
        assertTrue(state.syncLockStamp!!.contains("0.8ms"))

        // Client also locks when receiving the compensated result with low jitter
        viewModel.initAsClient(sessionId = "sess-boot-clock-diff", hostName = "Host")
        viewModel.handleIncomingPacket(
            "host",
            RoomBeatPacket.CalibResult(offsetMs = 28_800_000.0, rttMs = 4.0, jitterMs = 0.8)
        )
        assertEquals(CalibrationStatus.SYNC_LOCKED, viewModel.uiState.value.status)
        assertTrue(viewModel.uiState.value.isSyncLocked)
        assertEquals(28_800_000.0, viewModel.uiState.value.averageOffsetMs, 0.001)
    }

    @Test
    fun testHostBroadcastsCalibResultEvenWhenOffsetExceedsTolerance() = runTest(testDispatcher) {
        val dispatched = mutableListOf<Pair<String, RoomBeatPacket>>()
        val localEngine = CalibrationProbeEngine(
            isHost = true,
            clock = fakeClock,
            transport = CalibrationTransport { peerId, packet ->
                dispatched.add(peerId to packet)
                true
            },
            defaultDispatcher = testDispatcher,
            probeCount = 1,
            probeIntervalMs = 0L,
            probeTimeoutMs = 50L
        )
        val localVm = CalibrationViewModel(
            initialEngine = localEngine,
            initialMulticastProbe = multicastProbe,
            clock = fakeClock,
            defaultDispatcher = testDispatcher,
            ioDispatcher = testDispatcher
        )
        localVm.initAsHost(
            sessionId = "sess-out-of-tol",
            initialPeers = listOf(PeerNode("peer-1", "Device 1", "192.168.1.5"))
        )

        // Dispatch a probe and return an echo with high jitter (>5ms)
        val job = localEngine.startCalibrationBurst("peer-1")
        testDispatcher.scheduler.runCurrent()
        val sentProbe = dispatched.first().second as RoomBeatPacket.CalibProbe
        fakeClock.advanceMillis(10L)
        localEngine.handleIncomingPacket(
            "peer-1",
            RoomBeatPacket.CalibEcho(t0 = sentProbe.t0, t1 = sentProbe.t0 + 10_000L, t2 = sentProbe.t0 + 10_500L)
        )
        advanceUntilIdle()
        job.join()

        localVm.updatePeerMetrics(
            peerId = "peer-1",
            offsetMs = 4.5,
            rttMs = 45.0,
            jitterMs = 6.2,
            packetLossPercent = 10.0,
            samplesReceived = 10,
            totalProbes = 10
        )
        localVm.evaluateSyncQuality()

        assertEquals(CalibrationStatus.FAILED, localVm.uiState.value.status)
        assertTrue(
            "Host must still send CalibResult so client exits CALIBRATING state",
            dispatched.any { it.first == "peer-1" && it.second is RoomBeatPacket.CalibResult }
        )
        localEngine.close()
    }

    @Test
    fun testCalibrationFailsWhenOffsetExceedsTolerance() {
        viewModel.initAsHost(
            sessionId = "sess-fail-tolerance",
            initialPeers = listOf(PeerNode("peer-lag", "Slow Device", "192.168.1.50"))
        )

        viewModel.updatePeerMetrics(
            peerId = "peer-lag",
            offsetMs = 4.5,
            rttMs = 45.0,
            jitterMs = 6.2,
            packetLossPercent = 10.0,
            samplesReceived = 10,
            totalProbes = 10
        )

        viewModel.evaluateSyncQuality()

        val state = viewModel.uiState.value
        assertEquals(CalibrationStatus.FAILED, state.status)
        assertFalse(state.isSyncLocked)
        assertFalse(state.canProceedToAudioSource)
        assertNull(state.syncLockStamp)
        assertEquals(90, state.networkIntegrityPercent)
    }

    @Test
    fun testRouterWarningModalToggle() {
        assertFalse(viewModel.uiState.value.isRouterWarningVisible)
        viewModel.showRouterWarning(true)
        assertTrue(viewModel.uiState.value.isRouterWarningVisible)
        viewModel.showRouterWarning(false)
        assertFalse(viewModel.uiState.value.isRouterWarningVisible)
    }

    @Test
    fun testSpotifyPreWarmInitiatedDuringCalibrationWhenSourceIsSpotify() = runTest(testDispatcher) {
        val fakeConnector = FakeSpotifyConnector(isInstalled = true, autoRespondConnected = true)
        val spotifyManager = SpotifyRemoteManager(
            clientId = "test-client",
            connector = fakeConnector,
            dispatcher = testDispatcher
        )

        viewModel.initAsHost("sess-spotify-test")
        viewModel.bindSpotifyRemote(spotifyManager, isSpotifySource = true)

        assertTrue(viewModel.isSpotifySource)
        assertFalse(spotifyManager.isConnected)
        assertFalse(viewModel.uiState.value.isSpotifyWarmed)

        viewModel.startCalibration()
        advanceUntilIdle()

        assertTrue(spotifyManager.isConnected)
        assertTrue(viewModel.uiState.value.isSpotifyWarmed)
        assertEquals(1, fakeConnector.connectCallCount)

        spotifyManager.close()
    }

    @Test
    fun testSpotifyPreWarmNotInitiatedWhenSourceIsNotSpotify() = runTest(testDispatcher) {
        val fakeConnector = FakeSpotifyConnector(isInstalled = true, autoRespondConnected = true)
        val spotifyManager = SpotifyRemoteManager(
            clientId = "test-client",
            connector = fakeConnector,
            dispatcher = testDispatcher
        )

        viewModel.initAsHost("sess-no-spotify")
        viewModel.bindSpotifyRemote(spotifyManager, isSpotifySource = false)

        viewModel.startCalibration()
        advanceUntilIdle()

        assertFalse(spotifyManager.isConnected)
        assertFalse(viewModel.uiState.value.isSpotifyWarmed)
        assertEquals(0, fakeConnector.connectCallCount)

        spotifyManager.close()
    }
}
