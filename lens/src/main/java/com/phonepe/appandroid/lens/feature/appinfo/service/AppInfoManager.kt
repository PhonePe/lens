package com.phonepe.appandroid.lens.feature.appinfo.service

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.StatFs
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.appinfo.model.AppDetails
import com.phonepe.appandroid.lens.feature.appinfo.model.AppInfoReport
import com.phonepe.appandroid.lens.feature.appinfo.model.ComponentDetails
import com.phonepe.appandroid.lens.feature.appinfo.model.ComponentReport
import com.phonepe.appandroid.lens.feature.appinfo.model.DeviceDetails
import com.phonepe.appandroid.lens.feature.appinfo.model.LibraryDetails
import com.phonepe.appandroid.lens.feature.appinfo.model.LibraryReport
import com.phonepe.appandroid.lens.feature.appinfo.model.MemoryDetails
import com.phonepe.appandroid.lens.feature.appinfo.model.NativeLibraryDetails
import com.phonepe.appandroid.lens.feature.appinfo.model.NativeLibraryReport
import com.phonepe.appandroid.lens.feature.appinfo.model.PermissionDetails
import com.phonepe.appandroid.lens.feature.appinfo.model.PermissionReport
import dalvik.system.DexFile
import java.io.File
import java.util.zip.ZipFile

/**
 * Collects comprehensive app info at runtime.
 * Detects libraries using META-INF/pom.properties or DEX file scanning as fallback.
 */
internal object AppInfoManager {

    private const val TAG = "AppInfo"

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        bytes < 1024L * 1024 * 1024 -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
        else -> "${"%.2f".format(bytes / (1024.0 * 1024.0 * 1024.0))} GB"
    }

    private fun getDensityBucket(dpi: Int): String = when {
        dpi <= 120 -> "ldpi"
        dpi <= 160 -> "mdpi"
        dpi <= 240 -> "hdpi"
        dpi <= 320 -> "xhdpi"
        dpi <= 480 -> "xxhdpi"
        else -> "xxxhdpi"
    }

    @Suppress("DEPRECATION")
    private fun isDangerousPermission(pm: PackageManager, permission: String): Boolean? =
        try {
            val info = pm.getPermissionInfo(permission, 0)
            isDangerousProtectionLevel(info.protectionLevel)
        } catch (error: PackageManager.NameNotFoundException) {
            Log.w(TAG, "Permission metadata not found for $permission: ${error.message}")
            null
        }

    private fun categorizeLibrary(groupId: String, artifactId: String): String = when {
        groupId.startsWith("androidx.") -> "AndroidX"
        groupId.startsWith("org.jetbrains.kotlin") -> "Kotlin"
        groupId.contains("compose") || artifactId.contains("compose") -> "Compose"
        groupId.contains("dagger") || groupId.contains("hilt") -> "DI"
        groupId.contains("retrofit") || groupId.contains("okhttp") || groupId.contains("ktor") -> "Networking"
        groupId.contains("room") || groupId.contains("sqlite") -> "Database"
        groupId.contains("firebase") -> "Firebase"
        groupId.contains("google") -> "Google"
        groupId.contains("coil") || groupId.contains("glide") || groupId.contains("picasso") -> "Image"
        groupId.contains("coroutines") || groupId.contains("rxjava") -> "Async"
        groupId.contains("protobuf") || groupId.contains("gson") || groupId.contains("moshi") -> "Serialization"
        else -> "Other"
    }

    fun getAppInfo(context: Context): AppDetails {
        val pm = context.packageManager
        val packageName = context.packageName
        val packageInfo = pm.getPackageInfo(packageName, 0)
        val appInfo = context.applicationInfo
        val apkFile = File(appInfo.sourceDir)
        return AppDetails(
            packageName = packageName,
            appName = pm.getApplicationLabel(appInfo).toString(),
            versionName = packageInfo.versionName ?: "unknown",
            versionCode = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else @Suppress("DEPRECATION") packageInfo.versionCode.toLong(),
            targetSdk = appInfo.targetSdkVersion,
            minSdk = if (Build.VERSION.SDK_INT >= 24) appInfo.minSdkVersion else null,
            compileSdk = if (Build.VERSION.SDK_INT >= 31) appInfo.compileSdkVersion.takeIf { it > 0 } else null,
            installTime = packageInfo.firstInstallTime,
            lastUpdateTime = packageInfo.lastUpdateTime,
            isDebuggable = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0,
            processName = appInfo.processName,
            dataDir = appInfo.dataDir,
            sourceDir = appInfo.sourceDir,
            nativeLibraryDir = appInfo.nativeLibraryDir,
            apkSizeBytes = apkFile.length(),
            apkSize = formatBytes(apkFile.length())
        )
    }

    fun getDeviceInfo(context: Context): DeviceDetails {
        val dm = context.resources.displayMetrics
        return DeviceDetails(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            device = Build.DEVICE,
            brand = Build.BRAND,
            androidVersion = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            buildType = Build.TYPE,
            hardware = Build.HARDWARE,
            screenWidthPx = dm.widthPixels,
            screenHeightPx = dm.heightPixels,
            density = dm.density,
            densityDpi = dm.densityDpi,
            densityBucket = getDensityBucket(dm.densityDpi),
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            cpuCores = Runtime.getRuntime().availableProcessors()
        )
    }

    fun getMemoryInfo(context: Context): MemoryDetails {
        val runtime = Runtime.getRuntime()
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val heapUsed = runtime.totalMemory() - runtime.freeMemory()
        val heapMax = runtime.maxMemory()
        val stat = StatFs(Environment.getDataDirectory().path)
        return MemoryDetails(
            heapUsed = formatBytes(heapUsed),
            heapMax = formatBytes(heapMax),
            heapFree = formatBytes(heapMax - heapUsed),
            heapUsagePercent = (heapUsed * 100 / heapMax).toInt(),
            nativeHeapAllocated = formatBytes(Debug.getNativeHeapAllocatedSize()),
            nativeHeapSize = formatBytes(Debug.getNativeHeapSize()),
            totalRam = formatBytes(memInfo.totalMem),
            availableRam = formatBytes(memInfo.availMem),
            lowMemory = memInfo.lowMemory,
            totalStorage = formatBytes(stat.blockSizeLong * stat.blockCountLong),
            freeStorage = formatBytes(stat.blockSizeLong * stat.availableBlocksLong)
        )
    }

    fun getPermissions(context: Context): PermissionReport {
        val pm = context.packageManager
        val packageInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val declared = packageInfo.requestedPermissions ?: emptyArray()
        val permissions = declared.mapIndexed { index, permission ->
            val flags = packageInfo.requestedPermissionsFlags?.get(index) ?: 0
            PermissionDetails(
                name = permission,
                shortName = permission.substringAfterLast('.'),
                granted = flags and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0,
                isDangerous = isDangerousPermission(pm, permission)
            )
        }
        return PermissionReport(total = permissions.size, permissions = permissions)
    }

    @Suppress("DEPRECATION")
    fun getComponents(context: Context): ComponentReport {
        val pm = context.packageManager
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS
        val pi = pm.getPackageInfo(context.packageName, flags)
        val activities = pi.activities.orEmpty().map {
            ComponentDetails(it.name.substringAfterLast('.'), it.name, it.exported)
        }
        val services = pi.services.orEmpty().map {
            ComponentDetails(it.name.substringAfterLast('.'), it.name, it.exported)
        }
        val receivers = pi.receivers.orEmpty().map {
            ComponentDetails(it.name.substringAfterLast('.'), it.name, it.exported)
        }
        val providers = pi.providers.orEmpty().map {
            ComponentDetails(
                name = it.name.substringAfterLast('.'),
                fullName = it.name,
                exported = it.exported,
                authority = it.authority.orEmpty()
            )
        }
        return ComponentReport(
            activityCount = activities.size,
            activities = activities,
            serviceCount = services.size,
            services = services,
            receiverCount = receivers.size,
            receivers = receivers,
            providerCount = providers.size,
            providers = providers
        )
    }

    fun getLibraries(context: Context): LibraryReport {
        val libraries = mutableListOf<LibraryDetails>()

        // Method 1: Try META-INF/pom.properties (works for older builds)
        try {
            ZipFile(context.applicationInfo.sourceDir).use { zipFile ->
                zipFile.entries().asSequence()
                .filter { it.name.startsWith("META-INF/") && it.name.endsWith("pom.properties") }
                .forEach { entry ->
                    try {
                        val props = java.util.Properties()
                        zipFile.getInputStream(entry).use { props.load(it) }
                        val groupId = props.getProperty("groupId", "")
                        val artifactId = props.getProperty("artifactId", "")
                        val version = props.getProperty("version", "")
                        if (groupId.isNotBlank() && artifactId.isNotBlank()) {
                            libraries.add(
                                LibraryDetails(
                                    groupId = groupId,
                                    artifactId = artifactId,
                                    version = version,
                                    coordinate = "$groupId:$artifactId:$version",
                                    category = categorizeLibrary(groupId, artifactId)
                                )
                            )
                        }
                    } catch (error: Exception) {
                        Log.w(TAG, "Error reading ${entry.name}: ${error.message}")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error scanning pom.properties: ${e.message}")
        }

        // Method 2: If pom.properties found nothing, scan DEX files for library packages
        if (libraries.isEmpty()) {
            try {
                libraries.addAll(scanLibrariesFromDex(context))
            } catch (e: Exception) {
                Log.e(TAG, "Error scanning DEX for libraries: ${e.message}")
            }
        }

        return buildLibraryReport(libraries)
    }

    /**
     * Scans DEX files at runtime to discover libraries by their package names.
     * This is a fallback when pom.properties are not available in the APK.
     */
    @Suppress("DEPRECATION")
    private fun scanLibrariesFromDex(context: Context): List<LibraryDetails> {
        val classNames = mutableListOf<String>()
        val hostPackage = context.packageName

        // First, extract version info from META-INF/*.version files (AGP generates these)
        val versionMap = extractVersionFiles(context)

        // Load all class names from DEX
        try {
            collectDexClasses(DexFile(context.packageCodePath), classNames)
        } catch (e: Exception) {
            Log.w(TAG, "DexFile primary method failed: ${e.message}")
            try {
                val apkFile = File(context.packageCodePath)
                if (apkFile.exists()) {
                    collectDexClasses(DexFile(apkFile), classNames)
                }
            } catch (e2: Exception) {
                Log.e(TAG, "DexFile fallback method also failed: ${e2.message}")
            }
        }

        // Also scan split APKs (App Bundles)
        context.applicationInfo.splitSourceDirs?.forEach { splitPath ->
            try {
                collectDexClasses(DexFile(splitPath), classNames)
            } catch (error: Exception) {
                Log.w(TAG, "Error scanning split DEX $splitPath: ${error.message}")
            }

        }

        // Group classes by library package (skip inner classes for grouping)
        val packageGroups: Map<String, List<String>> = classNames
            .distinct()
            .filter { it.contains(".") && !it.contains("$") }
            .groupBy { className: String -> getLibraryPackage(className) }
            .filter { entry ->
                val pkg = entry.key
                val classes = entry.value
                pkg.isNotEmpty() &&
                    classes.size >= 3 &&
                    !pkg.startsWith(hostPackage) &&
                    !isSystemPackage(pkg)
            }

        return packageGroups.map { entry ->
            val pkg = entry.key
            val classes = entry.value
            val classification = classifyLibraryPackage(pkg)
            val category = classification.category
            val displayName = classification.displayName
            val version = resolveVersion(pkg, classes, versionMap)
            LibraryDetails(
                groupId = pkg,
                artifactId = displayName,
                version = version,
                coordinate = "$pkg ($displayName)",
                category = category,
                classCount = classes.size
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun collectDexClasses(dexFile: DexFile, destination: MutableList<String>) {
        try {
            val entries = dexFile.entries()
            while (entries.hasMoreElements()) {
                destination.add(entries.nextElement())
            }
        } finally {
            dexFile.close()
        }
    }

    /**
     * Extracts version information from META-INF version files in the APK.
     * AGP generates files like "META-INF/androidx.activity_activity-compose.version"
     * containing the version string for each library artifact.
     */
    private fun extractVersionFiles(context: Context): Map<String, String> {
        val versionMap = mutableMapOf<String, String>()
        try {
            ZipFile(context.applicationInfo.sourceDir).use { zipFile ->
                zipFile.entries().asSequence()
                .filter { it.name.startsWith("META-INF/") && it.name.endsWith(".version") }
                .forEach { entry ->
                    try {
                        val version = zipFile.getInputStream(entry).bufferedReader().use { it.readText().trim() }
                        if (version.isNotBlank()) {
                            val fileName = entry.name.removePrefix("META-INF/").removeSuffix(".version")
                            versionMap[fileName] = version

                            val underscoreIdx = fileName.indexOf('_')
                            if (underscoreIdx > 0) {
                                val groupPart = fileName.substring(0, underscoreIdx)
                                if (groupPart !in versionMap) {
                                    versionMap[groupPart] = version
                                }

                                val artifactPart = fileName.substring(underscoreIdx + 1)
                                versionMap["$groupPart:$artifactPart"] = version
                            }
                        }
                    } catch (error: Exception) {
                        Log.w(TAG, "Error reading ${entry.name}: ${error.message}")
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error reading META-INF version files: ${e.message}")
        }

        // Also try reading version from MANIFEST.MF entries
        try {
            ZipFile(context.applicationInfo.sourceDir).use { zipFile ->
                zipFile.entries().asSequence()
                .filter { it.name == "META-INF/MANIFEST.MF" }
                .forEach { entry ->
                    try {
                        val manifest = zipFile.getInputStream(entry).use { java.util.jar.Manifest(it) }
                        manifest.entries.forEach { (name, attrs) ->
                            val implVersion = attrs.getValue("Implementation-Version")
                            if (!implVersion.isNullOrBlank()) {
                                versionMap[name] = implVersion
                            }
                        }
                    } catch (error: Exception) {
                        Log.w(TAG, "Error reading ${entry.name}: ${error.message}")
                    }
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "Error reading APK manifest: ${error.message}")
        }

        return versionMap
    }

    /**
     * Resolves library version using multiple strategies.
     */
    private fun resolveVersion(
        packageName: String,
        classes: List<String>,
        versionMap: Map<String, String>
    ): String {
        val versionFromMeta = findVersionInMap(packageName, versionMap)
        if (versionFromMeta.isNotBlank()) return versionFromMeta

        val versionFromDex = findVersionFromDex(packageName, classes)
        if (versionFromDex.isNotBlank()) return versionFromDex

        return ""
    }

    /**
     * Matches a package name against the version map from META-INF files.
     */
    private fun findVersionInMap(packageName: String, versionMap: Map<String, String>): String {
        versionMap[packageName]?.let { return it }

        if (packageName.startsWith("androidx.")) {
            val parts = packageName.removePrefix("androidx.").split(".")
            if (parts.size >= 2) {
                val group = "androidx.${parts[0]}"
                val artifact = "${parts[0]}-${parts.drop(1).joinToString("-")}"
                versionMap["$group:$artifact"]?.let { return it }
                versionMap["${group}_$artifact"]?.let { return it }
            }
            if (parts.isNotEmpty()) {
                val groupPrefix = "androidx.${parts[0]}"
                versionMap[groupPrefix]?.let { return it }
            }
        }

        for ((key, value) in versionMap) {
            val normalizedKey = key.replace('_', '.').replace('-', '.')
            if (normalizedKey.startsWith(packageName) || packageName.startsWith(normalizedKey.split(":").first())) {
                return value
            }
        }

        return ""
    }

    private fun getLibraryPackage(className: String): String {
        val parts = className.split(".")
        if (parts.size < 2) return ""
        return when {
            className.startsWith("androidx.") ->
                if (parts.size >= 3) parts.take(3).joinToString(".") else parts.take(2).joinToString(".")
            className.startsWith("kotlin.") || className.startsWith("kotlinx.") ->
                if (parts.size >= 2) parts.take(2).joinToString(".") else parts[0]
            className.startsWith("com.google.") ->
                if (parts.size >= 4) parts.take(4).joinToString(".") else parts.take(3).joinToString(".")
            className.startsWith("com.squareup.") -> parts.take(3).joinToString(".")
            className.startsWith("org.jetbrains.") ->
                if (parts.size >= 3) parts.take(3).joinToString(".") else parts.take(2).joinToString(".")
            className.startsWith("io.ktor.") ->
                if (parts.size >= 3) parts.take(3).joinToString(".") else parts.take(2).joinToString(".")
            else -> when {
                parts.size >= 3 -> parts.take(3).joinToString(".")
                parts.size >= 2 -> parts.take(2).joinToString(".")
                else -> parts[0]
            }
        }
    }

    private fun isSystemPackage(pkg: String): Boolean {
        return pkg.startsWith("android.") ||
            pkg.startsWith("java.") ||
            (pkg.startsWith("javax.") && !pkg.startsWith("javax.inject")) ||
            pkg.startsWith("sun.") ||
            pkg.startsWith("com.android.internal") ||
            pkg.startsWith("dalvik.") ||
            pkg.startsWith("libcore.")
    }

    private fun findVersionFromDex(packageName: String, classes: List<String>): String {
        val buildConfigClass = classes.find { it.endsWith(".BuildConfig") }
        if (buildConfigClass != null) {
            try {
                val clazz = Class.forName(buildConfigClass)
                try {
                    val version = clazz.getField("VERSION_NAME").get(null) as? String
                    if (!version.isNullOrBlank()) return version
                } catch (_: Exception) {
                    // ignore
                }
                try {
                    val version = clazz.getField("VERSION").get(null)?.toString()
                    if (!version.isNullOrBlank()) return version
                } catch (_: Exception) {
                    // ignore
                }
            } catch (_: Exception) {
                // ignore
            }
        }

        for (versionClassName in listOf("$packageName.BuildConfig", "$packageName.Version")) {
            try {
                val clazz = Class.forName(versionClassName)
                for (fieldName in listOf("VERSION_NAME", "VERSION", "LIBRARY_VERSION")) {
                    try {
                        val value = clazz.getField(fieldName).get(null)?.toString()
                        if (!value.isNullOrBlank() && value != "null") return value
                    } catch (_: Exception) {
                        // ignore
                    }
                }
            } catch (_: Exception) {
                // ignore
            }
        }

        return ""
    }

    fun getNativeLibraries(context: Context): NativeLibraryReport {
        val libraries = mutableListOf<NativeLibraryDetails>()
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        if (nativeDir.exists()) {
            nativeDir.listFiles()?.forEach {
                libraries.add(NativeLibraryDetails(it.name, formatBytes(it.length())))
            }
        }
        return NativeLibraryReport(count = libraries.size, libraries = libraries)
    }

    fun getFullReport(context: Context): AppInfoReport = AppInfoReport(
        app = getAppInfo(context),
        device = getDeviceInfo(context),
        memory = getMemoryInfo(context),
        permissions = getPermissions(context),
        components = getComponents(context),
        libraries = getLibraries(context),
        nativeLibraries = getNativeLibraries(context)
    )
}
