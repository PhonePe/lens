package com.phonepe.appandroid.lens.feature.database.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

@Serializable
internal data class DatabaseInsertRowRequest(
    val dbName: String? = null,
    val tableName: String? = null,
    val values: Map<String, JsonElement>? = null
)

@Serializable
internal data class DatabaseRowMutationRequest(
    val dbName: String? = null,
    val tableName: String? = null,
    val rowId: JsonElement? = null,
    val idColumn: String? = null,
    val updates: Map<String, JsonElement>? = null
)

@Serializable
internal data class DatabaseOriginalRowMutationRequest(
    val dbName: String? = null,
    val tableName: String? = null,
    val originalRow: Map<String, JsonElement>? = null,
    val updates: Map<String, JsonElement>? = null
)

internal fun Map<String, JsonElement>.toDatabaseValues(): Map<String, Any?> =
    mapValues { (_, value) -> value.toDatabaseValue() }

internal fun JsonElement.toDatabaseValue(): Any? = when {
    this == JsonNull -> null
    this !is JsonPrimitive -> toString()
    isString -> content
    else -> booleanOrNull ?: longOrNull ?: doubleOrNull ?: content
}

@Serializable
internal data class DatabaseApiResponse<T>(
    val success: Boolean,
    val data: T? = null,
    val errorCode: String? = null,
    val message: String? = null
)
