@file:OptIn(androidx.compose.ui.tooling.data.UiToolingDataApi::class)

package com.phonepe.appandroid.lens.feature.statewatcher.service

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.compose.runtime.State
import androidx.compose.ui.tooling.data.Group
import androidx.compose.ui.tooling.data.SourceLocation
import androidx.compose.ui.tooling.data.asTree
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModel
import androidx.navigation.NavController
import com.phonepe.appandroid.lens.feature.layoutinspector.service.ComposeInspectionTables
import com.phonepe.appandroid.lens.feature.layoutinspector.service.ComposeSystemGroups
import com.phonepe.appandroid.lens.feature.statewatcher.ComposeStateNameStore
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Reads `remember { … }`, `rememberSaveable`, `collectAsState`, `derivedStateOf` and
 * remembered state holders (LazyListState, ScrollState, …) from the Compose slot table and
 * groups them by the app composable that owns them. Also finds remembered NavControllers.
 */
internal class ComposeStateCollector(private val names: ComposeStateNameStore) {

    data class StateEntry(val label: String, val value: Any)

    data class ComposableState(
        val name: String,
        val file: String?,
        val line: Int?,
        val callSite: String? = null,
        val states: MutableList<StateEntry> = mutableListOf()
    )

    data class Snapshot(
        val composables: List<ComposableState>,
        val navControllers: List<NavController>,
        val composeRoots: Int,
        val rootsWithoutData: Int
    )

    private val REMEMBER_CALLS = setOf(
        "remember", "rememberSaveable", "collectAsState", "collectAsStateWithLifecycle",
        "produceState", "derivedStateOf", "mutableStateOf", "observeAsState", "subscribeAsState"
    )

    private val IGNORED_CLASS_PARTS = listOf(
        "RecomposeScope", "Composition", "Anchor", "SlotTable", "CompositionLocal",
        "Modifier", "Interaction", "Ripple", "Indication", "Painter"
    )

    /** Pre-tag compose hosts so later compositions record names and lines. */
    fun prepare(view: View?) = ComposeInspectionTables.preinstall(view)

    fun collect(activity: Activity, appPrefixes: List<String>): Snapshot = onMainThread {
        val decor = activity.window?.peekDecorView() ?: return@onMainThread Snapshot(emptyList(), emptyList(), 0, 0)
        ComposeInspectionTables.preinstall(decor)
        val roots = ComposeInspectionTables.composeRoots(decor)
        val composables = mutableListOf<ComposableState>()
        val navControllers = IdentityHashMap<NavController, Boolean>()
        val seen = IdentityHashMap<Any, Boolean>()
        var withoutData = 0
        for (root in roots) {
            val tables = ComposeInspectionTables.tables(root)
            if (tables.isEmpty()) {
                withoutData++
                continue
            }
            for (table in tables) {
                runCatching {
                    walk(table.asTree(), null, null, null, composables, navControllers, seen, appPrefixes)
                }
            }
        }
        Snapshot(
            composables = composables.filter { it.states.isNotEmpty() },
            navControllers = navControllers.keys.toList(),
            composeRoots = roots.size,
            rootsWithoutData = withoutData
        )
    }

    private fun walk(
        group: Group,
        owner: ComposableState?,
        callName: String?,
        callLocation: SourceLocation?,
        out: MutableList<ComposableState>,
        navControllers: IdentityHashMap<NavController, Boolean>,
        seen: IdentityHashMap<Any, Boolean>,
        appPrefixes: List<String>
    ) {
        val location = group.location
        val name = group.name
        val currentOwner = if (isAppComposable(group)) {
            val definition = group.children.firstNotNullOfOrNull { it.location }
            ComposableState(
                name = name!!,
                file = definition?.sourceFile,
                line = null,
                callSite = location?.let { loc ->
                    listOfNotNull(loc.sourceFile, loc.lineNumber.takeIf { it > 0 }?.toString()).joinToString(":")
                }
            ).also(out::add)
        } else owner
        val isRememberCall = name != null && name in REMEMBER_CALLS
        val currentCall = if (isRememberCall) name else callName
        val currentCallLocation = if (isRememberCall) location else callLocation

        for (value in group.data) {
            if (value == null) continue
            if (value is NavController) {
                navControllers[value] = true
                continue
            }
            if (currentOwner == null || currentCall == null || seen.containsKey(value)) continue
            val variableName = names.nameOf(value)
            // Only state created by app code (skips Material/Foundation internals). A value that
            // an app composable stored in a named local is app state even when it was remembered
            // inside a library helper such as collectAsState().
            if (variableName == null && (currentCallLocation == null || !isAppLocation(currentCallLocation))) continue
            if (!isState(value, appPrefixes)) continue
            seen[value] = true
            val line = currentCallLocation?.lineNumber?.takeIf { it > 0 }
            val label = buildString {
                if (variableName != null) {
                    append(variableName)
                    append(" · ").append(currentCall)
                } else {
                    append(currentCall)
                }
                if (line != null && currentCallLocation != null && isAppLocation(currentCallLocation)) {
                    append(" · ")
                    if (currentCallLocation.sourceFile != currentOwner.file) append(currentCallLocation.sourceFile).append(':')
                    else append("line ")
                    append(line)
                }
            }
            currentOwner.states.add(StateEntry(label, value))
        }

        group.children.forEach {
            walk(it, currentOwner, currentCall, currentCallLocation, out, navControllers, seen, appPrefixes)
        }
    }

    /** A composable whose body lives in app code (its own calls are located in an app file). */
    private fun isAppComposable(group: Group): Boolean {
        val name = group.name
        if (name.isNullOrBlank() || name.firstOrNull()?.isUpperCase() != true) return false
        if (ComposeSystemGroups.contains(0, name)) return false
        val definition = group.children.firstNotNullOfOrNull { it.location } ?: return false
        return isAppLocation(definition)
    }

    private fun isAppLocation(location: SourceLocation): Boolean =
        location.sourceFile != null && !ComposeSystemGroups.contains(location.packageHash, null)

    private fun isState(value: Any, appPrefixes: List<String>): Boolean {
        if (value is Function<*> || value is Context || value is View || value is ViewModel || value is Fragment) return false
        val className = value.javaClass.name
        if (IGNORED_CLASS_PARTS.any(className::contains)) return false
        if (value is State<*>) return true
        val simple = value.javaClass.simpleName
        if (simple.endsWith("State") && !className.startsWith("androidx.compose.runtime.")) return true
        // App-defined holders created with remember { MyHolder() }
        return appPrefixes.any(className::startsWith) && !value.javaClass.isEnum
    }

    private fun stateKind(value: Any): String =
        if (value is State<*>) "state" else value.javaClass.simpleName

    private fun <T> onMainThread(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var result: Result<T>? = null
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            result = runCatching(block)
            latch.countDown()
        }
        if (!latch.await(3, TimeUnit.SECONDS)) error("Timed out reading Compose state")
        return result!!.getOrThrow()
    }
}

