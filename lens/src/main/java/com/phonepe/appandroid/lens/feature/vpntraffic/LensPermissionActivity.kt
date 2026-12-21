package com.phonepe.appandroid.lens.feature.vpntraffic

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.vpntraffic.service.VpnTrafficManager

/**
 * Transparent Activity that handles the VPN permission flow.
 *
 * Flow:
 *   1. Check if VPN permission is already granted via [VpnService.prepare]
 *   2. If not, show the system VPN consent dialog
 *   3. On approval, start [LensVpnService]
 *   4. Finish immediately (transparent, user barely sees it)
 *
 * Launch via:
 *   LensPermissionActivity.requestVpnPermission(context)
 */
class LensPermissionActivity : Activity() {

    companion object {
        private const val TAG = "LensVpnPermission"
        private const val VPN_REQUEST_CODE = 7777

        /**
         * Launch the VPN permission flow.
         * If permission is already granted, starts VPN immediately.
         * Otherwise shows the system VPN consent dialog.
         */
        fun requestVpnPermission(context: Context) {
            val intent = Intent(context, LensPermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Check if VPN permission is already granted
        val vpnIntent = VpnService.prepare(this)
        if (vpnIntent == null) {
            // Permission already granted — start VPN directly
            Log.d(TAG, "VPN permission already granted")
            startVpnAndFinish()
        } else {
            // Need to ask user for VPN permission
            Log.d(TAG, "Requesting VPN permission from user...")
            @Suppress("DEPRECATION")
            startActivityForResult(vpnIntent, VPN_REQUEST_CODE)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_REQUEST_CODE) {
            if (resultCode == RESULT_OK) {
                Log.d(TAG, "✅ VPN permission granted by user")
                startVpnAndFinish()
            } else {
                Log.w(TAG, "❌ VPN permission denied by user")
                VpnTrafficManager.onVpnPermissionDenied()
                finish()
            }
        }
    }

    private fun startVpnAndFinish() {
        // VpnTrafficManager.onVpnStarted() will set the auto_start flag once
        // the VPN service itself reports it has successfully connected.
        LensVpnService.start(applicationContext)
        finish()
    }
}
