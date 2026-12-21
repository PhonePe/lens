package com.phonepe.appandroid.lens.feature.logviewer.service

import android.os.Build
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Captures Android logcat output for the current app using `logcat` process.
 *
 * Performance design for high-volume application logs:
 *
 *   1. **Ring buffer** — fixed-size circular buffer (MAX_ENTRIES = 3000).
 *      Old logs are silently dropped. No unbounded memory growth.
 *
 *   2. **Rate limiting** — if logs arrive faster than MAX_LOGS_PER_SECOND,
 *      excess logs are counted but not stored. A "[X logs dropped]" marker
 *      is inserted so the developer knows.
 *
 *   3. **Off by default** — capture only starts when the developer clicks
 *      "Start" in the browser. No performance impact until enabled.
 *
 *   4. **Separate thread** — logcat process runs on a daemon thread.
 *      Parsing is cheap (just string splitting).
 *
 *   5. **Pagination** — API returns pages of 200 entries. The browser
 *      fetches only what it needs.
 */
internal object LogCaptureManager {

    private const val TAG = "LogCapture"

    /** Max entries held in RAM. Ring buffer overwrites oldest. */
    private const val MAX_ENTRIES = 3000

    /** If more than this many logs arrive per second, extras are dropped. */
    private const val MAX_LOGS_PER_SECOND = 500

    // ─── State ──────────────────────────────────────────────────────────────

    enum class CaptureState { IDLE, CAPTURING, PAUSED }

    var state: CaptureState = CaptureState.IDLE
        private set

    private val isRunning = AtomicBoolean(false)
    @Volatile private var captureThread: Thread? = null
    @Volatile private var logcatProcess: Process? = null

    // ─── Ring Buffer ────────────────────────────────────────────────────────

    private val buffer = arrayOfNulls<LogEntry>(MAX_ENTRIES)
    private var writeIndex = 0          // next slot to write
    private var entryCount = 0          // total entries in buffer (≤ MAX_ENTRIES)
    private val idCounter = AtomicLong(1)
    private val bufferLock = Any()

    // ─── Rate Limiting ──────────────────────────────────────────────────────

    private var currentSecond = 0L
    private var logsThisSecond = 0
    private var droppedThisSecond = 0
    private var totalDropped = 0L
    var totalCaptured = 0L
        private set

    // ─── Filters (applied at capture time for performance) ──────────────────

    var minLevel: String = "V"   // V, D, I, W, E — only capture at or above this level
        private set

    private val levelPriority = mapOf("V" to 0, "D" to 1, "I" to 2, "W" to 3, "E" to 4, "F" to 5)

    // ─── Data Model ─────────────────────────────────────────────────────────

    @Serializable
    data class LogEntry(
        val id: Long,
        val timestamp: String,
        val pid: Int,
        val tid: Int,
        val level: String,   // V, D, I, W, E, F
        val tag: String,
        val message: String,
        @Transient val raw: String = ""
    )

    // ─── Controls ───────────────────────────────────────────────────────────

    fun startCapture(appPid: Int) {
        if (isRunning.get()) return
        isRunning.set(true)
        state = CaptureState.CAPTURING
        totalCaptured = 0
        totalDropped = 0

        val thread = Thread({
            runLogcatCapture(appPid)
        }, "Lens-LogCapture").apply { isDaemon = true }
        captureThread = thread
        thread.start()
        Log.i(TAG, "Log capture started (pid=$appPid)")
    }

    fun stopCapture() {
        isRunning.set(false)
        state = CaptureState.IDLE
        logcatProcess?.let {
            closeProcessStreams(it, "logcat capture")
            terminateProcess(it, "logcat capture")
        }
        logcatProcess = null
        captureThread?.interrupt()
        captureThread = null
        Log.i(TAG, "Log capture stopped")
    }

    fun pauseCapture() {
        if (state == CaptureState.CAPTURING) {
            state = CaptureState.PAUSED
        }
    }

    fun resumeCapture() {
        if (state == CaptureState.PAUSED) {
            state = CaptureState.CAPTURING
        }
    }

    fun clearLogs() {
        synchronized(bufferLock) {
            buffer.fill(null)
            writeIndex = 0
            entryCount = 0
        }
        totalCaptured = 0
        totalDropped = 0
    }

    fun setMinLevel(level: String): Boolean {
        if (level !in levelPriority) return false
        minLevel = level
        return true
    }

    // ─── Read ───────────────────────────────────────────────────────────────

    /**
     * Get entries from the ring buffer, newest first.
     * @param limit max entries to return
     * @param afterId only return entries with id > afterId (for incremental polling)
     * @param levelFilter only return entries at this level or above
     * @param tagFilter substring match on tag
     * @param searchQuery substring match on tag+message
     */
    fun getEntries(
        limit: Int = 200,
        afterId: Long = 0,
        levelFilter: String? = null,
        tagFilter: String? = null,
        searchQuery: String? = null
    ): List<LogEntry> {
        val result = mutableListOf<LogEntry>()
        val minPriority = levelFilter?.let { levelPriority[it] } ?: 0
        val tagLower = tagFilter?.lowercase()
        val queryLower = searchQuery?.lowercase()

        synchronized(bufferLock) {
            // Read from newest to oldest
            for (i in 0 until entryCount) {
                val idx = (writeIndex - 1 - i + MAX_ENTRIES) % MAX_ENTRIES
                val entry = buffer[idx] ?: continue

                if (entry.id <= afterId) continue
                if ((levelPriority[entry.level] ?: 0) < minPriority) continue
                if (tagLower != null && !entry.tag.lowercase().contains(tagLower)) continue
                if (queryLower != null &&
                    !entry.tag.lowercase().contains(queryLower) &&
                    !entry.message.lowercase().contains(queryLower)
                ) continue

                result.add(entry)
                if (result.size >= limit) break
            }
        }
        return result
    }

    /** Get all tags seen in current buffer (for filter dropdown) */
    fun getUniqueTags(): List<String> {
        val tags = mutableSetOf<String>()
        synchronized(bufferLock) {
            for (i in 0 until entryCount) {
                val idx = (writeIndex - 1 - i + MAX_ENTRIES) % MAX_ENTRIES
                buffer[idx]?.let { tags.add(it.tag) }
            }
        }
        return tags.sorted()
    }

    @Serializable
    data class LogStatus(
        val state: String, val totalCaptured: Long, val totalDropped: Long, val bufferSize: Int,
        val maxBuffer: Int, val minLevel: String, val newestId: Long
    )

    fun getStatus() = LogStatus(
        state.name, totalCaptured, totalDropped, entryCount, MAX_ENTRIES, minLevel,
        synchronized(bufferLock) {
            if (entryCount > 0) buffer[(writeIndex - 1 + MAX_ENTRIES) % MAX_ENTRIES]?.id ?: 0 else 0
        }
    )

    /** Export all buffered logs as plain text (for download) */
    fun exportAsText(): String {
        val sb = StringBuilder()
        synchronized(bufferLock) {
            // oldest to newest
            for (i in (entryCount - 1) downTo 0) {
                val idx = (writeIndex - 1 - i + MAX_ENTRIES) % MAX_ENTRIES
                val entry = buffer[idx] ?: continue
                sb.appendLine("${entry.timestamp} ${entry.level}/${entry.tag}(${entry.pid}): ${entry.message}")
            }
        }
        return sb.toString()
    }

    // ─── Logcat Process ─────────────────────────────────────────────────────

    private fun runLogcatCapture(appPid: Int) {
        var process: Process? = null
        try {
            // Clear logcat first to only get new logs
            val clearProcess = ProcessBuilder("logcat", "-c").redirectErrorStream(true).start()
            try {
                if (clearProcess.waitFor() != 0) {
                    Log.w(TAG, "logcat buffer clear exited with code ${clearProcess.exitValue()}")
                }
            } finally {
                closeProcessStreams(clearProcess, "logcat buffer clear")
                terminateProcess(clearProcess, "logcat buffer clear")
            }

            // Start logcat for this app's PID with threadtime format
            val cmd = arrayOf("logcat", "--pid=$appPid", "-v", "threadtime")
            val captureProcess = ProcessBuilder(*cmd).redirectErrorStream(true).start()
            process = captureProcess
            logcatProcess = captureProcess

            BufferedReader(InputStreamReader(captureProcess.inputStream), 8192).use { reader ->
                while (isRunning.get()) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank() || line.startsWith("---")) continue

                    // Filter out LENS's own logs to prevent feedback loop
                    // (the Ktor server logs every request, which would flood the viewer)
                    if (line.contains("🔍 LENS") || line.contains("LENS ") && line.contains("Request:")) continue
                    if (line.contains("LensVpnPermission") || line.contains("LogCapture")) continue

                    // Skip if paused
                    if (state == CaptureState.PAUSED) continue

                    // Rate limit
                    val nowSecond = System.currentTimeMillis() / 1000
                    if (nowSecond != currentSecond) {
                        // New second — insert drop marker if we dropped last second
                        if (droppedThisSecond > 0) {
                            insertDropMarker(droppedThisSecond)
                        }
                        currentSecond = nowSecond
                        logsThisSecond = 0
                        droppedThisSecond = 0
                    }

                    logsThisSecond++
                    if (logsThisSecond > MAX_LOGS_PER_SECOND) {
                        droppedThisSecond++
                        totalDropped++
                        continue
                    }

                    // Parse and store
                    val entry = parseLogcatLine(line) ?: continue

                    // Level filter at capture time
                    if ((levelPriority[entry.level] ?: 0) < (levelPriority[minLevel] ?: 0)) continue

                    synchronized(bufferLock) {
                        buffer[writeIndex] = entry
                        writeIndex = (writeIndex + 1) % MAX_ENTRIES
                        if (entryCount < MAX_ENTRIES) entryCount++
                    }
                    totalCaptured++
                }
            }
        } catch (e: InterruptedException) {
            Log.d(TAG, "Capture thread interrupted while waiting for logcat", e)
        } catch (e: Exception) {
            if (isRunning.get()) {
                Log.e(TAG, "Logcat capture failed for pid=$appPid", e)
            }
        } finally {
            process?.let {
                closeProcessStreams(it, "logcat capture")
                terminateProcess(it, "logcat capture")
                if (logcatProcess === it) logcatProcess = null
            }
            if (isRunning.get() && captureThread === Thread.currentThread()) {
                isRunning.set(false)
                state = CaptureState.IDLE
            }
        }
    }

    private fun terminateProcess(process: Process, context: String) {
        try {
            process.destroy()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !process.waitFor(300, TimeUnit.MILLISECONDS)
            ) {
                Log.w(TAG, "$context did not stop; forcing termination")
                process.destroyForcibly()
                process.waitFor(300, TimeUnit.MILLISECONDS)
            } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                process.waitFor()
            }
        } catch (e: InterruptedException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) process.destroyForcibly()
            Thread.currentThread().interrupt()
            Log.w(TAG, "Interrupted while stopping $context", e)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to stop $context", e)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) process.destroyForcibly()
            } catch (cleanupError: Exception) {
                Log.w(TAG, "Failed to force-stop $context", cleanupError)
            }
        }
    }

    private fun closeProcessStreams(process: Process, context: String) {
        listOf("input" to process.inputStream, "error" to process.errorStream, "output" to process.outputStream)
            .forEach { (name, stream) ->
                try {
                    stream.close()
                } catch (e: Exception) {
                    Log.d(TAG, "Failed to close $context $name stream", e)
                }
            }
    }

    private fun insertDropMarker(count: Int) {
        val marker = LogEntry(
            id = idCounter.getAndIncrement(),
            timestamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(System.currentTimeMillis()),
            pid = 0, tid = 0,
            level = "W",
            tag = "LENS",
            message = "⚠️ $count logs/sec exceeded limit — $count logs dropped to prevent crash",
            raw = ""
        )
        synchronized(bufferLock) {
            buffer[writeIndex] = marker
            writeIndex = (writeIndex + 1) % MAX_ENTRIES
            if (entryCount < MAX_ENTRIES) entryCount++
        }
    }

    /**
     * Parse logcat threadtime format:
     *   "07-13 12:34:56.789  1234  5678 D MyTag  : Some message here"
     */
    private fun parseLogcatLine(line: String): LogEntry? {
        try {
            if (line.length < 33) return null

            // Date: chars 0-17  "07-13 12:34:56.789"
            val timestamp = line.substring(0, 18).trim()

            // After timestamp, skip spaces and read PID, TID, Level
            val rest = line.substring(18).trimStart()
            val parts = rest.split(Regex("\\s+"), limit = 4)
            if (parts.size < 4) return null

            val pid = parts[0].toIntOrNull() ?: return null
            val tid = parts[1].toIntOrNull() ?: return null
            val level = parts[2].take(1).uppercase()

            // Tag and message: "MyTag  : Some message"
            val tagAndMsg = parts[3]
            val colonIdx = tagAndMsg.indexOf(':')
            val tag: String
            val message: String
            if (colonIdx > 0) {
                tag = tagAndMsg.substring(0, colonIdx).trim()
                message = if (colonIdx + 1 < tagAndMsg.length) tagAndMsg.substring(colonIdx + 1).trimStart() else ""
            } else {
                tag = tagAndMsg.trim()
                message = ""
            }

            return LogEntry(
                id = idCounter.getAndIncrement(),
                timestamp = timestamp,
                pid = pid,
                tid = tid,
                level = level,
                tag = tag,
                message = message,
                raw = line
            )
        } catch (e: Exception) {
            return null
        }
    }
}
