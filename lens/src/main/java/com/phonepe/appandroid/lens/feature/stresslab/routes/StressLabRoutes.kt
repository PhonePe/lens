package com.phonepe.appandroid.lens.feature.stresslab.routes

import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.core.routing.MessageResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.stresslab.model.StressLabAction
import com.phonepe.appandroid.lens.feature.stresslab.service.StressLabManager
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** API routes for the Stress Lab feature. */
internal fun Route.configureStressLabRoutes(manager: StressLabManager) {

    get("/api/stresslab/state") {
        call.respondStressLab("Load state", statusForResult = { HttpStatusCode.OK }) {
            manager.snapshot()
        }
    }

    post("/api/stresslab/timeline/clear") {
        call.respondStressLab("Clear timeline") { manager.clearTimeline() }
    }

    // ---- Back stack ----

    post("/api/stresslab/activity/finish") {
        call.respondStressLab("Finish activity") {
            manager.finish(call.body().requiredInt("id"))
        }
    }

    post("/api/stresslab/activity/recreate") {
        call.respondStressLab("Recreate activity") {
            manager.recreate(call.body().requiredInt("id"))
        }
    }

    post("/api/stresslab/activity/pop-to") {
        call.respondStressLab("Pop activity stack") {
            manager.popTo(call.body().requiredInt("id"))
        }
    }

    // ---- Process ----

    post("/api/stresslab/process/death") {
        call.respondStressLab("Simulate process death") { manager.simulateProcessDeath() }
    }

    post("/api/stresslab/process/kill") {
        call.respondStressLab("Kill process") { manager.killNow() }
    }

    post("/api/stresslab/process/dismiss") {
        call.respondStressLab("Dismiss process death result") { manager.dismissProcessDeathResult() }
    }

    // ---- Memory ----

    post("/api/stresslab/memory/trim") {
        call.respondStressLab("Trim memory") {
            val level = call.body().requiredEnum("level", STRESS_LAB_MEMORY_LEVELS)
            withContext(Dispatchers.IO) { manager.trimMemory(level) }
        }
    }

    // ---- Failure drills ----

    post("/api/stresslab/crash") {
        call.respondStressLab("Schedule crash") {
            val thread = call.body().requiredEnum("thread", STRESS_LAB_CRASH_THREADS)
            manager.crash(thread)
        }
    }

    post("/api/stresslab/anr") {
        call.respondStressLab("Schedule main-thread stall") {
            val seconds = call.body().requiredInt("seconds", 1..15)
            manager.stallMainThread(seconds)
        }
    }
}

internal val STRESS_LAB_MEMORY_LEVELS = setOf(
    "running_moderate",
    "running_low",
    "running_critical",
    "ui_hidden",
    "background",
    "moderate",
    "complete",
    "low_memory"
)
internal val STRESS_LAB_CRASH_THREADS = setOf("main", "background")

internal class StressLabRequestException : IllegalArgumentException()

private suspend fun ApplicationCall.body(): JsonObject {
    val text = try {
        receiveText()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        throw StressLabRequestException()
    }
    return parseStressLabBody(text)
}

internal fun parseStressLabBody(text: String): JsonObject = try {
    LensJson.decodeFromString(text)
} catch (_: SerializationException) {
    throw StressLabRequestException()
}

internal fun requiredStressLabString(name: String, rawValue: Any?): String {
    val value = rawValue as? String
    if (value.isNullOrBlank()) throw StressLabRequestException()
    return value
}

private fun JsonObject.number(name: String): Double? =
    (this[name] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull

private fun JsonObject.requiredInt(name: String): Int = requiredStressLabInt(name, number(name))

internal fun requiredStressLabInt(name: String, rawValue: Any?): Int {
    val value = rawValue as? Number ?: throw StressLabRequestException()
    val longValue = value.toLong()
    if (value.toDouble() != longValue.toDouble() || longValue !in Int.MIN_VALUE..Int.MAX_VALUE) {
        throw StressLabRequestException()
    }
    return longValue.toInt()
}

private fun JsonObject.requiredInt(name: String, allowed: IntRange): Int =
    requiredStressLabInt(name, number(name), allowed)

private fun JsonObject.requiredEnum(name: String, allowed: Set<String>): String {
    val value = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
    return requiredStressLabEnum(name, value, allowed)
}

internal fun requiredStressLabInt(name: String, rawValue: Any?, allowed: IntRange): Int {
    val value = requiredStressLabInt(name, rawValue)
    if (value !in allowed) throw StressLabRequestException()
    return value
}

internal fun requiredStressLabEnum(name: String, rawValue: Any?, allowed: Set<String>): String {
    val value = requiredStressLabString(name, rawValue)
    if (value !in allowed) throw StressLabRequestException()
    return value
}

private suspend fun ApplicationCall.respondStressLab(
    action: String,
    block: suspend () -> StressLabAction
) = respondStressLab(action, { stressLabResultStatus(it.success, it.message) }) { block() }

private suspend inline fun <reified T> ApplicationCall.respondStressLab(
    action: String,
    statusForResult: (T) -> HttpStatusCode,
    block: () -> T
) {
    try {
        val result = block()
        respondLensJson(result, statusForResult(result))
    } catch (e: CancellationException) {
        throw e
    } catch (_: StressLabRequestException) {
        respondLensJson(MessageResponse(false, "Invalid request"), HttpStatusCode.BadRequest)
    } catch (e: Exception) {
        Log.e("StressLabRoutes", "$action failed", e)
        respondLensJson(MessageResponse(false, "Unable to complete Stress Lab action"), HttpStatusCode.InternalServerError)
    }
}

internal fun stressLabResultStatus(success: Boolean, message: String): HttpStatusCode {
    if (success) return HttpStatusCode.OK
    return when {
        message == "Activity is no longer alive" -> HttpStatusCode.NotFound
        message.contains("already on top", ignoreCase = true) -> HttpStatusCode.BadRequest
        message.startsWith("Unknown level") -> HttpStatusCode.BadRequest
        else -> HttpStatusCode.InternalServerError
    }
}
