package com.roombeat.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roombeat.app.source.spotify.SAMPLE_SPOTIFY_TRACKS
import com.roombeat.app.source.spotify.SpotifyTrackItem
import com.roombeat.app.source.spotify.SpotifyUriParser
import com.roombeat.app.source.spotify.SpotifyUriResult
import com.roombeat.app.ui.theme.BorderActive
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.CabinetGroteskFontFamily
import com.roombeat.app.ui.theme.ChassisBase
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.SignalOrange
import com.roombeat.app.ui.theme.SpotifyGreen
import com.roombeat.app.ui.theme.SurfaceElevated
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.SyncRed
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextDim
import com.roombeat.app.ui.theme.TextMuted

/**
 * State holder for managing [SpotifyTrackSelectorSheet] visibility, link input, and validation.
 */
class SpotifyTrackSelectorSheetState(
    initialOpen: Boolean = false,
    initialUri: String = ""
) {
    var isOpen by mutableStateOf(initialOpen)
    var inputUri by mutableStateOf(initialUri)
    var isPremiumWarningVisible by mutableStateOf(false)
    var premiumWarningMessage by mutableStateOf<String?>(null)
    var recentTracks by mutableStateOf(SAMPLE_SPOTIFY_TRACKS)

    val parsedResult: SpotifyUriResult
        get() = SpotifyUriParser.parse(inputUri)

    val isValid: Boolean
        get() = parsedResult is SpotifyUriResult.Success

    val canonicalUri: String?
        get() = (parsedResult as? SpotifyUriResult.Success)?.canonicalUri

    fun open() {
        isOpen = true
    }

    fun dismiss() {
        isOpen = false
    }

    fun setInput(text: String) {
        inputUri = text
    }

    fun clearInput() {
        inputUri = ""
    }

    fun selectTrack(track: SpotifyTrackItem) {
        inputUri = track.uri
    }

    fun showPremiumWarning(message: String? = null) {
        premiumWarningMessage = message ?: "Spotify Premium is required to pick specific songs across connected phones."
        isPremiumWarningVisible = true
    }

    fun dismissPremiumWarning() {
        isPremiumWarningVisible = false
        premiumWarningMessage = null
    }
}

@Composable
fun rememberSpotifyTrackSelectorSheetState(
    initialOpen: Boolean = false,
    initialUri: String = ""
): SpotifyTrackSelectorSheetState {
    return remember { SpotifyTrackSelectorSheetState(initialOpen, initialUri) }
}

/**
 * Bottom sheet for pasting a Spotify song link or picking a quick track to play together.
 */
@Composable
fun SpotifyTrackSelectorSheet(
    isOpen: Boolean,
    inputUri: String,
    onInputChanged: (String) -> Unit,
    onPlayTriggered: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isSpotifyConnected: Boolean = true,
    isPremiumWarningVisible: Boolean = false,
    premiumWarningMessage: String? = null,
    onDismissPremiumWarning: (() -> Unit)? = null,
    onSwitchToSystemCapture: (() -> Unit)? = null,
    sampleTracks: List<SpotifyTrackItem> = SAMPLE_SPOTIFY_TRACKS
) {
    if (!isOpen) return

    val parsedResult = remember(inputUri) { SpotifyUriParser.parse(inputUri) }
    val isValid = parsedResult is SpotifyUriResult.Success
    val canonicalUri = (parsedResult as? SpotifyUriResult.Success)?.canonicalUri

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ChassisBase.copy(alpha = 0.85f))
                .clickable { onDismiss() }
                .testTag("spotify_track_selector_scrim"),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .clickable(enabled = false) {}
                    .testTag("spotify_track_selector_sheet"),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = ChassisBase,
                border = BorderStroke(1.dp, BorderMilled)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .size(width = 44.dp, height = 4.dp)
                            .background(BorderMilled, RoundedCornerShape(2.dp))
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            StatusBeacon(
                                status = if (isSpotifyConnected) BeaconStatus.LOCKED else BeaconStatus.ERROR,
                                size = 8.dp
                            )
                            Column {
                                Text(
                                    text = "Play from Spotify",
                                    color = TextBone,
                                    fontFamily = CabinetGroteskFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                )
                                Text(
                                    text = "Paste a Spotify link or choose a song below",
                                    color = TextMuted,
                                    fontFamily = GeneralSansFontFamily,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        TactileKeycapButton(
                            onClick = onDismiss,
                            variant = TactileButtonVariant.SURFACE,
                            cornerRadius = 10.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("spotify_sheet_close_button")
                        ) {
                            Text(text = "Close", maxLines = 1, softWrap = false)
                        }
                    }

                    if (isPremiumWarningVisible) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceRecessed,
                            border = BorderStroke(1.dp, SyncAmber),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("spotify_premium_warning_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Spotify Premium needed",
                                    color = SyncAmber,
                                    fontFamily = CabinetGroteskFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )

                                Text(
                                    text = premiumWarningMessage
                                        ?: "Spotify Free accounts can't pick specific songs remotely. Upgrade to Premium or share audio via Other Apps.",
                                    color = TextMuted,
                                    fontFamily = GeneralSansFontFamily,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (onSwitchToSystemCapture != null) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = SignalOrange,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { onSwitchToSystemCapture() }
                                                .testTag("spotify_switch_to_capture_button")
                                        ) {
                                            Text(
                                                text = "Use Other Apps",
                                                color = ChassisBase,
                                                fontFamily = GeneralSansFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                modifier = Modifier.padding(vertical = 10.dp),
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = SurfaceElevated,
                                        border = BorderStroke(1.dp, BorderMilled),
                                        modifier = Modifier
                                            .clickable { onDismissPremiumWarning?.invoke() }
                                            .testTag("spotify_dismiss_premium_warning_button")
                                    ) {
                                        Text(
                                            text = "Dismiss",
                                            color = TextBone,
                                            fontFamily = GeneralSansFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Link Input
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Spotify link",
                            color = TextMuted,
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceRecessed,
                            border = BorderStroke(
                                1.dp,
                                when {
                                    inputUri.isEmpty() -> BorderMilled
                                    isValid -> SyncGreen
                                    else -> SyncRed
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    if (inputUri.isEmpty()) {
                                        Text(
                                            text = "Paste open.spotify.com/track/...",
                                            color = TextDim,
                                            fontFamily = GeneralSansFontFamily,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    BasicTextField(
                                        value = inputUri,
                                        onValueChange = onInputChanged,
                                        textStyle = androidx.compose.ui.text.TextStyle(
                                            color = TextBone,
                                            fontFamily = GeneralSansFontFamily,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        cursorBrush = SolidColor(SpotifyGreen),
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("spotify_uri_input")
                                    )
                                }

                                if (inputUri.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = SurfaceElevated,
                                        border = BorderStroke(1.dp, BorderMilled),
                                        modifier = Modifier
                                            .clickable { onInputChanged("") }
                                            .testTag("spotify_clear_input_button")
                                    ) {
                                        Text(
                                            text = "Clear",
                                            color = TextMuted,
                                            fontFamily = GeneralSansFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (inputUri.isNotEmpty()) {
                            if (isValid) {
                                Text(
                                    text = "Ready to play",
                                    color = SyncGreen,
                                    fontFamily = GeneralSansFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                )
                            } else {
                                val reason = (parsedResult as? SpotifyUriResult.Invalid)?.reason ?: "Please enter a valid Spotify link"
                                Text(
                                    text = reason,
                                    color = SyncRed,
                                    fontFamily = GeneralSansFontFamily,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Play button
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isValid) SignalOrange else SurfaceElevated,
                        border = BorderStroke(1.dp, if (isValid) SignalOrange else BorderMilled),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .clickable(enabled = isValid) {
                                if (canonicalUri != null) {
                                    onPlayTriggered(canonicalUri)
                                }
                            }
                            .testTag("spotify_dispatch_play_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Play on All Speakers",
                                color = if (isValid) ChassisBase else TextDim,
                                fontFamily = GeneralSansFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                    }

                    // Quick pick list
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Quick picks",
                            color = TextMuted,
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .testTag("spotify_sample_tracks_list"),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 8.dp)
                        ) {
                            items(sampleTracks) { track ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = SurfacePanel,
                                    border = BorderStroke(
                                        1.dp,
                                        if (inputUri == track.uri) BorderActive else BorderMilled
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onInputChanged(track.uri) }
                                        .testTag("spotify_sample_track_${track.title.replace(" ", "_")}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = track.title,
                                                color = TextBone,
                                                fontFamily = GeneralSansFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = track.artist,
                                                color = TextMuted,
                                                fontFamily = GeneralSansFontFamily,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        Spacer(modifier = Modifier.width(8.dp))

                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (inputUri == track.uri) SignalOrange else SurfaceElevated,
                                            border = BorderStroke(1.dp, BorderMilled),
                                            modifier = Modifier.clickable { onInputChanged(track.uri) }
                                        ) {
                                            Text(
                                                text = if (inputUri == track.uri) "Selected" else "Pick",
                                                color = if (inputUri == track.uri) ChassisBase else TextBone,
                                                fontFamily = GeneralSansFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
