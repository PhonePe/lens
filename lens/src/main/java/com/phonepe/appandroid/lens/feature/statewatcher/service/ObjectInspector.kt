package com.phonepe.appandroid.lens.feature.statewatcher.service

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.statewatcher.model.FieldNode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * Builds [FieldNode] trees from live objects using reflection.
 *
 * Shows instance fields, fields inherited from app base classes, static/companion fields,
 * StateFlow / SharedFlow / LiveData / Compose State values, SavedStateHandle entries,
 * collections, maps, arrays and nested objects. Deeper levels are loaded lazily through
 * [inspectValueChildren].
 */
internal object ObjectInspector {

    private const val TAG = "🧠 ObjectInspector"
    private const val MAX_ITEMS = 50
    private const val PREVIEW_LENGTH = 200

    enum class RootKind { COMPONENT, VIEWMODEL, SINGLETON, OTHER }

    private val FRAMEWORK_PREFIXES = listOf(
        "android.", "androidx.", "java.", "javax.", "kotlin.", "kotlinx.",
        "com.google.android.", "dalvik.", "sun.", "libcore."
    )

    /** Types shown as a one-line leaf; walking into them is noisy or unsafe. */
    private val OPAQUE_TYPES = listOf(
        "android.content.Context",
        "android.view.View",
        "android.graphics.Bitmap",
        "kotlinx.coroutines.CoroutineScope",
        "kotlinx.coroutines.Job",
        "androidx.lifecycle.ViewModelStore",
        "androidx.lifecycle.Lifecycle",
        "androidx.navigation.NavController",
        "java.lang.Thread",
        "java.lang.ClassLoader"
    )

    private val SKIP_FIELD_NAMES = setOf(
        "serialVersionUID", "\$\$delegatedProperties", "Companion", "INSTANCE",
        "\$stable", "\$jacocoData", "CREATOR",
        "mCleared", "mBagOfTags", "mCloseables"
    )

    // ==================== Roots ====================

    /**
     * Inspects a root object (Activity, Fragment, Application, ViewModel or singleton).
     * [root] may be a [Class] for static-only holders. Static fields get "<token>.static.<name>" paths.
     */
    fun inspectRoot(root: Any, token: String, kind: RootKind, maxDepth: Int = 2): List<FieldNode> {
        val instance = if (root is Class<*>) null else root
        val clazz = root as? Class<*> ?: root.javaClass
        val nodes = mutableListOf<FieldNode>()
        val chain = userClassChain(clazz)
        val instanceFields = chain.flatMap { c -> c.declaredFields.filter { !Modifier.isStatic(it.modifiers) } }
        val mutableNames = instanceFields.map { it.name }.filter { it.startsWith("_") }.map { it.removePrefix("_") }.toSet()

        if (instance != null) {
            for (field in instanceFields) {
                if (shouldSkipField(field)) continue
                if (!field.name.startsWith("_") && field.name in mutableNames) continue
                runCatching {
                    field.isAccessible = true
                    val value = field.get(instance)
                    if (kind == RootKind.COMPONENT && value is ViewModel) return@runCatching
                    instanceNode(field, value, "$token.${field.name}", kind, maxDepth)?.let(nodes::add)
                }.onFailure { Log.v(TAG, "Skipping ${field.name}: ${it.message}") }
            }
        }

        for (c in chain) {
            for (field in c.declaredFields) {
                if (!isInterestingStatic(field)) continue
                try {
                    field.isAccessible = true
                    val value = field.get(null)
                    nodeFor(field.name, value, field.type, "$token.static.${field.name}", 0, maxDepth)
                        ?.copy(isStatic = true)
                        ?.let(nodes::add)
                } catch (t: Throwable) {
                    Log.v(TAG, "Skipping static ${field.name}: ${t.message}")
                }
            }
        }
        return nodes
    }

    /** Counts what [inspectRoot] would show, without reading values (used for lazy headers). */
    fun countRootFields(clazz: Class<*>, hasInstance: Boolean): Int =
        userClassChain(clazz).sumOf { c ->
            c.declaredFields.count { f ->
                if (Modifier.isStatic(f.modifiers)) isInterestingStatic(f) else hasInstance && !shouldSkipField(f)
            }
        }

    /** Children of an arbitrary value (used for lazy expansion and nested values). */
    fun inspectValueChildren(value: Any?, path: String, depth: Int = 0, maxDepth: Int = 2): List<FieldNode> {
        if (value == null) return emptyList()
        return when {
            value is SavedStateHandle -> value.keys().sorted().mapNotNull { key ->
                nodeFor(key, runCatching { value.get<Any?>(key) }.getOrNull(), null, "$path[$key]", depth, maxDepth)
            }
            value is Map<*, *> -> value.entries.take(MAX_ITEMS).mapNotNull { (key, item) ->
                val keyText = key?.toString() ?: "null"
                nodeFor(keyText, item, null, "$path[$keyText]", depth, maxDepth)
            }
            value is Collection<*> -> value.take(MAX_ITEMS).mapIndexedNotNull { index, item ->
                nodeFor("[$index]", item, null, "$path[$index]", depth, maxDepth)
            }
            value.javaClass.isArray -> (0 until minOf(java.lang.reflect.Array.getLength(value), MAX_ITEMS)).mapNotNull { index ->
                nodeFor("[$index]", java.lang.reflect.Array.get(value, index), value.javaClass.componentType, "$path[$index]", depth, maxDepth)
            }
            isOpaque(value.javaClass) || isPrimitiveLike(value) -> emptyList()
            else -> objectFields(value, path, depth, maxDepth)
        }
    }

    // ==================== Node building ====================

    private fun instanceNode(field: Field, value: Any?, path: String, kind: RootKind, maxDepth: Int): FieldNode? {
        // `val x by lazy { }` / `var x by mutableStateOf()` → show as "x"
        if (field.name.endsWith("\$delegate")) {
            val name = field.name.removeSuffix("\$delegate")
            if (value is Lazy<*>) {
                if (!value.isInitialized()) {
                    return leaf(name, "Lazy", "not initialized", path, editable = false)
                }
                val actual = value.value
                if (kind == RootKind.COMPONENT && actual is ViewModel) return null
                return nodeFor(name, actual, null, path, 0, maxDepth)
            }
            return nodeFor(name, value, field.type, path, 0, maxDepth)
        }
        return nodeFor(field.name, value, field.type, path, 0, maxDepth)
    }

    /** Builds a node for [value]. [declaredType] is the field type when known. */
    fun nodeFor(name: String, value: Any?, declaredType: Class<*>?, path: String, depth: Int, maxDepth: Int): FieldNode? {
        val typeName = declaredType?.let(::simpleTypeName) ?: value?.javaClass?.let(::simpleTypeName) ?: "Any"

        if (value == null) {
            val editable = declaredType == null || isEditableType(declaredType)
            return leaf(name, "$typeName?", "null", path, editable)
        }
        if (value is Lazy<*>) {
            return if (value.isInitialized()) nodeFor(name, value.value, null, path, depth, maxDepth)
            else leaf(name, "Lazy", "not initialized", path, editable = false)
        }
        if (value is StateFlow<*>) {
            val label = if (value is MutableStateFlow<*>) "MutableStateFlow" else "StateFlow"
            return reactiveNode(name, label, value.value, value is MutableStateFlow<*>, path, depth, maxDepth)
        }
        if (value is SharedFlow<*>) return sharedFlowNode(name, value, path)
        if (isLiveData(value)) {
            val label = if (isMutableLiveData(value)) "MutableLiveData" else "LiveData"
            return reactiveNode(name, label, liveDataValue(value), isMutableLiveData(value), path, depth, maxDepth)
        }
        if (value is State<*>) {
            val label = if (value is MutableState<*>) "MutableState" else "State"
            return reactiveNode(name, label, runCatching { value.value }.getOrNull(), value is MutableState<*>, path, depth, maxDepth)
        }
        if (isPrimitiveLike(value)) {
            return leaf(name, primitiveTypeName(value, typeName), value.toString(), path, editable = true)
        }
        if (value is Enum<*>) return leaf(name, typeName, value.name, path, editable = true)
        if (value is SavedStateHandle) {
            val keys = value.keys()
            return container(name, "SavedStateHandle", "{${keys.size} keys}", path, keys.isNotEmpty(), value, depth, maxDepth)
        }
        if (value is Map<*, *>) {
            return container(name, "$typeName(size=${value.size})", "{${value.size} entries}", path, value.isNotEmpty(), value, depth, maxDepth)
        }
        if (value is Collection<*>) {
            return container(name, "$typeName(size=${value.size})", "[${value.size} items]", path, value.isNotEmpty(), value, depth, maxDepth)
        }
        if (value.javaClass.isArray) {
            val size = java.lang.reflect.Array.getLength(value)
            return container(name, "${simpleTypeName(value.javaClass.componentType ?: Any::class.java)}[$size]", "Array(size=$size)", path, size > 0, value, depth, maxDepth)
        }
        if (isOpaque(value.javaClass)) {
            return leaf(name, typeName, value.javaClass.simpleName.ifBlank { value.javaClass.name }, path, editable = false)
        }
        return container(name, typeName, preview(value), path, true, value, depth, maxDepth)
    }

    private fun reactiveNode(
        name: String,
        label: String,
        inner: Any?,
        mutable: Boolean,
        path: String,
        depth: Int,
        maxDepth: Int
    ): FieldNode {
        val valuePath = "$path.value"
        val innerType = inner?.javaClass?.let(::simpleTypeName) ?: "null"
        val simple = inner == null || isPrimitiveLike(inner) || inner is Enum<*>
        val display = when {
            inner == null -> "null"
            inner is Enum<*> -> inner.name
            isPrimitiveLike(inner) -> inner.toString()
            else -> preview(inner)
        }
        val children = if (!simple && depth < maxDepth - 1) inspectValueChildren(inner, valuePath, depth + 1, maxDepth) else emptyList()
        return FieldNode(
            id = valuePath,
            name = name,
            type = "$label<$innerType>",
            value = display,
            isEditable = mutable && simple && inner != null,
            isPrimitive = simple,
            isExpandable = !simple,
            fieldPath = valuePath,
            children = children
        )
    }

    private fun sharedFlowNode(name: String, flow: SharedFlow<*>, path: String): FieldNode {
        val replay = runCatching { flow.replayCache }.getOrDefault(emptyList())
        val subscribers = (flow as? MutableSharedFlow<*>)?.let { runCatching { it.subscriptionCount.value }.getOrNull() }
        val display = buildString {
            append(if (replay.isEmpty()) "no replayed value" else "last = ${replay.last()?.let(::preview) ?: "null"}")
            subscribers?.let { append(" · $it subscriber${if (it == 1) "" else "s"}") }
        }
        return leaf(name, if (flow is MutableSharedFlow<*>) "MutableSharedFlow" else "SharedFlow", display, path, editable = false)
    }

    private fun container(
        name: String,
        type: String,
        display: String,
        path: String,
        expandable: Boolean,
        value: Any,
        depth: Int,
        maxDepth: Int
    ): FieldNode {
        val children = if (expandable && depth < maxDepth - 1) inspectValueChildren(value, path, depth + 1, maxDepth) else emptyList()
        return FieldNode(
            id = path,
            name = name,
            type = type,
            value = display,
            isEditable = false,
            isPrimitive = false,
            isExpandable = expandable,
            fieldPath = path,
            children = children
        )
    }

    private fun leaf(name: String, type: String, value: String, path: String, editable: Boolean) = FieldNode(
        id = path,
        name = name,
        type = type,
        value = value,
        isEditable = editable,
        isPrimitive = true,
        isExpandable = false,
        fieldPath = path
    )

    private fun objectFields(obj: Any, path: String, depth: Int, maxDepth: Int): List<FieldNode> {
        val fields = getAllFields(obj.javaClass).filterNot(::shouldSkipField)
        val mutableNames = fields.map { it.name }.filter { it.startsWith("_") }.map { it.removePrefix("_") }.toSet()
        return fields.mapNotNull { field ->
            if (!field.name.startsWith("_") && field.name in mutableNames) return@mapNotNull null
            runCatching {
                field.isAccessible = true
                val value = field.get(obj)
                if (field.name.endsWith("\$delegate")) {
                    instanceNode(field, value, "$path.${field.name}", RootKind.OTHER, maxDepth)
                } else {
                    nodeFor(field.name, value, field.type, "$path.${field.name}", depth, maxDepth)
                }
            }.getOrNull()
        }
    }

    // ==================== Helpers ====================

    /** The class itself plus app superclasses (stops at framework classes, skips Hilt_ wrappers). */
    fun userClassChain(clazz: Class<*>): List<Class<*>> {
        val chain = mutableListOf<Class<*>>()
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java && !isFrameworkClass(current.name)) {
            if (!current.simpleName.startsWith("Hilt_")) chain.add(current)
            current = current.superclass
        }
        if (chain.isEmpty() && !isFrameworkClass(clazz.name)) chain.add(clazz)
        return chain
    }

    fun isFrameworkClass(name: String): Boolean = FRAMEWORK_PREFIXES.any(name::startsWith)

    /** Static fields worth showing: skips compile-time constants, synthetic and compiler fields. */
    fun isInterestingStatic(field: Field): Boolean {
        val modifiers = field.modifiers
        if (!Modifier.isStatic(modifiers) || field.isSynthetic) return false
        if (field.name.startsWith("$") || field.name in SKIP_FIELD_NAMES) return false
        val type = field.type
        if (Modifier.isFinal(modifiers) && (type.isPrimitive || type == String::class.java)) return false
        return true
    }

    private fun getAllFields(clazz: Class<*>): List<Field> {
        val fields = mutableListOf<Field>()
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            if (current.name.startsWith("androidx.lifecycle.ViewModel") ||
                current.name.startsWith("androidx.lifecycle.AndroidViewModel")
            ) break
            fields.addAll(current.declaredFields.filter { !Modifier.isStatic(it.modifiers) })
            current = current.superclass
        }
        return fields
    }

    private fun shouldSkipField(field: Field): Boolean =
        Modifier.isStatic(field.modifiers) ||
            field.isSynthetic ||
            field.name in SKIP_FIELD_NAMES ||
            field.name.startsWith("$")

    private fun isOpaque(clazz: Class<*>): Boolean {
        var current: Class<*>? = clazz
        while (current != null) {
            if (OPAQUE_TYPES.any { current!!.name == it }) return true
            if (current.interfaces.any { iface -> OPAQUE_TYPES.any { iface.name == it } }) return true
            current = current.superclass
        }
        return false
    }

    fun isPrimitiveLike(value: Any): Boolean =
        value is String || value is Number || value is Boolean || value is Char

    private fun isEditableType(type: Class<*>): Boolean =
        type.isPrimitive || type == String::class.java || type.isEnum ||
            Number::class.java.isAssignableFrom(type) || type == java.lang.Boolean::class.java ||
            type == java.lang.Character::class.java

    private fun primitiveTypeName(value: Any, fallback: String): String = when (value) {
        is String -> "String"
        is Int -> "Int"
        is Long -> "Long"
        is Float -> "Float"
        is Double -> "Double"
        is Boolean -> "Boolean"
        is Short -> "Short"
        is Byte -> "Byte"
        is Char -> "Char"
        else -> fallback
    }

    private fun simpleTypeName(clazz: Class<*>): String = when (clazz.name) {
        "java.lang.String" -> "String"
        "java.lang.Integer", "int" -> "Int"
        "java.lang.Long", "long" -> "Long"
        "java.lang.Boolean", "boolean" -> "Boolean"
        "java.lang.Float", "float" -> "Float"
        "java.lang.Double", "double" -> "Double"
        "java.lang.Short", "short" -> "Short"
        "java.lang.Byte", "byte" -> "Byte"
        "java.lang.Character", "char" -> "Char"
        else -> clazz.simpleName.ifBlank { clazz.name.substringAfterLast('.') }
    }

    /** data classes print nicely (`UiState(loading=false, items=[…])`); others show their type. */
    private fun preview(value: Any): String {
        if (isPrimitiveLike(value)) return value.toString()
        val isDataClass = runCatching { value.javaClass.getMethod("component1") }.isSuccess &&
            runCatching { value.javaClass.declaredMethods.any { it.name == "copy" } }.getOrDefault(false)
        if (isDataClass || value.javaClass.isEnum) {
            val text = runCatching { value.toString() }.getOrDefault(value.javaClass.simpleName)
            return if (text.length > PREVIEW_LENGTH) text.take(PREVIEW_LENGTH) + "…" else text
        }
        return value.javaClass.simpleName.ifBlank { value.javaClass.name.substringAfterLast('.') }
    }

    fun isLiveData(obj: Any): Boolean = hasSuperclass(obj, "androidx.lifecycle.LiveData")

    fun isMutableLiveData(obj: Any): Boolean = hasSuperclass(obj, "androidx.lifecycle.MutableLiveData")

    fun liveDataValue(obj: Any): Any? =
        runCatching { obj.javaClass.getMethod("getValue").invoke(obj) }.getOrNull()

    /** True when ".value" on this object means "the wrapped state value". */
    fun isReactive(obj: Any?): Boolean =
        obj is StateFlow<*> || obj is State<*> || (obj != null && isLiveData(obj))

    fun unwrapReactive(obj: Any?): Any? = when {
        obj is StateFlow<*> -> obj.value
        obj is State<*> -> obj.value
        obj != null && isLiveData(obj) -> liveDataValue(obj)
        else -> obj
    }

    private fun hasSuperclass(obj: Any, name: String): Boolean {
        var clazz: Class<*>? = obj.javaClass
        while (clazz != null) {
            if (clazz.name == name) return true
            clazz = clazz.superclass
        }
        return false
    }
}


