package com.roombeat.app.permission

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Runtime permission helper and compatibility manager across Android 11 through newer releases.
 *
 * Special handling:
 * - API 37+: [PERMISSION_ACCESS_LOCAL_NETWORK] for local network sockets and room discovery.
 * - API 33+: [PERMISSION_NEARBY_WIFI_DEVICES] for nearby Wi-Fi room discovery.
 * - API 33+: [Manifest.permission.POST_NOTIFICATIONS] for foreground service controls.
 * - API 33+: [Manifest.permission.READ_MEDIA_AUDIO] for browsing local music files.
 * - API 30+: [Manifest.permission.RECORD_AUDIO] for capturing audio from other apps.
 * - Camera permission for scanning room QR codes.
 */
object PermissionManager {

    /**
     * Local network access permission used on Android 17 (API 37) and above.
     */
    const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    /**
     * Nearby Wi-Fi devices permission introduced on Android 13 (API 33).
     */
    const val PERMISSION_NEARBY_WIFI_DEVICES = "android.permission.NEARBY_WIFI_DEVICES"

    /**
     * Android 13+ (API 33) notification permission.
     */
    const val PERMISSION_POST_NOTIFICATIONS = Manifest.permission.POST_NOTIFICATIONS

    /**
     * Android 13+ (API 33) audio storage permission.
     */
    const val PERMISSION_READ_MEDIA_AUDIO = Manifest.permission.READ_MEDIA_AUDIO

    /**
     * Legacy external storage permission for Android 11–12 (API 30–32).
     */
    const val PERMISSION_READ_EXTERNAL_STORAGE = Manifest.permission.READ_EXTERNAL_STORAGE

    /**
     * Core audio recording/capture permission.
     */
    const val PERMISSION_RECORD_AUDIO = Manifest.permission.RECORD_AUDIO

    /**
     * Camera permission for scanning room QR codes.
     */
    const val PERMISSION_CAMERA = Manifest.permission.CAMERA

    /**
     * API level where local network access becomes a runtime permission.
     */
    const val API_LOCAL_NETWORK_RESTRICTION = 37

    /**
     * Permission checker delegate allowing unit test isolation across JVM runtimes.
     */
    internal var permissionChecker: (Context, String) -> Boolean = { context, permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Checks if [permission] is granted in the current [context].
     */
    fun hasPermission(
        context: Context,
        permission: String,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        if (permission == PERMISSION_ACCESS_LOCAL_NETWORK && sdkInt < API_LOCAL_NETWORK_RESTRICTION) {
            return true
        }
        if (permission == PERMISSION_POST_NOTIFICATIONS && sdkInt < Build.VERSION_CODES.TIRAMISU) {
            return true
        }
        if (permission == PERMISSION_NEARBY_WIFI_DEVICES && sdkInt < Build.VERSION_CODES.TIRAMISU) {
            return true
        }
        return permissionChecker(context, permission)
    }

    /**
     * Checks if notification permission is granted.
     * On API < 33, notifications do not require a runtime permission prompt and return true.
     */
    fun hasNotificationPermission(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean = hasPermission(context, PERMISSION_POST_NOTIFICATIONS, sdkInt)

    /**
     * Checks if local network access permission is granted.
     * On API < 37, local network access is permitted without a runtime prompt.
     */
    fun hasLocalNetworkPermission(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean = hasPermission(context, PERMISSION_ACCESS_LOCAL_NETWORK, sdkInt)

    /**
     * Checks if nearby Wi-Fi devices permission is granted for room discovery.
     * On API < 33, returns true automatically.
     */
    fun hasNearbyWifiDevicesPermission(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean = hasPermission(context, PERMISSION_NEARBY_WIFI_DEVICES, sdkInt)

    /**
     * Checks if audio storage permission is granted.
     * On API 33+, checks [Manifest.permission.READ_MEDIA_AUDIO].
     * On API 30–32, returns true as the system file picker is used.
     */
    fun hasAudioStoragePermission(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        return if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(context, PERMISSION_READ_MEDIA_AUDIO, sdkInt)
        } else {
            true
        }
    }

    /**
     * Checks if audio capture permission ([Manifest.permission.RECORD_AUDIO]) is granted.
     */
    fun hasAudioCapturePermission(context: Context): Boolean =
        hasPermission(context, PERMISSION_RECORD_AUDIO)

    /**
     * Checks if camera permission ([Manifest.permission.CAMERA]) is granted for QR scanning.
     */
    fun hasCameraPermission(context: Context): Boolean =
        hasPermission(context, PERMISSION_CAMERA)

    /**
     * Returns the list of runtime permissions requested during onboarding
     * depending on the OS version [sdkInt].
     */
    fun getRequiredOnboardingPermissions(sdkInt: Int = Build.VERSION.SDK_INT): List<String> {
        val permissions = mutableListOf<String>()
        if (sdkInt >= API_LOCAL_NETWORK_RESTRICTION) {
            permissions.add(PERMISSION_ACCESS_LOCAL_NETWORK)
        }
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(PERMISSION_POST_NOTIFICATIONS)
        }
        return permissions
    }

    /**
     * Returns the runtime permissions recommended for local Wi-Fi room discovery.
     */
    fun getRequiredDiscoveryPermissions(sdkInt: Int = Build.VERSION.SDK_INT): List<String> {
        val permissions = mutableListOf<String>()
        if (sdkInt >= API_LOCAL_NETWORK_RESTRICTION) {
            permissions.add(PERMISSION_ACCESS_LOCAL_NETWORK)
        }
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(PERMISSION_NEARBY_WIFI_DEVICES)
        }
        return permissions
    }

    /**
     * Returns the appropriate audio storage permission for the given API level [sdkInt],
     * or null if no runtime permission is required.
     */
    fun getRequiredAudioStoragePermission(sdkInt: Int = Build.VERSION.SDK_INT): String? {
        return if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            PERMISSION_READ_MEDIA_AUDIO
        } else {
            null
        }
    }

    /**
     * Filters a list of [permissions] down to only those that are currently missing.
     */
    fun getMissingPermissions(
        context: Context,
        permissions: List<String>,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): List<String> {
        return permissions.filterNot { hasPermission(context, it, sdkInt) }
    }

    /**
     * Determines whether an explanation should be shown to the user for a given permission.
     */
    fun shouldShowRationale(activity: Activity, permission: String): Boolean {
        return ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
    }

    /**
     * Provides a clear user-facing explanation for each permission.
     */
    fun getRationale(permission: String): String {
        return when (permission) {
            PERMISSION_ACCESS_LOCAL_NETWORK ->
                "RoomBeat needs local network access to find nearby rooms and keep speakers in sync over your Wi-Fi."
            PERMISSION_NEARBY_WIFI_DEVICES ->
                "RoomBeat uses nearby Wi-Fi devices access to automatically discover rooms on your network."
            PERMISSION_POST_NOTIFICATIONS ->
                "RoomBeat needs notification permission to keep playback running in the background and show quick controls."
            PERMISSION_READ_MEDIA_AUDIO, PERMISSION_READ_EXTERNAL_STORAGE ->
                "RoomBeat needs audio access so you can choose and play music files stored on your phone."
            PERMISSION_RECORD_AUDIO ->
                "RoomBeat needs audio recording permission to share music playing from other apps."
            PERMISSION_CAMERA ->
                "RoomBeat uses your camera to scan room QR codes for instant joining."
            else ->
                "RoomBeat needs this permission to connect and play music across nearby speakers."
        }
    }
}
