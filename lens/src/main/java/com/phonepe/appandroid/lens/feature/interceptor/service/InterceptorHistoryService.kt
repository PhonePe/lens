package com.phonepe.appandroid.lens.feature.interceptor.service

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.phonepe.appandroid.lens.core.logging.LensLogger
import com.phonepe.appandroid.lens.feature.interceptor.InterceptorHistoryEntry
import com.phonepe.appandroid.lens.feature.interceptor.NetworkInterceptorManager
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType
import okio.Buffer

internal const val INTERCEPTOR_HISTORY_MAX_CAPTURE_BYTES = 64L * 1024L
private const val NON_TEXT_BODY_MARKER = "[body omitted: non-text content]"
private const val UNKNOWN_BODY_MARKER = "[body omitted: unknown or streaming content length]"
private const val OVERSIZED_BODY_MARKER = "[body omitted: exceeds 65536 bytes]"
private const val TRUNCATED_BODY_MARKER = "\n[truncated after 65536 bytes]"

/**
 * Service that records and persists a history of all API requests that were
 * intercepted ("eaten") by the Network Interceptor mock rules.
 *
 * History is saved to SharedPreferences so it survives app restarts.
 */
class InterceptorHistoryService {

    private companion object {
        const val PREFS_NAME = "network_interceptor_history"
        const val KEY_HISTORY = "interceptor_history"
        const val DEFAULT_MAX_ENTRIES = 200
    }

    private val gson = Gson()
    private val history = mutableListOf<InterceptorHistoryEntry>()
    private var maxEntries = DEFAULT_MAX_ENTRIES
    private var isRecording = true

    @Synchronized
    fun initialize(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        loadHistory(prefs)
    }

    @Synchronized
    fun setRecordingEnabled(enabled: Boolean) {
        isRecording = enabled
    }

    @Synchronized
    fun isRecordingEnabled(): Boolean = isRecording

    @Synchronized
    fun setMaxEntries(max: Int) {
        maxEntries = max.coerceAtLeast(10)
        synchronized(history) { trimHistory() }
    }

    /**
     * Record an interception event — when a mock rule matched and "ate" a request.
     */
    @Synchronized
    fun recordInterception(
        context: Context,
        request: Request,
        response: Response,
        rule: NetworkInterceptorManager.MockRule,
        durationMs: Long
    ) {
        if (!isRecording) return

        val requestHeaders = mutableMapOf<String, String>()
        request.headers.forEach { requestHeaders[it.first] = it.second }

        val responseHeaders = mutableMapOf<String, String>()
        response.headers.forEach { responseHeaders[it.first] = it.second }

        val entry = InterceptorHistoryEntry(
            method = request.method,
            url = request.url.toString(),
            requestHeaders = requestHeaders,
            requestBody = captureRequestBody(request),
            ruleId = rule.id,
            ruleName = rule.name,
            responseCode = response.code,
            responseMessage = response.message,
            responseHeaders = responseHeaders,
            responseBody = captureResponseBody(response),
            delayMs = rule.delayMs,
            durationMs = durationMs
        )

        synchronized(history) {
            history.add(0, entry)
            trimHistory()
        }

        saveHistory(context)
    }

    fun getAllHistory(): List<InterceptorHistoryEntry> {
        return synchronized(history) {
            history.toList()
        }
    }

    fun getFilteredHistory(
        searchQuery: String? = null,
        methodFilter: String? = null,
        ruleIdFilter: String? = null
    ): List<InterceptorHistoryEntry> {
        var result = getAllHistory()

        searchQuery?.takeIf { it.isNotBlank() }?.let { query ->
            val lowerQuery = query.lowercase()
            result = result.filter {
                it.url.lowercase().contains(lowerQuery) ||
                it.method.lowercase().contains(lowerQuery) ||
                it.ruleName.lowercase().contains(lowerQuery) ||
                it.responseBody.lowercase().contains(lowerQuery)
            }
        }

        methodFilter?.takeIf { it.isNotBlank() && it != "ALL" }?.let { method ->
            result = result.filter { it.method.equals(method, ignoreCase = true) }
        }

        ruleIdFilter?.takeIf { it.isNotBlank() }?.let { ruleId ->
            result = result.filter { it.ruleId == ruleId }
        }

        return result
    }

    fun getHistoryById(id: String): InterceptorHistoryEntry? {
        return synchronized(history) {
            history.find { it.id == id }
        }
    }

    @Synchronized
    fun clearHistory(context: Context) {
        synchronized(history) {
            history.clear()
        }
        saveHistory(context)
    }

    /**
     * Add a mock history entry directly (for testing/demo purposes).
     */
    @Synchronized
    fun addMockHistoryEntry(context: Context, entry: InterceptorHistoryEntry) {
        synchronized(history) {
            history.add(0, entry)
            trimHistory()
        }
        saveHistory(context)
    }

    @Synchronized
    fun getHistoryCount(): Int {
        return synchronized(history) {
            history.size
        }
    }

    @Synchronized
    fun getHistoryCountForRule(ruleId: String): Int {
        return synchronized(history) {
            history.count { it.ruleId == ruleId }
        }
    }

    @Synchronized
    fun getMethodCounts(): Map<String, Int> {
        return synchronized(history) {
            history.groupingBy { it.method.uppercase() }.eachCount()
        }
    }

    @Synchronized
    fun getRuleHitCounts(): Map<String, Int> {
        return synchronized(history) {
            history.groupingBy { it.ruleId }.eachCount()
        }
    }

    private fun loadHistory(prefs: SharedPreferences) {
        val json = prefs.getString(KEY_HISTORY, null)
        if (json != null) {
            try {
                val type = object : TypeToken<List<InterceptorHistoryEntry>>() {}.type
                val loaded = gson.fromJson<List<InterceptorHistoryEntry>>(json, type)
                synchronized(history) {
                    history.clear()
                    history.addAll(loaded)
                    trimHistory()
                }
            } catch (e: Exception) {
                LensLogger.e("InterceptorHistoryService", "Failed to parse stored history", e)
                synchronized(history) { history.clear() }
            }
        }
    }

    private fun saveHistory(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val toSave: List<InterceptorHistoryEntry>
        synchronized(history) {
            toSave = history.toList()
        }
        val json = gson.toJson(toSave)
        prefs.edit().putString(KEY_HISTORY, json).apply()
    }

    private fun trimHistory() {
        while (history.size > maxEntries) {
            history.removeAt(history.size - 1)
        }
    }
}

internal fun captureResponseBody(response: Response): String {
    val body = response.body ?: return ""
    val contentType = body.contentType()
    if (!isTextContent(contentType)) return NON_TEXT_BODY_MARKER

    val bytes = response.peekBody(INTERCEPTOR_HISTORY_MAX_CAPTURE_BYTES + 1).bytes()
    val maxBytes = INTERCEPTOR_HISTORY_MAX_CAPTURE_BYTES.toInt()
    val captured = bytes.copyOfRange(0, minOf(bytes.size, maxBytes))
        .toString(contentType?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
    return if (bytes.size > maxBytes) captured + TRUNCATED_BODY_MARKER else captured
}

internal fun captureRequestBody(request: Request): String? = request.body?.let { body ->
    try {
        if (!isTextContent(body.contentType())) return@let NON_TEXT_BODY_MARKER
        if (body.isOneShot() || body.isDuplex()) {
            return@let UNKNOWN_BODY_MARKER
        }
        val contentLength = body.contentLength()
        if (contentLength < 0) return@let UNKNOWN_BODY_MARKER
        if (contentLength > INTERCEPTOR_HISTORY_MAX_CAPTURE_BYTES) {
            return@let OVERSIZED_BODY_MARKER
        }
        val buffer = Buffer()
        body.writeTo(buffer)
        if (buffer.size > INTERCEPTOR_HISTORY_MAX_CAPTURE_BYTES) {
            return@let buffer.readUtf8(INTERCEPTOR_HISTORY_MAX_CAPTURE_BYTES) + TRUNCATED_BODY_MARKER
        }
        buffer.readUtf8()
    } catch (e: Exception) {
        throw IllegalStateException("Unable to capture intercepted request body", e)
    }
}

private fun isTextContent(contentType: MediaType?): Boolean {
    val type = contentType?.type ?: return false
    val subtype = contentType.subtype
    return type == "text" ||
        subtype == "json" ||
        subtype.endsWith("+json") ||
        subtype == "xml" ||
        subtype.endsWith("+xml") ||
        subtype == "x-www-form-urlencoded" ||
        subtype == "javascript"
}
