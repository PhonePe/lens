package com.phonepe.appandroid.lens.feature.crash.service

import com.phonepe.appandroid.lens.core.logging.LensLogger
import com.phonepe.appandroid.lens.feature.crash.CrashDeletionResult
import java.io.File
import java.io.IOException

internal class CrashLogStore(
    private val directory: File,
    private val deleteFile: (File) -> Boolean = File::delete
) {
    init {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Could not create crash log directory: $directory")
        }
    }

    fun files(): List<File> =
        directory.listFiles { file -> file.isFile && file.extension == "crash" }?.toList()
            ?: throw IOException("Could not list crash log directory: $directory")

    fun file(name: String): File = File(directory, name)

    fun clear(): CrashDeletionResult {
        val results = files().map { file ->
            try {
                deleteFile(file)
            } catch (error: SecurityException) {
                LensLogger.e("CrashLogStore", "Failed to delete crash log ${file.name}", error)
                false
            }
        }
        return CrashDeletionResult(results.count { it }, results.count { !it })
    }
}
