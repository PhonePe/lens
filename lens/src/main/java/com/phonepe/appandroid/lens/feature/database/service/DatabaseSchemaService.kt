package com.phonepe.appandroid.lens.feature.database.service

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

internal object DatabaseSchemaService {
    fun getTableSchema(dbPath: String, tableName: String): String {
        var db: SQLiteDatabase? = null
        var schema = ""

        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY)
            val cursor = db.rawQuery(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(tableName)
            )

            if (cursor.moveToFirst()) {
                schema = cursor.getString(0) ?: ""
            }
            cursor.close()
        } catch (e: Exception) {
            schema = "Error: ${e.message}"
        } finally {
            db?.close()
        }

        return schema
    }

    /**
     * Get detailed table schema information as JSON
     * Returns primary key column name, type, and all column information
     * Supports composite primary keys
     */
    fun getTableSchemaDetails(dbPath: String, tableName: String): JSONObject {
        val result = JSONObject()
        var db: SQLiteDatabase? = null

        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY)

            // Get CREATE TABLE statement
            val schemaCursor = db.rawQuery(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(tableName)
            )
            if (schemaCursor.moveToFirst()) {
                result.put("createStatement", schemaCursor.getString(0) ?: "")
            }
            schemaCursor.close()

            // Get detailed column information using PRAGMA
            val cursor = db.rawQuery("PRAGMA table_info(`$tableName`)", null)

            val columnsArray = JSONArray()
            val primaryKeyColumnsArray = JSONArray() // For composite key support
            var firstColumn = ""
            var firstColumnType = "INTEGER"

            while (cursor.moveToNext()) {
                val columnName = cursor.getString(1)  // name
                val columnType = cursor.getString(2)  // type
                val notNull = cursor.getInt(3) > 0    // notnull
                val defaultValue = cursor.getString(4) // dflt_value
                val pkIndex = cursor.getInt(5)        // pk (0 = not PK, 1+ = PK order)

                if (firstColumn.isEmpty()) {
                    firstColumn = columnName
                    firstColumnType = columnType
                }

                val columnObj = JSONObject().apply {
                    put("name", columnName)
                    put("type", columnType)
                    put("notNull", notNull)
                    put("defaultValue", defaultValue ?: JSONObject.NULL)
                    put("isPrimaryKey", pkIndex > 0)
                    put("pkIndex", pkIndex) // Include PK order for composite keys
                }
                columnsArray.put(columnObj)

                // Collect all primary key columns
                if (pkIndex > 0) {
                    val pkColObj = JSONObject().apply {
                        put("name", columnName)
                        put("type", columnType)
                        put("pkIndex", pkIndex)
                    }
                    primaryKeyColumnsArray.put(pkColObj)
                }
            }
            cursor.close()

            // Sort primary key columns by pkIndex (for proper composite key order)
            val sortedPkColumns = (0 until primaryKeyColumnsArray.length())
                .map { primaryKeyColumnsArray.getJSONObject(it) }
                .sortedBy { it.getInt("pkIndex") }

            val sortedPkArray = JSONArray()
            sortedPkColumns.forEach { sortedPkArray.put(it) }

            // For backwards compatibility, use first PK column or first column
            val pkColumn = if (sortedPkColumns.isNotEmpty()) {
                sortedPkColumns.first().getString("name")
            } else {
                firstColumn
            }
            val pkType = if (sortedPkColumns.isNotEmpty()) {
                sortedPkColumns.first().getString("type")
            } else {
                firstColumnType
            }

            result.put("columns", columnsArray)
            result.put("primaryKeyColumn", pkColumn)
            result.put("primaryKeyType", pkType)
            result.put("primaryKeyColumns", sortedPkArray) // Array of all PK columns
            result.put("hasCompositeKey", sortedPkColumns.size > 1)
            result.put("tableName", tableName)

        } catch (e: Exception) {
            result.put("error", e.message ?: "Failed to get table schema")
        } finally {
            db?.close()
        }

        return result
    }

    /**
     * Get detailed table schema information including primary key
     */
    data class TableSchemaInfo(
        val primaryKeyColumn: String,
        val primaryKeyType: String,
        val columns: List<ColumnInfo>,
        val primaryKeyColumns: List<PrimaryKeyColumnInfo> = emptyList() // Support composite PKs
    )

    data class ColumnInfo(
        val name: String,
        val type: String,
        val notNull: Boolean,
        val isPrimaryKey: Boolean
    )

    /**
     * Information about a primary key column (for composite key support)
     */
    data class PrimaryKeyColumnInfo(
        val name: String,
        val type: String,
        val pkIndex: Int // Order in the composite key (1-based from PRAGMA)
    )

    /**
     * Get comprehensive table schema information
     * Supports tables with composite primary keys
     */
    private fun getTableSchemaInfo(dbPath: String, tableName: String): TableSchemaInfo? {
        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY)

            // Get table info using PRAGMA
            // PRAGMA table_info returns: cid, name, type, notnull, dflt_value, pk
            val cursor = db.rawQuery("PRAGMA table_info(`$tableName`)", null)

            val columns = mutableListOf<ColumnInfo>()
            val primaryKeyColumns = mutableListOf<PrimaryKeyColumnInfo>()
            var firstColumn = ""
            var firstColumnType = "INTEGER"

            while (cursor.moveToNext()) {
                val columnName = cursor.getString(1)  // name
                val columnType = cursor.getString(2)  // type
                val notNull = cursor.getInt(3) > 0    // notnull
                val pkIndex = cursor.getInt(5)        // pk (0 = not PK, 1+ = PK order for composite)

                if (firstColumn.isEmpty()) {
                    firstColumn = columnName
                    firstColumnType = columnType
                }

                columns.add(ColumnInfo(columnName, columnType, notNull, pkIndex > 0))

                // Collect ALL primary key columns (supports composite keys)
                if (pkIndex > 0) {
                    primaryKeyColumns.add(PrimaryKeyColumnInfo(columnName, columnType, pkIndex))
                    com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Found primary key column: $columnName (type: $columnType, pkIndex: $pkIndex)")
                }
            }
            cursor.close()

            // Sort by pkIndex to maintain order for composite keys
            val sortedPkColumns = primaryKeyColumns.sortedBy { it.pkIndex }

            // For backwards compatibility, use first PK column or first column
            val pkColumn = sortedPkColumns.firstOrNull()?.name ?: firstColumn
            val pkType = sortedPkColumns.firstOrNull()?.type ?: firstColumnType

            if (sortedPkColumns.isEmpty()) {
                com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "No explicit PK found, using first column: $firstColumn (type: $firstColumnType)")
            } else if (sortedPkColumns.size > 1) {
                com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Found COMPOSITE primary key with ${sortedPkColumns.size} columns: ${sortedPkColumns.map { it.name }}")
            }

            return TableSchemaInfo(pkColumn, pkType, columns, sortedPkColumns)

        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Error getting table schema info", e)
            return null
        } finally {
            db?.close()
        }
    }

    /**
     * Get the primary key column name for a table
     * Tries common patterns: id, _id, ID, rowid, or first column
     */
    private fun getPrimaryKeyColumn(dbPath: String, tableName: String): String {
        // First try to get schema info
        val schemaInfo = getTableSchemaInfo(dbPath, tableName)
        if (schemaInfo != null) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Primary key for table $tableName: ${schemaInfo.primaryKeyColumn} (${schemaInfo.primaryKeyType})")
            return schemaInfo.primaryKeyColumn
        }

        // Fallback to old logic
        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY)

            // Try to get table info
            // PRAGMA table_info returns: cid, name, type, notnull, dflt_value, pk
            val cursor = db.rawQuery("PRAGMA table_info(`$tableName`)", null)

            var firstColumn = ""
            while (cursor.moveToNext()) {
                val columnName = cursor.getString(1) // name is at index 1
                val isPrimaryKey = cursor.getInt(5)   // pk is at index 5

                if (firstColumn.isEmpty()) {
                    firstColumn = columnName
                }

                // If this column is marked as primary key, use it
                if (isPrimaryKey > 0) {
                    cursor.close()
                    return columnName
                }
            }
            cursor.close()

            // If no primary key found, check common ID column names
            val commonIdColumns = listOf("id", "_id", "ID", "Id", "rowid", "ROWID")
            val allColumns = mutableListOf<String>()

            val cursor2 = db.rawQuery("SELECT * FROM `$tableName` LIMIT 1", null)
            if (cursor2.columnNames.isNotEmpty()) {
                allColumns.addAll(cursor2.columnNames)
            }
            cursor2.close()

            for (idColumn in commonIdColumns) {
                if (allColumns.contains(idColumn)) {
                    return idColumn
                }
            }

            // Fallback to first column
            return firstColumn

        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Error in getPrimaryKeyColumn fallback", e)
            // Default fallback
            return "id"
        } finally {
            db?.close()
        }
    }

    /**
     * Execute a write query (INSERT, UPDATE, DELETE)
     * @return JSONObject with success status and affected rows count or error message
     */
}
