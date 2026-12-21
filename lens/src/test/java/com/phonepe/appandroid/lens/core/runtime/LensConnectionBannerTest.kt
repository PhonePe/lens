package com.phonepe.appandroid.lens.core.runtime

import org.junit.Assert.assertTrue
import org.junit.Test

class LensConnectionBannerTest {

    @Test
    fun `startup hint fits the selected port and matching logcat filter in one short line`() {
        val message = LensConnectionBanner.message(port = 65535)
        assertTrue(message.contains("65535"))
        assertTrue(message.contains("tag:$LENS_CONNECT_TAG"))
        assertTrue('\n' !in message && message.length <= 40)
    }
}
