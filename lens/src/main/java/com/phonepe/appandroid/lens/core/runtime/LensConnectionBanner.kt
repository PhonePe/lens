package com.phonepe.appandroid.lens.core.runtime

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.doOnPreDraw
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal object LensConnectionBanner {
    private const val DISPLAY_MS = 6_800L

    fun message(port: Int): String = "Lens on $port | Logcat: tag:$LENS_CONNECT_TAG"

    // The server can start before the first activity. Count once from its first frame,
    // not from Application.onCreate or each subsequent activity change.
    suspend fun show(activities: Flow<Activity?>, port: Int) = coroutineScope {
        val firstFrame = CompletableDeferred<Unit>()
        val display = launch {
            activities.collectLatest { activity ->
                if (activity == null || activity.isFinishing || activity.isDestroyed) return@collectLatest
                val root = activity.window.decorView as? FrameLayout
                if (root == null) {
                    Log.w("Lens", "Cannot show connection banner on ${activity.localClassName}")
                    return@collectLatest
                }
                val label = createLabel(activity, port)
                root.addView(label)
                try {
                    label.doOnPreDraw { it.postOnAnimation { firstFrame.complete(Unit) } }
                    awaitCancellation()
                } finally {
                    root.removeView(label)
                }
            }
        }
        firstFrame.await()
        delay(DISPLAY_MS)
        display.cancel()
    }

    private fun createLabel(activity: Activity, port: Int): TextView {
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        return TextView(activity).apply {
            text = message(port)
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(42, 42, 42))
                cornerRadius = dp(24).toFloat()
            }
            elevation = dp(6).toFloat()
            layoutParams = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                setMargins(dp(12), 0, dp(12), dp(64))
            }
        }
    }
}
