package com.phonepe.appandroid.lens.feature.layoutinspector

import android.app.Application
import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.feature.ManagedBuiltInFeature
import com.phonepe.appandroid.lens.feature.layoutinspector.liveedit.LayoutLiveEditManager
import com.phonepe.appandroid.lens.feature.layoutinspector.routes.configureLayoutInspectorRoutes
import com.phonepe.appandroid.lens.feature.layoutinspector.service.LayoutHierarchyInspector
import io.ktor.server.routing.Route

internal class LayoutInspectorFeature : ManagedBuiltInFeature {
    private val values by lazy { ComposeLiveValues() }
    private val edits by lazy { LayoutLiveEditManager(values) }
    private val hierarchy by lazy { LayoutHierarchyInspector(values) }

    override val id = BuiltInFeatureIds.LAYOUT_INSPECTOR
    override val description = "Inspect the running screen's UI tree, bounds and accessibility. Try supported layout and style changes live without editing source files."
    override val displayName = "Layout Inspector"
    override val icon = "🔍"
    override val webBundle = AssetLensWebBundle("layoutinspector")

    override fun start(application: Application) {
        ComposeLiveValueRegistry.target = values
    }

    override fun stop() {
        if (ComposeLiveValueRegistry.target === values) {
            ComposeLiveValueRegistry.target = null
        }
        edits.clear()
    }

    override fun Route.configureRoutes(context: Context) {
        configureLayoutInspectorRoutes(hierarchy, edits)
    }
}
