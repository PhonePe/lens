package com.phonepe.appandroid.lens.feature.jsontools

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import io.ktor.server.routing.Route

internal object JsonToolsFeature : LensFeature {
    override val id = BuiltInFeatureIds.JSON_TOOLS
    override val description = "Format, validate and minify JSON in the browser. Make large payloads readable and locate malformed data."
    override val displayName = "JSON Tools"
    override val icon = "🛠️"
    override val webBundle = AssetLensWebBundle("jsontools")

    override fun Route.configureRoutes(context: Context) {
        // JSON tools has no API routes, only UI
    }
}
