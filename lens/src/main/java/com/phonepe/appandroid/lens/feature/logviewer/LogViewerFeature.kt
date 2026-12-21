package com.phonepe.appandroid.lens.feature.logviewer

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.logviewer.routes.configureLogViewerRoutes
import io.ktor.server.routing.Route

internal object LogViewerFeature : LensFeature {
    override val id = BuiltInFeatureIds.LOG_VIEWER
    override val description = "Follow the app's logcat output live. Search messages, filter by severity, pause the stream and save logs for a bug report."
    override val displayName = "Log Viewer"
    override val icon = "📋"
    override val webBundle = AssetLensWebBundle("logviewer")

    override fun Route.configureRoutes(context: Context) {
        configureLogViewerRoutes(context)
    }
}
