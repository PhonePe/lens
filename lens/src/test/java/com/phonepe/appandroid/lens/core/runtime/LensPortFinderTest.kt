package com.phonepe.appandroid.lens.core.runtime

import com.phonepe.appandroid.lens.core.api.Lens
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LensPortFinderTest {

    @Test
    fun `candidates start at the preferred port and count upwards`() {
        assertEquals(listOf(8081, 8082, 8083), LensPortFinder.candidates(8081, attempts = 3))
    }

    @Test
    fun `candidates try twenty ports by default`() {
        val candidates = LensPortFinder.candidates(8081)

        assertEquals(LensPortFinder.MAX_ATTEMPTS, candidates.size)
        assertEquals(8081, candidates.first())
        assertEquals(8100, candidates.last())
    }

    @Test
    fun `candidates stop at the highest valid port instead of wrapping around`() {
        assertEquals(listOf(65534, 65535), LensPortFinder.candidates(65534))
    }

    @Test
    fun `an unusable preferred port falls back to the default port`() {
        assertEquals(Lens.DEFAULT_PORT, LensPortFinder.candidates(80).first())
        assertEquals(Lens.DEFAULT_PORT, LensPortFinder.candidates(70000).first())
        assertEquals(Lens.DEFAULT_PORT, LensPortFinder.candidates(-1).first())
    }

    @Test
    fun `first available returns the preferred port when it is free`() {
        assertEquals(8081, LensPortFinder.firstAvailable(8081, "127.0.0.1") { true })
    }

    @Test
    fun `first available skips busy ports`() {
        val busy = setOf(8081, 8082)

        assertEquals(8083, LensPortFinder.firstAvailable(8081, "127.0.0.1") { it !in busy })
    }

    @Test
    fun `first available checks the ports in order and stops at the first free one`() {
        val asked = mutableListOf<Int>()

        LensPortFinder.firstAvailable(8081, "127.0.0.1") { port ->
            asked += port
            port == 8083
        }

        assertEquals(listOf(8081, 8082, 8083), asked)
    }

    @Test
    fun `first available returns null when every candidate is busy`() {
        assertNull(LensPortFinder.firstAvailable(8081, "127.0.0.1") { false })
    }

    @Test
    fun `a port held by another socket is unavailable until it is released`() {
        val holder = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port = holder.localPort

        assertFalse(LensPortFinder.isAvailable(port, "127.0.0.1"))

        holder.close()

        assertTrue(LensPortFinder.isAvailable(port, "127.0.0.1"))
    }
}
