package com.phonepe.appandroid.lens.feature.resourcesbrowser.service

import android.content.Context
import android.content.res.Configuration
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.ColorResource
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.ColorResources
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.DimensionResource
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.DimensionResources
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.ResourceExport
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.StringResource
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.StringResources
import java.lang.reflect.Field
import java.util.Locale

/**
 * ResourcesBrowserService — enumerates the app's string / color / dimen
 * resources (strings across every bundled locale) for the browser UI,
 * and produces export XML.
 *
 * Enumeration uses the app's generated R class (fast & reliable for the
 * app's own resources). Library resources are intentionally excluded in v1.
 */
internal class ResourcesBrowserService(private val store: ResourceOverrideStore) {

    private companion object {
        const val TAG = "🎨 ResBrowser"
        const val MAX_STRINGS = 5000
    }

    // ===== Public API =====

    fun getStrings(context: Context): StringResources? {
        store.ensureLoaded(context)
        val res = context.resources
        return try {
            val locales = supportedLocales(context)
            val stringFields = resourceFields(context, "string")

            // Resources forced to the default (values/) by using an invalid locale,
            // so we can tell a real translation apart from a fallback.
            val defaultRes = localizedResources(context, "zz-ZZ")

            // Pre-build localized contexts for each locale
            val localizedRes = locales.associateWith { localeTag ->
                localizedResources(context, localeTag)
            }

            val realLocales = sortedSetOf<String>()
            val rows = mutableListOf<StringResource>()
            for (field in stringFields) {
                if (rows.size >= MAX_STRINGS) break
                val id = try { field.getInt(null) } catch (e: Exception) { continue }
                val name = field.name
                val resName = safeResName(res, id) ?: "$id"

                val defaultValue = try { defaultRes.getString(id) } catch (e: Exception) { "" }

                // Only keep locales whose value DIFFERS from default = a real translation
                val translations = mutableMapOf<String, String>()
                for ((tag, lr) in localizedRes) {
                    val v = try { lr.getString(id) } catch (e: Exception) { null } ?: continue
                    if (v != defaultValue) {
                        translations[tag] = v
                        realLocales.add(tag)
                    }
                }

                val ov = store.overrideForName(resName)
                rows += StringResource(id, name, resName, defaultValue, translations, ov?.let { true }, ov?.value)
            }

            StringResources(realLocales.toList(), locales.size, Locale.getDefault().toLanguageTag(), rows)
        } catch (e: Exception) {
            Log.e(TAG, "getStrings failed", e)
            null
        }
    }

    fun getColors(context: Context): ColorResources? {
        store.ensureLoaded(context)
        val res = context.resources
        return try {
            val colorFields = resourceFields(context, "color")

            // Night-mode resources for dark variant
            val darkRes = nightModeResources(context, dark = true)
            val lightRes = nightModeResources(context, dark = false)

            val rows = mutableListOf<ColorResource>()
            for (field in colorFields) {
                val id = try { field.getInt(null) } catch (e: Exception) { continue }
                val name = field.name
                val resName = safeResName(res, id) ?: "$id"

                val light = try { lightRes.getColor(id, null) } catch (e: Exception) { null }
                val dark = try { darkRes.getColor(id, null) } catch (e: Exception) { null }

                val ov = store.overrideForName(resName)
                rows += ColorResource(
                    id, name, resName, light?.let(::toHex), dark?.let(::toHex),
                    hasDarkVariant = true.takeIf { light != dark },
                    overridden = ov?.let { true },
                    overrideValue = ov?.value
                )
            }
            ColorResources(rows)
        } catch (e: Exception) {
            Log.e(TAG, "getColors failed", e)
            null
        }
    }

    fun getDimens(context: Context): DimensionResources? {
        store.ensureLoaded(context)
        val res = context.resources
        val density = res.displayMetrics.density
        val scaledDensity = res.displayMetrics.scaledDensity
        return try {
            val dimenFields = resourceFields(context, "dimen")

            val rows = mutableListOf<DimensionResource>()
            for (field in dimenFields) {
                val id = try { field.getInt(null) } catch (e: Exception) { continue }
                val name = field.name
                val resName = safeResName(res, id) ?: "$id"
                val px = try { res.getDimension(id) } catch (e: Exception) { continue }

                val ov = store.overrideForName(resName)
                rows += DimensionResource(
                    id, name, resName, px,
                    dp = if (density > 0) px / density else px,
                    sp = if (scaledDensity > 0) px / scaledDensity else px,
                    overridden = ov?.let { true },
                    overrideValue = ov?.value
                )
            }
            DimensionResources(density, rows)
        } catch (e: Exception) {
            Log.e(TAG, "getDimens failed", e)
            null
        }
    }

    /** Build XML snippets for the current overrides, grouped by type. */
    fun exportOverridesXml(): ResourceExport {
        val overrides = store.allOverrides()
        val strings = StringBuilder()
        val colors = StringBuilder()
        val dimens = StringBuilder()

        for (ov in overrides) {
            when (ov.type) {
                ResourceOverrideStore.Type.STRING ->
                    strings.append("    <string name=\"${ov.name}\">${xmlEscape(ov.value)}</string>\n")
                ResourceOverrideStore.Type.COLOR ->
                    colors.append("    <color name=\"${ov.name}\">${ov.value}</color>\n")
                ResourceOverrideStore.Type.DIMEN -> {
                    // The override is stored in px, so keep the exported XML value in px.
                    val px = ov.value.toFloatOrNull() ?: 0f
                    dimens.append("    <dimen name=\"${ov.name}\">${px}px</dimen>\n")
                }
            }
        }

        val xml = StringBuilder()
        if (strings.isNotEmpty()) xml.append("<!-- strings.xml -->\n<resources>\n$strings</resources>\n\n")
        if (colors.isNotEmpty()) xml.append("<!-- colors.xml -->\n<resources>\n$colors</resources>\n\n")
        if (dimens.isNotEmpty()) xml.append("<!-- dimens.xml -->\n<resources>\n$dimens</resources>\n")

        return ResourceExport(overrides.size, if (xml.isEmpty()) "<!-- No overrides yet -->" else xml.toString())
    }

    // ===== Helpers =====

    private fun supportedLocales(context: Context): List<String> {
        return try {
            @Suppress("DEPRECATION")
            val raw = context.resources.assets.locales
            raw.filter { it.isNotBlank() }
                .map { it } // keep BCP-47-ish tags as provided
                .distinct()
                .sorted()
                .ifEmpty { listOf(Locale.getDefault().toLanguageTag()) }
        } catch (e: Exception) {
            listOf(Locale.getDefault().toLanguageTag())
        }
    }

    private fun localizedResources(context: Context, localeTag: String): android.content.res.Resources {
        return try {
            val config = Configuration(context.resources.configuration)
            config.setLocale(Locale.forLanguageTag(localeTag))
            context.createConfigurationContext(config).resources
        } catch (e: Exception) {
            context.resources
        }
    }

    private fun nightModeResources(context: Context, dark: Boolean): android.content.res.Resources {
        return try {
            val config = Configuration(context.resources.configuration)
            val mode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
            context.createConfigurationContext(config).resources
        } catch (e: Exception) {
            context.resources
        }
    }

    private fun resourceFields(context: Context, type: String): Array<Field> {
        val candidates = linkedSetOf(
            context.packageName,
            context.packageName.removeSuffix(".debug"),
            context.applicationContext.packageName,
            context.applicationInfo.packageName
        )
        fun findClass(name: String): Class<*>? =
            try {
                Class.forName(name)
            } catch (_: ClassNotFoundException) {
                null
            }

        candidates.firstNotNullOfOrNull { findClass("$it.R\$$type") }?.let { return it.fields }
        // Android omits R.<type> when the app has no resources of that type.
        check(candidates.any { findClass("$it.R") != null }) { "Could not locate the app R class" }
        return emptyArray()
    }

    private fun safeResName(res: android.content.res.Resources, id: Int): String? =
        try { res.getResourceName(id) } catch (e: Exception) { null }

    private fun toHex(color: Int): String =
        String.format("#%08X", color)

    private fun xmlEscape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

}
