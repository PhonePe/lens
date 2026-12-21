package com.phonepe.appandroid.lens.feature.crash.service

import com.phonepe.appandroid.lens.feature.crash.CrashDeletionResult
import com.phonepe.appandroid.lens.feature.crash.DevToolCrashLogger
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.*

internal object CrashLoggerService {

    @Serializable
    data class CrashLog(
        val timestamp: String,
        val formattedTime: String,
        val log: String
    )

    fun getAllCrashLogs(): List<CrashLog> {
        val crashMap = DevToolCrashLogger.getCrashMap()
        return crashMap.map { (timestamp, log) ->
            CrashLog(
                timestamp = timestamp,
                formattedTime = formatTimestamp(timestamp),
                log = log
            )
        }
    }

    fun clearAllCrashes(): CrashDeletionResult = DevToolCrashLogger.clearCrashes()

    fun getCrashCount(): Int {
        return DevToolCrashLogger.getCrashCount()
    }

    private fun formatTimestamp(timestamp: String): String {
        return try {
            val date = Date(timestamp.toLong())
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(date)
        } catch (e: Exception) {
            "Unknown Time"
        }
    }

    fun getCrashDetails(timestamp: String): String? {
        return DevToolCrashLogger.getCrashMap()[timestamp]
    }
}
