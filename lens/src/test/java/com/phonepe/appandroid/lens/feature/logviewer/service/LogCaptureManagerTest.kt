package com.phonepe.appandroid.lens.feature.logviewer.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogCaptureManagerTest {

    @Test
    fun `minimum log level rejects invalid values and preserves applied level`() {
        val originalLevel = LogCaptureManager.minLevel
        try {
            assertFalse(LogCaptureManager.setMinLevel("INVALID"))
            assertEquals(originalLevel, LogCaptureManager.minLevel)
            assertTrue(LogCaptureManager.setMinLevel("E"))
            assertEquals("E", LogCaptureManager.minLevel)
        } finally {
            LogCaptureManager.setMinLevel(originalLevel)
        }
    }
}
