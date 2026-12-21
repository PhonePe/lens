package com.phonepe.appandroid.lens.feature.crash.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrashLogStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `count examines crash file names without reading contents`() {
        val directory = temporaryFolder.newFolder()
        File(directory, "1.crash").writeText("one")
        File(directory, "2.crash").writeText("")
        File(directory, "other.txt").writeText("ignored")
        val store = CrashLogStore(directory)
        assertEquals(2, store.files().size)
    }

    @Test
    fun `clear reports deleted and failed files separately`() {
        val directory = temporaryFolder.newFolder()
        File(directory, "1.crash").writeText("one")
        File(directory, "2.crash").writeText("two")
        val store = CrashLogStore(directory) { file ->
            if (file.name == "2.crash") false else file.delete()
        }
        val result = store.clear()
        assertEquals(1, result.deletedCount)
        assertEquals(1, result.failedCount)
        assertFalse(result.success)
        assertEquals(listOf("2.crash"), store.files().map { it.name })
    }

    @Test
    fun `clear succeeds when no crash files exist`() {
        val result = CrashLogStore(temporaryFolder.newFolder()).clear()
        assertTrue(result.success)
        assertEquals(0, result.deletedCount)
        assertEquals(0, result.failedCount)
    }
}
