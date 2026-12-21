package com.phonepe.appandroid.lens.feature.statewatcher.service

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.layoutinspector.service.ComposeInspectionTables
import com.phonepe.appandroid.lens.feature.statewatcher.service.ObjectInspector.RootKind
import com.phonepe.appandroid.lens.feature.statewatcher.model.ComponentNode
import com.phonepe.appandroid.lens.feature.statewatcher.model.StateTree
import com.phonepe.appandroid.lens.feature.statewatcher.model.ViewModelNode
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Tracks the app's live objects and builds the State Watcher tree:
 *
 * Application → Singletons → Activities → (fields, intent, ViewModels,
 * navigation back stack → ViewModels, composable state, fragments).
 *
 * Every inspectable object gets a dot-free *root token* (app, a…, f…, v…, s…, c…) that
 * field paths start with, so [RuntimeEditor] can find the live object again.
 */
internal class ComponentTracker(
    private val scanner: SingletonScanner,
    private val composeStates: ComposeStateCollector
) {

    private companion object {
        const val TAG = "🧠 StateWatcher"
        const val NAV_ARG_PREFIX = "android-support-nav:"
    }

    private data class ActivityEntry(
        val activityRef: WeakReference<Activity>,
        val lifecycleState: String,
        val id: String
    )

    private data class FragmentEntry(
        val fragmentRef: WeakReference<Fragment>,
        val lifecycleState: String,
        val id: String
    )

    private val activeActivities = ConcurrentHashMap<String, ActivityEntry>()
    private val activeFragments = ConcurrentHashMap<String, CopyOnWriteArrayList<FragmentEntry>>()
    private val fragmentCallbacks =
        ConcurrentHashMap<String, Pair<WeakReference<FragmentManager>, FragmentManager.FragmentLifecycleCallbacks>>()

    /** token → WeakReference / Class / strong singleton instance. Replaced on every tree build. */
    @Volatile
    private var roots: Map<String, Any> = emptyMap()

    private var isRegistered = false
    private var activityCallbacks: Application.ActivityLifecycleCallbacks? = null
    private var application: Application? = null

    // ==================== Lifecycle tracking ====================

    fun initialize(application: Application) {
        if (isRegistered) return
        isRegistered = true
        this.application = application

        activityCallbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                trackActivity(activity, "CREATED")
                registerFragmentCallbacks(activity)
            }

            override fun onActivityPostCreated(activity: Activity, savedInstanceState: Bundle?) {
                prepareCompose(activity)
            }

            override fun onActivityStarted(activity: Activity) {
                prepareCompose(activity)
                trackActivity(activity, "STARTED")
            }

            override fun onActivityResumed(activity: Activity) {
                prepareCompose(activity)
                trackActivity(activity, "RESUMED")
                registerFragmentCallbacks(activity)
            }

            override fun onActivityPaused(activity: Activity) = trackActivity(activity, "PAUSED")

            override fun onActivityStopped(activity: Activity) = trackActivity(activity, "STOPPED")

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) {
                val id = activityId(activity)
                activeActivities.remove(id)
                activeFragments.remove(id)
                unregisterFragmentCallbacks(id)
            }
        }

        application.registerActivityLifecycleCallbacks(activityCallbacks)
        Log.d(TAG, "ComponentTracker initialized")
    }

    /** Tag Compose hosts before they compose so composable names and lines are recorded. */
    private fun prepareCompose(activity: Activity) {
        runCatching { ComposeInspectionTables.preinstall(activity.window?.peekDecorView()) }
    }

    private fun registerFragmentCallbacks(activity: Activity) {
        if (activity !is FragmentActivity) return
        val activityId = activityId(activity)
        if (fragmentCallbacks.containsKey(activityId)) return
        val manager = activity.supportFragmentManager
        val callbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
            override fun onFragmentCreated(fm: FragmentManager, f: Fragment, savedInstanceState: Bundle?) =
                trackFragment(f, "CREATED", activityId)

            override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
                runCatching { ComposeInspectionTables.preinstall(v) }
            }

            override fun onFragmentStarted(fm: FragmentManager, f: Fragment) = trackFragment(f, "STARTED", activityId)
            override fun onFragmentResumed(fm: FragmentManager, f: Fragment) = trackFragment(f, "RESUMED", activityId)
            override fun onFragmentPaused(fm: FragmentManager, f: Fragment) = trackFragment(f, "PAUSED", activityId)
            override fun onFragmentStopped(fm: FragmentManager, f: Fragment) = trackFragment(f, "STOPPED", activityId)

            override fun onFragmentDestroyed(fm: FragmentManager, f: Fragment) {
                val fragmentId = fragmentId(f)
                activeFragments[activityId]?.removeAll { it.id == fragmentId }
            }
        }
        manager.registerFragmentLifecycleCallbacks(callbacks, true)
        fragmentCallbacks[activityId] = WeakReference(manager) to callbacks
    }

    private fun unregisterFragmentCallbacks(activityId: String) {
        val (manager, callbacks) = fragmentCallbacks.remove(activityId) ?: return
        manager.get()?.unregisterFragmentLifecycleCallbacks(callbacks)
    }

    private fun trackActivity(activity: Activity, state: String) {
        val id = activityId(activity)
        activeActivities[id] = ActivityEntry(WeakReference(activity), state, id)
    }

    private fun trackFragment(fragment: Fragment, state: String, activityId: String) {
        val id = fragmentId(fragment)
        val list = activeFragments.getOrPut(activityId) { CopyOnWriteArrayList() }
        val entry = FragmentEntry(WeakReference(fragment), state, id)
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) list[index] = entry else list.add(entry)
    }

    private fun activityId(activity: Activity) = "a${System.identityHashCode(activity)}"
    private fun fragmentId(fragment: Fragment) = "f${System.identityHashCode(fragment)}"

    // ==================== Tree ====================

    fun buildTree(): StateTree {
        val newRoots = HashMap<String, Any>()
        val app = application
        val prefixes = scanner.appPrefixes()

        val appNode = app?.let {
            newRoots["app"] = WeakReference<Any>(it)
            ComponentNode(
                id = "app",
                name = it.javaClass.simpleName,
                type = "Application",
                className = it.javaClass.name,
                fields = ObjectInspector.inspectRoot(it, "app", RootKind.COMPONENT)
            )
        }

        val singletons = app?.let { application ->
            runCatching { scanner.scan(application) }
                .onFailure { Log.w(TAG, "Singleton scan failed: ${it.message}") }
                .getOrDefault(emptyList())
        }.orEmpty().map { singleton ->
            var token = "s" + Integer.toHexString(singleton.clazz.name.hashCode())
            while (newRoots.containsKey(token)) token += "x"
            newRoots[token] = singleton.instance ?: singleton.clazz
            ComponentNode(
                id = token,
                name = singleton.clazz.simpleName.replace('$', '.'),
                type = if (singleton.instance != null) "object" else "static",
                className = singleton.clazz.name,
                subtitle = singleton.clazz.`package`?.name,
                lazy = true,
                lazyFieldCount = singleton.fieldCount
            )
        }

        val components = activeActivities.values.mapNotNull { entry ->
            val activity = entry.activityRef.get() ?: return@mapNotNull null
            buildActivityNode(activity, entry, newRoots, scanner.appPrefixes().ifEmpty { prefixes })
        }

        roots = newRoots
        return StateTree(
            application = appNode,
            singletons = singletons,
            singletonNote = "Only classes your app has already used are shown — Lens never loads classes itself. Constants are hidden.",
            components = components
        )
    }

    private fun buildActivityNode(
        activity: Activity,
        entry: ActivityEntry,
        newRoots: MutableMap<String, Any>,
        appPrefixes: List<String>
    ): ComponentNode {
        newRoots[entry.id] = WeakReference<Any>(activity)

        val compose = runCatching { composeStates.collect(activity, appPrefixes) }
            .onFailure { Log.v(TAG, "Compose state unavailable: ${it.message}") }
            .getOrNull()

        val fragments = activeFragments[entry.id].orEmpty().mapNotNull { fragmentEntry ->
            val fragment = fragmentEntry.fragmentRef.get() ?: return@mapNotNull null
            newRoots[fragmentEntry.id] = WeakReference<Any>(fragment)
            ComponentNode(
                id = fragmentEntry.id,
                name = fragment.javaClass.simpleName,
                type = "Fragment",
                lifecycleState = fragmentEntry.lifecycleState,
                className = fragment.javaClass.name,
                subtitle = fragment.tag,
                fields = ObjectInspector.inspectRoot(fragment, fragmentEntry.id, RootKind.COMPONENT),
                intentExtras = bundleToMap(fragment.arguments),
                viewModels = extractViewModels(fragment, newRoots)
            )
        }

        val navControllers = IdentityHashMap<NavController, Boolean>()
        compose?.navControllers?.forEach { navControllers[it] = true }
        activeFragments[entry.id].orEmpty().forEach { fragmentEntry ->
            fragmentEntry.fragmentRef.get()?.let(::fragmentNavController)?.let { navControllers[it] = true }
        }
        val navEntries = navControllers.keys.flatMap { navEntries(it, newRoots) }

        val composables = compose?.composables.orEmpty().mapIndexed { index, composable ->
            val id = "k" + Integer.toHexString("${composable.name}|${composable.file}|${composable.line}|$index".hashCode())
            ComponentNode(
                id = id,
                name = composable.name,
                type = "Composable",
                subtitle = listOfNotNull(composable.file, composable.callSite?.let { "called at $it" })
                    .joinToString(" · ").ifBlank { null },
                fields = composable.states.mapNotNull { state ->
                    val token = "c${System.identityHashCode(state.value)}"
                    newRoots[token] = WeakReference(state.value)
                    ObjectInspector.nodeFor(state.label, state.value, null, token, 0, 2)
                }
            )
        }

        val note = compose?.takeIf { it.rootsWithoutData > 0 }?.let {
            "Composable state is captured for screens opened after Lens started. Reopen this screen to see it."
        }

        return ComponentNode(
            id = entry.id,
            name = activity.javaClass.simpleName,
            type = "Activity",
            lifecycleState = entry.lifecycleState,
            className = activity.javaClass.name,
            note = note,
            fields = ObjectInspector.inspectRoot(activity, entry.id, RootKind.COMPONENT),
            intentExtras = extractIntentExtras(activity),
            viewModels = extractViewModels(activity, newRoots),
            navEntries = navEntries,
            composables = composables,
            childFragments = fragments
        )
    }

    // ==================== Navigation ====================

    private fun navEntries(controller: NavController, newRoots: MutableMap<String, Any>): List<ComponentNode> {
        val entries = backStack(controller)
        val current = runCatching { controller.currentBackStackEntry }.getOrNull()
        return entries.mapNotNull { entry ->
            val destination = entry.destination
            val isGraph = destination is NavGraph
            val viewModels = runCatching { extractViewModels(entry, newRoots) }.getOrDefault(emptyList())
            if (isGraph && viewModels.isEmpty()) return@mapNotNull null
            val name = destination.route ?: destination.label?.toString()
                ?: "${destination.javaClass.simpleName} #${Integer.toHexString(destination.id)}"
            ComponentNode(
                id = "n${System.identityHashCode(entry)}",
                name = name,
                type = if (isGraph) "Nav graph" else "Destination",
                lifecycleState = runCatching { entry.lifecycle.currentState.name }.getOrDefault(""),
                className = destination.javaClass.name,
                subtitle = if (entry === current) "current screen" else null,
                intentExtras = bundleToMap(entry.arguments).filterKeys { !it.startsWith(NAV_ARG_PREFIX) },
                viewModels = viewModels
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun backStack(controller: NavController): List<NavBackStackEntry> {
        runCatching {
            val flow = controller.javaClass.getMethod("getCurrentBackStack").invoke(controller)
            val list = flow?.javaClass?.getMethod("getValue")?.invoke(flow) as? List<NavBackStackEntry>
            if (!list.isNullOrEmpty()) return list
        }
        runCatching {
            var clazz: Class<*>? = controller.javaClass
            while (clazz != null) {
                val field = clazz.declaredFields.firstOrNull { it.name == "backQueue" }
                if (field != null) {
                    field.isAccessible = true
                    return (field.get(controller) as? Collection<NavBackStackEntry>)?.toList().orEmpty()
                }
                clazz = clazz.superclass
            }
        }
        return listOfNotNull(runCatching { controller.currentBackStackEntry }.getOrNull())
    }

    private fun fragmentNavController(fragment: Fragment): NavController? =
        if (!fragment.javaClass.name.contains("NavHostFragment")) null
        else runCatching { fragment.javaClass.getMethod("getNavController").invoke(fragment) as? NavController }.getOrNull()

    // ==================== ViewModels ====================

    private fun extractViewModels(owner: Any, newRoots: MutableMap<String, Any>): List<ViewModelNode> {
        val store = (owner as? ViewModelStoreOwner)?.viewModelStore ?: return emptyList()
        val variableNames = resolveViewModelVariableNames(owner)
        return viewModelsIn(store).mapNotNull { viewModel ->
            val className = viewModel.javaClass.name
            if (isFrameworkViewModel(className)) return@mapNotNull null
            val token = "v${System.identityHashCode(viewModel)}"
            newRoots[token] = WeakReference<Any>(viewModel)
            val names = variableNames[System.identityHashCode(viewModel)]
            ViewModelNode(
                id = token,
                name = if (names.isNullOrEmpty()) viewModel.javaClass.simpleName
                else names.joinToString(", ") + "  (${viewModel.javaClass.simpleName})",
                className = className,
                fields = ObjectInspector.inspectRoot(viewModel, token, RootKind.VIEWMODEL)
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun viewModelsIn(store: ViewModelStore): List<ViewModel> {
        for (name in listOf("map", "mMap")) {
            val map = runCatching {
                ViewModelStore::class.java.getDeclaredField(name).apply { isAccessible = true }.get(store) as? Map<String, ViewModel>
            }.getOrNull()
            if (map != null) return map.values.toList()
        }
        return runCatching {
            val keys = store.javaClass.getMethod("keys").invoke(store) as Set<String>
            val get = store.javaClass.getMethod("get", String::class.java)
            keys.mapNotNull { get.invoke(store, it) as? ViewModel }
        }.getOrDefault(emptyList())
    }

    /** `val vm: MyVm by viewModels()` → "vm". */
    private fun resolveViewModelVariableNames(owner: Any): Map<Int, List<String>> {
        val result = mutableMapOf<Int, MutableList<String>>()
        ObjectInspector.userClassChain(owner.javaClass).forEach { clazz ->
            clazz.declaredFields.filter { it.name.endsWith("\$delegate") }.forEach { field ->
                runCatching {
                    field.isAccessible = true
                    val lazy = field.get(owner) as? Lazy<*> ?: return@runCatching
                    if (!lazy.isInitialized()) return@runCatching
                    val value = lazy.value as? ViewModel ?: return@runCatching
                    result.getOrPut(System.identityHashCode(value)) { mutableListOf() }
                        .add(field.name.removeSuffix("\$delegate"))
                }
            }
        }
        return result
    }

    private fun isFrameworkViewModel(className: String): Boolean = listOf(
        "androidx.lifecycle.SavedStateHandlesVM",
        "androidx.fragment.app.FragmentManagerViewModel",
        "androidx.lifecycle.LegacySavedStateHandleController",
        "androidx.navigation.",
        "androidx.hilt.navigation.",
        "dagger.hilt.android.internal."
    ).any(className::startsWith)

    // ==================== Lookups ====================

    /** Resolves a root token to its live object (or Class for static-only holders). */
    fun resolveRoot(token: String): Any? = when (val value = roots[token]) {
        is WeakReference<*> -> value.get()
        else -> value
    }

    fun getInstanceByClassName(className: String): Any? =
        roots.keys.asSequence()
            .mapNotNull(::resolveRoot)
            .firstOrNull { it !is Class<*> && it.javaClass.name == className }

    fun getAllViewModelInstances(): Map<String, Any> =
        roots.filterKeys { it.startsWith("v") }
            .mapNotNull { (token, _) -> resolveRoot(token)?.let { token to it } }
            .toMap()

    // ==================== Bundles ====================

    private fun extractIntentExtras(activity: Activity): Map<String, String> {
        val extras = mutableMapOf<String, String>()
        runCatching {
            val intent = activity.intent ?: return extras
            intent.action?.let { extras["_action"] = it }
            intent.data?.let { extras["_data"] = it.toString() }
            intent.categories?.takeIf { it.isNotEmpty() }?.let { extras["_categories"] = it.joinToString(", ") }
            if (intent.flags != 0) extras["_flags"] = "0x${Integer.toHexString(intent.flags)}"
            extras.putAll(bundleToMap(intent.extras))
        }
        return extras
    }

    @Suppress("DEPRECATION")
    private fun bundleToMap(bundle: Bundle?): Map<String, String> {
        bundle ?: return emptyMap()
        return runCatching {
            bundle.keySet().associateWith { key ->
                when (val value = bundle.get(key)) {
                    null -> "null"
                    is String -> "\"$value\""
                    is Array<*> -> value.contentToString()
                    else -> value.toString()
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun cleanup() {
        activityCallbacks?.let { application?.unregisterActivityLifecycleCallbacks(it) }
        fragmentCallbacks.keys.toList().forEach(::unregisterFragmentCallbacks)
        activityCallbacks = null
        application = null
        isRegistered = false
        activeActivities.clear()
        activeFragments.clear()
        roots = emptyMap()
    }
}

