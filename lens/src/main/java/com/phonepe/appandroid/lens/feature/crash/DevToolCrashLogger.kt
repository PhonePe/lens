package com.phonepe.appandroid.lens.feature.crash

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.crash.service.CrashLogStore
import java.io.File
import java.util.Date

object DevToolCrashLogger : Thread.UncaughtExceptionHandler {

    private var defaultHandler: Thread.UncaughtExceptionHandler? = null
    @Volatile
    private var store: CrashLogStore? = null
    private const val CRASH_DIR_NAME = "crash_logs"
    private const val MAX_CRASH_FILES = 50

    @Synchronized
    fun initializeStorage(context: Context) {
        if (store == null) {
            store = CrashLogStore(File(context.applicationContext.filesDir, CRASH_DIR_NAME))
        }
    }

    @Synchronized
    fun init(context: Context) {
        initializeStorage(context)
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current !== this) defaultHandler = current
    }

    fun registerAsDefaultHandler() {
        Thread.setDefaultUncaughtExceptionHandler(this)
    }

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        val crashTime = System.currentTimeMillis()
        val crashLog = buildString {
            append("Time: ${Date(crashTime)}\n")
            append("Thread: ${thread.name}\n")
            append("Exception: ${throwable.javaClass.name}\n")
            append("Message: ${throwable.message}\n")
            append("StackTrace:\n${Log.getStackTraceString(throwable)}")
        }

        saveCrash(crashTime, crashLog)

        defaultHandler?.uncaughtException(thread, throwable)
    }

    private fun saveCrash(time: Long, log: String) {
        try {
            val file = requireStore().file("$time.crash")
            file.writeText(log)
            cleanupOldCrashes()
        } catch (e: Exception) {
            Log.e("DevToolCrashLogger", "Failed to save crash log", e)
        }
    }

    private fun cleanupOldCrashes() {
        val files = requireStore().files().toTypedArray()
        if (files.size > MAX_CRASH_FILES) {
            files.sortBy { it.nameWithoutExtension.toLongOrNull() ?: 0L }
            files.take(files.size - MAX_CRASH_FILES).forEach { it.delete() }
        }
    }

    fun getCrashMap(): Map<String, String> {
        val files = requireStore().files()
        return files
            .sortedByDescending { it.nameWithoutExtension.toLongOrNull() ?: 0L }
            .associate { file ->
                val content = try {
                    file.readText()
                } catch (e: Exception) {
                    Log.e("DevToolCrashLogger", "Failed to read crash file: ${file.name}", e)
                    throw e
                }
                file.nameWithoutExtension to content
            }
            .filter { it.value.isNotEmpty() }
    }

    fun getCrashCount(): Int = requireStore().files().size

    fun clearCrashes(): CrashDeletionResult = requireStore().clear()

    private fun requireStore(): CrashLogStore =
        checkNotNull(store) { "Crash log storage has not been initialized" }
}
