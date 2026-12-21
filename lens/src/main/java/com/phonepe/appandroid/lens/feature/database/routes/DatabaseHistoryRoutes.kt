package com.phonepe.appandroid.lens.feature.database.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.routing.MessageResponse
import com.phonepe.appandroid.lens.feature.database.batch.DatabaseBatchHistoryService
import com.phonepe.appandroid.lens.feature.database.service.DatabaseChangeHistoryService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

internal fun Route.configureDatabaseHistoryRoutes(context: Context) {
    get("/api/database/recent-changes") {
        try {
            val changes = DatabaseChangeHistoryService.getRecentChanges(context)
            call.respondDatabaseData(changes.map { it.toResponse() })
        } catch (e: Exception) {
            call.respondHistoryError(e.message ?: "Failed to get recent changes")
        }
    }

    post("/api/database/recent-changes/clear") {
        try {
            if (DatabaseChangeHistoryService.clearRecentChanges(context)) {
                call.respondDatabaseData(MessageResponse(true, "Recent changes cleared"))
            } else {
                call.respondDatabaseError("invalid_database_request", "Failed to clear recent changes")
            }
        } catch (e: Exception) {
            call.respondHistoryError(e.message ?: "Failed to clear recent changes")
        }
    }

    get("/api/database/batch/history") {
        try {
            val history = DatabaseBatchHistoryService.getHistory(context)
            call.respondDatabaseData(history.map { it.toResponse() })
        } catch (e: Exception) {
            call.respondHistoryError("Failed to load history: ${e.message}")
        }
    }

    get("/api/database/batch/history/{batchId}") {
        try {
            val batchId = call.parameters["batchId"].orEmpty()
            val entry = DatabaseBatchHistoryService.getHistoryEntry(context, batchId)
            if (entry != null) {
                call.respondDatabaseData(entry.toResponse())
            } else {
                call.respondDatabaseError("database_operation_failed", "Batch not found: $batchId", HttpStatusCode.NotFound)
            }
        } catch (e: Exception) {
            call.respondHistoryError("Failed to load batch: ${e.message}")
        }
    }

    post("/api/database/batch/history/clear") {
        try {
            DatabaseBatchHistoryService.clearHistory(context)
            call.respondDatabaseData(MessageResponse(true, "History cleared successfully"))
        } catch (e: Exception) {
            call.respondHistoryError("Failed to clear history: ${e.message}")
        }
    }

    get("/api/database/batch/history/stats") {
        try {
            call.respondDatabaseData(DatabaseBatchHistoryService.getHistoryStats(context))
        } catch (e: Exception) {
            call.respondHistoryError("Failed to load stats: ${e.message}")
        }
    }
}

private suspend fun ApplicationCall.respondHistoryError(message: String) {
    respondDatabaseError("database_operation_failed", message, HttpStatusCode.InternalServerError)
}
