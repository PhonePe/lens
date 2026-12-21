package com.phonepe.appandroid.lens.feature.statewatcher.service

import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Generates a Kotlin-like code skeleton from a class using pure reflection.
 * Zero APK size increase — works entirely from compiled bytecode at runtime.
 *
 * Features:
 * - Class declaration with annotations, superclass, interfaces
 * - Primary constructor with parameters
 * - Properties (val/var detection, types, live values when instance available)
 * - Methods (signatures, suspend detection, parameter types)
 * - Companion object contents
 * - Nested / inner classes
 */
internal object CodeSkeletonGenerator {

    private const val TAG = "🧠 CodeSkeleton"

    // Framework types to skip in skeleton
    private val SKIP_TYPES = setOf(
        "android.content.Context",
        "android.app.Application",
        "android.view.View",
        "kotlinx.coroutines.CoroutineScope",
        "kotlinx.coroutines.Job",
        "androidx.lifecycle.ViewModelStore",
        "androidx.lifecycle.SavedStateHandle",
        "androidx.lifecycle.MutableLiveData",
        "androidx.lifecycle.LiveData"
    )

    private val SKIP_FIELD_NAMES = setOf(
        "serialVersionUID",
        "\$\$delegatedProperties",
        "Companion",
        "\$stable",
        "\$jacocoData",
        "CREATOR",
        "mCleared",
        "mBagOfTags",
        "mCloseables"
    )

    @Serializable
    data class SkeletonResponse(
        val success: Boolean,
        val className: String? = null,
        val simpleName: String? = null,
        val packageName: String? = null,
        val skeleton: String? = null,
        val isViewModel: Boolean? = null,
        val isDataClass: Boolean? = null,
        val isEnum: Boolean? = null,
        val isAbstract: Boolean? = null,
        val isFinal: Boolean? = null,
        val isOpen: Boolean? = null,
        val superclass: String? = null,
        val interfaces: List<String>? = null,
        val error: String? = null
    )

    /**
     * Generate a code skeleton for a class by its fully-qualified name.
     *
     * @param className Fully qualified class name, e.g. "com.example.MyViewModel"
     * @param instance Optional live instance to read current field values from
     */
    fun generate(className: String, instance: Any? = null): SkeletonResponse {
        return try {
            val clazz = Class.forName(className)
            val skeleton = buildSkeleton(clazz, instance)

            SkeletonResponse(
                true, className, clazz.simpleName, clazz.`package`?.name.orEmpty(), skeleton,
                ViewModel::class.java.isAssignableFrom(clazz), clazz.isDataClass(), clazz.isEnum,
                Modifier.isAbstract(clazz.modifiers), Modifier.isFinal(clazz.modifiers),
                !Modifier.isFinal(clazz.modifiers) && !clazz.isInterface && !clazz.isEnum,
                clazz.superclass?.simpleName ?: "Any", clazz.interfaces.map { it.simpleName }
            )
        } catch (e: ClassNotFoundException) {
            SkeletonResponse(false, error = "Class not found: $className")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate code skeleton for $className", e)
            SkeletonResponse(false, error = e.message ?: "Unknown error generating skeleton")
        }
    }

    /**
     * Build the skeleton text for a class.
     */
    private fun buildSkeleton(clazz: Class<*>, instance: Any?): String {
        val sb = StringBuilder()
        val indent = "    "

        // Package
        clazz.`package`?.name?.let {
            sb.appendLine("package $it")
            sb.appendLine()
        }

        // Annotations
        val annotations = clazz.declaredAnnotations.filter { !it.annotationClass.java.name.startsWith("kotlin.") }
        for (ann in annotations) {
            sb.appendLine(renderAnnotation(ann))
        }

        // Class declaration
        val modifiers = renderClassModifiers(clazz)
        val kind = when {
            clazz.isInterface -> "interface"
            clazz.isEnum -> "enum class"
            clazz.isAnnotation -> "annotation class"
            else -> "class"
        }

        val className = clazz.simpleName
        val typeParams = renderTypeParameters(clazz)

        sb.append("$modifiers$kind $className$typeParams")

        // Primary constructor
        val primaryCtor = clazz.declaredConstructors
            .filter { !Modifier.isStatic(it.modifiers) }
            .minByOrNull { it.parameterTypes.size }

        if (primaryCtor != null && primaryCtor.parameterTypes.isNotEmpty()) {
            sb.append(renderConstructor(primaryCtor, instance))
        }

        // Superclass & interfaces
        val superParts = mutableListOf<String>()
        val superClass = clazz.superclass
        if (superClass != null && superClass != Any::class.java) {
            superParts.add(superClass.simpleName)
        }
        clazz.interfaces.forEach { superParts.add(it.simpleName) }

        if (superParts.isNotEmpty()) {
            sb.append(" : ${superParts.joinToString(", ")}")
        }

        sb.appendLine(" {")

        // Enum constants
        if (clazz.isEnum) {
            val enumConstants = clazz.enumConstants
            if (enumConstants != null && enumConstants.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("${indent}/* Enum Constants */")
                enumConstants.forEach { ec ->
                    sb.appendLine("${indent}${(ec as Enum<*>).name},")
                }
            }
        }

        // Companion object
        val companionClass = clazz.declaredClasses.find { it.simpleName == "Companion" }
        if (companionClass != null) {
            sb.appendLine()
            sb.appendLine("${indent}companion object {")
            renderCompanionContents(companionClass, sb, indent + indent, instance)
            sb.appendLine("$indent}")
        }

        // Properties (declared fields)
        val fields = getUserDeclaredFields(clazz)
        if (fields.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("${indent}/* Properties */")
            for (field in fields) {
                sb.appendLine(renderField(field, instance, indent))
            }
        }

        // Methods
        val methods = getUserDeclaredMethods(clazz)
        if (methods.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("${indent}/* Methods */")
            for (method in methods) {
                sb.appendLine(renderMethod(method, indent))
            }
        }

        // Nested classes
        val nested = clazz.declaredClasses.filter { it.simpleName != "Companion" }
        if (nested.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("${indent}/* Nested Classes */")
            for (nc in nested) {
                sb.appendLine("${indent}class ${nc.simpleName} { ... }")
            }
        }

        sb.appendLine("}")

        return sb.toString()
    }

    private fun renderClassModifiers(clazz: Class<*>): String {
        val mods = mutableListOf<String>()
        val modifiers = clazz.modifiers
        if (Modifier.isPublic(modifiers)) mods.add("public")
        if (Modifier.isAbstract(modifiers) && !clazz.isInterface) mods.add("abstract")
        if (Modifier.isFinal(modifiers) && !clazz.isEnum) mods.add("final")
        // Kotlin 'open' is the absence of 'final' on non-abstract classes
        if (!Modifier.isFinal(modifiers) && !Modifier.isAbstract(modifiers) && !clazz.isInterface) {
            // In Kotlin most classes are final by default; only show 'open' if explicitly open
            // We can't detect this from bytecode alone, so we omit it
        }
        return if (mods.isEmpty()) "" else mods.joinToString(" ") + " "
    }

    private fun renderTypeParameters(clazz: Class<*>): String {
        val typeParams = clazz.typeParameters
        return if (typeParams.isNotEmpty()) {
            "<${typeParams.joinToString(", ") { it.name }}>"
        } else ""
    }

    private fun renderConstructor(ctor: Constructor<*>, instance: Any?): String {
        val params = ctor.parameterTypes
        if (params.isEmpty()) return ""

        val sb = StringBuilder("(")
        params.forEachIndexed { index, parameterType ->
            val paramName = "param$index"
            val isVal = isConstructorParamVal(ctor.declaringClass, paramName)
            val keyword = if (isVal) "val " else ""
            val typeName = simplifyTypeName(parameterType)

            // Try to get live value from instance
            val liveValue = if (instance != null && isVal) {
                try {
                    val field = findField(ctor.declaringClass, paramName)
                    if (field != null) {
                        field.isAccessible = true
                        val value = field.get(instance)
                        formatLiveValue(value, field.type)
                    } else null
                } catch (e: Exception) { null }
            } else null

            if (liveValue != null) {
                sb.append("$keyword$paramName: $typeName = $liveValue")
            } else {
                sb.append("$keyword$paramName: $typeName")
            }

            if (index < params.size - 1) sb.append(", ")
        }
        sb.append(")")
        return sb.toString()
    }

    private fun renderField(field: Field, instance: Any?, indent: String): String {
        val isStatic = Modifier.isStatic(field.modifiers)
        if (isStatic) return "" // Skip statics, handled in companion

        val isFinal = Modifier.isFinal(field.modifiers)
        val keyword = if (isFinal) "val " else "var "
        val typeName = simplifyTypeName(field.type)

        // Try to get live value
        val liveValue = if (instance != null) {
            try {
                field.isAccessible = true
                val value = field.get(instance)
                formatLiveValue(value, field.type)
            } catch (e: Exception) { null }
        } else null

        return if (liveValue != null) {
            "${indent}$keyword${field.name}: $typeName = $liveValue"
        } else {
            "${indent}$keyword${field.name}: $typeName"
        }
    }

    private fun renderMethod(method: Method, indent: String): String {
        val isAbstract = Modifier.isAbstract(method.modifiers)
        val isOverride = method.declaredAnnotations.any {
            it.annotationClass.java.name == "java.lang.Override" ||
            it.annotationClass.java.simpleName == "Override"
        }

        val mods = mutableListOf<String>()
        if (isOverride) mods.add("override")
        if (Modifier.isPublic(method.modifiers)) mods.add("public")
        if (Modifier.isPrivate(method.modifiers)) mods.add("private")
        if (Modifier.isProtected(method.modifiers)) mods.add("protected")
        if (isAbstract) mods.add("abstract")

        // Detect suspend function
        val isSuspend = method.annotations.any {
            it.annotationClass.java.name.contains("kotlin.coroutines")
        } || method.parameterTypes.any { it.name == "kotlin.coroutines.Continuation" }

        val suspendPrefix = if (isSuspend) "suspend " else ""
        val modifierPrefix = if (mods.isNotEmpty()) mods.joinToString(" ") + " " else ""

        val methodName = method.name
        val params = method.parameterTypes
            .filter { it.name != "kotlin.coroutines.Continuation" }
            .mapIndexed { index, parameterType ->
                "p$index: ${simplifyTypeName(parameterType)}"
            }
            .joinToString(", ")

        val returnType = if (method.returnType == Void.TYPE) "" else ": ${simplifyTypeName(method.returnType)}"

        return if (isAbstract) {
            "${indent}${modifierPrefix}${suspendPrefix}fun $methodName($params)$returnType"
        } else {
            "${indent}${modifierPrefix}${suspendPrefix}fun $methodName($params)$returnType { ... }"
        }
    }

    private fun renderCompanionContents(companionClass: Class<*>, sb: StringBuilder, indent: String, parentInstance: Any?) {
        // Static fields (Kotlin companion vals/vars)
        val fields = companionClass.declaredFields.filter { !it.isSynthetic }
        for (field in fields) {
            if (field.name == "\$\$delegatedProperties") continue
            val isFinal = Modifier.isFinal(field.modifiers)
            val keyword = if (isFinal) "val " else "var "
            val typeName = simplifyTypeName(field.type)
            sb.appendLine("${indent}$keyword${field.name}: $typeName")
        }

        // Methods
        val methods = companionClass.declaredMethods.filter {
            !it.isSynthetic && it.name != "toString" && it.name != "hashCode" && it.name != "equals"
        }
        for (method in methods) {
            val params = method.parameterTypes.mapIndexed { index, parameterType ->
                "p$index: ${simplifyTypeName(parameterType)}"
            }
                .joinToString(", ")
            val returnType = if (method.returnType == Void.TYPE) "" else ": ${simplifyTypeName(method.returnType)}"
            sb.appendLine("${indent}fun ${method.name}($params)$returnType { ... }")
        }
    }

    private fun renderAnnotation(ann: Annotation): String {
        val name = ann.annotationClass.java.simpleName
        // Skip Kotlin metadata annotations
        if (name == "Metadata" || name == "Deprecated") return ""
        return "@$name"
    }

    /**
     * Format a live value for display in the skeleton.
     */
    private fun formatLiveValue(value: Any?, type: Class<*>): String? {
        if (value == null) return "null"

        // Unwrap StateFlow
        if (value is StateFlow<*>) {
            val inner = value.value
            return if (inner == null) "null" else formatLiveValue(inner, inner.javaClass)
        }

        // Primitive / String
        return when (value) {
            is String -> "\"$value\""
            is Number, is Boolean -> value.toString()
            is Enum<*> -> "${value.javaClass.simpleName}.${value.name}"
            is Collection<*> -> "[... ${value.size} items]"
            is Map<*, *> -> "{... ${value.size} entries}"
            else -> {
                // For complex objects, show type + hash
                if (shouldSkipType(type.name)) {
                    "/* ${type.simpleName} */"
                } else {
                    "${type.simpleName}()"
                }
            }
        }
    }

    /**
     * Detect if a constructor parameter is a 'val' (has a backing field).
     */
    private fun isConstructorParamVal(clazz: Class<*>, paramName: String): Boolean {
        return clazz.declaredFields.any { it.name == paramName }
    }

    private fun getUserDeclaredFields(clazz: Class<*>): List<Field> {
        return clazz.declaredFields.filter { field ->
            !Modifier.isStatic(field.modifiers) &&
            !field.isSynthetic &&
            field.name !in SKIP_FIELD_NAMES &&
            !field.name.startsWith("$") &&
            !field.name.endsWith("\$delegate") &&
            !shouldSkipType(field.type.name)
        }
    }

    private fun getUserDeclaredMethods(clazz: Class<*>): List<Method> {
        val objectMethods = setOf("toString", "hashCode", "equals", "clone", "finalize")
        return clazz.declaredMethods.filter { method ->
            !Modifier.isStatic(method.modifiers) &&
            !method.isSynthetic &&
            method.name !in objectMethods &&
            !method.name.startsWith("access\$") &&
            !method.name.startsWith("\$") &&
            !method.name.contains("-default") &&
            !method.name.contains("\$lambda")
        }.sortedBy { it.name }
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            try {
                return current.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }

    private fun simplifyTypeName(type: Class<*>): String {
        val name = type.simpleName
        // Handle Kotlin primitives
        return when (type.name) {
            "int" -> "Int"
            "long" -> "Long"
            "float" -> "Float"
            "double" -> "Double"
            "boolean" -> "Boolean"
            "byte" -> "Byte"
            "short" -> "Short"
            "char" -> "Char"
            "void" -> "Unit"
            else -> name
        }
    }

    private fun shouldSkipType(typeName: String): Boolean {
        return SKIP_TYPES.any { typeName.startsWith(it) }
    }

    private fun Class<*>.isDataClass(): Boolean {
        // Kotlin data classes generate componentN, copy, equals, hashCode, toString
        return declaredMethods.any { it.name.startsWith("component") && it.name.length > 9 }
    }
}
