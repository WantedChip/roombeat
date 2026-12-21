package com.roombeat.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.roombeat.app.source.spotify.SpotifyAuthErrorType
import com.roombeat.app.source.spotify.SpotifyAuthState
import com.roombeat.app.source.spotify.SpotifyConstants
import com.roombeat.app.ui.theme.BorderActive
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextMuted

/**
 * State holder for managing [SpotifyGuidanceDialog] visibility and active error state.
 */
class SpotifyGuidanceDialogState(
    initialVisible: Boolean = false,
    initialError: SpotifyAuthState.Error? = null
) {
    var isVisible by mutableStateOf(initialVisible)
    var currentError by mutableStateOf(initialError)

    fun showError(error: SpotifyAuthState.Error) {
        currentError = error
        isVisible = true
    }

    fun dismiss() {
        isVisible = false
    }
}

@Composable
fun rememberSpotifyGuidanceDialogState(
    initialVisible: Boolean = false,
    initialError: SpotifyAuthState.Error? = null
): SpotifyGuidanceDialogState {
    return remember { SpotifyGuidanceDialogState(initialVisible, initialError) }
}

/**
 * Friendly guidance dialog displayed when Spotify is unavailable or needs sign-in.
 */
@Composable
fun SpotifyGuidanceDialog(
    error: SpotifyAuthState.Error,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    onSelectSystemCapture: (() -> Unit)? = null,
    onInstallViaPlayStore: (() -> Unit)? = null,
    onOpenSpotifyApp: (() -> Unit)? = null
) {
    val context = LocalContext.current

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfacePanel,
            border = BorderStroke(1.dp, BorderActive),
            modifier = modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("spotify_guidance_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Spotify",
                            fontFamily = GeneralSansFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextMuted
                        )
                        Text(
                            text = getDialogTitle(error.errorType),
                            style = RoomBeatTheme.typography.headingMd.copy(fontSize = 20.sp),
                            color = TextBone,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("spotify_guidance_title")
                        )
                    }

                    StatusBeacon(
                        status = when (error.errorType) {
                            SpotifyAuthErrorType.APP_NOT_INSTALLED,
                            SpotifyAuthErrorType.NOT_LOGGED_IN -> BeaconStatus.WARNING
                            else -> BeaconStatus.ERROR
                        },
                        size = 8.dp
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(BorderMilled)
                )

                RecessedPanel(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 12.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = error.message,
                            fontFamily = GeneralSansFontFamily,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = TextBone
                        )

                        Text(
                            text = getGuidanceDescription(error.errorType),
                            fontFamily = GeneralSansFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = TextMuted
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (error.errorType) {
                        SpotifyAuthErrorType.APP_NOT_INSTALLED -> {
                            TactileKeycapButton(
                                onClick = {
                                    if (onInstallViaPlayStore != null) {
                                        onInstallViaPlayStore()
                                    } else {
                                        launchSpotifyPlayStore(context)
                                    }
                                },
                                variant = TactileButtonVariant.PRIMARY,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("spotify_guidance_install_button")
                            ) {
                                Text(text = "Install Spotify", maxLines = 1, softWrap = false)
                            }

                            if (onSelectSystemCapture != null) {
                                TactileKeycapButton(
                                    onClick = onSelectSystemCapture,
                                    variant = TactileButtonVariant.SURFACE,
                                    cornerRadius = 12.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("spotify_guidance_switch_capture_button")
                                ) {
                                    Text(text = "Use Other Apps Instead", maxLines = 1, softWrap = false)
                                }
                            }
                        }

                        SpotifyAuthErrorType.NOT_LOGGED_IN -> {
                            TactileKeycapButton(
                                onClick = {
                                    if (onOpenSpotifyApp != null) {
                                        onOpenSpotifyApp()
                                    } else {
                                        launchSpotifyApp(context)
                                    }
                                },
                                variant = TactileButtonVariant.PRIMARY,
                                cornerRadius = 12.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("spotify_guidance_open_app_button")
                            ) {
                                Text(text = "Open Spotify", maxLines = 1, softWrap = false)
                            }

                            if (onRetry != null) {
                                TactileKeycapButton(
                                    onClick = onRetry,
                                    variant = TactileButtonVariant.SURFACE,
                                    cornerRadius = 12.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("spotify_guidance_retry_button")
                                ) {
                                    Text(text = "Try Again", maxLines = 1, softWrap = false)
                                }
                            }
                        }

                        else -> {
                            if (onRetry != null) {
                                TactileKeycapButton(
                                    onClick = onRetry,
                                    variant = TactileButtonVariant.PRIMARY,
                                    cornerRadius = 12.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("spotify_guidance_retry_button")
                                ) {
                                    Text(text = "Try Again", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }

                    TactileKeycapButton(
                        onClick = onDismiss,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("spotify_guidance_dismiss_button")
                    ) {
                        Text(text = "Close", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

private fun getDialogTitle(errorType: SpotifyAuthErrorType): String {
    return when (errorType) {
        SpotifyAuthErrorType.APP_NOT_INSTALLED -> "Spotify isn't installed"
        SpotifyAuthErrorType.NOT_LOGGED_IN -> "Sign in to Spotify"
        SpotifyAuthErrorType.USER_NOT_AUTHORIZED -> "Permission needed"
        SpotifyAuthErrorType.AUTHENTICATION_FAILED -> "Couldn't sign in"
        SpotifyAuthErrorType.OFFLINE_MODE -> "Spotify is offline"
        SpotifyAuthErrorType.TIMEOUT -> "Connection timed out"
        else -> "Couldn't connect to Spotify"
    }
}

private fun getGuidanceDescription(errorType: SpotifyAuthErrorType): String {
    return when (errorType) {
        SpotifyAuthErrorType.APP_NOT_INSTALLED ->
            "Install Spotify from Google Play, or use Other Apps to share audio from any player on your phone."
        SpotifyAuthErrorType.NOT_LOGGED_IN ->
            "Open Spotify and sign into your account, then come back and tap Try Again."
        SpotifyAuthErrorType.USER_NOT_AUTHORIZED ->
            "Please allow RoomBeat to connect when Spotify asks for permission."
        SpotifyAuthErrorType.AUTHENTICATION_FAILED ->
            "Double-check your internet connection and try connecting to Spotify again."
        SpotifyAuthErrorType.OFFLINE_MODE ->
            "Turn off Offline Mode inside Spotify settings to play music across the room."
        SpotifyAuthErrorType.TIMEOUT ->
            "Spotify didn't respond in time. Open Spotify once and try again."
        else ->
            "Make sure Spotify is open in the background and try again."
    }
}

fun launchSpotifyPlayStore(context: Context) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SpotifyConstants.PLAY_STORE_URI)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(SpotifyConstants.PLAY_STORE_WEB_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(webIntent)
        } catch (_: Exception) {}
    }
}

fun launchSpotifyApp(context: Context) {
    try {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(SpotifyConstants.SPOTIFY_PACKAGE_NAME)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
        } else {
            launchSpotifyPlayStore(context)
        }
    } catch (_: Exception) {
        launchSpotifyPlayStore(context)
    }
}

@Preview(name = "Spotify Guidance - Missing", showBackground = true)
@Composable
fun SpotifyGuidanceDialogAppMissingPreview() {
    RoomBeatTheme {
        SpotifyGuidanceDialog(
            error = SpotifyAuthState.Error(
                errorType = SpotifyAuthErrorType.APP_NOT_INSTALLED,
                message = "Spotify app was not found on this phone."
            ),
            onDismiss = {},
            onRetry = {},
            onSelectSystemCapture = {}
        )
    }
}
