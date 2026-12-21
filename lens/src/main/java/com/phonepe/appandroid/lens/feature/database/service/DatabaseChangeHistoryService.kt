@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.phonepe.appandroid.lens.feature.database.service

import android.content.Context
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONObject

internal object DatabaseChangeHistoryService {

    private const val RECENT_CHANGES_PREF = "devtools_db_recent_changes"
    private const val RECENT_CHANGES_KEY = "changes"
    private const val MAX_RECENT_CHANGES = 50

    /**
     * Data class representing a recent database change
     */
    data class DatabaseRecentChange(
        val databaseName: String,
        val tableName: String,
        val changeType: String, // "insert", "update", "delete"
        val rowsAffected: Int,
        val timestamp: Long,
        val summary: String,
        val details: Map<String, Any?> = emptyMap(),
        val oldValues: Map<String, Any?> = emptyMap() // For updates: stores original values
    ) {
        fun toResponse() = DatabaseChangeResponse(
            databaseName, tableName, changeType, rowsAffected, timestamp, summary,
            details.mapValues { it.value?.toString() },
            oldValues.takeIf { it.isNotEmpty() }?.mapValues { it.value?.toString() }
        )

        fun toJson(): JSONObject {
            return JSONObject().apply {
                put("databaseName", databaseName)
                put("tableName", tableName)
                put("changeType", changeType)
                put("rowsAffected", rowsAffected)
                put("timestamp", timestamp)
                put("summary", summary)
                put("details", JSONObject(details.mapValues { it.value?.toString() ?: JSONObject.NULL }))
                if (oldValues.isNotEmpty()) {
                    put("oldValues", JSONObject(oldValues.mapValues { it.value?.toString() ?: JSONObject.NULL }))
                }
            }
        }

        companion object {
            fun fromJson(json: JSONObject): DatabaseRecentChange {
                val detailsJson = json.optJSONObject("details") ?: JSONObject()
                val detailsMap = mutableMapOf<String, Any?>()
                detailsJson.keys().forEach { key ->
                    detailsMap[key] = if (detailsJson.isNull(key)) null else detailsJson.get(key)
                }

                val oldValuesJson = json.optJSONObject("oldValues") ?: JSONObject()
                val oldValuesMap = mutableMapOf<String, Any?>()
                oldValuesJson.keys().forEach { key ->
                    oldValuesMap[key] = if (oldValuesJson.isNull(key)) null else oldValuesJson.get(key)
                }

                return DatabaseRecentChange(
                    databaseName = json.optString("databaseName", ""),
                    tableName = json.optString("tableName", ""),
                    changeType = json.optString("changeType", ""),
                    rowsAffected = json.optInt("rowsAffected", 0),
                    timestamp = json.optLong("timestamp", 0),
                    summary = json.optString("summary", ""),
                    details = detailsMap,
                    oldValues = oldValuesMap
                )
            }
        }
    }

    @Serializable
    data class DatabaseChangeResponse(
        val databaseName: String,
        val tableName: String,
        val changeType: String,
        val rowsAffected: Int,
        val timestamp: Long,
        val summary: String,
        val details: Map<String, String?>,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val oldValues: Map<String, String?>? = null
    )

    /**
     * Track a recent database change
     */
    fun trackRecentChange(context: Context, change: DatabaseRecentChange) {
        try {
            val prefs = context.getSharedPreferences(RECENT_CHANGES_PREF, Context.MODE_PRIVATE)
            val existingJson = prefs.getString(RECENT_CHANGES_KEY, "[]") ?: "[]"
            val changesArray = JSONArray(existingJson)

            val newArray = JSONArray()
            newArray.put(change.toJson())

            for (i in 0 until minOf(changesArray.length(), MAX_RECENT_CHANGES - 1)) {
                newArray.put(changesArray.getJSONObject(i))
            }

            prefs.edit().putString(RECENT_CHANGES_KEY, newArray.toString()).apply()
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Tracked change: ${change.changeType} on ${change.tableName}")
        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Failed to track recent change", e)
        }
    }

    /**
     * Get all recent database changes
     */
    fun getRecentChanges(context: Context): List<DatabaseRecentChange> {
        return try {
            val prefs = context.getSharedPreferences(RECENT_CHANGES_PREF, Context.MODE_PRIVATE)
            val existingJson = prefs.getString(RECENT_CHANGES_KEY, "[]") ?: "[]"
            val changesArray = JSONArray(existingJson)

            val changes = mutableListOf<DatabaseRecentChange>()
            for (i in 0 until changesArray.length()) {
                try {
                    changes.add(DatabaseRecentChange.fromJson(changesArray.getJSONObject(i)))
                } catch (e: Exception) {
                    // Skip malformed entries
                }
            }
            changes
        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Failed to get recent changes", e)
            emptyList()
        }
    }

    /**
     * Clear all recent database changes
     */
    fun clearRecentChanges(context: Context): Boolean {
        return try {
            val prefs = context.getSharedPreferences(RECENT_CHANGES_PREF, Context.MODE_PRIVATE)
            prefs.edit().putString(RECENT_CHANGES_KEY, "[]").apply()
            com.phonepe.appandroid.lens.core.logging.LensLogger.d("DatabaseService", "Recent changes cleared")
            true
        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("DatabaseService", "Failed to clear recent changes", e)
            false
        }
    }
}
