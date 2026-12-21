package com.phonepe.appandroid.lens.feature.resourcesbrowser.service

import org.junit.Assert.assertThrows
import org.junit.Test

class ResourceOverrideStoreTest {
    private val store = ResourceOverrideStore()

    @Test
    fun `accepts valid string color and dimension overrides`() {
        store.validateOverrideFields(
            ResourceOverrideStore.Override("sample:string/title", ResourceOverrideStore.Type.STRING, "title", "Hello")
        )
        store.validateOverrideFields(
            ResourceOverrideStore.Override("sample:color/accent", ResourceOverrideStore.Type.COLOR, "accent", "#AABBCCDD")
        )
        store.validateOverrideFields(
            ResourceOverrideStore.Override("sample:dimen/spacing", ResourceOverrideStore.Type.DIMEN, "spacing", "-2.5")
        )
    }

    @Test
    fun `rejects malformed or mismatched resource names and types`() {
        val invalid = listOf(
            ResourceOverrideStore.Override("../sample:string/title", ResourceOverrideStore.Type.STRING, "title", "x"),
            ResourceOverrideStore.Override("sample:color/title", ResourceOverrideStore.Type.STRING, "title", "x"),
            ResourceOverrideStore.Override("sample:string/title", ResourceOverrideStore.Type.STRING, "other", "x"),
            ResourceOverrideStore.Override("sample:string/not-valid!", ResourceOverrideStore.Type.STRING, "not-valid!", "x")
        )
        invalid.forEach { override ->
            assertThrows(IllegalArgumentException::class.java) {
                store.validateOverrideFields(override)
            }
        }
    }

    @Test
    fun `rejects invalid and out of bounds values`() {
        val invalid = listOf(
            ResourceOverrideStore.Override("sample:color/accent", ResourceOverrideStore.Type.COLOR, "accent", "red"),
            ResourceOverrideStore.Override("sample:dimen/spacing", ResourceOverrideStore.Type.DIMEN, "spacing", "NaN"),
            ResourceOverrideStore.Override("sample:dimen/spacing", ResourceOverrideStore.Type.DIMEN, "spacing", "1000001"),
            ResourceOverrideStore.Override("sample:string/title", ResourceOverrideStore.Type.STRING, "title", "x".repeat(10_001))
        )
        invalid.forEach { override ->
            assertThrows(IllegalArgumentException::class.java) {
                store.validateOverrideFields(override)
            }
        }
    }
}
