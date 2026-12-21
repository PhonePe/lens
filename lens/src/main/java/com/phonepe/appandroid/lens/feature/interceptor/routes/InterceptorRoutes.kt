package com.phonepe.appandroid.lens.feature.interceptor.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.routing.ErrorResponse
import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.interceptor.NetworkInterceptorManager
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

internal fun Route.configureInterceptorRoutes(context: Context, manager: NetworkInterceptorManager) {
    val history = manager.history

    get("/api/interceptor/status") {
        val rules = manager.getAllRules()
        call.respondLensJson(InterceptorStatus(manager.isMockModeEnabled(), rules.size, rules.count { it.enabled }))
    }

    post("/api/interceptor/toggle") {
        try {
            val enabled = call.receiveParameters().booleanParameter("enabled", false)
            manager.setMockModeEnabled(context, enabled)
            call.respondLensJson(MockModeResponse(true, enabled))
        } catch (e: Exception) {
            call.respondInvalidRuleOperation(e.message ?: "Invalid toggle value")
        }
    }

    get("/api/interceptor/rules") {
        call.respondLensJson(manager.getAllRules())
    }

    post("/api/interceptor/rule") {
        try {
            val rule = parseMockRule(call.receiveParameters())
            manager.addRule(context, rule)
            call.respondLensJson(RuleCreatedResponse(true, rule.id))
        } catch (e: Exception) {
            call.respondInvalidRuleOperation(e.message ?: "Invalid rule")
        }
    }

    put("/api/interceptor/rule/{id}") {
        val ruleId = call.parameters["id"].orEmpty()
        try {
            val rule = parseMockRule(call.receiveParameters())
            call.respondRuleOperation(manager.updateRuleIfExists(context, ruleId, rule))
        } catch (e: Exception) {
            call.respondInvalidRuleOperation(e.message ?: "Invalid rule")
        }
    }

    delete("/api/interceptor/rule/{id}") {
        call.respondRuleOperation(manager.deleteRuleIfExists(context, call.parameters["id"].orEmpty()))
    }

    post("/api/interceptor/rule/{id}/toggle") {
        val ruleId = call.parameters["id"].orEmpty()
        try {
            val enabled = call.receiveParameters().booleanParameter("enabled", false)
            call.respondRuleOperation(manager.toggleRuleIfExists(context, ruleId, enabled))
        } catch (e: Exception) {
            call.respondInvalidRuleOperation(e.message ?: "Invalid toggle value")
        }
    }

    post("/api/interceptor/rules/clear") {
        manager.clearAllRules(context)
        call.respondLensJson(OperationResponse(true))
    }

    post("/api/interceptor/rules/import") {
        try {
            val rules = parseImportedRules(call.receiveText())
            rules.forEach { manager.addRule(context, it) }
            call.respondLensJson(RuleImportResponse(true, rules.size))
        } catch (e: Exception) {
            call.respondInvalidRuleOperation(e.message ?: "Unknown error")
        }
    }

    get("/api/interceptor/history") {
        val query = call.request.queryParameters
        val entries = history.getFilteredHistory(query["search"], query["method"], query["ruleId"])
        call.respondLensJson(entries.map { it.toResponse() })
    }

    get("/api/interceptor/history/{id}") {
        val entry = history.getHistoryById(call.parameters["id"].orEmpty())
        if (entry != null) {
            call.respondLensJson(entry.toResponse(includeDetails = true))
        } else {
            call.respondLensJson(ErrorResponse("Not found"), HttpStatusCode.NotFound)
        }
    }

    post("/api/interceptor/history/clear") {
        history.clearHistory(context)
        call.respondLensJson(OperationResponse(true))
    }

    get("/api/interceptor/history/stats") {
        call.respondLensJson(
            InterceptorHistoryStats(
                history.getHistoryCount(), history.getMethodCounts(), history.getRuleHitCounts(),
                history.isRecordingEnabled()
            )
        )
    }

    post("/api/interceptor/history/recording") {
        val enabled = call.receiveParameters()["enabled"]?.toBoolean() ?: true
        history.setRecordingEnabled(enabled)
        call.respondLensJson(RecordingResponse(true, enabled))
    }
}

private suspend fun ApplicationCall.respondRuleOperation(success: Boolean) {
    if (success) {
        respondLensJson(OperationResponse(true))
    } else {
        respondLensJson(OperationResponse(false, "Rule not found"), HttpStatusCode.NotFound)
    }
}

private suspend fun ApplicationCall.respondInvalidRuleOperation(error: String) {
    respondLensJson(OperationResponse(false, error), HttpStatusCode.BadRequest)
}

private fun parseMockRule(params: Parameters): NetworkInterceptorManager.MockRule =
    NetworkInterceptorManager.MockRule(
        name = params["name"] ?: "Unnamed Rule",
        enabled = params.booleanParameter("enabled", true),
        method = params["method"] ?: "GET",
        urlPattern = params["urlPattern"].orEmpty(),
        isRegex = params.booleanParameter("isRegex", false),
        responseCode = params["responseCode"]?.let {
            it.toIntOrNull() ?: throw IllegalArgumentException("Invalid responseCode")
        } ?: 200,
        responseMessage = params["responseMessage"] ?: "OK",
        responseHeaders = parseRuleJson(params["responseHeaders"] ?: "{}").jsonObject.headerValues(),
        responseBody = params["responseBody"].orEmpty(),
        delayMs = params["delayMs"]?.let {
            it.toLongOrNull() ?: throw IllegalArgumentException("Invalid delayMs")
        } ?: 0
    ).also(NetworkInterceptorManager::validateRule)

internal fun parseImportedRules(text: String): List<NetworkInterceptorManager.MockRule> =
    parseRuleJson(text).jsonArray.map { element ->
        val rule = element.jsonObject
        val headers = rule["responseHeaders"]?.let {
            require(it is JsonObject) { "responseHeaders must be an object" }
            it.headerValues()
        }.orEmpty()
        NetworkInterceptorManager.MockRule(
            name = rule.optionalString("name", "Imported Rule"),
            enabled = rule.optionalBoolean("enabled", true),
            method = rule.optionalString("method", "GET"),
            urlPattern = rule.optionalString("urlPattern", ""),
            isRegex = rule.optionalBoolean("isRegex", false),
            responseCode = rule.optionalNumber("responseCode", 200).also {
                require(it in Int.MIN_VALUE..Int.MAX_VALUE) { "responseCode is out of range" }
            }.toInt(),
            responseMessage = rule.optionalString("responseMessage", "OK"),
            responseHeaders = headers,
            responseBody = rule.optionalString("responseBody", ""),
            delayMs = rule.optionalNumber("delayMs", 0)
        ).also(NetworkInterceptorManager::validateRule)
    }

private fun parseRuleJson(text: String): JsonElement = try {
    LensJson.parseToJsonElement(text)
} catch (e: SerializationException) {
    throw IllegalArgumentException("Invalid JSON request", e)
}

private fun JsonObject.headerValues(): Map<String, String> = mapValues { (_, value) ->
    require(value is JsonPrimitive && value.isString) { "Response header values must be strings" }
    value.content
}

private fun Parameters.booleanParameter(name: String, default: Boolean): Boolean =
    this[name]?.let { value ->
        when {
            value.equals("true", ignoreCase = true) -> true
            value.equals("false", ignoreCase = true) -> false
            else -> throw IllegalArgumentException("Invalid $name")
        }
    } ?: default

private fun JsonObject.optionalString(name: String, default: String): String {
    val value = this[name] ?: return default
    require(value is JsonPrimitive && value.isString) { "$name must be a string" }
    return value.content
}

private fun JsonObject.optionalBoolean(name: String, default: Boolean): Boolean {
    val value = this[name] ?: return default
    return (value as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
        ?: throw IllegalArgumentException("$name must be a boolean")
}

private fun JsonObject.optionalNumber(name: String, default: Long): Long {
    val value = this[name] ?: return default
    val number = (value as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
        ?: throw IllegalArgumentException("$name must be a number")
    require(number.isFinite() && number % 1.0 == 0.0 && number in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) {
        "$name must be an integer"
    }
    return number.toLong()
}
