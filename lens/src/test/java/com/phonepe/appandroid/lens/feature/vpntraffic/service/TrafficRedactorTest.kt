package com.phonepe.appandroid.lens.feature.vpntraffic.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TrafficRedactorTest {
    @Test
    fun redactsSensitiveHeadersCaseInsensitively() {
        val result = TrafficRedactor.headers(
            mapOf("Authorization" to "Bearer value", "Content-Type" to "application/json")
        )

        assertEquals("[REDACTED]", result["Authorization"])
        assertEquals("application/json", result["Content-Type"])
    }

    @Test
    fun redactsJsonAndFormSecrets() {
        val json = TrafficRedactor.body("""{"token":"private","name":"sample"}""")
        val form = TrafficRedactor.body("name=sample&password=private")

        assertFalse(json.orEmpty().contains("private"))
        assertFalse(form.orEmpty().contains("private"))
    }
}
