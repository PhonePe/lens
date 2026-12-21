package com.phonepe.appandroid.lens.core.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class LensAuthGateTest {

    private fun decide(
        path: String,
        remoteHost: String = "192.168.1.20",
        requirePinForAdb: Boolean = false,
        pinSet: Boolean = true,
        validSession: Boolean = false
    ) = LensAuthGate.decide(path, remoteHost, requirePinForAdb, { pinSet }, { validSession })

    @Test
    fun `login pages, their assets and health checks are public`() {
        listOf("/login", "/no-pin", "/api/auth/login", "/api/auth/status", "/api/ping", "/health", "/assets/auth/login.js")
            .forEach { assertEquals(it, AuthDecision.ALLOW, decide(it, pinSet = false)) }
    }

    @Test
    fun `other assets are not public`() {
        assertEquals(AuthDecision.LOGIN_REQUIRED, decide("/assets/core/lens.js"))
        assertEquals(AuthDecision.LOGIN_REQUIRED, decide("/assets/auth/../core/lens.js"))
    }

    @Test
    fun `localhost is trusted unless a PIN is required for ADB`() {
        assertEquals(AuthDecision.ALLOW, decide("/", remoteHost = "127.0.0.1", pinSet = false))
        assertEquals(AuthDecision.ALLOW, decide("/", remoteHost = "::1", pinSet = false))
        assertEquals(AuthDecision.LOGIN_REQUIRED, decide("/", remoteHost = "127.0.0.1", requirePinForAdb = true))
    }

    @Test
    fun `remote clients need a PIN to be set, then a session`() {
        assertEquals(AuthDecision.PIN_NOT_SET, decide("/", pinSet = false))
        assertEquals(AuthDecision.PIN_NOT_SET, decide("/", pinSet = false, validSession = true))
        assertEquals(AuthDecision.LOGIN_REQUIRED, decide("/section/appinfo"))
        assertEquals(AuthDecision.ALLOW, decide("/section/appinfo", validSession = true))
    }

    @Test
    fun `session is not checked when it cannot change the result`() {
        var sessionChecks = 0
        LensAuthGate.decide("/", "127.0.0.1", false, { true }) { sessionChecks++; true }
        LensAuthGate.decide("/health", "10.0.0.5", false, { true }) { sessionChecks++; true }
        assertEquals(0, sessionChecks)
    }
}
