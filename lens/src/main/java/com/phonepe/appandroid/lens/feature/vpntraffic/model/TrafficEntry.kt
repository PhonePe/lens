package com.phonepe.appandroid.lens.feature.vpntraffic.model

import kotlinx.serialization.Serializable

@Serializable
internal data class TrafficEntryResponse(
    val id: Long,
    val sessionId: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val durationMs: Long,
    val protocol: String,
    val method: String,
    val host: String,
    val port: Int,
    val path: String,
    val queryString: String,
    val fullUrl: String,
    val requestSizeBytes: Long,
    val responseCode: Int,
    val responseMessage: String,
    val responseSizeBytes: Long,
    val totalBytes: Long,
    val sourceHint: String,
    val isComplete: Boolean,
    val requestHeaders: Map<String, String>? = null,
    val requestBody: String? = null,
    val responseHeaders: Map<String, String>? = null,
    val responseBody: String? = null
)

/**
 * Represents one captured network transaction (request + optional response).
 *
 * Populated in two phases:
 *   Phase 1 – outbound packet seen: host, method, path, requestHeaders, requestBody, startTime
 *   Phase 2 – response received: responseCode, responseHeaders, responseBody, endTime
 */
internal data class TrafficEntry(
    val id: Long,
    /** UUID of the app session that captured this entry. Empty string for legacy entries. */
    val sessionId: String = "",
    val startTimeMs: Long,
    var endTimeMs: Long = 0L,

    /** HTTP | HTTPS | DNS | TCP */
    val protocol: String,

    /** GET, POST, etc. Null for non-HTTP. */
    val method: String? = null,
    val host: String,
    val port: Int,
    val path: String? = null,
    val queryString: String? = null,

    val requestHeaders: Map<String, String> = emptyMap(),
    val requestBody: String? = null,
    var requestSizeBytes: Long = 0L,

    var responseCode: Int? = null,
    var responseMessage: String? = null,
    var responseHeaders: Map<String, String> = emptyMap(),
    var responseBody: String? = null,
    var responseSizeBytes: Long = 0L,

    /** Source: SDK/library that made the call (best-effort via DNS/host heuristics) */
    val sourceHint: String? = null,

    var isComplete: Boolean = false
) {
    val durationMs: Long get() = if (endTimeMs > 0) endTimeMs - startTimeMs else 0L
    val fullUrl: String get() = buildString {
        append(if (protocol == "HTTPS") "https" else "http")
        append("://")
        append(host)
        if ((protocol == "HTTPS" && port != 443) || (protocol == "HTTP" && port != 80)) {
            append(":$port")
        }
        append(path ?: "/")
        if (!queryString.isNullOrBlank()) append("?$queryString")
    }

    fun toResponse(includeDetails: Boolean = false) = TrafficEntryResponse(
        id, sessionId, startTimeMs, endTimeMs, durationMs, protocol, method.orEmpty(), host, port,
        path ?: "/", queryString.orEmpty(), fullUrl, requestSizeBytes, responseCode ?: 0,
        responseMessage.orEmpty(), responseSizeBytes, requestSizeBytes + responseSizeBytes,
        sourceHint ?: guessSource(host), isComplete,
        requestHeaders = if (includeDetails) requestHeaders else null,
        requestBody = if (includeDetails) requestBody.orEmpty() else null,
        responseHeaders = if (includeDetails) responseHeaders else null,
        responseBody = if (includeDetails) responseBody.orEmpty() else null
    )

    companion object {
        /** Best-effort SDK identification from hostname */
        fun guessSource(host: String): String = when {
            host.contains("google") || host.contains("gstatic") || host.contains("googleapis") -> "Google SDK"
            host.contains("firebase") || host.contains("firebaseio") -> "Firebase"
            host.contains("facebook") || host.contains("fbcdn") -> "Facebook SDK"
            host.contains("adjust") -> "Adjust"
            host.contains("appsflyer") -> "AppsFlyer"
            host.contains("mixpanel") -> "Mixpanel"
            host.contains("segment") -> "Segment"
            host.contains("amplitude") -> "Amplitude"
            host.contains("sentry") -> "Sentry"
            host.contains("crashlytics") -> "Crashlytics"
            host.contains("clevertap") -> "CleverTap"
            host.contains("moengage") -> "MoEngage"
            host.contains("braze") || host.contains("appboy") -> "Braze"
            host.contains("chartboost") -> "Chartboost"
            host.contains("mopub") || host.contains("applovin") -> "Ad SDK"
            host.contains("doubleclick") || host.contains("admob") -> "Google Ads"
            else -> "App"
        }
    }
}

internal enum class TrafficProtocol { HTTP, HTTPS, DNS, TCP }
