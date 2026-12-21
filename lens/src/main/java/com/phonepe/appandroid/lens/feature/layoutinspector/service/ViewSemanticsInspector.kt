package com.phonepe.appandroid.lens.feature.layoutinspector.service

import android.view.View
import android.view.ViewGroup
import android.widget.Checkable
import android.widget.TextView
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorBounds
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorNode

internal object ViewSemanticsInspector {
    fun inspect(
        root: View,
        rootOrigin: IntArray,
        composeNodes: Map<Int, List<LayoutInspectorNode>>
    ): List<LayoutInspectorNode> = visibleNodes(root, rootOrigin, composeNodes)

    private fun visibleNodes(
        view: View,
        rootOrigin: IntArray,
        composeNodes: Map<Int, List<LayoutInspectorNode>>
    ): List<LayoutInspectorNode> {
        if (view.visibility != View.VISIBLE ||
            view.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        ) {
            return emptyList()
        }
        composeNodes[System.identityHashCode(view)]?.takeIf { it.isNotEmpty() }?.let { return it }

        val children = if (view is ViewGroup) {
            (0 until view.childCount).flatMap { visibleNodes(view.getChildAt(it), rootOrigin, composeNodes) }
        } else {
            emptyList()
        }
        val resourceId = resourceName(view)
        val text = (view as? TextView)?.text?.toString().orEmpty()
        val description = view.contentDescription?.toString().orEmpty()
        val meaningful = text.isNotEmpty() ||
            description.isNotEmpty() ||
            view.isClickable ||
            view.isLongClickable ||
            view.isFocusable ||
            view is Checkable ||
            view.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_YES
        if (!meaningful) return children

        val location = IntArray(2).also(view::getLocationInWindow)
        val bounds = LayoutInspectorBounds(
            left = location[0] - rootOrigin[0],
            top = location[1] - rootOrigin[1],
            right = location[0] - rootOrigin[0] + view.width,
            bottom = location[1] - rootOrigin[1] + view.height
        )
        val properties = linkedMapOf(
            "resourceId" to resourceId,
            "text" to text,
            "contentDescription" to description,
            "importantForAccessibility" to accessibilityImportance(view.importantForAccessibility),
            "enabled" to view.isEnabled.toString(),
            "clickable" to view.isClickable.toString(),
            "longClickable" to view.isLongClickable.toString(),
            "focusable" to view.isFocusable.toString(),
            "selected" to view.isSelected.toString()
        )
        if (view is Checkable) properties["checked"] = view.isChecked.toString()
        val actions = buildList {
            if (view.isClickable) add("OnClick")
            if (view.isLongClickable) add("OnLongClick")
        }
        val issues = AccessibilityIssueDetector.detect(
            actions = actions,
            hasAccessibleLabel = text.isNotBlank() || description.isNotBlank(),
            touchBounds = bounds,
            density = view.resources.displayMetrics.density
        )

        return listOf(
            LayoutInspectorNode(
                id = "s:v:${System.identityHashCode(view)}",
                type = "semantics",
                name = resourceId.substringAfterLast('/').ifBlank {
                    text.ifBlank { description.ifBlank { view.javaClass.simpleName } }
                },
                className = view.javaClass.name,
                bounds = bounds,
                properties = properties,
                actions = actions,
                issues = issues,
                children = children
            )
        )
    }

    private fun resourceName(view: View): String {
        if (view.id == View.NO_ID) return ""
        return runCatching { view.resources.getResourceName(view.id) }.getOrDefault(view.id.toString())
    }

    private fun accessibilityImportance(value: Int): String = when (value) {
        View.IMPORTANT_FOR_ACCESSIBILITY_AUTO -> "auto"
        View.IMPORTANT_FOR_ACCESSIBILITY_YES -> "yes"
        View.IMPORTANT_FOR_ACCESSIBILITY_NO -> "no"
        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS -> "no-hide-descendants"
        else -> value.toString()
    }
}
