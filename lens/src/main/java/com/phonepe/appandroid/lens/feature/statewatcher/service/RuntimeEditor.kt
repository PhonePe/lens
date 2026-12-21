package com.phonepe.appandroid.lens.feature.statewatcher.service

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.MutableState
import androidx.lifecycle.SavedStateHandle
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.lang.reflect.Field
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Resolves State Watcher field paths and edits live values.
 *
 * Path format: `<rootToken>[.static].field[.field|[index]|[key]|.value]...`
 *  - rootToken is issued by [ComponentTracker] (Application, Activity, Fragment, ViewModel,
 *    singleton, or a Compose state object)
 *  - `.value` on StateFlow / LiveData / Compose State means the wrapped value
 *  - `[i]` / `[key]` index into lists, arrays, maps and SavedStateHandle
 */
internal class RuntimeEditor(private val resolveRoot: (String) -> Any?) {

    private companion object {
        const val TAG = "🧠 RuntimeEditor"
    }

    enum class EditFailureKind {
        INVALID_REQUEST,
        NOT_FOUND,
        INTERNAL,
        TIMEOUT
    }

    @Serializable
    data class EditResult(
        val success: Boolean,
        val message: String,
        val newValue: String? = null,
        @Transient val failureKind: EditFailureKind? = null
    )

    private sealed class Target {
        /** [owner] is null for static fields. */
        data class FieldTarget(val owner: Any?, val field: Field) : Target()
        data class ReactiveTarget(val holder: Any) : Target()
        data class ElementTarget(val container: Any, val key: String) : Target()
    }

    private data class Segment(val name: String, val bracket: String?)

    fun editField(fieldPath: String, newValueStr: String): EditResult = try {
        Log.d(TAG, "Editing $fieldPath = '$newValueStr'")
        when (val target = resolveTarget(fieldPath)) {
            null -> EditResult(
                false,
                "This value is no longer available — refresh and try again",
                failureKind = EditFailureKind.NOT_FOUND
            )
            is Target.FieldTarget -> editDirectField(target.owner, target.field, newValueStr)
            is Target.ReactiveTarget -> editReactive(target.holder, newValueStr)
            is Target.ElementTarget -> editElement(target.container, target.key, newValueStr)
        }
    } catch (e: Exception) {
        Log.e(TAG, "Error editing field: ${e.message}", e)
        EditResult(false, "Error: ${e.message}", failureKind = EditFailureKind.INTERNAL)
    }

    /** Returns the live value at [path] (used for lazy expansion). */
    fun resolveValue(path: String): Any? {
        val segments = parse(path) ?: return null
        val root = resolveRoot(segments.first().name) ?: return null
        var current: Any? = if (root is Class<*>) null else root
        var staticOwner: Class<*>? = root as? Class<*>
        for (segment in segments.drop(1)) {
            if (segment.name == "static" && segment.bracket == null) continue
            val next = step(current, staticOwner, segment) ?: return null
            current = next
            staticOwner = null
        }
        return current ?: root
    }

    // ==================== Resolution ====================

    private fun parse(path: String): List<Segment>? {
        if (path.isBlank()) return null
        return splitPath(path).map { raw ->
            val open = raw.indexOf('[')
            if (open >= 0 && raw.endsWith("]")) Segment(raw.substring(0, open), raw.substring(open + 1, raw.length - 1))
            else Segment(raw, null)
        }
    }

    /** Splits on dots that are not inside [brackets] (map keys may contain dots). */
    private fun splitPath(path: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var depth = 0
        for (ch in path) {
            when {
                ch == '[' -> { depth++; current.append(ch) }
                ch == ']' -> { depth = maxOf(0, depth - 1); current.append(ch) }
                ch == '.' && depth == 0 -> { parts.add(current.toString()); current.clear() }
                else -> current.append(ch)
            }
        }
        parts.add(current.toString())
        return parts
    }

    private fun step(current: Any?, staticOwner: Class<*>?, segment: Segment): Any? {
        var value: Any? = current
        if (segment.name == "value" && ObjectInspector.isReactive(value)) {
            value = ObjectInspector.unwrapReactive(value)
        } else if (segment.name.isNotEmpty()) {
            val clazz = staticOwner ?: value?.javaClass ?: return null
            val field = findField(clazz, segment.name) ?: return null
            field.isAccessible = true
            value = unwrapLazy(field.get(if (staticOwner != null) null else value))
        }
        if (segment.bracket != null) value = element(value, segment.bracket)
        return value
    }

    private fun resolveTarget(path: String): Target? {
        val segments = parse(path)?.toMutableList() ?: return null
        val root = resolveRoot(segments.removeAt(0).name) ?: return null
        val remaining = segments.filterNot { it.name == "static" && it.bracket == null }
        if (remaining.isEmpty()) return null

        var current: Any? = if (root is Class<*>) null else root
        var staticOwner: Class<*>? = root as? Class<*>

        remaining.forEachIndexed { index, segment ->
            val isLast = index == remaining.lastIndex
            if (segment.name == "value" && ObjectInspector.isReactive(current)) {
                if (segment.bracket == null) {
                    if (isLast) return Target.ReactiveTarget(current!!)
                    current = ObjectInspector.unwrapReactive(current)
                    return@forEachIndexed
                }
                current = ObjectInspector.unwrapReactive(current)
            } else if (segment.name.isNotEmpty()) {
                val clazz = staticOwner ?: current?.javaClass ?: return null
                val field = findField(clazz, segment.name) ?: return null
                field.isAccessible = true
                val owner = if (staticOwner != null || java.lang.reflect.Modifier.isStatic(field.modifiers)) null else current
                if (isLast && segment.bracket == null) return Target.FieldTarget(owner, field)
                current = unwrapLazy(field.get(owner))
                staticOwner = null
            }
            if (segment.bracket != null) {
                val container = current ?: return null
                if (isLast) return Target.ElementTarget(container, segment.bracket)
                current = element(container, segment.bracket)
            }
            if (current == null) return null
        }
        return null
    }

    private fun element(container: Any?, key: String): Any? = when (container) {
        null -> null
        is SavedStateHandle -> container.get<Any?>(key)
        is List<*> -> key.toIntOrNull()?.let { container.getOrNull(it) }
        is Map<*, *> -> container.entries.firstOrNull { it.key?.toString() == key }?.value
        is Collection<*> -> key.toIntOrNull()?.let { container.elementAtOrNull(it) }
        else -> if (container.javaClass.isArray) {
            key.toIntOrNull()?.takeIf { it in 0 until java.lang.reflect.Array.getLength(container) }
                ?.let { java.lang.reflect.Array.get(container, it) }
        } else null
    }

    private fun unwrapLazy(value: Any?): Any? =
        if (value is Lazy<*> && value.isInitialized()) value.value else value

    // ==================== Edits ====================

    private fun editDirectField(owner: Any?, field: Field, newValueStr: String): EditResult {
        val currentValue = field.get(owner)
        val converted = convertValueForType(newValueStr, field.type, currentValue)
        if (converted == null && newValueStr != "null") {
            return invalidConversion(newValueStr, field.type)
        }
        if (converted == null && field.type.isPrimitive) {
            return invalidEdit("${field.type.simpleName} cannot be null")
        }
        return onMain("Field updated") { field.set(owner, converted) }.withValue(converted)
    }

    @Suppress("UNCHECKED_CAST")
    private fun editReactive(holder: Any, newValueStr: String): EditResult {
        val current = ObjectInspector.unwrapReactive(holder)
        val converted = convertValue(newValueStr, current)
        if (converted == null && newValueStr != "null") {
            return invalidConversion(newValueStr, current?.javaClass)
        }
        return when {
            holder is MutableStateFlow<*> ->
                onMain("StateFlow value updated") { (holder as MutableStateFlow<Any?>).value = converted }
            holder is MutableState<*> ->
                onMain("Compose state updated") { (holder as MutableState<Any?>).value = converted }
            ObjectInspector.isMutableLiveData(holder) -> try {
                holder.javaClass.getMethod("postValue", Any::class.java).invoke(holder, converted)
                EditResult(true, "LiveData value updated")
            } catch (e: Exception) {
                EditResult(
                    false,
                    "Failed to update LiveData: ${e.message}",
                    failureKind = EditFailureKind.INTERNAL
                )
            }
            else -> invalidEdit("This value is read-only (not a Mutable type)")
        }.withValue(converted)
    }

    @Suppress("UNCHECKED_CAST")
    private fun editElement(container: Any, key: String, newValueStr: String): EditResult {
        val index = key.toIntOrNull()
        return when {
            container is SavedStateHandle -> {
                val current = container.get<Any?>(key)
                val converted = convertValue(newValueStr, current)
                if (converted == null && newValueStr != "null") return invalidConversion(newValueStr, current?.javaClass)
                onMain("SavedStateHandle['$key'] updated") { container[key] = converted }.withValue(converted)
            }
            container is MutableList<*> && index != null -> {
                if (index !in container.indices) return invalidEdit("Index $index out of bounds (size=${container.size})")
                val current = container[index]
                val converted = convertValue(newValueStr, current)
                if (converted == null && newValueStr != "null") return invalidConversion(newValueStr, current?.javaClass)
                onMain("List element [$index] updated") { (container as MutableList<Any?>)[index] = converted }.withValue(converted)
            }
            container is MutableMap<*, *> -> {
                val entry = container.entries.firstOrNull { it.key?.toString() == key }
                val converted = convertValue(newValueStr, entry?.value)
                if (converted == null && newValueStr != "null") return invalidConversion(newValueStr, entry?.value?.javaClass)
                onMain("Map entry [$key] updated") {
                    (container as MutableMap<Any?, Any?>)[entry?.key ?: key] = converted
                }.withValue(converted)
            }
            container.javaClass.isArray && index != null -> {
                val size = java.lang.reflect.Array.getLength(container)
                if (index !in 0 until size) return invalidEdit("Index $index out of bounds (size=$size)")
                val componentType = container.javaClass.componentType ?: Any::class.java
                val converted = convertValueForType(newValueStr, componentType, java.lang.reflect.Array.get(container, index))
                if (converted == null && newValueStr != "null") return invalidConversion(newValueStr, componentType)
                if (converted == null && componentType.isPrimitive) return invalidEdit("${componentType.simpleName} cannot be null")
                onMain("Array element [$index] updated") { java.lang.reflect.Array.set(container, index, converted) }.withValue(converted)
            }
            container is List<*> || container is Map<*, *> -> invalidEdit("Cannot edit: collection is read-only")
            else -> invalidEdit("Unsupported collection type for editing")
        }
    }

    private fun invalidConversion(value: String, type: Class<*>?): EditResult =
        invalidEdit("Cannot convert '$value' to ${type?.simpleName ?: "this type"}")

    private fun invalidEdit(message: String): EditResult =
        EditResult(false, message, failureKind = EditFailureKind.INVALID_REQUEST)

    private fun onMain(successMessage: String, block: () -> Unit): EditResult {
        var error: Throwable? = null
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching(block).onFailure { error = it }
        } else {
            val latch = CountDownLatch(1)
            Handler(Looper.getMainLooper()).post {
                runCatching(block).onFailure { error = it }
                latch.countDown()
            }
            if (!latch.await(2, TimeUnit.SECONDS)) {
                return EditResult(
                    false,
                    "Timed out waiting for the main thread",
                    failureKind = EditFailureKind.TIMEOUT
                )
            }
        }
        return error?.let {
            EditResult(false, "Failed: ${it.message}", failureKind = EditFailureKind.INTERNAL)
        } ?: EditResult(true, successMessage)
    }

    private fun EditResult.withValue(value: Any?): EditResult =
        if (success) copy(newValue = value?.toString() ?: "null") else this

    // ==================== Conversion ====================

    private fun convertValue(valueStr: String, currentValue: Any?): Any? {
        if (valueStr == "null") return null
        if (currentValue == null) return valueStr
        return convertValueForType(valueStr, currentValue.javaClass, currentValue)
    }

    private fun convertValueForType(valueStr: String, targetType: Class<*>, currentValue: Any?): Any? {
        if (valueStr == "null") return null
        return try {
            when (targetType.name) {
                "java.lang.String" -> valueStr
                "int", "java.lang.Integer" -> valueStr.trim().toInt()
                "long", "java.lang.Long" -> valueStr.trim().toLong()
                "float", "java.lang.Float" -> valueStr.trim().toFloat()
                "double", "java.lang.Double" -> valueStr.trim().toDouble()
                "boolean", "java.lang.Boolean" -> when (valueStr.trim().lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> null
                }
                "short", "java.lang.Short" -> valueStr.trim().toShort()
                "byte", "java.lang.Byte" -> valueStr.trim().toByte()
                "char", "java.lang.Character" -> valueStr.singleOrNull()
                else -> when {
                    targetType.isEnum -> targetType.enumConstants?.firstOrNull { (it as Enum<*>).name == valueStr.trim() }
                    currentValue is Enum<*> -> currentValue.javaClass.enumConstants?.firstOrNull { it.name == valueStr.trim() }
                    targetType == Any::class.java || targetType.isAssignableFrom(String::class.java) -> valueStr
                    else -> null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Conversion error: ${e.message}")
            null
        }
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredField(name)
            } catch (e: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }
}
