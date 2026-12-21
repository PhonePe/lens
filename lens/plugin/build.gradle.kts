import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `java-gradle-plugin`
    kotlin("jvm")
    `maven-publish`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
    compileOnly(libs.android.gradle.api)
    implementation("org.ow2.asm:asm-tree:9.7")
}

gradlePlugin {
    plugins {
        create("lensSourcePlugin") {
            id = "com.phonepe.lens.source"
            implementationClass = "com.phonepe.lens.gradle.LensSourcePlugin"
            displayName = "Lens Plugin"
            description = "Instruments debug builds so Lens Layout Inspector can live-edit Compose values"
        }
    }
}

