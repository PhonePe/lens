package com.phonepe.appandroid.lens.feature.resourcesbrowser.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.core.routing.MessageResponse
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.ResourceOverrideRequest
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.ResourceResetRequest
import com.phonepe.appandroid.lens.feature.resourcesbrowser.service.ResourceOverrideStore
import com.phonepe.appandroid.lens.feature.resourcesbrowser.service.ResourcesBrowserService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveChannel
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.application.ApplicationCall
import io.ktor.utils.io.InternalAPI
import io.ktor.utils.io.readRemaining
import kotlinx.io.readString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

internal const val MAX_RESOURCE_OVERRIDE_PAYLOAD_BYTES = 64 * 1024

/**
 * HTTP API routes for the Resources Browser feature.
 */
internal fun Route.configureResourcesBrowserRoutes(
    context: Context,
    store: ResourceOverrideStore,
    browser: ResourcesBrowserService
) {

    get("/api/resources/strings") {
        call.respondResourceResult(
            browser.getStrings(context),
            "Unable to load string resources"
        )
    }

    get("/api/resources/colors") {
        call.respondResourceResult(
            browser.getColors(context),
            "Unable to load color resources"
        )
    }

    get("/api/resources/dimens") {
        call.respondResourceResult(
            browser.getDimens(context),
            "Unable to load dimension resources"
        )
    }

    get("/api/resources/export") {
        try {
            call.respondLensJson(browser.exportOverridesXml())
        } catch (e: Exception) {
            Log.e("ResourcesBrowserRoutes", "Export failed", e)
            call.respondResourceError(HttpStatusCode.InternalServerError, "Unable to export overrides")
        }
    }

    /**
     * POST /api/resources/override
     * Body: { "resName": "pkg:string/title", "type": "STRING|COLOR|DIMEN", "name": "title", "value": "..." }
     */
    post("/api/resources/override") {
        val ov = try {
            parseResourceOverrideRequest(call.receiveLimitedText())
        } catch (e: Exception) {
            call.respondResourceError(HttpStatusCode.BadRequest, "Invalid request body")
            return@post
        }
        try {
            store.setOverride(context, ov)
            call.respondLensJson(MessageResponse(true, "Override applied — screen refreshing"))
        } catch (e: NoSuchElementException) {
            call.respondResourceError(resourceFailureStatus(e), "Resource not found")
        } catch (e: IllegalArgumentException) {
            call.respondResourceError(resourceFailureStatus(e), "Invalid resource override")
        } catch (e: Exception) {
            Log.e("ResourcesBrowserRoutes", "Override failed for ${ov.resName}", e)
            call.respondResourceError(HttpStatusCode.InternalServerError, "Unable to apply override")
        }
    }

    /**
     * POST /api/resources/reset
     * Body: { "resName": "pkg:string/title" }  OR  {} to clear ALL.
     */
    post("/api/resources/reset") {
        val body = try {
            parseResourceResetBody(call.receiveLimitedText())
        } catch (e: Exception) {
            call.respondResourceError(HttpStatusCode.BadRequest, "Invalid request body")
            return@post
        }
        val resName = try {
            decodeResourceResetRequest(body).resName
        } catch (e: IllegalArgumentException) {
            call.respondResourceError(HttpStatusCode.BadRequest, "Invalid resource name")
            return@post
        }
        try {
            if (resName != null) {
                store.clearOverride(context, resName)
            } else {
                store.clearAll(context)
            }
            call.respondLensJson(OperationResponse(true))
        } catch (e: IllegalArgumentException) {
            call.respondResourceError(HttpStatusCode.BadRequest, "Invalid resource name")
        } catch (e: Exception) {
            Log.e("ResourcesBrowserRoutes", "Reset failed", e)
            call.respondResourceError(HttpStatusCode.InternalServerError, "Unable to reset overrides")
        }
    }
}

internal fun resourceFailureStatus(error: Throwable): HttpStatusCode = when (error) {
    is NoSuchElementException -> HttpStatusCode.NotFound
    is IllegalArgumentException -> HttpStatusCode.BadRequest
    else -> HttpStatusCode.InternalServerError
}

internal fun parseResourceOverrideRequest(text: String): ResourceOverrideStore.Override {
    val body = LensJson.parseToJsonElement(text).jsonObject
    for (field in listOf("resName", "type", "name", "value")) {
        require((body[field] as? JsonPrimitive)?.isString == true) { "$field must be a string" }
    }
    val request = LensJson.decodeFromJsonElement<ResourceOverrideRequest>(body)
    return ResourceOverrideStore.Override(
        resName = request.resName,
        type = ResourceOverrideStore.Type.valueOf(request.type.uppercase()),
        name = request.name,
        value = request.value
    )
}

internal fun parseResourceResetBody(text: String): JsonObject =
    LensJson.parseToJsonElement(text.ifBlank { "{}" }).jsonObject

internal fun decodeResourceResetRequest(body: JsonObject): ResourceResetRequest {
    if ("resName" in body) {
        require((body["resName"] as? JsonPrimitive)?.isString == true) { "resName must be a string" }
    }
    return LensJson.decodeFromJsonElement(body)
}

private suspend inline fun <reified T : Any> ApplicationCall.respondResourceResult(
    result: T?,
    error: String
) {
    if (result != null) {
        respondLensJson(result)
    } else {
        respondResourceError(HttpStatusCode.InternalServerError, error)
    }
}

private suspend fun ApplicationCall.respondResourceError(
    status: HttpStatusCode,
    message: String
) {
    respondLensJson(OperationResponse(false, message), status)
}

@OptIn(InternalAPI::class)
private suspend fun ApplicationCall.receiveLimitedText(): String {
    val source = receiveChannel().readRemaining(MAX_RESOURCE_OVERRIDE_PAYLOAD_BYTES.toLong() + 1L)
    val text = source.readString()
    require(text.toByteArray(Charsets.UTF_8).size <= MAX_RESOURCE_OVERRIDE_PAYLOAD_BYTES) {
        "Resource override payload exceeds $MAX_RESOURCE_OVERRIDE_PAYLOAD_BYTES bytes"
    }
    return text
}
