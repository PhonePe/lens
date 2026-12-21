package com.phonepe.appandroid.lens.feature.interceptor.routes

import com.phonepe.appandroid.lens.feature.interceptor.InterceptorHistoryEntry
import kotlinx.serialization.Serializable

@Serializable
internal data class InterceptorStatus(val mockModeEnabled: Boolean, val totalRules: Int, val activeRules: Int)

@Serializable
internal data class MockModeResponse(val success: Boolean, val mockModeEnabled: Boolean)

@Serializable
internal data class RuleCreatedResponse(val success: Boolean, val ruleId: String)

@Serializable
internal data class RuleImportResponse(val success: Boolean, val count: Int)

@Serializable
internal data class RecordingResponse(val success: Boolean, val recordingEnabled: Boolean)

@Serializable
internal data class InterceptorHistoryStats(
    val totalCount: Int,
    val methodCounts: Map<String, Int>,
    val ruleHitCounts: Map<String, Int>,
    val recordingEnabled: Boolean
)

@Serializable
internal data class InterceptorHistoryResponse(
    val id: String,
    val timestamp: Long,
    val formattedTime: String,
    val formattedDate: String,
    val method: String,
    val url: String,
    val host: String,
    val path: String,
    val ruleId: String,
    val ruleName: String,
    val responseCode: Int,
    val responseMessage: String,
    val delayMs: Long,
    val durationMs: Long,
    val requestHeaders: Map<String, String>? = null,
    val requestBody: String? = null,
    val responseHeaders: Map<String, String>? = null,
    val responseBody: String? = null
)

internal fun InterceptorHistoryEntry.toResponse(includeDetails: Boolean = false) =
    InterceptorHistoryResponse(
        id, timestamp, formattedTime, formattedDate, method, url, host, path, ruleId, ruleName,
        responseCode, responseMessage, delayMs, durationMs,
        requestHeaders = if (includeDetails) requestHeaders else null,
        requestBody = if (includeDetails) requestBody.orEmpty() else null,
        responseHeaders = if (includeDetails) responseHeaders else null,
        responseBody = if (includeDetails) responseBody else null
    )
