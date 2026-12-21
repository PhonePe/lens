package com.phonepe.appandroid.lens.feature.crash.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.crash.DevToolCrashLogger
import com.phonepe.appandroid.lens.feature.crash.service.CrashLoggerService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

@Serializable
private data class CrashCount(val count: Int)
@Serializable
private data class CrashClearResponse(
    val success: Boolean,
    val deletedCount: Int,
    val failedCount: Int,
    val error: String? = null
)

private suspend fun ApplicationCall.withCrashErrors(operation: suspend () -> Unit) {
    try {
        operation()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        LensLogger.e("CrashRoutes", "Crash log operation failed", error)
        respondLensJson(OperationResponse(false, "Crash log operation failed"), HttpStatusCode.InternalServerError)
    }
}

internal fun Route.configureCrashRoutes(context: Context) {
    DevToolCrashLogger.initializeStorage(context)

    get("/api/crash/list") {
        call.withCrashErrors {
            call.respondLensJson(CrashLoggerService.getAllCrashLogs())
        }
    }

    post("/api/crash/clear") {
        call.withCrashErrors {
            val result = CrashLoggerService.clearAllCrashes()
            val response = CrashClearResponse(
                result.success, result.deletedCount, result.failedCount,
                if (result.success) null else "Some crash logs could not be deleted"
            )
            val status = if (result.success) HttpStatusCode.OK else HttpStatusCode.InternalServerError
            call.respondLensJson(response, status)
        }
    }

    get("/api/crash/count") {
        call.withCrashErrors {
            call.respondLensJson(CrashCount(CrashLoggerService.getCrashCount()))
        }
    }
}
