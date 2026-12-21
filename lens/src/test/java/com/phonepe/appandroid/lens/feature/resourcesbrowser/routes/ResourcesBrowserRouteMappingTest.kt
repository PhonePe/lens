package com.phonepe.appandroid.lens.feature.resourcesbrowser.routes

import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Test

class ResourcesBrowserRouteMappingTest {

    @Test
    fun `maps invalid missing and unexpected resource failures to stable statuses`() {
        assertEquals(HttpStatusCode.BadRequest, resourceFailureStatus(IllegalArgumentException("private details")))
        assertEquals(HttpStatusCode.NotFound, resourceFailureStatus(NoSuchElementException("private details")))
        assertEquals(HttpStatusCode.InternalServerError, resourceFailureStatus(IllegalStateException("private details")))
    }
}
