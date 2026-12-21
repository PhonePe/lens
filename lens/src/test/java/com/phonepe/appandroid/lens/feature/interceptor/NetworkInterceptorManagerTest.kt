package com.phonepe.appandroid.lens.feature.interceptor

import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.feature.interceptor.routes.parseImportedRules
import com.phonepe.appandroid.lens.feature.interceptor.routes.toResponse
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkInterceptorManagerTest {
    @Test
    fun `rule import keeps defaults and ignores exported identifiers`() {
        val rule = parseImportedRules(
            """[{"id":"exported-id","urlPattern":"/fixture","responseCode":201.0,"responseHeaders":{"X-Test":"ok"}}]"""
        ).single()
        assertNotEquals("exported-id", rule.id)
        assertEquals("Imported Rule", rule.name)
        assertEquals(201, rule.responseCode)
        assertEquals(mapOf("X-Test" to "ok"), rule.responseHeaders)

        assertThrows(IllegalArgumentException::class.java) {
            parseImportedRules("""[{"urlPattern":"/fixture","responseHeaders":{"X-Test":12}}]""")
        }
    }

    @Test
    fun `history includes headers and bodies only in the detail payload`() {
        val hit = InterceptorHistoryEntry(
            method = "GET", url = "https://example.test/fixture", ruleId = "r1", ruleName = "Rule",
            responseCode = 200, responseMessage = "OK", responseHeaders = mapOf("X-Test" to "ok")
        )
        val summary = LensJson.encodeToString(hit.toResponse())
        val detail = LensJson.encodeToString(hit.toResponse(includeDetails = true))
        val details = setOf("requestHeaders", "requestBody", "responseHeaders", "responseBody")

        val summaryKeys = LensJson.decodeFromString<JsonObject>(summary).keys
        val detailPayload = LensJson.decodeFromString<JsonObject>(detail)
        assertEquals(details, detailPayload.keys - summaryKeys)
        assertEquals(JsonPrimitive(""), detailPayload["requestBody"])
    }

    @Test
    fun `recording settings belong to each interceptor manager`() {
        val first = NetworkInterceptorManager()
        val second = NetworkInterceptorManager()

        first.history.setRecordingEnabled(false)

        assertFalse(first.history.isRecordingEnabled())
        assertTrue(second.history.isRecordingEnabled())
    }

    @Test
    fun `initialization preserves a persisted disabled mock mode`() {
        assertFalse(NetworkInterceptorManager.resolveMockModeEnabled(hasSavedState = true, savedState = false))
    }

    @Test
    fun `initialization defaults mock mode on only when no state was persisted`() {
        assertTrue(NetworkInterceptorManager.resolveMockModeEnabled(hasSavedState = false, savedState = false))
        assertTrue(NetworkInterceptorManager.resolveMockModeEnabled(hasSavedState = true, savedState = true))
    }

    @Test
    fun `empty url patterns are rejected`() {
        val rule = NetworkInterceptorManager.MockRule(
            name = "empty",
            method = "GET",
            urlPattern = "  "
        )

        try {
            NetworkInterceptorManager.validateRule(rule)
            throw AssertionError("Expected empty URL pattern to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
