package com.phonepe.appandroid.lens.feature.database.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.routing.LensJsonWithNulls
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.database.model.DatabaseApiResponse
import com.phonepe.appandroid.lens.feature.database.service.DatabaseScope
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import org.json.JSONObject

internal suspend inline fun <reified T : Any> ApplicationCall.parseDatabaseRequest(
    body: String
): T? {
    val request = try {
        LensJsonWithNulls.decodeFromString<T?>(body.ifBlank { "null" })
    } catch (error: SerializationException) {
        respondDatabaseError("invalid_request", "Malformed or invalid JSON request")
        return null
    }
    if (request == null) {
        respondDatabaseError("invalid_request", "A JSON request object is required")
    }
    return request
}

internal suspend fun ApplicationCall.requiredDatabaseValue(value: String?, name: String): String? {
    if (value.isNullOrBlank()) {
        respondDatabaseError("invalid_request", "$name is required")
        return null
    }
    return value
}

internal suspend fun ApplicationCall.respondDatabaseError(
    errorCode: String,
    message: String,
    status: HttpStatusCode = HttpStatusCode.BadRequest
) {
    respondLensJson(
        DatabaseApiResponse<JsonElement>(false, errorCode = errorCode, message = message),
        status, LensJsonWithNulls
    )
}

internal suspend fun ApplicationCall.respondDatabaseResult(result: JSONObject) {
    val fields = LensJsonWithNulls.decodeFromString<JsonObject>(result.toString())
    val hasError = fields.containsKey("error")
    val payloadSuccess = "success" !in fields || (fields["success"] as? JsonPrimitive)?.booleanOrNull == true
    if (payloadSuccess && !hasError) {
        respondDatabaseData(fields)
    } else {
        val error = fields.string(if (hasError) "error" else "message")
        respondDatabaseError(
            fields.string("errorCode") ?: "invalid_database_request",
            error ?: "Database operation failed"
        )
    }
}

private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull

internal suspend inline fun <reified T> ApplicationCall.respondDatabaseData(
    data: T, status: HttpStatusCode = HttpStatusCode.OK
) {
    respondLensJson(DatabaseApiResponse(true, data), status, LensJsonWithNulls)
}

internal suspend fun ApplicationCall.resolveDatabasePath(context: Context, name: String?): String? {
    if (name.isNullOrBlank()) {
        respondDatabaseError("database_name_required", "dbName is required")
        return null
    }
    return try {
        DatabaseScope.resolve(context, name).absolutePath
    } catch (error: IllegalArgumentException) {
        respondDatabaseError("invalid_database", error.message ?: "Invalid SQLite database")
        null
    }
}
