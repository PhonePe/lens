package com.phonepe.appandroid.lens.feature

import com.phonepe.appandroid.lens.core.api.LensFeatureRegistry
import com.phonepe.appandroid.lens.core.logging.LensLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LensHomeFeatureTest {
    @Test
    fun `all built ins have descriptions and disabled features stay out`() {
        val loggingEnabled = LensLogger.enabled
        LensLogger.enabled = false
        try {
            LensFeatureRegistry.replaceBuiltInFeatures(BuiltInFeatureCatalog().features)
            assertEquals(BuiltInFeatureIds.ALL.size, LensFeatureRegistry.builtInFeatures.size)
            LensFeatureRegistry.builtInFeatures.forEach {
                assertTrue("${it.id} needs a description", it.description.isNotBlank())
            }
            LensFeatureRegistry.disableBuiltInFeature(BuiltInFeatureIds.DATABASE)
            assertFalse(LensFeatureRegistry.builtInFeatures.any { it.id == BuiltInFeatureIds.DATABASE })
        } finally {
            LensFeatureRegistry.clear()
            LensLogger.enabled = loggingEnabled
        }
    }
}
