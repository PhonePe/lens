package com.phonepe.appandroid.lens.feature.layoutinspector.liveedit

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.phonepe.appandroid.lens.feature.layoutinspector.ComposeLiveValues
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutLiveEditRequest
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutLiveEditResult
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

internal class LayoutLiveEditManager(private val values: ComposeLiveValues) {
    private val originalViewStates = WeakHashMap<View, ViewState>()
    private var activityReference = WeakReference<Activity>(null)

    fun apply(activity: Activity, request: LayoutLiveEditRequest): LayoutLiveEditResult = onMainThread {
        LayoutLiveEditValidator.validate(request)
        prepareActivity(activity)
        val viewIdentity = request.nodeId.viewIdentity()
        if (viewIdentity != null) {
            val view = findView(activity.window.decorView.rootView, viewIdentity)
                ?: return@onMainThread failure("view", "The selected View is no longer attached")
            applyViewEdits(view, request.values)
            LayoutLiveEditResult(
                success = true,
                engine = "view",
                message = "Updated the running View",
                activeEdits = activeEditCount()
            )
        } else {
            val composeEditKey = requireNotNull(request.composeEditKey)
            request.values.forEach { (parameter, value) ->
                values.set(composeEditKey, parameter, value)
            }
            triggerComposeRecomposition(activity)
            LayoutLiveEditResult(
                success = true,
                engine = "compose-runtime",
                message = "Updated the running composition",
                activeEdits = activeEditCount()
            )
        }
    }

    fun reset(
        activity: Activity,
        nodeId: String?,
        composeEditKey: String? = null
    ): LayoutLiveEditResult = onMainThread {
        prepareActivity(activity)
        if (nodeId.isNullOrBlank()) {
            val hadComposeEdits = values.activeEditCount() > 0
            resetAllInternal()
            if (hadComposeEdits) triggerComposeRecomposition(activity)
            return@onMainThread LayoutLiveEditResult(true, "all", "Reset all live edits", 0)
        }

        val viewIdentity = nodeId.viewIdentity()
        if (viewIdentity != null) {
            val view = findView(activity.window.decorView.rootView, viewIdentity)
                ?: return@onMainThread failure("view", "The selected View is no longer attached")
            val originalState = originalViewStates.remove(view)
                ?: return@onMainThread failure("view", "The selected View has no active live edits")
            originalState.restore(view)
            return@onMainThread LayoutLiveEditResult(true, "view", "Reset the selected node", activeEditCount())
        }

        if (!(nodeId.startsWith("c:") || nodeId.startsWith("s:c:"))) {
            return@onMainThread failure("node", "The selected node does not support live-edit reset")
        }
        val key = composeEditKey?.takeIf(String::isNotBlank)
            ?: return@onMainThread failure("compose-runtime", "composeEditKey is required to reset this node")
        if (!values.reset(key)) {
            return@onMainThread failure("compose-runtime", "The selected node has no active live edits")
        }
        triggerComposeRecomposition(activity)
        LayoutLiveEditResult(true, "compose-runtime", "Reset the selected node", activeEditCount())
    }

    private fun applyViewEdits(view: View, values: Map<String, String>) {
        originalViewStates.getOrPut(view) { ViewState.capture(view) }
        val density = view.resources.displayMetrics.density
        values["alpha"]?.float("alpha", 0f, 1f)?.let { view.alpha = it }
        values["visibility"]?.let { value ->
            view.visibility = when (value) {
                "visible" -> View.VISIBLE
                "invisible" -> View.INVISIBLE
                "gone" -> View.GONE
                else -> throw IllegalArgumentException("Visibility must be visible, invisible or gone")
            }
        }
        values["enabled"]?.boolean("enabled")?.let { view.isEnabled = it }
        values["contentDescription"]?.let { view.contentDescription = it }
        values["backgroundColor"]?.takeIf(String::isNotBlank)?.color("backgroundColor")?.let(view::setBackgroundColor)
        values["translationXDp"]?.float("translationX", -1000f, 1000f)?.let { view.translationX = it * density }
        values["translationYDp"]?.float("translationY", -1000f, 1000f)?.let { view.translationY = it * density }
        values["scaleX"]?.float("scaleX", 0.1f, 5f)?.let { view.scaleX = it }
        values["scaleY"]?.float("scaleY", 0.1f, 5f)?.let { view.scaleY = it }
        values["rotation"]?.float("rotation", -360f, 360f)?.let { view.rotation = it }
        values["elevationDp"]?.float("elevation", -100f, 1000f)?.let { view.elevation = it * density }
        values["paddingDp"]?.takeIf(String::isNotBlank)?.let { padding ->
            val sides = padding.csvFloats("padding", 4, -1000f, 1000f).map { (it * density).toInt() }
            view.setPadding(sides[0], sides[1], sides[2], sides[3])
        }
        val layoutParams = view.layoutParams
        if (layoutParams != null) {
            values["widthDp"]?.float("width", 1f, 10000f)?.let { layoutParams.width = (it * density).toInt() }
            values["heightDp"]?.float("height", 1f, 10000f)?.let { layoutParams.height = (it * density).toInt() }
            if (layoutParams is ViewGroup.MarginLayoutParams) {
                values["marginsDp"]?.takeIf(String::isNotBlank)?.let { margins ->
                    val sides = margins.csvFloats("margins", 4, -1000f, 1000f).map { (it * density).toInt() }
                    layoutParams.setMargins(sides[0], sides[1], sides[2], sides[3])
                }
            }
            view.layoutParams = layoutParams
        }
        if (view is TextView) {
            values["text"]?.let { view.text = it }
            values["textColor"]?.takeIf(String::isNotBlank)?.color("textColor")?.let(view::setTextColor)
            values["textSizeSp"]?.float("textSize", 1f, 500f)?.let {
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, it)
            }
        }
        view.requestLayout()
        view.invalidate()
    }

    private fun prepareActivity(activity: Activity) {
        if (activityReference.get() === activity) return
        resetAllInternal()
        activityReference = WeakReference(activity)
    }

    fun clear() = onMainThread {
        val hadComposeEdits = values.activeEditCount() > 0
        resetAllInternal()
        if (hadComposeEdits) activityReference.get()?.let(::triggerComposeRecomposition)
        activityReference.clear()
    }

    private fun resetAllInternal() {
        originalViewStates.entries.toList().forEach { (view, state) -> state.restore(view) }
        originalViewStates.clear()
        values.resetAll()
    }

    private fun activeEditCount(): Int = originalViewStates.size + values.activeEditCount()

    private fun failure(engine: String, message: String) =
        LayoutLiveEditResult(false, engine, message, activeEditCount())

    private fun findView(root: View, identity: Int): View? {
        if (System.identityHashCode(root) == identity) return root
        if (root !is ViewGroup) return null
        return (0 until root.childCount).firstNotNullOfOrNull { findView(root.getChildAt(it), identity) }
    }

    private fun String.viewIdentity(): Int? = when {
        startsWith("v:") -> substringAfter("v:").toIntOrNull()
        startsWith("s:v:") -> substringAfter("s:v:").substringBefore(':').toIntOrNull()
        else -> null
    }

    private fun triggerComposeRecomposition(activity: Activity) {
        runCatching {
            val hotReloader = Class.forName("androidx.compose.runtime.HotReloader")
            val companion = hotReloader.getField("Companion").get(null)
            val method = companion.javaClass.declaredMethods.first {
                it.name.startsWith("simulateHotReload") && it.parameterCount == 1
            }
            method.isAccessible = true
            method.invoke(companion, activity.applicationContext)
        }.getOrElse { throw IllegalStateException("Unable to recompose the running Compose UI", it) }
    }

    private fun String.float(name: String, min: Float, max: Float): Float {
        val parsed = toFloatOrNull()?.takeIf(Float::isFinite)
            ?: throw IllegalArgumentException("$name must be a number")
        require(parsed in min..max) { "$name must be between $min and $max" }
        return parsed
    }

    private fun String.boolean(name: String): Boolean =
        toBooleanStrictOrNull() ?: throw IllegalArgumentException("$name must be true or false")

    private fun String.color(name: String): Int =
        runCatching { Color.parseColor(this) }
            .getOrElse { throw IllegalArgumentException("$name must be a hex color") }

    private fun String.csvFloats(name: String, count: Int, min: Float, max: Float): List<Float> {
        val values = split(',').map(String::trim)
        require(values.size == count) { "$name requires $count comma-separated values" }
        return values.map { it.float(name, min, max) }
    }

    private fun <T> onMainThread(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val task = FutureTask(block)
        Handler(Looper.getMainLooper()).post(task)
        return try {
            task.get(8, TimeUnit.SECONDS)
        } catch (error: ExecutionException) {
            throw (error.cause ?: error)
        }
    }

    private data class ViewState(
        val alpha: Float,
        val visibility: Int,
        val enabled: Boolean,
        val contentDescription: CharSequence?,
        val background: Drawable?,
        val translationX: Float,
        val translationY: Float,
        val scaleX: Float,
        val scaleY: Float,
        val rotation: Float,
        val elevation: Float,
        val padding: IntArray,
        val width: Int?,
        val height: Int?,
        val margins: IntArray?,
        val text: CharSequence?,
        val textColors: ColorStateList?,
        val textSizePx: Float?
    ) {
        fun restore(view: View) {
            view.alpha = alpha
            view.visibility = visibility
            view.isEnabled = enabled
            view.contentDescription = contentDescription
            view.background = background
            view.translationX = translationX
            view.translationY = translationY
            view.scaleX = scaleX
            view.scaleY = scaleY
            view.rotation = rotation
            view.elevation = elevation
            view.setPadding(padding[0], padding[1], padding[2], padding[3])
            view.layoutParams?.let { params ->
                width?.let { params.width = it }
                height?.let { params.height = it }
                if (params is ViewGroup.MarginLayoutParams && margins != null) {
                    params.setMargins(margins[0], margins[1], margins[2], margins[3])
                }
                view.layoutParams = params
            }
            if (view is TextView) {
                text?.let { view.text = it }
                textColors?.let { view.setTextColor(it) }
                textSizePx?.let { view.setTextSize(TypedValue.COMPLEX_UNIT_PX, it) }
            }
            view.requestLayout()
            view.invalidate()
        }

        companion object {
            fun capture(view: View): ViewState {
                val params = view.layoutParams
                val marginParams = params as? ViewGroup.MarginLayoutParams
                return ViewState(
                    alpha = view.alpha,
                    visibility = view.visibility,
                    enabled = view.isEnabled,
                    contentDescription = view.contentDescription,
                    background = view.background?.constantState?.newDrawable()?.mutate() ?: view.background,
                    translationX = view.translationX,
                    translationY = view.translationY,
                    scaleX = view.scaleX,
                    scaleY = view.scaleY,
                    rotation = view.rotation,
                    elevation = view.elevation,
                    padding = intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom),
                    width = params?.width,
                    height = params?.height,
                    margins = marginParams?.let { intArrayOf(it.leftMargin, it.topMargin, it.rightMargin, it.bottomMargin) },
                    text = (view as? TextView)?.text,
                    textColors = (view as? TextView)?.textColors,
                    textSizePx = (view as? TextView)?.textSize
                )
            }
        }
    }
}
