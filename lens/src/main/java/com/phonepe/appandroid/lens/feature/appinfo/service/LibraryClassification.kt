package com.phonepe.appandroid.lens.feature.appinfo.service

internal data class LibraryClassification(val category: String, val displayName: String)

private data class PackageRule(
    val prefix: String,
    val category: String,
    val displayName: (String) -> String
)

private fun suffixName(pkg: String, prefix: String, label: String): String {
    val suffix = pkg.removePrefix(prefix).split(".").first().replaceFirstChar { it.uppercase() }
    return "$label $suffix"
}

// More specific prefixes must precede the general package rules.
private val packageRules = listOf(
    PackageRule("androidx.compose", "Compose") { suffixName(it, "androidx.compose.", "Compose") },
    PackageRule("androidx.room", "Database") { suffixName(it, "androidx.", "AndroidX") },
    PackageRule("androidx.", "AndroidX") {
        "AndroidX " + it.removePrefix("androidx.").split(".")
            .joinToString(" ") { part -> part.replaceFirstChar { c -> c.uppercase() } }
    },
    PackageRule("kotlinx.coroutines", "Async") { "Kotlin Coroutines" },
    PackageRule("kotlinx.serialization", "Serialization") { "Kotlin Serialization" },
    PackageRule("kotlinx.", "Kotlin") { suffixName(it, "kotlinx.", "Kotlin") },
    PackageRule("kotlin.", "Kotlin") { suffixName(it, "kotlin.", "Kotlin") },
    PackageRule("org.jetbrains.kotlin", "Kotlin") { suffixName(it, "org.jetbrains.", "").trim() },
    PackageRule("com.google.firebase.", "Firebase") { suffixName(it, "com.google.firebase.", "Firebase") },
    PackageRule("com.google.android.material", "Google") { "Material Design" },
    PackageRule("com.google.dagger", "DI") { "Dagger/Hilt" },
    PackageRule("com.google.gson", "Serialization") { "Gson" },
    PackageRule("com.google.", "Google") { suffixName(it, "com.google.", "Google") },
    PackageRule("com.squareup.okhttp", "Networking") { "OkHttp" },
    PackageRule("com.squareup.retrofit", "Networking") { "Retrofit" },
    PackageRule("com.squareup.moshi", "Serialization") { "Moshi" },
    PackageRule("com.squareup.", "Other") { suffixName(it, "com.squareup.", "").trim() },
    PackageRule("io.ktor", "Networking") { suffixName(it, "io.ktor.", "Ktor") },
    PackageRule("com.github.bumptech.glide", "Image") { "Glide" },
    PackageRule("io.coil", "Image") { "Coil" },
    PackageRule("coil", "Image") { "Coil" },
    PackageRule("javax.inject", "DI") { "Javax Inject" },
    PackageRule("org.koin", "DI") { "Koin" },
    PackageRule("dagger.", "DI") { "Dagger" },
    PackageRule("io.realm", "Database") { "Realm" },
    PackageRule("io.reactivex", "Async") { "RxJava" },
    PackageRule("org.jetbrains.", "Other") { suffixName(it, "org.jetbrains.", "").trim() }
)

internal fun classifyLibraryPackage(pkg: String): LibraryClassification {
    val rule = packageRules.firstOrNull { pkg.startsWith(it.prefix) }
    return if (rule == null) {
        LibraryClassification("Other", pkg.split(".").lastOrNull()?.replaceFirstChar { it.uppercase() } ?: pkg)
    } else {
        LibraryClassification(rule.category, rule.displayName(pkg))
    }
}
