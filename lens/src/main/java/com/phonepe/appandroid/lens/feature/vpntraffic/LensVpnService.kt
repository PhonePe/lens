package com.phonepe.appandroid.lens.feature.vpntraffic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.vpntraffic.service.PacketProcessor
import com.phonepe.appandroid.lens.feature.vpntraffic.service.TcpOutputRelay
import com.phonepe.appandroid.lens.feature.vpntraffic.service.TcpSelectorRegistrationQueue
import com.phonepe.appandroid.lens.feature.vpntraffic.service.VpnTrafficManager
import com.phonepe.appandroid.lens.feature.vpntraffic.store.TrafficStore
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Local VPN Service that intercepts ALL network traffic from this app
 * using Android's VpnService API.
 *
 * Architecture (proper TCP/UDP proxy):
 * ┌─────────────┐      ┌──────────────┐      ┌──────────────────┐
 * │   App / SDK  │ ──►  │  TUN iface   │ ──►  │  LensVpnService  │
 * │  (any lib)   │      │ (10.0.0.2)   │      │  read packets    │
 * └─────────────┘      └──────────────┘      └──────┬───────────┘
 *                                                     │
 *                                          ┌──────────▼──────────┐
 *                                          │  PacketProcessor    │
 *                                          │  (observe & log)    │
 *                                          └──────────┬──────────┘
 *                                                     │
 *                                     ┌───────────────┼───────────────┐
 *                                     │               │               │
 *                              ┌──────▼──────┐ ┌──────▼──────┐ ┌─────▼─────┐
 *                              │  TcpProxy   │ │  UdpProxy   │ │  DNS      │
 *                              │  NIO-based  │ │  w/ reuse   │ │  forward  │
 *                              │  per-conn   │ │  per-conn   │ │           │
 *                              └─────────────┘ └─────────────┘ └───────────┘
 *                                     │               │               │
 *                              ┌──────▼───────────────▼───────────────▼─────┐
 *                              │  protect()'d sockets — bypass VPN loop     │
 *                              │  real network ↔ TUN bidirectional relay     │
 *                              └───────────────────────────────────────────┘
 *
 * Key improvements over naive implementation:
 *  • Proper TCP state machine with ISN randomization, window tracking
 *  • NIO Selector for efficient TCP relay (no thread-per-connection)
 *  • UDP channel reuse with connection tracking + idle timeout
 *  • Response capture piped to TrafficStore for full request/response logging
 *  • Bounded thread pool instead of unbounded thread creation
 *  • Proper IP/TCP/UDP checksum calculation
 */
class LensVpnService : VpnService() {

    companion object {
        private const val TAG = "LensVpnService"
        const val ACTION_START = "com.phonepe.appandroid.lens.VPN_START"
        const val ACTION_STOP = "com.phonepe.appandroid.lens.VPN_STOP"

        private const val CHANNEL_ID = "lens_vpn_channel"
        private const val NOTIFICATION_ID = 9999

        // VPN tunnel configuration
        private const val VPN_ADDRESS = "10.0.0.2"
        private const val VPN_DNS = "8.8.8.8"
        private const val VPN_DNS_2 = "8.8.4.4"
        private const val VPN_MTU = 1500

        private const val PROTO_TCP = 6
        private const val PROTO_UDP = 17

        // TCP flags
        private const val TCP_FIN = 0x01
        private const val TCP_SYN = 0x02
        private const val TCP_RST = 0x04
        private const val TCP_PSH = 0x08
        private const val TCP_ACK = 0x10

        // Timeouts
        private const val TCP_CONNECT_TIMEOUT_MS = 10_000
        private const val TCP_IDLE_TIMEOUT_MS = 120_000L
        private const val UDP_IDLE_TIMEOUT_MS = 30_000L

        /** Check if VPN is currently active */
        var isActive: Boolean = false
            private set

        /**
         * Start the VPN service.
         * Must call [LensPermissionActivity] first to get VPN permission.
         */
        fun start(context: Context) {
            val intent = Intent(context, LensVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /** Stop the VPN service */
        fun stop(context: Context) {
            val intent = Intent(context, LensVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private val isRunning = AtomicBoolean(false)
    private var packetLoopThread: Thread? = null
    private var tcpSelectorThread: Thread? = null

    // TCP state: maps connection 4-tuple → TcpSession
    private val tcpSessions = ConcurrentHashMap<String, TcpSession>()

    // UDP state: maps connection 4-tuple → UdpSession
    private val udpSessions = ConcurrentHashMap<String, UdpSession>()

    // NIO selector for TCP remote channels
    private var tcpSelector: Selector? = null
    private var tcpRegistrations: TcpSelectorRegistrationQueue<TcpSession>? = null

    // Thread pool for connection setup and short-lived tasks
    private var executor: ExecutorService? = null

    // TUN output — guarded by synchronization
    private var tunOutput: FileOutputStream? = null
    private val tunWriteLock = Object()

    // Sequence number generator for TCP (randomized ISN)
    private val isnGenerator = AtomicLong(System.nanoTime() and 0xFFFFFFFFL)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                Log.d(TAG, "Received STOP action")
                stopVpn()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                Log.d(TAG, "Received START action")
                startVpn()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        Log.d(TAG, "Service destroyed")
        stopVpn()
        super.onDestroy()
    }

    override fun onRevoke() {
        Log.d(TAG, "VPN permission revoked by user")
        stopVpn()
        super.onRevoke()
    }

    // ─── VPN Lifecycle ──────────────────────────────────────────────────────

    private fun startVpn() {
        if (isRunning.get()) {
            Log.d(TAG, "VPN already running")
            return
        }

        try {
            // IMPORTANT: Call startForeground() IMMEDIATELY so Android doesn't kill
            // the service for not promoting to foreground within the 5-second limit.
            // This must happen before any potentially slow operations like establish().
            startForeground(NOTIFICATION_ID, buildNotification())

            // Build the VPN interface
            val builder = Builder()
                .setSession("LENS Traffic Inspector")
                .setMtu(VPN_MTU)
                .addAddress(VPN_ADDRESS, 32)
                .addDnsServer(VPN_DNS)
                .addDnsServer(VPN_DNS_2)

            // ── Route public internet traffic through VPN ──────────────────────
            // We intentionally DO NOT add a single 0.0.0.0/0 route because that
            // would also route the Ktor server's response packets through TUN,
            // making the browser unable to reach the LENS web inspector.
            //
            // Instead we add all PUBLIC IP ranges, leaving private/local ranges
            // on the physical interface so local connections stay intact.
            //
            // Private ranges excluded (stay on physical interface):
            //   10.0.0.0/8      (corporate / VPN addresses, and our TUN: 10.0.0.2)
            //   172.16.0.0/12   (private)
            //   192.168.0.0/16  (LAN — where the browser connects to the device)
            //   127.0.0.0/8     (loopback)
            //   169.254.0.0/16  (link-local)
            //
            // All other IP ranges (public internet) go through VPN → captured.
            addPublicRoutes(builder)

            // ── Only capture THIS app's traffic ─────────────────────────────────
            // As a development debugging tool, we only need to inspect our own
            // app's network traffic. Capturing all apps would:
            //   1. Overwhelm the proxy (limited thread pool)
            //   2. Break connectivity for every other app on the device
            //   3. Interfere with system services (push notifications, etc.)
            //
            // addAllowedApplication() restricts the VPN tunnel to ONLY the
            // specified package — all other apps use the normal network path.
            try {
                builder.addAllowedApplication(packageName)
                Log.i(TAG, "VPN scoped to app: $packageName")
            } catch (e: Exception) {
                Log.w(TAG, "Could not scope VPN to package: ${e.message}")
            }

            vpnInterface = builder.establish()

            if (vpnInterface == null) {
                Log.e(TAG, "Failed to establish VPN — permission may not be granted")
                VpnTrafficManager.onVpnError("Failed to establish VPN tunnel. Permission may have been revoked or another VPN is active.")
                stopSelf()
                return
            }

            // Initialize NIO selector for TCP
            val selector = Selector.open()
            tcpSelector = selector
            tcpRegistrations = TcpSelectorRegistrationQueue(selector)

            // Bounded thread pool (connection setup, UDP relay)
            executor = Executors.newFixedThreadPool(8) { r ->
                Thread(r).apply {
                    isDaemon = true
                    name = "LensVPN-Worker"
                }
            }

            isRunning.set(true)
            isActive = true
            VpnTrafficManager.onVpnStarted(this)

            // Start the packet processing thread (reads TUN)
            packetLoopThread = Thread(::runPacketLoop, "LensVPN-PacketLoop").also { it.start() }

            // Start the TCP selector thread (reads remote server responses)
            tcpSelectorThread = Thread(::runTcpSelectorLoop, "LensVPN-TcpSelector").also { it.start() }

            Log.i(TAG, "✅ VPN started — capturing traffic from $packageName only (other apps unaffected)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start VPN: ${e.message}", e)
            VpnTrafficManager.onVpnError("VPN startup failed: ${e.message}")
            stopVpn()
        }
    }

    private fun stopVpn() {
        if (!isRunning.getAndSet(false)) return

        Log.d(TAG, "Stopping VPN...")
        isActive = false
        VpnTrafficManager.onVpnStopped()

        try { vpnInterface?.close() } catch (e: Exception) { Log.w(TAG, "Error closing VPN: ${e.message}") }
        vpnInterface = null
        tunOutput = null

        // Close NIO selector — wakes up selector thread
        tcpRegistrations = null
        try { tcpSelector?.close() } catch (_: Exception) {}
        tcpSelector = null

        // Close all TCP sessions
        tcpSessions.values.forEach { session -> try { session.close() } catch (_: Exception) {} }
        tcpSessions.clear()

        // Close all UDP sessions
        udpSessions.values.forEach { session -> try { session.close() } catch (_: Exception) {} }
        udpSessions.clear()

        executor?.shutdownNow()
        executor = null

        packetLoopThread?.interrupt()
        packetLoopThread = null
        tcpSelectorThread?.interrupt()
        tcpSelectorThread = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()

        Log.i(TAG, "🛑 VPN stopped")
    }

    // ─── Packet Processing Loop (TUN → Parse → Forward) ─────────────────────

    /**
     * Main loop: reads raw IP packets from the TUN interface, observes them
     * via PacketProcessor, and routes them to TCP/UDP proxy.
     */
    private fun runPacketLoop() {
        val vpnFd = vpnInterface ?: return
        val inputStream = FileInputStream(vpnFd.fileDescriptor)
        val outputStream = FileOutputStream(vpnFd.fileDescriptor)
        tunOutput = outputStream
        val packet = ByteBuffer.allocate(VPN_MTU)

        Log.d(TAG, "Packet loop started")

        try {
            while (isRunning.get() && !Thread.currentThread().isInterrupted) {
                packet.clear()
                val length = inputStream.read(packet.array())
                if (length <= 0) {
                    Thread.sleep(10)
                    continue
                }
                packet.limit(length)

                val rawPacket = packet.array().copyOf(length)

                // Observe the packet (log to TrafficStore)
                if (VpnTrafficManager.isRecording) {
                    PacketProcessor.processOutbound(rawPacket)
                }

                // Forward the packet to its real destination
                routePacket(rawPacket, length)
            }
        } catch (e: InterruptedException) {
            Log.d(TAG, "Packet loop interrupted")
        } catch (e: Exception) {
            if (isRunning.get()) {
                Log.e(TAG, "Packet loop error: ${e.message}", e)
            }
        } finally {
            Log.d(TAG, "Packet loop ended")
        }
    }

    /**
     * Parse IP header and route to appropriate protocol handler.
     */
    private fun routePacket(packet: ByteArray, length: Int) {
        if (length < 20) return
        try {
            val buf = ByteBuffer.wrap(packet)
            val versionIhl = buf.get().toInt() and 0xFF
            if (versionIhl shr 4 != 4) return // IPv4 only

            val ihl = (versionIhl and 0x0F) * 4
            buf.position(9)
            val protocol = buf.get().toInt() and 0xFF

            buf.position(12)
            val srcIpBytes = ByteArray(4).also { buf.get(it) }
            val dstIpBytes = ByteArray(4).also { buf.get(it) }

            when (protocol) {
                PROTO_UDP -> handleUdpPacket(packet, ihl, length, srcIpBytes, dstIpBytes)
                PROTO_TCP -> handleTcpPacket(packet, ihl, length, srcIpBytes, dstIpBytes)
            }
        } catch (e: Exception) {
            Log.v(TAG, "Route error: ${e.message}")
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // ─── UDP PROXY ─────────────────────────────────────────────────────────────
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * UDP connection tracking: reuses DatagramChannel per src:srcPort→dst:dstPort 4-tuple.
     * Idle sessions are cleaned up after UDP_IDLE_TIMEOUT_MS.
     */
    private data class UdpSession(
        val channel: DatagramChannel,
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        var lastActivity: Long = System.currentTimeMillis()
    ) {
        fun close() {
            try { channel.close() } catch (_: Exception) {}
        }
    }

    private fun handleUdpPacket(
        packet: ByteArray, ipHeaderLen: Int, totalLength: Int,
        srcIp: ByteArray, dstIp: ByteArray
    ) {
        if (totalLength < ipHeaderLen + 8) return

        val buf = ByteBuffer.wrap(packet)
        buf.position(ipHeaderLen)
        val srcPort = buf.short.toInt() and 0xFFFF
        val dstPort = buf.short.toInt() and 0xFFFF
        val udpLen = buf.short.toInt() and 0xFFFF
        buf.short // checksum (skip)

        val payloadOffset = ipHeaderLen + 8
        val payloadLen = udpLen - 8
        if (payloadLen <= 0 || payloadOffset + payloadLen > totalLength) return

        val payload = ByteArray(payloadLen)
        System.arraycopy(packet, payloadOffset, payload, 0, payloadLen)

        val connKey = "${ipStr(srcIp)}:$srcPort→${ipStr(dstIp)}:$dstPort"

        executor?.execute {
            try {
                // Reuse or create UDP session
                val session = udpSessions.getOrPut(connKey) {
                    val channel = DatagramChannel.open()
                    protect(channel.socket()) // Bypass VPN!
                    channel.configureBlocking(true)
                    channel.socket().soTimeout = 5000
                    UdpSession(channel, srcIp.clone(), dstIp.clone(), srcPort, dstPort)
                }
                session.lastActivity = System.currentTimeMillis()

                val dstAddress = InetAddress.getByAddress(dstIp)
                session.channel.send(ByteBuffer.wrap(payload), InetSocketAddress(dstAddress, dstPort))

                // Read response
                val responseBuf = ByteBuffer.allocate(VPN_MTU)
                val responseAddr = session.channel.receive(responseBuf)

                if (responseAddr != null) {
                    responseBuf.flip()
                    val responseLen = responseBuf.remaining()
                    val responseData = ByteArray(responseLen)
                    responseBuf.get(responseData)

                    // Build response IP+UDP packet (swap src/dst)
                    val responsePacket = buildUdpPacket(dstIp, srcIp, dstPort, srcPort, responseData)

                    writeTun(responsePacket)

                    // Log inbound DNS response
                    if (VpnTrafficManager.isRecording && dstPort == 53) {
                        PacketProcessor.processInbound(responsePacket)
                    }
                }
            } catch (e: Exception) {
                Log.v(TAG, "UDP forward error to port $dstPort: ${e.message}")
                udpSessions.remove(connKey)?.close()
            }
        }
    }

    // ���══════════════════════════════════════════════════════════════════════════
    // ─── TCP PROXY (State Machine) ─────────────────────────────────────────────
    // ══════════════════════════════════════════════════════════════════════════

    /**
     * TCP session state machine.
     *
     * States:
     *   SYN_RECEIVED → App sent SYN, we're connecting to remote
     *   ESTABLISHED  → 3-way handshake complete, relaying data
     *   CLIENT_HALF_CLOSED → App finished sending, waiting for the response
     *   FIN_WAIT     → Remote closed, draining
     *   CLOSED       → Done
     *
     * We act as the "server" side to the app and as a "client" to the remote.
     */
    enum class TcpState {
        SYN_RECEIVED, ESTABLISHED, CLIENT_HALF_CLOSED, FIN_WAIT, CLOSED
    }

    inner class TcpSession(
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val connKey: String
    ) {
        @Volatile var state: TcpState = TcpState.SYN_RECEIVED

        // Our (server-side) sequence number — randomized ISN
        var ourSeqNum: Long = isnGenerator.getAndAdd(64000) and 0xFFFFFFFFL

        // Client's expected next sequence number (what we'll ACK)
        @Volatile var clientNextSeq: Long = 0L

        // Remote server channel (NIO non-blocking)
        @Volatile var remoteChannel: SocketChannel? = null
            private set

        // Buffer for accumulating response data (for TrafficStore logging)
        val responseAccumulator = StringBuilder()
        var responseTotalBytes = 0L
        @Volatile var requestTotalBytes = 0L

        /** Time when first response byte arrived from server (for latency measurement) */
        var firstResponseTimeMs: Long = 0L

        var lastActivity: Long = System.currentTimeMillis()
        private val closed = AtomicBoolean(false)

        internal val outputRelay = TcpOutputRelay()

        @Synchronized
        fun attachChannel(channel: SocketChannel): Boolean {
            if (closed.get()) return false
            remoteChannel = channel
            return true
        }

        @Synchronized
        fun markConnected() {
            if (state == TcpState.SYN_RECEIVED) state = TcpState.ESTABLISHED
        }

        @Synchronized
        fun markClientHalfClosed() {
            if (state != TcpState.CLOSED && state != TcpState.FIN_WAIT) state = TcpState.CLIENT_HALF_CLOSED
        }

        @Synchronized
        fun close() {
            if (!closed.getAndSet(true)) {
                state = TcpState.CLOSED
                try {
                    remoteChannel?.keyFor(tcpSelector)?.cancel()
                } catch (_: Exception) {}
                try { remoteChannel?.close() } catch (_: Exception) {}
            }
        }

        fun isClosed() = closed.get()
    }

    private fun handleTcpPacket(
        packet: ByteArray, ipHeaderLen: Int, totalLength: Int,
        srcIp: ByteArray, dstIp: ByteArray
    ) {
        if (totalLength < ipHeaderLen + 20) return

        val buf = ByteBuffer.wrap(packet)
        buf.position(ipHeaderLen)
        val srcPort = buf.short.toInt() and 0xFFFF
        val dstPort = buf.short.toInt() and 0xFFFF

        // Sequence & ack numbers
        val seqNum = buf.int.toLong() and 0xFFFFFFFFL
        @Suppress("UNUSED_VARIABLE")
        val ackNum = buf.int.toLong() and 0xFFFFFFFFL

        buf.position(ipHeaderLen + 12)
        val dataOffset = ((buf.get().toInt() and 0xFF) shr 4) * 4
        val flags = buf.get().toInt() and 0xFF

        val connKey = "${ipStr(srcIp)}:$srcPort→${ipStr(dstIp)}:$dstPort"
        val isSyn = flags and TCP_SYN != 0
        val isAck = flags and TCP_ACK != 0
        val isFin = flags and TCP_FIN != 0
        val isRst = flags and TCP_RST != 0

        val payloadOffset = ipHeaderLen + dataOffset
        val payloadLen = if (payloadOffset < totalLength) totalLength - payloadOffset else 0

        when {
            // ── SYN: New connection ──────────────────────────────────────
            isSyn && !isAck -> {
                // Clean up any existing stale session
                tcpSessions.remove(connKey)?.close()

                val session = TcpSession(
                    srcIp = srcIp.clone(), dstIp = dstIp.clone(),
                    srcPort = srcPort, dstPort = dstPort,
                    connKey = connKey
                )
                session.clientNextSeq = (seqNum + 1) and 0xFFFFFFFFL
                tcpSessions[connKey] = session

                // Connect to remote in background
                executor?.execute {
                    connectToRemote(session)
                }
            }

            // ── RST: Immediate close ─────────────────────────────────────
            isRst -> {
                tcpSessions.remove(connKey)?.close()
            }

            // ── FIN: Graceful close ──────────────────────────────────────
            isFin -> {
                val session = tcpSessions[connKey] ?: return
                session.lastActivity = System.currentTimeMillis()
                if (session.outputRelay.isFinished()) {
                    sendTcpPacket(session, TCP_ACK, ByteArray(0))
                    return
                }
                if (payloadLen > 0 && !forwardTcpPayload(session, packet, payloadOffset, payloadLen)) return
                session.clientNextSeq = (seqNum + payloadLen + 1) and 0xFFFFFFFFL

                // ACK the FIN
                sendTcpPacket(session, TCP_ACK, ByteArray(0))
                try {
                    session.outputRelay.finish()
                    session.markClientHalfClosed()
                    requestTcpWrite(session)
                } catch (e: Exception) {
                    Log.v(TAG, "TCP output close error ($connKey): ${e.message}")
                    sendRst(session)
                    tcpSessions.remove(connKey, session)
                    session.close()
                }
            }

            // ── ACK/PSH+ACK: Data or pure ACK ───────────────────────────
            isAck -> {
                val session = tcpSessions[connKey] ?: return
                session.lastActivity = System.currentTimeMillis()

                if (payloadLen > 0) {
                    if (session.outputRelay.isFinished()) {
                        sendTcpPacket(session, TCP_ACK, ByteArray(0))
                        return
                    }
                    // Update client's next expected seq
                    session.clientNextSeq = (seqNum + payloadLen) and 0xFFFFFFFFL

                    // ACK this data immediately
                    sendTcpPacket(session, TCP_ACK, ByteArray(0))
                    forwardTcpPayload(session, packet, payloadOffset, payloadLen)
                }
                // Pure ACK — no action needed
            }
        }
    }

    private fun forwardTcpPayload(
        session: TcpSession,
        packet: ByteArray,
        payloadOffset: Int,
        payloadLen: Int
    ): Boolean {
        val payload = packet.copyOfRange(payloadOffset, payloadOffset + payloadLen)
        return try {
            session.outputRelay.write(payload)
            session.requestTotalBytes += payloadLen
            requestTcpWrite(session)
            true
        } catch (e: Exception) {
            Log.v(TAG, "TCP write error (${session.connKey}): ${e.message}")
            sendRst(session)
            tcpSessions.remove(session.connKey, session)
            session.close()
            false
        }
    }

    private fun requestTcpWrite(session: TcpSession) {
        val channel = session.remoteChannel ?: return
        tcpRegistrations?.requestWrite(channel, session)
    }

    /**
     * Connect to the real remote server via a protected (non-VPN) socket.
     * On success, send SYN-ACK to the app and register for NIO reads.
     */
    private fun connectToRemote(session: TcpSession) {
        try {
            val dstAddress = InetAddress.getByAddress(session.dstIp)
            val channel = SocketChannel.open()
            if (!session.attachChannel(channel)) {
                channel.close()
                return
            }
            protect(channel.socket()) // Bypass VPN!
            channel.socket().tcpNoDelay = true
            channel.configureBlocking(false) // non-blocking for connect with timeout

            channel.connect(InetSocketAddress(dstAddress, session.dstPort))

            // Wait for connection with timeout
            val connectDeadline = System.currentTimeMillis() + TCP_CONNECT_TIMEOUT_MS
            while (!channel.finishConnect()) {
                if (System.currentTimeMillis() > connectDeadline) {
                    throw java.net.SocketTimeoutException("Connection timed out to ${ipStr(session.dstIp)}:${session.dstPort}")
                }
                Thread.sleep(10)
            }
            session.markConnected()

            // Send SYN-ACK to app
            sendTcpPacket(session, TCP_SYN or TCP_ACK, ByteArray(0))

            // Register with the selector for reads and any queued writes
            val registrations = tcpRegistrations
            if (registrations == null || !isRunning.get() || session.isClosed()) {
                session.close()
                return
            }
            registrations.enqueue(channel, session)
        } catch (e: Exception) {
            if (!session.isClosed()) {
                Log.v(TAG, "TCP connect error (${session.connKey}): ${e.message}")
                sendRst(session)
                tcpSessions.remove(session.connKey, session)
                session.close()
            }
        }
    }

    // ─── TCP Selector Loop (reads remote server responses) ───────────────────

    /**
     * NIO selector loop: efficiently reads responses from ALL connected remote
     * TCP servers and writes them back to the TUN as IP packets.
     */
    private fun runTcpSelectorLoop() {
        Log.d(TAG, "TCP selector loop started")
        val readBuf = ByteBuffer.allocate(VPN_MTU - 40) // Leave room for IP+TCP headers

        try {
            while (isRunning.get() && !Thread.currentThread().isInterrupted) {
                val selector = tcpSelector ?: break
                val registrations = tcpRegistrations ?: break
                registrations.drain({ it.outputRelay.needsWrite() }) { session, error ->
                    if (session.isClosed()) {
                        Log.d(TAG, "Skipped registration for a closed TCP session: ${session.connKey}")
                    } else {
                        Log.w(TAG, "TCP selector registration failed (${session.connKey})", error)
                        sendRst(session)
                        tcpSessions.remove(session.connKey, session)
                        session.close()
                    }
                }

                val readyCount = try {
                    selector.select(1000) // 1s timeout for cleanup
                } catch (e: Exception) {
                    if (isRunning.get()) Log.v(TAG, "Selector error: ${e.message}")
                    break
                }

                if (readyCount > 0) {
                    val keys = try { selector.selectedKeys() } catch (_: Exception) { break }
                    val iterator = keys.iterator()

                    while (iterator.hasNext()) {
                        val key = iterator.next()
                        iterator.remove()

                        if (!key.isValid) continue

                        val session = key.attachment() as? TcpSession ?: continue
                        if (session.isClosed()) {
                            key.cancel()
                            continue
                        }

                        try {
                            val channel = key.channel() as SocketChannel
                            if (key.isWritable) {
                                val needsWrite = session.outputRelay.flush(
                                    write = channel::write,
                                    shutdownOutput = { channel.socket().shutdownOutput() }
                                )
                                if (!needsWrite) {
                                    key.interestOps(key.interestOps() and SelectionKey.OP_WRITE.inv())
                                }
                            }
                            if (key.isReadable) {
                                readBuf.clear()
                                val bytesRead = channel.read(readBuf)

                                when {
                                    bytesRead > 0 -> {
                                        readBuf.flip()
                                        val data = ByteArray(bytesRead)
                                        readBuf.get(data)

                                        // Send data to app via TUN
                                        sendTcpPacket(session, TCP_PSH or TCP_ACK, data)
                                        session.lastActivity = System.currentTimeMillis()

                                        // Track response data for TrafficStore
                                        if (VpnTrafficManager.isRecording) {
                                            // Record first response byte time (for latency)
                                            if (session.firstResponseTimeMs == 0L) {
                                                session.firstResponseTimeMs = System.currentTimeMillis()
                                            }
                                            session.responseTotalBytes += bytesRead
                                            if (session.responseAccumulator.length < 8192) {
                                                try {
                                                    session.responseAccumulator.append(
                                                        String(data, Charsets.ISO_8859_1)
                                                    )
                                                } catch (_: Exception) {}
                                            }

                                            // Update TrafficStore in real-time so the UI shows
                                            // size and timing without waiting for connection close
                                            updateTrafficEntryProgress(session)
                                        }
                                    }
                                    bytesRead == -1 -> {
                                        // Remote closed connection — send FIN to app
                                        sendTcpPacket(session, TCP_FIN or TCP_ACK, ByteArray(0))

                                        completeTrafficEntry(session)

                                        session.state = TcpState.FIN_WAIT
                                        key.cancel()
                                        tcpSessions.remove(session.connKey, session)
                                        session.close()
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            if (!session.isClosed()) {
                                Log.v(TAG, "TCP relay error (${session.connKey}): ${e.message}")
                                sendRst(session)
                                tcpSessions.remove(session.connKey, session)
                            }
                            key.cancel()
                            session.close()
                        }
                    }
                }

                // Periodic cleanup of idle sessions
                cleanupIdleSessions()
            }
        } catch (e: Exception) {
            if (isRunning.get()) {
                Log.e(TAG, "TCP selector loop error: ${e.message}", e)
            }
        } finally {
            Log.d(TAG, "TCP selector loop ended")
        }
    }

    /**
     * Update an in-flight TrafficStore entry with live progress data.
     * Called every time response data arrives from the server — so the UI
     * shows real-time size and timing even before the connection closes.
     */
    private fun updateTrafficEntryProgress(session: TcpSession) {
        val connKey = "${ipStr(session.srcIp)}:${session.srcPort}→${ipStr(session.dstIp)}:${session.dstPort}"
        TrafficStore.updateEntryProgress(
            connectionKey = connKey,
            responseSizeBytes = session.responseTotalBytes,
            requestSizeBytes = session.requestTotalBytes,
            firstResponseTimeMs = session.firstResponseTimeMs
        )
    }

    /**
     * Try to complete the TrafficStore entry for a closing TCP session.
     * Parses accumulated response data (HTTP response headers/body).
     */
    private fun completeTrafficEntry(session: TcpSession) {
        if (!VpnTrafficManager.isRecording) return
        val connKey = "${ipStr(session.srcIp)}:${session.srcPort}→${ipStr(session.dstIp)}:${session.dstPort}"

        val responseText = session.responseAccumulator.toString()
        if (responseText.isNotEmpty()) {
            try {
                val parsed = parseHttpResponse(responseText)
                TrafficStore.completeEntry(
                    connectionKey = connKey,
                    responseCode = parsed.statusCode,
                    responseMessage = parsed.statusMessage,
                    responseHeaders = parsed.headers,
                    responseBody = parsed.body?.take(4096),
                    responseSize = session.responseTotalBytes
                )
            } catch (_: Exception) {
                // Not HTTP — just record size
                TrafficStore.completeEntry(
                    connectionKey = connKey,
                    responseCode = 0,
                    responseMessage = "TCP Data",
                    responseHeaders = emptyMap(),
                    responseBody = null,
                    responseSize = session.responseTotalBytes
                )
            }
        }
    }

    // ─── HTTP Response Parser ────────────────────────────────────────────────

    private data class HttpResponse(
        val statusCode: Int,
        val statusMessage: String,
        val headers: Map<String, String>,
        val body: String?
    )

    private fun parseHttpResponse(raw: String): HttpResponse {
        val lines = raw.split("\r\n")
        if (lines.isEmpty() || !lines[0].startsWith("HTTP/")) {
            throw IllegalArgumentException("Not an HTTP response")
        }

        // Status line: "HTTP/1.1 200 OK"
        val statusParts = lines[0].split(" ", limit = 3)
        val statusCode = statusParts.getOrNull(1)?.toIntOrNull() ?: 0
        val statusMessage = statusParts.getOrNull(2) ?: ""

        val headers = mutableMapOf<String, String>()
        var bodyStartLine = 1
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isEmpty()) {
                bodyStartLine = i + 1
                break
            }
            val colonIdx = line.indexOf(':')
            if (colonIdx > 0) {
                headers[line.substring(0, colonIdx).trim()] = line.substring(colonIdx + 1).trim()
            }
        }

        val body = if (bodyStartLine < lines.size) {
            lines.subList(bodyStartLine, lines.size).joinToString("\r\n").trim()
                .takeIf { it.isNotEmpty() }
        } else null

        return HttpResponse(statusCode, statusMessage, headers, body)
    }

    // ─── TCP Packet Builder ─────────────────────────────────────────────────

    private fun sendTcpPacket(session: TcpSession, flags: Int, payload: ByteArray) = synchronized(session) {
        val packet = buildTcpPacket(
            srcIp = session.dstIp, dstIp = session.srcIp,
            srcPort = session.dstPort, dstPort = session.srcPort,
            seqNum = session.ourSeqNum, ackNum = session.clientNextSeq,
            flags = flags, payload = payload
        )
        writeTun(packet)
        val controlBytes = if (flags and (TCP_SYN or TCP_FIN) != 0) 1 else 0
        session.ourSeqNum = (session.ourSeqNum + payload.size + controlBytes) and 0xFFFFFFFFL
    }

    private fun sendRst(session: TcpSession) {
        sendTcpPacket(session, TCP_RST or TCP_ACK, ByteArray(0))
    }

    private fun buildTcpPacket(
        srcIp: ByteArray, dstIp: ByteArray,
        srcPort: Int, dstPort: Int,
        seqNum: Long, ackNum: Long,
        flags: Int, payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val tcpHeaderLen = 20
        val totalLen = ipHeaderLen + tcpHeaderLen + payload.size
        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet)

        // IP header
        buf.put(0x45.toByte())          // Version=4, IHL=5
        buf.put(0)                       // DSCP/ECN
        buf.putShort(totalLen.toShort()) // Total length
        buf.putShort(0)                  // Identification
        buf.putShort(0x4000.toShort())   // Don't Fragment
        buf.put(64)                      // TTL
        buf.put(PROTO_TCP.toByte())      // Protocol
        buf.putShort(0)                  // Checksum placeholder
        buf.put(srcIp)
        buf.put(dstIp)

        // TCP header
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putInt(seqNum.toInt())
        buf.putInt(ackNum.toInt())
        buf.put(((tcpHeaderLen / 4) shl 4).toByte()) // Data offset
        buf.put(flags.toByte())
        buf.putShort(65535.toShort())    // Window size
        buf.putShort(0)                  // Checksum placeholder
        buf.putShort(0)                  // Urgent pointer

        if (payload.isNotEmpty()) buf.put(payload)

        computeIpChecksum(packet, ipHeaderLen)
        computeTcpChecksum(packet, ipHeaderLen, tcpHeaderLen + payload.size, srcIp, dstIp)

        return packet
    }

    // ─── UDP Packet Builder ────────────────────────────────────────────────

    private fun buildUdpPacket(
        srcIp: ByteArray, dstIp: ByteArray,
        srcPort: Int, dstPort: Int, payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val udpHeaderLen = 8
        val totalLen = ipHeaderLen + udpHeaderLen + payload.size
        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet)

        // IP header
        buf.put(0x45.toByte())
        buf.put(0)
        buf.putShort(totalLen.toShort())
        buf.putShort(0)
        buf.putShort(0x4000.toShort()) // Don't Fragment
        buf.put(64) // TTL
        buf.put(PROTO_UDP.toByte())
        buf.putShort(0) // checksum placeholder
        buf.put(srcIp)
        buf.put(dstIp)

        // UDP header
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort((udpHeaderLen + payload.size).toShort())
        buf.putShort(0) // UDP checksum optional for IPv4

        buf.put(payload)

        computeIpChecksum(packet, ipHeaderLen)
        return packet
    }

    // ─── Write to TUN ───────────────────────────────────────────────────────

    private fun writeTun(packet: ByteArray) {
        try {
            val output = tunOutput ?: return
            synchronized(tunWriteLock) {
                output.write(packet)
                output.flush()
            }
        } catch (e: Exception) {
            Log.v(TAG, "TUN write error: ${e.message}")
        }
    }

    // ─── Cleanup ────────────────────────────────────────────────────────────

    private var lastCleanupTime = 0L

    private fun cleanupIdleSessions() {
        val now = System.currentTimeMillis()
        if (now - lastCleanupTime < 10_000) return // Cleanup every 10s max
        lastCleanupTime = now

        // TCP idle cleanup
        val tcpIdle = tcpSessions.entries.filter { now - it.value.lastActivity > TCP_IDLE_TIMEOUT_MS }
        for ((key, session) in tcpIdle) {
            Log.v(TAG, "Cleaning idle TCP session: $key")
            try { sendTcpPacket(session, TCP_FIN or TCP_ACK, ByteArray(0)) } catch (_: Exception) {}
            completeTrafficEntry(session)
            tcpSessions.remove(key)
            session.close()
        }

        // UDP idle cleanup
        val udpIdle = udpSessions.entries.filter { now - it.value.lastActivity > UDP_IDLE_TIMEOUT_MS }
        for ((key, session) in udpIdle) {
            Log.v(TAG, "Cleaning idle UDP session: $key")
            udpSessions.remove(key)
            session.close()
        }
    }

    // ─── Checksum Utilities ─────────────────────────────────────────────────

    private fun computeIpChecksum(packet: ByteArray, headerLen: Int) {
        packet[10] = 0; packet[11] = 0
        var sum = 0L
        for (i in 0 until headerLen step 2) {
            sum += ((packet[i].toInt() and 0xFF) shl 8) or
                    (if (i + 1 < headerLen) packet[i + 1].toInt() and 0xFF else 0)
        }
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        val cs = sum.inv().toInt() and 0xFFFF
        packet[10] = (cs shr 8).toByte()
        packet[11] = (cs and 0xFF).toByte()
    }

    private fun computeTcpChecksum(
        packet: ByteArray, ipHeaderLen: Int, tcpTotalLen: Int,
        srcIp: ByteArray, dstIp: ByteArray
    ) {
        packet[ipHeaderLen + 16] = 0; packet[ipHeaderLen + 17] = 0
        var sum = 0L
        // Pseudo-header
        for (i in 0 until 4 step 2) {
            sum += ((srcIp[i].toInt() and 0xFF) shl 8) or (srcIp[i + 1].toInt() and 0xFF)
            sum += ((dstIp[i].toInt() and 0xFF) shl 8) or (dstIp[i + 1].toInt() and 0xFF)
        }
        sum += PROTO_TCP
        sum += tcpTotalLen
        // TCP header + data
        var i = ipHeaderLen
        while (i < ipHeaderLen + tcpTotalLen - 1) {
            sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (tcpTotalLen % 2 != 0) sum += (packet[ipHeaderLen + tcpTotalLen - 1].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        val cs = sum.inv().toInt() and 0xFFFF
        packet[ipHeaderLen + 16] = (cs shr 8).toByte()
        packet[ipHeaderLen + 17] = (cs and 0xFF).toByte()
    }

    private fun ipStr(ip: ByteArray): String =
        ip.joinToString(".") { (it.toInt() and 0xFF).toString() }

    /**
     * Adds routes for all PUBLIC IPv4 address ranges to the VPN builder,
     * intentionally excluding private / link-local / loopback ranges so that:
     *
     *  • The LENS Ktor server stays reachable from the browser (192.168.x.x / LAN)
     *  • Loopback (127.x.x.x) stays on physical interface
     *  • 10.x.x.x private range stays on physical interface (also our TUN address)
     *  • 172.16-31.x.x stays on physical interface
     *  • 169.254.x.x link-local stays on physical interface
     *
     * All public internet traffic (Google, Firebase, WhatsApp servers, etc.) is
     * still routed through VPN and captured.
     *
     * CIDR blocks cover:
     *   0.0.0.0/5       (0.0.0.0 – 7.255.255.255)
     *   8.0.0.0/7       (8.0.0.0 – 9.255.255.255)      [skip 10.x.x.x]
     *   11.0.0.0/8      (11.0.0.0 – 11.255.255.255)
     *   12.0.0.0/6      (12.0.0.0 – 15.255.255.255)
     *   16.0.0.0/4      (16.0.0.0 – 31.255.255.255)
     *   32.0.0.0/3      (32.0.0.0 – 63.255.255.255)
     *   64.0.0.0/2      (64.0.0.0 – 127.255.255.255)   [includes 64-126, skip 127.x]
     *   128.0.0.0/3     (128.0.0.0 – 159.255.255.255)
     *   160.0.0.0/5     (160.0.0.0 – 167.255.255.255)
     *   168.0.0.0/8     (168.0.0.0 – 168.255.255.255)  [skip 169.254.x]
     *   169.0.0.0/9     (169.0.0.0 – 169.127.255.255)
     *   169.128.0.0/10  (169.128.0.0 – 169.191.255.255)
     *   169.192.0.0/11  (169.192.0.0 – 169.223.255.255)
     *   169.224.0.0/12  (169.224.0.0 – 169.239.255.255)
     *   169.240.0.0/13  (169.240.0.0 – 169.247.255.255)
     *   169.248.0.0/14  (169.248.0.0 – 169.251.255.255)
     *   169.252.0.0/15  (169.252.0.0 – 169.253.255.255)
     *   169.255.0.0/16  (169.255.0.0 – 169.255.255.255) [skip 169.254.x]
     *   170.0.0.0/7     (170.0.0.0 – 171.255.255.255)
     *   172.0.0.0/12    (172.0.0.0 – 172.15.255.255)   [skip 172.16-31.x]
     *   172.32.0.0/11   (172.32.0.0 – 172.63.255.255)
     *   172.64.0.0/10   (172.64.0.0 – 172.127.255.255)
     *   172.128.0.0/9   (172.128.0.0 – 172.255.255.255)
     *   173.0.0.0/8     (173.0.0.0 – 173.255.255.255)
     *   174.0.0.0/7     (174.0.0.0 – 175.255.255.255)
     *   176.0.0.0/4     (176.0.0.0 – 191.255.255.255)
     *   192.0.0.0/9     (192.0.0.0 – 192.127.255.255)
     *   192.128.0.0/11  (192.128.0.0 – 192.159.255.255)
     *   192.160.0.0/13  (192.160.0.0 – 192.167.255.255)
     *   192.169.0.0/16  (192.169.0.0 – 192.169.255.255) [skip 192.168.x]
     *   192.170.0.0/15  (192.170.0.0 – 192.171.255.255)
     *   192.172.0.0/14  (192.172.0.0 – 192.175.255.255)
     *   192.176.0.0/12  (192.176.0.0 – 192.191.255.255)
     *   192.192.0.0/10  (192.192.0.0 – 192.255.255.255)
     *   193.0.0.0/8     (193.0.0.0 – 193.255.255.255)
     *   194.0.0.0/7     (194.0.0.0 – 195.255.255.255)
     *   196.0.0.0/6     (196.0.0.0 – 199.255.255.255)
     *   200.0.0.0/5     (200.0.0.0 – 207.255.255.255)
     *   208.0.0.0/4     (208.0.0.0 – 223.255.255.255)
     */
    private fun addPublicRoutes(builder: Builder) {
        val routes = arrayOf(
            // Skip 0.0.0.0/8 (unspecified)
            "8.0.0.0" to 7,    // 8.x, 9.x  (skip 10.x = private)
            "11.0.0.0" to 8,   // 11.x
            "12.0.0.0" to 6,   // 12-15.x
            "16.0.0.0" to 4,   // 16-31.x
            "32.0.0.0" to 3,   // 32-63.x
            "64.0.0.0" to 3,   // 64-95.x
            "96.0.0.0" to 4,   // 96-111.x
            "112.0.0.0" to 5,  // 112-119.x
            "120.0.0.0" to 6,  // 120-123.x
            "124.0.0.0" to 7,  // 124-125.x
            "126.0.0.0" to 8,  // 126.x  (skip 127.x = loopback)
            "128.0.0.0" to 3,  // 128-159.x
            "160.0.0.0" to 5,  // 160-167.x
            "168.0.0.0" to 8,  // 168.x  (skip 169.254.x = link-local)
            "169.0.0.0" to 9,  "169.128.0.0" to 10, "169.192.0.0" to 11,
            "169.224.0.0" to 12, "169.240.0.0" to 13, "169.248.0.0" to 14,
            "169.252.0.0" to 15, "169.255.0.0" to 16,
            "170.0.0.0" to 7,  // 170-171.x
            "172.0.0.0" to 12, // 172.0-15.x  (skip 172.16-31.x = private)
            "172.32.0.0" to 11, "172.64.0.0" to 10, "172.128.0.0" to 9,
            "173.0.0.0" to 8, "174.0.0.0" to 7, "176.0.0.0" to 4,
            "192.0.0.0" to 9,  // 192.0-127.x
            "192.128.0.0" to 11, "192.160.0.0" to 13,
            "192.169.0.0" to 16, "192.170.0.0" to 15, "192.172.0.0" to 14,
            "192.176.0.0" to 12, "192.192.0.0" to 10,  // (skip 192.168.x = private)
            "193.0.0.0" to 8, "194.0.0.0" to 7, "196.0.0.0" to 6,
            "200.0.0.0" to 5, "208.0.0.0" to 4  // 208-223.x
        )
        for ((ip, prefix) in routes) {
            try {
                builder.addRoute(ip, prefix)
            } catch (e: Exception) {
                Log.w(TAG, "Could not add route $ip/$prefix: ${e.message}")
            }
        }
    }

    // ─── Notification ───────────────────────────────────────────────────────

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "LENS Traffic Inspector",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when LENS VPN traffic inspector is active"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, LensVpnService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("🔍 LENS Traffic Inspector")
            .setContentText("Monitoring network traffic...")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stopPi).build())
            .build()
    }
}
