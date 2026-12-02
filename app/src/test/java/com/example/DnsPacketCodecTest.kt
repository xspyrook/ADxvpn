package com.example

import com.example.vpn.dns.DnsPacketCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class DnsPacketCodecTest {

    @Test
    fun `parses ipv4 udp dns query and builds blocked sinkhole packet`() {
        val dnsQuery = buildSampleDnsQuery("ads.doubleclick.net", qtype = 1)
        val packet = DnsPacketCodec.wrapIpv4UdpPacket(
            srcIp = byteArrayOf(10, 111, 222.toByte(), 1),
            dstIp = byteArrayOf(10, 111, 222.toByte(), 2),
            srcPort = 54321,
            dstPort = 53,
            udpPayload = dnsQuery
        )

        val parsed = DnsPacketCodec.parseIpv4UdpDns(packet, packet.size)
        assertNotNull(parsed)
        assertEquals("ads.doubleclick.net", parsed!!.domainName)
        assertEquals(1, parsed.qtype)
        assertEquals(54321, parsed.sourcePort)

        val blockedDns = DnsPacketCodec.buildBlockedDnsPayload(parsed)
        // QR bit must be 1, RCODE must be 0, ANCOUNT must be 1
        assertEquals(0x80, blockedDns[2].toInt() and 0x80)
        assertEquals(0, blockedDns[3].toInt() and 0x0F)
        assertEquals(1, blockedDns[7].toInt() and 0xFF)
        // Last 4 bytes should be 0.0.0.0 sinkhole
        assertEquals(0, blockedDns[blockedDns.size - 1].toInt())
        assertEquals(0, blockedDns[blockedDns.size - 4].toInt())
    }

    private fun buildSampleDnsQuery(domain: String, qtype: Int): ByteArray {
        val labels = domain.split('.')
        val qnameLen = labels.sumOf { 1 + it.length } + 1
        val out = ByteArray(12 + qnameLen + 4)
        out[0] = 0x12
        out[1] = 0x34
        out[2] = 0x01 // RD=1
        out[5] = 0x01 // QDCOUNT=1

        var pos = 12
        for (label in labels) {
            out[pos++] = label.length.toByte()
            for (ch in label) {
                out[pos++] = ch.code.toByte()
            }
        }
        out[pos++] = 0x00
        out[pos++] = ((qtype ushr 8) and 0xFF).toByte()
        out[pos++] = (qtype and 0xFF).toByte()
        out[pos++] = 0x00
        out[pos] = 0x01
        return out
    }
}
