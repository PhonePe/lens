package com.phonepe.appandroid.lens.feature

import android.app.Application
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.appinfo.AppInfoFeature
import com.phonepe.appandroid.lens.feature.cache.CacheBrowserFeature
import com.phonepe.appandroid.lens.feature.crash.CrashFeature
import com.phonepe.appandroid.lens.feature.database.DatabaseFeature
import com.phonepe.appandroid.lens.feature.datastore.DataStoreFeature
import com.phonepe.appandroid.lens.feature.export.ExportFeature
import com.phonepe.appandroid.lens.feature.filebrowser.FileBrowserFeature
import com.phonepe.appandroid.lens.feature.imagecache.ImageCacheFeature
import com.phonepe.appandroid.lens.feature.interceptor.InterceptorFeature
import com.phonepe.appandroid.lens.feature.jsontools.JsonToolsFeature
import com.phonepe.appandroid.lens.feature.layoutinspector.LayoutInspectorFeature
import com.phonepe.appandroid.lens.feature.logviewer.LogViewerFeature
import com.phonepe.appandroid.lens.feature.resourcesbrowser.ResourcesBrowserFeature
import com.phonepe.appandroid.lens.feature.screenmirror.ScreenMirrorFeature
import com.phonepe.appandroid.lens.feature.sharedpreferences.SharedPreferencesFeature
import com.phonepe.appandroid.lens.feature.statewatcher.StateWatcherFeature
import com.phonepe.appandroid.lens.feature.stresslab.StressLabFeature
import com.phonepe.appandroid.lens.feature.vpntraffic.VpnTrafficFeature

/**
 * The single ordered list of built-in features registered by Lens.
 */
internal class BuiltInFeatureCatalog {
    val interceptor = InterceptorFeature()

    val features: List<LensFeature> = listOf(
        AppInfoFeature,
        StateWatcherFeature(),
        LayoutInspectorFeature(),
        SharedPreferencesFeature,
        DataStoreFeature,
        DatabaseFeature,
        CrashFeature,
        ExportFeature,
        LogViewerFeature,
        ResourcesBrowserFeature(),
        interceptor,
        VpnTrafficFeature,
        FileBrowserFeature,
        CacheBrowserFeature,
        ImageCacheFeature,
        ScreenMirrorFeature,
        StressLabFeature(),
        JsonToolsFeature
    )
}

internal interface ManagedBuiltInFeature : LensFeature {
    fun start(application: Application)
    fun stop() = Unit
}
