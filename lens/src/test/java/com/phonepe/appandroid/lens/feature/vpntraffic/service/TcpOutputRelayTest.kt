package com.phonepe.appandroid.lens.feature.vpntraffic.service

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel

class TcpOutputRelayTest {

    @Test(timeout = 5_000)
    fun `half closed client can still receive a response`() {
        val request = "local request".toByteArray()
        val response = "local response".toByteArray()
        ServerSocketChannel.open().use { server ->
            server.bind(InetSocketAddress("127.0.0.1", 0))
            SocketChannel.open(server.localAddress).use { client ->
                server.accept().use { peer ->
                    val relay = TcpOutputRelay()
                    relay.write(request)
                    relay.finish()
                    relay.finish()
                    assertFalse(relay.flush(client::write) { client.socket().shutdownOutput() })

                    val receivedRequest = ByteBuffer.allocate(request.size)
                    while (receivedRequest.hasRemaining()) assertTrue(peer.read(receivedRequest) > 0)
                    assertArrayEquals(request, receivedRequest.array())
                    assertEquals(-1, peer.read(ByteBuffer.allocate(1)))
                    peer.write(ByteBuffer.wrap(response))
                    val receivedResponse = ByteBuffer.allocate(response.size)
                    while (receivedResponse.hasRemaining()) assertTrue(client.read(receivedResponse) > 0)
                    assertArrayEquals(response, receivedResponse.array())
                    assertThrows(IllegalStateException::class.java) { relay.write(byteArrayOf(1)) }
                }
            }
        }
    }

    @Test
    fun `partial writes are retained and drained before output shutdown`() {
        val relay = TcpOutputRelay()
        relay.write("first".toByteArray())
        relay.write(" second".toByteArray())
        relay.finish()
        val received = ByteArrayOutputStream()
        var allowance = 2
        var shutdown = false
        val write: (ByteBuffer) -> Int = { buffer ->
            val size = minOf(allowance, buffer.remaining())
            val bytes = ByteArray(size)
            buffer.get(bytes)
            received.write(bytes)
            allowance -= size
            size
        }

        assertTrue(relay.flush(write) { shutdown = true })
        assertTrue(relay.needsWrite())
        assertFalse(shutdown)
        assertEquals("fi", received.toString())

        allowance = 100
        assertFalse(relay.flush(write) { shutdown = true })
        assertFalse(relay.needsWrite())
        assertTrue(shutdown)
        assertEquals("first second", received.toString())
        assertFalse(relay.flush(write) { throw AssertionError("Output shut down twice") })
    }

    @Test
    fun `buffer overflow is reported without discarding queued data`() {
        val relay = TcpOutputRelay()
        relay.write(ByteArray(TcpOutputRelay.MAX_PENDING_BYTES))
        assertThrows(IllegalStateException::class.java) { relay.write(byteArrayOf(1)) }
        var bytesWritten = 0
        while (relay.needsWrite()) {
            relay.flush({ buffer ->
                val size = buffer.remaining()
                buffer.position(buffer.limit())
                bytesWritten += size
                size
            }) { throw AssertionError("Output was not finished") }
        }
        assertEquals(TcpOutputRelay.MAX_PENDING_BYTES, bytesWritten)
        relay.write(byteArrayOf(1))
        assertTrue(relay.needsWrite())
    }
}
