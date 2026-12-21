package com.phonepe.appandroid.lens.feature.stresslab.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
internal data class StressLabAction(
    val success: Boolean,
    val message: String,
    val heapBefore: Long? = null,
    val heapAfter: Long? = null,
    val freedBytes: Long? = null
)

@Serializable
internal data class StressLabSnapshot(
    val process: StressLabProcess,
    val activityCount: Int,
    val tasks: List<StressLabTask>,
    val processDeath: JsonElement,
    val timeline: List<StressLabEvent>
)

@Serializable
internal data class StressLabProcess(
    val pid: Int, val startedAt: Long, val uptimeMs: Long, val heapUsedBytes: Long, val heapMaxBytes: Long
)

@Serializable
internal data class StressLabTask(val taskId: Int, val activities: List<StressLabActivity>)

@Serializable
internal data class StressLabActivity(
    val id: Int,
    val name: String,
    val fullName: String,
    val state: String,
    val isTop: Boolean,
    val isTaskRoot: Boolean,
    val restored: Boolean,
    val createdAt: Long,
    val savedState: SavedStateMeasurement?
)

@Serializable
internal data class StressLabEvent(val at: Long, val source: String, val event: String, val detail: String, val kind: String)

@Serializable
internal data class SavedStateMeasurement(
    val bytes: Int, val keyCount: Int, val entries: List<SavedStateEntry>? = null, val at: Long? = null
)

@Serializable
internal data class SavedStateEntry(val key: String, val bytes: Int, val children: List<SavedStateEntry>? = null)
