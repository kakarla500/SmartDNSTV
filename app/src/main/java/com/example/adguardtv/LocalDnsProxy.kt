package com.example.adguardtv

import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight local DNS-only VPN proxy/sinkhole.
 *
 * Only UDP/53 packets destined for the virtual DNS IP (10.255.255.1) are routed
 * into tun0 — all video/audio streaming traffic goes straight to the ISP with
 * zero speed loss.
 *
 * Blocked domains (OTT ads, trackers, Prime Video ad beacons) receive an immediate
 * sinkhole response (0.0.0.0 for A, :: for AAAA, NXDOMAIN for HTTPS/SVCB/others).
 * Allowed domains are forwarded via a protected UDP socket to the selected upstream
 * resolver with automatic failover to secondary resolvers.
 */
class LocalDnsProxy(
    private val vpnService: VpnService,
    private val tunInterface: ParcelFileDescriptor,
    private val upstreamServers: List<String>,
    private val ottAdBlockEnabled: Boolean,
    private val primeVideoShieldEnabled: Boolean,
    private val onQueryProcessed: (domain: String, blocked: Boolean, isPrimeVideo: Boolean) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var readerThread: Thread? = null
    private val workerPool: ExecutorService = Executors.newFixedThreadPool(8)
    private val writeLock = Any()
    private val outputStream = FileOutputStream(tunInterface.fileDescriptor)
    private val inputStream = FileInputStream(tunInterface.fileDescriptor)

    fun start() {
        if (!running.compareAndSet(false, true)) return
        readerThread = Thread({ runLoop() }, "SmartDnsProxy-Reader").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        readerThread?.interrupt()
        workerPool.shutdownNow()
        try {
            inputStream.close()
        } catch (_: Exception) {
        }
        try {
            outputStream.close()
        } catch (_: Exception) {
        }
    }

    private fun runLoop() {
        val packetBuffer = ByteArray(32767)
        while (running.get()) {
            val length = try {
                inputStream.read(packetBuffer)
            } catch (_: Exception) {
                break
            }
            if (length <= 0) continue

            val rawCopy = packetBuffer.copyOf(length)
            val parsed = parseIpv4UdpPacket(rawCopy, length) ?: continue
            if (parsed.dstPort != 53) continue

            workerPool.execute {
                handleDnsQuery(parsed)
            }
        }
    }

    private fun handleDnsQuery(packet: ParsedIpv4UdpPacket) {
        val dnsQuery = packet.payload
        val queryInfo = parseDnsQuery(dnsQuery)
        val domain = queryInfo?.domain.orEmpty()
        val qType = queryInfo?.qType ?: TYPE_A

        val isPrimeAd = primeVideoShieldEnabled && AdBlockEngine.isPrimeVideoAdDomain(domain)
        val shouldBlock = domain.isNotEmpty() && AdBlockEngine.shouldBlock(
            rawDomain = domain,
            ottAdBlockEnabled = ottAdBlockEnabled,
            primeVideoShieldEnabled = primeVideoShieldEnabled
        )

        val dnsResponse: ByteArray? = if (shouldBlock) {
            onQueryProcessed(domain, true, isPrimeAd)
            buildBlockedDnsResponse(dnsQuery, qType)
        } else {
            onQueryProcessed(domain, false, false)
            forwardToUpstream(dnsQuery)
        }

        if (dnsResponse != null && running.get()) {
            val responsePacket = buildIpv4UdpResponsePacket(
                srcIp = packet.dstIp,
                dstIp = packet.srcIp,
                srcPort = packet.dstPort,
                dstPort = packet.srcPort,
                udpPayload = dnsResponse
            )
            try {
                synchronized(writeLock) {
                    outputStream.write(responsePacket)
                    outputStream.flush()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun forwardToUpstream(query: ByteArray): ByteArray? {
        val servers = if (upstreamServers.isNotEmpty()) upstreamServers else listOf("94.140.14.14", "94.140.15.15")
        val responseBuf = ByteArray(4096)

        for (serverIp in servers) {
            if (!running.get()) return null
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                socket.soTimeout = UPSTREAM_TIMEOUT_MS
                if (!vpnService.protect(socket)) {
                    continue
                }
                val upstreamAddress = InetAddress.getByName(serverIp)
                val outPacket = DatagramPacket(query, query.size, upstreamAddress, 53)
                socket.send(outPacket)

                val inPacket = DatagramPacket(responseBuf, responseBuf.size)
                socket.receive(inPacket)
                return responseBuf.copyOf(inPacket.length)
            } catch (_: Exception) {
                // Fail over to secondary DNS server
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }
        return null
    }

    data class ParsedIpv4UdpPacket(
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val payload: ByteArray
    )

    data class DnsQueryInfo(
        val domain: String,
        val qType: Int
    )

    companion object {
        const val VIRTUAL_DNS_IP = "10.255.255.1"
        const val VIRTUAL_CLIENT_IP = "10.255.255.2"
        const val TYPE_A = 1
        const val TYPE_AAAA = 28
        private const val PROTOCOL_UDP = 17
        private const val UPSTREAM_TIMEOUT_MS = 2500

        /**
         * Parses an IPv4 + UDP packet read from tun0. Returns null for non-IPv4,
         * non-UDP, or truncated/malformed packets.
         */
        fun parseIpv4UdpPacket(raw: ByteArray, length: Int = raw.size): ParsedIpv4UdpPacket? {
            if (length < 28) return null
            val version = (raw[0].toInt() shr 4) and 0x0F
            if (version != 4) return null

            val ihl = (raw[0].toInt() and 0x0F) * 4
            if (ihl < 20 || length < ihl + 8) return null

            val protocol = raw[9].toInt() and 0xFF
            if (protocol != PROTOCOL_UDP) return null

            val srcIp = raw.copyOfRange(12, 16)
            val dstIp = raw.copyOfRange(16, 20)

            val srcPort = ((raw[ihl].toInt() and 0xFF) shl 8) or (raw[ihl + 1].toInt() and 0xFF)
            val dstPort = ((raw[ihl + 2].toInt() and 0xFF) shl 8) or (raw[ihl + 3].toInt() and 0xFF)
            val udpLength = ((raw[ihl + 4].toInt() and 0xFF) shl 8) or (raw[ihl + 5].toInt() and 0xFF)
            if (udpLength < 8 || ihl + udpLength > length) return null

            val payload = raw.copyOfRange(ihl + 8, ihl + udpLength)
            return ParsedIpv4UdpPacket(srcIp, dstIp, srcPort, dstPort, payload)
        }

        /**
         * Extracts the first question's domain name and QTYPE from a raw DNS message.
         */
        fun parseDnsQuery(dns: ByteArray): DnsQueryInfo? {
            if (dns.size < 17) return null
            val qdCount = ((dns[4].toInt() and 0xFF) shl 8) or (dns[5].toInt() and 0xFF)
            if (qdCount < 1) return null

            val labels = mutableListOf<String>()
            var offset = 12
            var steps = 0

            while (offset < dns.size && steps < 128) {
                steps++
                val len = dns[offset].toInt() and 0xFF
                if (len == 0) {
                    offset++
                    break
                }
                // Compression pointer is unexpected in first question, guard against loops
                if ((len and 0xC0) == 0xC0) {
                    return null
                }
                offset++
                if (offset + len > dns.size) return null
                labels.add(String(dns, offset, len, Charsets.US_ASCII))
                offset += len
            }

            if (offset + 4 > dns.size || labels.isEmpty()) return null
            val qType = ((dns[offset].toInt() and 0xFF) shl 8) or (dns[offset + 1].toInt() and 0xFF)
            val domain = labels.joinToString(".").lowercase()
            return DnsQueryInfo(domain, qType)
        }

        /**
         * Builds a valid RFC 1035 DNS sinkhole response.
         * - A queries receive 0.0.0.0
         * - AAAA queries receive ::
         * - HTTPS / SVCB / other queries receive NXDOMAIN (RCODE=3) so apps
         *   do not upgrade around DNS blocking via DoH/QUIC hints.
         */
        fun buildBlockedDnsResponse(query: ByteArray, qType: Int): ByteArray? {
            if (query.size < 12) return null

            // Find end of Question section
            var offset = 12
            var steps = 0
            while (offset < query.size && steps < 128) {
                steps++
                val len = query[offset].toInt() and 0xFF
                if (len == 0) {
                    offset += 5 // null terminator + QTYPE (2) + QCLASS (2)
                    break
                }
                if ((len and 0xC0) == 0xC0) {
                    offset += 6 // pointer (2) + QTYPE (2) + QCLASS (2)
                    break
                }
                offset += 1 + len
            }
            if (offset > query.size) return null

            val questionEnd = offset
            val isAddressQuery = (qType == TYPE_A || qType == TYPE_AAAA)
            val rDataSize = if (qType == TYPE_A) 4 else if (qType == TYPE_AAAA) 16 else 0
            val answerSize = if (isAddressQuery) 12 + rDataSize else 0

            val resp = ByteArray(questionEnd + answerSize)
            System.arraycopy(query, 0, resp, 0, questionEnd)

            // Copy RD bit from request, set QR=1, RA=1
            val rd = query[2].toInt() and 0x01
            resp[2] = (0x80 or rd).toByte()
            // NOERROR (0) for A/AAAA sinkhole, NXDOMAIN (3) for other types
            resp[3] = (0x80 or if (isAddressQuery) 0 else 3).toByte()

            // ANCOUNT = 1 for A/AAAA, 0 for NXDOMAIN
            resp[6] = 0
            resp[7] = if (isAddressQuery) 1 else 0
            // NSCOUNT = 0, ARCOUNT = 0
            resp[8] = 0
            resp[9] = 0
            resp[10] = 0
            resp[11] = 0

            if (isAddressQuery) {
                var idx = questionEnd
                // Name pointer to offset 12 (0xC00C)
                resp[idx++] = 0xC0.toByte()
                resp[idx++] = 0x0C.toByte()
                // TYPE
                resp[idx++] = ((qType shr 8) and 0xFF).toByte()
                resp[idx++] = (qType and 0xFF).toByte()
                // CLASS IN (1)
                resp[idx++] = 0x00
                resp[idx++] = 0x01
                // TTL = 60 seconds
                resp[idx++] = 0x00
                resp[idx++] = 0x00
                resp[idx++] = 0x00
                resp[idx++] = 0x3C
                // RDLENGTH
                resp[idx++] = ((rDataSize shr 8) and 0xFF).toByte()
                resp[idx++] = (rDataSize and 0xFF).toByte()
                // RDATA is already zero-filled (0.0.0.0 or ::)
            }
            return resp
        }

        /**
         * Wraps a UDP payload inside a valid IPv4 + UDP response packet with proper checksums.
         */
        fun buildIpv4UdpResponsePacket(
            srcIp: ByteArray,
            dstIp: ByteArray,
            srcPort: Int,
            dstPort: Int,
            udpPayload: ByteArray
        ): ByteArray {
            val ipHeaderLen = 20
            val udpHeaderLen = 8
            val udpLen = udpHeaderLen + udpPayload.size
            val totalLen = ipHeaderLen + udpLen
            val buffer = ByteBuffer.allocate(totalLen)

            // IPv4 Header
            buffer.put(0x45.toByte()) // Version 4, IHL 5 (20 bytes)
            buffer.put(0x00.toByte()) // DSCP / ECN
            buffer.putShort(totalLen.toShort())
            buffer.putShort(0.toShort()) // Identification
            buffer.putShort(0x4000.toShort()) // Don't Fragment
            buffer.put(64.toByte()) // TTL
            buffer.put(PROTOCOL_UDP.toByte())
            buffer.putShort(0.toShort()) // Header checksum placeholder
            buffer.put(srcIp, 0, 4)
            buffer.put(dstIp, 0, 4)

            // UDP Header
            buffer.putShort(srcPort.toShort())
            buffer.putShort(dstPort.toShort())
            buffer.putShort(udpLen.toShort())
            buffer.putShort(0.toShort()) // Optional UDP checksum (0 = unused in IPv4)
            buffer.put(udpPayload)

            val packet = buffer.array()
            val checksum = computeIpv4Checksum(packet, ipHeaderLen)
            packet[10] = ((checksum shr 8) and 0xFF).toByte()
            packet[11] = (checksum and 0xFF).toByte()
            return packet
        }

        fun computeIpv4Checksum(header: ByteArray, length: Int): Int {
            var sum = 0
            var i = 0
            while (i < length) {
                if (i == 10) {
                    i += 2
                    continue
                }
                val high = header[i].toInt() and 0xFF
                val low = if (i + 1 < length) header[i + 1].toInt() and 0xFF else 0
                sum += (high shl 8) or low
                i += 2
            }
            while ((sum shr 16) != 0) {
                sum = (sum and 0xFFFF) + (sum shr 16)
            }
            return sum.inv() and 0xFFFF
        }
    }
}
