package com.phonepe.appandroid.lens.core.api

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger
import io.ktor.server.routing.Route
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LensFeatureRegistryTest {

    @Before
    fun setUp() {
        LensLogger.enabled = false
        LensFeatureRegistry.clear()
    }

    @After
    fun tearDown() {
        LensFeatureRegistry.clear()
        LensLogger.enabled = true
    }

    @Test
    fun `register assigns the custom category and built ins are assigned by the registry`() {
        LensFeatureRegistry.register(feature("orders"))
        LensFeatureRegistry.replaceBuiltInFeatures(listOf(feature("appinfo")))

        assertEquals(FeatureCategory.CUSTOM, LensFeatureRegistry.categoryOf("orders"))
        assertEquals(FeatureCategory.BUILT_IN, LensFeatureRegistry.categoryOf("appinfo"))
        assertNull(LensFeatureRegistry.categoryOf("missing"))
        assertEquals(listOf("orders"), LensFeatureRegistry.customFeatures.map { it.id })
        assertEquals(listOf("appinfo"), LensFeatureRegistry.builtInFeatures.map { it.id })
    }

    @Test
    fun `replacing built ins keeps custom features`() {
        LensFeatureRegistry.register(feature("orders"))
        LensFeatureRegistry.replaceBuiltInFeatures(listOf(feature("appinfo")))
        LensFeatureRegistry.replaceBuiltInFeatures(listOf(feature("jsontools")))

        assertEquals(listOf("jsontools"), LensFeatureRegistry.builtInFeatures.map { it.id })
        assertEquals(listOf("orders"), LensFeatureRegistry.customFeatures.map { it.id })
    }

    @Test
    fun `invalid feature ids are rejected at registration`() {
        listOf("", "Orders", "my feature", "a/b", "../x", "a.b", "naïve").forEach { id ->
            assertThrows(id, IllegalArgumentException::class.java) { LensFeatureRegistry.register(feature(id)) }
        }
        assertTrue(LensFeatureRegistry.features.isEmpty())
    }

    @Test
    fun `valid slug ids are accepted`() {
        listOf("orders", "order_history", "order-history", "v2").forEach { LensFeatureRegistry.register(feature(it)) }

        assertEquals(4, LensFeatureRegistry.customFeatures.size)
    }

    @Test
    fun `features keep registration order`() {
        LensFeatureRegistry.register(feature("zeta"))
        LensFeatureRegistry.register(feature("alpha"))
        LensFeatureRegistry.register(feature("omega"))

        assertEquals(listOf("zeta", "alpha", "omega"), LensFeatureRegistry.customFeatures.map { it.id })
    }

    @Test
    fun `disabled features are hidden from every list`() {
        LensFeatureRegistry.register(feature("orders"))
        LensFeatureRegistry.replaceBuiltInFeatures(listOf(feature("appinfo")))

        LensFeatureRegistry.disableBuiltInFeatures("appinfo", "orders")

        assertTrue(LensFeatureRegistry.features.isEmpty())
        assertTrue(LensFeatureRegistry.builtInFeatures.isEmpty())
        assertFalse(LensFeatureRegistry.hasCustomFeatures)
        assertNull(LensFeatureRegistry.getFeature("orders"))
    }

    private fun feature(id: String) = object : LensFeature {
        override val id = id
        override val displayName = id
        override val icon = "🧩"
        override fun Route.configureRoutes(context: Context) = Unit
    }
}
