package com.phonepe.appandroid.lens.feature.resourcesbrowser.runtime

import android.content.res.Resources
import com.phonepe.appandroid.lens.feature.resourcesbrowser.service.ResourceOverrideStore

/**
 * LensResources — a thin [Resources] subclass that checks
 * [ResourceOverrideStore] before delegating to the real resource value.
 *
 * It is constructed from the host app's existing Resources (sharing the same
 * AssetManager / DisplayMetrics / Configuration), so it behaves identically
 * except for the small set of resources the developer has overridden at runtime.
 */
@Suppress("DEPRECATION")
internal class LensResources(base: Resources, private val store: ResourceOverrideStore) : Resources(
    base.assets,
    base.displayMetrics,
    base.configuration
) {

    override fun getText(id: Int): CharSequence {
        store.getStringOverride(id)?.let { return it }
        return super.getText(id)
    }

    override fun getText(id: Int, def: CharSequence?): CharSequence? {
        store.getStringOverride(id)?.let { return it }
        return super.getText(id, def)
    }

    override fun getString(id: Int): String {
        store.getStringOverride(id)?.let { return it }
        return super.getString(id)
    }

    override fun getString(id: Int, vararg formatArgs: Any?): String {
        store.getStringOverride(id)?.let { ov ->
            return try { String.format(ov, *formatArgs) } catch (e: Exception) { ov }
        }
        return super.getString(id, *formatArgs)
    }

    override fun getColor(id: Int, theme: Theme?): Int {
        store.getColorOverride(id)?.let { return it }
        return super.getColor(id, theme)
    }

    @Deprecated("Deprecated in Java")
    override fun getColor(id: Int): Int {
        store.getColorOverride(id)?.let { return it }
        @Suppress("DEPRECATION")
        return super.getColor(id)
    }

    override fun getDimension(id: Int): Float {
        store.getDimenOverride(id)?.let { return it }
        return super.getDimension(id)
    }

    override fun getDimensionPixelSize(id: Int): Int {
        store.getDimenOverride(id)?.let { return Math.round(it) }
        return super.getDimensionPixelSize(id)
    }

    override fun getDimensionPixelOffset(id: Int): Int {
        store.getDimenOverride(id)?.let { return it.toInt() }
        return super.getDimensionPixelOffset(id)
    }
}
