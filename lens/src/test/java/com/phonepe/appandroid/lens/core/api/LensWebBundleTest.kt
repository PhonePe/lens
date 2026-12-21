package com.phonepe.appandroid.lens.core.api

import com.phonepe.appandroid.lens.feature.BuiltInFeatureCatalog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LensWebBundleTest {
    @Test
    fun `migrated built-in features declare asset bundles`() {
        BuiltInFeatureCatalog().features.forEach {
            assertTrue(it.id, it.webBundle is AssetLensWebBundle)
        }
    }

    @Test
    fun `only relative bundle paths are accepted`() {
        listOf("index.html", "styles/main.css", "images/icon.png").forEach {
            assertTrue(it, isValidWebPath(it))
        }
        listOf("", "/index.html", "../secret", "a/../secret", "a/./b", "a//b", "a\\b", "a\u0000b").forEach {
            assertFalse(it, isValidWebPath(it))
        }
    }
}
