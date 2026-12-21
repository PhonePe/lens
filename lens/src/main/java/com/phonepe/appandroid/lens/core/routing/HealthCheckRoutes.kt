package com.phonepe.appandroid.lens.core.routing

import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

@Serializable
private data class PingResponse(val status: String, val message: String, val timestamp: Long)

/**
 * Liveness endpoints, registered once each time the server starts. They are always available
 * (no feature, context or activity needed) and skip the PIN check.
 *
 * - `GET /health`: plain text for people and `curl`, e.g. `OK - Web Inspector is running on port 8082`.
 *   The text is informational and may change; do not parse it.
 * - `GET /api/ping`: machine-readable JSON for tools and scripts:
 *   `{"status": "ok", "message": "LENS is running", "timestamp": <epoch ms>}`.
 *
 * @param port the port the server actually bound, which may be a fallback port.
 */
internal fun Route.configureHealthCheckRoutes(port: Int) {
    get("/api/ping") {
        call.respondLensJson(PingResponse("ok", "LENS is running", System.currentTimeMillis()))
    }

    get("/health") {
        call.respondText("OK - Web Inspector is running on port $port", ContentType.Text.Plain)
    }
}
