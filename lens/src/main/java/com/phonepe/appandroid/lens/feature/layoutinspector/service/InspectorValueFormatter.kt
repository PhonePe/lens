package com.phonepe.appandroid.lens.feature.layoutinspector.service

internal object InspectorValueFormatter {
    private const val maxLength = 240
    private const val maxItems = 8

    fun format(value: Any?): String = runCatching {
        when (value) {
            null -> "null"
            is String -> value.quoted()
            is Char -> "'$value'"
            is Number, is Boolean, is Enum<*> -> value.toString()
            is Map<*, *> -> value.entries.take(maxItems).joinToString(
                prefix = "{",
                postfix = if (value.size > maxItems) ", …}" else "}"
            ) { "${format(it.key)}=${format(it.value)}" }
            is Iterable<*> -> value.take(maxItems).joinToString(
                prefix = "[",
                postfix = if (value.countUpTo(maxItems + 1) > maxItems) ", …]" else "]"
            ) { format(it) }
            is Array<*> -> value.take(maxItems).joinToString(
                prefix = "[",
                postfix = if (value.size > maxItems) ", …]" else "]"
            ) { format(it) }
            is IntArray -> value.take(maxItems).joinToString(prefix = "[", postfix = "]")
            is LongArray -> value.take(maxItems).joinToString(prefix = "[", postfix = "]")
            is FloatArray -> value.take(maxItems).joinToString(prefix = "[", postfix = "]")
            is DoubleArray -> value.take(maxItems).joinToString(prefix = "[", postfix = "]")
            is Function<*> -> value.javaClass.interfaces.firstOrNull()?.simpleName ?: "Function"
            else -> value.toString().ifBlank { value.javaClass.simpleName }
        }.take(maxLength)
    }.getOrElse { value?.javaClass?.simpleName ?: "null" }

    private fun String.quoted(): String = "\"${replace("\n", "\\n")}\"".take(maxLength)

    private fun Iterable<*>.countUpTo(limit: Int): Int {
        var count = 0
        val iterator = iterator()
        while (iterator.hasNext() && count < limit) {
            iterator.next()
            count++
        }
        return count
    }
}
