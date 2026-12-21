package com.phonepe.appandroid.lens.feature.cache.service

import android.content.Context
import com.phonepe.appandroid.lens.core.files.deleteTreeWithoutFollowingLinks
import com.phonepe.appandroid.lens.core.files.resolveScopedFile
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*

/**
 * Service to browse and manage cached files
 * Provides access to cache directory, file metadata, and operations
 */
internal object CacheBrowserService {

    private const val TAG = "CacheBrowserService"

    @Serializable
    data class CacheFileInfo(
        val name: String,
        val path: String,
        val size: Long,
        val lastModified: Long,
        val extension: String,
        val isDirectory: Boolean,
        val mimeType: String,
        val readableSize: String,
        val lastModifiedFormatted: String
    )

    @Serializable
    data class CacheStats(
        val totalFiles: Int,
        val totalDirectories: Int,
        val totalSize: Long,
        val readableTotalSize: String,
        val cacheDirectory: String
    )

    /**
     * Get all cache files and directories
     */
    fun getAllCacheFiles(context: Context, path: String = ""): List<CacheFileInfo> {
        Log.d(TAG, "=== getAllCacheFiles called ===")
        Log.d(TAG, "Path parameter: '$path'")

        val result = mutableListOf<CacheFileInfo>()

        val baseDir = resolveScopedFile(context.cacheDir, path, allowRoot = true)

        Log.d(TAG, "Base directory: ${baseDir.absolutePath}")
        Log.d(TAG, "Base directory exists: ${baseDir.exists()}")
        Log.d(TAG, "Base directory isDirectory: ${baseDir.isDirectory}")

        if (!baseDir.exists() || !baseDir.isDirectory) {
            throw FileNotFoundException("Cache directory does not exist: $path")
        }

        val files = baseDir.listFiles() ?: throw IOException("Could not list cache directory: $path")
        Log.d(TAG, "Number of files in directory: ${files.size}")

        files.forEach { file ->
            try {
                if (file.canonicalFile != file.absoluteFile) {
                    Log.w(TAG, "Skipping symbolic link: ${file.absolutePath}")
                    return@forEach
                }
                Log.d(TAG, "Processing file: ${file.name}, isDir: ${file.isDirectory}")
                val size = if (file.isDirectory) getDirectorySize(file) else file.length()
                result.add(
                    CacheFileInfo(
                        name = file.name,
                        path = file.absolutePath,
                        size = size,
                        lastModified = file.lastModified(),
                        extension = file.extension,
                        isDirectory = file.isDirectory,
                        mimeType = getMimeType(file),
                        readableSize = formatFileSize(size),
                        lastModifiedFormatted = formatDate(file.lastModified())
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error processing file: ${file.name}", e)
            }
        }

        Log.d(TAG, "Total files processed: ${result.size}")
        return result.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    /**
     * Get cache statistics
     */
    fun getCacheStats(context: Context): CacheStats {
        Log.d(TAG, "=== getCacheStats called ===")
        val appDataDir = context.cacheDir.canonicalFile
        Log.d(TAG, "App data directory: ${appDataDir.absolutePath}")

        var totalFiles = 0
        var totalDirs = 0
        var totalSize = 0L

        fun countFiles(dir: File) {
            dir.listFiles()?.forEach { file ->
                if (file.canonicalFile != file.absoluteFile) return@forEach
                if (file.isDirectory) {
                    totalDirs++
                    countFiles(file)
                } else {
                    totalFiles++
                    totalSize += file.length()
                }
            }
        }

        countFiles(appDataDir)

        Log.d(TAG, "Cache stats - Files: $totalFiles, Dirs: $totalDirs, Size: $totalSize bytes")

        return CacheStats(
            totalFiles = totalFiles,
            totalDirectories = totalDirs,
            totalSize = totalSize,
            readableTotalSize = formatFileSize(totalSize),
            cacheDirectory = appDataDir.absolutePath
        )
    }

    /**
     * Get file content as string (for text files)
     */
    fun getFileContent(context: Context, filePath: String, maxSize: Long = 1024 * 1024): String? {
        val file = resolveScopedFile(context.cacheDir, filePath)
        if (!file.isFile) return null
        if (file.length() > maxSize) {
            return "File too large to display (${formatFileSize(file.length())}). Maximum size: ${formatFileSize(maxSize)}"
        }
        return if (isTextFile(file)) file.readText()
        else "Binary file (${formatFileSize(file.length())}). Use download to view."
    }

    /**
     * Delete a file or directory
     */
    fun deleteFile(context: Context, filePath: String): Boolean {
        return try {
            val file = resolveScopedFile(context.cacheDir, filePath)

            if (file.exists()) {
                if (file.isDirectory) {
                    deleteTreeWithoutFollowingLinks(file)
                } else {
                    file.delete()
                }
            } else {
                false
            }
        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("CacheBrowserService", "Error deleting file: $filePath", e)
            false
        }
    }

    /**
     * Clear all cache
     */
    fun clearAllCache(context: Context): Boolean {
        return try {
            val cacheDir = context.cacheDir.canonicalFile
            val children = cacheDir.listFiles() ?: return false
            val deleted = children.map(::deleteTreeWithoutFollowingLinks).all { it }
            if (!deleted) Log.w(TAG, "Could not completely clear cache directory")
            deleted
        } catch (e: Exception) {
            com.phonepe.appandroid.lens.core.logging.LensLogger.e("CacheBrowserService", "Error clearing cache", e)
            false
        }
    }

    /**
     * Search for files by name
     */
    fun searchFiles(context: Context, query: String): List<CacheFileInfo> {
        val result = mutableListOf<CacheFileInfo>()
        val lowerQuery = query.lowercase()

        fun searchInDirectory(dir: File) {
            dir.listFiles()?.forEach { file ->
                if (file.canonicalFile != file.absoluteFile) return@forEach
                if (file.name.lowercase().contains(lowerQuery)) {
                    val size = if (file.isDirectory) getDirectorySize(file) else file.length()
                    result.add(
                        CacheFileInfo(
                            name = file.name,
                            path = file.absolutePath,
                            size = size,
                            lastModified = file.lastModified(),
                            extension = file.extension,
                            isDirectory = file.isDirectory,
                            mimeType = getMimeType(file),
                            readableSize = formatFileSize(size),
                            lastModifiedFormatted = formatDate(file.lastModified())
                        )
                    )
                }

                if (file.isDirectory) {
                    searchInDirectory(file)
                }
            }
        }

        searchInDirectory(context.cacheDir.canonicalFile)
        return result.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    /**
     * Get directory size recursively
     */
    private fun getDirectorySize(dir: File): Long {
        var size = 0L
        dir.listFiles()?.forEach { file ->
            if (file.canonicalFile != file.absoluteFile) return@forEach
            size += if (file.isDirectory) {
                getDirectorySize(file)
            } else {
                file.length()
            }
        }
        return size
    }

    /**
     * Get MIME type based on file extension
     */
    private fun getMimeType(file: File): String {
        if (file.isDirectory) return "directory"

        return when (file.extension.lowercase()) {
            // Images
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "bmp" -> "image/bmp"

            // Text
            "txt" -> "text/plain"
            "json" -> "application/json"
            "xml" -> "application/xml"
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "js" -> "application/javascript"

            // Documents
            "pdf" -> "application/pdf"
            "doc", "docx" -> "application/msword"
            "xls", "xlsx" -> "application/vnd.ms-excel"

            // Archives
            "zip" -> "application/zip"
            "tar" -> "application/x-tar"
            "gz" -> "application/gzip"

            // Video
            "mp4" -> "video/mp4"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"

            // Audio
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"

            else -> "application/octet-stream"
        }
    }

    /**
     * Check if file is text-based
     */
    private fun isTextFile(file: File): Boolean {
        val textExtensions = setOf(
            "txt", "json", "xml", "html", "htm", "css", "js",
            "log", "md", "csv", "java", "kt", "py", "c", "cpp", "h"
        )
        return file.extension.lowercase() in textExtensions
    }

    /**
     * Format file size to human-readable format
     */
    private fun formatFileSize(size: Long): String {
        if (size <= 0) return "0 B"

        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (Math.log10(size.toDouble()) / Math.log10(1024.0)).toInt()

        return String.format(
            "%.2f %s",
            size / Math.pow(1024.0, digitGroups.toDouble()),
            units[digitGroups]
        )
    }

    /**
     * Format date to readable format
     */
    private fun formatDate(timestamp: Long): String {
        val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm:ss", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }

}
