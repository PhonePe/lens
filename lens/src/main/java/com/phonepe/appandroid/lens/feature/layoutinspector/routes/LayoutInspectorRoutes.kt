package com.phonepe.appandroid.lens.feature.layoutinspector.routes

import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.routing.ErrorResponse
import com.phonepe.appandroid.lens.core.routing.MessageResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.layoutinspector.liveedit.LayoutLiveEditManager
import com.phonepe.appandroid.lens.feature.layoutinspector.service.LayoutHierarchyInspector
import com.phonepe.appandroid.lens.feature.screenmirror.service.captureFromActivity
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.InternalAPI
import io.ktor.utils.io.readRemaining
import kotlinx.io.readString

internal fun Route.configureLayoutInspectorRoutes(
    hierarchy: LayoutHierarchyInspector,
    edits: LayoutLiveEditManager
) {
    get("/api/layoutinspector/snapshot") {
        val activity = Lens.getCurrentActivity()
        if (activity == null) {
            call.respondLensJson(
                ErrorResponse("No foreground Activity is available"),
                HttpStatusCode.ServiceUnavailable
            )
            return@get
        }
        val result = runCatching { hierarchy.snapshot(activity) }
        result.fold(
            onSuccess = { call.respondLensJson(it) },
            onFailure = {
                call.respondLensJson(
                    ErrorResponse(it.message ?: "Unable to inspect the layout"),
                    HttpStatusCode.InternalServerError
                )
            }
        )
    }

    get("/api/layoutinspector/capture") {
        val activity = Lens.getCurrentActivity()
        val bytes = activity?.let(::captureFromActivity)
        if (bytes == null) {
            call.respondLensJson(
                ErrorResponse("Unable to capture the foreground Activity"),
                HttpStatusCode.ServiceUnavailable
            )
            return@get
        }
        call.respondBytes(bytes, ContentType.Image.PNG)
    }

    post("/api/layoutinspector/edit") {
        val activity = Lens.getCurrentActivity()
        if (activity == null) {
            call.respondLensJson(
                MessageResponse(false, "No foreground Activity is available"),
                HttpStatusCode.ServiceUnavailable
            )
            return@post
        }
        val result = runCatching {
            edits.apply(activity, parseLayoutEditRequest(call.receiveLimitedText()))
        }
        result.fold(
            onSuccess = { response ->
                val status = if (response.success) HttpStatusCode.OK else HttpStatusCode.NotFound
                call.respondLensJson(response, status)
            },
            onFailure = { error ->
                val status = if (error is IllegalArgumentException) {
                    HttpStatusCode.BadRequest
                } else {
                    HttpStatusCode.InternalServerError
                }
                call.respondLensJson(
                    MessageResponse(false, error.message ?: "Unable to apply live edit"),
                    status
                )
            }
        )
    }

    post("/api/layoutinspector/reset") {
        val activity = Lens.getCurrentActivity()
        if (activity == null) {
            call.respondLensJson(
                MessageResponse(false, "No foreground Activity is available"),
                HttpStatusCode.ServiceUnavailable
            )
            return@post
        }
        val response = runCatching {
            val request = parseLayoutResetRequest(call.receiveLimitedText())
            edits.reset(
                activity = activity,
                nodeId = request.nodeId?.ifBlank { null },
                composeEditKey = request.composeEditKey?.ifBlank { null }
            )
        }
        response.fold(
            onSuccess = { result ->
                val status = if (result.success) HttpStatusCode.OK else HttpStatusCode.NotFound
                call.respondLensJson(result, status)
            },
            onFailure = { error ->
                val status = if (error is IllegalArgumentException) {
                    HttpStatusCode.BadRequest
                } else {
                    HttpStatusCode.InternalServerError
                }
                call.respondLensJson(
                    MessageResponse(false, error.message ?: "Unable to reset live edits"),
                    status
                )
            }
        )
    }
}

@OptIn(InternalAPI::class)
private suspend fun ApplicationCall.receiveLimitedText(): String {
    val source = receiveChannel().readRemaining(MAX_LAYOUT_EDIT_PAYLOAD_CHARS.toLong() + 1L)
    val text = source.readString()
    require(text.toByteArray(Charsets.UTF_8).size <= MAX_LAYOUT_EDIT_PAYLOAD_CHARS) {
        "Request payload exceeds 65536 bytes"
    }
    return text
}
