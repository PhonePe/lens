package com.phonepe.appandroid.lens.feature.vpntraffic.service

import java.nio.ByteBuffer
import java.util.ArrayDeque

internal class TcpOutputRelay {
    companion object {
        internal const val MAX_PENDING_BYTES = 4 * 1024 * 1024
        private const val MAX_BYTES_PER_FLUSH = 64 * 1024
    }

    private val pendingData = ArrayDeque<ByteBuffer>()
    private var pendingBytes = 0
    private var finished = false
    private var outputShutdown = false

    @Synchronized
    fun write(data: ByteArray) {
        check(!finished) { "TCP output is already closed" }
        check(data.size <= MAX_PENDING_BYTES - pendingBytes) { "TCP output buffer limit exceeded" }
        pendingData.addLast(ByteBuffer.wrap(data))
        pendingBytes += data.size
    }

    @Synchronized
    fun finish() {
        finished = true
    }

    @Synchronized
    fun isFinished(): Boolean = finished

    @Synchronized
    fun needsWrite(): Boolean = pendingData.isNotEmpty() || (finished && !outputShutdown)

    @Synchronized
    fun flush(write: (ByteBuffer) -> Int, shutdownOutput: () -> Unit): Boolean {
        var writtenThisFlush = 0
        while (pendingData.isNotEmpty()) {
            val buffer = pendingData.first
            val written = write(buffer)
            pendingBytes -= written
            writtenThisFlush += written
            if (!buffer.hasRemaining()) pendingData.removeFirst()
            if (written == 0 || (writtenThisFlush >= MAX_BYTES_PER_FLUSH && pendingData.isNotEmpty())) {
                return true
            }
        }

        if (finished && !outputShutdown) {
            shutdownOutput()
            outputShutdown = true
        }
        return false
    }
}
