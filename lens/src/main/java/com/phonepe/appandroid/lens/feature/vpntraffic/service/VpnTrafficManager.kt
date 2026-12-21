package com.phonepe.appandroid.lens.feature.vpntraffic.service

import kotlinx.serialization.Serializable

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.feature.vpntraffic.LensPermissionActivity
import com.phonepe.appandroid.lens.feature.vpntraffic.LensVpnService
import com.phonepe.appandroid.lens.feature.vpntraffic.store.TrafficStore

/**
 * Simple state machine for VPN traffic capture.
 *
 * Permission flow:
 *   Uses Lens.getCurrentActivity() to get the app's foreground Activity,
 *   then calls startActivity() FROM that Activity context.
 *   This works 100% on all Android versions because a foreground Activity
 *   is always allowed to start other activities.
 *
 *   The user must have the app open on their phone (which they do, since
 *   they just launched it to start LENS). Even if they switched to laptop
 *   browser, the Activity is still "resumed" or at minimum "paused" —
 *   Android allows paused activities to start new activities.
 */
internal object VpnTrafficManager {

    private const val TAG = "VpnTrafficManager"

    enum class VpnCaptureState {
        IDLE, PERMISSION_NEEDED, PERMISSION_DENIED, ACTIVE_RECORDING, ACTIVE_PAUSED, ERROR
    }

    var captureState: VpnCaptureState = VpnCaptureState.IDLE
        private set

    val isRecording: Boolean get() = captureState == VpnCaptureState.ACTIVE_RECORDING
    val isVpnActive: Boolean get() = captureState == VpnCaptureState.ACTIVE_RECORDING || captureState == VpnCaptureState.ACTIVE_PAUSED

    /**
     * Called when user clicks "Enable Capture" in browser.
     */
    fun requestVpnCapture(context: Context) {
        // Clear any previous error state on retry
        lastError = null

        val vpnIntent = VpnService.prepare(context)
        if (vpnIntent == null) {
            // Permission already granted
            Log.i(TAG, "Permission granted — starting VPN")
            captureState = VpnCaptureState.ACTIVE_RECORDING
            LensVpnService.start(context)
        } else {
            // Need permission — launch activity from foreground Activity
            Log.i(TAG, "Permission needed — launching permission activity")
            captureState = VpnCaptureState.PERMISSION_NEEDED
            launchPermissionActivity(context)
        }
    }

    /**
     * Launches LensPermissionActivity using the app's current foreground Activity.
     *
     * Permission UI is launched only while the host app has a foreground Activity.
     */
    private fun launchPermissionActivity(context: Context) {
        Handler(Looper.getMainLooper()).post {
            try {
                val intent = Intent(context, LensPermissionActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }

                val activity: Activity? = Lens.getCurrentActivity()
                if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                    Log.i(TAG, "Starting permission activity from foreground activity: ${activity.javaClass.simpleName}")
                    activity.startActivity(intent)
                    return@post
                }

                captureState = VpnCaptureState.ERROR
                lastError = "Open the host app before requesting VPN permission"
                Log.w(TAG, lastError.orEmpty())
            } catch (e: Exception) {
                Log.e(TAG, "Failed to launch permission activity: ${e.message}", e)
                captureState = VpnCaptureState.ERROR
            }
        }
    }

    fun stopVpnCapture(context: Context) {
        captureState = VpnCaptureState.IDLE
        LensVpnService.stop(context)
    }

    fun toggleRecording() {
        when (captureState) {
            VpnCaptureState.ACTIVE_RECORDING -> captureState = VpnCaptureState.ACTIVE_PAUSED
            VpnCaptureState.ACTIVE_PAUSED -> captureState = VpnCaptureState.ACTIVE_RECORDING
            else -> {}
        }
    }

    // ─── Callbacks ───────────────────────────────────────────────────────────

    fun onVpnStarted(context: Context) {
        captureState = VpnCaptureState.ACTIVE_RECORDING
        lastError = null
        Log.i(TAG, "VPN active")
    }

    fun onVpnStopped() {
        if (captureState != VpnCaptureState.IDLE) captureState = VpnCaptureState.ERROR
    }

    fun onVpnError(message: String) {
        Log.e(TAG, "VPN error: $message")
        captureState = VpnCaptureState.ERROR
        lastError = message
    }

    fun onVpnPermissionDenied() {
        captureState = VpnCaptureState.PERMISSION_DENIED
        lastError = "VPN permission was denied by user"
    }

    /** Last error message for debugging / UI display */
    var lastError: String? = null
        private set

    @Serializable
    data class TrafficStatus(
        val captureState: String,
        val isRecording: Boolean,
        val isVpnActive: Boolean,
        val capturedEntries: Int,
        val totalCaptured: Long,
        val currentSessionId: String,
        val appPackage: String,
        val appName: String,
        val error: String? = null
    )

    fun getStatus() = TrafficStatus(
        captureState.name, isRecording, isVpnActive, TrafficStore.getAll().size,
        TrafficStore.totalCaptured, TrafficStore.currentSessionId, appPackageName, appLabel, lastError
    )

    // ─── App Identity ─────────────────────────────────────────────────────────
    /** Package name of the host app (set during init) */
    var appPackageName: String = ""
        private set
    /** Human-readable app label (set during init) */
    var appLabel: String = ""
        private set

    /**
     * Initialize with the host app's context so we can display
     * the app name and package in the traffic inspector UI.
     */
    fun init(context: Context) {
        appPackageName = context.packageName
        appLabel = try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(context.packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        } catch (e: Exception) {
            context.packageName
        }
        Log.i(TAG, "VPN Traffic Manager initialized for: $appLabel ($appPackageName)")
    }
}
