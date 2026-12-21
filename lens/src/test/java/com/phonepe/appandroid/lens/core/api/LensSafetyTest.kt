package com.phonepe.appandroid.lens.core.api

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LensSafetyTest {
    @Test
    fun `debuggable applications can start Lens`() {
        assertTrue(Lens.isDebuggable(ApplicationInfo.FLAG_DEBUGGABLE))
    }

    @Test
    fun `non debuggable applications cannot start Lens`() {
        assertFalse(Lens.isDebuggable(0))
    }
}
