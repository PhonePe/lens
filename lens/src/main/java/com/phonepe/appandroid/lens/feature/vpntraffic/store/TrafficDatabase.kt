package com.phonepe.appandroid.lens.feature.vpntraffic.store

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.vpntraffic.model.TrafficEntry
import org.json.JSONObject

/**
 * SQLite persistence for VPN traffic entries + sessions.
 *
 * Rules:
 *  • Keeps last MAX_ENTRIES (500) entries — oldest auto-purged on overflow
 *  • Auto-deletes entries older than 7 days on initialize
 *  • Sessions table: one row per app launch (UUID + start time)
 *  • DB writes happen on background threads (VPN packet loop / selector loop)
 *
 * Tables:
 *   traffic_sessions  (session_id TEXT PK, start_time_ms INTEGER)
 *   traffic_entries   (id, session_id, all request/response fields)
 */
internal class TrafficDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext, DB_NAME, null, DB_VERSION
) {

    companion object {
        private const val TAG = "TrafficDatabase"
        private const val DB_NAME = "lens_traffic.db"
        private const val DB_VERSION = 1

        private const val TABLE_SESSIONS = "traffic_sessions"
        private const val TABLE_ENTRIES  = "traffic_entries"

        const val MAX_ENTRIES   = 500
        private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000 // 7 days
    }

    // ─── Schema ──────────────────────────────────────────────────────────────

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE $TABLE_SESSIONS (
                session_id    TEXT PRIMARY KEY,
                start_time_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE $TABLE_ENTRIES (
                id                   INTEGER PRIMARY KEY,
                session_id           TEXT    NOT NULL,
                start_time_ms        INTEGER NOT NULL,
                end_time_ms          INTEGER DEFAULT 0,
                protocol             TEXT,
                method               TEXT,
                host                 TEXT,
                port                 INTEGER DEFAULT 0,
                path                 TEXT,
                query_string         TEXT,
                request_headers      TEXT,
                request_body         TEXT,
                request_size_bytes   INTEGER DEFAULT 0,
                response_code        INTEGER DEFAULT 0,
                response_message     TEXT,
                response_headers     TEXT,
                response_body        TEXT,
                response_size_bytes  INTEGER DEFAULT 0,
                source_hint          TEXT,
                is_complete          INTEGER DEFAULT 0
            )
        """.trimIndent())

        db.execSQL("CREATE INDEX idx_entries_session ON $TABLE_ENTRIES(session_id)")
        db.execSQL("CREATE INDEX idx_entries_time    ON $TABLE_ENTRIES(start_time_ms)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_ENTRIES")
        db.execSQL("DROP TABLE IF EXISTS $TABLE_SESSIONS")
        onCreate(db)
    }

    // ─── Session operations ──────────────────────────────────────────────────

    fun insertSession(sessionId: String, startTimeMs: Long) {
        try {
            writableDatabase.insertOrThrow(TABLE_SESSIONS, null, ContentValues().apply {
                put("session_id",    sessionId)
                put("start_time_ms", startTimeMs)
            })
            Log.d(TAG, "Session created: $sessionId")
        } catch (e: Exception) {
            Log.w(TAG, "insertSession error: ${e.message}")
        }
    }

    /** Returns all sessions newest-first as list of (sessionId, startTimeMs) */
    fun getAllSessions(): List<Pair<String, Long>> {
        val list = mutableListOf<Pair<String, Long>>()
        try {
            readableDatabase.query(
                TABLE_SESSIONS, null, null, null, null, null, "start_time_ms DESC"
            ).use { c ->
                while (c.moveToNext()) list.add(c.str("session_id") to c.lng("start_time_ms"))
            }
        } catch (e: Exception) {
            Log.w(TAG, "getAllSessions error: ${e.message}")
        }
        return list
    }

    // ─── Entry operations ────────────────────────────────────────────────────

    fun insertEntry(entry: TrafficEntry, sessionId: String) {
        try {
            writableDatabase.insertOrThrow(TABLE_ENTRIES, null, entryToValues(entry, sessionId))
        } catch (e: Exception) {
            Log.w(TAG, "insertEntry error: ${e.message}")
        }
    }

    /** Update only the mutable response fields when a response arrives */
    fun updateEntry(entry: TrafficEntry) {
        try {
            val cv = ContentValues().apply {
                put("end_time_ms",          entry.endTimeMs)
                put("response_code",        entry.responseCode ?: 0)
                put("response_message",     entry.responseMessage ?: "")
                put("response_headers",     headersToJson(entry.responseHeaders))
                put("response_body",        entry.responseBody ?: "")
                put("response_size_bytes",  entry.responseSizeBytes)
                put("is_complete",          if (entry.isComplete) 1 else 0)
            }
            writableDatabase.update(TABLE_ENTRIES, cv, "id = ?", arrayOf(entry.id.toString()))
        } catch (e: Exception) {
            Log.w(TAG, "updateEntry error: ${e.message}")
        }
    }

    /**
     * Load the most recent [limit] entries from DB, returned oldest-first
     * so TrafficStore can replay them in time order.
     * Returns pairs of (TrafficEntry, sessionId).
     */
    fun loadRecentEntries(limit: Int = MAX_ENTRIES): List<Pair<TrafficEntry, String>> {
        val result = mutableListOf<Pair<TrafficEntry, String>>()
        try {
            readableDatabase.rawQuery(
                "SELECT * FROM $TABLE_ENTRIES ORDER BY start_time_ms DESC LIMIT $limit",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    result.add(cursorToEntry(c) to c.str("session_id"))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "loadRecentEntries error: ${e.message}")
        }
        return result.reversed() // Oldest first
    }

    /** Wipe everything — called on user Clear */
    fun clearAll() {
        try {
            writableDatabase.delete(TABLE_ENTRIES, null, null)
            writableDatabase.delete(TABLE_SESSIONS, null, null)
            Log.d(TAG, "Database cleared")
        } catch (e: Exception) {
            Log.w(TAG, "clearAll error: ${e.message}")
        }
    }

    /** Remove entries older than 7 days + orphaned sessions */
    fun pruneOldData() {
        try {
            val cutoff = System.currentTimeMillis() - MAX_AGE_MS
            val deleted = writableDatabase.delete(TABLE_ENTRIES, "start_time_ms < ?",
                arrayOf(cutoff.toString()))
            if (deleted > 0) {
                writableDatabase.execSQL("""
                    DELETE FROM $TABLE_SESSIONS
                    WHERE session_id NOT IN (SELECT DISTINCT session_id FROM $TABLE_ENTRIES)
                """.trimIndent())
                Log.d(TAG, "Pruned $deleted old entries")
            }
        } catch (e: Exception) {
            Log.w(TAG, "pruneOldData error: ${e.message}")
        }
    }

    /** If DB exceeds MAX_ENTRIES, delete the oldest until within limit */
    fun enforceMaxEntries() {
        try {
            val count = readableDatabase
                .rawQuery("SELECT COUNT(*) FROM $TABLE_ENTRIES", null)
                .use { if (it.moveToFirst()) it.getInt(0) else 0 }
            if (count > MAX_ENTRIES) {
                val excess = count - MAX_ENTRIES
                writableDatabase.execSQL("""
                    DELETE FROM $TABLE_ENTRIES
                    WHERE id IN (
                        SELECT id FROM $TABLE_ENTRIES
                        ORDER BY start_time_ms ASC
                        LIMIT $excess
                    )
                """.trimIndent())
            }
        } catch (e: Exception) {
            Log.w(TAG, "enforceMaxEntries error: ${e.message}")
        }
    }

    // ─── Mapping helpers ─────────────────────────────────────────────────────

    private fun entryToValues(entry: TrafficEntry, sessionId: String) = ContentValues().apply {
        put("id",                   entry.id)
        put("session_id",           sessionId)
        put("start_time_ms",        entry.startTimeMs)
        put("end_time_ms",          entry.endTimeMs)
        put("protocol",             entry.protocol)
        put("method",               entry.method ?: "")
        put("host",                 entry.host)
        put("port",                 entry.port)
        put("path",                 entry.path ?: "")
        put("query_string",         entry.queryString ?: "")
        put("request_headers",      headersToJson(entry.requestHeaders))
        put("request_body",         entry.requestBody ?: "")
        put("request_size_bytes",   entry.requestSizeBytes)
        put("response_code",        entry.responseCode ?: 0)
        put("response_message",     entry.responseMessage ?: "")
        put("response_headers",     headersToJson(entry.responseHeaders))
        put("response_body",        entry.responseBody ?: "")
        put("response_size_bytes",  entry.responseSizeBytes)
        put("source_hint",          entry.sourceHint ?: "")
        put("is_complete",          if (entry.isComplete) 1 else 0)
    }

    private fun cursorToEntry(c: Cursor) = TrafficEntry(
        id                = c.lng("id"),
        sessionId         = c.str("session_id"),
        startTimeMs       = c.lng("start_time_ms"),
        endTimeMs         = c.lng("end_time_ms"),
        protocol          = c.str("protocol"),
        method            = c.str("method").nonEmpty(),
        host              = c.str("host"),
        port              = c.getInt(c.getColumnIndexOrThrow("port")),
        path              = c.str("path").nonEmpty(),
        queryString       = c.str("query_string").nonEmpty(),
        requestHeaders    = jsonToHeaders(c.str("request_headers")),
        requestBody       = c.str("request_body").nonEmpty(),
        requestSizeBytes  = c.lng("request_size_bytes"),
        responseCode      = c.getInt(c.getColumnIndexOrThrow("response_code")).let { if (it == 0) null else it },
        responseMessage   = c.str("response_message").nonEmpty(),
        responseHeaders   = jsonToHeaders(c.str("response_headers")),
        responseBody      = c.str("response_body").nonEmpty(),
        responseSizeBytes = c.lng("response_size_bytes"),
        sourceHint        = c.str("source_hint").nonEmpty(),
        isComplete        = c.getInt(c.getColumnIndexOrThrow("is_complete")) == 1
    )

    private fun headersToJson(headers: Map<String, String>): String {
        val obj = JSONObject()
        headers.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun jsonToHeaders(json: String?): Map<String, String> {
        if (json.isNullOrEmpty() || json == "{}") return emptyMap()
        return try {
            val obj = JSONObject(json)
            val map = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = obj.getString(key)
            }
            map
        } catch (_: Exception) { emptyMap() }
    }

    // ─── Cursor extension helpers ────────────────────────────────────────────

    private fun Cursor.str(col: String): String =
        getString(getColumnIndexOrThrow(col)) ?: ""

    private fun Cursor.lng(col: String): Long =
        getLong(getColumnIndexOrThrow(col))

    private fun String.nonEmpty(): String? = takeIf { it.isNotEmpty() }
}
