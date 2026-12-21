package com.phonepe.appandroid.lens.feature.vpntraffic.service

import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentLinkedQueue

internal class TcpSelectorRegistrationQueue<T : Any>(private val selector: Selector) {
    private data class Registration<T>(val channel: SocketChannel, val attachment: T)

    private val pending = ConcurrentLinkedQueue<Registration<T>>()
    private val pendingWrites = ConcurrentLinkedQueue<Registration<T>>()

    fun enqueue(channel: SocketChannel, attachment: T) {
        pending.add(Registration(channel, attachment))
        selector.wakeup()
    }

    fun requestWrite(channel: SocketChannel, attachment: T) {
        pendingWrites.add(Registration(channel, attachment))
        selector.wakeup()
    }

    fun drain(needsWrite: (T) -> Boolean, onFailure: (T, Exception) -> Unit) {
        while (true) {
            val registration = pending.poll() ?: break
            try {
                val interests = SelectionKey.OP_READ or
                    if (needsWrite(registration.attachment)) SelectionKey.OP_WRITE else 0
                registration.channel.register(selector, interests, registration.attachment)
            } catch (e: Exception) {
                onFailure(registration.attachment, e)
            }
        }

        while (true) {
            val request = pendingWrites.poll() ?: break
            try {
                val key = request.channel.keyFor(selector)
                if (key != null && key.isValid) {
                    key.interestOps(key.interestOps() or SelectionKey.OP_WRITE)
                }
            } catch (e: Exception) {
                onFailure(request.attachment, e)
            }
        }
    }
}
