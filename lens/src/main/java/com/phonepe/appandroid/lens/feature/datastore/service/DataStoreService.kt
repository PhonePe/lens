package com.phonepe.appandroid.lens.feature.datastore.service

import android.content.Context
import com.phonepe.appandroid.lens.core.model.PreferenceEntry
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Service to handle DataStore files (.preferences_pb files)
 *
 * IMPORTANT: This service reads DataStore files by parsing the protobuf format directly
 * from disk, WITHOUT creating a new DataStore instance. This avoids the
 * "multiple DataStores active for the same file" error that occurs when the main app
 * already has an active DataStore for the same file.
 *
 * The DataStore Preferences protobuf format is:
 *
 * message PreferencesMap {
 *   repeated Entry preferences = 1;
 * }
 *
 * message Entry {
 *   string key = 1;
 *   Value value = 2;  // Nested message!
 * }
 *
 * message Value {
 *   oneof value {
 *     bool boolean = 1;
 *     float float = 2;
 *     sint32 int = 3;
 *     sint64 long = 4;
 *     string string = 5;
 *     StringSet string_set = 6;
 *     double double = 7;
 *   }
 * }
 */
internal object DataStoreService {

    internal const val RECENT_CHANGES_PREF = "devtools_datastore_changes"
    private const val RECENT_CHANGES_KEY = "changes"
    private const val MAX_RECENT_CHANGES = 50

    // Protobuf wire types
    private const val WIRE_TYPE_VARINT = 0
    private const val WIRE_TYPE_FIXED64 = 1
    private const val WIRE_TYPE_LENGTH_DELIMITED = 2
    private const val WIRE_TYPE_FIXED32 = 5

    // Entry field numbers
    private const val ENTRY_FIELD_KEY = 1
    private const val ENTRY_FIELD_VALUE = 2

    // Value message field numbers
    private const val VALUE_FIELD_BOOLEAN = 1
    private const val VALUE_FIELD_FLOAT = 2
    private const val VALUE_FIELD_INT = 3
    private const val VALUE_FIELD_LONG = 4
    private const val VALUE_FIELD_STRING = 5
    private const val VALUE_FIELD_STRING_SET = 6
    private const val VALUE_FIELD_DOUBLE = 7

    @Serializable
    data class RecentChange(
        val fileName: String,
        val key: String,
        val oldValue: String,
        val newValue: String,
        val changeType: String,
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

    @Serializable
    data class DataStoreFileInfo(
        val name: String,
        val path: String,
        val size: Long,
        val type: String
    )

    /**
     * Get all DataStore files
     */
    fun getAllDataStoreFiles(context: Context): List<DataStoreFileInfo> {
        val dataStoreDir = File(context.filesDir, "datastore")
        val result = mutableListOf<DataStoreFileInfo>()

        if (dataStoreDir.exists() && dataStoreDir.isDirectory) {
            dataStoreDir.listFiles()?.forEach { file ->
                when {
                    file.name.endsWith(".preferences_pb") -> {
                        result.add(DataStoreFileInfo(
                            name = file.name.removeSuffix(".preferences_pb"),
                            path = file.absolutePath,
                            size = file.length(),
                            type = "Preferences"
                        ))
                    }
                    file.name.endsWith(".pb") && !file.name.endsWith(".preferences_pb") -> {
                        result.add(DataStoreFileInfo(
                            name = file.name.removeSuffix(".pb"),
                            path = file.absolutePath,
                            size = file.length(),
                            type = "Proto"
                        ))
                    }
                }
            }
        }

        // Also check root files dir
        context.filesDir.listFiles()?.forEach { file ->
            when {
                file.name.endsWith(".preferences_pb") -> {
                    val name = file.name.removeSuffix(".preferences_pb")
                    if (result.none { it.name == name }) {
                        result.add(DataStoreFileInfo(name = name, path = file.absolutePath, size = file.length(), type = "Preferences"))
                    }
                }
                file.name.endsWith(".pb") && !file.name.endsWith(".preferences_pb") -> {
                    val name = file.name.removeSuffix(".pb")
                    if (result.none { it.name == name }) {
                        result.add(DataStoreFileInfo(name = name, path = file.absolutePath, size = file.length(), type = "Proto"))
                    }
                }
            }
        }

        return result.sortedBy { it.name }
    }

    /**
     * Get all data from DataStore files by parsing protobuf directly
     */
    fun getAllDataStoreData(context: Context): List<PreferenceEntry> {
        val result = mutableListOf<PreferenceEntry>()
        val files = getAllDataStoreFiles(context)

        files.forEach { fileInfo ->
            try {
                val data = readDataStoreFile(fileInfo.path)

                data.forEach { (key, value) ->
                    result.add(PreferenceEntry(fileInfo.name, key, value))
                }
            } catch (e: Exception) {
                // Error reading file, skip silently
            }
        }

        return result.sortedWith(compareBy({ it.fileName }, { it.key }))
    }

    /**
     * Get data from a specific file
     */
    fun getDataFromFile(context: Context, fileName: String): List<PreferenceEntry> {
        val dataStoreDir = File(context.filesDir, "datastore")
        val prefFile = File(dataStoreDir, "$fileName.preferences_pb")
        val protoFile = File(dataStoreDir, "$fileName.pb")

        val actualFile = when {
            prefFile.exists() -> prefFile
            protoFile.exists() -> protoFile
            else -> return emptyList()
        }

        return readDataStoreFile(actualFile.absolutePath).map { (key, value) ->
            PreferenceEntry(fileName, key, value)
        }.sortedBy { it.key }
    }

    /**
     * Read DataStore file by parsing protobuf directly
     */
    private fun readDataStoreFile(filePath: String): Map<String, Any> {
        val file = File(filePath)
        if (!file.exists() || file.length() == 0L) return emptyMap()

        val result = mutableMapOf<String, Any>()
        val bytes = file.readBytes()
        var offset = 0

        try {
            while (offset < bytes.size) {
                val (tag, tagSize) = readVarint(bytes, offset)
                offset += tagSize
                if (offset >= bytes.size) break

                val fieldNumber = (tag shr 3).toInt()
                val wireType = (tag and 0x7).toInt()

                if (fieldNumber == 1 && wireType == WIRE_TYPE_LENGTH_DELIMITED) {
                    // PreferencesMap.preferences field (repeated Entry)
                    val (length, lengthSize) = readVarint(bytes, offset)
                    offset += lengthSize

                    if (offset + length.toInt() > bytes.size) break

                    val entryBytes = bytes.copyOfRange(offset, offset + length.toInt())
                    parseEntry(entryBytes)?.let { (key, value) ->
                        result[key] = value
                    }
                    offset += length.toInt()
                } else {
                    offset = skipField(bytes, offset, wireType)
                    if (offset < 0) break
                }
            }
        } catch (e: Exception) {
            // Parse error, return what we have so far
        }

        return result
    }

    /**
     * Parse an Entry message: { key = 1, value = 2 }
     */
    private fun parseEntry(bytes: ByteArray): Pair<String, Any>? {
        var key: String? = null
        var value: Any? = null
        var offset = 0

        try {
            while (offset < bytes.size) {
                val (tag, tagSize) = readVarint(bytes, offset)
                offset += tagSize
                if (offset >= bytes.size) break

                val fieldNumber = (tag shr 3).toInt()
                val wireType = (tag and 0x7).toInt()

                when (fieldNumber) {
                    ENTRY_FIELD_KEY -> if (wireType == WIRE_TYPE_LENGTH_DELIMITED) {
                        val (len, lenSize) = readVarint(bytes, offset)
                        offset += lenSize
                        if (offset + len.toInt() > bytes.size) break
                        key = String(bytes, offset, len.toInt(), Charsets.UTF_8)
                        offset += len.toInt()
                    } else {
                        offset = skipField(bytes, offset, wireType)
                    }
                    ENTRY_FIELD_VALUE -> if (wireType == WIRE_TYPE_LENGTH_DELIMITED) {
                        // Nested Value message
                        val (len, lenSize) = readVarint(bytes, offset)
                        offset += lenSize
                        if (offset + len.toInt() > bytes.size) break
                        val valueBytes = bytes.copyOfRange(offset, offset + len.toInt())
                        value = parseValueMessage(valueBytes)
                        offset += len.toInt()
                    } else {
                        offset = skipField(bytes, offset, wireType)
                    }
                    else -> {
                        offset = skipField(bytes, offset, wireType)
                        if (offset < 0) break
                    }
                }
            }
        } catch (e: Exception) {
            // Entry parse error, skip
        }

        return if (key != null && value != null) Pair(key, value) else null
    }

    /**
     * Parse Value message containing the actual typed value
     */
    private fun parseValueMessage(bytes: ByteArray): Any? {
        var offset = 0

        try {
            while (offset < bytes.size) {
                val (tag, tagSize) = readVarint(bytes, offset)
                offset += tagSize
                if (offset >= bytes.size) break

                val fieldNumber = (tag shr 3).toInt()
                val wireType = (tag and 0x7).toInt()

                when (fieldNumber) {
                    VALUE_FIELD_BOOLEAN -> if (wireType == WIRE_TYPE_VARINT) {
                        val (v, _) = readVarint(bytes, offset)
                        return v != 0L
                    }
                    VALUE_FIELD_FLOAT -> if (wireType == WIRE_TYPE_FIXED32) {
                        if (offset + 4 > bytes.size) return null
                        return Float.fromBits(
                            (bytes[offset].toInt() and 0xFF) or
                            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
                        )
                    }
                    VALUE_FIELD_INT -> if (wireType == WIRE_TYPE_VARINT) {
                        val (v, _) = readVarint(bytes, offset)
                        // Decode zigzag for sint32
                        val zigzag = v.toInt()
                        return (zigzag ushr 1) xor -(zigzag and 1)
                    }
                    VALUE_FIELD_LONG -> if (wireType == WIRE_TYPE_VARINT) {
                        val (v, _) = readVarint(bytes, offset)
                        // Decode zigzag for sint64
                        return (v ushr 1) xor -(v and 1)
                    }
                    VALUE_FIELD_STRING -> if (wireType == WIRE_TYPE_LENGTH_DELIMITED) {
                        val (len, lenSize) = readVarint(bytes, offset)
                        offset += lenSize
                        if (offset + len.toInt() > bytes.size) return null
                        return String(bytes, offset, len.toInt(), Charsets.UTF_8)
                    }
                    VALUE_FIELD_STRING_SET -> if (wireType == WIRE_TYPE_LENGTH_DELIMITED) {
                        val (len, lenSize) = readVarint(bytes, offset)
                        offset += lenSize
                        if (offset + len.toInt() > bytes.size) return null
                        return parseStringSet(bytes.copyOfRange(offset, offset + len.toInt()))
                    }
                    VALUE_FIELD_DOUBLE -> if (wireType == WIRE_TYPE_FIXED64) {
                        if (offset + 8 > bytes.size) return null
                        return Double.fromBits(
                            (bytes[offset].toLong() and 0xFF) or
                            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
                            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
                            ((bytes[offset + 3].toLong() and 0xFF) shl 24) or
                            ((bytes[offset + 4].toLong() and 0xFF) shl 32) or
                            ((bytes[offset + 5].toLong() and 0xFF) shl 40) or
                            ((bytes[offset + 6].toLong() and 0xFF) shl 48) or
                            ((bytes[offset + 7].toLong() and 0xFF) shl 56)
                        )
                    }
                    else -> {
                        offset = skipField(bytes, offset, wireType)
                        if (offset < 0) break
                    }
                }
            }
        } catch (e: Exception) {
            // Value parse error, skip
        }

        return null
    }

    private fun parseStringSet(bytes: ByteArray): Set<String> {
        val result = mutableSetOf<String>()
        var offset = 0
        try {
            while (offset < bytes.size) {
                val (tag, tagSize) = readVarint(bytes, offset)
                offset += tagSize
                if (offset >= bytes.size) break
                val fieldNumber = (tag shr 3).toInt()
                val wireType = (tag and 0x7).toInt()
                if (fieldNumber == 1 && wireType == WIRE_TYPE_LENGTH_DELIMITED) {
                    val (len, lenSize) = readVarint(bytes, offset)
                    offset += lenSize
                    if (offset + len.toInt() > bytes.size) break
                    result.add(String(bytes, offset, len.toInt(), Charsets.UTF_8))
                    offset += len.toInt()
                } else {
                    offset = skipField(bytes, offset, wireType)
                    if (offset < 0) break
                }
            }
        } catch (e: Exception) { }
        return result
    }

    private fun readVarint(bytes: ByteArray, startOffset: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var offset = startOffset
        while (offset < bytes.size) {
            val b = bytes[offset].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            offset++
            if ((b and 0x80) == 0) break
            shift += 7
        }
        return Pair(result, offset - startOffset)
    }

    private fun skipField(bytes: ByteArray, offset: Int, wireType: Int): Int {
        return when (wireType) {
            WIRE_TYPE_VARINT -> { val (_, size) = readVarint(bytes, offset); offset + size }
            WIRE_TYPE_FIXED64 -> offset + 8
            WIRE_TYPE_LENGTH_DELIMITED -> { val (len, lenSize) = readVarint(bytes, offset); offset + lenSize + len.toInt() }
            WIRE_TYPE_FIXED32 -> offset + 4
            else -> -1
        }
    }

    // ==================== Recent Changes Tracking ====================

    fun trackRecentChange(context: Context, change: RecentChange) {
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
        } catch (e: Exception) {
            // Error tracking change, skip
        }
    }

    fun getRecentChanges(context: Context): List<RecentChange> {
        return try {
            val prefs = context.getSharedPreferences(RECENT_CHANGES_PREF, Context.MODE_PRIVATE)
            val existingJson = prefs.getString(RECENT_CHANGES_KEY, "[]") ?: "[]"
            val changesArray = JSONArray(existingJson)
            val changes = mutableListOf<RecentChange>()
            for (i in 0 until changesArray.length()) {
                changes.add(RecentChange.fromJson(changesArray.getJSONObject(i)))
            }
            changes
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clearRecentChanges(context: Context): Boolean {
        return try {
            val prefs = context.getSharedPreferences(RECENT_CHANGES_PREF, Context.MODE_PRIVATE)
            prefs.edit().putString(RECENT_CHANGES_KEY, "[]").apply()
            true
        } catch (e: Exception) {
            false
        }
    }
}
