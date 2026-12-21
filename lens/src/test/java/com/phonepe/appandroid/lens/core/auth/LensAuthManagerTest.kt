package com.phonepe.appandroid.lens.core.auth

import com.phonepe.appandroid.lens.core.logging.LensLogger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LensAuthManagerTest {

    private class InMemoryPinStore : LensPinStore {
        var hash: String? = null
        override fun read(): String? = hash
        override fun write(hash: String?) { this.hash = hash }
    }

    private var now = 1_000_000L
    private var tokenCounter = 0
    private val pinStore = InMemoryPinStore()
    private val auth = LensAuthManager(pinStore, clock = { now }, newToken = { "token-${++tokenCounter}" })

    @Before
    fun setUp() {
        LensLogger.enabled = false
    }

    @After
    fun tearDown() {
        LensLogger.enabled = true
    }

    @Test
    fun `PIN format accepts 4 to 16 digits only`() {
        listOf("1234", "000000", "1234567890123456").forEach { assertTrue(it, LensAuthManager.isValidPinFormat(it)) }
        listOf("", "123", "12345678901234567", "12a4", "12 34", "١٢٣٤", " 1234").forEach {
            assertFalse(it, LensAuthManager.isValidPinFormat(it))
        }
    }

    @Test
    fun `setPin rejects invalid formats and stores only a hash`() {
        assertFalse(auth.setPin("12"))
        assertFalse(auth.setPin("abcd"))
        assertFalse(auth.isPinSet())

        assertTrue(auth.setPin("4821"))
        assertTrue(auth.isPinSet())
        assertFalse(pinStore.hash!!.contains("4821"))
        assertTrue(auth.verifyPin("4821"))
        assertFalse(auth.verifyPin("4822"))
    }

    @Test
    fun `removePin disables auth and revokes sessions`() {
        auth.setPin("4821")
        val token = auth.createSession("10.0.0.2", "browser")

        auth.removePin()

        assertFalse(auth.isPinSet())
        assertNull(auth.validateSession(token))
    }

    @Test
    fun `sessions expire a fixed time after login even when active`() {
        val token = auth.createSession("10.0.0.2", "browser")

        now += LensAuthManager.SESSION_MAX_AGE_MS / 2
        assertNotNull(auth.validateSession(token))
        now += LensAuthManager.SESSION_MAX_AGE_MS / 2 - 1
        assertNotNull(auth.validateSession(token))

        now += 1
        assertNull(auth.validateSession(token))
        assertTrue(auth.getActiveSessions().isEmpty())
    }

    @Test
    fun `validation records last seen time without changing login time`() {
        val loginTime = now
        val token = auth.createSession("10.0.0.2", "browser")

        now += 5_000
        val session = auth.validateSession(token)!!

        assertEquals(loginTime, session.loginTime)
        assertEquals(now, session.lastSeenTime)
    }

    @Test
    fun `client is locked out after max failed attempts and unlocked after the lockout`() {
        repeat(LensAuthManager.MAX_FAILED_ATTEMPTS - 1) { auth.recordFailedAttempt("10.0.0.2") }
        assertFalse(auth.isLockedOut("10.0.0.2"))

        auth.recordFailedAttempt("10.0.0.2")
        assertTrue(auth.isLockedOut("10.0.0.2"))
        assertEquals(LensAuthManager.LOCKOUT_DURATION_MS / 1000, auth.getLockoutRemainingSeconds("10.0.0.2"))

        now += LensAuthManager.LOCKOUT_DURATION_MS
        assertFalse(auth.isLockedOut("10.0.0.2"))
    }

    @Test
    fun `lockout only affects the client that failed`() {
        repeat(LensAuthManager.MAX_FAILED_ATTEMPTS) { auth.recordFailedAttempt("10.0.0.2") }

        assertTrue(auth.isLockedOut("10.0.0.2"))
        assertFalse(auth.isLockedOut("10.0.0.3"))
    }

    @Test
    fun `successful login clears the client's failed attempts`() {
        repeat(LensAuthManager.MAX_FAILED_ATTEMPTS - 1) { auth.recordFailedAttempt("10.0.0.2") }
        auth.createSession("10.0.0.2", "browser")

        auth.recordFailedAttempt("10.0.0.2")

        assertFalse(auth.isLockedOut("10.0.0.2"))
    }

    @Test
    fun `reset drops sessions and lockouts from a previous run`() {
        val token = auth.createSession("10.0.0.2", "browser")
        repeat(LensAuthManager.MAX_FAILED_ATTEMPTS) { auth.recordFailedAttempt("10.0.0.3") }

        auth.reset()

        assertNull(auth.validateSession(token))
        assertFalse(auth.isLockedOut("10.0.0.3"))
    }
}
