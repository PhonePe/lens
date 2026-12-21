plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.phonepe.appandroid.lens.demo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.phonepe.appandroid.lens.demo"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = project.version.toString()
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enable = false }
}

dependencies {
    debugImplementation(project(":lens"))
}
