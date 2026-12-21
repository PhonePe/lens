package com.phonepe.appandroid.lens.feature.resourcesbrowser.routes

import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.feature.resourcesbrowser.model.StringResource
import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ResourcesBrowserRoutesTest {
    @Test
    fun `unmodified string resource omits override keys and retains its default field`() {
        val response = StringResource(42, "hello", "sample:string/hello", "Hello", mapOf("es" to "Hola"))
        assertEquals(
            LensJson.parseToJsonElement(
                """{"id":42,"name":"hello","resName":"sample:string/hello","default":"Hello","translations":{"es":"Hola"},"translatedCount":1}"""
            ),
            LensJson.parseToJsonElement(LensJson.encodeToString(response))
        )
    }


    @Test
    fun `override request requires string fields`() {
        val request = parseResourceOverrideRequest(
            """{"resName":"sample:string/title","type":"STRING","name":"title","value":"hello"}"""
        )
        assertEquals("hello", request.value)

        assertThrows(IllegalArgumentException::class.java) {
            parseResourceOverrideRequest("""{"resName":"sample:string/title","type":"STRING","name":"title","value":42}""")
        }
    }

    @Test
    fun `reset request accepts a resource name or a missing name`() {
        fun resetName(text: String) = decodeResourceResetRequest(parseResourceResetBody(text)).resName

        assertEquals("sample:string/title", resetName("""{"resName":"sample:string/title"}"""))
        assertNull(resetName("{}"))
        assertNull(resetName(""))
        assertThrows(IllegalArgumentException::class.java) {
            resetName("""{"resName":null}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            resetName("""{"resName":42}""")
        }
    }

    @Test
    fun `resource failures map to deterministic statuses`() {
        assertEquals(HttpStatusCode.NotFound, resourceFailureStatus(NoSuchElementException()))
        assertEquals(HttpStatusCode.BadRequest, resourceFailureStatus(IllegalArgumentException()))
        assertEquals(HttpStatusCode.InternalServerError, resourceFailureStatus(IllegalStateException()))
    }
}
