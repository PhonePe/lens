package com.phonepe.appandroid.lens.feature.database.model

import com.phonepe.appandroid.lens.core.routing.LensJsonWithNulls
import com.phonepe.appandroid.lens.feature.database.service.DatabaseScope
import com.phonepe.appandroid.lens.feature.database.service.DatabaseSqlGuard
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DatabaseApiModelsTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `database resolution accepts only existing children of database root`() {
        val root = temporaryFolder.newFolder("databases")
        val sibling = temporaryFolder.newFolder("databases-other")
        val db = File(root, "sample.db").apply { writeText("sqlite") }
        assertEquals(db.canonicalFile, DatabaseScope.resolve(root, db.name))

        listOf("", "../databases-other/sample.db", db.path, "sample.db-wal", "..", "sub/file.db").forEach { name ->
            try {
                DatabaseScope.resolve(root, name)
                throw AssertionError("Expected database name to be rejected: $name")
            } catch (_: IllegalArgumentException) {
            }
        }
        assertFalse(DatabaseScope.resolve(root, db.name).parentFile == sibling)
    }

    @Test
    fun `database resolution rejects symlinks outside the database root`() {
        val root = temporaryFolder.newFolder("databases")
        val outside = temporaryFolder.newFolder("outside")
        File(outside, "other.db").writeText("sqlite")
        Files.createSymbolicLink(File(root, "linked.db").toPath(), File(outside, "other.db").toPath())
        try {
            DatabaseScope.resolve(root, "linked.db")
            throw AssertionError("Expected an escaping database symlink to be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun `read SQL is limited to select and non-select batches require confirmation`() {
        assertTrue(DatabaseSqlGuard.readQueryAllowed("  SELECT * FROM records"))
        assertFalse(DatabaseSqlGuard.readQueryAllowed("WITH records AS (SELECT 1) SELECT * FROM records"))
        assertFalse(DatabaseSqlGuard.readQueryAllowed("DELETE FROM records"))
        assertFalse(DatabaseSqlGuard.requiresWriteConfirmation("SELECT"))
        assertTrue(DatabaseSqlGuard.requiresWriteConfirmation("UPDATE"))
        assertTrue(DatabaseSqlGuard.requiresWriteConfirmation("OTHER"))
    }

    @Test
    fun `typed row request preserves SQL value types`() {
        val request = LensJsonWithNulls.decodeFromString<DatabaseInsertRowRequest>(
            """{"dbName":"sample.db","tableName":"records","values":{"id":7,"active":true,"name":null,"metadata":{"source":"test"}}}"""
        )

        assertEquals(
            mapOf(
                "id" to 7L,
                "active" to true,
                "name" to null,
                "metadata" to """{"source":"test"}"""
            ),
            request.values?.toDatabaseValues()
        )
    }

    @Test
    fun `database envelope preserves null slots and the dynamic row payload`() {
        val data = LensJsonWithNulls.parseToJsonElement("""{"columns":["note"],"rows":[{"note":null}]}""")
        val response = DatabaseApiResponse(success = true, data = data)
        assertEquals(
            LensJsonWithNulls.parseToJsonElement(
                """{"success":true,"data":{"columns":["note"],"rows":[{"note":null}]},"errorCode":null,"message":null}"""
            ),
            LensJsonWithNulls.parseToJsonElement(LensJsonWithNulls.encodeToString<DatabaseApiResponse<JsonElement>>(response))
        )
    }
}
