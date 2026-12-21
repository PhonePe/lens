package com.phonepe.appandroid.lens.core.files

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScopedFilesTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `only paths inside the root are accepted`() {
        val root = temporaryFolder.newFolder("cache")
        val sibling = temporaryFolder.newFolder("cache-other")
        val file = File(root, "nested/file.txt")
        assertEquals(file.canonicalFile, resolveScopedFile(root, "nested/file.txt"))
        assertEquals(file.canonicalFile, resolveScopedFile(root, file.path))
        assertEquals(root.canonicalFile, resolveScopedFile(root, "", allowRoot = true))
        assertThrows(IllegalArgumentException::class.java) { resolveScopedFile(root, "") }
        assertThrows(IllegalArgumentException::class.java) { resolveScopedFile(root, "../cache-other/file.txt") }
        assertThrows(IllegalArgumentException::class.java) { resolveScopedFile(root, File(sibling, "file.txt").path) }
    }

    @Test
    fun `symlinks cannot escape the root`() {
        val root = temporaryFolder.newFolder("cache")
        val outside = temporaryFolder.newFolder("outside")
        Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath())
        assertThrows(IllegalArgumentException::class.java) { resolveScopedFile(root, "link/private.txt") }
    }

    @Test
    fun `deleting a directory never traverses its symlinks`() {
        val root = temporaryFolder.newFolder("cache")
        val outside = temporaryFolder.newFolder("outside")
        val secret = File(outside, "keep.txt").apply { writeText("keep") }
        val directory = File(root, "nested").apply { mkdir() }
        Files.createSymbolicLink(File(directory, "link").toPath(), outside.toPath())
        assertTrue(deleteTreeWithoutFollowingLinks(directory))
        assertTrue(secret.exists())
    }
}
