package com.phonepe.appandroid.lens.feature.vpntraffic.store

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.vpntraffic.model.TrafficEntry
import com.phonepe.appandroid.lens.feature.vpntraffic.service.TrafficRedactor
import kotlinx.serialization.Serializable
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * In-memory + SQLite store for captured VPN traffic entries.
 *
 * Two-layer design:
 *  • RAM  (CopyOnWriteArrayList) — fast API reads, holds last MAX_ENTRIES entries
 *  • DB   (TrafficDatabase)      — persists across app restarts, 7-day rolling window
 *
 * Session tracking:
 *  Each call to [initialize] creates a new session UUID in the DB.
 *  Every entry is tagged with the current session ID so the browser UI can
 *  draw "── Session started Mon Jul 7, 9:00 AM ──" dividers between sessions.
 */
internal object TrafficStore {

    private const val TAG = "TrafficStore"

    // ─── In-memory state ──────────────────────────────────────────────────────

    private val entries   = CopyOnWriteArrayList<TrafficEntry>()
    private val idCounter = AtomicLong(1)

    /** Active (in-flight) entries keyed by connection key "srcIP:srcPort→dstIP:dstPort" */
    private val pending = HashMap<String, TrafficEntry>()

    /** Stats */
    var totalCaptured = 0L
        private set
    var totalBytes = 0L
        private set

    // ─── DB + Session ─────────────────────────────────────────────────────────

    private var db: TrafficDatabase? = null

    /** UUID of the current app session — set on initialize() */
    var currentSessionId: String = ""
        private set

    /** Start time of the current session (ms since epoch) */
    var currentSessionStartMs: Long = 0L
        private set

    // ─── Lifecycle ────────────────────────────────────────────────────────────

    /**
     * Call once from [Lens.start] on app launch.
     * Opens the DB, prunes stale entries, loads previous entries into RAM,
     * then creates a new session row for this launch.
     */
    fun initialize(context: Context) {
        try {
            val database = TrafficDatabase(context)
            db = database

            // Background maintenance
            database.pruneOldData()
            database.enforceMaxEntries()

            // Reload previous entries into RAM so they appear immediately in the browser
            val previous = database.loadRecentEntries()
            entries.clear()
            previous.forEach { (entry, _) -> entries.add(entry) }

            // Advance ID counter past the highest DB id to avoid collisions
            val maxId = entries.maxOfOrNull { it.id } ?: 0L
            idCounter.set(maxId + 1)

            // Start a new session
            currentSessionId    = UUID.randomUUID().toString()
            currentSessionStartMs = System.currentTimeMillis()
            database.insertSession(currentSessionId, currentSessionStartMs)

            Log.i(TAG, "Initialized — loaded ${entries.size} previous entries, session=$currentSessionId")
        } catch (e: Exception) {
            Log.e(TAG, "Initialize error: ${e.message}", e)
        }
    }

    fun nextId(): Long = idCounter.getAndIncrement()

    // ─── Write operations ─────────────────────────────────────────────────────

    /** Called when an outbound request is first observed */
    fun beginEntry(connectionKey: String, entry: TrafficEntry) {
        val tagged = entry.copy(
            sessionId = entry.sessionId.ifEmpty { currentSessionId },
            requestHeaders = TrafficRedactor.headers(entry.requestHeaders),
            requestBody = TrafficRedactor.body(entry.requestBody)
        )
        synchronized(pending) { pending[connectionKey] = tagged }
        addToRam(tagged)
        db?.insertEntry(tagged, currentSessionId)
        totalCaptured++
        Log.v(TAG, "BEGIN ${tagged.protocol} ${tagged.method} ${tagged.fullUrl}")
    }

    /** Called when a response is received for an in-flight entry */
    fun completeEntry(
        connectionKey: String,
        responseCode: Int,
        responseMessage: String,
        responseHeaders: Map<String, String>,
        responseBody: String?,
        responseSize: Long
    ) {
        synchronized(pending) {
            pending[connectionKey]?.let { entry ->
                entry.responseCode     = responseCode
                entry.responseMessage  = responseMessage
                entry.responseHeaders  = TrafficRedactor.headers(responseHeaders)
                entry.responseBody     = TrafficRedactor.body(responseBody)
                entry.responseSizeBytes = responseSize
                entry.endTimeMs        = System.currentTimeMillis()
                entry.isComplete       = true
                totalBytes            += responseSize
                pending.remove(connectionKey)

                // Persist update to DB
                db?.updateEntry(entry)

                Log.v(TAG, "COMPLETE ${entry.protocol} $responseCode ${entry.fullUrl} (${entry.durationMs}ms)")
            }
        }
    }

    /**
     * Update an in-flight entry with live progress data (size, timing).
     * Called as response data streams through the VPN proxy, so the UI
     * shows real-time values without waiting for connection close.
     */
    fun updateEntryProgress(
        connectionKey: String,
        responseSizeBytes: Long,
        requestSizeBytes: Long,
        firstResponseTimeMs: Long
    ) {
        synchronized(pending) {
            pending[connectionKey]?.let { entry ->
                entry.responseSizeBytes = responseSizeBytes
                // requestSizeBytes is tracked on the entry for total data display
                try { entry.requestSizeBytes = requestSizeBytes } catch (_: Exception) {}
                if (firstResponseTimeMs > 0 && entry.endTimeMs == 0L) {
                    entry.endTimeMs = firstResponseTimeMs
                }
            }
        }
    }

    // ─── Read operations ──────────────────────────────────────────────────────

    fun getAll(): List<TrafficEntry> = entries.toList()

    fun getById(id: Long): TrafficEntry? = entries.find { it.id == id }

    /** Returns all sessions known to the DB, newest first */
    fun getAllSessions(): List<Pair<String, Long>> =
        db?.getAllSessions() ?: emptyList()

    // ─── Clear ────────────────────────────────────────────────────────────────

    /** Clear everything — RAM, DB, pending map, stats */
    fun clear() {
        entries.clear()
        synchronized(pending) { pending.clear() }
        db?.clearAll()
        totalCaptured = 0L
        totalBytes    = 0L

        // Create a fresh session after clearing
        currentSessionId      = UUID.randomUUID().toString()
        currentSessionStartMs = System.currentTimeMillis()
        db?.insertSession(currentSessionId, currentSessionStartMs)

        Log.d(TAG, "Traffic store cleared — new session: $currentSessionId")
    }

    // ─── Summary ─────────────────────────────────────────────────────────────

    @Serializable
    data class TrafficSummary(
        val totalEntries: Int,
        val totalCaptured: Long,
        val totalBytesFormatted: String,
        val pendingConnections: Int,
        val currentSessionId: String,
        val byProtocol: Map<String, Int>,
        val topHosts: List<TrafficHostCount>
    )

    @Serializable
    data class TrafficHostCount(val host: String, val count: Int)

    fun getSummary() = TrafficSummary(
        entries.size, totalCaptured, formatBytes(totalBytes),
        synchronized(pending) { pending.size }, currentSessionId,
        entries.groupingBy { it.protocol }.eachCount(),
        entries.groupingBy { it.host }.eachCount().entries.sortedByDescending { it.value }.take(5)
            .map { (host, count) -> TrafficHostCount(host, count) }
    )

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private fun addToRam(entry: TrafficEntry) {
        entries.add(entry)
        // Keep RAM within MAX_ENTRIES limit
        while (entries.size > TrafficDatabase.MAX_ENTRIES) {
            entries.removeAt(0)
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024           -> "$bytes B"
        bytes < 1024 * 1024    -> "${bytes / 1024} KB"
        else                   -> "${bytes / (1024 * 1024)} MB"
    }
}
