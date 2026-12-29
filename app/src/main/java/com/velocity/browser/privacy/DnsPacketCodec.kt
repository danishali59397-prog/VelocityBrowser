package com.velocity.browser.privacy

import java.nio.ByteBuffer
import java.util.Locale

data class ParsedDnsPacket(
    val srcIp: ByteArray,
    val dstIp: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val dnsQuery: ByteArray,
    val queryDomain: String?,
    val transactionId: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedDnsPacket) return false
        return srcPort == other.srcPort && dstPort == other.dstPort &&
            transactionId == other.transactionId && queryDomain == other.queryDomain &&
            srcIp.contentEquals(other.srcIp) && dstIp.contentEquals(other.dstIp) &&
            dnsQuery.contentEquals(other.dnsQuery)
    }

    override fun hashCode(): Int {
        var result = srcIp.contentHashCode()
        result = 31 * result + dstIp.contentHashCode()
        result = 31 * result + srcPort
        result = 31 * result + dstPort
        result = 31 * result + dnsQuery.contentHashCode()
        result = 31 * result + (queryDomain?.hashCode() ?: 0)
        result = 31 * result + transactionId
        return result
    }
}

/**
 * Pure Kotlin IPv4 + UDP + DNS wire codec used by PrivacyVpnService.
 * Only UDP port 53 DNS packets enter the TUN interface, so download TCP traffic stays at
 * 100% native kernel speed with zero userspace bottleneck.
 */
object DnsPacketCodec {

    private const val IPV4_VERSION = 4
    private const val PROTO_UDP = 17
    private const val UDP_HEADER_LEN = 8
    private const val DNS_HEADER_LEN = 12
    private const val DNS_PORT = 53

    fun parseIpv4UdpDns(packet: ByteArray, length: Int = packet.size): ParsedDnsPacket? {
        if (length < 20 + UDP_HEADER_LEN + DNS_HEADER_LEN) return null
        val versionAndIhl = packet[0].toInt() and 0xFF
        val version = versionAndIhl ushr 4
        if (version != IPV4_VERSION) return null

        val ipHeaderLen = (versionAndIhl and 0x0F) * 4
        if (ipHeaderLen < 20 || length < ipHeaderLen + UDP_HEADER_LEN + DNS_HEADER_LEN) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != PROTO_UDP) return null

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)

        val srcPort = readU16(packet, ipHeaderLen)
        val dstPort = readU16(packet, ipHeaderLen + 2)
        if (dstPort != DNS_PORT) return null

        val udpLength = readU16(packet, ipHeaderLen + 4)
        val dnsOffset = ipHeaderLen + UDP_HEADER_LEN
        val dnsLen = (udpLength - UDP_HEADER_LEN).coerceAtMost(length - dnsOffset)
        if (dnsLen < DNS_HEADER_LEN) return null

        val dnsPayload = packet.copyOfRange(dnsOffset, dnsOffset + dnsLen)
        val txId = readU16(dnsPayload, 0)
        val domain = extractQueryDomain(dnsPayload)

        return ParsedDnsPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = srcPort,
            dstPort = dstPort,
            dnsQuery = dnsPayload,
            queryDomain = domain,
            transactionId = txId
        )
    }

    /**
     * Extracts the first DNS question QNAME (lowercased) from a raw DNS wire message.
     */
    fun extractQueryDomain(dnsMessage: ByteArray): String? {
        if (dnsMessage.size < DNS_HEADER_LEN + 1) return null
        val qdCount = readU16(dnsMessage, 4)
        if (qdCount < 1) return null

        var offset = DNS_HEADER_LEN
        val labels = mutableListOf<String>()
        var safety = 0
        while (offset < dnsMessage.size && safety < 64) {
            val len = dnsMessage[offset].toInt() and 0xFF
            if (len == 0) break
            // Compression pointer is unexpected in first question, bail cleanly
            if ((len and 0xC0) == 0xC0) break
            offset++
            if (offset + len > dnsMessage.size) return null
            val label = String(dnsMessage, offset, len, Charsets.US_ASCII)
            labels.add(label.lowercase(Locale.ROOT))
            offset += len
            safety++
        }
        return labels.takeIf { it.isNotEmpty() }?.joinToString(".")
    }

    /**
     * Builds an RFC 1035 NXDOMAIN (RCODE=3) wire response so ad/tracker DNS queries fail instantly.
     */
    fun buildNxDomainDnsResponse(query: ByteArray): ByteArray {
        if (query.size < DNS_HEADER_LEN) return query
        val qEnd = findQuestionEnd(query)
        val response = ByteArray(qEnd)
        // Copy header + question section verbatim
        System.arraycopy(query, 0, response, 0, qEnd)
        // Flags: QR=1, Opcode=0, AA=0, TC=0, RD=copy, RA=1, Z=0, RCODE=3 (NXDOMAIN)
        val origRd = query[2].toInt() and 0x01
        response[2] = (0x80 or origRd).toByte()
        response[3] = 0x83.toByte()
        // Zero ANCOUNT, NSCOUNT, ARCOUNT
        for (i in 6 until 12) response[i] = 0
        return response
    }

    /**
     * Wraps a raw DNS wire response back into a valid IPv4 + UDP packet ready to write to TUN fd.
     */
    fun buildIpv4UdpResponse(request: ParsedDnsPacket, dnsResponse: ByteArray): ByteArray {
        val ipHeaderLen = 20
        val udpLen = UDP_HEADER_LEN + dnsResponse.size
        val totalLen = ipHeaderLen + udpLen

        val out = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(out)

        // IPv4 Header
        out[0] = 0x45.toByte() // Version 4, IHL 5 (20 bytes)
        out[1] = 0x00 // DSCP/ECN
        buf.putShort(2, totalLen.toShort())
        buf.putShort(4, (request.transactionId and 0xFFFF).toShort())
        buf.putShort(6, 0x4000.toShort()) // Don't Fragment
        out[8] = 64.toByte() // TTL
        out[9] = PROTO_UDP.toByte()
        buf.putShort(10, 0) // Checksum placeholder
        // Swap src <-> dst IP
        System.arraycopy(request.dstIp, 0, out, 12, 4)
        System.arraycopy(request.srcIp, 0, out, 16, 4)

        val ipChecksum = computeIpv4HeaderChecksum(out, ipHeaderLen)
        buf.putShort(10, ipChecksum.toShort())

        // UDP Header (swap src <-> dst port; checksum 0 is legal in IPv4 UDP)
        buf.putShort(ipHeaderLen, request.dstPort.toShort())
        buf.putShort(ipHeaderLen + 2, request.srcPort.toShort())
        buf.putShort(ipHeaderLen + 4, udpLen.toShort())
        buf.putShort(ipHeaderLen + 6, 0)

        System.arraycopy(dnsResponse, 0, out, ipHeaderLen + UDP_HEADER_LEN, dnsResponse.size)
        return out
    }

    fun computeIpv4HeaderChecksum(header: ByteArray, length: Int = 20): Int {
        var sum = 0
        var i = 0
        while (i < length) {
            if (i == 10) {
                i += 2
                continue
            }
            sum += readU16(header, i)
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun findQuestionEnd(query: ByteArray): Int {
        var offset = DNS_HEADER_LEN
        while (offset < query.size) {
            val len = query[offset].toInt() and 0xFF
            if (len == 0) {
                return (offset + 5).coerceAtMost(query.size) // null byte + QTYPE(2) + QCLASS(2)
            }
            offset += len + 1
        }
        return query.size
    }

    private fun readU16(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }
}
