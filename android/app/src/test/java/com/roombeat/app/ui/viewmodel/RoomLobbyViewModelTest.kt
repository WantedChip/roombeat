package com.roombeat.app.ui.viewmodel

import com.roombeat.app.network.discovery.DiscoveredRoom
import com.roombeat.app.session.PeerNode
import com.roombeat.app.session.PeerSessionManager
import com.roombeat.app.session.QrMatrixGenerator
import com.roombeat.app.session.QrSessionPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
class RoomLobbyViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var viewModel: RoomLobbyViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        viewModel = RoomLobbyViewModel()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testInitialUiState() {
        val state = viewModel.uiState.value
        assertTrue(state.isHost)
        assertFalse(state.isConnected)
        assertFalse(state.isQrModalVisible)
        assertEquals("", state.localIp)
        assertEquals(JoinRoomState.IDLE, state.joinState)
        assertEquals(1.0f, state.masterVolume, 0.001f)
        assertTrue(state.peers.isEmpty())
        assertTrue(state.discoveredRooms.isEmpty())
        assertFalse(state.canProceed)
    }

    @Test
    fun testInitAsHostEmitsExpectedState() = runTest(testDispatcher) {
        viewModel.initAsHost(
            pin = "849201",
            ip = "192.168.1.100",
            port = 8080,
            sessionId = "sess-host-alpha",
            hostName = "Studio Phone"
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isHost)
        assertTrue(state.isConnected)
        assertTrue(state.isNetworkAvailable)
        assertNull(state.networkHintMessage)
        assertEquals("849201", state.roomPin)
        assertEquals("192.168.1.100", state.localIp)
        assertEquals(8080, state.port)
        assertEquals("sess-host-alpha", state.sessionId)
        assertEquals("Studio Phone", state.hostName)
        assertNotNull(state.qrPayload)
        assertEquals("849201", state.qrPayload?.code)
        assertEquals("192.168.1.100", state.qrPayload?.host)
        assertNotNull(state.qrMatrix)
        assertTrue(state.canProceed)
    }

    @Test
    fun testInitAsHostWithNullOrLoopbackIpDoesNotFallbackToLoopback() = runTest(testDispatcher) {
        viewModel.initAsHost(
            pin = "849201",
            ip = null,
            port = 8080,
            sessionId = "sess-offline"
        )
        advanceUntilIdle()

        var state = viewModel.uiState.value
        assertFalse(state.isNetworkAvailable)
        assertFalse(state.isConnected)
        assertEquals("", state.localIp)
        assertNull(state.qrPayload)
        assertNotNull(state.networkHintMessage)
        assertTrue(state.canProceed) // Host can still test solo

        viewModel.initAsHost(
            pin = "849201",
            ip = "127.0.0.1",
            port = 8080,
            sessionId = "sess-loopback"
        )
        advanceUntilIdle()

        state = viewModel.uiState.value
        assertFalse(state.isNetworkAvailable)
        assertEquals("", state.localIp)
        assertNull(state.qrPayload)
    }

    @Test
    fun testInitAsJoinLobbyDefaultsToScanningDisconnectedState() {
        viewModel.initAsJoinLobby(isNetworkAvailable = true, localIp = "192.168.1.42")

        val state = viewModel.uiState.value
        assertFalse(state.isHost)
        assertFalse(state.isConnected)
        assertEquals(JoinRoomState.SCANNING, state.joinState)
        assertTrue(state.isScanning)
        assertTrue(state.isNetworkAvailable)
        assertEquals("", state.roomPin)
        assertEquals("", state.hostName)
        assertFalse(state.canProceed)
    }

    @Test
    fun testInitAsJoinLobbyWhenOfflineShowsHint() {
        viewModel.initAsJoinLobby(isNetworkAvailable = false, localIp = null)

        val state = viewModel.uiState.value
        assertFalse(state.isHost)
        assertFalse(state.isConnected)
        assertFalse(state.isScanning)
        assertFalse(state.isNetworkAvailable)
        assertEquals(JoinRoomState.IDLE, state.joinState)
        assertNotNull(state.networkHintMessage)
    }

    @Test
    fun testDiscoveredRoomsFilterOutLoopbackAddresses() {
        val validRoom = DiscoveredRoom(
            serviceName = "RoomBeat-abc",
            hostAddress = "192.168.1.50",
            port = 8080,
            sessionId = "abc",
            roomPin = "123456"
        )
        val loopbackRoom = DiscoveredRoom(
            serviceName = "RoomBeat-bad",
            hostAddress = "127.0.0.1",
            port = 8080,
            sessionId = "bad",
            roomPin = "654321"
        )

        viewModel.setDiscoveredRooms(listOf(validRoom, loopbackRoom))

        assertEquals(1, viewModel.uiState.value.discoveredRooms.size)
        assertEquals("192.168.1.50", viewModel.uiState.value.discoveredRooms.first().hostAddress)
    }

    @Test
    fun testJoinDiscoveredRoomSetsConnectingAndInvokesCallback() {
        var requested: DiscoveredRoom? = null
        viewModel.onJoinRoomRequested = { requested = it }

        val room = DiscoveredRoom(
            serviceName = "RoomBeat-living",
            hostAddress = "192.168.1.25",
            port = 8080,
            sessionId = "living",
            roomPin = "445566"
        )
        viewModel.initAsJoinLobby(isNetworkAvailable = true, localIp = "192.168.1.40")
        viewModel.joinDiscoveredRoom(room)

        assertEquals(JoinRoomState.CONNECTING, viewModel.uiState.value.joinState)
        assertEquals(room, requested)
    }

    @Test
    fun testJoinByPinValidatesAndDispatches() {
        var requestedPin: String? = null
        viewModel.onJoinByPinRequested = { requestedPin = it }
        viewModel.initAsJoinLobby(isNetworkAvailable = true, localIp = "192.168.1.40")

        viewModel.joinByPin("123")
        assertEquals(JoinRoomState.ERROR, viewModel.uiState.value.joinState)
        assertNull(requestedPin)

        viewModel.joinByPin("123 456")
        assertEquals(JoinRoomState.CONNECTING, viewModel.uiState.value.joinState)
        assertEquals("123456", requestedPin)
        assertEquals("123456", viewModel.uiState.value.pinInput)
    }

    @Test
    fun testHandleQrCodeScannedRejectsLoopbackAndAcceptsValidLan() {
        var requestedPayload: QrSessionPayload? = null
        viewModel.onJoinByQrRequested = { requestedPayload = it }
        viewModel.initAsJoinLobby(isNetworkAvailable = true, localIp = "192.168.1.40")

        val badQr = QrMatrixGenerator.encodeSessionPayload(
            QrSessionPayload(code = "123456", host = "127.0.0.1", port = 8080, session = "bad")
        )
        viewModel.handleQrCodeScanned(badQr, null)
        assertEquals(JoinRoomState.ERROR, viewModel.uiState.value.joinState)
        assertNull(requestedPayload)

        val goodPayload = QrSessionPayload(code = "654321", host = "192.168.1.88", port = 8080, session = "good")
        val goodQr = QrMatrixGenerator.encodeSessionPayload(goodPayload)
        viewModel.handleQrCodeScanned(goodQr, null)
        assertEquals(JoinRoomState.CONNECTING, viewModel.uiState.value.joinState)
        assertEquals(goodPayload, requestedPayload)
    }

    @Test
    fun testUpdatePinInputStripsNonDigitsAndClearsError() {
        viewModel.initAsJoinLobby(isNetworkAvailable = true, localIp = "192.168.1.40")
        viewModel.setJoinError("Invalid code")
        assertEquals(JoinRoomState.ERROR, viewModel.uiState.value.joinState)

        viewModel.updatePinInput("12a34-5678")
        assertEquals("123456", viewModel.uiState.value.pinInput)
        assertNull(viewModel.uiState.value.joinErrorMessage)
        assertEquals(JoinRoomState.SCANNING, viewModel.uiState.value.joinState)
    }

    @Test
    fun testInitAsClientEmitsExpectedState() = runTest(testDispatcher) {
        viewModel.initAsClient(
            hostIp = "192.168.1.105",
            port = 8081,
            pin = "654321",
            sessionId = "sess-client-beta",
            hostName = "Living Room"
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isHost)
        assertTrue(state.isConnected)
        assertEquals(JoinRoomState.JOINED, state.joinState)
        assertEquals("654321", state.roomPin)
        assertEquals("192.168.1.105", state.localIp)
        assertEquals(8081, state.port)
        assertEquals("sess-client-beta", state.sessionId)
        assertEquals("Living Room", state.hostName)
        assertFalse(state.canProceed)
    }

    @Test
    fun testUpdateLocalNetworkGeneratesQrOnceWifiTurnsOn() {
        viewModel.initAsHost(pin = "778899", ip = null, port = 8080, sessionId = "s-net")
        assertNull(viewModel.uiState.value.qrPayload)
        assertFalse(viewModel.uiState.value.isNetworkAvailable)

        viewModel.updateLocalNetwork(ip = "192.168.43.1", port = 8082)
        val state = viewModel.uiState.value
        assertTrue(state.isNetworkAvailable)
        assertTrue(state.isConnected)
        assertEquals("192.168.43.1", state.localIp)
        assertEquals(8082, state.port)
        assertNotNull(state.qrPayload)
        assertEquals("192.168.43.1", state.qrPayload?.host)
    }

    @Test
    fun testQrModalVisibilityToggle() {
        assertFalse(viewModel.uiState.value.isQrModalVisible)
        viewModel.setQrModalVisible(true)
        assertTrue(viewModel.uiState.value.isQrModalVisible)
        viewModel.setQrModalVisible(false)
        assertFalse(viewModel.uiState.value.isQrModalVisible)
    }

    @Test
    fun testPeerMuteToggleUpdatesState() = runTest(testDispatcher) {
        val manager = PeerSessionManager(
            isHost = true,
            sessionId = "sess-1",
            roomPin = "123456",
            scope = this
        )
        manager.registerPeer(PeerNode(id = "p-1", name = "Device 1", ip = "192.168.1.5", isMuted = false))

        viewModel.initAsHost(
            pin = "123456",
            ip = "192.168.1.1",
            port = 8080,
            sessionId = "sess-1",
            manager = manager
        )
        advanceUntilIdle()

        viewModel.togglePeerMute("p-1")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.peers.first().isMuted)

        viewModel.togglePeerMute("p-1")
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.peers.first().isMuted)
    }

    @Test
    fun testPeerVolumeAdjustmentUpdatesState() = runTest(testDispatcher) {
        val manager = PeerSessionManager(
            isHost = true,
            sessionId = "sess-vol",
            roomPin = "112233",
            scope = this
        )
        manager.registerPeer(PeerNode(id = "p-vol", name = "Speaker 1", ip = "192.168.1.6", volume = 1.0f))

        viewModel.initAsHost(
            pin = "112233",
            ip = "192.168.1.1",
            port = 8080,
            sessionId = "sess-vol",
            manager = manager
        )
        advanceUntilIdle()

        viewModel.setPeerVolume("p-vol", 0.65f)
        advanceUntilIdle()
        assertEquals(0.65f, viewModel.uiState.value.peers.first().volume, 0.001f)

        viewModel.setPeerVolume("p-vol", 3.0f)
        advanceUntilIdle()
        assertEquals(2.0f, viewModel.uiState.value.peers.first().volume, 0.001f)
    }

    @Test
    fun testMasterVolumeAdjustmentUpdatesState() = runTest(testDispatcher) {
        val manager = PeerSessionManager(
            isHost = true,
            sessionId = "sess-mv",
            roomPin = "334455",
            scope = this
        )
        viewModel.initAsHost(
            pin = "334455",
            ip = "192.168.1.1",
            port = 8080,
            sessionId = "sess-mv",
            manager = manager
        )
        advanceUntilIdle()

        viewModel.setMasterVolume(0.42f)
        advanceUntilIdle()
        assertEquals(0.42f, viewModel.uiState.value.masterVolume, 0.001f)
    }

    @Test
    fun testKickPeerRemovesFromActiveList() = runTest(testDispatcher) {
        val manager = PeerSessionManager(
            isHost = true,
            sessionId = "sess-kick",
            roomPin = "556677",
            scope = this
        )
        manager.registerPeer(PeerNode(id = "p-bad", name = "Speaker A", ip = "10.0.0.9"))
        manager.registerPeer(PeerNode(id = "p-good", name = "Speaker B", ip = "10.0.0.10"))

        viewModel.initAsHost(
            pin = "556677",
            ip = "10.0.0.1",
            port = 8080,
            sessionId = "sess-kick",
            manager = manager
        )
        advanceUntilIdle()

        viewModel.kickPeer("p-bad")
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.peers.size)
        assertEquals("p-good", viewModel.uiState.value.peers.first().id)
    }

    @Test
    fun testProceedToSourceSelectionConditions() {
        assertFalse(viewModel.proceedToSourceSelection())

        viewModel.initAsHost("123456", "192.168.1.1", 8080, "s1")
        assertTrue(viewModel.proceedToSourceSelection())

        viewModel.initAsClient("192.168.1.1", 8080, "123456", "s1")
        assertFalse(viewModel.proceedToSourceSelection())
    }

    @Test
    fun testLeaveRoomTerminatesSession() = runTest(testDispatcher) {
        viewModel.initAsHost("123456", "192.168.1.1", 8080, "s1")
        assertTrue(viewModel.uiState.value.isConnected)

        viewModel.leaveRoom()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isConnected)
        assertTrue(viewModel.uiState.value.peers.isEmpty())
        assertEquals("Left room", viewModel.uiState.value.currentStatusText)
    }
}
