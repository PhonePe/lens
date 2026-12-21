package com.phonepe.appandroid.lens.feature.logviewer.routes

import android.content.Context
import android.os.Process
import com.phonepe.appandroid.lens.core.routing.ErrorResponse
import com.phonepe.appandroid.lens.core.routing.MessageResponse
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.logviewer.service.LogCaptureManager
import com.phonepe.appandroid.lens.feature.logviewer.service.LogSessionManager
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
private data class CaptureResult(val message: String, val state: String, val success: Boolean = true)

@Serializable
private data class InvalidLogLevel(val allowedLevels: List<String>, val success: Boolean = false, val error: String = "invalid_log_level")

@Serializable
private data class LogLevel(val minLevel: String, val success: Boolean = true)

@Serializable
private data class Logs(
    val entries: List<LogCaptureManager.LogEntry>, val state: String, val totalCaptured: Long, val count: Int = entries.size
)

@Serializable
private data class LogTags(val tags: List<String>, val count: Int = tags.size)

@Serializable
private data class SessionSaved(val id: String, val success: Boolean = true, val message: String = "Session saved")

@Serializable
private data class SavedSessions(val sessions: List<LogSessionManager.LogSession>, val count: Int = sessions.size)

/**
 * Ktor API routes for the Log Viewer feature.
 *
 * GET  /api/logs/status           — Capture state + stats
 * POST /api/logs/start            — Start capturing logcat
 * POST /api/logs/stop             — Stop capturing
 * POST /api/logs/pause            — Pause (logcat still runs, entries skipped)
 * POST /api/logs/resume           — Resume after pause
 * POST /api/logs/clear            — Clear buffer
 * POST /api/logs/level            — Set minimum capture level (?level=D)
 * GET  /api/logs/entries          — Fetch log entries (paginated, filterable)
 * GET  /api/logs/tags             — Get unique tags for filter dropdown
 * GET  /api/logs/export           — Download all logs as plain text file
 */
internal fun Route.configureLogViewerRoutes(context: Context) {

    // Initialize session manager
    LogSessionManager.initialize(context)

    get("/api/logs/status") {
        call.respondLensJson(LogCaptureManager.getStatus())
    }

    post("/api/logs/start") {
        val pid = Process.myPid()
        LogCaptureManager.startCapture(pid)
        call.respondLensJson(CaptureResult("Log capture started (pid=$pid)", LogCaptureManager.state.name))
    }

    post("/api/logs/stop") {
        LogCaptureManager.stopCapture()
        call.respondLensJson(CaptureResult("Log capture stopped", LogCaptureManager.state.name))
    }

    post("/api/logs/pause") {
        LogCaptureManager.pauseCapture()
        call.respondLensJson(LogCaptureManager.getStatus())
    }

    post("/api/logs/resume") {
        LogCaptureManager.resumeCapture()
        call.respondLensJson(LogCaptureManager.getStatus())
    }

    post("/api/logs/clear") {
        LogCaptureManager.clearLogs()
        call.respondLensJson(MessageResponse(true, "Logs cleared"))
    }

    post("/api/logs/level") {
        val level = call.parameters["level"]?.trim()?.uppercase(Locale.ROOT) ?: "V"
        if (!LogCaptureManager.setMinLevel(level)) {
            call.respondLensJson(
                InvalidLogLevel(listOf("V", "D", "I", "W", "E", "F")),
                HttpStatusCode.BadRequest
            )
            return@post
        }
        call.respondLensJson(LogLevel(LogCaptureManager.minLevel))
    }

    /**
     * GET /api/logs/entries
     * Query params:
     *   limit=200       — max entries to return (default 200)
     *   afterId=0       — only return entries newer than this ID (incremental polling)
     *   level=D         — filter to this level and above
     *   tag=MyTag       — substring filter on tag
     *   q=search        — substring search on tag+message
     */
    get("/api/logs/entries") {
        val limit = call.parameters["limit"]?.toIntOrNull() ?: 200
        val afterId = call.parameters["afterId"]?.toLongOrNull() ?: 0L
        val level = call.parameters["level"]?.uppercase(Locale.ROOT)
        val tag = call.parameters["tag"]
        val query = call.parameters["q"]

        val entries = LogCaptureManager.getEntries(
            limit = limit.coerceIn(1, 500),
            afterId = afterId,
            levelFilter = level,
            tagFilter = tag,
            searchQuery = query
        )

        call.respondLensJson(Logs(entries, LogCaptureManager.state.name, LogCaptureManager.totalCaptured))
    }

    get("/api/logs/tags") {
        call.respondLensJson(LogTags(LogCaptureManager.getUniqueTags()))
    }

    get("/api/logs/export") {
        val text = LogCaptureManager.exportAsText()
        call.respondText(text, ContentType.Text.Plain)
    }

    // ─── Saved Sessions ─────────────────────────────────────────────────────

    /** Save current log buffer as a named session */
    post("/api/logs/sessions/save") {
        val name = call.parameters["name"] ?: "Untitled"
        val id = LogSessionManager.saveSession(name)
        if (id != null) {
            call.respondLensJson(SessionSaved(id))
        } else {
            call.respondLensJson(MessageResponse(false, "No logs to save"), HttpStatusCode.BadRequest)
        }
    }

    /** List all saved sessions (metadata only) */
    get("/api/logs/sessions") {
        call.respondLensJson(SavedSessions(LogSessionManager.listSessions()))
    }

    /** Get full entries for a saved session */
    get("/api/logs/sessions/{id}") {
        val id = call.parameters["id"] ?: ""
        val session = LogSessionManager.getSession(id)
        if (session != null) {
            call.respondLensJson(session)
        } else {
            call.respondLensJson(ErrorResponse("Session not found"), HttpStatusCode.NotFound)
        }
    }

    /** Delete a saved session */
    post("/api/logs/sessions/{id}/delete") {
        val id = call.parameters["id"] ?: ""
        call.respondSessionMutation(LogSessionManager.deleteSession(id))
    }

    /** Rename a saved session */
    post("/api/logs/sessions/{id}/rename") {
        val id = call.parameters["id"] ?: ""
        val name = call.parameters["name"] ?: "Untitled"
        call.respondSessionMutation(LogSessionManager.renameSession(id, name))
    }
}

private suspend fun ApplicationCall.respondSessionMutation(result: LogSessionManager.SessionMutationResult) {
    when (result) {
        LogSessionManager.SessionMutationResult.SUCCESS -> respondLensJson(OperationResponse(true))
        LogSessionManager.SessionMutationResult.NOT_FOUND ->
            respondLensJson(OperationResponse(false, "session_not_found"), HttpStatusCode.NotFound)
        LogSessionManager.SessionMutationResult.FAILURE ->
            respondLensJson(OperationResponse(false, "session_operation_failed"), HttpStatusCode.InternalServerError)
    }
}
