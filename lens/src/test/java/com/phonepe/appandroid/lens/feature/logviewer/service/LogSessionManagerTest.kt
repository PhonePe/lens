package com.phonepe.appandroid.lens.feature.logviewer.service

import com.phonepe.appandroid.lens.core.routing.LensJson
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogSessionManagerTest {

    @Test
    fun `existing saved session keeps its entry fields when served as JSON`() {
        val savedSession = """
            {
                "id":"1763912345678","name":"Earlier capture","createdAt":1763912345678,"entryCount":1,
                "entries":[{"id":1,"timestamp":"11-23 11:39:05.678","pid":12,"tid":34,"level":"I","tag":"Lens","message":"Ready"}]
            }
        """.trimIndent()

        val session = LensJson.decodeFromString<LogSessionManager.LogSession>(savedSession)
        assertEquals(
            LensJson.parseToJsonElement(savedSession),
            LensJson.parseToJsonElement(LensJson.encodeToString(session))
        )
    }

    @Test
    fun `session ids are positive numeric identifiers and paths stay in session directory`() {
        val directory = File("build/test-session-cache/lens_log_sessions")

        assertTrue(LogSessionManager.isValidSessionId("1763912345678"))
        assertNull(LogSessionManager.sessionFile(directory, "../outside"))
        assertNull(LogSessionManager.sessionFile(directory, "0"))
        assertNull(LogSessionManager.sessionFile(directory, "not-an-id"))
        assertEquals(
            File(directory.canonicalFile, "1763912345678.json"),
            LogSessionManager.sessionFile(directory, "1763912345678")
        )
    }
}
