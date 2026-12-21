package com.phonepe.appandroid.lens.core.runtime

import com.phonepe.appandroid.lens.core.api.LensOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LensAdbPortTest {

    private val desktopChrome = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Chrome/130.0 Safari/537.36"

    @Test
    fun `reads the computer port from loopback host headers`() {
        assertEquals(8082, LensAdbPort.fromRequest("localhost:8082", desktopChrome))
        assertEquals(9000, LensAdbPort.fromRequest("127.0.0.1:9000", "curl/8.4.0"))
        assertEquals(8083, LensAdbPort.fromRequest("[::1]:8083", null))
    }

    @Test
    fun `ignores wifi hosts, missing ports and invalid ports`() {
        assertNull(LensAdbPort.fromRequest("10.0.2.15:8081", desktopChrome))
        assertNull(LensAdbPort.fromRequest("localhost", desktopChrome))
        assertNull(LensAdbPort.fromRequest("localhost:80", desktopChrome))
        assertNull(LensAdbPort.fromRequest("localhost:abc", desktopChrome))
        assertNull(LensAdbPort.fromRequest(null, desktopChrome))
    }

    @Test
    fun `ignores browsers running on the device itself`() {
        val deviceChrome = "Mozilla/5.0 (Linux; Android 15; Pixel) Chrome/130.0 Mobile Safari/537.36"
        assertNull(LensAdbPort.fromRequest("localhost:8081", deviceChrome))
    }

    @Test
    fun `forward command maps the computer port to the device port`() {
        assertEquals("adb forward tcp:8082 tcp:8081", LensAdbPort.forwardCommand(computerPort = 8082, devicePort = 8081))
        assertEquals("http://localhost:8082", LensAdbPort.localUrl(8082))
    }

    @Test
    fun `default startup instructions include both connections with the correct ports`() {
        assertEquals(
            """
                Lens connection instructions for example.debug
                1. Open the Lens activity on the device:
                adb shell am start -a android.intent.action.VIEW -d "lens://example.debug/connect"
                2. Forward the device port to your computer:
                adb forward tcp:9000 tcp:8082
                3. Open this URL on your computer:
                http://localhost:9000
                Wi-Fi (PIN required): http://192.168.1.5:8082
            """.trimIndent(),
            connectionLogMessage("example.debug", 9000, 8082, LensOptions(), "192.168.1.5")
        )
    }

    @Test
    fun `no wifi link is advertised without an address and protected adb is identified`() {
        val options = LensOptions(requirePinForAdb = true)
        assertNull(wifiUrl("0.0.0.0", 8082))
        assertEquals(
            """
                Lens connection instructions for example.debug
                1. Open the Lens activity on the device:
                adb shell am start -a android.intent.action.VIEW -d "lens://example.debug/connect"
                2. Forward the device port to your computer:
                adb forward tcp:9000 tcp:8082
                3. Open this URL on your computer (PIN required):
                http://localhost:9000
            """.trimIndent(),
            connectionLogMessage("example.debug", 9000, 8082, options, "Unknown")
        )
    }
}
