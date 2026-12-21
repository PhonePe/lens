package com.phonepe.appandroid.lens.feature.appinfo

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.appinfo.routes.configureAppInfoRoutes
import io.ktor.server.routing.Route

internal object AppInfoFeature : LensFeature {
    override val id = BuiltInFeatureIds.APP_INFO
    override val description = "Check the app version, device details, permissions and memory usage. Start here to understand the app and environment you are debugging."
    override val displayName = "App Info"
    override val icon = "ℹ️"
    override val webBundle = AssetLensWebBundle("appinfo")

    override fun Route.configureRoutes(context: Context) {
        configureAppInfoRoutes(context)
    }
}
