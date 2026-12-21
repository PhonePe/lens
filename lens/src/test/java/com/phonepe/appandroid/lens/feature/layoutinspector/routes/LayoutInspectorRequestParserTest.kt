package com.phonepe.appandroid.lens.feature.layoutinspector.routes

import com.phonepe.appandroid.lens.feature.layoutinspector.liveedit.LayoutLiveEditValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class LayoutInspectorRequestParserTest {
    @Test
    fun `edit parser accepts valid input and reset accepts an empty body`() {
        val request = parseLayoutEditRequest(
            """{"nodeId":"v:12","bounds":{"left":0,"top":0,"right":10,"bottom":10},"values":{"alpha":"0.5"}}"""
        )
        assertEquals("v:12", request.nodeId)
        assertEquals("0.5", request.values["alpha"])
        assertNull(parseLayoutResetRequest("").nodeId)
    }

    @Test
    fun `malformed json and incorrect field types are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            parseLayoutEditRequest("{")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseLayoutEditRequest(
                """{"nodeId":"v:12","bounds":{"left":"0","top":0,"right":10,"bottom":10},"values":{"alpha":"0.5"}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseLayoutEditRequest(
                """{"nodeId":"v:12","bounds":{"left":0,"top":0,"right":10,"bottom":10},"values":{"alpha":0.5}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseLayoutResetRequest("""{"nodeId":12}""")
        }
    }

    @Test
    fun `edit payload and key value sizes are bounded`() {
        assertThrows(IllegalArgumentException::class.java) {
            parseLayoutEditRequest(" ".repeat(MAX_LAYOUT_EDIT_PAYLOAD_CHARS + 1))
        }
        val overlongValue = "x".repeat(2001)
        val request = parseLayoutEditRequest(
            """{"nodeId":"v:12","bounds":{"left":0,"top":0,"right":10,"bottom":10},"values":{"contentDescription":"$overlongValue"}}"""
        )
        assertThrows(IllegalArgumentException::class.java) {
            LayoutLiveEditValidator.validate(request)
        }
        val overlongKey = "k".repeat(201)
        val keyRequest = parseLayoutEditRequest(
            """{"nodeId":"v:12","bounds":{"left":0,"top":0,"right":10,"bottom":10},"values":{"$overlongKey":"ok"}}"""
        )
        assertThrows(IllegalArgumentException::class.java) {
            LayoutLiveEditValidator.validate(keyRequest)
        }
    }
}
