package com.phonepe.appandroid.lens.feature.statewatcher.service

import android.app.Activity
import android.app.Application
import android.content.Context
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModel
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Finds app singletons: Kotlin `object`s, Java static singletons and classes / top-level
 * files holding mutable static state.
 *
 * Only classes the app has **already loaded** are inspected (via ClassLoader.findLoadedClass),
 * so Lens never loads or initialises a class on its own.
 */
internal class SingletonScanner {

    private companion object {
        const val TAG = "🧠 Singletons"
    }

    data class Singleton(
        val clazz: Class<*>,
        /** INSTANCE of a Kotlin object, or null for static-only holders. */
        val instance: Any?,
        val fieldCount: Int
    ) {
        val kind: String get() = if (instance != null) "object" else "static"
    }

    private val EXCLUDED_NAME_PARTS = listOf(
        "ComposableSingletons", "LiveLiterals", "\$\$", "\$lambda", "\$WhenMappings", "\$serializer",
        "_Factory", "_Impl", "_MembersInjector", "_HiltModules", "_GeneratedInjector",
        "_ComponentTreeDeps", "_HiltComponents", "_Provide", "DataBinderMapperImpl",
        "\$special\$", "\$inlined\$", "\$sam\$"
    )

    @Volatile private var candidates: List<String>? = null
    @Volatile private var prefixes: List<String> = emptyList()
    private val infoCache = java.util.concurrent.ConcurrentHashMap<String, Singleton>()
    private val rejected = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    private val findLoadedClass: Method? by lazy {
        runCatching {
            ClassLoader::class.java.getDeclaredMethod("findLoadedClass", String::class.java).apply { isAccessible = true }
        }.getOrNull()
    }

    fun appPrefixes(): List<String> = prefixes

    fun scan(application: Application): List<Singleton> {
        val names = candidates ?: loadCandidates(application).also { candidates = it }
        val loader = application.classLoader
        val finder = findLoadedClass ?: return emptyList()
        val result = mutableListOf<Singleton>()
        for (name in names) {
            if (name in rejected) continue
            val cached = infoCache[name]
            if (cached != null) {
                result.add(cached)
                continue
            }
            val clazz = runCatching { finder.invoke(loader, name) as? Class<*> }.getOrNull() ?: continue
            val info = describe(clazz)
            if (info == null) rejected.add(name) else {
                infoCache[name] = info
                result.add(info)
            }
        }
        return result.sortedBy { it.clazz.simpleName.lowercase() }
    }

    private fun describe(clazz: Class<*>): Singleton? = try {
        if (clazz.isInterface || clazz.isAnnotation || clazz.isEnum || clazz.isSynthetic || clazz.isAnonymousClass) {
            null
        } else if (isScreenOrFrameworkType(clazz)) {
            null
        } else {
            val instanceField = clazz.declaredFields.firstOrNull {
                it.name == "INSTANCE" && Modifier.isStatic(it.modifiers) && it.type == clazz
            }
            val instance = instanceField?.let { field ->
                field.isAccessible = true
                runCatching { field.get(null) }.getOrNull()
            }
            val fieldCount = ObjectInspector.countRootFields(clazz, instance != null)
            if (fieldCount == 0) null else Singleton(clazz, instance, fieldCount)
        }
    } catch (t: Throwable) {
        Log.v(TAG, "Skipping ${clazz.name}: ${t.message}")
        null
    }

    /** Screens and ViewModels already appear in the component tree; framework types are noise. */
    private fun isScreenOrFrameworkType(clazz: Class<*>): Boolean =
        Activity::class.java.isAssignableFrom(clazz) ||
            Fragment::class.java.isAssignableFrom(clazz) ||
            ViewModel::class.java.isAssignableFrom(clazz) ||
            Application::class.java.isAssignableFrom(clazz) ||
            View::class.java.isAssignableFrom(clazz)

    @Suppress("DEPRECATION")
    private fun loadCandidates(application: Application): List<String> {
        prefixes = computePrefixes(application)
        val lensPackage = ComponentTracker::class.java.name.substringBefore(".feature.")
        val info = application.applicationInfo
        val apks = listOfNotNull(info.sourceDir) + info.splitSourceDirs.orEmpty()
        val names = linkedSetOf<String>()
        for (apk in apks) {
            runCatching {
                val dex = dalvik.system.DexFile(apk)
                try {
                    val entries = dex.entries()
                    while (entries.hasMoreElements()) {
                        val name = entries.nextElement()
                        if (prefixes.any(name::startsWith) && !name.startsWith(lensPackage) && isCandidateName(name)) {
                            names.add(name)
                        }
                    }
                } finally {
                    dex.close()
                }
            }.onFailure { Log.w(TAG, "Could not read classes from $apk: ${it.message}") }
        }
        Log.d(TAG, "Singleton candidates: ${names.size} (prefixes=$prefixes)")
        return names.toList()
    }

    /** App code = the Application's package root (first 3 segments) plus the package name. */
    private fun computePrefixes(context: Context): List<String> {
        val fromApplication = context.applicationContext.javaClass.name
            .substringBeforeLast('.', "")
            .split('.')
            .take(3)
            .joinToString(".")
        return listOf(fromApplication, context.packageName)
            .filter { it.count { ch -> ch == '.' } >= 1 }
            .map { "$it." }
            .filterNot(ObjectInspector::isFrameworkClass)
            .distinct()
    }

    private val ANONYMOUS_SUFFIX = Regex("\\$\\d+$")

    private fun isCandidateName(name: String): Boolean {
        val simple = name.substringAfterLast('.')
        if (simple == "R" || simple.startsWith("R\$") || simple == "BR" || simple == "BuildConfig") return false
        if (simple.startsWith("Hilt_") || simple.startsWith("Dagger")) return false
        if (simple.endsWith("\$Companion")) return false
        if (EXCLUDED_NAME_PARTS.any(simple::contains)) return false
        if (ANONYMOUS_SUFFIX.containsMatchIn(simple)) return false
        if (name.contains(".databinding.")) return false
        return true
    }
}


