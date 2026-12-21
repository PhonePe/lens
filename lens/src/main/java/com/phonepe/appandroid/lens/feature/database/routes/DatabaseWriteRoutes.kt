package com.phonepe.appandroid.lens.feature.database.routes

import android.content.Context
import com.phonepe.appandroid.lens.feature.database.model.DatabaseInsertRowRequest
import com.phonepe.appandroid.lens.feature.database.model.DatabaseOriginalRowMutationRequest
import com.phonepe.appandroid.lens.feature.database.model.DatabaseRowMutationRequest
import com.phonepe.appandroid.lens.feature.database.model.toDatabaseValue
import com.phonepe.appandroid.lens.feature.database.model.toDatabaseValues
import com.phonepe.appandroid.lens.feature.database.service.DatabaseChangeHistoryService
import com.phonepe.appandroid.lens.feature.database.service.DatabaseService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

internal fun Route.configureDatabaseWriteRoutes(context: Context) {
    post("/api/database/write-query") {
        val params = call.receiveParameters()
        val dbPath = call.resolveDatabasePath(context, params["dbName"]) ?: return@post
        if (params["confirmWrite"] != "true") {
            call.respondDatabaseError(
                "database_operation_failed", "confirmWrite=true is required for raw SQL writes",
                HttpStatusCode.Conflict
            )
            return@post
        }
        val query = params["query"] ?: ""

        val result = DatabaseService.executeWriteQuery(dbPath, query)
        com.phonepe.appandroid.lens.core.logging.LensLogger.w(
            "Database",
            "Raw SQL write requested for ${java.io.File(dbPath).name}; explicit confirmation supplied"
        )
        call.respondDatabaseResult(result)
    }

    post("/api/database/insert-row") {
        val body = call.receiveText()
        val request = call.parseDatabaseRequest<DatabaseInsertRowRequest>(body) ?: return@post
        val dbPath = call.resolveDatabasePath(context, request.dbName) ?: return@post
        val tableName = call.requiredDatabaseValue(request.tableName, "tableName") ?: return@post
        val values = request.values?.toDatabaseValues()
        if (values == null) {
            call.respondDatabaseError("invalid_request", "values is required")
            return@post
        }

        val result = DatabaseService.insertRow(dbPath, tableName, values)

        // Track the change if successful
        if (result.optBoolean("success", false)) {
            val databaseName = java.io.File(dbPath).name
            val columnsPreview = values.keys.take(3).joinToString(", ")
            val summary = "Inserted row ($columnsPreview)"

            DatabaseChangeHistoryService.trackRecentChange(
                context, DatabaseChangeHistoryService.DatabaseRecentChange(
                databaseName = databaseName,
                tableName = tableName,
                changeType = "insert",
                rowsAffected = 1,
                timestamp = System.currentTimeMillis(),
                summary = summary,
                details = values.mapValues { it.value }
            ))
        }

        call.respondDatabaseResult(result)
    }

    post("/api/database/update-row") {
        val body = call.receiveText()
        val request = call.parseDatabaseRequest<DatabaseRowMutationRequest>(body) ?: return@post
        val dbPath = call.resolveDatabasePath(context, request.dbName) ?: return@post
        val tableName = call.requiredDatabaseValue(request.tableName, "tableName") ?: return@post
        val rowId = request.rowId
        if (rowId == null) {
            call.respondDatabaseError("invalid_request", "rowId is required")
            return@post
        }
        val updates = request.updates?.toDatabaseValues()
        if (updates == null) {
            call.respondDatabaseError("invalid_request", "updates is required")
            return@post
        }
        val result = DatabaseService.updateRow(dbPath, tableName, rowId.toDatabaseValue(), updates, request.idColumn)

        call.respondDatabaseResult(result)
    }

    post("/api/database/delete-row") {
        val body = call.receiveText()
        val request = call.parseDatabaseRequest<DatabaseRowMutationRequest>(body) ?: return@post
        val dbPath = call.resolveDatabasePath(context, request.dbName) ?: return@post
        val tableName = call.requiredDatabaseValue(request.tableName, "tableName") ?: return@post
        val rowId = request.rowId
        if (rowId == null) {
            call.respondDatabaseError("invalid_request", "rowId is required")
            return@post
        }
        val idColumn = request.idColumn
        val rowIdValue = rowId.toDatabaseValue()
        val result = DatabaseService.deleteRow(dbPath, tableName, rowIdValue, idColumn)

        // Track the change if successful
        if (result.optBoolean("success", false)) {
            val databaseName = java.io.File(dbPath).name
            val rowsAffected = result.optInt("rowsAffected", 1)
            val summary = "Deleted row (${idColumn ?: "id"}=$rowIdValue)"

            DatabaseChangeHistoryService.trackRecentChange(
                context, DatabaseChangeHistoryService.DatabaseRecentChange(
                    databaseName = databaseName,
                    tableName = tableName,
                    changeType = "delete",
                    rowsAffected = rowsAffected,
                    timestamp = System.currentTimeMillis(),
                    summary = summary,
                    details = mapOf((idColumn ?: "id") to rowIdValue)
                )
            )
        }


        call.respondDatabaseResult(result)
    }

    // ==================== COMPOSITE PRIMARY KEY SUPPORT ENDPOINTS ====================

    /**
     * Update a row using original row data for identification.
     * Supports tables with composite primary keys.
     *
     * POST /api/database/update-row-v2
     *
     * Request Body:
     * {
     *   "dbName": "database.db",
     *   "tableName": "table_name",
     *   "originalRow": { "col1": "val1", "col2": "val2", ... },
     *   "updates": { "col1": "new_val1", ... }
     * }
     */
    post("/api/database/update-row-v2") {
        val body = call.receiveText()
        val request = call.parseDatabaseRequest<DatabaseOriginalRowMutationRequest>(body) ?: return@post
        val dbPath = call.resolveDatabasePath(context, request.dbName) ?: return@post
        val tableName = call.requiredDatabaseValue(request.tableName, "tableName") ?: return@post
        val originalRow = request.originalRow?.toDatabaseValues()
        if (originalRow == null) {
            call.respondDatabaseError("invalid_request", "originalRow is required")
            return@post
        }
        val updates = request.updates?.toDatabaseValues()
        if (updates == null) {
            call.respondDatabaseError("invalid_request", "updates is required")
            return@post
        }

        try {
            val result =
                DatabaseService.updateRowWithOriginalData(dbPath, tableName, originalRow, updates)

            // Track the change if successful
            if (result.optBoolean("success", false)) {
                val databaseName = java.io.File(dbPath).name
                val rowsAffected = result.optInt("rowsAffected", 1)

                // Find fields that actually changed (compare old vs new values)
                val changedFields = mutableMapOf<String, Any?>()
                val oldValues = mutableMapOf<String, Any?>()

                updates.forEach { (key, newValue) ->
                    val oldValue = originalRow[key]
                    // Compare as strings to handle type differences
                    val oldStr = oldValue?.toString() ?: ""
                    val newStr = newValue?.toString() ?: ""
                    if (oldStr != newStr) {
                        changedFields[key] = newValue
                        oldValues[key] = oldValue
                    }
                }

                // Build summary of actual changes
                val changedColumns = changedFields.keys.take(3).joinToString(", ")
                val summary = if (changedFields.isEmpty()) {
                    "No fields changed"
                } else if (changedFields.size > 3) {
                    "Updated $changedColumns and ${changedFields.size - 3} more"
                } else {
                    "Updated $changedColumns"
                }

                DatabaseChangeHistoryService.trackRecentChange(
                    context, DatabaseChangeHistoryService.DatabaseRecentChange(
                    databaseName = databaseName,
                    tableName = tableName,
                    changeType = "update",
                    rowsAffected = rowsAffected,
                    timestamp = System.currentTimeMillis(),
                    summary = summary,
                    details = changedFields.mapValues { it.value },
                    oldValues = oldValues.mapValues { it.value }
                ))
            }


            call.respondDatabaseResult(result)
        } catch (e: Exception) {
            call.respondDatabaseError("invalid_database_request", "Request parsing failed: ${e.message}")
        }
    }

    /**
     * Delete a row using original row data for identification.
     * Supports tables with composite primary keys.
     *
     * POST /api/database/delete-row-v2
     *
     * Request Body:
     * {
     *   "dbName": "database.db",
     *   "tableName": "table_name",
     *   "originalRow": { "col1": "val1", "col2": "val2", ... }
     * }
     */
    post("/api/database/delete-row-v2") {
        val body = call.receiveText()
        val request = call.parseDatabaseRequest<DatabaseOriginalRowMutationRequest>(body) ?: return@post
        val dbPath = call.resolveDatabasePath(context, request.dbName) ?: return@post
        val tableName = call.requiredDatabaseValue(request.tableName, "tableName") ?: return@post
        val originalRow = request.originalRow?.toDatabaseValues()
        if (originalRow == null) {
            call.respondDatabaseError("invalid_request", "originalRow is required")
            return@post
        }

        try {
            val result = DatabaseService.deleteRowWithOriginalData(dbPath, tableName, originalRow)

            // Track the change if successful
            if (result.optBoolean("success", false)) {
                val databaseName = java.io.File(dbPath).name
                val rowsAffected = result.optInt("rowsAffected", 1)

                // Build summary of deletion
                val keyPreview =
                    originalRow.entries.take(2).joinToString(", ") { "${it.key}=${it.value}" }
                val summary = "Deleted row ($keyPreview)"

                DatabaseChangeHistoryService.trackRecentChange(
                    context, DatabaseChangeHistoryService.DatabaseRecentChange(
                    databaseName = databaseName,
                    tableName = tableName,
                    changeType = "delete",
                    rowsAffected = rowsAffected,
                    timestamp = System.currentTimeMillis(),
                    summary = summary,
                    details = originalRow.mapValues { it.value }
                ))
            }


            call.respondDatabaseResult(result)
        } catch (e: Exception) {
            call.respondDatabaseError("invalid_database_request", "Request parsing failed: ${e.message}")
        }
    }

    // ==================== DATABASE RECENT CHANGES API ENDPOINTS ====================

    /**
     * Get recent database changes (edits, inserts, deletes).
     *
     * GET /api/database/recent-changes
     *
     * Response: JSON array of recent changes
     */
}
