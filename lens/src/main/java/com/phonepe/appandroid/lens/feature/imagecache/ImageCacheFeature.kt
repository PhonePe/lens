package com.phonepe.appandroid.lens.feature.imagecache

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.imagecache.routes.configureImageCacheRoutes
import io.ktor.server.routing.Route

internal object ImageCacheFeature : LensFeature {
    override val id = BuiltInFeatureIds.IMAGE_CACHE
    override val description = "Preview cached images and inspect their dimensions, format and size. Find the image on disk or delete a cached copy."
    override val displayName = "Cached Images"
    override val icon = "🖼️"
    override val webBundle = AssetLensWebBundle("imagecache")

    override fun Route.configureRoutes(context: Context) {
        configureImageCacheRoutes(context)
    }
}
