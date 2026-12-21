package com.phonepe.lens.gradle

import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationScope
import com.android.build.api.variant.AndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Lens Gradle Plugin
 *
 * Enables Layout Inspector live editing of Compose values in debug builds.
 * The plugin routes Compose literals (Text arguments, Modifier sizes, colours,
 * composable parameters) through `ComposeLiveValueRegistry` using AGP bytecode
 * instrumentation, so no source changes are needed in the app.
 *
 * Usage:
 * ```
 * plugins {
 *     id("com.phonepe.lens.source")
 * }
 * ```
 *
 * Only debuggable variants are instrumented; release builds are untouched.
 */
class LensSourcePlugin : Plugin<Project> {

    override fun apply(project: Project) {
        project.plugins.withId("com.android.application") {
            val components = project.extensions.getByType(AndroidComponentsExtension::class.java)
            components.onVariants(components.selector().all()) { variant ->
                if (variant.debuggable) {
                    variant.instrumentation.transformClassesWith(
                        LensComposeClassVisitorFactory::class.java,
                        InstrumentationScope.ALL
                    ) { }
                    variant.instrumentation.setAsmFramesComputationMode(
                        FramesComputationMode.COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS
                    )
                }
            }
        }
    }
}

