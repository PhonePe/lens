package com.phonepe.appandroid.lens.feature.interceptor

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.regex.Pattern
import com.phonepe.appandroid.lens.core.api.Lens
import com.phonepe.appandroid.lens.core.logging.LensLogger
import com.phonepe.appandroid.lens.feature.interceptor.service.InterceptorHistoryService
import kotlinx.serialization.Serializable

class NetworkInterceptorManager {

    companion object {
        private const val PREFS_NAME = "network_interceptor_prefs"
        private const val KEY_MOCK_RULES = "mock_rules"
        private const val KEY_MOCK_MODE_ENABLED = "mock_mode_enabled"

        internal fun validateRule(rule: MockRule) {
            require(rule.urlPattern.isNotBlank()) { "urlPattern is required" }
        }

        internal fun resolveMockModeEnabled(hasSavedState: Boolean, savedState: Boolean): Boolean =
            if (hasSavedState) savedState else true
    }

    val history = InterceptorHistoryService()

    private val gson = Gson()
    private var mockRules: MutableList<MockRule> = mutableListOf()
    private var mockModeEnabled = false
    private var isInitialized = false

    @Serializable
    data class MockRule(
        val id: String = java.util.UUID.randomUUID().toString(),
        val name: String,
        val enabled: Boolean = true,
        val method: String,
        val urlPattern: String,
        val isRegex: Boolean = false,
        val responseCode: Int = 200,
        val responseMessage: String = "OK",
        val responseHeaders: Map<String, String> = emptyMap(),
        val responseBody: String = "",
        val delayMs: Long = 0,
        val createdAt: Long = System.currentTimeMillis(),
        val updatedAt: Long = System.currentTimeMillis()
    )

    @Synchronized
    fun initialize(context: Context) {
        if (isInitialized) return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        loadRules(prefs)

        mockModeEnabled = resolveMockModeEnabled(
            hasSavedState = prefs.contains(KEY_MOCK_MODE_ENABLED),
            savedState = prefs.getBoolean(KEY_MOCK_MODE_ENABLED, true)
        )
        if (!prefs.contains(KEY_MOCK_MODE_ENABLED)) {
            prefs.edit().putBoolean(KEY_MOCK_MODE_ENABLED, true).apply()
        }

        history.initialize(context)
        isInitialized = true
    }

    @Synchronized
    fun isMockModeEnabled(): Boolean = mockModeEnabled

    @Synchronized
    fun setMockModeEnabled(context: Context, enabled: Boolean) {
        mockModeEnabled = enabled
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_MOCK_MODE_ENABLED, enabled).apply()
    }

    @Synchronized
    fun getAllRules(): List<MockRule> = mockRules.toList()

    @Synchronized
    fun addRule(context: Context, rule: MockRule) {
        validateRule(rule)
        mockRules.add(rule)
        saveRules(context)
    }

    @Synchronized
    fun updateRule(context: Context, ruleId: String, updatedRule: MockRule) {
        updateRuleIfExists(context, ruleId, updatedRule)
    }

    @Synchronized
    internal fun updateRuleIfExists(context: Context, ruleId: String, updatedRule: MockRule): Boolean {
        validateRule(updatedRule)
        val index = mockRules.indexOfFirst { it.id == ruleId }
        if (index != -1) {
            mockRules[index] = updatedRule.copy(
                id = ruleId,
                updatedAt = System.currentTimeMillis()
            )
            saveRules(context)
            return true
        }
        return false
    }

    @Synchronized
    fun deleteRule(context: Context, ruleId: String) {
        deleteRuleIfExists(context, ruleId)
    }

    @Synchronized
    internal fun deleteRuleIfExists(context: Context, ruleId: String): Boolean {
        val removed = mockRules.removeAll { it.id == ruleId }
        if (!removed) return false
        saveRules(context)
        return true
    }

    @Synchronized
    fun toggleRule(context: Context, ruleId: String, enabled: Boolean) {
        toggleRuleIfExists(context, ruleId, enabled)
    }

    @Synchronized
    internal fun toggleRuleIfExists(context: Context, ruleId: String, enabled: Boolean): Boolean {
        val index = mockRules.indexOfFirst { it.id == ruleId }
        if (index != -1) {
            mockRules[index] = mockRules[index].copy(
                enabled = enabled,
                updatedAt = System.currentTimeMillis()
            )
            saveRules(context)
            return true
        }
        return false
    }

    @Synchronized
    fun clearAllRules(context: Context) {
        mockRules.clear()
        saveRules(context)
    }

    private fun loadRules(prefs: SharedPreferences) {
        val json = prefs.getString(KEY_MOCK_RULES, null)
        if (json != null) {
            try {
                val type = object : TypeToken<List<MockRule>>() {}.type
                mockRules = gson.fromJson(json, type)
            } catch (e: Exception) {
                LensLogger.e("NetworkInterceptorManager", "Failed to parse stored mock rules", e)
                mockRules = mutableListOf()
            }
        }
    }

    @Synchronized
    private fun saveRules(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = gson.toJson(mockRules)
        prefs.edit().putString(KEY_MOCK_RULES, json).apply()
    }

    @Synchronized
    fun findMatchingRule(request: Request): MockRule? {
        val url = request.url.toString()
        val method = request.method

        if (!mockModeEnabled) return null

        val enabledRules = mockRules.filter { it.enabled }

        enabledRules.forEach { rule ->
            val methodMatch = rule.method.uppercase() == "ANY" || rule.method.uppercase() == method.uppercase()

            if (methodMatch) {
                val urlMatch = if (rule.urlPattern.isBlank()) {
                    false
                } else if (rule.isRegex) {
                    try {
                        Pattern.compile(rule.urlPattern).matcher(url).find()
                    } catch (e: Exception) {
                        false
                    }
                } else {
                    url.contains(rule.urlPattern, ignoreCase = true)
                }

                if (urlMatch) return rule
            }
        }

        return null
    }

    fun createMockResponse(request: Request, rule: MockRule): Response {
        if (rule.delayMs > 0) {
            Thread.sleep(rule.delayMs)
        }

        val responseBuilder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(rule.responseCode)
            .message(rule.responseMessage)

        rule.responseHeaders.forEach { (key, value) ->
            responseBuilder.addHeader(key, value)
        }

        if (!rule.responseHeaders.containsKey("Content-Type")) {
            responseBuilder.addHeader("Content-Type", "application/json")
        }

        val contentType = rule.responseHeaders["Content-Type"]?.toMediaType()
            ?: "application/json".toMediaType()
        val body = rule.responseBody.toResponseBody(contentType)
        responseBuilder.body(body)

        return responseBuilder.build()
    }
}

/**
 * Network Mock Interceptor
 *
 * IMPORTANT: For mock functionality to work, this interceptor MUST be added as an APPLICATION INTERCEPTOR.
 *
 * Correct Usage:
 *   .addInterceptor(NetworkMockInterceptor(context))  ✅
 *
 * Incorrect Usage (will disable mocking):
 *   .addNetworkInterceptor(NetworkMockInterceptor(context))  ❌
 */
class NetworkMockInterceptor @JvmOverloads constructor(
    context: Context,
    private val manager: NetworkInterceptorManager = Lens.networkInterceptorManager,
    private val workflowInterceptor: WorkflowInterceptor? = null
) : Interceptor {
    private val context = context.applicationContext ?: context

    init {
        manager.initialize(this.context)
        workflowInterceptor?.initialize(this.context)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val startTime = System.currentTimeMillis()

        if (!manager.isMockModeEnabled()) {
            // Mock mode is off — proceed normally
            return chain.proceed(request)
        }

        // Workflows take priority — check them first (if registered)
        val workflowResponse = workflowInterceptor?.findMatchingResponse(request)
        if (workflowResponse != null) {
            return workflowResponse
        }

        // Fall back to regular mock rules
        val matchingRule = manager.findMatchingRule(request)

        return if (matchingRule != null) {
            val mockResponse = manager.createMockResponse(request, matchingRule)
            val durationMs = System.currentTimeMillis() - startTime

            // Record to Interceptor History (only intercepted/eaten requests)
            recordInterception(request, mockResponse, matchingRule, durationMs)

            mockResponse
        } else {
            chain.proceed(request)
        }
    }

    private fun recordInterception(
        request: Request,
        response: Response,
        rule: NetworkInterceptorManager.MockRule,
        durationMs: Long
    ) {
        try {
            manager.history.recordInterception(
                context = context,
                request = request,
                response = response,
                rule = rule,
                durationMs = durationMs
            )
        } catch (e: Exception) {
            LensLogger.e("NetworkMockInterceptor", "Failed to record intercepted response", e)
        }
    }
}

/**
 * Interface for workflow-based response interception.
 * Implement this in your app module to integrate workflow mock responses.
 */
interface WorkflowInterceptor {
    fun initialize(context: Context)
    fun findMatchingResponse(request: Request): Response?
}
