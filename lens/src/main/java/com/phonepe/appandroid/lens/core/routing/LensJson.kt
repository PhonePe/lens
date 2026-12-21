package com.phonepe.appandroid.lens.core.routing

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@OptIn(ExperimentalSerializationApi::class)
internal val LensJson = Json {
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}

@OptIn(ExperimentalSerializationApi::class)
internal val LensJsonWithNulls = Json(LensJson) { explicitNulls = true }

internal suspend inline fun <reified T> ApplicationCall.respondLensJson(
    payload: T,
    status: HttpStatusCode = HttpStatusCode.OK,
    format: Json = LensJson
) {
    respondText(format.encodeToString(payload), ContentType.Application.Json, status)
}

@Serializable
internal data class ErrorResponse(val error: String)

@Serializable
internal data class OperationResponse(val success: Boolean, val error: String? = null)

@Serializable
internal data class MessageResponse(val success: Boolean, val message: String)
