@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.phonepe.appandroid.lens.feature.statewatcher.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable

/**
 * JSON serialization limits that keep payloads small in large apps.
 */
internal object JsonLimits {
    const val MAX_FIELDS_PER_NODE = 100
    const val MAX_VIEWMODELS_PER_COMPONENT = 20
    const val MAX_CHILD_FRAGMENTS = 20
    const val MAX_CHILDREN_PER_FIELD = 50
    const val MAX_COMPONENTS_IN_TREE = 20
    const val MAX_SINGLETONS = 500
    const val MAX_STRING_LENGTH = 500
}

private fun String.truncate(): String =
    if (length > JsonLimits.MAX_STRING_LENGTH) {
        substring(0, JsonLimits.MAX_STRING_LENGTH) + "… (${length - JsonLimits.MAX_STRING_LENGTH} more chars)"
    } else this

/**
 * A node in the State Watcher tree: Application, Singleton, Activity, Fragment,
 * navigation destination or composable.
 *
 * Ids are dot-free tokens; field paths start with the owning token so the editor can resolve them.
 */
internal data class ComponentNode(
    val id: String,
    val name: String,
    val type: String,
    val lifecycleState: String = "",
    val className: String = "",
    val subtitle: String? = null,
    val note: String? = null,
    /** Fields are loaded on demand via /api/statewatcher/expand?path=<id>. */
    val lazy: Boolean = false,
    val lazyFieldCount: Int = 0,
    val fields: List<FieldNode> = emptyList(),
    val intentExtras: Map<String, String> = emptyMap(),
    val viewModels: List<ViewModelNode> = emptyList(),
    val navEntries: List<ComponentNode> = emptyList(),
    val composables: List<ComponentNode> = emptyList(),
    val childFragments: List<ComponentNode> = emptyList()
) {
    fun toResponse(): ComponentResponse = ComponentResponse(
        id, name, type, lifecycleState, className, lazy,
        fields.take(JsonLimits.MAX_FIELDS_PER_NODE).map(FieldNode::toResponse),
        if (lazy) lazyFieldCount else fields.size,
        intentExtras.mapValues { (_, value) -> value.truncate() },
        viewModels.take(JsonLimits.MAX_VIEWMODELS_PER_COMPONENT).map(ViewModelNode::toResponse), viewModels.size,
        navEntries.map(ComponentNode::toResponse), composables.map(ComponentNode::toResponse),
        childFragments.take(JsonLimits.MAX_CHILD_FRAGMENTS).map(ComponentNode::toResponse), childFragments.size,
        subtitle, note, fields.size > JsonLimits.MAX_FIELDS_PER_NODE
    )

    /** Fields shown inline for this node and everything below it (used by the stats bar). */
    fun totalFieldCount(): Int =
        (if (lazy) 0 else fields.size) +
            viewModels.sumOf { it.fields.size } +
            navEntries.sumOf { it.totalFieldCount() } +
            composables.sumOf { it.totalFieldCount() } +
            childFragments.sumOf { it.totalFieldCount() }

    fun totalViewModelCount(): Int =
        viewModels.size + navEntries.sumOf { it.totalViewModelCount() } + childFragments.sumOf { it.totalViewModelCount() }
}

internal data class ViewModelNode(
    val id: String,
    val name: String,
    val className: String,
    val fields: List<FieldNode> = emptyList()
) {
    fun toResponse() = ViewModelResponse(
        id, name, className, fields.take(JsonLimits.MAX_FIELDS_PER_NODE).map(FieldNode::toResponse), fields.size,
        fieldsTruncated = fields.size > JsonLimits.MAX_FIELDS_PER_NODE
    )
}

internal data class FieldNode(
    val id: String,
    val name: String,
    val type: String,
    val value: String?,
    val isEditable: Boolean,
    val isPrimitive: Boolean,
    val isExpandable: Boolean,
    /** Dot-separated path used for editing and lazy expansion, e.g. "v123.uiState.value.title". */
    val fieldPath: String,
    val children: List<FieldNode> = emptyList(),
    val isStatic: Boolean = false
) {
    fun toResponse(): FieldResponse = FieldResponse(
        id, name, type, value?.truncate(), isEditable, isPrimitive, isExpandable, fieldPath,
        children.take(JsonLimits.MAX_CHILDREN_PER_FIELD).map(FieldNode::toResponse), children.size,
        isStatic, children.size > JsonLimits.MAX_CHILDREN_PER_FIELD
    )
}

/** Whole State Watcher snapshot returned by /api/statewatcher/tree. */
internal data class StateTree(
    val application: ComponentNode?,
    val singletons: List<ComponentNode>,
    val singletonNote: String?,
    val components: List<ComponentNode>
) {
    fun toResponse(historyCount: Int): StateTreeResponse {
        val limited = components.take(JsonLimits.MAX_COMPONENTS_IN_TREE)
        return StateTreeResponse(
            System.currentTimeMillis(), application?.toResponse(),
            singletons.take(JsonLimits.MAX_SINGLETONS).map(ComponentNode::toResponse), singletons.size,
            limited.map(ComponentNode::toResponse), components.size, limited.size,
            StateTreeSummary(
                components.size, components.sumOf(::countFragments), components.sumOf(ComponentNode::totalViewModelCount),
                singletons.size, (application?.totalFieldCount() ?: 0) +
                    components.sumOf { it.totalFieldCount() } +
                    singletons.sumOf { it.lazyFieldCount },
                historyCount
            ),
            singletonNote = singletonNote, truncated = components.size > limited.size
        )
    }

    private fun countFragments(node: ComponentNode): Int =
        node.childFragments.size + node.childFragments.sumOf { countFragments(it) }
}

@Serializable
internal data class FieldResponse(
    val id: String,
    val name: String,
    val type: String,
    val value: String?,
    val isEditable: Boolean,
    val isPrimitive: Boolean,
    val isExpandable: Boolean,
    val fieldPath: String,
    val children: List<FieldResponse>,
    val childCount: Int,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val isStatic: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val childrenTruncated: Boolean = false
)

@Serializable
internal data class ViewModelResponse(
    val id: String,
    val name: String,
    val className: String,
    val fields: List<FieldResponse>,
    val fieldCount: Int,
    val type: String = "ViewModel",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fieldsTruncated: Boolean = false
)

@Serializable
internal data class ComponentResponse(
    val id: String,
    val name: String,
    val type: String,
    val lifecycleState: String,
    val className: String,
    val lazy: Boolean,
    val fields: List<FieldResponse>,
    val fieldCount: Int,
    val intentExtras: Map<String, String>,
    val viewModels: List<ViewModelResponse>,
    val viewModelCount: Int,
    val navEntries: List<ComponentResponse>,
    val composables: List<ComponentResponse>,
    val childFragments: List<ComponentResponse>,
    val childFragmentCount: Int,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val subtitle: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val note: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fieldsTruncated: Boolean = false
)

@Serializable
internal data class StateTreeResponse(
    val timestamp: Long,
    val application: ComponentResponse?,
    val singletons: List<ComponentResponse>,
    val singletonCount: Int,
    val components: List<ComponentResponse>,
    val totalComponents: Int,
    val returnedComponents: Int,
    val summary: StateTreeSummary,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val singletonNote: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val truncated: Boolean = false,
    val success: Boolean = true
)

@Serializable
internal data class StateTreeSummary(
    val activities: Int, val fragments: Int, val viewModels: Int, val singletons: Int, val fields: Int, val historyCount: Int
)

