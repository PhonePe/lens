@file:OptIn(androidx.compose.runtime.InternalComposeApi::class)

package com.phonepe.appandroid.lens.feature.layoutinspector

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.Composer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** Static entry points called by the Lens Gradle plugin's instrumented bytecode. */
object ComposeLiveValueRegistry {
    @Volatile
    internal var target: ComposeLiveValues? = null

    @JvmStatic
    fun resolveString(baseKey: String, composer: Composer, original: String?): String? =
        target?.resolveString(baseKey, composer, original) ?: original

    @JvmStatic
    fun resolveBoolean(baseKey: String, composer: Composer, original: Boolean): Boolean =
        target?.resolveBoolean(baseKey, composer, original) ?: original

    @JvmStatic
    fun resolveInt(baseKey: String, composer: Composer, original: Int): Int =
        target?.resolveInt(baseKey, composer, original) ?: original

    @JvmStatic
    fun resolveLong(baseKey: String, composer: Composer, original: Long): Long =
        target?.resolveLong(baseKey, composer, original) ?: original

    @JvmStatic
    fun resolveFloat(baseKey: String, composer: Composer, original: Float): Float =
        target?.resolveFloat(baseKey, composer, original) ?: original

    @JvmStatic
    fun resolveDouble(baseKey: String, composer: Composer, original: Double): Double =
        target?.resolveDouble(baseKey, composer, original) ?: original

    @JvmStatic
    fun resolveDp(baseKey: String, composer: Composer, original: Float): Float =
        target?.resolveDp(baseKey, composer, original) ?: original

    @JvmStatic
    fun resolveColor(baseKey: String, composer: Composer, original: Long): Long =
        target?.resolveColor(baseKey, composer, original) ?: original

    @JvmStatic
    fun resolveTextUnit(baseKey: String, composer: Composer, original: Long): Long =
        target?.resolveTextUnit(baseKey, composer, original) ?: original

    @JvmStatic
    fun overrideDefaultMask(baseKey: String, composer: Composer, mask: Int, parameterIndex: Int): Int =
        target?.overrideDefaultMask(baseKey, composer, mask, parameterIndex) ?: mask
}

internal class ComposeLiveValues {
    private val overrides = mutableStateMapOf<String, String>()
    private val types = ConcurrentHashMap<String, ValueType>()
    private val currentValues = ConcurrentHashMap<String, String>()
    private val invocationOrder = linkedSetOf<String>()

    fun resolveString(baseKey: String, composer: Composer, original: String?): String? {
        val key = invocationKey(baseKey, composer)
        register(key, ValueType.STRING)
        return (overrides[key] ?: original).also { currentValues[key] = it ?: "null" }
    }

    fun resolveBoolean(baseKey: String, composer: Composer, original: Boolean): Boolean =
        invocationKey(baseKey, composer).let { key ->
            resolve(key, original, ValueType.BOOLEAN) { value ->
                value.toBooleanStrictOrNull() ?: invalid(key, "true or false")
            }
        }

    fun resolveInt(baseKey: String, composer: Composer, original: Int): Int =
        invocationKey(baseKey, composer).let { key ->
            resolve(key, original, ValueType.INT) { value -> value.toIntOrNull() ?: invalid(key, "an integer") }
        }

    fun resolveLong(baseKey: String, composer: Composer, original: Long): Long =
        invocationKey(baseKey, composer).let { key ->
            resolve(key, original, ValueType.LONG) { value -> value.asLong() ?: invalid(key, "a long or hex color") }
        }

    fun resolveFloat(baseKey: String, composer: Composer, original: Float): Float =
        invocationKey(baseKey, composer).let { key ->
            resolve(key, original, ValueType.FLOAT) { value ->
                value.toFloatOrNull()?.takeIf(Float::isFinite) ?: invalid(key, "a finite number")
            }
        }

    fun resolveDouble(baseKey: String, composer: Composer, original: Double): Double =
        invocationKey(baseKey, composer).let { key ->
            resolve(key, original, ValueType.DOUBLE) { value ->
                value.toDoubleOrNull()?.takeIf(Double::isFinite) ?: invalid(key, "a finite number")
            }
        }

    fun resolveDp(baseKey: String, composer: Composer, original: Float): Float =
        invocationKey(baseKey, composer).let { key ->
            resolve(key, original, ValueType.DP) { value ->
                value.removeSuffix("dp").trim().toFloatOrNull()?.takeIf(Float::isFinite)
                    ?: invalid(key, "a finite dp value")
            }
        }

    fun resolveColor(baseKey: String, composer: Composer, original: Long): Long {
        val key = invocationKey(baseKey, composer)
        register(key, ValueType.COLOR)
        val resolved = overrides[key]?.asColor() ?: original
        currentValues[key] = resolved.asColorString()
        return resolved
    }

    fun resolveTextUnit(baseKey: String, composer: Composer, original: Long): Long {
        val key = invocationKey(baseKey, composer)
        register(key, ValueType.TEXT_UNIT)
        val resolved = overrides[key]?.asTextUnit() ?: original
        currentValues[key] = resolved.asTextUnitString()
        return resolved
    }

    fun overrideDefaultMask(baseKey: String, composer: Composer, mask: Int, parameterIndex: Int): Int {
        val key = invocationKey(baseKey, composer)
        return if (overrides.containsKey(key)) mask and (1 shl parameterIndex).inv() else mask
    }

    internal fun invocations(sourceFile: String, functionName: String): List<EditableInvocation> {
        val functionPrefix = "${sourceFile.substringAfterLast('/')}:${functionName.substringBefore('-')}@"
        return invocations(functionPrefix)
    }

    internal fun callsiteInvocations(
        sourceFile: String,
        line: Int,
        functionName: String
    ): List<EditableInvocation> {
        val callsitePrefix = "${sourceFile.substringAfterLast('/')}#$line:${functionName.substringBefore('-')}@"
        return invocations(callsitePrefix)
    }

    internal fun modifierInvocations(sourceFile: String, line: Int): List<EditableInvocation> =
        invocations("${sourceFile.substringAfterLast('/')}#$line:Modifier@")

    internal fun nearestModifierInvocations(sourceFile: String, line: Int): List<EditableInvocation> {
        val filePrefix = "${sourceFile.substringAfterLast('/')}#"
        val closestLine = synchronized(invocationOrder) {
            invocationOrder.asSequence()
                .filter { it.startsWith(filePrefix) && it.contains(":Modifier@") }
                .mapNotNull { it.substringAfter('#').substringBefore(':').toIntOrNull() }
                .distinct()
                .minByOrNull { abs(it - line) }
        } ?: return emptyList()
        return if (abs(closestLine - line) <= 3) modifierInvocations(sourceFile, closestLine) else emptyList()
    }

    private fun invocations(prefix: String): List<EditableInvocation> {
        return synchronized(invocationOrder) {
            invocationOrder
                .filter { it.startsWith(prefix) }
                .map { invocation ->
                    val parameterPrefix = "$invocation:"
                    EditableInvocation(
                        key = invocation,
                        parameters = types.entries
                            .asSequence()
                            .filter { it.key.startsWith(parameterPrefix) }
                            .map { (key, type) ->
                                EditableParameter(
                                    name = key.removePrefix(parameterPrefix),
                                    value = currentValues[key].orEmpty(),
                                    type = type.wireName,
                                    edited = overrides.containsKey(key)
                                )
                            }
                            .sortedBy(EditableParameter::name)
                            .toList()
                    )
                }
        }
    }

    internal fun set(invocationKey: String, parameterName: String, value: String) {
        val key = "$invocationKey:$parameterName"
        val type = types[key] ?: throw IllegalArgumentException("This Compose parameter is not runtime-editable")
        type.validate(key, value)
        overrides[key] = value
    }

    internal fun reset(invocationKey: String): Boolean {
        val prefix = "$invocationKey:"
        val keys = overrides.keys.filter { it.startsWith(prefix) }
        keys.forEach(overrides::remove)
        return keys.isNotEmpty()
    }

    internal fun resetAll() = overrides.clear()

    internal fun activeEditCount(): Int = overrides.size

    private inline fun <T> resolve(key: String, original: T, type: ValueType, parse: (String) -> T): T {
        register(key, type)
        return (overrides[key]?.let(parse) ?: original).also { currentValues[key] = it.toString() }
    }

    private fun invocationKey(baseKey: String, composer: Composer): String {
        val parameterSeparator = baseKey.lastIndexOf(':')
        val function = baseKey.substring(0, parameterSeparator)
        val parameter = baseKey.substring(parameterSeparator + 1)
        return "$function@${composer.compoundKeyHash}:$parameter"
    }

    private fun register(key: String, type: ValueType) {
        types.putIfAbsent(key, type)
        synchronized(invocationOrder) { invocationOrder += key.substringBeforeLast(':') }
    }

    private fun String.asLong(): Long? = when {
        startsWith("#") && length in setOf(7, 9) -> substring(1).toULongOrNull(16)?.toLong()
        else -> toLongOrNull()
    }

    private fun String.asColor(): Long {
        val hex = removePrefix("#")
        require(hex.length == 6 || hex.length == 8) { "Color must be #RRGGBB or #AARRGGBB" }
        val argb = when (hex.length) {
            6 -> (0xff000000L or hex.toLong(16)).toInt()
            else -> hex.toLong(16).toInt()
        }
        return Color(argb).value.toLong()
    }

    private fun Long.asColorString(): String {
        if (toULong() == Color.Unspecified.value) return "Unspecified"
        return "#%08X".format(Color(toULong()).toArgb())
    }

    private fun String.asTextUnit(): Long {
        val normalized = trim()
        val unit = when {
            normalized.endsWith("em", ignoreCase = true) -> 2L shl 32
            else -> 1L shl 32
        }
        val number = normalized.removeSuffix("sp").removeSuffix("dp").removeSuffix("em").trim()
        val value = number.toFloatOrNull()?.takeIf(Float::isFinite)
            ?: throw IllegalArgumentException("Text unit must be a finite sp or em value")
        return unit or (value.toRawBits().toLong() and 0xffffffffL)
    }

    private fun Long.asTextUnitString(): String {
        val type = this ushr 32
        if (type == 0L) return "Unspecified"
        val value = Float.fromBits(toInt())
        val suffix = if (type == 2L) "em" else "sp"
        return "${value.cleanNumber()}$suffix"
    }

    private fun Float.cleanNumber(): String =
        if (this == toInt().toFloat()) toInt().toString() else toString()

    private fun invalid(key: String, expected: String): Nothing =
        throw IllegalArgumentException("$key requires $expected")

    private enum class ValueType(val wireName: String) {
        STRING("string"),
        BOOLEAN("boolean"),
        INT("int"),
        LONG("long"),
        FLOAT("float"),
        DOUBLE("double"),
        DP("dp"),
        COLOR("color"),
        TEXT_UNIT("textUnit")
    }

    private fun ValueType.validate(key: String, value: String) {
        when (this) {
            ValueType.STRING -> Unit
            ValueType.BOOLEAN -> value.toBooleanStrictOrNull() ?: invalid(key, "true or false")
            ValueType.INT -> value.toIntOrNull() ?: invalid(key, "an integer")
            ValueType.LONG -> value.asLong() ?: invalid(key, "a long or hex color")
            ValueType.FLOAT -> value.toFloatOrNull()?.takeIf(Float::isFinite) ?: invalid(key, "a finite number")
            ValueType.DOUBLE -> value.toDoubleOrNull()?.takeIf(Double::isFinite) ?: invalid(key, "a finite number")
            ValueType.DP -> value.removeSuffix("dp").trim().toFloatOrNull()?.takeIf(Float::isFinite)
                ?: invalid(key, "a finite dp value")
            ValueType.COLOR -> value.asColor()
            ValueType.TEXT_UNIT -> value.asTextUnit()
        }
    }

    internal data class EditableParameter(
        val name: String,
        val value: String,
        val type: String,
        val edited: Boolean
    )

    internal data class EditableInvocation(
        val key: String,
        val parameters: List<EditableParameter>
    )
}
