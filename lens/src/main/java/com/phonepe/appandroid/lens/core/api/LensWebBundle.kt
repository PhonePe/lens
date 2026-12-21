package com.phonepe.appandroid.lens.core.api

import android.content.Context
import java.io.InputStream

/**
 * A web feature's files. Implementations may read APK assets, local storage, or another source.
 * Paths are relative to the bundle and validated by Lens before opening.
 */
interface LensWebBundle {
    val entryPoint: String get() = "index.html"
    fun open(context: Context, path: String): InputStream
}

class AssetLensWebBundle(private val directory: String) : LensWebBundle {
    override fun open(context: Context, path: String): InputStream =
        context.assets.open("$directory/$path")
}

internal fun isValidWebPath(path: String): Boolean =
    path.isNotEmpty() && !path.contains('\\') && !path.contains('\u0000') &&
        path.split('/').all { it.isNotEmpty() && it != "." && it != ".." }
