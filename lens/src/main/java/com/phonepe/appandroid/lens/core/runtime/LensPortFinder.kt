package com.phonepe.appandroid.lens.core.runtime

import com.phonepe.appandroid.lens.core.api.Lens
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * Picks the port Lens listens on.
 *
 * It starts at the preferred (saved) port and walks upwards until it finds a free one, so a busy port
 * (for example another debug app on the same device that also embeds Lens) never leaves the Web
 * Inspector waiting for a server that cannot start.
 */
internal object LensPortFinder {

    /** How many consecutive ports are tried, counting the preferred one. */
    const val MAX_ATTEMPTS = 20

    private const val MIN_PORT = 1024
    private const val MAX_PORT = 65535

    /** The ports to try in order. An unusable [preferred] port falls back to [Lens.DEFAULT_PORT]. */
    fun candidates(preferred: Int, attempts: Int = MAX_ATTEMPTS): List<Int> {
        val first = if (preferred in MIN_PORT..MAX_PORT) preferred else Lens.DEFAULT_PORT
        return (first..minOf(first + attempts - 1, MAX_PORT)).toList()
    }

    /** First free port at or after [preferred], or null when every candidate is taken. */
    fun firstAvailable(
        preferred: Int,
        bindAddress: String,
        isFree: (Int) -> Boolean = { isAvailable(it, bindAddress) },
    ): Int? = candidates(preferred).firstOrNull(isFree)

    /**
     * Binds [port] and releases it again. SO_REUSEADDR matches what the real server does, so a
     * leftover TIME_WAIT connection from a previous run does not count as busy.
     */
    fun isAvailable(port: Int, bindAddress: String): Boolean =
        try {
            ServerSocket().use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(bindAddress, port))
            }
            true
        } catch (e: IOException) {
            false
        }
}
