package com.phonepe.appandroid.lens.feature.appinfo.service

import android.content.pm.PermissionInfo
import com.phonepe.appandroid.lens.feature.appinfo.model.LibraryDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppInfoHelpersTest {
    @Test
    fun `permission protection masks flags before comparing base type`() {
        assertTrue(isDangerousProtectionLevel(PermissionInfo.PROTECTION_DANGEROUS or 0x100))
        assertFalse(isDangerousProtectionLevel(PermissionInfo.PROTECTION_NORMAL))
        assertFalse(isDangerousProtectionLevel(PermissionInfo.PROTECTION_SIGNATURE or 0x100))
    }

    @Test
    fun `library report deduplicates identical coordinates and sorts deterministically`() {
        val first = LibraryDetails("group.b", "library", "1", "group.b:library:1", "Other")
        val second = LibraryDetails("group.a", "library", "1", "group.a:library:1", "Other")
        val versionTwo = first.copy(version = "2", coordinate = "group.b:library:2")
        val report = buildLibraryReport(listOf(first, second, first.copy(), versionTwo))
        assertEquals(3, report.count)
        assertEquals(listOf(second, first, versionTwo), report.libraries)
    }

    @Test
    fun `specific package rules take precedence over general rules`() {
        assertEquals(LibraryClassification("Database", "AndroidX Room"), classifyLibraryPackage("androidx.room"))
        assertEquals(LibraryClassification("Async", "Kotlin Coroutines"), classifyLibraryPackage("kotlinx.coroutines"))
        assertEquals(LibraryClassification("Serialization", "Gson"), classifyLibraryPackage("com.google.gson"))
        assertEquals(LibraryClassification("AndroidX", "AndroidX Activity"), classifyLibraryPackage("androidx.activity"))
        assertEquals(LibraryClassification("Other", "Widget"), classifyLibraryPackage("example.widget"))
        assertEquals(LibraryClassification("Other", "Sdk"), classifyLibraryPackage("com.phonepe.payments.sdk"))
    }
}
