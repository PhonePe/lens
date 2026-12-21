package com.phonepe.appandroid.lens.feature.screenmirror.service

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "ScreenCapture"

internal fun captureScreenshot(trackedActivity: Activity?): ByteArray? {
    try {
        if (trackedActivity != null && !trackedActivity.isFinishing && !trackedActivity.isDestroyed) {
            return captureFromActivity(trackedActivity)
        }
        Log.w(TAG, "Tracked activity unavailable; trying ActivityThread fallback")

        val activityThread = try {
            Class.forName("android.app.ActivityThread")
        } catch (e: Exception) {
            Log.w(TAG, "ActivityThread lookup failed", e)
            return null
        }
        val currentActivityThread = try {
            activityThread.getMethod("currentActivityThread").invoke(null)
        } catch (e: Exception) {
            Log.w(TAG, "Current ActivityThread lookup failed", e)
            return null
        } ?: run {
            Log.w(TAG, "Current ActivityThread was unavailable")
            return null
        }

        val activities = try {
            activityThread.getMethod("getActivities").invoke(currentActivityThread) as? Map<*, *>
        } catch (e: Exception) {
            Log.w(TAG, "ActivityThread.getActivities fallback failed", e)
            null
        }
        activities?.findCaptureActivity()?.let { return captureFromActivity(it) }

        val legacyActivities = try {
            val field = activityThread.getDeclaredField("mActivities")
            field.isAccessible = true
            field.get(currentActivityThread) as? Map<*, *>
        } catch (e: Exception) {
            Log.w(TAG, "ActivityThread.mActivities fallback failed", e)
            null
        }
        legacyActivities?.findCaptureActivity()?.let { return captureFromActivity(it) }

        Log.w(TAG, "No foreground activity found for screen capture")
        return null
    } catch (e: Exception) {
        Log.e(TAG, "Screen capture activity lookup failed", e)
        return null
    }
}

private fun Map<*, *>.findCaptureActivity(): Activity? =
    values.mapNotNull { activityRecord ->
        try {
            val activityField = activityRecord?.javaClass?.getDeclaredField("activity")
            activityField?.isAccessible = true
            activityField?.get(activityRecord) as? Activity
        } catch (e: Exception) {
            Log.d(TAG, "Could not read activity from ActivityThread record", e)
            null
        }
    }.firstOrNull {
        !it.isFinishing && !it.isDestroyed && it.hasWindowFocus()
    }

internal fun captureFromActivity(activity: Activity): ByteArray? {
    val view = try {
        activity.window?.decorView?.rootView
    } catch (e: Exception) {
        Log.w(TAG, "Could not access activity decor view", e)
        null
    }
    if (view == null) {
        Log.w(TAG, "Activity has no decor view")
        return null
    }

    if (view.width <= 0 || view.height <= 0) {
        Log.w(TAG, "Decor view has no drawable size (${view.width}x${view.height})")
        return null
    }

    var bitmap = captureWithPixelCopy(activity, view)
    if (bitmap == null) {
        Log.w(TAG, "PixelCopy unavailable; trying drawing cache fallback")
        bitmap = captureWithDrawingCache(view)
    }
    if (bitmap == null) {
        Log.w(TAG, "Drawing cache unavailable; trying view canvas fallback")
        bitmap = captureWithCanvas(view)
    }
    if (bitmap == null) {
        Log.e(TAG, "All screenshot capture methods failed")
        return null
    }

    return bitmap.useBitmap { image ->
        val stream = ByteArrayOutputStream()
        if (!image.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
            Log.e(TAG, "PNG compression failed for ${image.width}x${image.height} capture")
            null
        } else {
            stream.toByteArray().takeIf { it.isNotEmpty() } ?: run {
                Log.e(TAG, "PNG compression produced an empty capture")
                null
            }
        }
    }
}

private fun captureWithPixelCopy(activity: Activity, view: View): Bitmap? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !view.isHardwareAccelerated) {
        Log.d(TAG, "PixelCopy unavailable on this API level or view")
        return null
    }

    val bitmap = try {
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    } catch (e: Exception) {
        Log.w(TAG, "Could not allocate PixelCopy bitmap", e)
        return null
    }
    val location = IntArray(2)
    val latch = CountDownLatch(1)
    val lock = Any()
    var callbackResult: Int? = null
    var callbackComplete = false
    var abandoned = false
    var requestSubmitted = false

    try {
        view.getLocationInWindow(location)
        val rect = Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
        PixelCopy.request(activity.window, rect, bitmap, { result ->
            synchronized(lock) {
                callbackComplete = true
                callbackResult = result
                if (abandoned && !bitmap.isRecycled) bitmap.recycle()
            }
            latch.countDown()
        }, Handler(Looper.getMainLooper()))
        requestSubmitted = true

        if (!latch.await(3, TimeUnit.SECONDS)) {
            synchronized(lock) {
                abandoned = true
                if (callbackComplete && !bitmap.isRecycled) bitmap.recycle()
            }
            Log.w(TAG, "PixelCopy timed out after 3 seconds")
            return null
        }

        if (callbackResult == PixelCopy.SUCCESS) return bitmap
        Log.w(TAG, "PixelCopy completed with result ${callbackResult ?: "unknown"}")
        if (!bitmap.isRecycled) bitmap.recycle()
        return null
    } catch (e: Exception) {
        synchronized(lock) {
            abandoned = true
            if ((callbackComplete || !requestSubmitted) && !bitmap.isRecycled) bitmap.recycle()
        }
        if (e is InterruptedException) Thread.currentThread().interrupt()
        Log.w(TAG, "PixelCopy request failed", e)
        return null
    }
}

private fun captureWithDrawingCache(view: View): Bitmap? {
    return try {
        @Suppress("DEPRECATION")
        view.isDrawingCacheEnabled = true
        @Suppress("DEPRECATION")
        view.buildDrawingCache()
        @Suppress("DEPRECATION")
        view.drawingCache?.let { Bitmap.createBitmap(it) }
    } catch (e: Exception) {
        Log.w(TAG, "Drawing cache capture failed", e)
        null
    } finally {
        @Suppress("DEPRECATION")
        try {
            view.isDrawingCacheEnabled = false
        } catch (e: Exception) {
            Log.d(TAG, "Could not disable drawing cache after capture", e)
        }
    }
}

private fun captureWithCanvas(view: View): Bitmap? =
    try {
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { bitmap ->
            view.draw(Canvas(bitmap))
        }
    } catch (e: Exception) {
        Log.w(TAG, "View canvas capture failed", e)
        null
    }

private inline fun <T> Bitmap.useBitmap(block: (Bitmap) -> T): T =
    try {
        block(this)
    } finally {
        if (!isRecycled) recycle()
    }
