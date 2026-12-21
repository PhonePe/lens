package com.phonepe.appandroid.lens.feature.logviewer.service

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.routing.LensJson
import kotlinx.serialization.Serializable
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Manages saved log sessions — snapshots of captured logs that developers
 * can save, name, and review later. Stored as JSON files in the app's cache.
 *
 * Use case: Save logs before a code change, make the change, save new logs,
 * then flip between tabs to compare behavior.
 */
internal object LogSessionManager {

    private const val TAG = "LogSessions"
    private const val SESSIONS_DIR = "lens_log_sessions"
    private const val MAX_SESSIONS = 20

    private var cacheDir: File? = null

    enum class SessionMutationResult { SUCCESS, NOT_FOUND, FAILURE }

    @Serializable
    data class LogSession(
        val id: String,
        val name: String,
        val createdAt: Long,
        val createdAtFormatted: String?,
        val entryCount: Int,
        val entries: List<LogCaptureManager.LogEntry>? = null
    )

    fun initialize(context: Context) {
        cacheDir = File(context.cacheDir, SESSIONS_DIR).also {
            if (!it.exists() && !it.mkdirs()) Log.e(TAG, "Failed to create saved-session directory ${it.name}")
        }
    }

    /**
     * Save current log buffer as a named session.
     * @return session ID or null if failed
     */
    fun saveSession(name: String): String? {
        val dir = cacheDir ?: return null
        val entries = LogCaptureManager.getEntries(limit = 3000)
        if (entries.isEmpty()) return null

        val id = System.currentTimeMillis().toString()
        val dateFormat = SimpleDateFormat("MMM dd, HH:mm", Locale.US)
        val timestamp = dateFormat.format(Date())

        val session = LogSession(
            id, name.ifBlank { "Session $timestamp" }, System.currentTimeMillis(), timestamp, entries.size, entries
        )

        try {
            val file = sessionFile(dir, id) ?: return null
            file.writeText(LensJson.encodeToString(session))
            Log.i(TAG, "Saved session '$name' with ${entries.size} entries → ${file.name}")

            // Enforce max sessions limit
            enforceLimit(dir)
            return id
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save session '$name'", e)
            return null
        }
    }

    /** List all saved sessions (metadata only, no entries) */
    fun listSessions(): List<LogSession> {
        val dir = cacheDir ?: return emptyList()
        val files = dir.listFiles()
        if (files == null) {
            Log.w(TAG, "Could not list saved sessions in ${dir.name}")
            return emptyList()
        }
        val sessions = mutableListOf<LogSession>()

        files.filter { it.extension == "json" }.sortedByDescending { it.name }.forEach { file ->
            try {
                if (!isInSessionDirectory(dir, file)) {
                    Log.w(TAG, "Skipping session file outside session directory: ${file.name}")
                    return@forEach
                }
                val json = JSONObject(file.readText())
                val id = json.getString("id")
                if (!isValidSessionId(id) || id != file.name.removeSuffix(".json")) {
                    Log.w(TAG, "Skipping session with invalid id in ${file.name}")
                    return@forEach
                }
                // Return metadata only (not the full entries array)
                sessions.add(LogSession(
                    id, json.getString("name"), json.getLong("createdAt"),
                    json.optString("createdAtFormatted", ""), json.getInt("entryCount")
                ))
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read session metadata from ${file.name}", e)
            }
        }
        return sessions
    }

    /** Get full entries for a saved session */
    fun getSession(id: String): LogSession? {
        val dir = cacheDir ?: return null
        val file = sessionFile(dir, id) ?: return null
        if (!file.exists()) return null
        return try {
            LensJson.decodeFromString<LogSession>(file.readText())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read saved session $id", e)
            null
        }
    }

    /** Delete a saved session */
    fun deleteSession(id: String): SessionMutationResult {
        val dir = cacheDir ?: return SessionMutationResult.FAILURE
        val file = sessionFile(dir, id) ?: return SessionMutationResult.NOT_FOUND
        if (!file.exists()) return SessionMutationResult.NOT_FOUND
        return try {
            if (file.delete()) {
                Log.i(TAG, "Deleted session $id")
                SessionMutationResult.SUCCESS
            } else {
                Log.w(TAG, "Failed to delete session $id")
                SessionMutationResult.FAILURE
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete session $id", e)
            SessionMutationResult.FAILURE
        }
    }

    /** Rename a saved session */
    fun renameSession(id: String, newName: String): SessionMutationResult {
        val dir = cacheDir ?: return SessionMutationResult.FAILURE
        val file = sessionFile(dir, id) ?: return SessionMutationResult.NOT_FOUND
        if (!file.exists()) return SessionMutationResult.NOT_FOUND
        return try {
            val json = JSONObject(file.readText())
            json.put("name", newName)
            file.writeText(json.toString())
            SessionMutationResult.SUCCESS
        } catch (e: Exception) {
            Log.e(TAG, "Failed to rename session $id", e)
            SessionMutationResult.FAILURE
        }
    }

    internal fun sessionFile(dir: File, id: String): File? {
        if (!isValidSessionId(id)) return null
        return try {
            File(dir, "$id.json").canonicalFile.takeIf { it.parentFile == dir.canonicalFile }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to resolve saved session path for id '$id'", e)
            null
        }
    }

    internal fun isValidSessionId(id: String): Boolean =
        id.length in 1..20 && id.all(Char::isDigit) && id.toLongOrNull()?.let { it > 0 } == true

    private fun isInSessionDirectory(dir: File, file: File): Boolean =
        try {
            file.canonicalFile.parentFile == dir.canonicalFile
        } catch (e: Exception) {
            Log.w(TAG, "Failed to resolve saved session path for ${file.name}", e)
            false
        }

    private fun enforceLimit(dir: File) {
        val files = dir.listFiles()?.filter { it.extension == "json" }
            ?.sortedByDescending { it.name } ?: run {
            Log.w(TAG, "Could not list saved sessions while enforcing the session limit")
            return
        }
        if (files.size > MAX_SESSIONS) {
            files.drop(MAX_SESSIONS).forEach {
                if (!it.delete()) Log.w(TAG, "Failed to remove excess saved session ${it.name}")
            }
        }
    }
}
