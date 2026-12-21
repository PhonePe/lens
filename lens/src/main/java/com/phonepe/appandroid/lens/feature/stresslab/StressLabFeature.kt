package com.phonepe.appandroid.lens.feature.stresslab

import android.app.Application
import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.feature.ManagedBuiltInFeature
import com.phonepe.appandroid.lens.feature.stresslab.routes.configureStressLabRoutes
import com.phonepe.appandroid.lens.feature.stresslab.service.StressLabManager
import io.ktor.server.routing.Route

internal class StressLabFeature : ManagedBuiltInFeature {
    private val manager by lazy { StressLabManager() }

    override val id = BuiltInFeatureIds.STRESS_LAB
    override val description = "Test back-stack changes, process death, memory pressure and deliberate failures. Check how the app recovers when Android interrupts it."
    override val displayName = "Stress Lab"
    override val icon = "🧪"
    override val webBundle = AssetLensWebBundle("stresslab")

    override fun start(application: Application) = manager.start(application)

    override fun stop() = manager.stop()

    override fun Route.configureRoutes(context: Context) {
        configureStressLabRoutes(manager)
    }
}
