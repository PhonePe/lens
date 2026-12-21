package com.phonepe.appandroid.lens.feature.layoutinspector.service

import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorIssue
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorNode

internal object SemanticsIssueAnnotator {
    fun annotate(roots: List<LayoutInspectorNode>): List<LayoutInspectorNode> {
        val duplicateTags = roots
            .flatMap(::flatten)
            .mapNotNull { it.properties["TestTag"] }
            .groupingBy { it.unquote() }
            .eachCount()
            .filterValues { it > 1 }
            .keys
        if (duplicateTags.isEmpty()) return roots
        return roots.map { it.annotate(duplicateTags) }
    }

    private fun flatten(node: LayoutInspectorNode): List<LayoutInspectorNode> =
        listOf(node) + node.children.flatMap(::flatten)

    private fun LayoutInspectorNode.annotate(duplicateTags: Set<String>): LayoutInspectorNode {
        val tag = properties["TestTag"]?.unquote()
        val duplicateIssue = tag
            ?.takeIf { it in duplicateTags }
            ?.let { LayoutInspectorIssue("warning", "Duplicate test tag: $it") }
        return copy(
            issues = duplicateIssue?.let { issues + it } ?: issues,
            children = children.map { it.annotate(duplicateTags) }
        )
    }

    private fun String.unquote(): String = removeSurrounding("\"")
}
