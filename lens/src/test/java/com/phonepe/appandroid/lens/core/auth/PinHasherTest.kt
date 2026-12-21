package com.phonepe.appandroid.lens.core.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHasherTest {
    @Test
    fun verifiesMatchingPin() {
        val encoded = PinHasher.create("7294")

        assertTrue(PinHasher.verify("7294", encoded))
        assertFalse(PinHasher.verify("7295", encoded))
    }

    @Test
    fun usesUniqueSaltForEachHash() {
        val first = PinHasher.create("7294")
        val second = PinHasher.create("7294")

        assertNotEquals(first, second)
        assertTrue(PinHasher.verify("7294", first))
        assertTrue(PinHasher.verify("7294", second))
    }

    @Test
    fun rejectsMalformedValue() {
        assertFalse(PinHasher.verify("7294", "invalid"))
    }
}
