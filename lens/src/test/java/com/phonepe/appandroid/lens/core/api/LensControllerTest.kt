package com.phonepe.appandroid.lens.core.api

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Test

class LensControllerTest {
    @Test
    fun `controller delegates stop to its injected runtime`() {
        val runtime = FakeLifecycle()
        val other = FakeLifecycle()
        val controller = LensController(runtime)
        LensController(other)
        controller.stop()
        assertEquals(1, runtime.stops)
        assertEquals(0, other.stops)
    }

    private class FakeLifecycle : LensLifecycle {
        var stops = 0
        override fun start(context: Context, options: LensOptions) = Unit
        override fun stop() { stops++ }
        override fun restart(context: Context) = Unit
    }
}
