@file:OptIn(androidx.compose.runtime.InternalComposeApi::class)

package com.phonepe.appandroid.lens.feature.layoutinspector

import androidx.compose.runtime.Composer
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposeLiveValuesTest {
    @Test
    fun `static resolver applies overrides only from its attached feature`() {
        val composerType = Composer::class.java
        val composer = composerType.cast(
            Proxy.newProxyInstance(composerType.classLoader, arrayOf(composerType)) { _, method, _ ->
                check(method.name == "getCompoundKeyHash") { "Unexpected composer call: ${method.name}" }
                42
            }
        )
        val key = "Sample.kt#3:Text:text"
        val first = ComposeLiveValues()
        val previous = ComposeLiveValueRegistry.target
        try {
            ComposeLiveValueRegistry.target = first
            assertEquals("Original", ComposeLiveValueRegistry.resolveString(key, composer, "Original"))
            first.set("Sample.kt#3:Text@42", "text", "Edited")
            assertEquals("Edited", ComposeLiveValueRegistry.resolveString(key, composer, "Original"))

            ComposeLiveValueRegistry.target = ComposeLiveValues()
            assertEquals("Original", ComposeLiveValueRegistry.resolveString(key, composer, "Original"))

            ComposeLiveValueRegistry.target = null
            assertEquals("Original", ComposeLiveValueRegistry.resolveString(key, composer, "Original"))
        } finally {
            ComposeLiveValueRegistry.target = previous
        }
    }
}
