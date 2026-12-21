package com.phonepe.appandroid.lens.feature.interceptor.service

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterceptorHistoryServiceTest {
    @Test
    fun `response history capture is bounded and does not consume response body`() {
        val original = "x".repeat(INTERCEPTOR_HISTORY_MAX_CAPTURE_BYTES.toInt() + 100)
        val response = Response.Builder()
            .request(Request.Builder().url("https://example.test/data").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(original.toResponseBody("text/plain".toMediaType()))
            .build()

        val captured = captureResponseBody(response)
        assertTrue(captured.startsWith("x".repeat(INTERCEPTOR_HISTORY_MAX_CAPTURE_BYTES.toInt())))
        assertTrue(captured.endsWith("[truncated after 65536 bytes]"))
        assertEquals(original, response.body!!.string())
    }

    @Test
    fun `request history marks one shot bodies without consuming them`() {
        val body = object : okhttp3.RequestBody() {
            override fun contentType() = "text/plain".toMediaType()
            override fun contentLength() = 4L
            override fun isOneShot() = true
            override fun writeTo(sink: okio.BufferedSink) {
                sink.writeUtf8("test")
            }
        }
        val request = Request.Builder().url("https://example.test/data").post(body).build()

        assertEquals(
            "[body omitted: unknown or streaming content length]",
            captureRequestBody(request)
        )
    }

    @Test
    fun `request history marks oversized bodies without buffering them`() {
        val body = object : okhttp3.RequestBody() {
            override fun contentType() = "text/plain".toMediaType()
            override fun contentLength() = INTERCEPTOR_HISTORY_MAX_CAPTURE_BYTES + 1
            override fun writeTo(sink: okio.BufferedSink) {
                throw AssertionError("Oversized body must not be written for history")
            }
        }
        val request = Request.Builder().url("https://example.test/data").post(body).build()

        assertEquals("[body omitted: exceeds 65536 bytes]", captureRequestBody(request))
    }

    @Test
    fun `binary response history is omitted`() {
        val response = Response.Builder()
            .request(Request.Builder().url("https://example.test/image").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(byteArrayOf(1, 2, 3).toResponseBody("application/octet-stream".toMediaType()))
            .build()

        assertEquals("[body omitted: non-text content]", captureResponseBody(response))
    }
}
