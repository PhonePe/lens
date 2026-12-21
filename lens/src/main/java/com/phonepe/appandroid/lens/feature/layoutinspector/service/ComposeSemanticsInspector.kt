package com.phonepe.appandroid.lens.feature.layoutinspector.service

import android.view.View
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorBounds
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorNode
import kotlin.math.ceil
import kotlin.math.floor

internal data class SemanticsInspectionResult(
    val mergedByView: Map<Int, List<LayoutInspectorNode>>,
    val unmergedByView: Map<Int, List<LayoutInspectorNode>>
)

internal object ComposeSemanticsInspector {
    fun inspect(composeViews: List<View>, rootOrigin: IntArray): SemanticsInspectionResult =
        SemanticsInspectionResult(
            mergedByView = composeViews.associate { view ->
                System.identityHashCode(view) to inspectView(view, rootOrigin, merged = true)
            },
            unmergedByView = composeViews.associate { view ->
                System.identityHashCode(view) to inspectView(view, rootOrigin, merged = false)
            }
        )

    private fun inspectView(view: View, rootOrigin: IntArray, merged: Boolean): List<LayoutInspectorNode> {
        val semanticsOwner = (view as? RootForTest)?.semanticsOwner ?: return emptyList()
        val root = if (merged) semanticsOwner.rootSemanticsNode else semanticsOwner.unmergedRootSemanticsNode
        val viewLocation = IntArray(2).also(view::getLocationInWindow)
        return root.children.map { it.toInspectorNode(view, viewLocation, rootOrigin, merged) }
    }

    private fun SemanticsNode.toInspectorNode(
        view: View,
        viewLocation: IntArray,
        rootOrigin: IntArray,
        merged: Boolean
    ): LayoutInspectorNode {
        val entries = config.toList()
        val properties = linkedMapOf<String, String>()
        properties["semanticsId"] = id.toString()
        properties["tree"] = if (merged) "merged" else "unmerged"
        properties["mergeDescendants"] = config.isMergingSemanticsOfDescendants.toString()
        properties["clearAndSetSemantics"] = config.isClearingSemantics.toString()
        entries.sortedBy { it.key.name }.forEach { (key, value) ->
            if (value !is AccessibilityAction<*>) properties[key.name] = InspectorValueFormatter.format(value)
        }

        val actions = entries.mapNotNull { (key, value) ->
            (value as? AccessibilityAction<*>)?.let { action ->
                action.label?.takeIf(String::isNotBlank)?.let { "${key.name} · $it" } ?: key.name
            }
        }.sorted()
        val bounds = boundsInRoot.toBounds(viewLocation, rootOrigin)
        val touchBounds = touchBoundsInRoot.toBounds(viewLocation, rootOrigin)
        val viewportBounds = LayoutInspectorBounds(
            left = viewLocation[0] - rootOrigin[0],
            top = viewLocation[1] - rootOrigin[1],
            right = viewLocation[0] - rootOrigin[0] + view.width,
            bottom = viewLocation[1] - rootOrigin[1] + view.height
        )
        properties["touchBounds"] = touchBounds.description()
        properties["enabled"] = (entries.none { it.key.name == "Disabled" }).toString()
        val inspectorChildren = children.map { it.toInspectorNode(view, viewLocation, rootOrigin, merged) }
        val hasAccessibleLabel = hasAccessibleLabel(entries) ||
            config.isMergingSemanticsOfDescendants && children.any { it.hasAccessibleLabelInSubtree() }

        return LayoutInspectorNode(
            id = "s:c:${System.identityHashCode(view)}:$id:${if (merged) "m" else "u"}",
            type = "semantics",
            name = label(entries),
            className = properties["Role"] ?: "Compose semantics",
            bounds = bounds,
            properties = properties,
            actions = actions,
            issues = AccessibilityIssueDetector.detect(
                actions = actions,
                hasAccessibleLabel = hasAccessibleLabel,
                touchBounds = touchBounds,
                density = view.resources.displayMetrics.density,
                checkTouchTarget = viewportBounds.contains(touchBounds)
            ),
            children = inspectorChildren
        )
    }

    private fun label(entries: List<Map.Entry<androidx.compose.ui.semantics.SemanticsPropertyKey<*>, Any?>>): String {
        fun value(name: String): Any? = entries.firstOrNull { it.key.name == name }?.value
        val tag = value("TestTag") as? String
        val text = when (val raw = value("Text")) {
            is Iterable<*> -> raw.firstOrNull()?.toString()
            else -> raw?.toString()
        }
        val editable = value("EditableText")?.toString()
        val description = (value("ContentDescription") as? Iterable<*>)?.firstOrNull()?.toString()
        val role = value("Role")?.toString()
        return tag ?: text ?: editable ?: description ?: role ?: "Semantics"
    }

    private fun hasAccessibleLabel(
        entries: List<Map.Entry<androidx.compose.ui.semantics.SemanticsPropertyKey<*>, Any?>>
    ): Boolean = entries.any { (key, value) ->
        key.name in setOf("ContentDescription", "EditableText", "Text") &&
            when (value) {
                is Iterable<*> -> value.any { !it?.toString().isNullOrBlank() }
                else -> !value?.toString().isNullOrBlank()
            }
    }

    private fun SemanticsNode.hasAccessibleLabelInSubtree(): Boolean =
        hasAccessibleLabel(config.toList()) || children.any { it.hasAccessibleLabelInSubtree() }

    private fun androidx.compose.ui.geometry.Rect.toBounds(
        viewLocation: IntArray,
        rootOrigin: IntArray
    ): LayoutInspectorBounds = LayoutInspectorBounds(
        left = floor(left + viewLocation[0] - rootOrigin[0]).toInt(),
        top = floor(top + viewLocation[1] - rootOrigin[1]).toInt(),
        right = ceil(right + viewLocation[0] - rootOrigin[0]).toInt(),
        bottom = ceil(bottom + viewLocation[1] - rootOrigin[1]).toInt()
    )

    private fun LayoutInspectorBounds.description(): String = "$left, $top — $right, $bottom"

    private fun LayoutInspectorBounds.contains(other: LayoutInspectorBounds): Boolean =
        other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom
}
