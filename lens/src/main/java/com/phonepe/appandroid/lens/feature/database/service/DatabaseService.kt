package com.phonepe.appandroid.lens.feature.database.service

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.phonepe.appandroid.lens.feature.database.batch.BatchQueryRequest
import com.phonepe.appandroid.lens.feature.database.batch.BatchResult
import com.phonepe.appandroid.lens.feature.database.batch.DatabaseBatchService
import kotlinx.serialization.Serializable
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

internal object DatabaseService {

    @Serializable
    data class DatabaseInfo(
        val name: String,
        val size: Long
    )

    @Serializable
    data class TableInfo(
        val name: String,
        val sql: String
    )

    fun getAllDatabases(context: Context): List<DatabaseInfo> {
        val databases = mutableListOf<DatabaseInfo>()
        val dbDir = context.getDatabasePath("scope-check").parentFile
            ?: throw IllegalStateException("SQLite database directory is unavailable")

        if (dbDir.exists() && dbDir.isDirectory) {
            val files = dbDir.listFiles() ?: throw IllegalStateException("SQLite database directory cannot be read")
            files.forEach { file ->
                if (file.isFile && !file.name.endsWith("-journal") && !file.name.endsWith("-wal") && !file.name.endsWith("-shm")) {
                    databases.add(
                        DatabaseInfo(
                            name = file.name,
                            size = file.length()
                        )
                    )
                }
            }
        }

        return databases.sortedBy { it.name }
    }

    fun getTables(dbPath: String): List<TableInfo> {
        val tables = mutableListOf<TableInfo>()
        var db: SQLiteDatabase? = null

        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY)
            db.rawQuery(
                "SELECT name, sql FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0)
                    val sql = cursor.getString(1) ?: ""
                    tables.add(TableInfo(name, sql))
                }
            }
        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Failed to get SQLite tables", e)
            throw e
        } finally {
            db?.close()
        }

        return tables
    }

    fun getTableData(dbPath: String, tableName: String, limit: Int = 100, offset: Int = 0): JSONObject {
        val result = JSONObject()
        var db: SQLiteDatabase? = null

        try {
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== GET TABLE DATA ===")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "DB Path: $dbPath")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Table: $tableName")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Limit: $limit, Offset: $offset")

            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY)
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Database opened successfully")

            val cursor = db.rawQuery("SELECT * FROM `$tableName` LIMIT $limit OFFSET $offset", null)
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Query executed, cursor count: ${cursor.count}")

            result.put("columns", JSONArray(cursor.columnNames.toList()))
            result.put("rows", cursorToJsonArray(cursor))
            result.put("totalRows", cursor.count)

            cursor.close()
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Table data retrieved successfully")
        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "ERROR getting table data: ${e.message}", e)
            result.put("error", e.message ?: "Unknown error")
        } finally {
            db?.close()
        }

        return result
    }

    fun executeQuery(dbPath: String, query: String): JSONObject {
        val result = JSONObject()
        var db: SQLiteDatabase? = null

        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY)

            // Check if it's a SELECT query
            if (!DatabaseSqlGuard.readQueryAllowed(query)) {
                result.put("error", "Only SELECT queries are allowed for safety")
                return result
            }

            val cursor = db.rawQuery(query, null)

            result.put("columns", JSONArray(cursor.columnNames.toList()))
            result.put("rows", cursorToJsonArray(cursor))
            result.put("totalRows", cursor.count)
            result.put("success", true)

            cursor.close()
        } catch (e: Exception) {
            result.put("error", e.message ?: "Query execution failed")
            result.put("success", false)
        } finally {
            db?.close()
        }

        return result
    }

    private fun cursorToJsonArray(cursor: Cursor): JSONArray {
        val jsonArray = JSONArray()

        while (cursor.moveToNext()) {
            val rowObject = JSONObject()
            for (i in 0 until cursor.columnCount) {
                val columnName = cursor.getColumnName(i)
                val value = when (cursor.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> null
                    Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
                    Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i)
                    Cursor.FIELD_TYPE_STRING -> cursor.getString(i)
                    Cursor.FIELD_TYPE_BLOB -> "[BLOB]"
                    else -> cursor.getString(i)
                }
                rowObject.put(columnName, value)
            }
            jsonArray.put(rowObject)
        }

        return jsonArray
    }

    fun getTableSchema(dbPath: String, tableName: String): String =
        DatabaseSchemaService.getTableSchema(dbPath, tableName)

    fun getTableSchemaDetails(dbPath: String, tableName: String): JSONObject =
        DatabaseSchemaService.getTableSchemaDetails(dbPath, tableName)

    fun executeWriteQuery(dbPath: String, query: String): JSONObject {
        val result = JSONObject()
        var db: SQLiteDatabase? = null

        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READWRITE)

            val trimmedQuery = query.trim().uppercase()

            // Only allow INSERT, UPDATE, DELETE queries
            if (!trimmedQuery.startsWith("INSERT") &&
                !trimmedQuery.startsWith("UPDATE") &&
                !trimmedQuery.startsWith("DELETE")) {
                result.put("error", "Only INSERT, UPDATE, DELETE queries are allowed")
                result.put("success", false)
                return result
            }

            db.execSQL(query)

            result.put("success", true)
            result.put("message", "Query executed successfully")

        } catch (e: Exception) {
            result.put("error", e.message ?: "Query execution failed")
            result.put("success", false)
        } finally {
            db?.close()
        }

        return result
    }

    /**
     * Update a specific row in a table - GENERIC for all tables and all PK types
     * @param dbPath Database path
     * @param tableName Table name
     * @param rowId The ID of the row to update (can be String, Long, Int, etc.)
     * @param updates Map of column names to new values
     * @param idColumn The primary key column name (optional, defaults to auto-detection)
     * @return JSONObject with success status
     */
    fun updateRow(dbPath: String, tableName: String, rowId: Any?, updates: Map<String, Any?>, idColumn: String? = null): JSONObject {
        val result = JSONObject()
        var db: SQLiteDatabase? = null

        try {
            // Open database once for all operations
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READWRITE)

            // Detect primary key column and type using PRAGMA (within same DB connection)
            var pkColumn = idColumn
            var pkType = "TEXT"

            if (pkColumn == null) {
                val pragmaCursor = db.rawQuery("PRAGMA table_info(`$tableName`)", null)
                var firstColumn = ""
                var firstColumnType = "TEXT"
                var foundPk = false

                while (pragmaCursor.moveToNext()) {
                    val columnName = pragmaCursor.getString(1)  // name
                    val columnType = pragmaCursor.getString(2)  // type
                    val isPk = pragmaCursor.getInt(5)           // pk

                    if (firstColumn.isEmpty()) {
                        firstColumn = columnName
                        firstColumnType = columnType
                    }

                    if (isPk > 0) {
                        pkColumn = columnName
                        pkType = columnType.uppercase()
                        foundPk = true
                        break
                    }
                }
                pragmaCursor.close()

                // If no PK found, use first column
                if (!foundPk && firstColumn.isNotEmpty()) {
                    pkColumn = firstColumn
                }
            }

            if (pkColumn == null || pkColumn.isEmpty()) {
                result.put("success", false)
                result.put("error", "Could not determine primary key column for table '$tableName'")
                return result
            }

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== UPDATE ROW ===")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Table: $tableName")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "PK Column: $pkColumn (Type: $pkType)")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "PK Value: $rowId (Type: ${rowId?.javaClass?.simpleName})")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Updates: $updates")

            // Build ContentValues from updates - EXCLUDE PRIMARY KEY COLUMN
            val contentValues = android.content.ContentValues()
            updates.forEach { (key, value) ->
                // Skip primary key column - cannot update PK
                if (key.equals(pkColumn, ignoreCase = true)) {
                    com.phonepe.appandroid.lens.core.logging.LensLogger.w("DatabaseService", "Skipping primary key column '$key' from updates")
                    return@forEach
                }

                when (value) {
                    null -> contentValues.putNull(key)
                    is String -> contentValues.put(key, value)
                    is Int -> contentValues.put(key, value)
                    is Long -> contentValues.put(key, value)
                    is Double -> contentValues.put(key, value)
                    is Float -> contentValues.put(key, value)
                    is Boolean -> contentValues.put(key, if (value) 1 else 0)
                    is ByteArray -> contentValues.put(key, value)
                    else -> contentValues.put(key, value.toString())
                }
            }

            // Check if there are any columns to update after excluding PK
            if (contentValues.size() == 0) {
                result.put("success", false)
                result.put("error", "No columns to update (primary key cannot be updated)")
                com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "UPDATE FAILED: No columns to update")
                return result
            }

            // Build WHERE clause - handle different PK types
            val whereClause = "`$pkColumn` = ?"
            val whereArgs = arrayOf(when (rowId) {
                is String -> rowId
                is Int -> rowId.toString()
                is Long -> rowId.toString()
                is Double -> rowId.toString()
                is Float -> rowId.toString()
                else -> rowId.toString()
            })

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "WHERE Clause: $whereClause")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "WHERE Args: [${whereArgs.joinToString()}]")

            // Check if row exists first
            val checkCursor = db.rawQuery("SELECT COUNT(*) FROM `$tableName` WHERE `$pkColumn` = ?", whereArgs)
            checkCursor.moveToFirst()
            val rowCount = checkCursor.getInt(0)
            checkCursor.close()

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Row exists: ${rowCount > 0} (count: $rowCount)")

            if (rowCount == 0) {
                result.put("success", false)
                result.put("error", "Row not found in table '$tableName' with $pkColumn = '$rowId'")
                com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "UPDATE FAILED: Row not found")
                return result
            }

            // Perform the update
            val rowsAffected = db.update(tableName, contentValues, whereClause, whereArgs)

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Rows affected: $rowsAffected")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== UPDATE COMPLETE ===")

            if (rowsAffected > 0) {
                result.put("success", true)
                result.put("message", "Row updated successfully")
                result.put("rowsAffected", rowsAffected)
                result.put("primaryKey", pkColumn)
                result.put("primaryKeyValue", rowId.toString())
            } else {
                result.put("success", false)
                result.put("error", "Update failed - no rows affected")
                com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "UPDATE FAILED: No rows affected")
            }

        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "UPDATE ERROR: ${e.message}", e)
            result.put("error", "Update failed: ${e.message}")
            result.put("success", false)
        } finally {
            db?.close()
        }

        return result
    }

    /**
     * Update a row using original row data for identification - supports COMPOSITE PRIMARY KEYS
     * This is the preferred method for tables with composite primary keys or no explicit PK.
     *
     * @param dbPath Database path
     * @param tableName Table name
     * @param originalRow The original row data (all columns and their values before edit)
     * @param updates Map of column names to new values
     * @return JSONObject with success status
     */
    fun updateRowWithOriginalData(
        dbPath: String,
        tableName: String,
        originalRow: Map<String, Any?>,
        updates: Map<String, Any?>
    ): JSONObject {
        val result = JSONObject()
        var db: SQLiteDatabase? = null

        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READWRITE)

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== UPDATE ROW (COMPOSITE KEY SUPPORT) ===")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Table: $tableName")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Original Row: $originalRow")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Updates: $updates")

            // Get table schema to identify primary key columns
            val pragmaCursor = db.rawQuery("PRAGMA table_info(`$tableName`)", null)
            val pkColumns = mutableListOf<Pair<String, String>>() // columnName to type
            val allColumns = mutableListOf<String>()

            while (pragmaCursor.moveToNext()) {
                val columnName = pragmaCursor.getString(1)
                val columnType = pragmaCursor.getString(2)
                val pkIndex = pragmaCursor.getInt(5)

                allColumns.add(columnName)

                if (pkIndex > 0) {
                    pkColumns.add(Pair(columnName, columnType))
                }
            }
            pragmaCursor.close()

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "PK Columns found: ${pkColumns.map { it.first }}")

            // Build WHERE clause using primary key columns, or ALL columns if no PK
            val whereColumns: List<String>
            val whereValues: MutableList<String>

            if (pkColumns.isNotEmpty()) {
                // Use primary key columns for WHERE clause
                whereColumns = pkColumns.map { it.first }
                whereValues = mutableListOf()

                for (pkCol in whereColumns) {
                    val value = originalRow[pkCol]
                    whereValues.add(value?.toString() ?: "")
                }

                com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Using ${pkColumns.size} PK column(s) for WHERE: $whereColumns")
            } else {
                // No PK - use ALL original column values to uniquely identify the row
                whereColumns = allColumns
                whereValues = mutableListOf()

                for (col in whereColumns) {
                    val value = originalRow[col]
                    whereValues.add(value?.toString() ?: "")
                }

                com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "No PK found, using ALL columns for WHERE: $whereColumns")
            }

            // Build ContentValues - exclude PK columns from updates
            val contentValues = android.content.ContentValues()
            val pkColumnNames = pkColumns.map { it.first.lowercase() }

            updates.forEach { (key, value) ->
                // Skip primary key columns
                if (pkColumnNames.contains(key.lowercase())) {
                    com.phonepe.appandroid.lens.core.logging.LensLogger.w("DatabaseService", "Skipping PK column '$key' from updates")
                    return@forEach
                }

                when (value) {
                    null -> contentValues.putNull(key)
                    is String -> contentValues.put(key, value)
                    is Int -> contentValues.put(key, value)
                    is Long -> contentValues.put(key, value)
                    is Double -> contentValues.put(key, value)
                    is Float -> contentValues.put(key, value)
                    is Boolean -> contentValues.put(key, if (value) 1 else 0)
                    is ByteArray -> contentValues.put(key, value)
                    else -> contentValues.put(key, value.toString())
                }
            }

            if (contentValues.size() == 0) {
                result.put("success", false)
                result.put("error", "No columns to update (primary key columns cannot be updated)")
                return result
            }

            // Build WHERE clause with NULL handling
            val whereClauseParts = mutableListOf<String>()
            val whereArgs = mutableListOf<String>()

            for (i in whereColumns.indices) {
                val col = whereColumns[i]
                val originalValue = originalRow[col]

                if (originalValue == null) {
                    whereClauseParts.add("`$col` IS NULL")
                } else {
                    whereClauseParts.add("`$col` = ?")
                    whereArgs.add(originalValue.toString())
                }
            }

            val whereClause = whereClauseParts.joinToString(" AND ")

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "WHERE Clause: $whereClause")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "WHERE Args: $whereArgs")

            // Verify row exists
            val checkQuery = "SELECT COUNT(*) FROM `$tableName` WHERE $whereClause"
            val checkCursor = db.rawQuery(checkQuery, whereArgs.toTypedArray())
            checkCursor.moveToFirst()
            val rowCount = checkCursor.getInt(0)
            checkCursor.close()

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Matching rows: $rowCount")

            if (rowCount == 0) {
                result.put("success", false)
                result.put("error", "Row not found with the specified key values")
                return result
            }

            if (rowCount > 1) {
                com.phonepe.appandroid.lens.core.logging.LensLogger.w("DatabaseService", "WARNING: $rowCount rows match the WHERE clause. This may indicate missing unique constraint.")
            }

            // Perform the update
            val rowsAffected = db.update(tableName, contentValues, whereClause, whereArgs.toTypedArray())

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Rows affected: $rowsAffected")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== UPDATE COMPLETE ===")

            if (rowsAffected > 0) {
                result.put("success", true)
                result.put("message", "Row updated successfully")
                result.put("rowsAffected", rowsAffected)
                result.put("usedCompositeKey", pkColumns.size > 1)
                result.put("primaryKeyColumns", JSONArray(pkColumns.map { it.first }))
            } else {
                result.put("success", false)
                result.put("error", "Update failed - no rows affected")
            }

        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "UPDATE ERROR: ${e.message}", e)
            result.put("error", "Update failed: ${e.message}")
            result.put("success", false)
        } finally {
            db?.close()
        }

        return result
    }

    /**
     * Delete a row using original row data - supports COMPOSITE PRIMARY KEYS
     *
     * @param dbPath Database path
     * @param tableName Table name
     * @param originalRow The original row data (all columns and values)
     * @return JSONObject with success status
     */
    fun deleteRowWithOriginalData(
        dbPath: String,
        tableName: String,
        originalRow: Map<String, Any?>
    ): JSONObject {
        val result = JSONObject()
        var db: SQLiteDatabase? = null

        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READWRITE)

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== DELETE ROW (COMPOSITE KEY SUPPORT) ===")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Table: $tableName")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Original Row: $originalRow")

            // Get table schema to identify primary key columns
            val pragmaCursor = db.rawQuery("PRAGMA table_info(`$tableName`)", null)
            val pkColumns = mutableListOf<String>()
            val allColumns = mutableListOf<String>()

            while (pragmaCursor.moveToNext()) {
                val columnName = pragmaCursor.getString(1)
                val pkIndex = pragmaCursor.getInt(5)

                allColumns.add(columnName)

                if (pkIndex > 0) {
                    pkColumns.add(columnName)
                }
            }
            pragmaCursor.close()

            // Use PK columns or all columns for WHERE clause
            val whereColumns = if (pkColumns.isNotEmpty()) pkColumns else allColumns

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Using columns for WHERE: $whereColumns")

            // Build WHERE clause with NULL handling
            val whereClauseParts = mutableListOf<String>()
            val whereArgs = mutableListOf<String>()

            for (col in whereColumns) {
                val value = originalRow[col]

                if (value == null) {
                    whereClauseParts.add("`$col` IS NULL")
                } else {
                    whereClauseParts.add("`$col` = ?")
                    whereArgs.add(value.toString())
                }
            }

            val whereClause = whereClauseParts.joinToString(" AND ")

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "WHERE Clause: $whereClause")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "WHERE Args: $whereArgs")

            // Verify row exists
            val checkQuery = "SELECT COUNT(*) FROM `$tableName` WHERE $whereClause"
            val checkCursor = db.rawQuery(checkQuery, whereArgs.toTypedArray())
            checkCursor.moveToFirst()
            val rowCount = checkCursor.getInt(0)
            checkCursor.close()

            if (rowCount == 0) {
                result.put("success", false)
                result.put("error", "Row not found with the specified key values")
                return result
            }

            // Perform the delete
            val rowsAffected = db.delete(tableName, whereClause, whereArgs.toTypedArray())

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Rows deleted: $rowsAffected")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== DELETE COMPLETE ===")

            if (rowsAffected > 0) {
                result.put("success", true)
                result.put("message", "Row deleted successfully")
                result.put("rowsAffected", rowsAffected)
            } else {
                result.put("success", false)
                result.put("error", "Delete failed - no rows affected")
            }

        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "DELETE ERROR: ${e.message}", e)
            result.put("error", "Delete failed: ${e.message}")
            result.put("success", false)
        } finally {
            db?.close()
        }

        return result
    }

    /**
     * Delete a specific row from a table - GENERIC for all tables and all PK types
     * @param dbPath Database path
     * @param tableName Table name
     * @param rowId The ID of the row to delete (can be String, Long, Int, etc.)
     * @param idColumn The primary key column name (optional, defaults to auto-detection)
     * @return JSONObject with success status
     */
    fun deleteRow(dbPath: String, tableName: String, rowId: Any?, idColumn: String? = null): JSONObject {
        val result = JSONObject()
        var db: SQLiteDatabase? = null

        try {
            // Open database once for all operations
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READWRITE)

            // Detect primary key column and type using PRAGMA (within same DB connection)
            var pkColumn = idColumn
            var pkType = "TEXT"

            if (pkColumn == null) {
                val pragmaCursor = db.rawQuery("PRAGMA table_info(`$tableName`)", null)
                var firstColumn = ""
                var foundPk = false

                while (pragmaCursor.moveToNext()) {
                    val columnName = pragmaCursor.getString(1)  // name
                    val columnType = pragmaCursor.getString(2)  // type
                    val isPk = pragmaCursor.getInt(5)           // pk

                    if (firstColumn.isEmpty()) {
                        firstColumn = columnName
                    }

                    if (isPk > 0) {
                        pkColumn = columnName
                        pkType = columnType.uppercase()
                        foundPk = true
                        break
                    }
                }
                pragmaCursor.close()

                // If no PK found, use first column
                if (!foundPk && firstColumn.isNotEmpty()) {
                    pkColumn = firstColumn
                }
            }

            if (pkColumn == null || pkColumn.isEmpty()) {
                result.put("success", false)
                result.put("error", "Could not determine primary key column for table '$tableName'")
                return result
            }

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== DELETE ROW ===")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Table: $tableName")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "PK Column: $pkColumn (Type: $pkType)")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "PK Value: $rowId (Type: ${rowId?.javaClass?.simpleName})")

            // Build WHERE clause - handle different PK types
            val whereClause = "`$pkColumn` = ?"
            val whereArgs = arrayOf(when (rowId) {
                is String -> rowId
                is Int -> rowId.toString()
                is Long -> rowId.toString()
                is Double -> rowId.toString()
                is Float -> rowId.toString()
                else -> rowId.toString()
            })

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "WHERE Clause: $whereClause")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "WHERE Args: [${whereArgs.joinToString()}]")

            // Check if row exists first
            val checkCursor = db.rawQuery("SELECT COUNT(*) FROM `$tableName` WHERE `$pkColumn` = ?", whereArgs)
            checkCursor.moveToFirst()
            val rowCount = checkCursor.getInt(0)
            checkCursor.close()

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Row exists: ${rowCount > 0} (count: $rowCount)")

            if (rowCount == 0) {
                result.put("success", false)
                result.put("error", "Row not found in table '$tableName' with $pkColumn = '$rowId'")
                com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "DELETE FAILED: Row not found")
                return result
            }

            // Perform the delete
            val rowsAffected = db.delete(tableName, whereClause, whereArgs)

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Rows affected: $rowsAffected")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== DELETE COMPLETE ===")

            if (rowsAffected > 0) {
                result.put("success", true)
                result.put("message", "Row deleted successfully")
                result.put("rowsAffected", rowsAffected)
                result.put("primaryKey", pkColumn)
                result.put("primaryKeyValue", rowId.toString())
            } else {
                result.put("success", false)
                result.put("error", "Delete failed - no rows affected")
                com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "DELETE FAILED: No rows affected")
            }

        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "DELETE ERROR: ${e.message}", e)
            result.put("error", "Delete failed: ${e.message}")
            result.put("success", false)
        } finally {
            db?.close()
        }

        return result
    }

    /**
     * Insert a new row into a table - GENERIC for all tables
     * @param dbPath Database path
     * @param tableName Table name
     * @param values Map of column names to values
     * @return JSONObject with success status and new row ID
     */
    fun insertRow(dbPath: String, tableName: String, values: Map<String, Any?>): JSONObject {
        val result = JSONObject()
        var db: SQLiteDatabase? = null

        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READWRITE)

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== INSERT ROW ===")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Table: $tableName")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Values: $values")

            // Use ContentValues for proper type handling
            val contentValues = android.content.ContentValues()
            values.forEach { (key, value) ->
                when (value) {
                    null -> contentValues.putNull(key)
                    is String -> contentValues.put(key, value)
                    is Int -> contentValues.put(key, value)
                    is Long -> contentValues.put(key, value)
                    is Double -> contentValues.put(key, value)
                    is Float -> contentValues.put(key, value)
                    is Boolean -> contentValues.put(key, if (value) 1 else 0)
                    is ByteArray -> contentValues.put(key, value)
                    else -> contentValues.put(key, value.toString())
                }
            }

            val newRowId = db.insert(tableName, null, contentValues)

            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "New row ID: $newRowId")
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "=== INSERT COMPLETE ===")

            if (newRowId != -1L) {
                result.put("success", true)
                result.put("message", "Row inserted successfully")
                result.put("newRowId", newRowId)
            } else {
                result.put("success", false)
                result.put("error", "Insert failed - database returned error")
                com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "INSERT FAILED: Database returned -1")
            }

        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "INSERT ERROR: ${e.message}", e)
            result.put("error", "Insert failed: ${e.message}")
            result.put("success", false)
        } finally {
            db?.close()
        }

        return result
    }

    fun resolveDatabasePath(context: Context, dbName: String): String =
        DatabaseBatchService.resolveDatabasePath(context, dbName)

    fun executeBatch(context: Context, batchRequest: BatchQueryRequest): BatchResult =
        DatabaseBatchService.executeBatch(context, batchRequest)

}
