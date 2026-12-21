package com.phonepe.appandroid.lens.feature.screenmirror

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.screenmirror.routes.configureScreenMirrorRoutes
import io.ktor.server.routing.Route

internal object ScreenMirrorFeature : LensFeature {
    override val id = BuiltInFeatureIds.SCREEN_MIRROR
    override val description = "View the device screen in your browser and capture screenshots. Keep the app visible alongside your debugging tools."
    override val displayName = "Screen Mirror"
    override val icon = "📱"
    override val webBundle = AssetLensWebBundle("screenmirror")

    override fun Route.configureRoutes(context: Context) {
        configureScreenMirrorRoutes(context)
    }
}
