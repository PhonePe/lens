package com.phonepe.appandroid.lens.feature.datastore.service

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Service to edit DataStore files by directly manipulating the protobuf format.
 *
 * IMPORTANT: This service writes DataStore files by manipulating the protobuf format directly
 * on disk, WITHOUT creating a new DataStore instance. This avoids the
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
internal object DataStoreEditorService {

    // Protobuf wire types
    private const val WIRE_TYPE_VARINT = 0
    private const val WIRE_TYPE_FIXED64 = 1
    private const val WIRE_TYPE_LENGTH_DELIMITED = 2
    private const val WIRE_TYPE_FIXED32 = 5

    // Entry field numbers
    private const val ENTRY_FIELD_KEY = 1
    private const val ENTRY_FIELD_VALUE = 2

    // Value message field numbers (inside the nested Value message)
    private const val VALUE_FIELD_BOOLEAN = 1
    private const val VALUE_FIELD_FLOAT = 2
    private const val VALUE_FIELD_INT = 3
    private const val VALUE_FIELD_LONG = 4
    private const val VALUE_FIELD_STRING = 5
    private const val VALUE_FIELD_STRING_SET = 6
    private const val VALUE_FIELD_DOUBLE = 7

    /**
     * Get the DataStore file for the given fileName
     */
    private fun getDataStoreFile(context: Context, fileName: String): File? {
        val dataStoreDir = File(context.filesDir, "datastore")
        val prefFile = File(dataStoreDir, "$fileName.preferences_pb")
        val protoFile = File(dataStoreDir, "$fileName.pb")

        return when {
            prefFile.exists() -> prefFile
            protoFile.exists() -> protoFile
            else -> {
                // Create directory and file if they don't exist
                dataStoreDir.mkdirs()
                prefFile.createNewFile()
                prefFile
            }
        }
    }

    /**
     * Read all entries from a DataStore file
     * Returns map of key -> (value, valueFieldNumber)
     */
    private fun readAllEntries(file: File): MutableMap<String, Pair<Any, Int>> {
        val entries = mutableMapOf<String, Pair<Any, Int>>()
        if (!file.exists() || file.length() == 0L) return entries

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
                    val (length, lengthSize) = readVarint(bytes, offset)
                    offset += lengthSize
                    if (offset + length.toInt() > bytes.size) break
                    val entryBytes = bytes.copyOfRange(offset, offset + length.toInt())
                    parseEntry(entryBytes)?.let { (key, value, field) ->
                        entries[key] = Pair(value, field)
                    }
                    offset += length.toInt()
                } else {
                    offset = skipField(bytes, offset, wireType)
                    if (offset < 0) break
                }
            }
        } catch (e: Exception) {
            // Error reading file, return what we have
        }

        return entries
    }

    /**
     * Parse a single Entry from protobuf bytes
     * Entry structure: { key = 1, value = 2 (nested Value message) }
     */
    private fun parseEntry(bytes: ByteArray): Triple<String, Any, Int>? {
        var key: String? = null
        var value: Any? = null
        var valueFieldNumber: Int = VALUE_FIELD_STRING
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
                        val (len, lenSize) = readVarint(bytes, offset)
                        offset += lenSize
                        if (offset + len.toInt() > bytes.size) break
                        val valueBytes = bytes.copyOfRange(offset, offset + len.toInt())
                        val parsed = parseValueMessage(valueBytes)
                        if (parsed != null) {
                            value = parsed.first
                            valueFieldNumber = parsed.second
                        }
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
            // Error parsing entry, skip
        }

        return if (key != null && value != null) Triple(key, value, valueFieldNumber) else null
    }

    /**
     * Parse the nested Value message
     */
    private fun parseValueMessage(bytes: ByteArray): Pair<Any, Int>? {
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
                        return Pair(v != 0L, VALUE_FIELD_BOOLEAN)
                    }
                    VALUE_FIELD_FLOAT -> if (wireType == WIRE_TYPE_FIXED32) {
                        if (offset + 4 > bytes.size) return null
                        val value = Float.fromBits(
                            (bytes[offset].toInt() and 0xFF) or
                            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
                        )
                        return Pair(value, VALUE_FIELD_FLOAT)
                    }
                    VALUE_FIELD_INT -> if (wireType == WIRE_TYPE_VARINT) {
                        val (v, _) = readVarint(bytes, offset)
                        val zigzag = v.toInt()
                        val value = (zigzag ushr 1) xor -(zigzag and 1)
                        return Pair(value, VALUE_FIELD_INT)
                    }
                    VALUE_FIELD_LONG -> if (wireType == WIRE_TYPE_VARINT) {
                        val (v, _) = readVarint(bytes, offset)
                        val value = (v ushr 1) xor -(v and 1)
                        return Pair(value, VALUE_FIELD_LONG)
                    }
                    VALUE_FIELD_STRING -> if (wireType == WIRE_TYPE_LENGTH_DELIMITED) {
                        val (len, lenSize) = readVarint(bytes, offset)
                        offset += lenSize
                        if (offset + len.toInt() > bytes.size) return null
                        val value = String(bytes, offset, len.toInt(), Charsets.UTF_8)
                        return Pair(value, VALUE_FIELD_STRING)
                    }
                    VALUE_FIELD_STRING_SET -> if (wireType == WIRE_TYPE_LENGTH_DELIMITED) {
                        val (len, lenSize) = readVarint(bytes, offset)
                        offset += lenSize
                        if (offset + len.toInt() > bytes.size) return null
                        val value = parseStringSet(bytes.copyOfRange(offset, offset + len.toInt()))
                        return Pair(value, VALUE_FIELD_STRING_SET)
                    }
                    VALUE_FIELD_DOUBLE -> if (wireType == WIRE_TYPE_FIXED64) {
                        if (offset + 8 > bytes.size) return null
                        val value = Double.fromBits(
                            (bytes[offset].toLong() and 0xFF) or
                            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
                            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
                            ((bytes[offset + 3].toLong() and 0xFF) shl 24) or
                            ((bytes[offset + 4].toLong() and 0xFF) shl 32) or
                            ((bytes[offset + 5].toLong() and 0xFF) shl 40) or
                            ((bytes[offset + 6].toLong() and 0xFF) shl 48) or
                            ((bytes[offset + 7].toLong() and 0xFF) shl 56)
                        )
                        return Pair(value, VALUE_FIELD_DOUBLE)
                    }
                    else -> {
                        offset = skipField(bytes, offset, wireType)
                        if (offset < 0) break
                    }
                }
            }
        } catch (e: Exception) {
            // Error parsing value message, skip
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

    /**
     * Write all entries to a DataStore file in protobuf format
     */
    private fun writeAllEntries(file: File, entries: Map<String, Pair<Any, Int>>) {
        val output = ByteArrayOutputStream()

        for ((key, valuePair) in entries) {
            val (value, valueFieldNumber) = valuePair
            val entryBytes = encodeEntry(key, value, valueFieldNumber)

            // Write tag for field 1 (preferences), wire type 2 (length-delimited)
            writeVarint(output, ((1 shl 3) or WIRE_TYPE_LENGTH_DELIMITED).toLong())
            writeVarint(output, entryBytes.size.toLong())
            output.write(entryBytes)
        }

        file.writeBytes(output.toByteArray())
    }

    /**
     * Encode a single Entry to protobuf bytes
     */
    private fun encodeEntry(key: String, value: Any, valueFieldNumber: Int): ByteArray {
        val output = ByteArrayOutputStream()

        // Write key (field 1, string)
        writeVarint(output, ((ENTRY_FIELD_KEY shl 3) or WIRE_TYPE_LENGTH_DELIMITED).toLong())
        val keyBytes = key.toByteArray(Charsets.UTF_8)
        writeVarint(output, keyBytes.size.toLong())
        output.write(keyBytes)

        // Write value as nested message (field 2, length-delimited)
        val valueBytes = encodeValueMessage(value, valueFieldNumber)
        writeVarint(output, ((ENTRY_FIELD_VALUE shl 3) or WIRE_TYPE_LENGTH_DELIMITED).toLong())
        writeVarint(output, valueBytes.size.toLong())
        output.write(valueBytes)

        return output.toByteArray()
    }

    /**
     * Encode the nested Value message
     */
    private fun encodeValueMessage(value: Any, fieldNumber: Int): ByteArray {
        val output = ByteArrayOutputStream()

        when (fieldNumber) {
            VALUE_FIELD_BOOLEAN -> {
                writeVarint(output, ((VALUE_FIELD_BOOLEAN shl 3) or WIRE_TYPE_VARINT).toLong())
                writeVarint(output, if (value as Boolean) 1L else 0L)
            }
            VALUE_FIELD_FLOAT -> {
                writeVarint(output, ((VALUE_FIELD_FLOAT shl 3) or WIRE_TYPE_FIXED32).toLong())
                val bits = (value as Float).toRawBits()
                output.write(bits and 0xFF)
                output.write((bits shr 8) and 0xFF)
                output.write((bits shr 16) and 0xFF)
                output.write((bits shr 24) and 0xFF)
            }
            VALUE_FIELD_INT -> {
                writeVarint(output, ((VALUE_FIELD_INT shl 3) or WIRE_TYPE_VARINT).toLong())
                val intVal = value as Int
                val zigzag = (intVal shl 1) xor (intVal shr 31)
                writeVarint(output, zigzag.toLong() and 0xFFFFFFFFL)
            }
            VALUE_FIELD_LONG -> {
                writeVarint(output, ((VALUE_FIELD_LONG shl 3) or WIRE_TYPE_VARINT).toLong())
                val longVal = value as Long
                val zigzag = (longVal shl 1) xor (longVal shr 63)
                writeVarint(output, zigzag)
            }
            VALUE_FIELD_STRING -> {
                writeVarint(output, ((VALUE_FIELD_STRING shl 3) or WIRE_TYPE_LENGTH_DELIMITED).toLong())
                val strBytes = (value as String).toByteArray(Charsets.UTF_8)
                writeVarint(output, strBytes.size.toLong())
                output.write(strBytes)
            }
            VALUE_FIELD_STRING_SET -> {
                @Suppress("UNCHECKED_CAST")
                val setBytes = encodeStringSet(value as Set<String>)
                writeVarint(output, ((VALUE_FIELD_STRING_SET shl 3) or WIRE_TYPE_LENGTH_DELIMITED).toLong())
                writeVarint(output, setBytes.size.toLong())
                output.write(setBytes)
            }
            VALUE_FIELD_DOUBLE -> {
                writeVarint(output, ((VALUE_FIELD_DOUBLE shl 3) or WIRE_TYPE_FIXED64).toLong())
                val bits = (value as Double).toRawBits()
                output.write((bits and 0xFF).toInt())
                output.write(((bits shr 8) and 0xFF).toInt())
                output.write(((bits shr 16) and 0xFF).toInt())
                output.write(((bits shr 24) and 0xFF).toInt())
                output.write(((bits shr 32) and 0xFF).toInt())
                output.write(((bits shr 40) and 0xFF).toInt())
                output.write(((bits shr 48) and 0xFF).toInt())
                output.write(((bits shr 56) and 0xFF).toInt())
            }
        }

        return output.toByteArray()
    }

    private fun encodeStringSet(set: Set<String>): ByteArray {
        val output = ByteArrayOutputStream()
        for (item in set) {
            writeVarint(output, ((1 shl 3) or WIRE_TYPE_LENGTH_DELIMITED).toLong())
            val bytes = item.toByteArray(Charsets.UTF_8)
            writeVarint(output, bytes.size.toLong())
            output.write(bytes)
        }
        return output.toByteArray()
    }

    private fun writeVarint(output: ByteArrayOutputStream, value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                output.write(v.toInt())
                return
            } else {
                output.write(((v.toInt() and 0x7F) or 0x80))
                v = v ushr 7
            }
        }
    }

    /**
     * Convert type string to Value field number
     */
    private fun typeToFieldNumber(type: String): Int {
        return when (type.lowercase()) {
            "boolean" -> VALUE_FIELD_BOOLEAN
            "float" -> VALUE_FIELD_FLOAT
            "int", "integer" -> VALUE_FIELD_INT
            "long" -> VALUE_FIELD_LONG
            "string" -> VALUE_FIELD_STRING
            "stringset", "set" -> VALUE_FIELD_STRING_SET
            "double" -> VALUE_FIELD_DOUBLE
            else -> VALUE_FIELD_STRING
        }
    }

    /**
     * Parse string value to typed value
     */
    private fun parseValue(newValue: String, type: String): Any? {
        return try {
            when (type.lowercase()) {
                "boolean" -> newValue.lowercase() == "true"
                "float" -> newValue.toFloat()
                "int", "integer" -> newValue.toInt()
                "long" -> newValue.toLong()
                "string" -> newValue
                "double" -> newValue.toDouble()
                else -> newValue
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Update a value in DataStore by directly manipulating the protobuf file
     */
    fun updateEntry(
        context: Context,
        fileName: String,
        key: String,
        newValue: String,
        type: String
    ): Boolean {
        return try {
            val file = getDataStoreFile(context, fileName)
            if (file == null) {
                return false
            }

            val entries = readAllEntries(file)

            val parsedValue = parseValue(newValue, type)
            if (parsedValue == null) {
                return false
            }

            val fieldNumber = typeToFieldNumber(type)
            entries[key] = Pair(parsedValue, fieldNumber)

            writeAllEntries(file, entries)

            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Delete a key from DataStore
     */
    fun deleteEntry(context: Context, fileName: String, key: String, type: String): Boolean {
        return try {
            val file = getDataStoreFile(context, fileName) ?: return false
            val entries = readAllEntries(file)

            if (!entries.containsKey(key)) {
                return false
            }

            entries.remove(key)
            writeAllEntries(file, entries)

            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Get current value from DataStore
     */
    fun getCurrentValue(context: Context, fileName: String, key: String): Pair<Any?, String>? {
        return try {
            val file = getDataStoreFile(context, fileName) ?: return null
            val entries = readAllEntries(file)

            entries[key]?.let { (value, fieldNumber) ->
                val typeName = when (fieldNumber) {
                    VALUE_FIELD_BOOLEAN -> "Boolean"
                    VALUE_FIELD_FLOAT -> "Float"
                    VALUE_FIELD_INT -> "Int"
                    VALUE_FIELD_LONG -> "Long"
                    VALUE_FIELD_STRING -> "String"
                    VALUE_FIELD_STRING_SET -> "StringSet"
                    VALUE_FIELD_DOUBLE -> "Double"
                    else -> "String"
                }
                Pair(value, typeName)
            }
        } catch (e: Exception) {
            null
        }
    }

    data class AddKeyResult(
        val success: Boolean,
        val error: String? = null
    )

    /**
     * Add a new entry to DataStore
     */
    fun addEntry(
        context: Context,
        fileName: String,
        key: String,
        value: String,
        type: String
    ): AddKeyResult {
        if (fileName.isBlank()) {
            return AddKeyResult(false, "File name is required")
        }
        if (key.isBlank()) {
            return AddKeyResult(false, "Key name is required")
        }

        return try {
            val file = getDataStoreFile(context, fileName)
                ?: return AddKeyResult(false, "Failed to access file")
            val entries = readAllEntries(file)

            if (entries.containsKey(key)) {
                return AddKeyResult(false, "Key '$key' already exists. Use edit instead.")
            }

            val parsedValue = parseValue(value, type)
                ?: return AddKeyResult(false, "Invalid value '$value' for type '$type'")

            val fieldNumber = typeToFieldNumber(type)
            entries[key] = Pair(parsedValue, fieldNumber)
            writeAllEntries(file, entries)

            AddKeyResult(true)
        } catch (e: Exception) {
            AddKeyResult(false, "Error adding key: ${e.message}")
        }
    }

    /**
     * Check if a key exists
     */
    fun keyExists(context: Context, fileName: String, key: String): Boolean {
        return getCurrentValue(context, fileName, key) != null
    }

    /**
     * Clear all data from a DataStore file
     */
    fun clearAll(context: Context, fileName: String): Boolean {
        return try {
            val file = getDataStoreFile(context, fileName) ?: return false
            file.writeBytes(ByteArray(0))

            true
        } catch (e: Exception) {
            false
        }
    }
}
