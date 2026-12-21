package com.phonepe.appandroid.lens.feature.export.service

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.phonepe.appandroid.lens.feature.export.model.ZipEntry
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.files.resolveScopedFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipOutputStream

internal object ExportService {

    private const val TAG = "ExportService"

    data class CreatedExport(val entry: ZipEntry, val databasesAdded: Int, val prefsAdded: Int)

    private fun getHistoryFile(context: Context) = File(context.cacheDir, "debug_history.json")

    @Synchronized
    fun getAllExports(context: Context): List<ZipEntry> {
        val historyFile = getHistoryFile(context)
        return if (historyFile.exists()) {
            try {
                parseExportHistory(historyFile.readText())
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read export history", e)
                throw e
            }
        } else {
            emptyList()
        }
    }

    @Synchronized
    fun createDebugZip(context: Context): CreatedExport {
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault()).format(Date())
        val zipFile = File.createTempFile("debug_${timestamp}_", ".zip", context.cacheDir)
        try {
            var databasesAdded = 0
            var prefsAdded = 0
            ZipOutputStream(FileOutputStream(zipFile)).use { zipOut ->
                collect("databases") {
                    filesIn(File(context.filesDir.parentFile, "databases")).filterNot { file ->
                        file.name.endsWith("-journal") || file.name.endsWith("-wal") || file.name.endsWith("-shm")
                    }.forEach { file ->
                        addFileToZip(file, zipOut, "databases/${file.name}")
                        databasesAdded++
                    }
                }
                collect("shared preferences") {
                    filesIn(File(context.filesDir.parentFile, "shared_prefs")).forEach { file ->
                        addFileToZip(file, zipOut, "shared_prefs/${file.name}")
                        prefsAdded++
                    }
                }
                collect("logcat") {
                    val process = ProcessBuilder("logcat", "-d").redirectErrorStream(true).start()
                    try {
                        zipOut.putNextEntry(java.util.zip.ZipEntry("logs/logcat.txt"))
                        process.inputStream.use { it.copyTo(zipOut) }
                        zipOut.closeEntry()
                        if (process.waitFor() != 0) throw IOException("logcat exited unsuccessfully")
                    } finally {
                        process.destroy()
                    }
                }
            }

            val entry = ZipEntry(timestamp, zipFile.name, zipFile.absolutePath)
            saveToHistory(context, entry)
            return CreatedExport(entry, databasesAdded, prefsAdded)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create complete export", e)
            if (!zipFile.delete() && zipFile.exists()) {
                Log.w(TAG, "Failed to remove incomplete export: ${zipFile.name}")
            }
            throw e
        }
    }

    private inline fun collect(component: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            throw IOException("Failed to collect $component: ${e.message}", e)
        }
    }

    private fun filesIn(directory: File): List<File> {
        if (!directory.exists()) return emptyList()
        return (directory.listFiles() ?: throw IOException("Could not list ${directory.name}"))
            .filter { it.isFile }
    }

    @Synchronized
    fun getZipFile(context: Context, id: String): File? {
        val file = resolveRecordedExport(context.cacheDir, getAllExports(context), id) ?: return null
        return file.takeIf { it.isFile }
    }

    @Synchronized
    fun deleteExport(context: Context, id: String): Boolean {
        return try {
            val file = getZipFile(context, id) ?: return false
            val deleted = file.delete()

            if (deleted) {
                // Remove from history
                val history = getAllExports(context).filter { it.fileName != id }
                saveHistory(context, history)
            }
            deleted
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete export", e)
            false
        }
    }

    @Synchronized
    fun clearAllExports(context: Context): Boolean {
        return try {
            val exports = getAllExports(context)
            val results = exports.map { export ->
                val file = getZipFile(context, export.fileName)
                file != null && file.delete()
            }
            if (results.all { it }) {
                val historyFile = getHistoryFile(context)
                !historyFile.exists() || historyFile.delete()
            } else {
                saveHistory(context, exports.filterIndexed { index, _ -> !results[index] })
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear exports", e)
            false
        }
    }

    private fun addFileToZip(file: File, zipOut: ZipOutputStream, entryName: String) {
        zipOut.putNextEntry(java.util.zip.ZipEntry(entryName))
        file.inputStream().use { it.copyTo(zipOut) }
        zipOut.closeEntry()
    }

    internal fun resolveRecordedExport(root: File, history: List<ZipEntry>, id: String): File? {
        if (id.isBlank() || File(id).name != id || !id.endsWith(".zip")) return null
        val candidate = try {
            resolveScopedFile(root, id)
        } catch (error: IllegalArgumentException) {
            return null
        }

        val canonicalRoot = root.canonicalFile
        if (candidate.parentFile != canonicalRoot || !candidate.name.endsWith(".zip")) return null
        return candidate.takeIf { file ->
            history.any { entry ->
                entry.fileName == file.name && File(entry.filePath).canonicalFile == file
            }
        }
    }

    private fun saveToHistory(context: Context, entry: ZipEntry) {
        val history = getAllExports(context).toMutableList()
        history.add(0, entry) // Add to beginning
        saveHistory(context, history)
    }

    internal fun parseExportHistory(text: String): List<ZipEntry> =
        requireNotNull(Gson().fromJson<List<ZipEntry>>(text, object : TypeToken<List<ZipEntry>>() {}.type)) {
            "Export history is empty or invalid"
        }

    private fun saveHistory(context: Context, history: List<ZipEntry>) {
        getHistoryFile(context).writeText(Gson().toJson(history))
    }
}
