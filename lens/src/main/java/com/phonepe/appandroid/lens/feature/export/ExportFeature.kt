package com.phonepe.appandroid.lens.feature.export

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.export.routes.configureExportRoutes
import io.ktor.server.routing.Route

internal object ExportFeature : LensFeature {
    override val id = BuiltInFeatureIds.EXPORT
    override val description = "Package databases, preferences and logs into a downloadable debug ZIP. Share the captured app data when investigating a bug."
    override val displayName = "Export Info"
    override val icon = "📤"
    override val webBundle = AssetLensWebBundle("export")

    override fun Route.configureRoutes(context: Context) {
        configureExportRoutes(context)
    }
}
