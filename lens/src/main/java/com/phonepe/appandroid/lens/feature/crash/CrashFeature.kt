package com.phonepe.appandroid.lens.feature.crash

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.crash.routes.configureCrashRoutes
import io.ktor.server.routing.Route

internal object CrashFeature : LensFeature {
    override val id = BuiltInFeatureIds.CRASH_LOGS
    override val description = "Review captured crashes, exception details and stack traces. Find where a failure started and compare previous crashes."
    override val displayName = "Crash Logs"
    override val icon = "💥"
    override val webBundle = AssetLensWebBundle("crash")

    override fun Route.configureRoutes(context: Context) {
        configureCrashRoutes(context)
    }

}
