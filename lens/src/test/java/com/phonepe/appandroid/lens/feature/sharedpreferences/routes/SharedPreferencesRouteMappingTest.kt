package com.phonepe.appandroid.lens.feature.sharedpreferences.routes

import com.phonepe.appandroid.lens.feature.sharedpreferences.service.SharedPreferencesService
import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Test

class SharedPreferencesRouteMappingTest {

    @Test
    fun `maps preference failures to stable HTTP statuses`() {
        assertEquals(HttpStatusCode.BadRequest, statusFor(SharedPreferencesService.Failure.INVALID_INPUT))
        assertEquals(HttpStatusCode.BadRequest, statusFor(SharedPreferencesService.Failure.INVALID_VALUE))
        assertEquals(HttpStatusCode.BadRequest, statusFor(SharedPreferencesService.Failure.UNSUPPORTED_TYPE))
        assertEquals(HttpStatusCode.Forbidden, statusFor(SharedPreferencesService.Failure.INTERNAL_FILE))
        assertEquals(HttpStatusCode.NotFound, statusFor(SharedPreferencesService.Failure.NOT_FOUND))
        assertEquals(HttpStatusCode.InternalServerError, statusFor(SharedPreferencesService.Failure.INTERNAL_ERROR))
    }
}
