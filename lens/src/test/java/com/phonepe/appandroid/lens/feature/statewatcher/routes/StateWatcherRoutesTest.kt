package com.phonepe.appandroid.lens.feature.statewatcher.routes

import com.phonepe.appandroid.lens.core.routing.LensJsonWithNulls
import com.phonepe.appandroid.lens.feature.statewatcher.ComposeStateNameStore
import com.phonepe.appandroid.lens.feature.statewatcher.model.FieldNode
import com.phonepe.appandroid.lens.feature.statewatcher.service.ComponentTracker
import com.phonepe.appandroid.lens.feature.statewatcher.service.ComposeStateCollector
import com.phonepe.appandroid.lens.feature.statewatcher.service.RuntimeEditor
import com.phonepe.appandroid.lens.feature.statewatcher.service.SingletonScanner
import com.phonepe.appandroid.lens.feature.statewatcher.service.StateHistory
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class StateWatcherRoutesTest {
    @Test
    fun `field response retains null value but omits flags that do not apply`() {
        val field = FieldNode("app.title", "title", "String", null, true, true, false, "app.title")
        val response = LensJsonWithNulls.parseToJsonElement(LensJsonWithNulls.encodeToString(field.toResponse())).jsonObject

        assertEquals(JsonNull, response["value"])
        assertFalse("isStatic" in response)
        assertFalse("childrenTruncated" in response)
    }


    @Test
    fun `history limit defaults and enforces inclusive bounds`() {
        assertEquals(50, parseStateWatcherHistoryLimit(null))
        assertEquals(1, parseStateWatcherHistoryLimit("1"))
        assertEquals(200, parseStateWatcherHistoryLimit("200"))
        listOf("", "nope", "0", "-1", "201").forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                parseStateWatcherHistoryLimit(invalid)
            }
        }
    }

    @Test
    fun `edit parser requires a nonblank path and string value`() {
        val request = parseStateWatcherEditRequest("""{"path":"app.title","value":"hello"}""")
        assertEquals("app.title", request.path)
        assertEquals("hello", request.value)
        listOf(
            """{"path":"","value":"hello"}""",
            """{"path":"app.title","value":null}""",
            """{"path":"app.title","value":12}""",
            "{"
        ).forEach { body ->
            assertThrows(IllegalArgumentException::class.java) {
                parseStateWatcherEditRequest(body)
            }
        }
    }

    @Test
    fun `state failures map to deterministic statuses`() {
        assertEquals(HttpStatusCode.BadRequest, stateWatcherFailureStatus(IllegalArgumentException()))
        assertEquals(HttpStatusCode.NotFound, stateWatcherFailureStatus(NoSuchElementException()))
        assertEquals(HttpStatusCode.InternalServerError, stateWatcherFailureStatus(IllegalStateException()))
        assertEquals(HttpStatusCode.NotFound, stateWatcherResultStatus(false, "Class not found: example.Type"))
        assertEquals(HttpStatusCode.InternalServerError, stateWatcherResultStatus(false, "private exception detail"))
        assertEquals(
            HttpStatusCode.NotFound,
            stateWatcherEditFailureStatus(RuntimeEditor.EditFailureKind.NOT_FOUND)
        )
        assertEquals(
            HttpStatusCode.InternalServerError,
            stateWatcherEditFailureStatus(RuntimeEditor.EditFailureKind.INTERNAL)
        )
        assertEquals(
            HttpStatusCode.InternalServerError,
            stateWatcherEditFailureStatus(RuntimeEditor.EditFailureKind.TIMEOUT)
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            stateWatcherEditFailureStatus(RuntimeEditor.EditFailureKind.INVALID_REQUEST)
        )
        assertEquals(
            HttpStatusCode.InternalServerError,
            stateWatcherEditFailureStatus(null)
        )
    }

    @Test
    fun `clearing history resets value baseline`() {
        val history = newHistory()
        history.trackValue("test.field", "TestViewModel", "field", "State", "before")
        history.trackValue("test.field", "TestViewModel", "field", "State", "changed")
        assertEquals(1, history.size())

        history.clear()
        assertEquals(0, history.size())
        history.trackValue("test.field", "TestViewModel", "field", "State", "changed")
        assertEquals(0, history.size())
        history.trackValue("test.field", "TestViewModel", "field", "State", "after")
        assertEquals("changed", history.recent().single().oldValue)
    }

    @Test
    fun `history baselines and changes are isolated by feature instance`() {
        val first = newHistory()
        val second = newHistory()
        first.trackValue("test.field", "TestViewModel", "field", "State", "first")
        second.trackValue("test.field", "TestViewModel", "field", "State", "second")
        first.trackValue("test.field", "TestViewModel", "field", "State", "updated")

        assertEquals("first", first.recent().single().oldValue)
        assertEquals(emptyList<StateHistory.StateChange>(), second.recent())
    }

    private fun newHistory() = StateHistory(ComponentTracker(SingletonScanner(), ComposeStateCollector(ComposeStateNameStore())))
}
