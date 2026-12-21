package com.phonepe.appandroid.lens.feature.sharedpreferences

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.sharedpreferences.routes.configureSharedPreferencesRoutes
import io.ktor.server.routing.Route

internal object SharedPreferencesFeature : LensFeature {
    override val id = BuiltInFeatureIds.SHARED_PREFERENCES
    override val description = "Browse saved preferences and edit key-value pairs. Check persisted settings or change a value to test a different app state."
    override val displayName = "SharedPreferences"
    override val icon = "📁"
    override val webBundle = AssetLensWebBundle("sharedpreferences")

    override fun Route.configureRoutes(context: Context) {
        configureSharedPreferencesRoutes(context)
    }
}
