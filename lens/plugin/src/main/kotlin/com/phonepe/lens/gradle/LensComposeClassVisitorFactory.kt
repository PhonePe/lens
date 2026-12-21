package com.phonepe.lens.gradle

import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.InstrumentationParameters
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.LineNumberNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.VarInsnNode

abstract class LensComposeClassVisitorFactory :
    AsmClassVisitorFactory<InstrumentationParameters.None> {

    override fun isInstrumentable(classData: ClassData): Boolean =
        !classData.className.startsWith("com.phonepe.appandroid.lens.")

    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor {
        val className = classContext.currentClassData.className
        val isAppClass = EXCLUDED_PACKAGE_PREFIXES.none(className::startsWith)
        return object : ClassNode(Opcodes.ASM9) {
            override fun visitEnd() {
                super.visitEnd()
                sourceFile?.let { file ->
                    methods.forEach { method ->
                        if (isAppClass) instrumentStateNames(method)
                        instrumentFunctionParameters(file, method)
                        instrumentTextCalls(file, method)
                        instrumentModifierCalls(file, method)
                    }
                }
                accept(nextClassVisitor)
            }
        }
    }

    private fun instrumentFunctionParameters(sourceFile: String, method: MethodNode) {
        if (!method.isComposable() || method.name.isGeneratedBridge()) return
        val arguments = Type.getArgumentTypes(method.desc)
        val composerIndex = arguments.indexOfFirst { it.descriptor == COMPOSER_DESCRIPTOR }
        if (composerIndex < 0) return

        val slots = argumentSlots(method.access, arguments)
        val composerSlot = slots[composerIndex]
        val localsBySlot = method.localVariables
            ?.filter { it.name != null }
            ?.associateBy { it.index }
            .orEmpty()
        val defaultMaskSlots = localsBySlot.values
            .filter { it.name == "\$default" || it.name.matches(Regex("\\\$default\\d+")) }
            .sortedBy { it.name.removePrefix("\$default").toIntOrNull() ?: 0 }
            .map { it.index }
        val instructions = InsnList()

        arguments.forEachIndexed { index, type ->
            val slot = slots[index]
            val name = localsBySlot[slot]?.name ?: return@forEachIndexed
            val resolver = resolverFor(type) ?: return@forEachIndexed
            if (name.startsWith("$") || name == "modifier") return@forEachIndexed
            val key = "$sourceFile:${method.name.substringBefore('-')}:$name"
            instructions.add(LdcInsnNode(key))
            instructions.add(VarInsnNode(Opcodes.ALOAD, composerSlot))
            instructions.add(VarInsnNode(type.getOpcode(Opcodes.ILOAD), slot))
            instructions.add(
                MethodInsnNode(
                    Opcodes.INVOKESTATIC,
                    REGISTRY_OWNER,
                    resolver,
                    "(Ljava/lang/String;$COMPOSER_DESCRIPTOR${type.descriptor})${type.descriptor}",
                    false
                )
            )
            instructions.add(VarInsnNode(type.getOpcode(Opcodes.ISTORE), slot))
            defaultMaskSlots.getOrNull(index / Int.SIZE_BITS)?.let { defaultSlot ->
                instructions.add(LdcInsnNode(key))
                instructions.add(VarInsnNode(Opcodes.ALOAD, composerSlot))
                instructions.add(VarInsnNode(Opcodes.ILOAD, defaultSlot))
                instructions.add(LdcInsnNode(index % Int.SIZE_BITS))
                instructions.add(
                    MethodInsnNode(
                        Opcodes.INVOKESTATIC,
                        REGISTRY_OWNER,
                        "overrideDefaultMask",
                        "(Ljava/lang/String;$COMPOSER_DESCRIPTOR" + "II)I",
                        false
                    )
                )
                instructions.add(VarInsnNode(Opcodes.ISTORE, defaultSlot))
            }
        }

        arguments.forEachIndexed { index, type ->
            val slot = slots[index]
            val name = localsBySlot[slot]?.name ?: return@forEachIndexed
            if (type.sort == Type.INT && name.startsWith("\$changed")) {
                instructions.add(org.objectweb.asm.tree.InsnNode(Opcodes.ICONST_0))
                instructions.add(VarInsnNode(Opcodes.ISTORE, slot))
            }
        }

        if (instructions.size() > 0) method.instructions.insert(instructions)
    }

    /**
     * Names remembered state automatically. For every object-typed local declared in a
     * composable body (including composable lambdas), the store that initialises it is
     * followed by `ComposeStateNames.tag(value, "localName")`. The name comes from the
     * LocalVariableTable (`requestCount$delegate` → `requestCount`), so State Watcher can show
     * `requestCount = 5` instead of `remember · line 62`.
     */
    private fun instrumentStateNames(method: MethodNode) {
        if (!method.desc.contains(COMPOSER_DESCRIPTOR)) return
        val locals = method.localVariables ?: return
        locals.forEach { local ->
            val name = local.name ?: return@forEach
            if (!local.desc.startsWith("L") && !local.desc.startsWith("[")) return@forEach
            if (local.desc in UNNAMED_LOCAL_TYPES || local.desc.startsWith("Lkotlin/jvm/functions/")) return@forEach
            val displayName = name.removeSuffix("\$delegate")
            if (displayName.isEmpty() || displayName.startsWith("$") || displayName == "this" ||
                displayName.startsWith("<") || displayName.contains("$")
            ) return@forEach
            // The store that initialises a local sits directly before its start label.
            var store: AbstractInsnNode? = local.start.previous
            while (store != null && store.opcode < 0) store = store.previous
            if (store !is VarInsnNode || store.opcode != Opcodes.ASTORE || store.`var` != local.index) return@forEach
            val tag = InsnList().apply {
                add(VarInsnNode(Opcodes.ALOAD, local.index))
                add(LdcInsnNode(displayName))
                add(
                    MethodInsnNode(
                        Opcodes.INVOKESTATIC,
                        STATE_NAMES_OWNER,
                        "tag",
                        "(Ljava/lang/Object;Ljava/lang/String;)V",
                        false
                    )
                )
            }
            method.instructions.insert(store, tag)
        }
    }

    private fun instrumentTextCalls(sourceFile: String, method: MethodNode) {
        var sourceLine = 0
        method.instructions.toArray().forEach { instruction ->
            if (instruction is LineNumberNode) sourceLine = instruction.line
            if (instruction !is MethodInsnNode || !instruction.isMaterialTextCall() || sourceLine <= 0) {
                return@forEach
            }
            val arguments = Type.getArgumentTypes(instruction.desc)
            val composerIndex = arguments.indexOfFirst { it.descriptor == COMPOSER_DESCRIPTOR }
            if (composerIndex <= 0 || arguments.firstOrNull()?.descriptor != "Ljava/lang/String;") return@forEach
            val edits = buildList {
                add(CallsiteEdit(0, "text", "resolveString"))
                add(CallsiteEdit(2, "color", "resolveColor"))
                add(CallsiteEdit(3, "fontSize", "resolveTextUnit"))
                add(CallsiteEdit(7, "letterSpacing", "resolveTextUnit"))
                add(CallsiteEdit(10, "lineHeight", "resolveTextUnit"))
                add(CallsiteEdit(12, "softWrap", "resolveBoolean"))
                add(CallsiteEdit(13, "maxLines", "resolveInt"))
                if (arguments.getOrNull(14)?.sort == Type.INT) add(CallsiteEdit(14, "minLines", "resolveInt"))
            }.filter { edit -> arguments.getOrNull(edit.argumentIndex) != null }
            instrumentCallsite(
                sourceFile = sourceFile,
                sourceLine = sourceLine,
                category = "Text",
                method = method,
                instruction = instruction,
                arguments = arguments,
                composerArgument = composerIndex,
                edits = edits,
                defaultMaskIndex = arguments.lastIndex
            )
        }
    }

    private fun instrumentModifierCalls(sourceFile: String, method: MethodNode) {
        val methodArguments = Type.getArgumentTypes(method.desc)
        val methodComposerIndex = methodArguments.indexOfFirst { it.descriptor == COMPOSER_DESCRIPTOR }
        if (methodComposerIndex < 0) return
        val composerSlot = argumentSlots(method.access, methodArguments)[methodComposerIndex]
        var sourceLine = 0
        method.instructions.toArray().forEach { instruction ->
            if (instruction is LineNumberNode) sourceLine = instruction.line
            if (instruction !is MethodInsnNode || sourceLine <= 0) return@forEach
            val arguments = Type.getArgumentTypes(instruction.desc)
            // Kotlin `foo$default(receiver, a, b, …, int mask, Object marker)` overloads carry two
            // synthetic trailing params. Match on the real params only, then clear the mask bit
            // for any edited value so the override is not replaced by the default.
            val isDefaultOverload = instruction.name.endsWith("\$default") &&
                arguments.size >= 3 &&
                arguments[arguments.size - 2].sort == Type.INT &&
                arguments.last().descriptor == "Ljava/lang/Object;"
            val effectiveSize = if (isDefaultOverload) arguments.size - 2 else arguments.size
            val edits = instruction.modifierEdits(arguments, effectiveSize)
            if (edits.isEmpty()) return@forEach
            instrumentCallsite(
                sourceFile = sourceFile,
                sourceLine = sourceLine,
                category = "Modifier",
                method = method,
                instruction = instruction,
                arguments = arguments,
                composerLocal = composerSlot,
                edits = edits,
                defaultMaskIndex = if (isDefaultOverload) arguments.size - 2 else null,
                // Extension receiver (Modifier) is not counted in the Kotlin default mask.
                defaultMaskBitOffset = 1
            )
        }
    }

    private fun instrumentCallsite(
        sourceFile: String,
        sourceLine: Int,
        category: String,
        method: MethodNode,
        instruction: MethodInsnNode,
        arguments: Array<Type>,
        composerArgument: Int? = null,
        composerLocal: Int? = null,
        edits: List<CallsiteEdit>,
        defaultMaskIndex: Int? = null,
        defaultMaskBitOffset: Int = 0
    ) {
        // Never call a resolver whose JVM signature doesn't match the argument type
        // (would crash at runtime with NoSuchMethodError).
        @Suppress("NAME_SHADOWING")
        val edits = edits.filter { edit ->
            arguments.getOrNull(edit.argumentIndex)?.descriptor == RESOLVER_DESCRIPTORS[edit.resolver]
        }
        if (edits.isEmpty()) return
        val slots = IntArray(arguments.size)
        val replacement = InsnList()
        arguments.indices.reversed().forEach { index ->
            val type = arguments[index]
            val slot = method.maxLocals
            method.maxLocals += type.size
            slots[index] = slot
            replacement.add(VarInsnNode(type.getOpcode(Opcodes.ISTORE), slot))
        }
        val composerSlot = composerArgument?.let { slots[it] } ?: requireNotNull(composerLocal)

        edits.forEach { edit ->
            val type = arguments[edit.argumentIndex]
            val key = "$sourceFile#$sourceLine:$category:${edit.parameterName}"
            replacement.add(LdcInsnNode(key))
            replacement.add(VarInsnNode(Opcodes.ALOAD, composerSlot))
            replacement.add(VarInsnNode(type.getOpcode(Opcodes.ILOAD), slots[edit.argumentIndex]))
            replacement.add(
                MethodInsnNode(
                    Opcodes.INVOKESTATIC,
                    REGISTRY_OWNER,
                    edit.resolver,
                    "(Ljava/lang/String;$COMPOSER_DESCRIPTOR${type.descriptor})${type.descriptor}",
                    false
                )
            )
            replacement.add(VarInsnNode(type.getOpcode(Opcodes.ISTORE), slots[edit.argumentIndex]))

            val maskBit = edit.argumentIndex - defaultMaskBitOffset
            if (defaultMaskIndex != null && edit.argumentIndex > 0 && maskBit in 0 until Int.SIZE_BITS) {
                replacement.add(LdcInsnNode(key))
                replacement.add(VarInsnNode(Opcodes.ALOAD, composerSlot))
                replacement.add(VarInsnNode(Opcodes.ILOAD, slots[defaultMaskIndex]))
                replacement.add(LdcInsnNode(maskBit))
                replacement.add(
                    MethodInsnNode(
                        Opcodes.INVOKESTATIC,
                        REGISTRY_OWNER,
                        "overrideDefaultMask",
                        "(Ljava/lang/String;$COMPOSER_DESCRIPTOR" + "II)I",
                        false
                    )
                )
                replacement.add(VarInsnNode(Opcodes.ISTORE, slots[defaultMaskIndex]))
            }
        }

        if (composerArgument != null) {
            (composerArgument + 1 until (defaultMaskIndex ?: arguments.size))
                .filter { arguments[it].sort == Type.INT }
                .forEach { index ->
                    replacement.add(org.objectweb.asm.tree.InsnNode(Opcodes.ICONST_0))
                    replacement.add(VarInsnNode(Opcodes.ISTORE, slots[index]))
                }
        }
        arguments.indices.forEach { index ->
            val type = arguments[index]
            replacement.add(VarInsnNode(type.getOpcode(Opcodes.ILOAD), slots[index]))
        }
        method.instructions.insertBefore(instruction, replacement)
    }

    private fun MethodInsnNode.modifierEdits(arguments: Array<Type>, effectiveSize: Int): List<CallsiteEdit> {
        if (opcode != Opcodes.INVOKESTATIC) return emptyList()
        return when {
            owner.endsWith("/PaddingKt") && name.startsWith("padding-") -> when (effectiveSize) {
                2 -> listOf(CallsiteEdit(1, "padding", "resolveDp"))
                3 -> listOf(
                    CallsiteEdit(1, "horizontalPadding", "resolveDp"),
                    CallsiteEdit(2, "verticalPadding", "resolveDp")
                )
                5 -> listOf("startPadding", "topPadding", "endPadding", "bottomPadding")
                    .mapIndexed { index, parameter -> CallsiteEdit(index + 1, parameter, "resolveDp") }
                else -> emptyList()
            }
            owner.endsWith("/SizeKt") && name.startsWith("height-") ->
                listOf(CallsiteEdit(1, "height", "resolveDp"))
            owner.endsWith("/SizeKt") && name.startsWith("width-") ->
                listOf(CallsiteEdit(1, "width", "resolveDp"))
            owner.endsWith("/SizeKt") && name.startsWith("size-") -> when (effectiveSize) {
                2 -> listOf(CallsiteEdit(1, "size", "resolveDp"))
                3 -> listOf(
                    CallsiteEdit(1, "width", "resolveDp"),
                    CallsiteEdit(2, "height", "resolveDp")
                )
                else -> emptyList()
            }
            owner.endsWith("/OffsetKt") && name.startsWith("offset-") && effectiveSize == 3 ->
                listOf(CallsiteEdit(1, "offsetX", "resolveDp"), CallsiteEdit(2, "offsetY", "resolveDp"))
            owner.endsWith("/AlphaKt") && name == "alpha" ->
                listOf(CallsiteEdit(1, "alpha", "resolveFloat"))
            owner.endsWith("/BackgroundKt") && name.startsWith("background-") ->
                listOf(CallsiteEdit(1, "backgroundColor", "resolveColor"))
            owner.endsWith("/BorderKt") && name.startsWith("border-") ->
                listOf(CallsiteEdit(1, "borderWidth", "resolveDp"), CallsiteEdit(2, "borderColor", "resolveColor"))
            owner.endsWith("/RoundedCornerShapeKt") && name.startsWith("RoundedCornerShape-") &&
                effectiveSize == 1 && arguments[0].sort == Type.FLOAT ->
                listOf(CallsiteEdit(0, "cornerRadius", "resolveDp"))
            else -> emptyList()
        }.filter { edit -> edit.argumentIndex in 0 until effectiveSize }
    }

    private fun MethodInsnNode.isMaterialTextCall(): Boolean =
        opcode == Opcodes.INVOKESTATIC &&
            owner == "androidx/compose/material3/TextKt" &&
            name.startsWith("Text-")

    private fun MethodNode.isComposable(): Boolean =
        (visibleAnnotations.orEmpty() + invisibleAnnotations.orEmpty())
            .any { it.desc == COMPOSABLE_ANNOTATION }

    private fun String.isGeneratedBridge(): Boolean =
        startsWith("access\$") || contains("\$lambda\$") || this == "invoke"

    private fun argumentSlots(access: Int, arguments: Array<Type>): IntArray {
        var slot = if (access and Opcodes.ACC_STATIC == 0) 1 else 0
        return IntArray(arguments.size) { index ->
            val current = slot
            slot += arguments[index].size
            current
        }
    }

    private fun resolverFor(type: Type): String? = when (type.descriptor) {
        "Ljava/lang/String;" -> "resolveString"
        "Z" -> "resolveBoolean"
        "I" -> "resolveInt"
        "J" -> "resolveLong"
        "F" -> "resolveFloat"
        "D" -> "resolveDouble"
        else -> null
    }

    private companion object {
        const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
        const val COMPOSABLE_ANNOTATION = "Landroidx/compose/runtime/Composable;"
        const val REGISTRY_OWNER =
            "com/phonepe/appandroid/lens/feature/layoutinspector/ComposeLiveValueRegistry"
        const val STATE_NAMES_OWNER =
            "com/phonepe/appandroid/lens/feature/statewatcher/ComposeStateNames"
        /** Locals that are never interesting state (strings, boxed values, composer, modifiers). */
        val UNNAMED_LOCAL_TYPES = setOf(
            "Ljava/lang/String;", "Ljava/lang/Object;", "Ljava/lang/Integer;", "Ljava/lang/Long;",
            "Ljava/lang/Boolean;", "Ljava/lang/Float;", "Ljava/lang/Double;",
            COMPOSER_DESCRIPTOR, "Landroidx/compose/ui/Modifier;",
            "Landroidx/compose/runtime/ScopeUpdateScope;", "Landroidx/compose/runtime/RecomposeScope;"
        )
        /**
         * Lens itself (avoid instrumenting the registry/inspector) and third-party libraries.
         * Instrumentation scope is ALL so app sub-modules are covered too.
         */
        val EXCLUDED_PACKAGE_PREFIXES = listOf(
            "com.phonepe.appandroid.lens.",
            "androidx.",
            "android.",
            "kotlin.",
            "kotlinx.",
            "java.",
            "javax.",
            "com.google.",
            "org.jetbrains.",
            "org.intellij.",
            "io.ktor.",
            "okhttp3.",
            "okio.",
            "dagger.",
            "hilt_aggregated_deps."
        )
        /** Exact JVM argument descriptor each ComposeLiveValueRegistry resolver accepts. */
        val RESOLVER_DESCRIPTORS = mapOf(
            "resolveString" to "Ljava/lang/String;",
            "resolveBoolean" to "Z",
            "resolveInt" to "I",
            "resolveLong" to "J",
            "resolveFloat" to "F",
            "resolveDouble" to "D",
            "resolveDp" to "F",
            "resolveColor" to "J",
            "resolveTextUnit" to "J"
        )
    }

    private data class CallsiteEdit(
        val argumentIndex: Int,
        val parameterName: String,
        val resolver: String
    )
}
