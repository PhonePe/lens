package com.phonepe.appandroid.lens.feature.filebrowser.service

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.phonepe.appandroid.lens.core.api.Lens
import kotlinx.serialization.Serializable

@Serializable
internal data class StoragePermission(
    val granted: Boolean,
    val declared: Boolean,
    val permission: String,
    val mode: String,
    val sdk: Int,
    val appInForeground: Boolean,
    val manifestSnippet: String? = null,
    val success: Boolean? = null
)

@Serializable
internal data class PermissionRequestResult(
    val success: Boolean,
    val message: String,
    val mode: String? = null,
    val mayBeBlocked: Boolean? = null
)

/**
 * Shared-storage permission handling for the File Browser.
 *
 * - Android 11+ (API 30): "All files access" (`MANAGE_EXTERNAL_STORAGE`) — granted on a
 *   system settings screen opened on the device.
 * - Android 6–10: `READ/WRITE_EXTERNAL_STORAGE` — a runtime permission dialog shown on the
 *   app's foreground activity.
 *
 * Lens never declares these permissions itself; the host app (debug manifest) must.
 */
internal object StorageAccess {

    private const val REQUEST_CODE = 0x1E45

    private val usesAllFilesAccess get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    private val permission get() =
        if (usesAllFilesAccess) "android.permission.MANAGE_EXTERNAL_STORAGE" else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasSharedAccess(context: Context): Boolean =
        if (usesAllFilesAccess) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun status(context: Context): StoragePermission {
        val declared = isDeclared(context, permission)
        return StoragePermission(
            hasSharedAccess(context), declared, permission.substringAfterLast('.'),
            if (usesAllFilesAccess) "settings" else "dialog",
            Build.VERSION.SDK_INT, foregroundActivity() != null,
            manifestSnippet = if (declared) null else manifestSnippet()
        )
    }

    /**
     * Shows the permission UI on the device. [openAppSettings] forces the app-details settings
     * screen (for a permission that was denied with "Don't ask again").
     */
    fun request(context: Context, openAppSettings: Boolean): PermissionRequestResult {
        if (hasSharedAccess(context)) return PermissionRequestResult(true, "Permission already granted")
        if (!isDeclared(context, permission)) {
            return PermissionRequestResult(false, "The app does not declare ${permission.substringAfterLast('.')}. Add it to the debug manifest, rebuild, then try again.")
        }
        val activity = foregroundActivity()
            ?: return PermissionRequestResult(false, "Open the app on the device first — Android only shows permission prompts over a visible app.")
        val pkg = context.packageName

        if (usesAllFilesAccess || openAppSettings) {
            val primary = if (usesAllFilesAccess && !openAppSettings) {
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$pkg"))
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
            }
            Handler(Looper.getMainLooper()).post {
                try {
                    activity.startActivity(primary)
                } catch (_: ActivityNotFoundException) {
                    runCatching { activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
                }
            }
            return PermissionRequestResult(true, if (usesAllFilesAccess && !openAppSettings)
                "Opened “All files access” on the device — switch it on for this app"
            else "Opened app settings on the device — enable the Storage permission", mode = "settings")
        }

        val permissions = buildList {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (isDeclared(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.toTypedArray()
        val canShowDialog = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_EXTERNAL_STORAGE) ||
            !wasRequestedBefore(context)
        markRequested(context)
        Handler(Looper.getMainLooper()).post { ActivityCompat.requestPermissions(activity, permissions, REQUEST_CODE) }
        return PermissionRequestResult(
            true, "Permission dialog shown on the device — tap Allow", mode = "dialog", mayBeBlocked = !canShowDialog
        )
    }

    private fun foregroundActivity() = Lens.getCurrentActivity()?.takeIf { !it.isFinishing && !it.isDestroyed }

    private fun isDeclared(context: Context, permission: String): Boolean = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.contains(permission) == true
    }.getOrDefault(false)

    private fun wasRequestedBefore(context: Context) =
        context.getSharedPreferences("lens_file_browser", Context.MODE_PRIVATE).getBoolean("requested", false)

    private fun markRequested(context: Context) =
        context.getSharedPreferences("lens_file_browser", Context.MODE_PRIVATE).edit().putBoolean("requested", true).apply()

    private fun manifestSnippet(): String =
        if (usesAllFilesAccess) {
            "<uses-permission android:name=\"android.permission.MANAGE_EXTERNAL_STORAGE\"\n    tools:ignore=\"ScopedStorage\" />"
        } else {
            "<uses-permission android:name=\"android.permission.READ_EXTERNAL_STORAGE\" />"
        }

}
