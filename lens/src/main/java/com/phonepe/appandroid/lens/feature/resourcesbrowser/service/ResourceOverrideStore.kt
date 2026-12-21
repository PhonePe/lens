package com.phonepe.appandroid.lens.feature.resourcesbrowser.service

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * ResourceOverrideStore — holds the developer's runtime overrides for
 * string / color / dimen resources, and persists them across launches.
 *
 * Overrides are keyed by the fully-qualified resource name
 * ("com.app:string/title") so they survive rebuilds (ids can change, names don't).
 * At apply time the name is resolved back to an id via getIdentifier().
 */
internal class ResourceOverrideStore {
    private companion object {
        const val TAG = "🎨 ResOverride"
        const val PREFS = "lens_resource_overrides"
        const val KEY = "overrides_v1"
        const val MAX_RESOURCE_NAME_LENGTH = 256
        const val MAX_STRING_LENGTH = 10_000
        const val MAX_DIMEN_PX = 1_000_000f
        val resourceNamePattern =
            Pattern.compile("^([A-Za-z_][A-Za-z0-9_.]*):(string|color|dimen)/([A-Za-z_][A-Za-z0-9_]*)$")
        val COLOR_PATTERN = Regex("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})")
    }

    enum class Type { STRING, COLOR, DIMEN }

    data class Override(
        val resName: String,   // "com.app:string/title"
        val type: Type,
        val name: String,      // "title"
        val value: String      // string text, color hex "#AARRGGBB", or dimen px (float as string)
    )

    // resourceId -> override (resolved at apply time)
    private val byId = ConcurrentHashMap<Int, Override>()
    // resName -> override (persistent source of truth)
    private val byName = ConcurrentHashMap<String, Override>()

    @Volatile private var loaded = false
    private val listeners = mutableListOf<() -> Unit>()

    @Synchronized
    fun addChangeListener(l: () -> Unit) { listeners.add(l) }

    @Synchronized
    fun removeChangeListener(l: () -> Unit) { listeners.remove(l) }

    @Synchronized
    private fun notifyChanged() {
        listeners.toList().forEach { listener ->
            try {
                listener()
            } catch (e: Exception) {
                Log.e(TAG, "Override change listener failed", e)
            }
        }
    }

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY, null)
                if (raw != null) {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val ov = Override(
                            resName = o.getString("resName"),
                            type = Type.valueOf(o.getString("type")),
                            name = o.getString("name"),
                            value = o.getString("value")
                        )
                        byName[ov.resName] = ov
                    }
                    resolveIds(context)
                }
            } catch (e: Exception) {
                Log.w(TAG, "load failed: ${e.message}")
            }
            loaded = true
        }
    }

    private fun resolveIds(context: Context) {
        byId.clear()
        val res = context.resources
        for (ov in byName.values) {
            try {
                // resName format: "pkg:type/name"
                val pkg = ov.resName.substringBefore(':')
                val typeName = ov.resName.substringAfter(':').substringBefore('/')
                val entry = ov.resName.substringAfter('/')
                val id = res.getIdentifier(entry, typeName, pkg)
                if (id != 0) byId[id] = ov
            } catch (e: Exception) {
                Log.w(TAG, "Failed to resolve resource override ${ov.resName}", e)
            }
        }
    }

    @Synchronized
    fun setOverride(context: Context, ov: Override) {
        ensureLoaded(context)
        validateOverrideFields(ov)
        val name = resourceNamePattern.matcher(ov.resName)
        require(name.matches()) { "Invalid resource name" }
        val packageName = name.group(1)
        val resourceType = name.group(2)
        val entryName = name.group(3)
        val id = context.resources.getIdentifier(entryName, resourceType, packageName)
        if (id == 0) throw NoSuchElementException("Resource not found")
        if (context.resources.getResourceTypeName(id) != resourceType ||
            context.resources.getResourceEntryName(id) != entryName
        ) {
            throw IllegalArgumentException("Resource type or name does not match")
        }
        val previous = byName.put(ov.resName, ov)
        try {
            persist(context)
        } catch (e: Exception) {
            if (previous == null) byName.remove(ov.resName) else byName[ov.resName] = previous
            throw e
        }
        resolveIds(context)
        notifyChanged()
    }

    @Synchronized
    fun clearOverride(context: Context, resName: String) {
        validateResourceName(resName)
        ensureLoaded(context)
        val removed = byName.remove(resName)
        try {
            persist(context)
        } catch (e: Exception) {
            if (removed != null) byName[resName] = removed
            throw e
        }
        resolveIds(context)
        notifyChanged()
    }

    @Synchronized
    fun clearAll(context: Context) {
        ensureLoaded(context)
        val previous = byName.toMap()
        byName.clear()
        try {
            persist(context)
        } catch (e: Exception) {
            byName.putAll(previous)
            throw e
        }
        byId.clear()
        notifyChanged()
    }

    @Synchronized
    private fun persist(context: Context) {
        val arr = JSONArray()
        for (ov in byName.values) {
            arr.put(JSONObject().apply {
                put("resName", ov.resName)
                put("type", ov.type.name)
                put("name", ov.name)
                put("value", ov.value)
            })
        }
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).commit()) { "Unable to persist resource overrides" }
    }

    // ===== Fast lookups used by LensResources at draw time =====

    fun hasAny(): Boolean = byId.isNotEmpty()

    fun getStringOverride(id: Int): String? =
        byId[id]?.takeIf { it.type == Type.STRING }?.value

    fun getColorOverride(id: Int): Int? {
        val ov = byId[id]?.takeIf { it.type == Type.COLOR } ?: return null
        return try { android.graphics.Color.parseColor(ov.value) } catch (e: Exception) { null }
    }

    fun getDimenOverride(id: Int): Float? {
        val ov = byId[id]?.takeIf { it.type == Type.DIMEN } ?: return null
        return ov.value.toFloatOrNull()
    }

    fun allOverrides(): List<Override> = byName.values.toList()

    fun overrideForName(resName: String): Override? = byName[resName]

    internal fun validateOverrideFields(ov: Override) {
        validateResourceName(ov.resName)
        val matcher = resourceNamePattern.matcher(ov.resName)
        require(matcher.matches()) { "Invalid resource name" }
        require(matcher.group(2)?.uppercase() == ov.type.name) { "Resource type does not match" }
        require(matcher.group(3) == ov.name) { "Resource name does not match" }
        when (ov.type) {
            Type.STRING -> require(ov.value.length <= MAX_STRING_LENGTH) { "String override is too long" }
            Type.COLOR -> require(COLOR_PATTERN.matches(ov.value)) { "Invalid color value" }
            Type.DIMEN -> {
                val px = ov.value.toFloatOrNull()
                require(px != null && px.isFinite() && kotlin.math.abs(px) <= MAX_DIMEN_PX) {
                    "Invalid dimension value"
                }
            }
        }
    }

    private fun validateResourceName(resName: String) {
        require(resName.length <= MAX_RESOURCE_NAME_LENGTH) { "Resource name is too long" }
        require(resourceNamePattern.matcher(resName).matches()) { "Invalid resource name" }
    }
}
