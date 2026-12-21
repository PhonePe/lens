package com.phonepe.appandroid.lens.feature.database.batch

import com.phonepe.appandroid.lens.core.routing.LensJson
import kotlinx.serialization.json.JsonArray

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.phonepe.appandroid.lens.feature.database.service.DatabaseScope
import com.phonepe.appandroid.lens.feature.database.service.DatabaseService
import com.phonepe.appandroid.lens.feature.database.service.DatabaseSqlGuard
import org.json.JSONArray
import org.json.JSONObject

internal object DatabaseBatchService {

    /**
     * Resolve database name to absolute file path.
     *
     * JSON-Only Architecture: Frontend sends database name (e.g., "user_db"),
     * backend resolves it to absolute path using Android Context.
     *
     * @param context Android context for path resolution
     * @param dbName Database name (e.g., "user_db", "settings_db")
     * @return Absolute path to database file
     * @throws IllegalArgumentException if database file doesn't exist
     */
    fun resolveDatabasePath(context: Context, dbName: String): String {
        return DatabaseScope.resolve(context, dbName).absolutePath
    }

    /**
     * Execute a batch of SQL queries sequentially.
     *
     * JSON-Only Architecture: Each query specifies its target database via the "db" field.
     * Execution stops at the first error (Partial Success model).
     * All successful queries before the error are committed.
     *
     * @param context Android context for database path resolution
     * @param batchRequest The batch request containing queries to execute
     * @return BatchResult with detailed results for each query
     */
    fun executeBatch(context: Context, batchRequest: BatchQueryRequest): BatchResult {
        val startTime = System.currentTimeMillis()
        val results = mutableListOf<QueryResult>()
        var successCount = 0
        var failedCount = 0
        var stoppedAtIndex: Int? = null

        // Connection cache: Map<absolutePath, SQLiteDatabase>
        val connectionCache = mutableMapOf<String, SQLiteDatabase>()

        try {
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== BATCH EXECUTION START ===")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Batch ID: ${batchRequest.batchId}")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Total Queries: ${batchRequest.queries.size}")

            // Execute queries sequentially
            for (queryItem in batchRequest.queries) {
                val queryStartTime = System.currentTimeMillis()

                com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "--- Executing Query ${queryItem.index} ---")
                com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "DB Name: ${queryItem.dbName}")
                com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Type: ${queryItem.queryType}")
                com.phonepe.appandroid.lens.core.logging.LensLogger.d(
                    "DatabaseService",
                    "Query index ${queryItem.index} (${queryItem.queryType})"
                )

                if (DatabaseSqlGuard.requiresWriteConfirmation(queryItem.queryType.name)) {
                    com.phonepe.appandroid.lens.core.logging.LensLogger.w(
                        "DatabaseService",
                        "Executing explicitly confirmed SQL change for ${queryItem.dbName} (${queryItem.queryType})"
                    )
                }

                try {
                    // Resolve database path
                    val dbPath = resolveDatabasePath(context, queryItem.dbName)
                    com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Resolved Path: $dbPath")

                    // Get or open database connection (cache logic)
                    val db = connectionCache.getOrPut(dbPath) {
                        com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Opening new connection to: $dbPath")
                        SQLiteDatabase.openDatabase(
                            dbPath,
                            null,
                            SQLiteDatabase.OPEN_READWRITE
                        )
                    }

                    // Execute the query
                    val queryResult = executeSingleQuery(db, queryItem, queryStartTime)
                    results.add(queryResult)

                    if (queryResult.success) {
                        successCount++
                        com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Query ${queryItem.index} SUCCESS")
                    } else {
                        failedCount++
                        stoppedAtIndex = queryItem.index
                        com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Query ${queryItem.index} FAILED: ${queryResult.error}")
                        break // Stop on first error (Partial Success)
                    }

                } catch (e: IllegalArgumentException) {
                    // Database not found
                    val executionTime = System.currentTimeMillis() - queryStartTime
                    val errorResult = QueryResult(
                        index = queryItem.index,
                        success = false,
                        error = "Database error: ${e.message}",
                        rowsAffected = null,
                        resultRows = null,
                        resultColumns = null,
                        executionTimeMs = executionTime
                    )
                    results.add(errorResult)
                    failedCount++
                    stoppedAtIndex = queryItem.index
                    com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Query ${queryItem.index} DB NOT FOUND: ${e.message}")
                    break // Stop on first error

                } catch (e: Exception) {
                    // Unexpected error
                    val executionTime = System.currentTimeMillis() - queryStartTime
                    val errorResult = QueryResult(
                        index = queryItem.index,
                        success = false,
                        error = "Unexpected error: ${e.message}",
                        rowsAffected = null,
                        resultRows = null,
                        resultColumns = null,
                        executionTimeMs = executionTime
                    )
                    results.add(errorResult)
                    failedCount++
                    stoppedAtIndex = queryItem.index
                    com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Query ${queryItem.index} EXCEPTION", e)
                    break // Stop on first error
                }
            }

        } finally {
            // CRITICAL: Close all database connections in the cache
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Closing ${connectionCache.size} database connection(s)")
            connectionCache.values.forEach { db ->
                try {
                    db.close()
                    com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Connection closed successfully")
                } catch (e: Exception) {
                    com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Error closing database connection", e)
                }
            }
        }

        val totalTime = System.currentTimeMillis() - startTime

        com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== BATCH EXECUTION COMPLETE ===")
        com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Success: $successCount, Failed: $failedCount")
        com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Total Time: ${totalTime}ms")

        return BatchResult(
            batchId = batchRequest.batchId,
            success = (failedCount == 0),
            totalQueries = batchRequest.queries.size,
            successfulQueries = successCount,
            failedQueries = failedCount,
            queryResults = results,
            executionTimeMs = totalTime,
            stoppedAtIndex = stoppedAtIndex
        )
    }

    /**
     * Execute a single query and return its result.
     *
     * @param db Open SQLiteDatabase connection
     * @param queryItem The query to execute
     * @param startTime Start time for execution timing
     * @return QueryResult with execution details
     */
    private fun executeSingleQuery(
        db: SQLiteDatabase,
        queryItem: QueryItem,
        startTime: Long
    ): QueryResult {
        return try {
            when (queryItem.queryType) {
                QueryType.SELECT -> {
                    // Execute SELECT query and return result set
                    val cursor = db.rawQuery(queryItem.query, null)
                    val columns = cursor.columnNames.toList()
                    val rows = cursorToJsonArray(cursor)
                    cursor.close()

                    val executionTime = System.currentTimeMillis() - startTime

                    QueryResult(
                        index = queryItem.index,
                        success = true,
                        error = null,
                        rowsAffected = rows.length(),
                        resultRows = LensJson.decodeFromString<JsonArray>(rows.toString()),
                        resultColumns = columns,
                        executionTimeMs = executionTime
                    )
                }

                QueryType.INSERT, QueryType.UPDATE, QueryType.DELETE,
                QueryType.CREATE, QueryType.DROP, QueryType.ALTER -> {
                    // Execute write query
                    db.execSQL(queryItem.query)

                    // Get rows affected (only works for INSERT/UPDATE/DELETE)
                    val rowsAffected = if (queryItem.queryType in listOf(
                            QueryType.INSERT,
                            QueryType.UPDATE,
                            QueryType.DELETE
                        )) {
                        // Query the changes() function to get affected rows
                        val changesCursor = db.rawQuery("SELECT changes()", null)
                        val affected = if (changesCursor.moveToFirst()) {
                            changesCursor.getInt(0)
                        } else {
                            null
                        }
                        changesCursor.close()
                        affected
                    } else {
                        null
                    }

                    val executionTime = System.currentTimeMillis() - startTime

                    QueryResult(
                        index = queryItem.index,
                        success = true,
                        error = null,
                        rowsAffected = rowsAffected,
                        resultRows = null,
                        resultColumns = null,
                        executionTimeMs = executionTime
                    )
                }

                QueryType.OTHER -> {
                    // Execute unknown query type
                    db.execSQL(queryItem.query)

                    val executionTime = System.currentTimeMillis() - startTime

                    QueryResult(
                        index = queryItem.index,
                        success = true,
                        error = null,
                        rowsAffected = null,
                        resultRows = null,
                        resultColumns = null,
                        executionTimeMs = executionTime
                    )
                }
            }

        } catch (e: android.database.sqlite.SQLiteException) {
            // SQLite-specific error
            val executionTime = System.currentTimeMillis() - startTime
            QueryResult(
                index = queryItem.index,
                success = false,
                error = "SQLite error: ${e.message}",
                rowsAffected = null,
                resultRows = null,
                resultColumns = null,
                executionTimeMs = executionTime
            )
        } catch (e: Exception) {
            // Generic error
            val executionTime = System.currentTimeMillis() - startTime
            QueryResult(
                index = queryItem.index,
                success = false,
                error = "Error: ${e.message}",
                rowsAffected = null,
                resultRows = null,
                resultColumns = null,
                executionTimeMs = executionTime
            )
        }
    }

    private fun cursorToJsonArray(cursor: Cursor): JSONArray {
        val rows = JSONArray()
        while (cursor.moveToNext()) {
            val row = JSONObject()
            for (index in 0 until cursor.columnCount) {
                val value = when (cursor.getType(index)) {
                    Cursor.FIELD_TYPE_NULL -> null
                    Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                    Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
                    Cursor.FIELD_TYPE_STRING -> cursor.getString(index)
                    Cursor.FIELD_TYPE_BLOB -> "[BLOB]"
                    else -> cursor.getString(index)
                }
                row.put(cursor.getColumnName(index), value)
            }
            rows.put(row)
        }
        return rows
    }
}
