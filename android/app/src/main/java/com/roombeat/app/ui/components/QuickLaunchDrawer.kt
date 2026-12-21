package com.roombeat.app.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roombeat.app.source.capture.InstalledMediaApp
import com.roombeat.app.source.capture.InstalledMediaAppScanner
import com.roombeat.app.source.capture.MediaAppCategory
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.ChassisBase
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SignalOrange
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextDim
import com.roombeat.app.ui.theme.TextMuted

/**
 * State holder for managing [QuickLaunchDrawer] visibility, loaded apps, and selection.
 */
class QuickLaunchDrawerState(
    initialOpen: Boolean = false,
    val scanner: InstalledMediaAppScanner? = null
) {
    var isOpen by mutableStateOf(initialOpen)
    var installedApps by mutableStateOf<List<InstalledMediaApp>>(emptyList())
    var isLoading by mutableStateOf(false)
    var selectedApp by mutableStateOf<InstalledMediaApp?>(null)

    fun open() {
        isOpen = true
    }

    fun dismiss() {
        isOpen = false
    }

    fun scan(scannerInstance: InstalledMediaAppScanner? = scanner) {
        if (scannerInstance == null) return
        isLoading = true
        try {
            installedApps = scannerInstance.scanInstalledMediaApps()
        } finally {
            isLoading = false
        }
    }
}

@Composable
fun rememberQuickLaunchDrawerState(
    initialOpen: Boolean = false,
    scanner: InstalledMediaAppScanner? = null
): QuickLaunchDrawerState {
    val state = remember { QuickLaunchDrawerState(initialOpen, scanner) }
    LaunchedEffect(scanner) {
        if (scanner != null && state.installedApps.isEmpty()) {
            state.scan(scanner)
        }
    }
    return state
}

fun safeDrawableToImageBitmap(drawable: Drawable?): ImageBitmap? {
    if (drawable == null) return null
    return try {
        val bitmap = when (drawable) {
            is BitmapDrawable -> drawable.bitmap
            else -> {
                val width = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 48
                val height = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 48
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
                bmp
            }
        }
        bitmap?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}

/**
 * Bottom sheet showing installed music and video apps to launch while sharing audio.
 */
@Composable
fun QuickLaunchDrawer(
    isOpen: Boolean,
    apps: List<InstalledMediaApp>,
    onAppSelected: (InstalledMediaApp) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isCaptureActive: Boolean = false,
    onRescan: (() -> Unit)? = null,
    onNavigateToLocalStorage: (() -> Unit)? = null,
    launchActivityOnSelect: Boolean = true
) {
    if (!isOpen) return

    val context = LocalContext.current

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
                .testTag("quick_launch_drawer_scrim"),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .clickable(enabled = false) {}
                    .testTag("quick_launch_drawer"),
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
                                status = if (isCaptureActive) BeaconStatus.LOCKED else BeaconStatus.IDLE,
                                size = 8.dp
                            )
                            Column {
                                Text(
                                    text = "Open a Music App",
                                    color = TextBone,
                                    style = RoomBeatTheme.typography.headingMd.copy(fontSize = 18.sp),
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isCaptureActive) {
                                        "Sharing audio in the background"
                                    } else {
                                        "Pick an app to play music from"
                                    },
                                    fontFamily = GeneralSansFontFamily,
                                    fontSize = 12.sp,
                                    color = if (isCaptureActive) SyncGreen else TextMuted
                                )
                            }
                        }

                        TactileKeycapButton(
                            onClick = onDismiss,
                            variant = TactileButtonVariant.SURFACE,
                            cornerRadius = 10.dp,
                            modifier = Modifier.testTag("quick_launch_close_btn"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Close",
                                color = TextMuted,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(BorderMilled)
                    )

                    if (apps.isEmpty()) {
                        QuickLaunchEmptyState(
                            onRescan = onRescan,
                            onNavigateToLocalStorage = onNavigateToLocalStorage
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(320.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            items(apps, key = { it.packageName }) { app ->
                                MediaAppTile(
                                    app = app,
                                    onClick = {
                                        onAppSelected(app)
                                        if (launchActivityOnSelect && app.launchIntent != null) {
                                            try {
                                                val intent = Intent(app.launchIntent).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            } catch (e: Exception) {
                                                Log.w("QuickLaunchDrawer", "Failed to launch ${app.packageName}: ${e.message}")
                                            }
                                        }
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }

                    RecessedPanel(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 10.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "RoomBeat keeps sharing while you use other apps. Tap its notification to come back.",
                            fontFamily = GeneralSansFontFamily,
                            fontSize = 12.sp,
                            color = TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MediaAppTile(
    app: InstalledMediaApp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val iconBitmap = remember(app.icon) { safeDrawableToImageBitmap(app.icon) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("quick_launch_tile_${app.packageName}"),
        shape = RoundedCornerShape(12.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, BorderMilled),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(SurfaceRecessed, RoundedCornerShape(8.dp))
                    .padding(3.dp),
                contentAlignment = Alignment.Center
            ) {
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap,
                        contentDescription = app.appName,
                        modifier = Modifier.size(36.dp)
                    )
                } else {
                    val monogram = when (app.category) {
                        MediaAppCategory.AUDIO -> "♫"
                        MediaAppCategory.VIDEO -> "▶"
                        MediaAppCategory.STREAMING -> "♪"
                        MediaAppCategory.OTHER -> "•"
                    }
                    Text(
                        text = monogram,
                        color = SignalOrange,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = app.appName,
                    color = TextBone,
                    fontFamily = GeneralSansFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = when (app.category) {
                            MediaAppCategory.AUDIO -> "Music"
                            MediaAppCategory.VIDEO -> "Video"
                            MediaAppCategory.STREAMING -> "Streaming"
                            MediaAppCategory.OTHER -> "Media"
                        },
                        color = TextDim,
                        fontFamily = GeneralSansFontFamily,
                        fontSize = 12.sp
                    )
                    if (app.isKnownOptOutApp) {
                        Text(
                            text = "May block sharing",
                            color = SyncAmber,
                            fontFamily = GeneralSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Text(
                text = "Open",
                color = SignalOrange,
                fontFamily = GeneralSansFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
fun QuickLaunchEmptyState(
    onRescan: (() -> Unit)?,
    onNavigateToLocalStorage: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("quick_launch_empty_state"),
        shape = RoundedCornerShape(14.dp),
        color = SurfaceRecessed,
        border = BorderStroke(1.dp, BorderMilled)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StatusBeacon(status = BeaconStatus.WARNING)
            Text(
                text = "No music apps found",
                color = TextBone,
                style = RoomBeatTheme.typography.headingMd.copy(fontSize = 17.sp),
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Install a music or video app like YouTube, SoundCloud, or VLC — or play songs saved on your phone.",
                color = TextMuted,
                fontFamily = GeneralSansFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onRescan != null) {
                    TactileKeycapButton(
                        onClick = onRescan,
                        variant = TactileButtonVariant.SURFACE,
                        cornerRadius = 10.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("quick_launch_rescan_btn")
                    ) {
                        Text(text = "Check Again", maxLines = 1, softWrap = false)
                    }
                }

                if (onNavigateToLocalStorage != null) {
                    TactileKeycapButton(
                        onClick = onNavigateToLocalStorage,
                        variant = TactileButtonVariant.PRIMARY,
                        cornerRadius = 10.dp,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("quick_launch_local_storage_btn")
                    ) {
                        Text(text = "Local Music", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
