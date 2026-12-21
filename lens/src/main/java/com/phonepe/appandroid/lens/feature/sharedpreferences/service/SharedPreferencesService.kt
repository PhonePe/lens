package com.phonepe.appandroid.lens.feature.sharedpreferences.service

import android.content.Context
import com.phonepe.appandroid.lens.core.model.PreferenceEntry
import com.phonepe.appandroid.lens.core.logging.LensLogger
import com.phonepe.appandroid.lens.feature.datastore.service.DataStoreService
import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object SharedPreferencesService {

    enum class Failure(val message: String) {
        INVALID_INPUT("Invalid file name or key"),
        INTERNAL_FILE("Internal Lens preferences cannot be accessed"),
        NOT_FOUND("Preference key not found"),
        UNSUPPORTED_TYPE("This preference type cannot be edited"),
        INVALID_VALUE("Value does not match the preference type"),
        INTERNAL_ERROR("Unable to complete preference operation")
    }

    data class OperationResult(
        val success: Boolean,
        val failure: Failure? = null
    )

    data class KeyExistsResult(
        val exists: Boolean,
        val failure: Failure? = null
    )

    class PreferenceAccessException(val failure: Failure) : IllegalArgumentException(failure.message)

    private const val RECENT_CHANGES_PREF = "devtools_recent_changes"
    private const val RECENT_CHANGES_KEY = "changes"
    private const val MAX_RECENT_CHANGES = 50
    private val INTERNAL_PREFS = setOf(RECENT_CHANGES_PREF, DataStoreService.RECENT_CHANGES_PREF)

    @Serializable
    data class RecentChange(
        val fileName: String,
        val key: String,
        val oldValue: String,
        val newValue: String,
        val changeType: String, // "edit", "delete", or "add"
        val timestamp: Long,
        val valueType: String
    ) {
        fun toJson(): JSONObject {
            return JSONObject().apply {
                put("fileName", fileName)
                put("key", key)
                put("oldValue", oldValue)
                put("newValue", newValue)
                put("changeType", changeType)
                put("timestamp", timestamp)
                put("valueType", valueType)
            }
        }

        companion object {
            fun fromJson(json: JSONObject): RecentChange {
                return RecentChange(
                    fileName = json.optString("fileName", ""),
                    key = json.optString("key", ""),
                    oldValue = json.optString("oldValue", ""),
                    newValue = json.optString("newValue", ""),
                    changeType = json.optString("changeType", "edit"),
                    timestamp = json.optLong("timestamp", 0),
                    valueType = json.optString("valueType", "String")
                )
            }
        }
    }

    fun getAllSharedPreferencesFiles(context: Context): List<String> {
        val dir = File(context.filesDir.parent, "shared_prefs")
        return dir.listFiles()?.filter { it.extension == "xml" }
            ?.map { it.nameWithoutExtension }
            ?.filter { it !in INTERNAL_PREFS } // Exclude Lens change-tracking files
            ?.sorted() ?: emptyList()
    }

    fun getPreferencesFromFile(context: Context, fileName: String): List<PreferenceEntry> {
        validateFileName(fileName)?.let { throw PreferenceAccessException(it) }
        val prefs = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
        return prefs.all.map { (key, value) ->
            PreferenceEntry(fileName, key, value)
        }.sortedBy { it.key }
    }

    fun getAllSharedPreferences(context: Context): List<PreferenceEntry> {
        val sharedPrefsDir = File(context.filesDir.parent, "shared_prefs")
        val result = mutableListOf<PreferenceEntry>()

        if (sharedPrefsDir.exists()) {
            sharedPrefsDir.listFiles()?.forEach { file ->
                if (file.extension == "xml") {
                    val prefName = file.nameWithoutExtension
                    if (prefName in INTERNAL_PREFS) return@forEach

                    val sharedPreferences = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                    sharedPreferences.all.forEach { (key, value) ->
                        result.add(PreferenceEntry(prefName, key, value))
                    }
                }
            }
        }

        return result.sortedWith(compareBy({ it.fileName }, { it.key }))
    }

    fun updatePreference(context: Context, fileName: String, key: String, newValue: String): OperationResult {
        validateTarget(fileName, key)?.let { return OperationResult(false, it) }
        return try {
            val sharedPreferences = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
            if (sharedPreferences.contains(key)) {
                val existingValue = sharedPreferences.all[key]
                val oldValueStr = existingValue?.toString() ?: ""
                val valueType = valueType(existingValue)

                if (!supportsEdit(existingValue)) {
                    return OperationResult(false, Failure.UNSUPPORTED_TYPE)
                }
                val editor = sharedPreferences.edit()
                try {
                    when (existingValue) {
                        is Boolean -> editor.putBoolean(key, parseBoolean(newValue))
                        is Int -> editor.putInt(key, newValue.toInt())
                        is Long -> editor.putLong(key, newValue.toLong())
                        is Float -> editor.putFloat(key, newValue.toFloat())
                        is String -> editor.putString(key, newValue)
                        else -> return OperationResult(false, Failure.UNSUPPORTED_TYPE)
                    }
                } catch (_: IllegalArgumentException) {
                    return OperationResult(false, Failure.INVALID_VALUE)
                }
                if (!editor.commit()) {
                    LensLogger.e(
                        "SharedPreferencesService",
                        "update failed (file=$fileName, key=$key): unable to persist"
                    )
                    return OperationResult(false, Failure.INTERNAL_ERROR)
                }

                // Track the change
                trackRecentChange(context, RecentChange(
                    fileName = fileName,
                    key = key,
                    oldValue = oldValueStr,
                    newValue = newValue,
                    changeType = "edit",
                    timestamp = System.currentTimeMillis(),
                    valueType = valueType
                ))

                OperationResult(true)
            } else {
                OperationResult(false, Failure.NOT_FOUND)
            }
        } catch (e: Exception) {
            logFailure("update", fileName, key, e)
            OperationResult(false, Failure.INTERNAL_ERROR)
        }
    }

    fun deletePreference(context: Context, fileName: String, key: String): OperationResult {
        validateTarget(fileName, key)?.let { return OperationResult(false, it) }
        return try {
            val sharedPreferences = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
            if (sharedPreferences.contains(key)) {
                val existingValue = sharedPreferences.all[key]
                val oldValueStr = existingValue?.toString() ?: ""
                val valueType = valueType(existingValue)

                if (!sharedPreferences.edit().remove(key).commit()) {
                    LensLogger.e(
                        "SharedPreferencesService",
                        "delete failed (file=$fileName, key=$key): unable to persist"
                    )
                    return OperationResult(false, Failure.INTERNAL_ERROR)
                }

                // Track the deletion
                trackRecentChange(context, RecentChange(
                    fileName = fileName,
                    key = key,
                    oldValue = oldValueStr,
                    newValue = "[DELETED]",
                    changeType = "delete",
                    timestamp = System.currentTimeMillis(),
                    valueType = valueType
                ))

                OperationResult(true)
            } else {
                OperationResult(false, Failure.NOT_FOUND)
            }
        } catch (e: Exception) {
            logFailure("delete", fileName, key, e)
            OperationResult(false, Failure.INTERNAL_ERROR)
        }
    }

    private fun trackRecentChange(context: Context, change: RecentChange) {
        try {
            val prefs = context.getSharedPreferences(RECENT_CHANGES_PREF, Context.MODE_PRIVATE)
            val existingJson = prefs.getString(RECENT_CHANGES_KEY, "[]") ?: "[]"
            val changesArray = JSONArray(existingJson)

            // Add new change at the beginning
            val newArray = JSONArray()
            newArray.put(change.toJson())

            // Keep only the most recent changes
            for (i in 0 until minOf(changesArray.length(), MAX_RECENT_CHANGES - 1)) {
                newArray.put(changesArray.getJSONObject(i))
            }

            prefs.edit().putString(RECENT_CHANGES_KEY, newArray.toString()).apply()
        } catch (e: Exception) {
            logFailure("track-${change.changeType}", change.fileName, change.key, e)
        }
    }

    fun getRecentChanges(context: Context): List<RecentChange> {
        val prefs = context.getSharedPreferences(RECENT_CHANGES_PREF, Context.MODE_PRIVATE)
        val existingJson = prefs.getString(RECENT_CHANGES_KEY, "[]") ?: "[]"
        val changesArray = JSONArray(existingJson)

        val changes = mutableListOf<RecentChange>()
        for (i in 0 until changesArray.length()) {
            changes.add(RecentChange.fromJson(changesArray.getJSONObject(i)))
        }
        return changes
    }

    fun clearRecentChanges(context: Context): Boolean {
        return try {
            val prefs = context.getSharedPreferences(RECENT_CHANGES_PREF, Context.MODE_PRIVATE)
            prefs.edit().putString(RECENT_CHANGES_KEY, "[]").apply()
            true
        } catch (e: Exception) {
            logFailure("clear-recent-changes", RECENT_CHANGES_PREF, RECENT_CHANGES_KEY, e)
            false
        }
    }

    data class AddKeyResult(
        val success: Boolean,
        val error: String? = null,
        val failure: Failure? = null
    )

    fun addNewPreference(
        context: Context,
        fileName: String,
        key: String,
        value: String,
        valueType: String
    ): AddKeyResult {
        validateTarget(fileName, key)?.let { return AddKeyResult(false, it.message, it) }

        return try {
            val sharedPreferences = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)

            // Check if key already exists
            if (sharedPreferences.contains(key)) {
                return AddKeyResult(false, "Preference key already exists", Failure.INVALID_INPUT)
            }

            // Validate and save based on type
            val editor = sharedPreferences.edit().apply {
                when (valueType.lowercase()) {
                    "string" -> putString(key, value)
                    "int", "integer" -> {
                        val intVal = value.toIntOrNull()
                            ?: return AddKeyResult(false, Failure.INVALID_VALUE.message, Failure.INVALID_VALUE)
                        putInt(key, intVal)
                    }
                    "long" -> {
                        val longVal = value.toLongOrNull()
                            ?: return AddKeyResult(false, Failure.INVALID_VALUE.message, Failure.INVALID_VALUE)
                        putLong(key, longVal)
                    }
                    "float" -> {
                        val floatVal = value.toFloatOrNull()
                            ?: return AddKeyResult(false, Failure.INVALID_VALUE.message, Failure.INVALID_VALUE)
                        putFloat(key, floatVal)
                    }
                    "boolean" -> {
                        val boolVal = try {
                            parseBoolean(value)
                        } catch (_: IllegalArgumentException) {
                            return AddKeyResult(false, Failure.INVALID_VALUE.message, Failure.INVALID_VALUE)
                        }
                        putBoolean(key, boolVal)
                    }
                    "stringset" -> {
                        // Parse as JSON array or comma-separated values
                        val stringSet = try {
                            if (value.startsWith("[")) {
                                val jsonArray = JSONArray(value)
                                val set = mutableSetOf<String>()
                                for (i in 0 until jsonArray.length()) {
                                    set.add(jsonArray.getString(i))
                                }
                                set
                            } else {
                                value.split(",").map { it.trim() }.toSet()
                            }
                        } catch (e: Exception) {
                            return AddKeyResult(false, Failure.INVALID_VALUE.message, Failure.INVALID_VALUE)
                        }
                        putStringSet(key, stringSet)
                    }
                    else -> return AddKeyResult(false, "Unknown preference type", Failure.INVALID_INPUT)
                }
            }
            if (!editor.commit()) {
                LensLogger.e(
                    "SharedPreferencesService",
                    "add failed (file=$fileName, key=$key): unable to persist"
                )
                return AddKeyResult(false, Failure.INTERNAL_ERROR.message, Failure.INTERNAL_ERROR)
            }

            // Track the addition
            trackRecentChange(context, RecentChange(
                fileName = fileName,
                key = key,
                oldValue = "[NEW]",
                newValue = value,
                changeType = "add",
                timestamp = System.currentTimeMillis(),
                valueType = valueType
            ))

            AddKeyResult(true)
        } catch (e: Exception) {
            logFailure("add", fileName, key, e)
            AddKeyResult(false, Failure.INTERNAL_ERROR.message, Failure.INTERNAL_ERROR)
        }
    }

    fun keyExists(context: Context, fileName: String, key: String): KeyExistsResult {
        validateTarget(fileName, key)?.let { return KeyExistsResult(false, it) }
        return try {
            val sharedPreferences = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
            KeyExistsResult(sharedPreferences.contains(key))
        } catch (e: Exception) {
            logFailure("key-exists", fileName, key, e)
            KeyExistsResult(false, Failure.INTERNAL_ERROR)
        }
    }

    internal fun isInternalPreferenceFile(fileName: String): Boolean = fileName in INTERNAL_PREFS

    internal fun valueType(value: Any?): String = when (value) {
        is String -> "String"
        is Int -> "Int"
        is Long -> "Long"
        is Float -> "Float"
        is Boolean -> "Boolean"
        is Set<*> -> "StringSet"
        else -> "null"
    }

    internal fun supportsEdit(value: Any?): Boolean =
        value is String || value is Int || value is Long || value is Float || value is Boolean

    internal fun valueToString(value: Any?): String = when (value) {
        is Set<*> -> JSONArray(value.filterIsInstance<String>().sorted()).toString()
        null -> "null"
        else -> value.toString()
    }

    internal fun parseBoolean(value: String): Boolean = when (value.trim().lowercase()) {
        "true" -> true
        "false" -> false
        else -> throw IllegalArgumentException("Invalid boolean")
    }

    private fun validateFileName(fileName: String): Failure? = when {
        fileName.isBlank() || fileName.length > 256 ||
            fileName == "." || fileName == ".." ||
            fileName.any { it == '/' || it == '\\' || it.isISOControl() } -> Failure.INVALID_INPUT
        isInternalPreferenceFile(fileName) -> Failure.INTERNAL_FILE
        else -> null
    }

    private fun validateTarget(fileName: String, key: String): Failure? {
        return validateFileName(fileName) ?: if (key.isBlank()) Failure.INVALID_INPUT else null
    }

    private fun logFailure(operation: String, fileName: String, key: String, error: Exception) {
        LensLogger.e(
            "SharedPreferencesService",
            "$operation failed (file=$fileName, key=$key)",
            error
        )
    }
}
