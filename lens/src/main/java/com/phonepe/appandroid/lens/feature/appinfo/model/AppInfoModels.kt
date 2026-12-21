package com.phonepe.appandroid.lens.feature.appinfo.model

import kotlinx.serialization.Serializable

@Serializable
internal data class AppDetails(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val targetSdk: Int,
    val minSdk: Int?,
    val compileSdk: Int?,
    val installTime: Long,
    val lastUpdateTime: Long,
    val isDebuggable: Boolean,
    val processName: String,
    val dataDir: String,
    val sourceDir: String,
    val nativeLibraryDir: String,
    val apkSizeBytes: Long,
    val apkSize: String
)

@Serializable
internal data class DeviceDetails(
    val manufacturer: String,
    val model: String,
    val device: String,
    val brand: String,
    val androidVersion: String,
    val apiLevel: Int,
    val buildType: String,
    val hardware: String,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val density: Float,
    val densityDpi: Int,
    val densityBucket: String,
    val supportedAbis: List<String>,
    val cpuCores: Int
)

@Serializable
internal data class MemoryDetails(
    val heapUsed: String,
    val heapMax: String,
    val heapFree: String,
    val heapUsagePercent: Int,
    val nativeHeapAllocated: String,
    val nativeHeapSize: String,
    val totalRam: String,
    val availableRam: String,
    val lowMemory: Boolean,
    val totalStorage: String,
    val freeStorage: String
)

@Serializable
internal data class PermissionDetails(
    val name: String,
    val shortName: String,
    val granted: Boolean,
    val isDangerous: Boolean?
)

@Serializable
internal data class PermissionReport(
    val total: Int,
    val permissions: List<PermissionDetails>
)

@Serializable
internal data class ComponentDetails(
    val name: String,
    val fullName: String,
    val exported: Boolean,
    val authority: String? = null
)

@Serializable
internal data class ComponentReport(
    val activityCount: Int,
    val activities: List<ComponentDetails>,
    val serviceCount: Int,
    val services: List<ComponentDetails>,
    val receiverCount: Int,
    val receivers: List<ComponentDetails>,
    val providerCount: Int,
    val providers: List<ComponentDetails>
)

@Serializable
internal data class LibraryDetails(
    val groupId: String,
    val artifactId: String,
    val version: String,
    val coordinate: String,
    val category: String,
    val classCount: Int? = null
)

@Serializable
internal data class LibraryReport(
    val count: Int,
    val libraries: List<LibraryDetails>
)

@Serializable
internal data class NativeLibraryDetails(
    val name: String,
    val size: String
)

@Serializable
internal data class NativeLibraryReport(
    val count: Int,
    val libraries: List<NativeLibraryDetails>
)

@Serializable
internal data class AppInfoReport(
    val app: AppDetails,
    val device: DeviceDetails,
    val memory: MemoryDetails,
    val permissions: PermissionReport,
    val components: ComponentReport,
    val libraries: LibraryReport,
    val nativeLibraries: NativeLibraryReport,
    val timestamp: Long = System.currentTimeMillis()
)
