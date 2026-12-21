package com.phonepe.appandroid.lens.feature

import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInFeatureCatalogTest {
    private val features = BuiltInFeatureCatalog().features

    @Test
    fun `every id constant has exactly one catalog entry`() {
        val constants = BuiltInFeatureIds::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }

        val catalogIds = features.map { it.id }
        assertEquals(catalogIds.size, catalogIds.toSet().size)
        assertEquals(constants.toSet(), catalogIds.toSet())
        assertEquals(catalogIds.toSet(), BuiltInFeatureIds.ALL)
    }

    @Test
    fun `display names are plain text and ids are url safe`() {
        features.forEach { feature ->
            assertTrue(feature.id, Regex("[a-z0-9_-]+").matches(feature.id))
            assertFalse(feature.id, feature.displayName.startsWith(feature.icon))
            assertTrue(feature.id, feature.displayName.first().isLetter())
        }
    }

    @Test
    fun `all built in features are catalogued in the established display order`() {
        assertEquals(
            listOf(
                BuiltInFeatureIds.APP_INFO,
                BuiltInFeatureIds.STATE_WATCHER,
                BuiltInFeatureIds.LAYOUT_INSPECTOR,
                BuiltInFeatureIds.SHARED_PREFERENCES,
                BuiltInFeatureIds.DATA_STORE,
                BuiltInFeatureIds.DATABASE,
                BuiltInFeatureIds.CRASH_LOGS,
                BuiltInFeatureIds.EXPORT,
                BuiltInFeatureIds.LOG_VIEWER,
                BuiltInFeatureIds.RESOURCES,
                BuiltInFeatureIds.NETWORK_INTERCEPTOR,
                BuiltInFeatureIds.VPN_TRAFFIC,
                BuiltInFeatureIds.FILE_BROWSER,
                BuiltInFeatureIds.CACHE_BROWSER,
                BuiltInFeatureIds.IMAGE_CACHE,
                BuiltInFeatureIds.SCREEN_MIRROR,
                BuiltInFeatureIds.STRESS_LAB,
                BuiltInFeatureIds.JSON_TOOLS
            ),
            features.map { it.id }
        )
    }
}
