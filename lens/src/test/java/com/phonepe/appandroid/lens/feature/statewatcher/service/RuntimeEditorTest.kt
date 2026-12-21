package com.phonepe.appandroid.lens.feature.statewatcher.service

import com.phonepe.appandroid.lens.core.logging.LensLogger
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RuntimeEditorTest {
    private class SampleState {
        var count = 5
        val flow = MutableStateFlow(5)
        val list = mutableListOf(5)
        val map = mutableMapOf("count" to 5)
        val array = intArrayOf(5)
    }

    @Test
    fun `invalid edits are rejected without changing values`() {
        val wasLogging = LensLogger.enabled
        val sample = SampleState()
        val editor = RuntimeEditor(mapOf("test" to sample)::get)
        LensLogger.enabled = false
        try {
            listOf(
                "test.count",
                "test.flow.value",
                "test.list[0]",
                "test.map[count]",
                "test.array[0]"
            ).forEach { path ->
                val result = editor.editField(path, "not-an-integer")
                assertFalse(path, result.success)
                assertEquals(path, RuntimeEditor.EditFailureKind.INVALID_REQUEST, result.failureKind)
            }
            listOf("test.count", "test.array[0]").forEach { path ->
                val result = editor.editField(path, "null")
                assertFalse(path, result.success)
                assertEquals(path, RuntimeEditor.EditFailureKind.INVALID_REQUEST, result.failureKind)
            }
            assertEquals(5, sample.count)
            assertEquals(5, sample.flow.value)
            assertEquals(listOf(5), sample.list)
            assertEquals(mapOf("count" to 5), sample.map)
            assertEquals(5, sample.array[0])
        } finally {
            LensLogger.enabled = wasLogging
        }
    }
}
