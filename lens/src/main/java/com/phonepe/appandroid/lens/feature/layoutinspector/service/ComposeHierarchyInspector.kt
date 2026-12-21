@file:OptIn(androidx.compose.ui.tooling.data.UiToolingDataApi::class)

package com.phonepe.appandroid.lens.feature.layoutinspector.service

import android.content.Context
import android.view.View
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.data.Group
import androidx.compose.ui.tooling.data.asTree
import com.phonepe.appandroid.lens.feature.layoutinspector.ComposeLiveValues
import com.phonepe.appandroid.lens.feature.layoutinspector.model.ComposeInspectionResult
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorBounds
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorNode
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorParameter
import com.phonepe.appandroid.lens.feature.layoutinspector.model.LayoutInspectorSource

internal class ComposeHierarchyInspector(private val values: ComposeLiveValues) {
    private val invocationCursors = mutableMapOf<String, Int>()

    fun inspect(context: Context, composeViews: List<View>): ComposeInspectionResult {
        if (composeViews.isEmpty()) return ComposeInspectionResult(emptyMap(), "No Compose roots found")

        val taggedViews = composeViews.count { installInspectionStore(it) }
        if (taggedViews > 0) triggerRecomposition(context)

        invocationCursors.clear()
        val nodes = composeViews.associate { view ->
            System.identityHashCode(view) to readView(view)
        }
        val populated = nodes.values.count { it.isNotEmpty() }
        val status = when {
            taggedViews > 0 -> "Compose tooling initializing"
            populated == composeViews.size -> "Compose tooling active"
            populated > 0 -> "Compose tooling active for $populated of ${composeViews.size} roots"
            else -> "Compose roots found, but tooling data is not available"
        }
        return ComposeInspectionResult(nodes, status)
    }

    /** Returns true when a recomposition is needed to populate the store. */
    private fun installInspectionStore(view: View): Boolean {
        enableModifierInspection()
        return ComposeInspectionTables.ensureStore(view)
    }
    private fun enableModifierInspection() {
        runCatching {
            val holder = Class.forName("androidx.compose.ui.platform.InspectableValueKt")
            holder.getDeclaredField("isDebugInspectorInfoEnabled").apply { isAccessible = true }.setBoolean(null, true)
        }
    }

    private fun triggerRecomposition(context: Context) {
        runCatching {
            val hotReloader = Class.forName("androidx.compose.runtime.HotReloader")
            val companion = hotReloader.getField("Companion").get(null)
            val method = companion.javaClass.declaredMethods.first {
                it.name.startsWith("simulateHotReload") && it.parameterCount == 1
            }
            method.isAccessible = true
            method.invoke(companion, context.applicationContext)
        }
    }

    private fun readView(view: View): List<LayoutInspectorNode> {
        val tables = ComposeInspectionTables.tables(view)
        val roots = tables.flatMap { table ->
            runCatching { visibleNodes(table.asTree()) }.getOrDefault(emptyList())
        }
        return ComposeSubcompositionAttacher.attach(roots)
    }

    private fun visibleNodes(group: Group): List<LayoutInspectorNode> {
        val children = group.children.flatMap(::visibleNodes)
        if (group.name.isNullOrBlank()) return children
        return listOf(toNode(group, children))
    }

    private fun toNode(group: Group, children: List<LayoutInspectorNode>): LayoutInspectorNode {
        val location = group.location
        val box = group.box
        val functionName = group.name ?: ""
        val invocation = location?.sourceFile?.let { file ->
            val callsiteInvocations = values.callsiteInvocations(
                file,
                location.lineNumber,
                functionName
            )
            val modifierInvocations = values.modifierInvocations(file, location.lineNumber)
            val functionInvocations = values.invocations(file, functionName)
            val nearbyModifierInvocations = values.nearestModifierInvocations(file, location.lineNumber)
            val (invocations, cursorKey, consumeInvocation) = when {
                callsiteInvocations.isNotEmpty() ->
                    Triple(callsiteInvocations, "$file#${location.lineNumber}:$functionName", true)
                modifierInvocations.isNotEmpty() ->
                    Triple(modifierInvocations, "$file#${location.lineNumber}:Modifier", false)
                functionInvocations.isNotEmpty() ->
                    Triple(functionInvocations, "$file:$functionName", true)
                else -> Triple(nearbyModifierInvocations, "$file#${location.lineNumber}:ModifierNearby", false)
            }
            val cursor = if (consumeInvocation) invocationCursors[cursorKey] ?: 0 else 0
            if (consumeInvocation) invocationCursors[cursorKey] = cursor + 1
            invocations.getOrNull(cursor)
        }
        val runtimeParameters = invocation?.parameters.orEmpty()
        val toolingParameters = runCatching {
            group.parameters.map {
                LayoutInspectorParameter(
                    name = it.name ?: "parameter",
                    value = InspectorValueFormatter.format(it.value),
                    fromDefault = it.fromDefault,
                    stable = it.stable
                )
            }
        }.getOrDefault(emptyList())
        val parameters = toolingParameters.map { parameter ->
            val runtime = runtimeParameters.firstOrNull { it.name == parameter.name }
            if (runtime == null) parameter else parameter.copy(
                value = runtime.value,
                editType = runtime.type,
                edited = runtime.edited
            )
        } + runtimeParameters
            .filter { runtime -> toolingParameters.none { it.name == runtime.name } }
            .map { runtime ->
                LayoutInspectorParameter(
                    name = runtime.name,
                    value = runtime.value,
                    fromDefault = false,
                    stable = false,
                    editType = runtime.type,
                    edited = runtime.edited
                )
            }

        val modifiers = runCatching {
            group.modifierInfo.flatMap { info -> modifierElements(info.modifier) }.distinct()
        }.getOrDefault(emptyList())

        return LayoutInspectorNode(
            id = "c:${System.identityHashCode(group.identity ?: group)}",
            type = "compose",
            name = group.name ?: "Composable",
            className = "@Composable",
            bounds = LayoutInspectorBounds(box.left, box.top, box.right, box.bottom),
            system = location == null || ComposeSystemGroups.contains(location.packageHash, group.name),
            source = location?.let {
                LayoutInspectorSource(it.sourceFile ?: "Unknown source", it.lineNumber, it.offset)
            },
            composeEditKey = invocation?.key,
            properties = mapOf("inline" to group.isInline.toString()),
            parameters = parameters,
            modifiers = modifiers,
            children = children
        )
    }

    private fun modifierElements(modifier: Modifier): List<String> =
        modifier.foldIn(mutableListOf()) { result, element ->
            val name = element.javaClass.simpleName.ifBlank { element.javaClass.name.substringAfterLast('.') }
            val details = InspectorValueFormatter.format(element)
            result.apply { add(if (details == name) name else "$name: $details") }
        }
}

internal object ComposeSystemGroups {
    private val hashes = setOf(
        "androidx.activity.compose",
        "androidx.compose.animation",
        "androidx.compose.animation.core",
        "androidx.compose.foundation",
        "androidx.compose.foundation.gestures",
        "androidx.compose.foundation.interaction",
        "androidx.compose.foundation.layout",
        "androidx.compose.foundation.lazy",
        "androidx.compose.foundation.lazy.layout",
        "androidx.compose.foundation.lazy.list",
        "androidx.compose.foundation.selection",
        "androidx.compose.foundation.shape",
        "androidx.compose.foundation.text",
        "androidx.compose.material",
        "androidx.compose.material.icons",
        "androidx.compose.material.ripple",
        "androidx.compose.material3",
        "androidx.compose.material3.internal",
        "androidx.compose.material3.tokens",
        "androidx.compose.runtime",
        "androidx.compose.runtime.collection",
        "androidx.compose.runtime.internal",
        "androidx.compose.runtime.saveable",
        "androidx.compose.runtime.snapshots",
        "androidx.compose.ui",
        "androidx.compose.ui.draw",
        "androidx.compose.ui.focus",
        "androidx.compose.ui.geometry",
        "androidx.compose.ui.graphics",
        "androidx.compose.ui.graphics.drawscope",
        "androidx.compose.ui.input",
        "androidx.compose.ui.input.key",
        "androidx.compose.ui.input.pointer",
        "androidx.compose.ui.layout",
        "androidx.compose.ui.node",
        "androidx.compose.ui.platform",
        "androidx.compose.ui.semantics",
        "androidx.compose.ui.text",
        "androidx.compose.ui.text.font",
        "androidx.compose.ui.text.input",
        "androidx.compose.ui.text.style",
        "androidx.compose.ui.tooling",
        "androidx.compose.ui.tooling.data",
        "androidx.compose.ui.unit",
        "androidx.compose.ui.util",
        "androidx.compose.ui.viewinterop",
        "androidx.compose.ui.window",
        "androidx.lifecycle.compose",
        "androidx.lifecycle.viewmodel.compose",
        "androidx.navigation.compose"
    ).mapTo(mutableSetOf(), ::packageHash)

    private val names = setOf(
        "CompositionLocalProvider",
        "DisposableEffect",
        "LaunchedEffect",
        "MaterialTheme",
        "ProvideTextStyle",
        "RenderVector",
        "RenderVectorGroup",
        "buttonColors",
        "cardColors",
        "collectAsState",
        "collectAsStateWithLifecycle",
        "colorResource",
        "contentColorFor",
        "derivedStateOf",
        "key",
        "mutableStateOf",
        "remember",
        "rememberCoroutineScope",
        "rememberCompositionContext",
        "rememberLazyListState",
        "rememberSaveable",
        "rememberScrollState",
        "rememberUpdatedState",
        "rememberVectorPainter",
        "resources",
        "stringResource"
    )

    fun contains(packageHash: Int, name: String?): Boolean =
        packageHash < 0 || packageHash in hashes || name in names

    internal fun packageHash(packageName: String): Int =
        packageName.fold(0) { hash, character -> hash * 31 + character.code }.let {
            if (it == Int.MIN_VALUE) Int.MAX_VALUE else kotlin.math.abs(it)
        }
}

internal object ComposeSubcompositionAttacher {
    private val lazyContainers = setOf(
        "HorizontalPager",
        "LazyColumn",
        "LazyHorizontalGrid",
        "LazyRow",
        "LazyVerticalGrid",
        "VerticalPager"
    )

    fun attach(roots: List<LayoutInspectorNode>): List<LayoutInspectorNode> {
        if (roots.size < 2) return roots
        val containers = roots.flatMap(::collectContainers)
        if (containers.isEmpty()) return roots

        val additions = mutableMapOf<String, MutableList<LayoutInspectorNode>>()
        val attached = mutableSetOf<String>()
        roots.forEach { root ->
            val target = containers
                .asSequence()
                .filterNot { root.contains(it.id) }
                .filter { it.bounds.contains(root.bounds) }
                .minByOrNull { it.bounds.area }
            if (target != null && root.hasAppContent()) {
                additions.getOrPut(target.id, ::mutableListOf).add(root)
                attached += root.id
            }
        }

        return roots
            .filterNot { it.id in attached }
            .map { it.withSubcompositions(additions) }
    }

    private fun collectContainers(node: LayoutInspectorNode): List<LayoutInspectorNode> = buildList {
        if (node.name in lazyContainers && node.bounds.area > 0) add(node)
        node.children.forEach { addAll(collectContainers(it)) }
    }

    private fun LayoutInspectorNode.contains(nodeId: String): Boolean =
        id == nodeId || children.any { it.contains(nodeId) }

    private fun LayoutInspectorNode.hasAppContent(): Boolean =
        !system || children.any { it.hasAppContent() }

    private fun LayoutInspectorNode.withSubcompositions(
        additions: Map<String, List<LayoutInspectorNode>>
    ): LayoutInspectorNode {
        val attachedChildren = additions[id]
            .orEmpty()
            .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        return copy(children = children.map { it.withSubcompositions(additions) } + attachedChildren)
    }

    private fun LayoutInspectorBounds.contains(other: LayoutInspectorBounds): Boolean =
        other.area > 0 &&
            other.left >= left &&
            other.top >= top &&
            other.right <= right &&
            other.bottom <= bottom

    private val LayoutInspectorBounds.area: Long
        get() = width.toLong() * height.toLong()
}
