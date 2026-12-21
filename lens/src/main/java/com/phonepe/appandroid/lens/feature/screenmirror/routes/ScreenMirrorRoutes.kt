package com.phonepe.appandroid.lens.feature.screenmirror.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.screenmirror.service.captureScreenshot
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

@Serializable
private data class ScreenMetadata(
    val widthPixels: Int,
    val heightPixels: Int,
    val density: Float,
    val densityDpi: Int,
    val scaledDensity: Float,
    val xdpi: Float,
    val ydpi: Float,
    val widthDp: Int,
    val heightDp: Int
)

/**
 * Routes for the Screen Mirror feature. The foreground activity is looked up on every request
 * because it changes while the server runs.
 */
internal fun Route.configureScreenMirrorRoutes(context: Context) {
    // Screen Capture API
    get("/api/screen/capture") {
        try {
            val activity = Lens.getCurrentActivity()
            val screenshotBytes = captureScreenshot(activity)

            if (screenshotBytes != null) {
                call.respondBytes(screenshotBytes, ContentType.Image.PNG)
            } else {
                call.respondLensJson(
                    OperationResponse(false, "capture_unavailable"),
                    HttpStatusCode.ServiceUnavailable
                )
            }
        } catch (e: Exception) {
            Log.e("ScreenMirror", "Screenshot request failed", e)
            call.respondLensJson(
                OperationResponse(false, "capture_failed"),
                HttpStatusCode.InternalServerError
            )
        }
    }

    // Device metadata API for accurate DP calculations
    get("/api/screen/metadata") {
        try {
            val displayMetrics = context.resources.displayMetrics
            call.respondLensJson(
                ScreenMetadata(
                    displayMetrics.widthPixels, displayMetrics.heightPixels, displayMetrics.density,
                    displayMetrics.densityDpi, displayMetrics.scaledDensity, displayMetrics.xdpi, displayMetrics.ydpi,
                    (displayMetrics.widthPixels / displayMetrics.density).toInt(),
                    (displayMetrics.heightPixels / displayMetrics.density).toInt()
                )
            )
        } catch (e: Exception) {
            Log.e("ScreenMirror", "Screen metadata request failed", e)
            call.respondLensJson(
                OperationResponse(false, "metadata_unavailable"),
                HttpStatusCode.InternalServerError
            )
        }
    }
}
