package com.phonepe.appandroid.lens.core.auth

import android.content.Context
import com.phonepe.appandroid.lens.core.routing.MessageResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal const val SESSION_COOKIE = "lens_session"

@Serializable
private data class AuthError(val error: String, val lockoutSeconds: Long? = null)

@Serializable
private data class AuthStatus(
    val pinSet: Boolean,
    val authEnabled: Boolean,
    val authenticated: Boolean,
    val lockedOut: Boolean,
    val lockoutSeconds: Long
)

@Serializable
private data class AuthClient(
    val ip: String,
    val userAgent: String,
    val loginTime: String,
    val lastSeen: String,
    val sessionId: String
)

@Serializable
private data class AuthClients(val clients: List<AuthClient>, val count: Int)

/**
 * Registers all authentication-related HTTP routes:
 *
 *   GET  /no-pin              → "ask the owner to set a PIN" page (assets/auth/no-pin.html)
 *   GET  /login               → PIN login page (assets/auth/login.html)
 *   POST /api/auth/login      → verify PIN, create session, set cookie
 *   POST /api/auth/logout     → clear session cookie
 *   GET  /api/auth/status     → auth configuration & lock-out state
 *   GET  /api/auth/clients    → list of connected clients (active sessions)
 *   POST /api/auth/revoke-all → kick all connected clients
 */
internal fun Route.configureAuthRoutes(context: Context, auth: LensAuthManager) {

    get("/no-pin") {
        call.respondAuthPage(context, "auth/no-pin.html")
    }

    get("/login") {
        call.respondAuthPage(context, "auth/login.html")
    }

    post("/api/auth/login") {
        val remoteIp = call.request.local.remoteHost

        if (auth.isLockedOut(remoteIp)) {
            val secs = auth.getLockoutRemainingSeconds(remoteIp)
            call.respondLensJson(
                AuthError("Too many failed attempts. Try again in $secs seconds.", secs),
                HttpStatusCode.TooManyRequests
            )
            return@post
        }

        val params = try { call.receiveParameters() } catch (e: Exception) { null }
        val pin = params?.get("pin").orEmpty()

        // Malformed input is rejected before verification and does not count as a failed attempt.
        if (!LensAuthManager.isValidPinFormat(pin)) {
            call.respondLensJson(
                AuthError("PIN must be 4–16 digits"),
                HttpStatusCode.BadRequest
            )
            return@post
        }

        if (!auth.verifyPin(pin)) {
            auth.recordFailedAttempt(remoteIp)
            val seconds = if (auth.isLockedOut(remoteIp)) auth.getLockoutRemainingSeconds(remoteIp) else null
            call.respondLensJson(AuthError("Incorrect PIN. Please try again.", seconds), HttpStatusCode.Unauthorized)
            return@post
        }

        val userAgent = call.request.headers["User-Agent"] ?: "Unknown"
        val token = auth.createSession(remoteIp, userAgent)

        call.response.header(
            "Set-Cookie",
            "$SESSION_COOKIE=$token; Path=/; HttpOnly; SameSite=Strict; Max-Age=${LensAuthManager.SESSION_MAX_AGE_MS / 1000}"
        )

        call.respondLensJson(MessageResponse(true, "Authenticated"))
    }

    post("/api/auth/logout") {
        val token = call.request.cookies[SESSION_COOKIE]
        if (token != null) auth.revokeSession(token)
        call.expireSessionCookie()
        call.respondLensJson(MessageResponse(true, "Logged out"))
    }

    get("/api/auth/status") {
        val remoteIp = call.request.local.remoteHost
        val token = call.request.cookies[SESSION_COOKIE]
        val authenticated = token?.let { auth.validateSession(it) } != null
        val lockedOut = auth.isLockedOut(remoteIp)
        val pinSet = auth.isPinSet()

        val seconds = if (lockedOut) auth.getLockoutRemainingSeconds(remoteIp) else 0
        call.respondLensJson(AuthStatus(pinSet, pinSet, authenticated, lockedOut, seconds))
    }

    get("/api/auth/clients") {
        val sessions = auth.getActiveSessions()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val clients = sessions.map { session ->
            AuthClient(
                session.remoteIp, session.userAgent.take(80), dateFormat.format(Date(session.loginTime)),
                dateFormat.format(Date(session.lastSeenTime)), session.token.take(8) + "…"
            )
        }
        call.respondLensJson(AuthClients(clients, clients.size))
    }

    post("/api/auth/revoke-all") {
        auth.revokeAllSessions()
        // Also clear caller's own cookie so they must re-login
        call.expireSessionCookie()
        call.respondLensJson(MessageResponse(true, "All sessions revoked"))
    }
}

private suspend fun ApplicationCall.respondAuthPage(context: Context, assetPath: String) {
    val html = context.assets.open(assetPath).bufferedReader().use { it.readText() }
    response.header("Cache-Control", "no-store")
    respondText(html, ContentType.Text.Html)
}

private fun ApplicationCall.expireSessionCookie() {
    response.header("Set-Cookie", "$SESSION_COOKIE=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0")
}
