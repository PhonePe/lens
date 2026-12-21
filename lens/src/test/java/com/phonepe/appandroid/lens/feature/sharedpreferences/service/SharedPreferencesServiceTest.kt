package com.phonepe.appandroid.lens.feature.sharedpreferences.service

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.phonepe.appandroid.lens.feature.datastore.service.DataStoreService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedPreferencesServiceTest {

    private val context = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            throw AssertionError("Internal or invalid preference names must be rejected before access")
        }
    }

    @Test
    fun `direct preference operations reject internal files before accessing context`() {
        val internalNames = listOf("devtools_recent_changes", DataStoreService.RECENT_CHANGES_PREF)
        for (fileName in internalNames) {
            assertTrue(SharedPreferencesService.isInternalPreferenceFile(fileName))
            assertThrows(SharedPreferencesService.PreferenceAccessException::class.java) {
                SharedPreferencesService.getPreferencesFromFile(context, fileName)
            }
            assertEquals(
                SharedPreferencesService.Failure.INTERNAL_FILE,
                SharedPreferencesService.updatePreference(context, fileName, "key", "value").failure
            )
            assertEquals(
                SharedPreferencesService.Failure.INTERNAL_FILE,
                SharedPreferencesService.deletePreference(context, fileName, "key").failure
            )
            assertEquals(
                SharedPreferencesService.Failure.INTERNAL_FILE,
                SharedPreferencesService.addNewPreference(context, fileName, "key", "value", "String").failure
            )
            assertEquals(
                SharedPreferencesService.Failure.INTERNAL_FILE,
                SharedPreferencesService.keyExists(context, fileName, "key").failure
            )
        }
    }

    @Test
    fun `preference names and keys are validated before access`() {
        assertEquals(
            SharedPreferencesService.Failure.INVALID_INPUT,
            SharedPreferencesService.updatePreference(context, "../prefs", "key", "value").failure
        )
        assertEquals(
            SharedPreferencesService.Failure.INVALID_INPUT,
            SharedPreferencesService.keyExists(context, "prefs", " ").failure
        )
        assertThrows(SharedPreferencesService.PreferenceAccessException::class.java) {
            SharedPreferencesService.getPreferencesFromFile(context, "../prefs")
        }
    }

    @Test
    fun `boolean parsing accepts only true and false`() {
        assertTrue(SharedPreferencesService.parseBoolean("true"))
        assertFalse(SharedPreferencesService.parseBoolean(" false "))
        for (invalid in listOf("", "yes", "no", "1", "0", "anything")) {
            assertThrows(IllegalArgumentException::class.java) {
                SharedPreferencesService.parseBoolean(invalid)
            }
        }
    }

    @Test
    fun `StringSet values retain their type and are not edited as strings`() {
        val existing = setOf("one", "two")
        assertEquals("StringSet", SharedPreferencesService.valueType(existing))
        assertFalse(SharedPreferencesService.supportsEdit(existing))
        assertTrue(SharedPreferencesService.supportsEdit("text"))
    }
}
