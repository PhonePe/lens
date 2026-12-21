package com.phonepe.appandroid.lens.feature.statewatcher.routes

import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.core.routing.LensJsonWithNulls
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.statewatcher.model.FieldNode
import com.phonepe.appandroid.lens.feature.statewatcher.model.FieldResponse
import com.phonepe.appandroid.lens.feature.statewatcher.service.CodeSkeletonGenerator
import com.phonepe.appandroid.lens.feature.statewatcher.service.ComponentTracker
import com.phonepe.appandroid.lens.feature.statewatcher.service.ObjectInspector
import com.phonepe.appandroid.lens.feature.statewatcher.service.RuntimeEditor
import com.phonepe.appandroid.lens.feature.statewatcher.service.StateHistory
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

@Serializable
private data class ExpandedFields(val path: String, val fields: List<FieldResponse>, val success: Boolean = true)

@Serializable
private data class RecentChanges(val history: List<StateHistory.StateChangeResponse>, val success: Boolean = true)

/**
 * HTTP API for the State Watcher.
 *
 *  GET  /api/statewatcher/tree            full tree + summary
 *  GET  /api/statewatcher/expand?path=…   lazy children (singletons, deep objects)
 *  POST /api/statewatcher/edit            { path, value }
 *  GET  /api/statewatcher/code?className= code skeleton
 *  GET  /api/statewatcher/history         state change log
 *  POST /api/statewatcher/history/clear
 *  GET  /api/statewatcher/export          JSON snapshot
 */
internal fun Route.configureStateWatcherRoutes(
    tracker: ComponentTracker,
    editor: RuntimeEditor,
    history: StateHistory
) {

    get("/api/statewatcher/tree") {
        try {
            val tree = tracker.buildTree()
            runCatching { history.poll() }
            call.respondLensJson(tree.toResponse(history.size()), format = LensJsonWithNulls)
        } catch (e: Exception) {
            Log.e("StateWatcherRoutes", "Unable to build state tree", e)
            call.respondError(HttpStatusCode.InternalServerError, "Unable to load app state")
        } catch (e: OutOfMemoryError) {
            call.respondError(
                HttpStatusCode.InternalServerError,
                "The app state is too large to send. Close some screens and try again."
            )
        }
    }

    get("/api/statewatcher/expand") {
        val path = call.parameters["path"]
        if (path.isNullOrBlank()) {
            call.respondError(HttpStatusCode.BadRequest, "Missing 'path' parameter")
            return@get
        }
        try {
            val fields = if (!path.contains('.') && !path.contains('[')) {
                tracker.resolveRoot(path)?.let { root ->
                    ObjectInspector.inspectRoot(root, path, ObjectInspector.RootKind.SINGLETON)
                }.orEmpty()
            } else {
                ObjectInspector.inspectValueChildren(editor.resolveValue(path), path)
            }
            call.respondLensJson(ExpandedFields(path, fields.map(FieldNode::toResponse)), format = LensJsonWithNulls)
        } catch (e: Exception) {
            Log.e("StateWatcherRoutes", "Unable to expand state path", e)
            val status = stateWatcherFailureStatus(e)
            val message = when (status) {
                HttpStatusCode.BadRequest -> "Invalid state path"
                HttpStatusCode.NotFound -> "State path not found"
                else -> "Unable to expand state"
            }
            call.respondError(status, message)
        }
    }

    post("/api/statewatcher/edit") {
        val request = try {
            parseStateWatcherEditRequest(call.receiveText())
        } catch (_: Exception) {
            call.respondError(HttpStatusCode.BadRequest, "Invalid edit request")
            return@post
        }
        try {
            val result = editor.editField(request.path, request.value)
            if (result.success) {
                call.respondLensJson(result)
            } else {
                val status = stateWatcherEditFailureStatus(result.failureKind)
                val message = when (status) {
                    HttpStatusCode.NotFound -> "State value is no longer available"
                    HttpStatusCode.InternalServerError -> "Unable to edit state value"
                    else -> "Invalid state edit"
                }
                call.respondError(status, message)
            }
        } catch (e: Exception) {
            Log.e("StateWatcherRoutes", "Unable to edit state value", e)
            call.respondError(HttpStatusCode.InternalServerError, "Unable to edit state value")
        }
    }

    get("/api/statewatcher/code") {
        val className = call.parameters["className"]
        if (className.isNullOrBlank()) {
            call.respondError(HttpStatusCode.BadRequest, "Missing 'className' parameter")
            return@get
        }
        try {
            val result = CodeSkeletonGenerator.generate(
                className,
                tracker.getInstanceByClassName(className)
            )
            val status = stateWatcherResultStatus(result.success, result.error.orEmpty())
            if (status == HttpStatusCode.OK) {
                call.respondLensJson(result)
            } else {
                call.respondError(
                    status,
                    if (status == HttpStatusCode.NotFound) "Class not found" else "Unable to generate code skeleton"
                )
            }
        } catch (e: Exception) {
            Log.e("StateWatcherRoutes", "Unable to generate code skeleton", e)
            call.respondError(HttpStatusCode.InternalServerError, "Unable to generate code skeleton")
        }
    }

    get("/api/statewatcher/history") {
        val limit = try {
            parseStateWatcherHistoryLimit(call.parameters["limit"])
        } catch (_: IllegalArgumentException) {
            call.respondError(HttpStatusCode.BadRequest, "Limit must be between 1 and 200")
            return@get
        }
        call.respondLensJson(RecentChanges(history.recent(limit).map(StateHistory.StateChange::toResponse)))
    }

    post("/api/statewatcher/history/clear") {
        history.clear()
        call.respondLensJson(OperationResponse(true))
    }

    get("/api/statewatcher/export") {
        try {
            call.respondLensJson(history.exportSnapshot(), format = LensJsonWithNulls)
        } catch (e: Exception) {
            Log.e("StateWatcherRoutes", "Unable to export state snapshot", e)
            call.respondError(HttpStatusCode.InternalServerError, "Unable to export state snapshot")
        }
    }
}

@Serializable
internal data class StateWatcherEditRequest(val path: String, val value: String)

internal fun parseStateWatcherEditRequest(text: String): StateWatcherEditRequest {
    val json = LensJson.decodeFromString<JsonObject>(text)
    val path = json["path"] as? JsonPrimitive
    require(path?.isString == true && path.content.isNotBlank()) { "path is required" }
    require((json["value"] as? JsonPrimitive)?.isString == true) { "value must be a string" }
    return LensJson.decodeFromJsonElement(json)
}

internal fun parseStateWatcherHistoryLimit(parameter: String?): Int {
    if (parameter == null) return 50
    val limit = parameter.toIntOrNull()
        ?: throw IllegalArgumentException("limit must be an integer")
    require(limit in 1..200) { "limit must be between 1 and 200" }
    return limit
}

internal fun stateWatcherFailureStatus(error: Throwable): HttpStatusCode = when (error) {
    is IllegalArgumentException -> HttpStatusCode.BadRequest
    is NoSuchElementException -> HttpStatusCode.NotFound
    else -> HttpStatusCode.InternalServerError
}

internal fun stateWatcherResultStatus(success: Boolean, error: String): HttpStatusCode = when {
    success -> HttpStatusCode.OK
    error.startsWith("Class not found:") -> HttpStatusCode.NotFound
    else -> HttpStatusCode.InternalServerError
}

internal fun stateWatcherEditFailureStatus(
    failureKind: RuntimeEditor.EditFailureKind?
): HttpStatusCode = when (failureKind) {
    RuntimeEditor.EditFailureKind.INVALID_REQUEST -> HttpStatusCode.BadRequest
    RuntimeEditor.EditFailureKind.NOT_FOUND -> HttpStatusCode.NotFound
    RuntimeEditor.EditFailureKind.INTERNAL,
    RuntimeEditor.EditFailureKind.TIMEOUT,
    null -> HttpStatusCode.InternalServerError
}

private suspend fun ApplicationCall.respondError(
    status: HttpStatusCode,
    message: String
) {
    respondLensJson(OperationResponse(false, message), status)
}
