package com.phonepe.appandroid.lens.feature.layoutinspector.liveedit

import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutLiveEditRequest

internal object LayoutLiveEditValidator {
    private val viewFields = setOf(
        "alpha", "visibility", "enabled", "contentDescription", "backgroundColor",
        "translationXDp", "translationYDp", "scaleX", "scaleY", "rotation", "elevationDp",
        "paddingDp", "marginsDp", "widthDp", "heightDp", "text", "textColor", "textSizeSp"
    )
    private val colorPattern = Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")

    fun validate(request: LayoutLiveEditRequest) {
        require(request.nodeId.isNotBlank()) { "nodeId is required" }
        require(request.nodeId.length <= 256) { "nodeId cannot exceed 256 characters" }
        require(request.values.size <= 50) { "At most 50 edit values are allowed" }
        require(request.values.keys.all { it.length <= 200 }) { "Edit keys cannot exceed 200 characters" }
        require(request.values.values.all { it.length <= 2000 }) { "Edit values cannot exceed 2000 characters" }
        require(request.values.entries.sumOf { it.key.length + it.value.length } <= 16_000) {
            "Combined edit keys and values cannot exceed 16000 characters"
        }
        require(request.composeEditKey == null || request.composeEditKey.length <= 1024) {
            "composeEditKey cannot exceed 1024 characters"
        }
        require(request.bounds.width > 0 && request.bounds.height > 0) { "The selected node has no visible bounds" }
        val view = request.nodeId.startsWith("v:") || request.nodeId.startsWith("s:v:")
        val compose = request.nodeId.startsWith("c:") || request.nodeId.startsWith("s:c:")
        require(view || compose) { "The selected node does not support live editing" }
        require(request.values.isNotEmpty()) { "At least one live-edit value is required" }
        if (compose) {
            require(!request.composeEditKey.isNullOrBlank()) { "composeEditKey is required for Compose editing" }
            require(request.values.keys.none(String::isBlank)) { "Compose parameter names cannot be blank" }
            return
        }
        val unsupported = request.values.keys - viewFields
        require(unsupported.isEmpty()) { "Unsupported live-edit fields: ${unsupported.sorted().joinToString()}" }

        request.values.forEach { (name, value) ->
            when (name) {
                "alpha" -> value.number(name, 0f, 1f)
                "scaleX", "scaleY" -> value.number(name, 0.1f, 5f)
                "widthDp", "heightDp" -> value.number(name, 1f, 10000f)
                "textSizeSp" -> value.number(name, 1f, 500f)
                "translationXDp", "translationYDp" ->
                    value.number(name, -1000f, 1000f)
                "rotation" -> value.number(name, -360f, 360f)
                "elevationDp" -> value.number(name, -100f, 1000f)
                "paddingDp", "marginsDp" -> if (value.isNotBlank()) value.csv(name, 4, -1000f, 1000f)
                "enabled" -> require(value == "true" || value == "false") {
                    "$name must be true or false"
                }
                "visibility" -> require(value in setOf("visible", "invisible", "gone")) {
                    "visibility must be visible, invisible or gone"
                }
                "backgroundColor", "textColor" ->
                    require(value.isBlank() || colorPattern.matches(value)) { "$name must use #RRGGBB or #AARRGGBB" }
            }
        }
    }

    private fun String.number(name: String, min: Float, max: Float): Float {
        val parsed = toFloatOrNull()?.takeIf(Float::isFinite)
            ?: throw IllegalArgumentException("$name must be a number")
        require(parsed in min..max) { "$name must be between $min and $max" }
        return parsed
    }

    private fun String.csv(name: String, count: Int, min: Float, max: Float) {
        val entries = split(',').map(String::trim)
        require(entries.size == count) { "$name requires $count comma-separated values" }
        entries.forEach { it.number(name, min, max) }
    }
}
