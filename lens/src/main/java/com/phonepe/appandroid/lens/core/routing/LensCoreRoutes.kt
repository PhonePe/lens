package com.phonepe.appandroid.lens.core.routing

import android.content.Context
import com.phonepe.appandroid.lens.core.api.LensFeatureRegistry
import com.phonepe.appandroid.lens.core.api.LensOptions
import com.phonepe.appandroid.lens.core.analytics.LensAnalyticsEvent
import com.phonepe.appandroid.lens.core.api.isValidWebPath
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.defaultForFilePath
import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.request.queryString
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable
import java.io.FileNotFoundException

private const val TAG = "Lens"

@Serializable
private data class FeatureIndex(val version: Int, val features: List<FeatureLink>, val appName: String)

@Serializable
private data class FeatureLink(
    val id: String,
    val displayName: String,
    val description: String,
    val icon: String,
    val category: String?,
    val href: String
)

/**
 * Routes that belong to Lens itself rather than to a feature:
 *
 * - `GET /` homepage and `GET /section/{id}` feature pages
 * - `GET /api/lens/features` feature list for the web client
 * - `GET /web/{feature}/{path...}` files from a feature's web bundle
 * - `GET /assets/{path...}` Lens's own CSS/JS/HTML assets
 *
 * Bundle and asset paths must pass [isValidWebPath] (no empty, `.` or `..` segments, backslashes
 * or NUL bytes) before anything is opened.
 */
internal fun Route.configureLensCoreRoutes(context: Context, options: LensOptions, deviceIp: () -> String) {
    get("/") {
        val html = context.assets.open("core/home.html").bufferedReader().use { it.readText() }
        call.response.headers.append("Cache-Control", "no-store")
        call.respondText(html, ContentType.Text.Html)
    }

    get("/section/{name}") {
        val sectionName = call.parameters["name"] ?: "unknown"

        options.analyticsCallback?.onSectionNavigated(
            LensAnalyticsEvent(
                eventName = "lens_section_viewed",
                sectionName = sectionName,
                timestamp = System.currentTimeMillis(),
                metadata = mapOf(
                    "source" to "web",
                    "device_ip" to deviceIp(),
                    "access_mode" to "web_inspector"
                )
            )
        )

        val bundle = LensFeatureRegistry.getFeature(sectionName)?.webBundle
        if (bundle != null) {
            check(isValidWebPath(bundle.entryPoint)) { "Invalid web bundle entry point" }
            val query = call.request.queryString()
            call.respondRedirect("/web/$sectionName/${bundle.entryPoint}" + if (query.isEmpty()) "" else "?$query")
            return@get
        }
        call.respondHtml { renderLensSectionPage(sectionName) }
    }

    get("/api/lens/features") {
        val features = LensFeatureRegistry.features.map { feature ->
            FeatureLink(
                feature.id, feature.displayName, feature.description, feature.icon,
                LensFeatureRegistry.categoryOf(feature.id)?.name, "/section/${feature.id}"
            )
        }
        val appName = context.packageManager.getApplicationLabel(context.applicationInfo).toString()
        call.respondLensJson(FeatureIndex(1, features, appName))
    }

    get("/web/{feature}/{path...}") {
        val feature = call.parameters["feature"]?.let(LensFeatureRegistry::getFeature)
        val bundle = feature?.webBundle
        val path = call.parameters.getAll("path")?.joinToString("/").orEmpty()
        if (bundle == null || !isValidWebPath(path)) {
            call.respondText("Web resource not found", status = HttpStatusCode.NotFound)
            return@get
        }
        try {
            val bytes = bundle.open(context, path).use { it.readBytes() }
            call.response.headers.append("Cache-Control", "no-store")
            call.respondBytes(bytes, ContentType.defaultForFilePath(path))
        } catch (error: FileNotFoundException) {
            Log.w(TAG, "Missing web resource ${feature.id}/$path: ${error.message}")
            call.respondText("Web resource not found", status = HttpStatusCode.NotFound)
        }
    }

    // Supports subdirectories, e.g. /assets/core/lens.css
    get("/assets/{assetPath...}") {
        val assetPath = call.parameters.getAll("assetPath")?.joinToString("/").orEmpty()
        if (!isValidWebPath(assetPath)) {
            call.respondText("Asset not found", ContentType.Text.Plain, HttpStatusCode.NotFound)
            return@get
        }
        try {
            val content = context.assets.open(assetPath).bufferedReader().use { it.readText() }
            val contentType = when {
                assetPath.endsWith(".html") -> ContentType.Text.Html
                assetPath.endsWith(".js") -> ContentType.Application.JavaScript
                assetPath.endsWith(".css") -> ContentType.Text.CSS
                assetPath.endsWith(".json") -> ContentType.Application.Json
                else -> ContentType.Text.Plain
            }
            // No-cache: always serve fresh JS/CSS so browser never uses stale code
            call.response.headers.append("Cache-Control", "no-cache, no-store, must-revalidate")
            call.response.headers.append("Pragma", "no-cache")
            call.response.headers.append("Expires", "0")
            call.respondText(content, contentType)
        } catch (e: Exception) {
            call.respondText("Asset not found: $assetPath", ContentType.Text.Plain, HttpStatusCode.NotFound)
        }
    }
}
