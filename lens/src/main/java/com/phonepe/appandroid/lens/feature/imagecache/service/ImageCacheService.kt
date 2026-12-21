package com.phonepe.appandroid.lens.feature.imagecache.service

import android.content.Context
import android.graphics.BitmapFactory
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.files.resolveScopedFile
import kotlinx.serialization.Serializable
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Service to browse and manage cached images from various image loading libraries
 * Supports: Coil, Glide, Picasso, Fresco, and generic image caches
 */
internal object ImageCacheService {

    private const val TAG = "ImageCacheService"

    // Known cache directory patterns for various image loading libraries
    private val IMAGE_CACHE_PATTERNS = mapOf(
        "coil" to listOf(
            "image_cache", "coil_image_cache", "coil_disk_cache", "coil",
            ".coil-image-cache", "coil-image-cache", "diskcache", "coil_memory_cache"
        ),
        "glide" to listOf(
            "image_manager_disk_cache", "glide_disk_cache", "glide",
            "glide_cache", "GlideDiskCache", "glide4", "DiskLruCache"
        ),
        "picasso" to listOf("picasso-cache", "picasso_cache", "picasso"),
        "fresco" to listOf("image_cache", "fresco_cache", "fresco", "imagepipeline_cache"),
        "okhttp" to listOf("http", "okhttp_cache", "okhttp3_cache", "okhttp"),
        "other" to listOf("images", "img_cache", "thumbnails", "image", "photos", "cache")
    )

    // Files to skip (journal files, metadata, etc.)
    private val SKIP_FILES = setOf(
        "journal", "journal.tmp", "journal.bkp", "clean", "dirty",
        ".journal", ".tmp", "DIRTY", "CLEAN", "READ", "REMOVE"
    )

    // Supported image extensions
    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg", "ico"
    )

    @Serializable
    data class CachedImage(
        val path: String,
        val name: String,
        val size: Long,
        val readableSize: String,
        val lastModified: Long,
        val lastModifiedFormatted: String,
        val library: String,
        val extension: String,
        val mimeType: String,
        val width: Int = 0,
        val height: Int = 0,
        val relativePath: String
    )

    @Serializable
    data class CacheStats(
        val totalImages: Int,
        val totalSize: Long,
        val readableTotalSize: String,
        val byLibrary: Map<String, LibraryStats>,
        val libraries: List<String>
    )

    @Serializable
    data class LibraryStats(
        val imageCount: Int,
        val totalSize: Long,
        val readableSize: String,
        val directories: List<String>
    )

    @Serializable
    data class ImagePage(
        val images: List<CachedImage>,
        val totalImages: Int,
        val page: Int,
        val pageSize: Int,
        val totalPages: Int,
        val hasMore: Boolean,
        val library: String? = null,
        val query: String? = null
    )

    @Serializable
    data class ImageMetadata(
        val path: String,
        val name: String,
        val size: Long,
        val readableSize: String,
        val lastModified: Long,
        val lastModifiedFormatted: String,
        val width: Int,
        val height: Int,
        val mimeType: String,
        val library: String
    )

    @Serializable
    data class ImageDeleteResult(
        val success: Boolean,
        val error: String? = null
    )

    @Serializable
    data class ImageClearResult(
        val success: Boolean,
        val deletedCount: Int,
        val failedCount: Int,
        val deletedSize: Long,
        val readableDeletedSize: String,
        val library: String,
        val error: String? = null
    )

    class ImageCachePathException(message: String) : IllegalArgumentException(message)

    /**
     * Get all cached images from the app's cache directories
     */
    fun getAllCachedImages(context: Context, page: Int = 0, pageSize: Int = 50): ImagePage {
        val allImages = mutableListOf<CachedImage>()

        try {
            scanAllCacheLocations(context, allImages)

            // Remove duplicates based on path
            val uniqueImages = allImages.distinctBy { it.path }

            // Sort by last modified (newest first)
            val sortedImages = uniqueImages.sortedByDescending { it.lastModified }

            // Calculate pagination
            val totalImages = sortedImages.size
            val startIndex = minOf(page.toLong() * pageSize, totalImages.toLong()).toInt()
            val endIndex = minOf(startIndex.toLong() + pageSize, totalImages.toLong()).toInt()
            val pagedImages = if (startIndex < totalImages) {
                sortedImages.subList(startIndex, endIndex)
            } else {
                emptyList()
            }

            return ImagePage(
                images = pagedImages,
                totalImages = totalImages,
                page = page,
                pageSize = pageSize,
                totalPages = (totalImages + pageSize - 1) / pageSize,
                hasMore = endIndex < totalImages
            )

        } catch (e: Exception) {
            Log.e(TAG, "Error getting cached images", e)
            throw e
        }
    }

    /**
     * Get cached images filtered by library
     */
    fun getImagesByLibrary(context: Context, library: String, page: Int = 0, pageSize: Int = 50): ImagePage {
        val allImages = mutableListOf<CachedImage>()

        try {
            // Scan all possible cache locations
            scanAllCacheLocations(context, allImages)

            // Remove duplicates
            val uniqueImages = allImages.distinctBy { it.path }

            // Filter by library
            val filteredImages = if (library.lowercase() == "all") {
                uniqueImages
            } else {
                uniqueImages.filter { it.library.lowercase() == library.lowercase() }
            }

            // Sort by last modified (newest first)
            val sortedImages = filteredImages.sortedByDescending { it.lastModified }

            // Calculate pagination
            val totalImages = sortedImages.size
            val startIndex = minOf(page.toLong() * pageSize, totalImages.toLong()).toInt()
            val endIndex = minOf(startIndex.toLong() + pageSize, totalImages.toLong()).toInt()
            val pagedImages = if (startIndex < totalImages) {
                sortedImages.subList(startIndex, endIndex)
            } else {
                emptyList()
            }

            return ImagePage(
                images = pagedImages,
                totalImages = totalImages,
                page = page,
                pageSize = pageSize,
                totalPages = (totalImages + pageSize - 1) / pageSize,
                hasMore = endIndex < totalImages,
                library = library
            )

        } catch (e: Exception) {
            Log.e(TAG, "Error getting images by library", e)
            throw e
        }
    }

    /**
     * Search cached images by filename
     */
    fun searchImages(context: Context, query: String, page: Int = 0, pageSize: Int = 50): ImagePage {
        val allImages = mutableListOf<CachedImage>()

        try {
            // Scan all possible cache locations
            scanAllCacheLocations(context, allImages)

            // Remove duplicates
            val uniqueImages = allImages.distinctBy { it.path }

            // Filter by search query
            val filteredImages = uniqueImages.filter { image ->
                image.name.contains(query, ignoreCase = true) ||
                image.path.contains(query, ignoreCase = true) ||
                image.library.contains(query, ignoreCase = true)
            }

            // Sort by last modified (newest first)
            val sortedImages = filteredImages.sortedByDescending { it.lastModified }

            // Calculate pagination
            val totalImages = sortedImages.size
            val startIndex = minOf(page.toLong() * pageSize, totalImages.toLong()).toInt()
            val endIndex = minOf(startIndex.toLong() + pageSize, totalImages.toLong()).toInt()
            val pagedImages = if (startIndex < totalImages) {
                sortedImages.subList(startIndex, endIndex)
            } else {
                emptyList()
            }

            return ImagePage(
                images = pagedImages,
                totalImages = totalImages,
                page = page,
                pageSize = pageSize,
                totalPages = (totalImages + pageSize - 1) / pageSize,
                hasMore = endIndex < totalImages,
                query = query
            )

        } catch (e: Exception) {
            Log.e(TAG, "Error searching images", e)
            throw e
        }
    }

    /**
     * Get cache statistics
     */
    fun getCacheStats(context: Context): CacheStats {
        val allImages = mutableListOf<CachedImage>()

        try {
            // Scan all possible cache locations
            scanAllCacheLocations(context, allImages)

            // Remove duplicates
            val uniqueImages = allImages.distinctBy { it.path }

            // Calculate stats by library
            val byLibrary = uniqueImages.groupBy { it.library }
            val libraryStats = mutableMapOf<String, LibraryStats>()

            byLibrary.forEach { (library, images) ->
                val totalSize = images.sumOf { it.size }
                val directories = images.map {
                    File(it.path).parentFile?.absolutePath ?: ""
                }.distinct()

                libraryStats[library] = LibraryStats(
                    imageCount = images.size,
                    totalSize = totalSize,
                    readableSize = formatFileSize(totalSize),
                    directories = directories
                )
            }

            val totalSize = uniqueImages.sumOf { it.size }

            return CacheStats(
                totalImages = uniqueImages.size,
                totalSize = totalSize,
                readableTotalSize = formatFileSize(totalSize),
                byLibrary = libraryStats,
                libraries = byLibrary.keys.toList()
            )

        } catch (e: Exception) {
            Log.e(TAG, "Error getting cache stats", e)
            throw e
        }
    }

    /**
     * Get image file as bytes for serving
     */
    fun getImageBytes(context: Context, path: String): ByteArray? {
        val file = resolveCacheFile(cacheRoots(context), path)
        if (file == null) {
            Log.w(TAG, "Security: Attempted to access file outside allowed directories: $path")
            return null
        }
        return if (isImageFile(file)) file.readBytes() else null
    }

    /**
     * Get image metadata
     */
    fun getImageMetadata(context: Context, path: String): ImageMetadata {
        try {
            val file = resolveCacheFile(cacheRoots(context), path)
            if (file == null) {
                throw ImageCachePathException("Access denied")
            }

            if (!isImageFile(file)) {
                throw ImageCachePathException("File not found")
            }

            // Get image dimensions
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.path, options)

            return ImageMetadata(
                path = path,
                name = file.name,
                size = file.length(),
                readableSize = formatFileSize(file.length()),
                lastModified = file.lastModified(),
                lastModifiedFormatted = formatDate(file.lastModified()),
                width = options.outWidth,
                height = options.outHeight,
                mimeType = options.outMimeType ?: getMimeType(file.extension),
                library = detectLibrary(file.absolutePath)
            )

        } catch (e: Exception) {
            if (e is ImageCachePathException) throw e
            Log.e(TAG, "Error getting image metadata", e)
            throw e
        }
    }

    /**
     * Delete a specific cached image
     */
    fun deleteImage(context: Context, path: String): ImageDeleteResult {
        try {
            val file = resolveCacheFile(cacheRoots(context), path)
            if (file == null) {
                throw ImageCachePathException("Access denied")
            }

            if (!isImageFile(file)) {
                throw ImageCachePathException("File not found")
            }

            val deleted = file.delete()
            return ImageDeleteResult(deleted, if (deleted) null else "Failed to delete file")

        } catch (e: Exception) {
            if (e is ImageCachePathException) throw e
            Log.e(TAG, "Error deleting image", e)
            throw e
        }
    }

    /**
     * Clear all cached images for a specific library
     */
    fun clearLibraryCache(context: Context, library: String): ImageClearResult {
        var deletedCount = 0
        var deletedSize = 0L
        var failedCount = 0

        try {
            val allImages = mutableListOf<CachedImage>()

            // Scan all possible cache locations
            scanAllCacheLocations(context, allImages)

            // Remove duplicates
            val uniqueImages = allImages.distinctBy { it.path }

            val toDelete = if (library.lowercase() == "all") {
                uniqueImages
            } else {
                uniqueImages.filter { it.library.lowercase() == library.lowercase() }
            }

            toDelete.forEach { image ->
                try {
                    val file = resolveCacheFile(cacheRoots(context), image.path)
                    if (file != null && isImageFile(file) && file.delete()) {
                        deletedCount++
                        deletedSize += image.size
                    } else {
                        failedCount++
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error deleting: ${image.path}", e)
                    failedCount++
                }
            }

            return ImageClearResult(
                success = failedCount == 0,
                deletedCount = deletedCount,
                failedCount = failedCount,
                deletedSize = deletedSize,
                readableDeletedSize = formatFileSize(deletedSize),
                library = library,
                error = if (failedCount > 0) "Some images could not be deleted" else null
            )

        } catch (e: Exception) {
            Log.e(TAG, "Error clearing library cache", e)
            throw e
        }
    }

    // ==================== Private Helper Functions ====================

    /**
     * Scan all possible cache locations where images might be stored
     */
    private fun scanAllCacheLocations(context: Context, images: MutableList<CachedImage>) {
        cacheRoots(context).forEach { dir ->
            scanForImages(dir, dir.absolutePath, images)
        }
    }

    private fun cacheRoots(context: Context): List<File> =
        listOfNotNull(context.cacheDir, context.externalCacheDir).map { it.canonicalFile }.distinct()

    internal fun resolveCacheFile(roots: List<File>, path: String): File? {
        if (path.isBlank() || !File(path).isAbsolute) return null
        for (root in roots) {
            try {
                return resolveScopedFile(root, path)
            } catch (_: IllegalArgumentException) {
                // Try the next cache root.
            }
        }
        return null
    }

    private fun scanForImages(directory: File, rootPath: String, images: MutableList<CachedImage>) {
        try {
            if (!directory.exists() || !directory.isDirectory) return

            directory.listFiles()?.forEach { file ->
                val root = File(rootPath).canonicalFile
                val expected = File(file.parentFile.canonicalFile, file.name)
                if (file.canonicalFile != expected || resolveCacheFile(listOf(root), file.path) == null) return@forEach
                if (file.isDirectory) {
                    scanForImages(file, rootPath, images)
                } else if (isImageFile(file)) {
                    try {
                        val image = createCachedImage(file, rootPath)
                        images.add(image)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error processing image: ${file.absolutePath}", e)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error scanning directory: ${directory.absolutePath}", e)
        }
    }

    private fun isImageFile(file: File): Boolean {
        if (!file.isFile) return false

        // Skip journal and metadata files
        if (file.name in SKIP_FILES || file.name.startsWith(".")) return false
        if (file.name.endsWith(".journal") || file.name.endsWith(".tmp.0") || file.name.contains("journal")) return false

        // Skip very small files (likely metadata)
        if (file.length() < 100) return false

        val extension = file.extension.lowercase()
        if (extension in IMAGE_EXTENSIONS) return true

        // Check for Coil/Glide disk cache files (often have .0, .1, .tmp extensions or no extension)
        // These are typically hashed filenames with numeric suffixes
        if (extension.matches(Regex("\\d+")) || extension == "tmp" || extension.isEmpty()) {
            return checkImageMagicBytes(file)
        }

        // Check for files without extension by reading magic bytes
        if (extension.length > 5) {
            return checkImageMagicBytes(file)
        }

        // For any other extension, check magic bytes if file size suggests it could be an image
        if (file.length() > 1000) {
            return checkImageMagicBytes(file)
        }

        return false
    }

    private fun checkImageMagicBytes(file: File): Boolean {
        return try {
            if (file.length() < 12) return false

            val bytes = ByteArray(12)
            file.inputStream().use { it.read(bytes) }

            // Check common image magic bytes
            when {
                // JPEG: FF D8 FF
                bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> true
                // PNG: 89 50 4E 47 0D 0A 1A 0A
                bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> true
                // GIF: 47 49 46 38
                bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte() && bytes[3] == 0x38.toByte() -> true
                // WEBP: 52 49 46 46 ... 57 45 42 50 (RIFF....WEBP)
                bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
                bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() && bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte() -> true
                // BMP: 42 4D
                bytes[0] == 0x42.toByte() && bytes[1] == 0x4D.toByte() -> true
                // ICO: 00 00 01 00
                bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() && bytes[2] == 0x01.toByte() && bytes[3] == 0x00.toByte() -> true
                // HEIC/HEIF: Check for ftyp box
                bytes[4] == 0x66.toByte() && bytes[5] == 0x74.toByte() && bytes[6] == 0x79.toByte() && bytes[7] == 0x70.toByte() -> true
                // AVIF
                bytes[4] == 0x66.toByte() && bytes[5] == 0x74.toByte() && bytes[6] == 0x79.toByte() && bytes[7] == 0x70.toByte() -> true
                else -> false
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun createCachedImage(file: File, rootPath: String): CachedImage {
        val library = detectLibrary(file.absolutePath)
        val extension = file.extension.lowercase().ifEmpty { detectExtensionFromMagicBytes(file) }

        // Get dimensions (optional, can be slow for many files)
        var width = 0
        var height = 0
        try {
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.absolutePath, options)
            width = options.outWidth
            height = options.outHeight
        } catch (e: Exception) {
            // Ignore dimension errors
        }

        return CachedImage(
            path = file.absolutePath,
            name = file.name,
            size = file.length(),
            readableSize = formatFileSize(file.length()),
            lastModified = file.lastModified(),
            lastModifiedFormatted = formatDate(file.lastModified()),
            library = library,
            extension = extension,
            mimeType = getMimeType(extension),
            width = width,
            height = height,
            relativePath = file.absolutePath.removePrefix(rootPath).removePrefix("/")
        )
    }

    private fun detectLibrary(path: String): String {
        val lowerPath = path.lowercase()

        IMAGE_CACHE_PATTERNS.forEach { (library, patterns) ->
            if (patterns.any { pattern -> lowerPath.contains(pattern) }) {
                return library.replaceFirstChar { it.uppercase() }
            }
        }

        return "Other"
    }

    private fun detectExtensionFromMagicBytes(file: File): String {
        return try {
            if (file.length() < 8) return "unknown"

            val bytes = ByteArray(8)
            file.inputStream().use { it.read(bytes) }

            when {
                bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
                bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "png"
                bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() -> "gif"
                bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() -> "webp"
                bytes[0] == 0x42.toByte() && bytes[1] == 0x4D.toByte() -> "bmp"
                else -> "unknown"
            }
        } catch (e: Exception) {
            "unknown"
        }
    }

    private fun getMimeType(extension: String): String {
        return when (extension.lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "ico" -> "image/x-icon"
            "heic", "heif" -> "image/heic"
            else -> "image/unknown"
        }
    }

    private fun formatFileSize(size: Long): String {
        return when {
            size < 1024 -> "$size B"
            size < 1024 * 1024 -> String.format("%.1f KB", size / 1024.0)
            size < 1024 * 1024 * 1024 -> String.format("%.1f MB", size / (1024.0 * 1024.0))
            else -> String.format("%.1f GB", size / (1024.0 * 1024.0 * 1024.0))
        }
    }

    private fun formatDate(timestamp: Long): String {
        return try {
            val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
            sdf.format(Date(timestamp))
        } catch (e: Exception) {
            "Unknown"
        }
    }
}
