package com.phonepe.appandroid.lens.core.auth

import com.phonepe.appandroid.lens.core.routing.ErrorResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.uri
import io.ktor.server.response.respondRedirect
import kotlinx.serialization.Serializable
import java.net.URLEncoder

@Serializable
private data class LoginRequiredResponse(val error: String, val loginUrl: String)

/** Static files used by the public auth pages; the auth gate lets them through without a session. */
internal val PUBLIC_AUTH_ASSETS = setOf(
    "/assets/auth/auth.css",
    "/assets/auth/login.js",
    "/assets/auth/no-pin.js"
)

/** What the auth gate does with a request. */
internal enum class AuthDecision {
    /** Serve the request. */
    ALLOW,

    /** No PIN is set yet, so remote clients cannot sign in. */
    PIN_NOT_SET,

    /** A PIN is set but the request has no valid session. */
    LOGIN_REQUIRED
}

/**
 * Decides who may use Lens. Kept free of Ktor so the rules can be unit tested:
 *
 * 1. Login pages, their assets and the health checks are always public.
 * 2. Localhost (ADB forwarding) is trusted unless `requirePinForAdb` is set.
 * 3. Everyone else needs a PIN to be set, then a valid session.
 */
internal object LensAuthGate {

    private val publicPaths = setOf(
        "/login",
        "/no-pin",
        "/api/auth/login",
        "/api/auth/status",
        "/api/ping",
        "/health"
    ) + PUBLIC_AUTH_ASSETS

    fun isLocalhost(remoteHost: String): Boolean =
        remoteHost == "127.0.0.1" || remoteHost == "::1" || remoteHost == "localhost"

    fun decide(
        path: String,
        remoteHost: String,
        requirePinForAdb: Boolean,
        isPinSet: () -> Boolean,
        hasValidSession: () -> Boolean
    ): AuthDecision = when {
        path in publicPaths -> AuthDecision.ALLOW
        isLocalhost(remoteHost) && !requirePinForAdb -> AuthDecision.ALLOW
        !isPinSet() -> AuthDecision.PIN_NOT_SET
        hasValidSession() -> AuthDecision.ALLOW
        else -> AuthDecision.LOGIN_REQUIRED
    }
}

/**
 * Runs [LensAuthGate] before every request. API calls get a JSON error; pages are redirected to
 * the "set a PIN" page or to the login page, which sends the visitor back afterwards.
 */
internal fun Application.installLensAuthGate(requirePinForAdb: Boolean, auth: LensAuthManager) {
    intercept(ApplicationCallPipeline.Plugins) {
        val requestUri = call.request.uri
        val path = requestUri.substringBefore('?')
        val decision = LensAuthGate.decide(
            path = path,
            remoteHost = call.request.local.remoteHost,
            requirePinForAdb = requirePinForAdb,
            isPinSet = auth::isPinSet,
            hasValidSession = {
                val token = call.request.cookies[SESSION_COOKIE] ?: call.request.headers["X-Lens-Token"]
                token?.let(auth::validateSession) != null
            }
        )
        val isApi = path.startsWith("/api/")
        when (decision) {
            AuthDecision.ALLOW -> return@intercept
            AuthDecision.PIN_NOT_SET -> if (isApi) {
                call.respondLensJson(
                    ErrorResponse("PIN not configured. Ask the device owner to set a PIN in the LENS app."),
                    HttpStatusCode.Forbidden
                )
            } else {
                call.respondRedirect("/no-pin")
            }
            AuthDecision.LOGIN_REQUIRED -> if (isApi) {
                call.respondLensJson(
                    LoginRequiredResponse("Authentication required", "/login"),
                    HttpStatusCode.Unauthorized
                )
            } else {
                call.respondRedirect("/login?redirect=${URLEncoder.encode(requestUri, "UTF-8")}")
            }
        }
        finish()
    }
}
