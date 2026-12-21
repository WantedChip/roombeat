package com.roombeat.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.source.AudioTrackInfo
import com.roombeat.app.source.capture.InstalledMediaApp
import com.roombeat.app.source.local.AudioMetadataExtractor
import com.roombeat.app.source.local.rememberLocalAudioFilePicker
import com.roombeat.app.source.spotify.SpotifyAuthState
import com.roombeat.app.source.spotify.SpotifyConstants
import com.roombeat.app.source.spotify.SpotifyRemoteManager
import com.roombeat.app.source.spotify.isConnected
import com.roombeat.app.source.spotify.isConnecting
import com.roombeat.app.source.spotify.isError
import com.roombeat.app.ui.components.BeaconStatus
import com.roombeat.app.ui.components.CaptureConsentDialog
import com.roombeat.app.ui.components.CaptureConsentDialogMode
import com.roombeat.app.ui.components.QuickLaunchDrawer
import com.roombeat.app.ui.components.RecessedPanel
import com.roombeat.app.ui.components.SpotifyGuidanceDialog
import com.roombeat.app.ui.components.StatusBeacon
import com.roombeat.app.ui.components.TactileButtonVariant
import com.roombeat.app.ui.components.TactileKeycapButton
import com.roombeat.app.ui.theme.BorderActive
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.ChassisBase
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SignalOrange
import com.roombeat.app.ui.theme.SpotifyGreen
import com.roombeat.app.ui.theme.SurfaceElevated
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextDim
import com.roombeat.app.ui.theme.TextMuted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Choose Music screen letting the host pick Local Music, Other Apps, or Spotify.
 */
@Composable
fun SourceMethodScreen(
    onNavigateBack: () -> Unit,
    onProceedToPlayback: (AudioTrackInfo) -> Unit,
    modifier: Modifier = Modifier,
    initialTrackInfo: AudioTrackInfo? = null,
    metadataExtractor: AudioMetadataExtractor = remember { AudioMetadataExtractor.DEFAULT },
    spotifyRemoteManager: SpotifyRemoteManager = remember { SpotifyRemoteManager.DEFAULT },
    onProceedToSpotify: (() -> Unit)? = null,
    onStartSystemCapture: (() -> Unit)? = null,
    onStopSystemCapture: (() -> Unit)? = null,
    onProceedWithCapture: (() -> Unit)? = null,
    isCaptureActive: Boolean = false,
    captureStatusMessage: String? = null,
    installedMediaApps: List<InstalledMediaApp> = emptyList(),
    onOpenCaptureApp: ((InstalledMediaApp) -> Unit)? = null,
    onSelectedTrackChanged: ((AudioTrackInfo) -> Unit)? = null,
    onSpotifySelected: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedTrack by remember(initialTrackInfo) { mutableStateOf(initialTrackInfo) }
    var isExtracting by remember { mutableStateOf(false) }

    val spotifyAuthState by spotifyRemoteManager.authState.collectAsState()
    var guidanceError by remember { mutableStateOf<SpotifyAuthState.Error?>(null) }
    var showCaptureConsent by remember { mutableStateOf(false) }
    var showQuickLaunch by remember { mutableStateOf(false) }

    val filePicker = rememberLocalAudioFilePicker(
        onAudioFileSelected = { uri ->
            isExtracting = true
            coroutineScope.launch(Dispatchers.IO) {
                val trackInfo = metadataExtractor.extractFromUri(context, uri)
                withContext(Dispatchers.Main) {
                    selectedTrack = trackInfo
                    isExtracting = false
                    onSelectedTrackChanged?.invoke(trackInfo)
                }
            }
        }
    )

    SourceMethodContent(
        selectedTrack = selectedTrack,
        isExtracting = isExtracting,
        spotifyAuthState = spotifyAuthState,
        isSpotifyConfigured = SpotifyConstants.isClientIdConfigured,
        isCaptureActive = isCaptureActive,
        captureStatusMessage = captureStatusMessage,
        hasMediaApps = installedMediaApps.isNotEmpty(),
        onNavigateBack = onNavigateBack,
        onLaunchFilePicker = { filePicker.launch() },
        onProceedToPlayback = onProceedToPlayback,
        onRequestSystemCapture = { showCaptureConsent = true },
        onStopSystemCapture = onStopSystemCapture,
        onProceedWithCapture = onProceedWithCapture,
        onOpenQuickLaunch = { showQuickLaunch = true },
        onConnectSpotify = {
            onSpotifySelected?.invoke()
            spotifyRemoteManager.initiateWarmUp(context)
        },
        onProceedToSpotify = {
            onSpotifySelected?.invoke()
            onProceedToSpotify?.invoke()
        },
        onShowSpotifyGuidance = { error -> guidanceError = error },
        modifier = modifier
    )

    CaptureConsentDialog(
        isOpen = showCaptureConsent,
        mode = CaptureConsentDialogMode.EXPLANATION,
        onConfirm = {
            showCaptureConsent = false
            onStartSystemCapture?.invoke()
        },
        onDismiss = { showCaptureConsent = false }
    )

    QuickLaunchDrawer(
        isOpen = showQuickLaunch,
        apps = installedMediaApps,
        isCaptureActive = isCaptureActive,
        onAppSelected = { app ->
            onOpenCaptureApp?.invoke(app)
        },
        onDismiss = { showQuickLaunch = false },
        onNavigateToLocalStorage = {
            showQuickLaunch = false
            filePicker.launch()
        }
    )

    guidanceError?.let { error ->
        SpotifyGuidanceDialog(
            error = error,
            onDismiss = { guidanceError = null },
            onRetry = {
                guidanceError = null
                spotifyRemoteManager.initiateWarmUp(context)
            },
            onSelectSystemCapture = if (onStartSystemCapture != null) {
                {
                    guidanceError = null
                    showCaptureConsent = true
                }
            } else null
        )
    }
}

@Composable
fun SourceMethodContent(
    selectedTrack: AudioTrackInfo?,
    isExtracting: Boolean,
    onNavigateBack: () -> Unit,
    onLaunchFilePicker: () -> Unit,
    onProceedToPlayback: (AudioTrackInfo) -> Unit,
    modifier: Modifier = Modifier,
    spotifyAuthState: SpotifyAuthState = SpotifyAuthState.Disconnected,
    isSpotifyConfigured: Boolean = SpotifyConstants.isClientIdConfigured,
    isCaptureActive: Boolean = false,
    captureStatusMessage: String? = null,
    hasMediaApps: Boolean = false,
    onRequestSystemCapture: () -> Unit = {},
    onStopSystemCapture: (() -> Unit)? = null,
    onProceedWithCapture: (() -> Unit)? = null,
    onOpenQuickLaunch: () -> Unit = {},
    onConnectSpotify: () -> Unit = {},
    onProceedToSpotify: () -> Unit = {},
    onShowSpotifyGuidance: (SpotifyAuthState.Error) -> Unit = {}
) {
    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("source_method_screen"),
        color = ChassisBase
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Non-colliding Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TactileKeycapButton(
                    onClick = onNavigateBack,
                    variant = TactileButtonVariant.SURFACE,
                    cornerRadius = 10.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("source_cancel_button")
                ) {
                    Text(text = "Back", maxLines = 1, softWrap = false)
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Choose Music",
                        style = RoomBeatTheme.typography.headingMd,
                        color = TextBone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Pick where your music plays from",
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 12.sp,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.size(48.dp))
            }

            // Music Source Cards
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                item {
                    LocalMusicCard(
                        selectedTrack = selectedTrack,
                        isExtracting = isExtracting,
                        onLaunchFilePicker = onLaunchFilePicker,
                        onProceedToPlayback = onProceedToPlayback
                    )
                }

                item {
                    OtherAppsCard(
                        isCaptureActive = isCaptureActive,
                        statusMessage = captureStatusMessage,
                        hasMediaApps = hasMediaApps,
                        onStartCapture = onRequestSystemCapture,
                        onStopCapture = onStopSystemCapture,
                        onContinue = onProceedWithCapture,
                        onOpenApps = onOpenQuickLaunch
                    )
                }

                item {
                    SpotifyCard(
                        authState = spotifyAuthState,
                        isConfigured = isSpotifyConfigured,
                        onConnectSpotify = onConnectSpotify,
                        onProceedToSpotify = onProceedToSpotify,
                        onShowGuidance = onShowSpotifyGuidance
                    )
                }
            }

            // Clean Footer Note
            RecessedPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                cornerRadius = 10.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Music stays on your local Wi-Fi — nothing is uploaded.",
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 12.sp,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LocalMusicCard(
    selectedTrack: AudioTrackInfo?,
    isExtracting: Boolean,
    onLaunchFilePicker: () -> Unit,
    onProceedToPlayback: (AudioTrackInfo) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("module_01_card"),
        shape = RoundedCornerShape(16.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, if (selectedTrack != null) SignalOrange.copy(alpha = 0.7f) else BorderMilled)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Local Music",
                    style = RoomBeatTheme.typography.headingMd,
                    color = TextBone
                )
                StatusBeacon(
                    status = BeaconStatus.LOCKED,
                    label = if (selectedTrack != null) "Selected" else "Ready",
                    size = 7.dp
                )
            }

            Text(
                text = "Play songs saved on your phone in full quality.",
                fontFamily = GeneralSansFontFamily,
                fontSize = 13.sp,
                color = TextMuted
            )

            if (selectedTrack == null) {
                Text(
                    text = "Supports MP3, FLAC, WAV, M4A, AAC, and OGG",
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 12.sp,
                    color = TextDim
                )

                TactileKeycapButton(
                    onClick = onLaunchFilePicker,
                    variant = TactileButtonVariant.PRIMARY,
                    cornerRadius = 12.dp,
                    enabled = !isExtracting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("module_01_select_file_button")
                ) {
                    Text(
                        text = if (isExtracting) "Loading song…" else "Choose a Song",
                        maxLines = 1,
                        softWrap = false
                    )
                }
            } else {
                TrackMetadataCard(
                    track = selectedTrack,
                    modifier = Modifier.testTag("module_01_track_info")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TactileKeycapButton(
                        onClick = onLaunchFilePicker,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(text = "Change", maxLines = 1, softWrap = false)
                    }

                    TactileKeycapButton(
                        onClick = { onProceedToPlayback(selectedTrack) },
                        variant = TactileButtonVariant.PRIMARY,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .weight(1.5f)
                            .height(48.dp)
                            .testTag("module_01_proceed_button")
                    ) {
                        Text(text = "Continue", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackMetadataCard(
    track: AudioTrackInfo,
    modifier: Modifier = Modifier
) {
    RecessedPanel(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 12.dp,
        contentPadding = PaddingValues(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val artworkBitmap = remember(track.artworkBytes) {
                    track.artworkBytes?.let { bytes ->
                        runCatching {
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }.getOrNull()
                    }
                }

                if (artworkBitmap != null) {
                    Image(
                        bitmap = artworkBitmap,
                        contentDescription = "Album artwork",
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, BorderMilled, RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .background(SurfaceElevated, RoundedCornerShape(8.dp))
                            .border(1.dp, BorderMilled, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "♫",
                            fontSize = 22.sp,
                            color = SignalOrange,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = track.displayName,
                        style = RoomBeatTheme.typography.headingMd.copy(fontSize = 16.sp),
                        color = TextBone,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist ?: "Unknown artist",
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 13.sp,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!track.album.isNullOrBlank()) {
                        Text(
                            text = track.album,
                            fontFamily = GeneralSansFontFamily,
                            fontSize = 12.sp,
                            color = TextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InfoChip(label = track.formatBadge, highlight = true)
                InfoChip(label = track.formattedDuration)
                if (track.fileSizeBytes > 0) {
                    InfoChip(label = track.formattedFileSize)
                }
            }
        }
    }
}

@Composable
private fun InfoChip(
    label: String,
    highlight: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (highlight) SignalOrange.copy(alpha = 0.14f) else SurfaceElevated,
        border = BorderStroke(1.dp, if (highlight) SignalOrange.copy(alpha = 0.5f) else BorderMilled)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            fontFamily = GeneralSansFontFamily,
            fontSize = 11.sp,
            color = if (highlight) SignalOrange else TextBone,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun OtherAppsCard(
    isCaptureActive: Boolean,
    statusMessage: String?,
    hasMediaApps: Boolean,
    onStartCapture: () -> Unit,
    onStopCapture: (() -> Unit)?,
    onContinue: (() -> Unit)?,
    onOpenApps: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("module_02_card"),
        shape = RoundedCornerShape(16.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, if (isCaptureActive) SyncGreen else BorderMilled)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Other Apps",
                    style = RoomBeatTheme.typography.headingMd,
                    color = TextBone
                )
                StatusBeacon(
                    status = if (isCaptureActive) BeaconStatus.LOCKED else BeaconStatus.IDLE,
                    label = if (isCaptureActive) "Sharing" else "Ready",
                    size = 7.dp
                )
            }

            Text(
                text = "Share audio playing in YouTube, SoundCloud, VLC, and other music apps.",
                fontFamily = GeneralSansFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = TextMuted
            )

            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage,
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 12.sp,
                    color = if (isCaptureActive) SyncGreen else SyncAmber
                )
            }

            if (isCaptureActive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onStopCapture != null) {
                        TactileKeycapButton(
                            onClick = onStopCapture,
                            variant = TactileButtonVariant.DESTRUCTIVE,
                            cornerRadius = 12.dp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Stop", maxLines = 1, softWrap = false)
                        }
                    }
                    if (hasMediaApps) {
                        TactileKeycapButton(
                            onClick = onOpenApps,
                            variant = TactileButtonVariant.SURFACE,
                            cornerRadius = 12.dp,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Open App", maxLines = 1, softWrap = false)
                        }
                    }
                    if (onContinue != null) {
                        TactileKeycapButton(
                            onClick = onContinue,
                            variant = TactileButtonVariant.PRIMARY,
                            cornerRadius = 12.dp,
                            modifier = Modifier
                                .weight(1.3f)
                                .height(48.dp)
                        ) {
                            Text("Continue", maxLines = 1, softWrap = false)
                        }
                    }
                }
            } else {
                TactileKeycapButton(
                    onClick = onStartCapture,
                    variant = TactileButtonVariant.SURFACE,
                    cornerRadius = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text("Share App Audio", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun SpotifyCard(
    authState: SpotifyAuthState,
    isConfigured: Boolean,
    onConnectSpotify: () -> Unit,
    onProceedToSpotify: () -> Unit,
    onShowGuidance: (SpotifyAuthState.Error) -> Unit
) {
    val isConnected = authState.isConnected
    val isConnecting = authState.isConnecting
    val isError = authState.isError

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("module_03_card"),
        shape = RoundedCornerShape(16.dp),
        color = SurfacePanel,
        border = BorderStroke(
            1.dp,
            when {
                isConnected -> SpotifyGreen
                isConnecting -> BorderActive
                else -> BorderMilled
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Spotify",
                    style = RoomBeatTheme.typography.headingMd,
                    color = TextBone
                )
                StatusBeacon(
                    status = when {
                        !isConfigured -> BeaconStatus.IDLE
                        isConnected -> BeaconStatus.LOCKED
                        isConnecting -> BeaconStatus.CALIBRATING
                        isError -> BeaconStatus.ERROR
                        else -> BeaconStatus.IDLE
                    },
                    label = when {
                        !isConfigured -> "Setup needed"
                        isConnected -> "Connected"
                        isConnecting -> "Connecting…"
                        isError -> "Needs help"
                        else -> "Ready"
                    },
                    size = 7.dp
                )
            }

            Text(
                text = if (isConfigured) {
                    "Play Spotify tracks together with synced controls across every phone."
                } else {
                    "Direct Spotify control isn't set up in this build yet. You can still share Spotify audio using Other Apps above."
                },
                fontFamily = GeneralSansFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = TextMuted
            )

            when {
                !isConfigured -> {
                    TactileKeycapButton(
                        onClick = {},
                        enabled = false,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("Use Other Apps for Spotify", maxLines = 1, softWrap = false)
                    }
                }
                isConnected -> {
                    TactileKeycapButton(
                        onClick = onProceedToSpotify,
                        variant = TactileButtonVariant.PRIMARY,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("module_03_proceed_button")
                    ) {
                        Text("Continue with Spotify", maxLines = 1, softWrap = false)
                    }
                }
                isConnecting -> {
                    TactileKeycapButton(
                        onClick = {},
                        enabled = false,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("module_03_warming_button")
                    ) {
                        Text("Connecting to Spotify…", maxLines = 1, softWrap = false)
                    }
                }
                isError -> {
                    TactileKeycapButton(
                        onClick = { onShowGuidance(authState as SpotifyAuthState.Error) },
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("module_03_error_button")
                    ) {
                        Text("Fix Spotify Connection", maxLines = 1, softWrap = false)
                    }
                }
                else -> {
                    TactileKeycapButton(
                        onClick = onConnectSpotify,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text("Connect Spotify", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Preview(name = "Choose Music", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun SourceMethodScreenPreview() {
    RoomBeatTheme {
        SourceMethodContent(
            selectedTrack = null,
            isExtracting = false,
            isSpotifyConfigured = false,
            onNavigateBack = {},
            onLaunchFilePicker = {},
            onProceedToPlayback = {}
        )
    }
}
