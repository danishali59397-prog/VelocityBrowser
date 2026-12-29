package com.velocity.browser.privacy

import com.velocity.browser.downloader.DohProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class DnsPacketCodecTest {

    private fun buildIpv4UdpDnsPacket(
        domain: String,
        srcIp: ByteArray = byteArrayOf(10, 8, 0, 1),
        dstIp: ByteArray = byteArrayOf(10, 8, 0, 2),
        srcPort: Int = 54321,
        dstPort: Int = 53,
        txId: Int = 0x4B2F,
        protocol: Int = 17,
        recursionDesired: Boolean = true
    ): ByteArray {
        val qname = buildQname(domain)
        val dnsLen = 12 + qname.size + 4
        val udpLen = 8 + dnsLen
        val totalLen = 20 + udpLen

        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet)

        // IPv4 header
        packet[0] = 0x45.toByte()
        buf.putShort(2, totalLen.toShort())
        buf.putShort(4, 0x0001.toShort())
        buf.putShort(6, 0x4000.toShort())
        packet[8] = 64.toByte()
        packet[9] = protocol.toByte()
        System.arraycopy(srcIp, 0, packet, 12, 4)
        System.arraycopy(dstIp, 0, packet, 16, 4)
        buf.putShort(10, DnsPacketCodec.computeIpv4HeaderChecksum(packet, 20).toShort())

        // UDP header
        buf.putShort(20, srcPort.toShort())
        buf.putShort(22, dstPort.toShort())
        buf.putShort(24, udpLen.toShort())
        buf.putShort(26, 0)

        // DNS header + question
        buf.putShort(28, txId.toShort())
        packet[30] = if (recursionDesired) 0x01.toByte() else 0x00.toByte()
        packet[31] = 0x00.toByte()
        buf.putShort(32, 1.toShort()) // QDCOUNT = 1
        System.arraycopy(qname, 0, packet, 40, qname.size)
        val qtypeOffset = 40 + qname.size
        buf.putShort(qtypeOffset, 1.toShort()) // A record
        buf.putShort(qtypeOffset + 2, 1.toShort()) // IN class
        return packet
    }

    private fun buildQname(domain: String): ByteArray {
        val out = mutableListOf<Byte>()
        domain.split(".").forEach { label ->
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.add(bytes.size.toByte())
            bytes.forEach(out::add)
        }
        out.add(0)
        return out.toByteArray()
    }

    private fun verifyIpv4Checksum(packet: ByteArray): Boolean {
        var sum = 0
        for (i in 0 until 20 step 2) {
            sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum and 0xFFFF) == 0xFFFF
    }

    @Test
    fun `parses valid IPv4 UDP DNS query packet and extracts lowercased domain`() {
        val packet = buildIpv4UdpDnsPacket("Ads.DoubleClick.NET")
        val parsed = DnsPacketCodec.parseIpv4UdpDns(packet)

        assertNotNull(parsed)
        parsed!!
        assertEquals("ads.doubleclick.net", parsed.queryDomain)
        assertEquals(0x4B2F, parsed.transactionId)
        assertEquals(54321, parsed.srcPort)
        assertEquals(53, parsed.dstPort)
        assertTrue(parsed.srcIp.contentEquals(byteArrayOf(10, 8, 0, 1)))
        assertTrue(parsed.dstIp.contentEquals(byteArrayOf(10, 8, 0, 2)))
    }

    @Test
    fun `rejects non-UDP, non-port-53, and truncated packets`() {
        assertNull(DnsPacketCodec.parseIpv4UdpDns(ByteArray(12)))
        assertNull(DnsPacketCodec.parseIpv4UdpDns(buildIpv4UdpDnsPacket("example.com", protocol = 6))) // TCP
        assertNull(DnsPacketCodec.parseIpv4UdpDns(buildIpv4UdpDnsPacket("example.com", dstPort = 443)))
    }

    @Test
    fun `builds RFC 1035 NXDOMAIN response preserving txId and RD bit`() {
        val packet = buildIpv4UdpDnsPacket("tracker.example.com", txId = 0xBEEF, recursionDesired = true)
        val parsed = DnsPacketCodec.parseIpv4UdpDns(packet)!!

        val nx = DnsPacketCodec.buildNxDomainDnsResponse(parsed.dnsQuery)
        assertEquals(0xBE, nx[0].toInt() and 0xFF)
        assertEquals(0xEF, nx[1].toInt() and 0xFF)
        assertEquals(0x81, nx[2].toInt() and 0xFF) // QR=1, RD=1
        assertEquals(0x83, nx[3].toInt() and 0xFF) // RA=1, RCODE=3 (NXDOMAIN)
        // QDCOUNT=1, ANCOUNT=NSCOUNT=ARCOUNT=0
        assertEquals(1, ((nx[4].toInt() and 0xFF) shl 8) or (nx[5].toInt() and 0xFF))
        for (i in 6 until 12) assertEquals(0, nx[i].toInt())
        assertEquals("tracker.example.com", DnsPacketCodec.extractQueryDomain(nx))
    }

    @Test
    fun `wraps DNS response in valid IPv4 UDP packet with swapped addresses and valid checksum`() {
        val packet = buildIpv4UdpDnsPacket("example.com", srcPort = 40000, dstPort = 53)
        val parsed = DnsPacketCodec.parseIpv4UdpDns(packet)!!
        val nx = DnsPacketCodec.buildNxDomainDnsResponse(parsed.dnsQuery)

        val response = DnsPacketCodec.buildIpv4UdpResponse(parsed, nx)
        val buf = ByteBuffer.wrap(response)

        assertTrue(verifyIpv4Checksum(response))
        assertEquals(response.size, buf.getShort(2).toInt() and 0xFFFF)
        assertTrue(response.copyOfRange(12, 16).contentEquals(byteArrayOf(10, 8, 0, 2)))
        assertTrue(response.copyOfRange(16, 20).contentEquals(byteArrayOf(10, 8, 0, 1)))
        assertEquals(53, buf.getShort(20).toInt() and 0xFFFF)
        assertEquals(40000, buf.getShort(22).toInt() and 0xFFFF)
        assertEquals(8 + nx.size, buf.getShort(24).toInt() and 0xFFFF)
    }

    @Test
    fun `validates custom proxy configs and maps privacy profiles to DoH providers`() {
        assertFalse(CustomProxyConfig().isValid)
        assertFalse(CustomProxyConfig(host = "127.0.0.1", port = 0).isValid)
        assertFalse(CustomProxyConfig(host = "127.0.0.1", port = 70000).isValid)
        assertTrue(CustomProxyConfig(type = ProxyType.SOCKS5, host = "127.0.0.1", port = 9050).isValid)

        assertEquals(DohProvider.CLOUDFLARE, DohProvider.fromProfile(PrivacyServerProfile.CLOUDFLARE))
        assertEquals(DohProvider.ADGUARD, DohProvider.fromProfile(PrivacyServerProfile.ADGUARD))
        assertEquals(DohProvider.QUAD9, DohProvider.fromProfile(PrivacyServerProfile.QUAD9))
        assertEquals(DohProvider.GOOGLE, DohProvider.fromProfile(PrivacyServerProfile.GOOGLE))
    }
}
