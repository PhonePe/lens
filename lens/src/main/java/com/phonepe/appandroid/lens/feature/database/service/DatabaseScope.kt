package com.phonepe.appandroid.lens.feature.database.service

import android.content.Context
import java.io.File

internal object DatabaseScope {
    fun resolve(context: Context, name: String): File {
        val directory = context.getDatabasePath("scope-check").parentFile?.canonicalFile
            ?: throw IllegalArgumentException("Database directory is unavailable")
        return resolve(directory, name)
    }

    internal fun resolve(directory: File, name: String): File {
        require(name.isNotBlank() && name == File(name).name && !name.contains('\\') && name != "." && name != "..") {
            "A database name (not a path) is required"
        }
        require(!name.endsWith("-journal") && !name.endsWith("-wal") && !name.endsWith("-shm")) {
            "SQLite auxiliary files are not databases"
        }
        val canonicalDirectory = directory.canonicalFile
        val candidate = File(canonicalDirectory, name).canonicalFile
        require(candidate.parentFile == canonicalDirectory) { "Database must be inside the app's SQLite database directory" }
        require(candidate.isFile) { "SQLite database '$name' was not found" }
        return candidate
    }
}

internal object DatabaseSqlGuard {
    fun requiresWriteConfirmation(queryType: String): Boolean = queryType != "SELECT"

    fun readQueryAllowed(query: String): Boolean {
        val normalized = query.trim()
        return normalized.startsWith("SELECT", ignoreCase = true)
    }
}
