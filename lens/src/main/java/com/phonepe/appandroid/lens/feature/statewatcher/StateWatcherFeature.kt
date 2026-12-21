package com.phonepe.appandroid.lens.feature.statewatcher

import android.app.Application
import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.feature.ManagedBuiltInFeature
import com.phonepe.appandroid.lens.feature.statewatcher.routes.configureStateWatcherRoutes
import com.phonepe.appandroid.lens.feature.statewatcher.service.ComponentTracker
import com.phonepe.appandroid.lens.feature.statewatcher.service.ComposeStateCollector
import com.phonepe.appandroid.lens.feature.statewatcher.service.RuntimeEditor
import com.phonepe.appandroid.lens.feature.statewatcher.service.SingletonScanner
import com.phonepe.appandroid.lens.feature.statewatcher.service.StateHistory
import io.ktor.server.routing.Route

internal class StateWatcherFeature : ManagedBuiltInFeature {
    private val names = ComposeStateNameStore()
    private val tracker = ComponentTracker(SingletonScanner(), ComposeStateCollector(names))
    private val editor = RuntimeEditor(tracker::resolveRoot)
    private val history = StateHistory(tracker)

    override val id = BuiltInFeatureIds.STATE_WATCHER
    override val description = "Explore live Activities, Fragments, ViewModels and tracked objects. Inspect fields and change supported values to test behavior while the app runs."
    override val displayName = "State Watcher"
    override val icon = "🧠"
    override val webBundle = AssetLensWebBundle("statewatcher")

    override fun start(application: Application) {
        tracker.initialize(application)
        ComposeStateNames.target = names
    }

    override fun stop() {
        if (ComposeStateNames.target === names) ComposeStateNames.target = null
        tracker.cleanup()
        history.clear()
    }

    override fun Route.configureRoutes(context: Context) {
        configureStateWatcherRoutes(tracker, editor, history)
    }
}
