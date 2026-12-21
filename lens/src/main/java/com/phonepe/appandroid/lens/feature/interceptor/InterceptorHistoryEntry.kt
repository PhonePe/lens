package com.phonepe.appandroid.lens.feature.interceptor

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Data model representing a single interception event — when the Network Interceptor
 * "ate" (intercepted) a real API request and served a mock response instead.
 */
data class InterceptorHistoryEntry(
    val id: String = java.util.UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val method: String,
    val url: String,
    val requestHeaders: Map<String, String> = emptyMap(),
    val requestBody: String? = null,
    val ruleId: String,
    val ruleName: String,
    val responseCode: Int,
    val responseMessage: String,
    val responseHeaders: Map<String, String> = emptyMap(),
    val responseBody: String = "",
    val delayMs: Long = 0,
    val durationMs: Long = 0
) {
    val formattedTime: String
        get() = try {
            val sdf = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.getDefault())
            sdf.format(java.util.Date(timestamp))
        } catch (e: Exception) {
            "Unknown"
        }

    val formattedDate: String
        get() = try {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
            sdf.format(java.util.Date(timestamp))
        } catch (e: Exception) {
            "Unknown"
        }

    val host: String
        get() = try {
            url.toHttpUrlOrNull()?.host ?: url
        } catch (e: Exception) {
            url
        }

    val path: String
        get() = try {
            url.toHttpUrlOrNull()?.encodedPath ?: url
        } catch (e: Exception) {
            url
        }
}
