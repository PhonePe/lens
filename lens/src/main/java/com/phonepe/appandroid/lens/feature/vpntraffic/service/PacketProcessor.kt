package com.phonepe.appandroid.lens.feature.vpntraffic.service

import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.feature.vpntraffic.model.TrafficEntry
import com.phonepe.appandroid.lens.feature.vpntraffic.store.TrafficStore
import java.nio.ByteBuffer

/**
 * Parses raw IP packets off the VPN TUN interface and extracts:
 *
 *  • HTTP (port 80)  — method, path, headers, body (request side)
 *  • HTTPS (port 443) — hostname from TLS ClientHello SNI extension
 *  • DNS (port 53)   — queried domain names
 *  • Other TCP/UDP   — host:port metadata only
 *
 * ┌─────────────────────────────────────────────────────────────┐
 * │ IPv4 Header (20 bytes minimum)                               │
 * │  Byte 0    : Version (4 bits) + IHL (4 bits)                 │
 * │  Byte 9    : Protocol (6=TCP, 17=UDP)                        │
 * │  Bytes 12-15: Source IP                                      │
 * │  Bytes 16-19: Destination IP                                 │
 * ├─────────────────────────────────────────────────────────────┤
 * │ TCP Header (20 bytes minimum)                                │
 * │  Bytes 0-1 : Source port                                     │
 * │  Bytes 2-3 : Destination port                                │
 * │  Byte 12   : Data offset (4 bits, in 32-bit words)           │
 * │  Byte 13   : Flags (SYN, ACK, PSH, FIN, RST)                │
 * └─────────────────────────────────────────────────────────────┘
 */
internal object PacketProcessor {

    private const val TAG = "PacketProcessor"

    // IP protocol numbers
    private const val PROTO_TCP = 6
    private const val PROTO_UDP = 17

    // Common ports
    private const val PORT_HTTP = 80
    private const val PORT_HTTPS = 443
    private const val PORT_DNS = 53
    private const val PORT_ALT_HTTP = 8080

    // TCP flag masks
    private const val FLAG_SYN = 0x02
    private const val FLAG_PSH = 0x08

    /**
     * Parse a raw IP packet and log it to TrafficStore if it's interesting.
     * Returns the packet unmodified (we observe passively; forwarding is handled by VpnService).
     */
    fun processOutbound(packet: ByteArray) {
        if (packet.size < 20) return // Too small for IPv4 header
        try {
            val buf = ByteBuffer.wrap(packet)

            // IPv4 header
            val versionIhl = buf.get().toInt() and 0xFF
            val version = versionIhl shr 4
            if (version != 4) return // Only IPv4 for now

            val ihl = (versionIhl and 0x0F) * 4 // Header length in bytes
            buf.position(9)
            val protocol = buf.get().toInt() and 0xFF

            buf.position(12)
            val srcIp = readIp(buf)
            val dstIp = readIp(buf)

            when (protocol) {
                PROTO_TCP -> processTcp(packet, ihl, srcIp, dstIp)
                PROTO_UDP -> processUdp(packet, ihl, srcIp, dstIp)
            }
        } catch (e: Exception) {
            Log.v(TAG, "Packet parse error: ${e.message}")
        }
    }

    /**
     * Parse an inbound (response) IP packet. Currently used for DNS responses
     * to correlate resolved IPs with queried domains.
     */
    fun processInbound(packet: ByteArray) {
        if (packet.size < 20) return
        try {
            val buf = ByteBuffer.wrap(packet)
            val versionIhl = buf.get().toInt() and 0xFF
            if (versionIhl shr 4 != 4) return

            val ihl = (versionIhl and 0x0F) * 4
            buf.position(9)
            val protocol = buf.get().toInt() and 0xFF

            if (protocol == PROTO_UDP) {
                buf.position(12)
                val srcIp = readIp(buf)
                val dstIp = readIp(buf)
                processUdp(packet, ihl, srcIp, dstIp)
            }
        } catch (e: Exception) {
            Log.v(TAG, "Inbound parse error: ${e.message}")
        }
    }

    // ─── TCP ─────────────────────────────────────────────────────────────────

    private fun processTcp(packet: ByteArray, ipHeaderLen: Int, srcIp: String, dstIp: String) {
        if (packet.size < ipHeaderLen + 20) return
        val buf = ByteBuffer.wrap(packet)
        buf.position(ipHeaderLen)

        val srcPort = buf.short.toInt() and 0xFFFF
        val dstPort = buf.short.toInt() and 0xFFFF
        buf.position(ipHeaderLen + 12)
        val dataOffset = ((buf.get().toInt() and 0xFF) shr 4) * 4
        val flags = buf.get().toInt() and 0xFF

        val tcpPayloadOffset = ipHeaderLen + dataOffset
        val payloadLen = packet.size - tcpPayloadOffset
        val hasPush = flags and FLAG_PSH != 0

        val connKey = "$srcIp:$srcPort→$dstIp:$dstPort"

        when {
            dstPort == PORT_HTTP || dstPort == PORT_ALT_HTTP -> {
                if (hasPush && payloadLen > 0) {
                    val payload = packet.sliceArray(tcpPayloadOffset until packet.size)
                    parseHttpRequest(connKey, dstIp, dstPort, payload)
                }
            }
            dstPort == PORT_HTTPS -> {
                if (hasPush && payloadLen > 0) {
                    val payload = packet.sliceArray(tcpPayloadOffset until packet.size)
                    val sni = extractTlsSni(payload)
                    if (sni != null) {
                        val entry = TrafficEntry(
                            id = TrafficStore.nextId(),
                            startTimeMs = System.currentTimeMillis(),
                            protocol = "HTTPS",
                            host = sni,
                            port = dstPort,
                            path = null,  // Can't see path without decryption
                            sourceHint = TrafficEntry.guessSource(sni),
                            requestSizeBytes = payloadLen.toLong()
                        )
                        TrafficStore.beginEntry(connKey, entry)
                    }
                }
            }
            else -> {
                // Other TCP — log connection-level metadata only
                if (flags and FLAG_SYN != 0) {
                    val entry = TrafficEntry(
                        id = TrafficStore.nextId(),
                        startTimeMs = System.currentTimeMillis(),
                        protocol = "TCP",
                        host = dstIp,
                        port = dstPort
                    )
                    TrafficStore.beginEntry(connKey, entry)
                }
            }
        }
    }

    // ─── HTTP parsing ────────────────────────────────────────────────────────

    private fun parseHttpRequest(connKey: String, dstIp: String, dstPort: Int, payload: ByteArray) {
        try {
            val text = String(payload, Charsets.ISO_8859_1)
            val lines = text.split("\r\n")
            if (lines.isEmpty()) return

            // Request line: "GET /path HTTP/1.1"
            val requestLine = lines[0].split(" ")
            if (requestLine.size < 2) return
            val method = requestLine[0].uppercase()
            if (method !in listOf("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS")) return

            val fullPath = requestLine[1]
            val (path, query) = if ('?' in fullPath) {
                val idx = fullPath.indexOf('?')
                fullPath.substring(0, idx) to fullPath.substring(idx + 1)
            } else {
                fullPath to null
            }

            // Parse headers
            val headers = mutableMapOf<String, String>()
            var bodyStartLine = 1
            for (i in 1 until lines.size) {
                val line = lines[i]
                if (line.isEmpty()) { bodyStartLine = i + 1; break }
                val colonIdx = line.indexOf(':')
                if (colonIdx > 0) {
                    headers[line.substring(0, colonIdx).trim()] = line.substring(colonIdx + 1).trim()
                }
            }

            val host = headers["Host"] ?: dstIp

            // Body (for POST/PUT/PATCH)
            val body = if (bodyStartLine < lines.size && method in listOf("POST", "PUT", "PATCH")) {
                lines.subList(bodyStartLine, lines.size).joinToString("\r\n").trim()
                    .takeIf { it.isNotEmpty() }
            } else null

            val entry = TrafficEntry(
                id = TrafficStore.nextId(),
                startTimeMs = System.currentTimeMillis(),
                protocol = "HTTP",
                method = method,
                host = host,
                port = dstPort,
                path = path,
                queryString = query,
                requestHeaders = headers,
                requestBody = body?.take(4096), // Limit body logging to 4KB
                requestSizeBytes = payload.size.toLong(),
                sourceHint = TrafficEntry.guessSource(host)
            )
            TrafficStore.beginEntry(connKey, entry)
        } catch (e: Exception) {
            Log.v(TAG, "HTTP parse error: ${e.message}")
        }
    }

    // ─── TLS SNI extraction ───────────────────────────────────────────────────

    /**
     * Extract the Server Name Indication (SNI) hostname from a TLS ClientHello.
     *
     * TLS Record:
     *   Byte 0: Content type (0x16 = Handshake)
     *   Byte 1-2: Protocol version (0x0301–0x0303)
     *   Byte 3-4: Record length
     *
     * Handshake Message:
     *   Byte 5: Handshake type (0x01 = ClientHello)
     *   Bytes 6-8: Length
     *   Bytes 9-10: Client version
     *   Bytes 11-42: Random (32 bytes)
     *   Byte 43: Session ID length (variable)
     *   ...extensions...
     *     Extension type 0x0000 = SNI
     *       2 bytes: SNI list length
     *       1 byte: name type (0x00 = host_name)
     *       2 bytes: name length
     *       N bytes: hostname
     */
    private fun extractTlsSni(payload: ByteArray): String? {
        if (payload.size < 43) return null
        try {
            val buf = ByteBuffer.wrap(payload)

            // Check TLS handshake record
            if (buf.get().toInt() and 0xFF != 0x16) return null // Not a handshake record
            val major = buf.get().toInt() and 0xFF
            if (major != 0x03) return null // Not TLS 3.x

            buf.position(5)
            if (buf.get().toInt() and 0xFF != 0x01) return null // Not ClientHello

            // Skip to session ID
            buf.position(43)
            val sessionIdLen = buf.get().toInt() and 0xFF
            if (buf.position() + sessionIdLen > buf.limit()) return null
            buf.position(buf.position() + sessionIdLen)

            // Skip cipher suites
            val cipherSuitesLen = buf.short.toInt() and 0xFFFF
            if (buf.position() + cipherSuitesLen > buf.limit()) return null
            buf.position(buf.position() + cipherSuitesLen)

            // Skip compression methods
            val compressionLen = buf.get().toInt() and 0xFF
            if (buf.position() + compressionLen > buf.limit()) return null
            buf.position(buf.position() + compressionLen)

            // Extensions
            if (buf.remaining() < 2) return null
            val extensionsLen = buf.short.toInt() and 0xFFFF
            val extensionsEnd = buf.position() + extensionsLen

            while (buf.position() + 4 <= extensionsEnd && buf.position() + 4 <= buf.limit()) {
                val extType = buf.short.toInt() and 0xFFFF
                val extLen = buf.short.toInt() and 0xFFFF

                if (extType == 0x0000) { // SNI extension
                    if (buf.remaining() < 5) break
                    buf.short // SNI list length
                    val nameType = buf.get().toInt() and 0xFF
                    if (nameType != 0x00) break // Not host_name
                    val nameLen = buf.short.toInt() and 0xFFFF
                    if (buf.remaining() < nameLen) break
                    val nameBytes = ByteArray(nameLen)
                    buf.get(nameBytes)
                    return String(nameBytes, Charsets.US_ASCII)
                } else {
                    if (buf.position() + extLen > buf.limit()) break
                    buf.position(buf.position() + extLen)
                }
            }
        } catch (e: Exception) {
            Log.v(TAG, "SNI parse error: ${e.message}")
        }
        return null
    }

    // ─── UDP / DNS ────────────────────────────────────────────────────────────

    private fun processUdp(packet: ByteArray, ipHeaderLen: Int, srcIp: String, dstIp: String) {
        if (packet.size < ipHeaderLen + 8) return
        val buf = ByteBuffer.wrap(packet)
        buf.position(ipHeaderLen)
        val srcPort = buf.short.toInt() and 0xFFFF
        val dstPort = buf.short.toInt() and 0xFFFF

        if (dstPort == PORT_DNS || srcPort == PORT_DNS) {
            val payloadOffset = ipHeaderLen + 8
            if (payloadOffset < packet.size) {
                val dnsPayload = packet.sliceArray(payloadOffset until packet.size)
                parseDnsQuery(dnsPayload)
            }
        }
    }

    /**
     * Parse DNS query to extract the queried domain name.
     * DNS Message: ID(2) + Flags(2) + QDCOUNT(2) + ... + Questions
     * Question: QNAME (length-prefixed labels ending in 0) + QTYPE(2) + QCLASS(2)
     */
    private fun parseDnsQuery(payload: ByteArray) {
        if (payload.size < 12) return
        try {
            val buf = ByteBuffer.wrap(payload)
            val flags = buf.getShort(2).toInt() and 0xFFFF
            val isQuery = flags and 0x8000 == 0 // QR bit 0 = query
            if (!isQuery) return

            buf.position(12) // Skip header, start at first question
            val domain = buildString {
                while (buf.hasRemaining()) {
                    val labelLen = buf.get().toInt() and 0xFF
                    if (labelLen == 0) break
                    if (isNotEmpty()) append(".")
                    val label = ByteArray(labelLen)
                    buf.get(label)
                    append(String(label, Charsets.US_ASCII))
                }
            }
            if (domain.isNotBlank()) {
                val connKey = "dns:${System.nanoTime()}"
                val entry = TrafficEntry(
                    id = TrafficStore.nextId(),
                    startTimeMs = System.currentTimeMillis(),
                    protocol = "DNS",
                    host = domain,
                    port = 53,
                    sourceHint = TrafficEntry.guessSource(domain),
                    isComplete = true
                )
                TrafficStore.beginEntry(connKey, entry)
            }
        } catch (e: Exception) {
            Log.v(TAG, "DNS parse error: ${e.message}")
        }
    }

    // ─── Utilities ────────────────────────────────────────────────────────────

    private fun readIp(buf: ByteBuffer): String {
        return (0 until 4).joinToString(".") { (buf.get().toInt() and 0xFF).toString() }
    }
}
