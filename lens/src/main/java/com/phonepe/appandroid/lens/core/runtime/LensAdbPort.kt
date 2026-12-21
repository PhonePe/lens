package com.phonepe.appandroid.lens.core.runtime

/**
 * The ADB setup has two ports: the one Lens listens on inside the device, and the one on the
 * computer that `adb forward` maps to it. They differ when the computer's port is already taken.
 */
internal object LensAdbPort {

    const val MIN_PORT = 1024
    const val MAX_PORT = 65535

    private val loopbackHosts = setOf("localhost", "127.0.0.1", "[::1]")

    fun isValid(port: Int): Boolean = port in MIN_PORT..MAX_PORT

    fun forwardCommand(computerPort: Int, devicePort: Int): String = "adb forward tcp:$computerPort tcp:$devicePort"

    fun localUrl(computerPort: Int): String = "http://localhost:$computerPort"

    /**
     * Returns the computer port a browser used to reach Lens through `adb forward`, read from the
     * request's `Host` header. Browsers running on the device itself also arrive over loopback, so
     * Android user agents are ignored.
     */
    fun fromRequest(hostHeader: String?, userAgent: String?): Int? {
        if (userAgent?.contains("Android", ignoreCase = true) == true) return null
        val host = hostHeader?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val separator = if (host.startsWith("[")) host.indexOf("]:").takeIf { it >= 0 }?.plus(1) else host.lastIndexOf(':').takeIf { it >= 0 }
        val name = separator?.let { host.substring(0, it) } ?: host
        if (name !in loopbackHosts) return null
        val port = separator?.let { host.substring(it + 1).toIntOrNull() } ?: return null
        return port.takeIf(::isValid)
    }
}
