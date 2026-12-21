package com.phonepe.appandroid.lens.feature.export.service

import com.phonepe.appandroid.lens.feature.export.model.ZipEntry
import com.phonepe.appandroid.lens.feature.export.service.ExportService.resolveRecordedExport
import com.phonepe.appandroid.lens.feature.export.service.ExportService.parseExportHistory
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExportScopeTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `export history parses as typed entries`() {
        val entries = parseExportHistory("""[{"timestamp":"time","fileName":"debug.zip","filePath":"/cache/debug.zip"}]""")
        assertEquals(ZipEntry("time", "debug.zip", "/cache/debug.zip"), entries.single())
    }

    @Test
    fun `only recorded zip files inside cache root are accepted`() {
        val root = temporaryFolder.newFolder("cache")
        val other = temporaryFolder.newFolder("cache-other")
        val valid = File(root, "debug.zip")
        val history = listOf(ZipEntry("time", valid.name, valid.path))
        assertEquals(valid.canonicalFile, resolveRecordedExport(root, history, valid.name))
        assertNull(resolveRecordedExport(root, history, "other.zip"))
        assertNull(resolveRecordedExport(root, history, valid.path))
        assertNull(resolveRecordedExport(root, history, File(other, "debug.zip").path))
        assertNull(resolveRecordedExport(root, history, "../cache-other/debug.zip"))
    }

    @Test
    fun `a recorded path cannot authorize a symlink outside cache`() {
        val root = temporaryFolder.newFolder("cache")
        val outside = temporaryFolder.newFolder("outside")
        val target = File(outside, "debug.zip").apply { writeText("test") }
        val link = File(root, "debug.zip")
        Files.createSymbolicLink(link.toPath(), target.toPath())
        val history = listOf(ZipEntry("time", link.name, link.path))
        assertNull(resolveRecordedExport(root, history, link.name))
    }
}
