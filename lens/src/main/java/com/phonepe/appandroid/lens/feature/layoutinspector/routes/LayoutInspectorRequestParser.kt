package com.phonepe.appandroid.lens.feature.layoutinspector.routes

import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorBounds
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutLiveEditRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

internal const val MAX_LAYOUT_EDIT_PAYLOAD_CHARS = 64 * 1024

@Serializable
internal data class LayoutInspectorResetRequest(
    val nodeId: String?,
    val composeEditKey: String?
)

internal fun parseLayoutEditRequest(text: String): LayoutLiveEditRequest {
    require(text.length <= MAX_LAYOUT_EDIT_PAYLOAD_CHARS) { "Edit payload exceeds 65536 characters" }
    val body = parseObject(text)
    val bounds = body.requiredObject("bounds")
    val valuesJson = body.requiredObject("values")
    require(valuesJson.size <= 50) { "At most 50 edit values are allowed" }
    val values = valuesJson.mapValues { (_, value) ->
        require(value is JsonPrimitive && value.isString) { "Edit values must be strings" }
        value.content
    }
    return LayoutLiveEditRequest(
        nodeId = body.requiredString("nodeId"),
        bounds = LayoutInspectorBounds(
            left = bounds.requiredInt("left"),
            top = bounds.requiredInt("top"),
            right = bounds.requiredInt("right"),
            bottom = bounds.requiredInt("bottom")
        ),
        values = values,
        composeEditKey = body.optionalString("composeEditKey")
    )
}

internal fun parseLayoutResetRequest(text: String): LayoutInspectorResetRequest {
    require(text.length <= MAX_LAYOUT_EDIT_PAYLOAD_CHARS) { "Reset payload exceeds 65536 characters" }
    if (text.isBlank()) return LayoutInspectorResetRequest(null, null)
    val body = parseObject(text)
    return LayoutInspectorResetRequest(
        nodeId = body.optionalString("nodeId"),
        composeEditKey = body.optionalString("composeEditKey")
    )
}

private fun parseObject(text: String): JsonObject = try {
    LensJson.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("Invalid JSON request")
} catch (error: SerializationException) {
    throw IllegalArgumentException("Invalid JSON request", error)
}

private fun JsonObject.requiredObject(name: String): JsonObject {
    return this[name] as? JsonObject ?: throw IllegalArgumentException("$name must be an object")
}

private fun JsonObject.requiredString(name: String): String {
    return optionalString(name) ?: throw IllegalArgumentException("$name must be a string")
}

private fun JsonObject.optionalString(name: String): String? {
    val value = get(name) ?: return null
    if (value == JsonNull) return null
    require(value is JsonPrimitive && value.isString) { "$name must be a string" }
    return value.content
}

private fun JsonObject.requiredInt(name: String): Int {
    val number = (this[name] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
        ?: throw IllegalArgumentException("$name must be an integer")
    require(number.isFinite() && number % 1.0 == 0.0 && number in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()) {
        "$name must be an integer"
    }
    return number.toInt()
}
