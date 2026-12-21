package com.phonepe.appandroid.lens.feature.database.routes

import android.content.Context
import com.phonepe.appandroid.lens.feature.database.batch.DatabaseBatchHistoryService
import com.phonepe.appandroid.lens.feature.database.batch.BatchQueryRequest
import com.phonepe.appandroid.lens.feature.database.service.DatabaseService
import com.phonepe.appandroid.lens.feature.database.service.DatabaseSqlGuard
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

internal fun Route.configureDatabaseBatchRoutes(context: Context) {
    post("/api/database/batch/execute") {
        try {

            val body = call.receiveText()

            // Parse and validate request
            val batchRequest = try {
                BatchQueryRequest.fromJson(body)
            } catch (e: IllegalArgumentException) {
                call.respondDatabaseError("invalid_database_request", e.message ?: "Invalid request format")
                return@post
            } catch (e: org.json.JSONException) {
                call.respondDatabaseError("invalid_database_request", "Malformed JSON: ${e.message}")
                return@post
            }

            if (batchRequest.queries.any { DatabaseSqlGuard.requiresWriteConfirmation(it.queryType.name) } && !batchRequest.confirmWrites) {
                call.respondDatabaseError(
                    "database_operation_failed",
                    "confirmWrites=true is required for SQL batches that may modify schema or data",
                    HttpStatusCode.Conflict
                )
                return@post
            }

            // Execute batch
            val result = DatabaseService.executeBatch(context, batchRequest)


            // CRITICAL: Add to history IMMEDIATELY after execution (even if partial failure)
            DatabaseBatchHistoryService.addToHistory(
                context,
                batchRequest,
                result
            )


            // Return result as JSON (200 OK)
            call.respondDatabaseData(result)

        } catch (e: Exception) {
            call.respondDatabaseError("database_operation_failed", "Server error: ${e.message}", HttpStatusCode.InternalServerError)
        }
    }

    /**
     * Get batch execution history.
     *
     * GET /api/database/batch/history
     *
     * Response: JSON array of BatchHistoryEntry objects (200 OK)
     * [
     *   {
     *     "batchId": "uuid",
     *     "timestamp": 1707321600000,
     *     "description": "...",
     *     "totalQueries": 5,
     *     "successfulQueries": 5,
     *     "failedQueries": 0,
     *     "executionTimeMs": 234,
     *     "queries": [...],
     *     "result": { "success": true, "stoppedAtIndex": null }
     *   },
     *   ...
     * ]
     */
}
