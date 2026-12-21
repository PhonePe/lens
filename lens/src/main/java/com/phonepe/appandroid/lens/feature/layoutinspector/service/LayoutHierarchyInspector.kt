package com.phonepe.appandroid.lens.feature.layoutinspector.service

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.phonepe.appandroid.lens.feature.layoutinspector.ComposeLiveValues
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorBounds
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorNode
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorSnapshot
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

internal class LayoutHierarchyInspector(values: ComposeLiveValues) {
    private val composeInspector = ComposeHierarchyInspector(values)

    fun snapshot(activity: Activity): LayoutInspectorSnapshot = onMainThread {
        val root = activity.window.decorView.rootView
        val composeViews = collectViews(root).filter(::isComposeRoot)
        val compose = composeInspector.inspect(activity, composeViews)
        val origin = IntArray(2).also(root::getLocationInWindow)
        val semantics = ComposeSemanticsInspector.inspect(composeViews, origin)
        val mergedSemantics = SemanticsIssueAnnotator.annotate(
            ViewSemanticsInspector.inspect(root, origin, semantics.mergedByView)
        )
        val unmergedSemantics = SemanticsIssueAnnotator.annotate(
            ViewSemanticsInspector.inspect(root, origin, semantics.unmergedByView)
        )
        LayoutInspectorSnapshot(
            activity = activity.javaClass.name,
            width = root.width,
            height = root.height,
            density = activity.resources.displayMetrics.density,
            capturedAt = System.currentTimeMillis(),
            composeStatus = compose.status,
            roots = listOf(toViewNode(root, origin, compose.nodesByView)),
            semanticsMergedRoots = mergedSemantics,
            semanticsUnmergedRoots = unmergedSemantics
        )
    }

    private fun toViewNode(
        view: View,
        rootOrigin: IntArray,
        composeNodes: Map<Int, List<LayoutInspectorNode>>
    ): LayoutInspectorNode {
        val location = IntArray(2).also(view::getLocationInWindow)
        val density = view.resources.displayMetrics.density
        val spInPixels = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            1f,
            view.resources.displayMetrics
        )
        val children = if (view is ViewGroup) {
            (0 until view.childCount).map { toViewNode(view.getChildAt(it), rootOrigin, composeNodes) }
        } else {
            emptyList()
        } + composeNodes[System.identityHashCode(view)].orEmpty().map { it.offset(rootOrigin) }

        val properties = linkedMapOf(
            "resourceId" to resourceName(view),
            "visibility" to visibilityName(view.visibility),
            "enabled" to view.isEnabled.toString(),
            "clickable" to view.isClickable.toString(),
            "focusable" to view.isFocusable.toString(),
            "selected" to view.isSelected.toString(),
            "alpha" to view.alpha.toString(),
            "elevation" to view.elevation.toString(),
            "translationXDp" to (view.translationX / density).toString(),
            "translationYDp" to (view.translationY / density).toString(),
            "scaleX" to view.scaleX.toString(),
            "scaleY" to view.scaleY.toString(),
            "rotation" to view.rotation.toString(),
            "elevationDp" to (view.elevation / density).toString(),
            "widthDp" to (view.width / density).toString(),
            "heightDp" to (view.height / density).toString(),
            "padding" to "${view.paddingLeft}, ${view.paddingTop}, ${view.paddingRight}, ${view.paddingBottom}",
            "paddingDp" to listOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
                .joinToString(", ") { (it / density).toString() },
            "contentDescription" to (view.contentDescription?.toString() ?: "")
        )
        (view.background as? ColorDrawable)?.let {
            properties["backgroundColor"] = String.format("#%08X", it.color)
        }
        if (view is TextView) {
            properties["text"] = view.text?.toString().orEmpty()
            properties["textSize"] = view.textSize.toString()
            properties["textSizeSp"] = (view.textSize / spInPixels).toString()
            properties["textColor"] = String.format("#%08X", view.currentTextColor)
        }
        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            properties["margins"] = "${it.leftMargin}, ${it.topMargin}, ${it.rightMargin}, ${it.bottomMargin}"
            properties["marginsDp"] = listOf(it.leftMargin, it.topMargin, it.rightMargin, it.bottomMargin)
                .joinToString(", ") { margin -> (margin / density).toString() }
        }

        return LayoutInspectorNode(
            id = "v:${System.identityHashCode(view)}",
            type = if (isComposeRoot(view)) "compose-host" else "view",
            name = view.javaClass.simpleName.ifBlank { view.javaClass.name.substringAfterLast('.') },
            className = view.javaClass.name,
            bounds = LayoutInspectorBounds(
                left = location[0] - rootOrigin[0],
                top = location[1] - rootOrigin[1],
                right = location[0] - rootOrigin[0] + view.width,
                bottom = location[1] - rootOrigin[1] + view.height
            ),
            properties = properties,
            children = children
        )
    }

    private fun LayoutInspectorNode.offset(origin: IntArray): LayoutInspectorNode = copy(
        bounds = LayoutInspectorBounds(
            bounds.left - origin[0],
            bounds.top - origin[1],
            bounds.right - origin[0],
            bounds.bottom - origin[1]
        ),
        children = children.map { it.offset(origin) }
    )

    private fun collectViews(root: View): List<View> {
        val views = mutableListOf<View>()
        fun visit(view: View) {
            views += view
            if (view is ViewGroup) (0 until view.childCount).forEach { visit(view.getChildAt(it)) }
        }
        visit(root)
        return views
    }

    private fun isComposeRoot(view: View): Boolean =
        view.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView"

    private fun resourceName(view: View): String {
        if (view.id == View.NO_ID) return ""
        return runCatching { view.resources.getResourceName(view.id) }.getOrDefault(view.id.toString())
    }

    private fun visibilityName(value: Int): String = when (value) {
        View.VISIBLE -> "visible"
        View.INVISIBLE -> "invisible"
        View.GONE -> "gone"
        else -> value.toString()
    }

    private fun <T> onMainThread(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val task = FutureTask(block)
        Handler(Looper.getMainLooper()).post(task)
        return task.get(8, TimeUnit.SECONDS)
    }
}
