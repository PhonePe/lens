package com.phonepe.appandroid.lens.feature.sharedpreferences.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.model.PreferenceEntry
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.sharedpreferences.service.SharedPreferencesService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable

/**
 * Routes for SharedPreferences feature.
 */
internal fun Route.configureSharedPreferencesRoutes(
    context: Context
) {
    // API endpoints for SharedPreferences
    get("/api/sharedprefs/files") {
        try {
            val files = SharedPreferencesService.getAllSharedPreferencesFiles(context)
            call.respondLensJson(files)
        } catch (e: Exception) {
            Log.e("SharedPreferencesRoutes", "Unable to list preference files", e)
            call.respondPreferenceFailure(HttpStatusCode.InternalServerError, SharedPreferencesService.Failure.INTERNAL_ERROR)
        }
    }

    get("/api/sharedprefs/all") {
        try {
            val prefs = SharedPreferencesService.getAllSharedPreferences(context)
            call.respondLensJson(prefs.map(PreferenceEntry::toResponse))
        } catch (e: Exception) {
            Log.e("SharedPreferencesRoutes", "Unable to list preferences", e)
            call.respondPreferenceFailure(HttpStatusCode.InternalServerError, SharedPreferencesService.Failure.INTERNAL_ERROR)
        }
    }

    get("/api/sharedprefs/file/{fileName}") {
        val fileName = call.parameters["fileName"] ?: ""
        try {
            val prefs = SharedPreferencesService.getPreferencesFromFile(context, fileName)
            call.respondLensJson(prefs.map(PreferenceEntry::toResponse))
        } catch (e: SharedPreferencesService.PreferenceAccessException) {
            call.respondPreferenceFailure(statusFor(e.failure), e.failure)
        } catch (e: Exception) {
            Log.e("SharedPreferencesRoutes", "Unable to read preferences (file=$fileName)", e)
            call.respondPreferenceFailure(HttpStatusCode.InternalServerError, SharedPreferencesService.Failure.INTERNAL_ERROR)
        }
    }

    post("/api/sharedprefs/update") {
        val params = try {
            call.receiveParameters()
        } catch (e: Exception) {
            Log.w("SharedPreferencesRoutes", "Rejected malformed update request")
            call.respondPreferenceFailure(HttpStatusCode.BadRequest, SharedPreferencesService.Failure.INVALID_INPUT)
            return@post
        }
        val fileName = params["fileName"] ?: ""
        val key = params["key"] ?: ""
        val value = params["value"] ?: ""

        val result = SharedPreferencesService.updatePreference(
            context,
            fileName,
            key,
            value
        )

        // Track analytics for edit action
        if (result.success) {
            try {
                Lens.options.analyticsCallback?.onActionPerformed(
                    com.phonepe.appandroid.lens.core.analytics.LensAnalyticsEvent(
                        eventName = "lens_sharedprefs_edit",
                        sectionName = "sharedprefs",
                        metadata = mapOf(
                            "action" to "edit",
                            "fileName" to fileName,
                            "key" to key,
                            "source" to "web_inspector"
                        )
                    )
                )
            } catch (e: Exception) {
                Log.w("SharedPreferencesRoutes", "Analytics callback failed for preference edit", e)
            }
        }

        call.respondOperationResult(result)
    }

    post("/api/sharedprefs/delete") {
        val params = try {
            call.receiveParameters()
        } catch (e: Exception) {
            Log.w("SharedPreferencesRoutes", "Rejected malformed delete request")
            call.respondPreferenceFailure(HttpStatusCode.BadRequest, SharedPreferencesService.Failure.INVALID_INPUT)
            return@post
        }
        val fileName = params["fileName"] ?: ""
        val key = params["key"] ?: ""

        val result =
            SharedPreferencesService.deletePreference(context, fileName, key)

        // Track analytics for delete action
        if (result.success) {
            try {
                Lens.options.analyticsCallback?.onActionPerformed(
                    com.phonepe.appandroid.lens.core.analytics.LensAnalyticsEvent(
                        eventName = "lens_sharedprefs_delete",
                        sectionName = "sharedprefs",
                        metadata = mapOf(
                            "action" to "delete",
                            "fileName" to fileName,
                            "key" to key,
                            "source" to "web_inspector"
                        )
                    )
                )
            } catch (e: Exception) {
                Log.w("SharedPreferencesRoutes", "Analytics callback failed for preference delete", e)
            }
        }

        call.respondOperationResult(result)
    }

    // Recent Changes API endpoints
    get("/api/sharedprefs/recent-changes") {
        try {
            val changes = SharedPreferencesService.getRecentChanges(context)
            call.respondLensJson(changes)
        } catch (e: Exception) {
            Log.e("SharedPreferencesRoutes", "Unable to read recent preference changes", e)
            call.respondPreferenceFailure(HttpStatusCode.InternalServerError, SharedPreferencesService.Failure.INTERNAL_ERROR)
        }
    }

    post("/api/sharedprefs/clear-recent-changes") {
        val success = SharedPreferencesService.clearRecentChanges(context)
        if (!success) {
            Log.e("SharedPreferencesRoutes", "Unable to clear recent preference changes")
            call.respondPreferenceFailure(HttpStatusCode.InternalServerError, SharedPreferencesService.Failure.INTERNAL_ERROR)
        } else {
            call.respondLensJson(OperationResponse(true))
        }
    }

    // Add new key endpoint
    post("/api/sharedprefs/add") {
        val params = try {
            call.receiveParameters()
        } catch (e: Exception) {
            Log.w("SharedPreferencesRoutes", "Rejected malformed add request")
            call.respondPreferenceFailure(HttpStatusCode.BadRequest, SharedPreferencesService.Failure.INVALID_INPUT)
            return@post
        }
        val fileName = params["fileName"] ?: ""
        val key = params["key"] ?: ""
        val value = params["value"] ?: ""
        val valueType = params["valueType"] ?: "String"

        val result = SharedPreferencesService.addNewPreference(
            context,
            fileName,
            key,
            value,
            valueType
        )

        // Track analytics for add action
        if (result.success) {
            try {
                Lens.options.analyticsCallback?.onActionPerformed(
                    com.phonepe.appandroid.lens.core.analytics.LensAnalyticsEvent(
                        eventName = "lens_sharedprefs_add",
                        sectionName = "sharedprefs",
                        metadata = mapOf(
                            "action" to "add",
                            "fileName" to fileName,
                            "key" to key,
                            "valueType" to valueType,
                            "source" to "web_inspector"
                        )
                    )
                )
            } catch (e: Exception) {
                Log.w("SharedPreferencesRoutes", "Analytics callback failed for preference add", e)
            }
        }

        val failure = result.failure
        val status = when {
            result.success -> HttpStatusCode.OK
            failure != null -> statusFor(failure)
            else -> HttpStatusCode.InternalServerError
        }
        val error = if (result.success) null
        else failure?.message ?: result.error ?: SharedPreferencesService.Failure.INTERNAL_ERROR.message
        call.respondLensJson(OperationResponse(result.success, error), status)
    }

    // Check if key exists endpoint
    get("/api/sharedprefs/key-exists") {
        val fileName = call.request.queryParameters["fileName"] ?: ""
        val key = call.request.queryParameters["key"] ?: ""

        val result = SharedPreferencesService.keyExists(context, fileName, key)
        if (result.failure != null) {
            call.respondPreferenceFailure(statusFor(result.failure), result.failure)
        } else {
            call.respondLensJson(PreferenceExistsResponse(result.exists))
        }
    }
}

@Serializable
private data class PreferenceResponse(val fileName: String, val key: String, val value: String, val type: String)

@Serializable
private data class PreferenceExistsResponse(val exists: Boolean)

private fun PreferenceEntry.toResponse() = PreferenceResponse(
    fileName, key, SharedPreferencesService.valueToString(value), SharedPreferencesService.valueType(value)
)

internal fun statusFor(failure: SharedPreferencesService.Failure): HttpStatusCode = when (failure) {
    SharedPreferencesService.Failure.INVALID_INPUT,
    SharedPreferencesService.Failure.INVALID_VALUE,
    SharedPreferencesService.Failure.UNSUPPORTED_TYPE -> HttpStatusCode.BadRequest
    SharedPreferencesService.Failure.INTERNAL_FILE -> HttpStatusCode.Forbidden
    SharedPreferencesService.Failure.NOT_FOUND -> HttpStatusCode.NotFound
    SharedPreferencesService.Failure.INTERNAL_ERROR -> HttpStatusCode.InternalServerError
}

private suspend fun ApplicationCall.respondOperationResult(
    result: SharedPreferencesService.OperationResult
) {
    val failure = result.failure
    val status = if (result.success) HttpStatusCode.OK
    else statusFor(failure ?: SharedPreferencesService.Failure.INTERNAL_ERROR)
    val error = if (result.success) null else (failure ?: SharedPreferencesService.Failure.INTERNAL_ERROR).message
    respondLensJson(OperationResponse(result.success, error), status)
}

private suspend fun ApplicationCall.respondPreferenceFailure(
    status: HttpStatusCode,
    failure: SharedPreferencesService.Failure
) {
    respondLensJson(OperationResponse(false, failure.message), status)
}
