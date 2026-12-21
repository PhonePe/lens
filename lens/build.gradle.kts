import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
    `maven-publish`
}

android {
    namespace = "com.phonepe.appandroid.lens"
    compileSdk = 35

    defaultConfig {
        minSdk = 23
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "VERSION", "\"${project.version}\"")
    }

    buildTypes {
        debug {}
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

afterEvaluate {
    publishing.publications.create<MavenPublication>("release") {
        from(components["release"])
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

val webBundle by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val prepareWebAssets by tasks.registering(Sync::class) {
    from(webBundle)
    into(layout.buildDirectory.dir("generated/lensWebAssets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addStaticSourceDirectory(prepareWebAssets.get().destinationDir.path)
    }
}
tasks.named("preBuild") { dependsOn(prepareWebAssets) }

dependencies {
    webBundle(project(path = ":lens-web", configuration = "webBundle"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // Compose + Core
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.ui.tooling.data)

    implementation(libs.gson)
    implementation(libs.kotlinx.serialization.json)
    api("com.squareup.okhttp3:okhttp:4.12.0")

    // Lifecycle and Navigation
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.fragment.ktx)

    // Ktor Server (core Lens server functionality)
    api(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    api(libs.ktor.server.html.builder)

    // DataStore
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.datastore.core)

    // QR Code generation
    implementation("com.google.zxing:core:3.5.3")

    testImplementation(libs.junit)
}
