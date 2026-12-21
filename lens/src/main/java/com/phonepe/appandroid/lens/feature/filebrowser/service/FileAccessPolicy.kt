package com.phonepe.appandroid.lens.feature.filebrowser.service

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Decides which paths the File Browser may touch.
 *
 * - App-owned storage (internal data dir, external app dir) is always accessible.
 * - Shared device storage (`/storage/emulated/0`) is accessible only after the user granted
 *   the storage permission ([StorageAccess]); until then it resolves to [Access.NeedsPermission].
 * - Everything else is [Access.Denied].
 */
internal class FileAccessPolicy(private val context: Context) {

    sealed class Access {
        data class Allowed(val file: File) : Access()
        data class NeedsPermission(val file: File) : Access()
        object Denied : Access()
    }

    data class Location(val id: String, val label: String, val icon: String, val dir: File, val shared: Boolean)

    private val dataDir: File = (context.filesDir.parentFile ?: context.filesDir).canonicalFile

    private val externalAppDir: File? =
        context.getExternalFilesDir(null)?.parentFile?.canonicalFile

    val sharedRoot: File? = runCatching {
        @Suppress("DEPRECATION")
        Environment.getExternalStorageDirectory()?.canonicalFile
    }.getOrNull()

    private val appRoots: List<File> = listOfNotNull(
        dataDir,
        context.cacheDir.canonicalFile,
        externalAppDir,
        context.externalCacheDir?.canonicalFile
    ).distinct()

    val defaultRoot: File get() = dataDir

    fun locations(): List<Location> = buildList {
        add(Location("app", "App data", "📱", dataDir, false))
        File(dataDir, "databases").takeIf { it.isDirectory }?.let { add(Location("databases", "Databases", "🗄️", it, false)) }
        File(dataDir, "shared_prefs").takeIf { it.isDirectory }?.let { add(Location("prefs", "Shared prefs", "⚙️", it, false)) }
        add(Location("files", "Files", "📄", context.filesDir.canonicalFile, false))
        add(Location("cache", "Cache", "🧹", context.cacheDir.canonicalFile, false))
        externalAppDir?.takeIf { it.isDirectory }?.let { add(Location("external", "External app files", "💽", it, false)) }
        sharedRoot?.let { add(Location("device", "Device storage", "📂", it, true)) }
    }

    fun access(path: String): Access {
        val candidate = runCatching { File(path).canonicalFile }.getOrNull() ?: return Access.Denied
        if (appRoots.any { candidate.isWithin(it) }) return Access.Allowed(candidate)
        val shared = sharedRoot ?: return Access.Denied
        if (!candidate.isWithin(shared)) return Access.Denied
        return if (StorageAccess.hasSharedAccess(context)) Access.Allowed(candidate) else Access.NeedsPermission(candidate)
    }

    /** Resolves [path] only when it is currently accessible. */
    fun resolve(path: String): File? = (access(path) as? Access.Allowed)?.file

    fun child(directory: File, fileName: String): File? {
        if (fileName.isBlank() || fileName != File(fileName).name) return null
        return resolve(File(directory, fileName).path)
    }

    /** Whether the directory is a root the user can't navigate above. */
    fun isRoot(dir: File): Boolean = dir in appRoots || dir == sharedRoot

    private fun File.isWithin(root: File): Boolean =
        this == root || path.startsWith(root.path + File.separator)
}
