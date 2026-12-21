package com.phonepe.appandroid.lens.feature.stresslab.service

import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.feature.stresslab.model.SavedStateEntry
import com.phonepe.appandroid.lens.feature.stresslab.model.SavedStateMeasurement
import com.phonepe.appandroid.lens.feature.stresslab.model.StressLabAction
import com.phonepe.appandroid.lens.feature.stresslab.model.StressLabActivity
import com.phonepe.appandroid.lens.feature.stresslab.model.StressLabEvent
import com.phonepe.appandroid.lens.feature.stresslab.model.StressLabProcess
import com.phonepe.appandroid.lens.feature.stresslab.model.StressLabSnapshot
import com.phonepe.appandroid.lens.feature.stresslab.model.StressLabTask
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Debug-only resilience tools that use the same mechanisms Android uses:
 *
 * - **Back stack**: activities grouped by task in creation order, with finish / recreate /
 *   pop-to actions and the measured size of each activity's saved-instance-state bundle.
 * - **Process death**: moves the task to the background, waits until the foreground activity
 *   is stopped and its state is saved, then kills the process — exactly what the system does
 *   under memory pressure. The next launch is checked automatically for state restoration.
 * - **Memory pressure**: dispatches `onTrimMemory(level)` / `onLowMemory()` like
 *   `adb shell am send-trim-memory`.
 * - **Failure drills**: uncaught crashes and bounded main-thread stalls.
 */
internal class StressLabManager {

    private companion object {
        const val TAG = "StressLab"
        const val PREFS = "lens_stress_lab"
        const val KEY_PENDING = "pending_process_death"
        const val KEY_RESULT = "process_death_result"
        const val MAX_TIMELINE = 120
        const val MAX_BREAKDOWN_KEYS = 25
    }

    private class Tracked(
        activity: Activity,
        val id: Int,
        val seq: Long,
        val createdAt: Long,
        val restored: Boolean
    ) {
        val ref = WeakReference(activity)
        @Volatile var state: String = "CREATED"
        @Volatile var savedState: SavedStateMeasurement? = null
        @Volatile var savedAt: Long = 0L
    }

    private val tracked = ConcurrentHashMap<Int, Tracked>()
    private val seq = AtomicLong()
    private val timeline = ArrayDeque<StressLabEvent>()
    private val initialized = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var application: Application
    private lateinit var prefs: SharedPreferences
    private var processStartedAt = 0L
    private var processStartedElapsed = 0L

    /** Pending verification from a process-death test that killed the previous process. */
    @Volatile private var pendingCheck: JSONObject? = null

    fun start(application: Application) {
        if (!initialized.compareAndSet(false, true)) return
        this.application = application
        if (!::prefs.isInitialized) {
            prefs = application.getSharedPreferences(PREFS, Application.MODE_PRIVATE)
            processStartedAt = System.currentTimeMillis()
            processStartedElapsed = SystemClock.elapsedRealtime()

            prefs.getString(KEY_PENDING, null)?.let { raw ->
                pendingCheck = runCatching { JSONObject(raw) }.getOrNull()
                prefs.edit().remove(KEY_PENDING).apply()
            }
            record("Process", "process started", "pid ${Process.myPid()}" +
                if (pendingCheck != null) " · after Lens process-death test" else "", "process")
        }

        application.registerActivityLifecycleCallbacks(callbacks)
        Log.d(TAG, "Stress Lab tracking enabled")
    }

    fun stop() {
        if (!initialized.compareAndSet(true, false)) return
        application.unregisterActivityLifecycleCallbacks(callbacks)
    }

    // ==================== LIFECYCLE TRACKING ====================

    private val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            val id = System.identityHashCode(activity)
            val restored = savedInstanceState != null
            val entry = Tracked(activity, id, seq.incrementAndGet(), System.currentTimeMillis(), restored)
            if (savedInstanceState != null) {
                runCatching { measureBundle(savedInstanceState) }.getOrNull()?.let {
                    entry.savedState = it
                    entry.savedAt = entry.createdAt
                }
            }
            tracked[id] = entry
            val detail = if (restored) "restored · ${formatBytes(entry.savedState?.bytes ?: -1)} state" else "fresh"
            record(activity.javaClass.simpleName, "onCreate", detail, if (restored) "restore" else "lifecycle")
        }

        override fun onActivityStarted(activity: Activity) = update(activity, "STARTED", "onStart")

        override fun onActivityResumed(activity: Activity) {
            update(activity, "RESUMED", "onResume")
            pendingCheck?.let { completeProcessDeathCheck(activity, it) }
        }

        override fun onActivityPaused(activity: Activity) = update(activity, "PAUSED", "onPause")

        override fun onActivityStopped(activity: Activity) = update(activity, "STOPPED", "onStop")

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {
            val entry = tracked[System.identityHashCode(activity)] ?: return
            val measured = measureBundle(outState)
            entry.savedState = measured
            entry.savedAt = System.currentTimeMillis()
            record(activity.javaClass.simpleName, "onSaveInstanceState", formatBytes(measured.bytes), "save")
        }

        override fun onActivityDestroyed(activity: Activity) {
            tracked.remove(System.identityHashCode(activity))
            val reason = when {
                activity.isChangingConfigurations -> "configuration change"
                activity.isFinishing -> "finished"
                else -> "destroyed by system"
            }
            record(activity.javaClass.simpleName, "onDestroy", reason, "destroy")
        }

        private fun update(activity: Activity, state: String, event: String) {
            val id = System.identityHashCode(activity)
            tracked.getOrPut(id) { Tracked(activity, id, seq.incrementAndGet(), System.currentTimeMillis(), false) }
                .state = state
            record(activity.javaClass.simpleName, event, null, "lifecycle")
        }
    }

    private fun record(source: String, event: String, detail: String?, kind: String) {
        val item = StressLabEvent(System.currentTimeMillis(), source, event, detail.orEmpty(), kind)
        synchronized(timeline) {
            timeline.addFirst(item)
            while (timeline.size > MAX_TIMELINE) timeline.removeLast()
        }
    }

    // ==================== STATE ====================

    fun snapshot(): StressLabSnapshot {
        val alive = tracked.values.filter { it.ref.get() != null }.sortedBy { it.seq }
        val tasks = alive.groupBy { it.ref.get()?.taskId ?: -1 }
        val taskRows = tasks.entries
            .sortedByDescending { (_, entries) -> entries.maxOf { it.seq } }
            .map { (taskId, entries) ->
                val ordered = entries.sortedByDescending { it.seq } // top first
                val activities = ordered.mapIndexedNotNull { index, entry ->
                    val activity = entry.ref.get() ?: return@mapIndexedNotNull null
                    StressLabActivity(
                        entry.id, activity.javaClass.simpleName, activity.javaClass.name,
                        if (activity.isFinishing) "FINISHING" else entry.state, index == 0,
                        runCatching { activity.isTaskRoot }.getOrDefault(false),
                        entry.restored, entry.createdAt, entry.savedState?.copy(at = entry.savedAt)
                    )
                }
                StressLabTask(taskId, activities)
            }

        val runtime = Runtime.getRuntime()
        val heapUsed = runtime.totalMemory() - runtime.freeMemory()
        val processDeath = prefs.getString(KEY_RESULT, null)?.let { stored ->
            try {
                LensJson.decodeFromString<JsonObject>(stored)
            } catch (e: SerializationException) {
                Log.w(TAG, "Unable to read stored process-death result", e)
                null
            }
        }
        return StressLabSnapshot(
            StressLabProcess(
                Process.myPid(), processStartedAt, SystemClock.elapsedRealtime() - processStartedElapsed,
                heapUsed, runtime.maxMemory()
            ),
            alive.size, taskRows, processDeath ?: JsonNull, synchronized(timeline) { timeline.toList() }
        )
    }

    fun clearTimeline(): StressLabAction {
        synchronized(timeline) { timeline.clear() }
        return ok("Timeline cleared")
    }

    // ==================== BACK STACK ACTIONS ====================

    fun finish(id: Int): StressLabAction {
        val activity = activityFor(id) ?: return fail("Activity is no longer alive")
        mainHandler.post { activity.finish() }
        record("Lens", "finish()", activity.javaClass.simpleName, "lens")
        return ok("Finishing ${activity.javaClass.simpleName}")
    }

    fun recreate(id: Int): StressLabAction {
        val activity = activityFor(id) ?: return fail("Activity is no longer alive")
        mainHandler.post { activity.recreate() }
        record("Lens", "recreate()", activity.javaClass.simpleName, "lens")
        return ok("Recreating ${activity.javaClass.simpleName} (same as a configuration change)")
    }

    /** Finishes every activity above [id] in its task, making it the top of that task. */
    fun popTo(id: Int): StressLabAction {
        val target = tracked[id] ?: return fail("Activity is no longer alive")
        val targetActivity = target.ref.get() ?: return fail("Activity is no longer alive")
        val above = tracked.values
            .filter { it.seq > target.seq }
            .mapNotNull { it.ref.get() }
            .filter { it.taskId == targetActivity.taskId && !it.isFinishing }
        if (above.isEmpty()) return fail("${targetActivity.javaClass.simpleName} is already on top")
        mainHandler.post { above.forEach(Activity::finish) }
        record("Lens", "pop to", "${targetActivity.javaClass.simpleName} · finished ${above.size}", "lens")
        return ok("Finished ${above.size} activit${if (above.size == 1) "y" else "ies"} above ${targetActivity.javaClass.simpleName}")
    }

    // ==================== PROCESS DEATH ====================

    /**
     * Real process death: background the task so Android stops the activities and stores their
     * saved state, then kill the process. Reopening the app restores the task from that state.
     */
    fun simulateProcessDeath(): StressLabAction {
        val stack = tracked.values.sortedByDescending { it.seq }.mapNotNull { it.ref.get() }
        val foreground = stack.firstOrNull { tracked[System.identityHashCode(it)]?.state == "RESUMED" }
        val requestedAt = System.currentTimeMillis()

        val pending = JSONObject().apply {
            put("killedAt", requestedAt)
            put("pid", Process.myPid())
            put("expectedTop", stack.firstOrNull()?.javaClass?.name ?: JSONObject.NULL)
            put("stack", JSONArray(stack.map { it.javaClass.simpleName }))
        }
        prefs.edit().putString(KEY_PENDING, pending.toString()).remove(KEY_RESULT).commit()
        record("Lens", "process death", "moving task to background", "process")

        Thread({
            if (foreground != null) {
                runOnMain { foreground.moveTaskToBack(true) }
                val entry = tracked[System.identityHashCode(foreground)]
                val deadline = SystemClock.elapsedRealtime() + 5_000
                while (SystemClock.elapsedRealtime() < deadline) {
                    if (entry == null || (entry.state == "STOPPED" && entry.savedAt >= requestedAt)) break
                    Thread.sleep(50)
                }
                // Let ActivityThread report the stopped state + bundle to the system server.
                Thread.sleep(800)
            } else {
                Thread.sleep(500)
            }
            Log.w(TAG, "Killing process ${Process.myPid()} for process-death test")
            Process.killProcess(Process.myPid())
        }, "LensProcessDeath").start()

        return ok(
            if (foreground != null) "App moved to background; process will be killed once its state is saved. Reopen the app to verify restoration."
            else "App is in background; process will be killed. Reopen the app to verify restoration."
        )
    }

    /** Hard kill without giving the foreground activity a chance to save state. */
    fun killNow(): StressLabAction {
        prefs.edit().remove(KEY_PENDING).remove(KEY_RESULT).commit()
        mainHandler.postDelayed({ Process.killProcess(Process.myPid()) }, 400)
        return ok("Process will be killed immediately; foreground state is not saved")
    }

    fun dismissProcessDeathResult(): StressLabAction {
        prefs.edit().remove(KEY_RESULT).apply()
        return ok("Dismissed")
    }

    private fun completeProcessDeathCheck(resumed: Activity, pending: JSONObject) {
        pendingCheck = null
        val entry = tracked[System.identityHashCode(resumed)]
        val expectedTop = pending.optString("expectedTop")
        val sameScreen = resumed.javaClass.name == expectedTop
        val restored = entry?.restored == true
        val verdict = when {
            restored && sameScreen -> "restored"
            restored -> "partial"
            else -> "cold"
        }
        val result = JSONObject().apply {
            put("verdict", verdict)
            put("killedAt", pending.optLong("killedAt"))
            put("reopenedAt", System.currentTimeMillis())
            put("previousPid", pending.optInt("pid"))
            put("pid", Process.myPid())
            put("previousStack", pending.optJSONArray("stack") ?: JSONArray())
            put("expectedTop", expectedTop)
            put("resumed", resumed.javaClass.name)
            put("restoredActivities", JSONArray(
                tracked.values.filter { it.restored }.mapNotNull { it.ref.get()?.javaClass?.simpleName }
            ))
        }
        prefs.edit().putString(KEY_RESULT, result.toString()).apply()
        record("Lens", "process death check", verdict, if (verdict == "restored") "restore" else "process")
    }

    // ==================== MEMORY PRESSURE ====================

    @Suppress("DEPRECATION")
    private val trimLevels = mapOf(
        "running_moderate" to ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE,
        "running_low" to ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
        "running_critical" to ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
        "ui_hidden" to ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
        "background" to ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
        "moderate" to ComponentCallbacks2.TRIM_MEMORY_MODERATE,
        "complete" to ComponentCallbacks2.TRIM_MEMORY_COMPLETE
    )

    /** Dispatches the same callbacks as `adb shell am send-trim-memory` and reports heap change. */
    fun trimMemory(levelName: String): StressLabAction {
        val level = trimLevels[levelName]
        if (level == null && levelName != "low_memory") return fail("Unknown level $levelName")
        val runtime = Runtime.getRuntime()
        System.gc()
        val before = runtime.totalMemory() - runtime.freeMemory()
        runOnMain {
            val activities = tracked.values.mapNotNull { it.ref.get() }
            if (level != null) {
                application.onTrimMemory(level)
                activities.forEach { it.onTrimMemory(level) }
            } else {
                application.onLowMemory()
                activities.forEach { it.onLowMemory() }
            }
        }
        System.gc()
        Thread.sleep(200)
        val after = runtime.totalMemory() - runtime.freeMemory()
        val freed = (before - after).coerceAtLeast(0)
        val label = if (level != null) "onTrimMemory($levelName = $level)" else "onLowMemory()"
        record("Lens", label, "heap ${formatBytes(before)} → ${formatBytes(after)}", "lens")
        return StressLabAction(true, "$label dispatched · heap freed ${formatBytes(freed)}", before, after, freed)
    }

    // ==================== FAILURE DRILLS ====================

    class StressLabCrash(message: String) : RuntimeException(message)

    fun crash(thread: String): StressLabAction {
        record("Lens", "crash", "$thread thread", "process")
        if (thread == "background") {
            Thread({
                Thread.sleep(300)
                throw StressLabCrash("Lens Stress Lab: test crash on background thread")
            }, "LensStressLabCrash").start()
        } else {
            mainHandler.postDelayed({
                throw StressLabCrash("Lens Stress Lab: test crash on main thread")
            }, 300)
        }
        return ok("Crashing on the $thread thread — check your crash reporter")
    }

    fun stallMainThread(seconds: Int): StressLabAction {
        val safe = seconds.coerceIn(1, 15)
        record("Lens", "main thread stall", "${safe}s", "process")
        mainHandler.post {
            Log.w(TAG, "Blocking main thread for ${safe}s")
            SystemClock.sleep(safe * 1000L)
        }
        return ok("Main thread blocked for ${safe}s" + if (safe >= 5) " — an ANR dialog may appear on input" else "")
    }

    // ==================== HELPERS ====================

    private fun activityFor(id: Int): Activity? =
        tracked[id]?.ref?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val latch = CountDownLatch(1)
        mainHandler.post {
            try { block() } catch (e: Exception) { Log.e(TAG, "Stress Lab action failed", e) }
            latch.countDown()
        }
        latch.await(3, TimeUnit.SECONDS)
    }

    private fun measureBundle(bundle: Bundle, depth: Int = 0): SavedStateMeasurement {
        val bytes = parcelSize(bundle)
        val keys = runCatching { bundle.keySet().toList() }.getOrDefault(emptyList())
        if (depth > 1 || keys.isEmpty()) return SavedStateMeasurement(bytes, keys.size)
        val entries = keys.take(MAX_BREAKDOWN_KEYS).mapNotNull { key ->
            runCatching {
                val single = Bundle(bundle).apply { keySet().retainAll(setOf(key)) }
                @Suppress("DEPRECATION")
                val value = bundle.get(key)
                val children = if (value is Bundle && depth < 1) measureBundle(value, depth + 1).entries.orEmpty() else null
                SavedStateEntry(key, parcelSize(single), children)
            }.getOrNull()
        }.sortedByDescending { it.bytes }
        return SavedStateMeasurement(bytes, keys.size, entries)
    }

    private fun parcelSize(bundle: Bundle): Int {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(bundle)
            parcel.dataSize()
        } catch (_: Exception) {
            -1
        } finally {
            parcel.recycle()
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 0 -> "?"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }

    private fun formatBytes(bytes: Int): String = formatBytes(bytes.toLong())

    private fun ok(message: String) = StressLabAction(true, message)

    private fun fail(message: String) = StressLabAction(false, message)
}


