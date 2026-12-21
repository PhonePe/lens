package com.phonepe.appandroid.lens.feature.vpntraffic.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.routing.ErrorResponse
import com.phonepe.appandroid.lens.core.routing.MessageResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.vpntraffic.model.TrafficEntryResponse
import com.phonepe.appandroid.lens.feature.vpntraffic.service.VpnTrafficManager
import com.phonepe.appandroid.lens.feature.vpntraffic.store.TrafficStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable

@Serializable
private data class CaptureResponse(val message: String, val captureState: String, val success: Boolean = true)

@Serializable
private data class TrafficEntries(
    val entries: List<TrafficEntryResponse>, val total: Int, val sessions: Map<String, Long>,
    val currentSessionId: String, val count: Int = entries.size
)

@Serializable
private data class TrafficSession(val sessionId: String, val startTimeMs: Long)

@Serializable
private data class TrafficSessions(val sessions: List<TrafficSession>, val count: Int = sessions.size)

/**
 * Ktor routes for the VPN Traffic Inspector.
 *
 * GET  /api/vpntraffic/status        — Capture state + stats
 * POST /api/vpntraffic/toggle        — Pause/resume logging
 * POST /api/vpntraffic/vpn/start     — Start VPN capture (shows dialog if needed)
 * POST /api/vpntraffic/vpn/stop      — Stop VPN + set auto_start=false
 * GET  /api/vpntraffic/entries       — All traffic entries (filterable, with sessionId)
 * GET  /api/vpntraffic/entry/{id}    — Full detail of one entry
 * GET  /api/vpntraffic/sessions      — All sessions (id + start time) for dividers
 * POST /api/vpntraffic/clear         — Clear all entries + DB
 * GET  /api/vpntraffic/summary       — Stats + top hosts
 */
internal fun Route.configureVpnTrafficRoutes(context: Context) {

    // Initialize VpnTrafficManager with app context so it knows the host app identity
    VpnTrafficManager.init(context)

    get("/api/vpntraffic/status") {
        call.respondLensJson(VpnTrafficManager.getStatus())
    }

    post("/api/vpntraffic/toggle") {
        VpnTrafficManager.toggleRecording()
        call.respondLensJson(VpnTrafficManager.getStatus())
    }

    /** Start VPN capture — shows system dialog if permission not yet granted */
    post("/api/vpntraffic/vpn/start") {
        VpnTrafficManager.requestVpnCapture(context)
        call.respondLensJson(CaptureResponse(
            "VPN capture starting — check device for permission dialog if first time", VpnTrafficManager.captureState.name
        ))
    }

    /** Stop VPN capture — also clears auto_start so it won't restart next launch */
    post("/api/vpntraffic/vpn/stop") {
        VpnTrafficManager.stopVpnCapture(context)
        call.respondLensJson(CaptureResponse("VPN capture stopped", VpnTrafficManager.captureState.name))
    }

    /**
     * GET /api/vpntraffic/entries
     * Query params:
     *   protocol=HTTP|HTTPS|DNS|TCP
     *   host=<substring filter>
     *   method=GET|POST|...
     *   statusCode=200|404|500|...
     *   source=<SDK hint substring>
     *   sessionId=<filter to one session>
     *   limit=<int, default 300>
     *
     * Response includes sessionId per entry + sessions map for divider rendering.
     */
    get("/api/vpntraffic/entries") {
        val protocolFilter = call.parameters["protocol"]?.uppercase()
        val hostFilter     = call.parameters["host"]?.lowercase()
        val methodFilter   = call.parameters["method"]?.uppercase()
        val statusFilter   = call.parameters["statusCode"]?.toIntOrNull()
        val sourceFilter   = call.parameters["source"]?.lowercase()
        val sessionFilter  = call.parameters["sessionId"]
        val limit          = call.parameters["limit"]?.toIntOrNull() ?: 300

        var entries = TrafficStore.getAll().asReversed() // Newest first

        if (protocolFilter != null) entries = entries.filter { it.protocol == protocolFilter }
        if (hostFilter     != null) entries = entries.filter { it.host.lowercase().contains(hostFilter) }
        if (methodFilter   != null) entries = entries.filter { it.method?.uppercase() == methodFilter }
        if (statusFilter   != null) entries = entries.filter { it.responseCode == statusFilter }
        if (sourceFilter   != null) entries = entries.filter { (it.sourceHint ?: "").lowercase().contains(sourceFilter) }
        if (sessionFilter  != null) entries = entries.filter { it.sessionId == sessionFilter }

        entries = entries.take(limit)

        // Build sessions map: sessionId → startTimeMs (for frontend divider rendering)
        val sessionsMap = TrafficStore.getAllSessions().toMap(mutableMapOf())
        // Always include current session even if it has no entries yet
        if (TrafficStore.currentSessionId.isNotEmpty()) {
            sessionsMap[TrafficStore.currentSessionId] = TrafficStore.currentSessionStartMs
        }

        call.respondLensJson(TrafficEntries(
            entries.map { it.toResponse() }, TrafficStore.getAll().size, sessionsMap, TrafficStore.currentSessionId
        ))
    }

    get("/api/vpntraffic/entry/{id}") {
        val id = call.parameters["id"]?.toLongOrNull()
        if (id == null) {
            call.respondLensJson(ErrorResponse("Invalid ID"), HttpStatusCode.BadRequest)
            return@get
        }
        val entry = TrafficStore.getById(id)
        if (entry == null) {
            call.respondLensJson(ErrorResponse("Entry not found"), HttpStatusCode.NotFound)
            return@get
        }
        call.respondLensJson(entry.toResponse(includeDetails = true))
    }

    /** Returns all sessions for the browser to render date/session dividers */
    get("/api/vpntraffic/sessions") {
        val sessions = TrafficStore.getAllSessions()
        call.respondLensJson(TrafficSessions(sessions.map { (sid, startMs) -> TrafficSession(sid, startMs) }))
    }

    post("/api/vpntraffic/clear") {
        TrafficStore.clear()
        call.respondLensJson(MessageResponse(true, "Traffic log cleared"))
    }

    get("/api/vpntraffic/summary") {
        call.respondLensJson(TrafficStore.getSummary())
    }
}
