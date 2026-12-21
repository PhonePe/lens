package com.phonepe.appandroid.lens.feature.cache

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.cache.routes.configureCacheRoutes
import io.ktor.server.routing.Route

internal object CacheBrowserFeature : LensFeature {
    override val id = BuiltInFeatureIds.CACHE_BROWSER
    override val description = "Inspect cached files and their sizes. Preview or remove entries to investigate stale data and test a fresh-cache experience."
    override val displayName = "Cache Browser"
    override val icon = "🗂️"
    override val webBundle = AssetLensWebBundle("cachebrowser")

    override fun Route.configureRoutes(context: Context) {
        configureCacheRoutes(context)
    }

}
