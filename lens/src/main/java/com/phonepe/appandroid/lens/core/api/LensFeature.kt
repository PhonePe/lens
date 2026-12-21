package com.phonepe.appandroid.lens.core.api

import android.content.Context
import io.ktor.server.routing.Route
import kotlinx.html.FlowContent

/**
 * How a feature is grouped in the sidebar and homepage. Assigned by [LensFeatureRegistry]
 * when the feature is registered, not by the feature itself.
 */
enum class FeatureCategory {
    /** Generic Android features that ship with Lens (SharedPrefs, DB, Crash, etc.) */
    BUILT_IN,
    /** App-specific features registered by the host app with [LensFeatureRegistry.register] */
    CUSTOM
}

/**
 * Interface for defining a Lens feature plugin.
 *
 * Implement this interface to add custom features to the Lens web inspector, then register
 * them with [LensFeatureRegistry.register] (e.g., in Application.onCreate()). The registry
 * groups them under "App Features"; a feature only describes its behavior.
 *
 * Example:
 * ```kotlin
 * class MyCustomFeature : LensFeature {
 *     override val id = "myfeature"
 *     override val displayName = "My Feature"
 *     override val icon = "🚀"
 *
 *     override fun Route.configureRoutes(context: Context) {
 *         get("/api/myfeature/data") {
 *             call.respondText("Hello from my feature!")
 *         }
 *     }
 *
 *     override fun FlowContent.renderPage() {
 *         h1 { +"My Custom Feature" }
 *         p { +"This is my custom page" }
 *     }
 * }
 * ```
 */
interface LensFeature {

    /**
     * Unique identifier, used in URLs (`/section/{id}`, `/web/{id}/`) and as the routing key.
     * Must match `[a-z0-9_-]+`; [LensFeatureRegistry] rejects anything else at registration.
     */
    val id: String

    /** Plain-text name shown in the sidebar and homepage, e.g. "SharedPreferences". Put the emoji in [icon]. */
    val displayName: String

    /** Emoji shown next to [displayName]. The only place a feature's icon comes from. */
    val icon: String

    /** Plain-English summary shown and searched in the homepage feature guide. */
    val description: String get() = ""

    /** Optional standalone browser UI, served at /web/{id}/. */
    val webBundle: LensWebBundle? get() = null

    /**
     * Configure HTTP API routes for this feature.
     * Called during server startup within the Ktor routing block.
     *
     * @param context Application context
     */
    fun Route.configureRoutes(context: Context)

    /**
     * Render the HTML page content for this feature.
     * Called when user navigates to `/section/{id}`.
     */
    fun FlowContent.renderPage() {
        error("Feature '$id' must provide a webBundle or implement renderPage()")
    }
}
