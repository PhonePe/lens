package com.phonepe.appandroid.lens.feature.resourcesbrowser.runtime

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.phonepe.appandroid.lens.feature.resourcesbrowser.service.ResourceOverrideStore
import java.lang.ref.WeakReference

/**
 * ResourcesInstaller — installs [LensResources] into every Activity so that
 * runtime overrides from [ResourceOverrideStore] take effect on screen.
 *
 * Strategy:
 *  • API 29+: swap resources in onActivityPreCreated (before setContentView),
 *    so overrides apply on the very next screen creation.
 *  • API 23–28: swap in onActivityCreated; overrides apply after the next
 *    recreate() (we trigger that automatically when an override changes).
 *
 * Best-effort + heavily guarded — if reflection fails on a device, browsing /
 * editing / export still work; only the live on-screen apply is affected.
 */
internal class ResourcesInstaller(private val store: ResourceOverrideStore) {

    private companion object {
        const val TAG = "🎨 ResInstaller"
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val liveActivities = mutableListOf<WeakReference<Activity>>()
    private var registered = false
    private var application: Application? = null
    private var callbacks: Application.ActivityLifecycleCallbacks? = null
    private val changeListener: () -> Unit = { refreshAll() }

    fun initialize(application: Application) {
        if (registered) return
        registered = true
        this.application = application

        store.ensureLoaded(application)
        store.addChangeListener(changeListener)

        callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                installInflaterFactory(activity)
                install(activity)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                installInflaterFactory(activity)
                install(activity)
                track(activity)
            }

            override fun onActivityStarted(activity: Activity) { track(activity) }
            override fun onActivityResumed(activity: Activity) {
                track(activity)
                // Universal cross-version override apply: patch the live view tree.
                if (store.hasAny()) {
                    mainHandler.post { applyOverridesToViews(activity) }
                }
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                liveActivities.removeAll { it.get() == null || it.get() === activity }
            }
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        Log.d(TAG, "ResourcesInstaller initialized")
    }

    fun cleanup() {
        callbacks?.let { application?.unregisterActivityLifecycleCallbacks(it) }
        store.removeChangeListener(changeListener)
        mainHandler.removeCallbacksAndMessages(null)
        liveActivities.clear()
        callbacks = null
        application = null
        registered = false
    }

    private fun track(activity: Activity) {
        if (liveActivities.none { it.get() === activity }) {
            liveActivities.add(WeakReference(activity))
        }
    }

    /**
     * Install a LayoutInflater factory so XML-inflated values (android:text,
     * android:textColor, android:background, android:textSize) also pick up
     * overrides. Must run before setContentView — i.e. in onActivityPreCreated.
     * On API < 29 (no PreCreated callback) AppCompat already owns the factory,
     * so XML overrides require API 29+; programmatic getString/getColor still work.
     */
    private fun installInflaterFactory(activity: Activity) {
        try {
            val inflater = LayoutInflater.from(activity)
            if (inflater.factory2 is LensInflaterFactory) return
            if (inflater.factory2 == null) {
                inflater.factory2 = LensInflaterFactory(activity, store)
            }
        } catch (e: Throwable) {
            Log.v(TAG, "inflater factory not installed: ${e.message}")
        }
    }

    /** Swap the Activity's Resources for a LensResources wrapper (idempotent). */
    private fun install(activity: Activity) {
        try {
            val current = activity.resources
            if (current is LensResources) return
            val wrapped = LensResources(current, store)
            setResourcesField(activity, wrapped)
            setResourcesField(activity.baseContext, wrapped)
        } catch (e: Throwable) {
            Log.v(TAG, "install failed: ${e.message}")
        }
    }

    /** Reflectively set the private `mResources` field walking up the class hierarchy. */
    private fun setResourcesField(target: Context?, value: android.content.res.Resources) {
        if (target == null) return
        var clazz: Class<*>? = target.javaClass
        while (clazz != null) {
            try {
                val f = clazz.getDeclaredField("mResources")
                f.isAccessible = true
                f.set(target, value)
                return
            } catch (e: NoSuchFieldException) {
                clazz = clazz.superclass
            } catch (e: Throwable) {
                return
            }
        }
    }

    /** Recreate all live activities so overrides are picked up immediately. */
    fun refreshAll() {
        mainHandler.post {
            val snapshot = liveActivities.mapNotNull { it.get() }
            for (act in snapshot) {
                try {
                    install(act)            // ensure wrapper present
                    // Patch live Views immediately (works on all API levels, no recreate flicker).
                    applyOverridesToViews(act)
                    // Recreate to refresh Compose / re-read wrapped resources.
                    act.recreate()
                } catch (e: Throwable) {
                    Log.v(TAG, "refresh failed for ${act.javaClass.simpleName}: ${e.message}")
                }
            }
        }
    }

    /**
     * Apply overrides to a live View hierarchy by matching current values against
     * the ORIGINAL resource value, then replacing. Works on every API level and
     * for both XML-inflated and programmatic Views (no inflater-factory timing).
     */
    private fun applyOverridesToViews(activity: Activity) {
        try {
            val root = activity.window?.decorView ?: return
            // Fresh (un-wrapped) Resources → gives us the ORIGINAL values to match against.
            val original = activity
                .createConfigurationContext(Configuration(activity.resources.configuration))
                .resources

            val stringMap = HashMap<String, String>()   // originalText -> newText
            val colorMap = HashMap<Int, Int>()           // originalColor -> newColor
            val sizeMap = HashMap<Int, Float>()          // originalPxRounded -> newPx

            for (ov in store.allOverrides()) {
                val pkg = ov.resName.substringBefore(':')
                val typeName = ov.resName.substringAfter(':').substringBefore('/')
                val entry = ov.resName.substringAfter('/')
                val id = try { original.getIdentifier(entry, typeName, pkg) } catch (e: Exception) { 0 }
                if (id == 0) continue
                when (ov.type) {
                    ResourceOverrideStore.Type.STRING ->
                        try { stringMap[original.getString(id)] = ov.value } catch (e: Exception) {}
                    ResourceOverrideStore.Type.COLOR -> {
                        val orig = try { original.getColor(id, null) } catch (e: Exception) { null }
                        val nw = try { android.graphics.Color.parseColor(ov.value) } catch (e: Exception) { null }
                        if (orig != null && nw != null) colorMap[orig] = nw
                    }
                    ResourceOverrideStore.Type.DIMEN -> {
                        val orig = try { Math.round(original.getDimension(id)) } catch (e: Exception) { continue }
                        ov.value.toFloatOrNull()?.let { sizeMap[orig] = it }
                    }
                }
            }

            if (stringMap.isEmpty() && colorMap.isEmpty() && sizeMap.isEmpty()) return
            walkAndPatch(root, stringMap, colorMap, sizeMap)
        } catch (e: Throwable) {
            Log.v(TAG, "applyOverridesToViews failed: ${e.message}")
        }
    }

    private fun walkAndPatch(
        v: View,
        strings: Map<String, String>,
        colors: Map<Int, Int>,
        sizes: Map<Int, Float>
    ) {
        if (v is TextView) {
            val txt = v.text?.toString()
            if (txt != null) strings[txt]?.let { v.text = it }
            colors[v.currentTextColor]?.let { v.setTextColor(it) }
            if (sizes.isNotEmpty()) {
                sizes[Math.round(v.textSize)]?.let { v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, it) }
            }
        }
        val bg = v.background
        if (bg is ColorDrawable) colors[bg.color]?.let { v.setBackgroundColor(it) }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walkAndPatch(v.getChildAt(i), strings, colors, sizes)
        }
    }
}
