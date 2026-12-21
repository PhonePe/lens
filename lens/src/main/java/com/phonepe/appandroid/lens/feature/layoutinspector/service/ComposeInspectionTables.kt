package com.phonepe.appandroid.lens.feature.layoutinspector.service

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.tooling.CompositionData
import androidx.compose.ui.platform.AbstractComposeView
import java.util.Collections
import java.util.WeakHashMap

/**
 * Shared access to Compose "inspection tables" (the slot-table set Android Studio uses).
 *
 * Compose only records source information (composable names, file and line) when this set is
 * present *before* a composition is created. [preinstall] tags every [AbstractComposeView] early
 * (before it attaches), so state can be read later without forcing a recomposition that would
 * reset `remember` state.
 */
internal object ComposeInspectionTables {

    private const val ANDROID_COMPOSE_VIEW = "androidx.compose.ui.platform.AndroidComposeView"

    private val reflectedTagId: Int? by lazy {
        runCatching {
            Class.forName("androidx.compose.ui.R\$id")
                .getField("inspection_slot_table_set")
                .getInt(null)
        }.getOrNull()?.takeIf { it != 0 }
    }

    fun isComposeRoot(view: View): Boolean = view.javaClass.name == ANDROID_COMPOSE_VIEW

    /** Tags compose hosts under [root] that have not composed yet. Safe to call repeatedly. */
    fun preinstall(root: View?) {
        root ?: return
        val tagId = tagId(root) ?: return
        visit(root) { view ->
            if (view is AbstractComposeView && view.getTag(tagId) == null) {
                view.setTag(tagId, newStore())
            }
        }
    }

    /** Returns the store for an AndroidComposeView, looking at its parent ComposeView as Compose does. */
    @Suppress("UNCHECKED_CAST")
    fun store(view: View): MutableSet<CompositionData>? {
        val tagId = tagId(view) ?: return null
        return (view.getTag(tagId) as? MutableSet<CompositionData>)
            ?: ((view.parent as? View)?.getTag(tagId) as? MutableSet<CompositionData>)
    }

    fun tables(view: View): List<CompositionData> = store(view)?.toList().orEmpty()

    /**
     * Makes sure an AndroidComposeView has a store. Returns true when a recomposition is still
     * required to populate it (i.e. the composition existed before the store).
     */
    fun ensureStore(view: View): Boolean {
        val tagId = tagId(view) ?: return false
        val existing = store(view)
        if (existing != null) {
            if (view.getTag(tagId) == null) view.setTag(tagId, existing)
            return existing.isEmpty()
        }
        view.setTag(tagId, newStore())
        return true
    }

    fun composeRoots(root: View): List<View> = buildList {
        visit(root) { if (isComposeRoot(it)) add(it) }
    }

    @SuppressLint("DiscouragedApi")
    fun tagId(view: View): Int? =
        reflectedTagId ?: sequenceOf(view.context.packageName, "androidx.compose.ui")
            .map { view.resources.getIdentifier("inspection_slot_table_set", "id", it) }
            .firstOrNull { it != 0 }

    private fun newStore(): MutableSet<CompositionData> =
        Collections.newSetFromMap(WeakHashMap<CompositionData, Boolean>())

    private fun visit(view: View, block: (View) -> Unit) {
        block(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) visit(view.getChildAt(index), block)
        }
    }
}

