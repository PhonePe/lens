package com.phonepe.appandroid.lens.feature.layoutinspector.model

import kotlinx.serialization.Serializable

@Serializable
internal data class LayoutInspectorSnapshot(
    val activity: String,
    val width: Int,
    val height: Int,
    val density: Float,
    val capturedAt: Long,
    val composeStatus: String,
    val roots: List<LayoutInspectorNode>,
    val semanticsMergedRoots: List<LayoutInspectorNode> = emptyList(),
    val semanticsUnmergedRoots: List<LayoutInspectorNode> = emptyList()
)

@Serializable
internal data class LayoutInspectorNode(
    val id: String,
    val type: String,
    val name: String,
    val className: String,
    val bounds: LayoutInspectorBounds,
    val system: Boolean = false,
    val source: LayoutInspectorSource? = null,
    val composeEditKey: String? = null,
    val properties: Map<String, String> = emptyMap(),
    val parameters: List<LayoutInspectorParameter> = emptyList(),
    val modifiers: List<String> = emptyList(),
    val actions: List<String> = emptyList(),
    val issues: List<LayoutInspectorIssue> = emptyList(),
    val children: List<LayoutInspectorNode> = emptyList()
)

@Serializable
internal data class LayoutInspectorIssue(
    val severity: String,
    val message: String
)

@Serializable
internal data class LayoutInspectorBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

@Serializable
internal data class LayoutInspectorSource(
    val file: String,
    val line: Int,
    val offset: Int
)

@Serializable
internal data class LayoutInspectorParameter(
    val name: String,
    val value: String,
    val fromDefault: Boolean,
    val stable: Boolean,
    val editType: String? = null,
    val edited: Boolean = false
)

internal data class ComposeInspectionResult(
    val nodesByView: Map<Int, List<LayoutInspectorNode>>,
    val status: String
)
