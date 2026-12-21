package com.phonepe.appandroid.lens.core.files

import java.io.File

/** Resolves a path beneath a canonical root, rejecting traversal and sibling-prefix matches. */
internal fun resolveScopedFile(root: File, path: String, allowRoot: Boolean = false): File {
    val canonicalRoot = root.canonicalFile
    val candidate = if (path.isEmpty()) canonicalRoot else {
        val requested = File(path)
        (if (requested.isAbsolute) requested else File(canonicalRoot, path)).canonicalFile
    }
    val rootPath = canonicalRoot.path
    val descendantPrefix = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
    require(if (candidate == canonicalRoot) allowRoot else candidate.path.startsWith(descendantPrefix)) {
        "Path is outside the permitted directory"
    }
    return candidate
}

/** Deletes links themselves rather than traversing them. */
internal fun deleteTreeWithoutFollowingLinks(file: File): Boolean {
    val parent = file.absoluteFile.parentFile
    val normalized = if (parent == null) file.absoluteFile else File(parent.canonicalFile, file.name)
    if (file.canonicalFile != normalized) return file.delete()
    if (!file.isDirectory) return file.delete()
    val children = file.listFiles() ?: return false
    val childrenDeleted = children.map(::deleteTreeWithoutFollowingLinks).all { it }
    return file.delete() && childrenDeleted
}
