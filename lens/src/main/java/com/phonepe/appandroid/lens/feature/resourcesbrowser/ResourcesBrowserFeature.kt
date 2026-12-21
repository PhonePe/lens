package com.phonepe.appandroid.lens.feature.resourcesbrowser

import android.app.Application
import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.feature.ManagedBuiltInFeature
import com.phonepe.appandroid.lens.feature.resourcesbrowser.routes.configureResourcesBrowserRoutes
import com.phonepe.appandroid.lens.feature.resourcesbrowser.runtime.ResourcesInstaller
import com.phonepe.appandroid.lens.feature.resourcesbrowser.service.ResourceOverrideStore
import com.phonepe.appandroid.lens.feature.resourcesbrowser.service.ResourcesBrowserService
import io.ktor.server.routing.Route

internal class ResourcesBrowserFeature : ManagedBuiltInFeature {
    private val store = ResourceOverrideStore()
    private val browser = ResourcesBrowserService(store)
    private val installer by lazy { ResourcesInstaller(store) }

    override val id = BuiltInFeatureIds.RESOURCES
    override val description = "Browse strings, colors and dimensions, then override them in the running app. Preview copy, translations and visual changes without rebuilding."
    override val displayName = "Resources"
    override val icon = "🎨"
    override val webBundle = AssetLensWebBundle("resources")

    override fun start(application: Application) = installer.initialize(application)

    override fun stop() = installer.cleanup()

    override fun Route.configureRoutes(context: Context) {
        configureResourcesBrowserRoutes(context, store, browser)
    }
}
