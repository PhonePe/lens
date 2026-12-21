package com.phonepe.appandroid.lens.feature.layoutinspector.model

import kotlinx.serialization.Serializable

@Serializable
internal data class LayoutLiveEditRequest(
    val nodeId: String,
    val bounds: LayoutInspectorBounds,
    val values: Map<String, String>,
    val composeEditKey: String? = null
)

@Serializable
internal data class LayoutLiveEditResult(
    val success: Boolean,
    val engine: String,
    val message: String,
    val activeEdits: Int
)
