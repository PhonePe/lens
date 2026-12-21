package com.phonepe.appandroid.lens.feature.vpntraffic.service

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class TcpSelectorRegistrationQueueTest {

    @Test
    fun `wakes a waiting selector and registers the channel for responses`() {
        Selector.open().use { selector ->
            ServerSocketChannel.open().use { server ->
                server.bind(InetSocketAddress("127.0.0.1", 0))
                SocketChannel.open(server.localAddress).use { client ->
                    server.accept().use { peer ->
                        client.configureBlocking(false)
                        val queue = TcpSelectorRegistrationQueue<String>(selector)
                        val started = CountDownLatch(1)
                        val registered = CountDownLatch(1)
                        val failure = AtomicReference<Throwable>()
                        val selectorThread = Thread {
                            try {
                                started.countDown()
                                selector.select(10_000)
                                queue.drain({ false }) { _, error -> throw error }
                            } catch (error: Throwable) {
                                failure.set(error)
                            } finally {
                                registered.countDown()
                            }
                        }
                        selectorThread.start()
                        try {
                            assertTrue(started.await(2, TimeUnit.SECONDS))
                            queue.enqueue(client, "local-test")
                            assertTrue("Selector registration was delayed", registered.await(2, TimeUnit.SECONDS))
                            assertNull(failure.get())
                            assertEquals("local-test", client.keyFor(selector).attachment())

                            peer.write(ByteBuffer.wrap(byteArrayOf(42)))
                            assertTrue("Response was not readable", selector.select(2_000) > 0)
                            val received = ByteBuffer.allocate(1)
                            assertEquals(1, client.read(received))
                            assertEquals(42.toByte(), received.array()[0])
                        } finally {
                            selector.wakeup()
                            selectorThread.join(2_000)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `reports a closed channel registration`() {
        Selector.open().use { selector ->
            val queue = TcpSelectorRegistrationQueue<String>(selector)
            val channel = SocketChannel.open()
            channel.close()
            queue.enqueue(channel, "closed")
            var failure: Exception? = null
            var attachment: String? = null
            queue.drain({ false }) { value, error ->
                attachment = value
                failure = error
            }
            assertEquals("closed", attachment)
            assertTrue(failure is ClosedChannelException)
        }
    }

    @Test
    fun `write requests are handled before and after registration`() {
        Selector.open().use { selector ->
            ServerSocketChannel.open().use { server ->
                server.bind(InetSocketAddress("127.0.0.1", 0))
                SocketChannel.open(server.localAddress).use { client ->
                    server.accept().use {
                        client.configureBlocking(false)
                        val queue = TcpSelectorRegistrationQueue<String>(selector)
                        queue.requestWrite(client, "local-test")
                        queue.drain({ false }) { _, error -> throw error }
                        queue.enqueue(client, "local-test")
                        queue.drain({ true }) { _, error -> throw error }
                        val key = client.keyFor(selector)
                        assertTrue(key.interestOps() and SelectionKey.OP_WRITE != 0)

                        key.interestOps(SelectionKey.OP_READ)
                        queue.requestWrite(client, "local-test")
                        queue.drain({ false }) { _, error -> throw error }
                        assertTrue(key.interestOps() and SelectionKey.OP_WRITE != 0)
                    }
                }
            }
        }
    }

    @Test(timeout = 5_000)
    fun `nonblocking selector relays a request and receives the response after half close`() {
        val request = "GET / HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray()
        val response = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nOK".toByteArray()
        Selector.open().use { selector ->
            ServerSocketChannel.open().use { server ->
                server.bind(InetSocketAddress("127.0.0.1", 0))
                SocketChannel.open(server.localAddress).use { client ->
                    server.accept().use { peer ->
                        client.configureBlocking(false)
                        peer.socket().soTimeout = 2_000
                        val relay = TcpOutputRelay()
                        val queue = TcpSelectorRegistrationQueue<TcpOutputRelay>(selector)
                        relay.write(request)
                        relay.finish()
                        queue.requestWrite(client, relay)
                        queue.drain(TcpOutputRelay::needsWrite) { _, error -> throw error }
                        queue.enqueue(client, relay)
                        queue.drain(TcpOutputRelay::needsWrite) { _, error -> throw error }
                        val key = client.keyFor(selector)

                        while (relay.needsWrite()) {
                            assertTrue("Queued request was not writable", selector.select(2_000) > 0)
                            assertTrue(key.isWritable)
                            relay.flush(client::write) { client.socket().shutdownOutput() }
                            selector.selectedKeys().clear()
                        }
                        assertFalse(relay.needsWrite())
                        key.interestOps(SelectionKey.OP_READ)

                        val peerInput = peer.socket().getInputStream()
                        assertArrayEquals(request, peerInput.readNBytes(request.size))
                        assertEquals(-1, peerInput.read())
                        val outgoing = ByteBuffer.wrap(response)
                        while (outgoing.hasRemaining()) peer.write(outgoing)
                        peer.socket().shutdownOutput()

                        val incoming = ByteBuffer.allocate(response.size)
                        while (incoming.hasRemaining()) {
                            assertTrue("Response was not readable", selector.select(2_000) > 0)
                            assertTrue(key.isReadable)
                            assertTrue(client.read(incoming) > 0)
                            selector.selectedKeys().clear()
                        }
                        assertArrayEquals(response, incoming.array())
                        assertTrue("Remote close was not readable", selector.select(2_000) > 0)
                        assertEquals(-1, client.read(ByteBuffer.allocate(1)))
                    }
                }
            }
        }
    }
}
