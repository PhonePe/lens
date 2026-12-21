package com.phonepe.appandroid.lens.feature.stresslab.routes

import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StressLabRoutesTest {

    @Test
    fun `request parser rejects malformed json and missing or wrongly typed required values`() {
        assertThrows(StressLabRequestException::class.java) {
            parseStressLabBody("{")
        }
        assertThrows(StressLabRequestException::class.java) { requiredStressLabInt("id", null) }
        assertThrows(StressLabRequestException::class.java) { requiredStressLabInt("id", "12") }
        assertThrows(StressLabRequestException::class.java) { requiredStressLabInt("id", 12.5) }
        assertThrows(StressLabRequestException::class.java) { requiredStressLabString("level", null) }
        assertThrows(StressLabRequestException::class.java) { requiredStressLabString("level", 12) }
    }

    @Test
    fun `required parameters enforce supported enum values and ranges`() {
        val id = requiredStressLabInt("id", 42)
        assertEquals(42, id)
        assertEquals("main", requiredStressLabEnum("thread", "main", STRESS_LAB_CRASH_THREADS))

        assertThrows(StressLabRequestException::class.java) {
            requiredStressLabEnum("thread", "bogus", STRESS_LAB_CRASH_THREADS)
        }
        assertThrows(StressLabRequestException::class.java) {
            requiredStressLabEnum("level", "low", STRESS_LAB_MEMORY_LEVELS)
        }
        assertThrows(StressLabRequestException::class.java) {
            requiredStressLabInt("seconds", 16, 1..15)
        }
        assertThrows(StressLabRequestException::class.java) {
            requiredStressLabInt("seconds", 0, 1..15)
        }
    }

    @Test
    fun `manager failures map to appropriate statuses`() {
        assertEquals(
            HttpStatusCode.OK,
            stressLabResultStatus(true, "")
        )
        assertEquals(
            HttpStatusCode.NotFound,
            stressLabResultStatus(false, "Activity is no longer alive")
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            stressLabResultStatus(false, "Unknown level invalid")
        )
        assertEquals(
            HttpStatusCode.InternalServerError,
            stressLabResultStatus(false, "Unexpected failure")
        )
    }
}
