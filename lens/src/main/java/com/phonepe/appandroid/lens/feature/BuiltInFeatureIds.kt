package com.phonepe.appandroid.lens.feature

/**
 * IDs of the features that ship with Lens. Pass them to `LensFeatureRegistry.disableBuiltInFeatures`
 * to hide a tool:
 *
 * ```kotlin
 * LensFeatureRegistry.disableBuiltInFeatures(
 *     BuiltInFeatureIds.STRESS_LAB,
 *     BuiltInFeatureIds.IMAGE_CACHE
 * )
 * ```
 *
 * [ALL] is derived from [BuiltInFeatureCatalog], so adding a feature there updates it.
 */
object BuiltInFeatureIds {
    const val APP_INFO = "appinfo"
    const val SHARED_PREFERENCES = "sharedpreferences"
    const val DATA_STORE = "datastore"
    const val DATABASE = "database"
    const val RESOURCES = "resources"
    const val STATE_WATCHER = "statewatcher"
    const val CRASH_LOGS = "crash"
    const val EXPORT = "export"
    const val FILE_BROWSER = "filebrowser"
    const val CACHE_BROWSER = "cachebrowser"
    const val IMAGE_CACHE = "imagecache"
    const val NETWORK_INTERCEPTOR = "networkinterceptor"
    const val SCREEN_MIRROR = "screenmirror"
    const val JSON_TOOLS = "jsontools"
    const val LOG_VIEWER = "logviewer"
    const val STRESS_LAB = "stresslab"
    const val VPN_TRAFFIC = "vpntraffic"
    const val LAYOUT_INSPECTOR = "layoutinspector"

    /** Every built-in feature. */
    val ALL: Set<String> by lazy { BuiltInFeatureCatalog().features.mapTo(LinkedHashSet()) { it.id } }
}
