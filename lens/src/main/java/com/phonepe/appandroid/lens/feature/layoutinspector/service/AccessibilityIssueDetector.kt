package com.phonepe.appandroid.lens.feature.layoutinspector.service

import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorBounds
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorIssue

internal object AccessibilityIssueDetector {
    private val interactiveActions = setOf("OnClick", "OnLongClick", "SetText", "Toggle")

    fun detect(
        actions: List<String>,
        hasAccessibleLabel: Boolean,
        touchBounds: LayoutInspectorBounds,
        density: Float,
        checkTouchTarget: Boolean = true
    ): List<LayoutInspectorIssue> = buildList {
        val actionable = actions.any { it.substringBefore(" · ") in interactiveActions }
        if (actionable && !hasAccessibleLabel) {
            add(LayoutInspectorIssue("warning", "Interactive element has no accessible label"))
        }
        if (actionable && checkTouchTarget && density > 0f &&
            (touchBounds.width / density < 48f || touchBounds.height / density < 48f)
        ) {
            add(LayoutInspectorIssue("warning", "Touch target is smaller than 48dp"))
        }
    }
}
