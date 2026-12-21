package com.phonepe.appandroid.lens.feature.resourcesbrowser.runtime

import android.app.Activity
import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import com.phonepe.appandroid.lens.feature.resourcesbrowser.service.ResourceOverrideStore

/**
 * LensInflaterFactory — re-applies runtime resource overrides to views as they
 * are inflated from XML.
 *
 * XML inflation reads `android:text="@string/x"` etc. directly from the
 * AssetManager via TypedArray, bypassing [LensResources]. So for XML layouts we
 * intercept inflation, let AppCompat create + tint the view as usual, then patch
 * any attribute that points at a resource the developer has overridden.
 *
 * It delegates view creation back to the host [Activity] (which is itself an
 * AppCompat [LayoutInflater.Factory2]) so AppCompat tinting is preserved.
 */
internal class LensInflaterFactory(
    private val activity: Activity,
    private val store: ResourceOverrideStore
) : LayoutInflater.Factory2 {

    private val androidNs = "http://schemas.android.com/apk/res/android"

    override fun onCreateView(
        parent: View?,
        name: String,
        context: Context,
        attrs: AttributeSet
    ): View? {
        // Let AppCompat create + tint the view (returns AppCompatTextView/Button/etc).
        val view = (activity as? LayoutInflater.Factory2)?.onCreateView(parent, name, context, attrs)
        if (view != null) patch(view, attrs)
        return view
    }

    override fun onCreateView(name: String, context: Context, attrs: AttributeSet): View? {
        return onCreateView(null, name, context, attrs)
    }

    /** Apply overrides on top of whatever XML declared, only for overridden resources. */
    private fun patch(view: View, attrs: AttributeSet) {
        try {
            // android:text -> string override
            val textId = attrs.getAttributeResourceValue(androidNs, "text", 0)
            if (textId != 0 && view is TextView) {
                store.getStringOverride(textId)?.let { view.text = it }
            }

            // android:hint -> string override
            val hintId = attrs.getAttributeResourceValue(androidNs, "hint", 0)
            if (hintId != 0 && view is TextView) {
                store.getStringOverride(hintId)?.let { view.hint = it }
            }

            // android:textColor -> color override
            val textColorId = attrs.getAttributeResourceValue(androidNs, "textColor", 0)
            if (textColorId != 0 && view is TextView) {
                store.getColorOverride(textColorId)?.let { view.setTextColor(it) }
            }

            // android:background -> color override
            val bgId = attrs.getAttributeResourceValue(androidNs, "background", 0)
            if (bgId != 0) {
                store.getColorOverride(bgId)?.let { view.setBackgroundColor(it) }
            }

            // android:textSize -> dimen override (px)
            val textSizeId = attrs.getAttributeResourceValue(androidNs, "textSize", 0)
            if (textSizeId != 0 && view is TextView) {
                store.getDimenOverride(textSizeId)?.let {
                    view.setTextSize(TypedValue.COMPLEX_UNIT_PX, it)
                }
            }
        } catch (e: Throwable) {
            // Never break inflation because of an override.
        }
    }
}
