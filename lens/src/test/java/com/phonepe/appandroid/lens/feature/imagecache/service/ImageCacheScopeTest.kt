package com.phonepe.appandroid.lens.feature.imagecache.service

import com.phonepe.appandroid.lens.feature.imagecache.routes.ImagePagination
import com.phonepe.appandroid.lens.feature.imagecache.routes.parseImagePagination
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImageCacheScopeTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `only files within a cache root are authorized`() {
        val cache = temporaryFolder.newFolder("cache")
        val sibling = temporaryFolder.newFolder("cache-other")
        val files = temporaryFolder.newFolder("files")
        val roots = listOf(cache)
        val valid = File(cache, "picture.png")
        assertEquals(valid.canonicalFile, ImageCacheService.resolveCacheFile(roots, valid.path))
        assertNull(ImageCacheService.resolveCacheFile(roots, File(sibling, "picture.png").path))
        assertNull(ImageCacheService.resolveCacheFile(roots, File(files, "picture.png").path))
        assertNull(ImageCacheService.resolveCacheFile(roots, File(cache, "../files/picture.png").path))
        assertNull(ImageCacheService.resolveCacheFile(roots, "picture.png"))
    }

    @Test
    fun `escaping symlinks cannot be resolved`() {
        val cache = temporaryFolder.newFolder("cache")
        val outside = temporaryFolder.newFolder("outside")
        val target = File(outside, "picture.png").apply { writeText("image") }
        val link = File(cache, "link.png")
        Files.createSymbolicLink(link.toPath(), target.toPath())
        assertNull(ImageCacheService.resolveCacheFile(listOf(cache), link.path))
    }

    @Test
    fun `pagination validates explicit values and bounds`() {
        assertEquals(ImagePagination(0, 50), parseImagePagination(null, null))
        assertEquals(ImagePagination(Int.MAX_VALUE, 100), parseImagePagination("2147483647", "100"))
        for ((page, size) in listOf("-1" to "50", "abc" to "50", "0" to "0", "0" to "-1", "0" to "101", "0" to "abc")) {
            assertNull(parseImagePagination(page, size))
        }
    }
}
