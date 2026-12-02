package com.example.vpn.dns

import java.net.InetAddress

data class ParsedDnsPacket(
    val sourceIp: ByteArray,
    val destIp: ByteArray,
    val sourcePort: Int,
    val destPort: Int,
    val dnsPayload: ByteArray,
    val transactionId: Int,
    val domainName: String,
    val qtype: Int,
    val qclass: Int,
    val questionEndOffset: Int
) {
    val qtypeLabel: String
        get() = when (qtype) {
            1 -> "A"
            28 -> "AAAA"
            5 -> "CNAME"
            12 -> "PTR"
            15 -> "MX"
            16 -> "TXT"
            33 -> "SRV"
            65 -> "HTTPS"
            else -> "TYPE$qtype"
        }

    fun sourceInetAddress(): InetAddress = InetAddress.getByAddress(sourceIp)
    fun destInetAddress(): InetAddress = InetAddress.getByAddress(destIp)
}

/**
 * Pure Kotlin IPv4/UDP/DNS packet parser and builder with strict bounds checking.
 */
object DnsPacketCodec {

    private const val IP_PROTO_UDP = 17
    private const val DNS_PORT = 53
    private const val DNS_HEADER_SIZE = 12

    fun parseIpv4UdpDns(packet: ByteArray, length: Int): ParsedDnsPacket? {
        if (length < 28 || length > packet.size) return null

        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null

        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != IP_PROTO_UDP) return null

        val totalIpLength = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        val effectiveLength = minOf(length, totalIpLength)
        if (effectiveLength < ihl + 8) return null

        val sourceIp = packet.copyOfRange(12, 16)
        val destIp = packet.copyOfRange(16, 20)

        val udpStart = ihl
        val sourcePort = ((packet[udpStart].toInt() and 0xFF) shl 8) or (packet[udpStart + 1].toInt() and 0xFF)
        val destPort = ((packet[udpStart + 2].toInt() and 0xFF) shl 8) or (packet[udpStart + 3].toInt() and 0xFF)
        if (destPort != DNS_PORT) return null

        val udpLength = ((packet[udpStart + 4].toInt() and 0xFF) shl 8) or (packet[udpStart + 5].toInt() and 0xFF)
        val dnsStart = udpStart + 8
        val dnsEnd = minOf(effectiveLength, udpStart + udpLength)
        if (dnsEnd - dnsStart < DNS_HEADER_SIZE) return null

        val dnsPayload = packet.copyOfRange(dnsStart, dnsEnd)
        return parseDnsQuery(sourceIp, destIp, sourcePort, destPort, dnsPayload)
    }

    fun parseDnsQuery(
        sourceIp: ByteArray,
        destIp: ByteArray,
        sourcePort: Int,
        destPort: Int,
        dnsPayload: ByteArray
    ): ParsedDnsPacket? {
        if (dnsPayload.size < DNS_HEADER_SIZE) return null

        val flags = ((dnsPayload[2].toInt() and 0xFF) shl 8) or (dnsPayload[3].toInt() and 0xFF)
        val isResponse = (flags and 0x8000) != 0
        if (isResponse) return null

        val qdCount = ((dnsPayload[4].toInt() and 0xFF) shl 8) or (dnsPayload[5].toInt() and 0xFF)
        if (qdCount < 1) return null

        val transactionId = ((dnsPayload[0].toInt() and 0xFF) shl 8) or (dnsPayload[1].toInt() and 0xFF)
        val nameResult = readQName(dnsPayload, DNS_HEADER_SIZE) ?: return null
        val qtypeOffset = nameResult.nextOffset
        if (qtypeOffset + 4 > dnsPayload.size) return null

        val qtype = ((dnsPayload[qtypeOffset].toInt() and 0xFF) shl 8) or (dnsPayload[qtypeOffset + 1].toInt() and 0xFF)
        val qclass = ((dnsPayload[qtypeOffset + 2].toInt() and 0xFF) shl 8) or (dnsPayload[qtypeOffset + 3].toInt() and 0xFF)

        return ParsedDnsPacket(
            sourceIp = sourceIp,
            destIp = destIp,
            sourcePort = sourcePort,
            destPort = destPort,
            dnsPayload = dnsPayload,
            transactionId = transactionId,
            domainName = nameResult.name,
            qtype = qtype,
            qclass = qclass,
            questionEndOffset = qtypeOffset + 4
        )
    }

    fun buildBlockedDnsPayload(parsed: ParsedDnsPacket): ByteArray {
        val query = parsed.dnsPayload
        val questionLen = parsed.questionEndOffset - DNS_HEADER_SIZE
        val isAorAAAA = parsed.qtype == 1 || parsed.qtype == 28

        val answerLen = when (parsed.qtype) {
            1 -> 16 // Name ptr (2) + Type (2) + Class (2) + TTL (4) + RDLen (2) + IPv4 (4)
            28 -> 28 // Name ptr (2) + Type (2) + Class (2) + TTL (4) + RDLen (2) + IPv6 (16)
            else -> 0
        }

        val response = ByteArray(DNS_HEADER_SIZE + questionLen + answerLen)
        // Copy Transaction ID
        response[0] = query[0]
        response[1] = query[1]

        // Flags: QR=1, Opcode=query(0), AA=0, TC=0, RD=copied, RA=1, Z=0, RCODE=0 (for A/AAAA) or 3 (NXDOMAIN)
        val rdBit = query[2].toInt() and 0x01
        response[2] = (0x80 or rdBit).toByte()
        response[3] = (if (isAorAAAA) 0x80 else 0x83).toByte()

        // QDCOUNT = 1
        response[4] = 0
        response[5] = 1
        // ANCOUNT = 1 for A/AAAA, else 0
        response[6] = 0
        response[7] = (if (isAorAAAA) 1 else 0).toByte()
        // NSCOUNT = 0, ARCOUNT = 0 (already 0)

        // Copy Question section verbatim
        System.arraycopy(query, DNS_HEADER_SIZE, response, DNS_HEADER_SIZE, questionLen)

        if (isAorAAAA) {
            var pos = DNS_HEADER_SIZE + questionLen
            // Compressed pointer to QNAME at offset 12 (0xC00C)
            response[pos++] = 0xC0.toByte()
            response[pos++] = 0x0C.toByte()
            // TYPE
            response[pos++] = ((parsed.qtype ushr 8) and 0xFF).toByte()
            response[pos++] = (parsed.qtype and 0xFF).toByte()
            // CLASS
            response[pos++] = ((parsed.qclass ushr 8) and 0xFF).toByte()
            response[pos++] = (parsed.qclass and 0xFF).toByte()
            // TTL = 60 seconds
            response[pos++] = 0
            response[pos++] = 0
            response[pos++] = 0
            response[pos++] = 60
            // RDLENGTH & RDATA (0.0.0.0 or :: — remaining bytes are already 0)
            val rdLength = if (parsed.qtype == 1) 4 else 16
            response[pos++] = 0
            response[pos] = rdLength.toByte()
        }

        return response
    }

    fun wrapIpv4UdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        udpPayload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val udpHeaderLen = 8
        val udpLength = udpHeaderLen + udpPayload.size
        val totalLength = ipHeaderLen + udpLength

        val packet = ByteArray(totalLength)

        // IPv4 Header
        packet[0] = 0x45.toByte() // Version 4, IHL 5 (20 bytes)
        packet[1] = 0x00 // DSCP/ECN
        packet[2] = ((totalLength ushr 8) and 0xFF).toByte()
        packet[3] = (totalLength and 0xFF).toByte()
        packet[4] = 0x00 // Identification
        packet[5] = 0x01
        packet[6] = 0x40.toByte() // Don't fragment
        packet[7] = 0x00
        packet[8] = 64.toByte() // TTL
        packet[9] = IP_PROTO_UDP.toByte()
        // Header Checksum [10..11] filled below
        System.arraycopy(srcIp, 0, packet, 12, 4)
        System.arraycopy(dstIp, 0, packet, 16, 4)

        val ipChecksum = computeIpChecksum(packet, ipHeaderLen)
        packet[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        packet[11] = (ipChecksum and 0xFF).toByte()

        // UDP Header
        val udpOffset = ipHeaderLen
        packet[udpOffset] = ((srcPort ushr 8) and 0xFF).toByte()
        packet[udpOffset + 1] = (srcPort and 0xFF).toByte()
        packet[udpOffset + 2] = ((dstPort ushr 8) and 0xFF).toByte()
        packet[udpOffset + 3] = (dstPort and 0xFF).toByte()
        packet[udpOffset + 4] = ((udpLength ushr 8) and 0xFF).toByte()
        packet[udpOffset + 5] = (udpLength and 0xFF).toByte()
        // UDP Payload
        System.arraycopy(udpPayload, 0, packet, udpOffset + udpHeaderLen, udpPayload.size)

        val udpChecksum = computeUdpChecksum(srcIp, dstIp, packet, udpOffset, udpLength)
        packet[udpOffset + 6] = ((udpChecksum ushr 8) and 0xFF).toByte()
        packet[udpOffset + 7] = (udpChecksum and 0xFF).toByte()

        return packet
    }

    private data class QNameResult(val name: String, val nextOffset: Int)

    private fun readQName(data: ByteArray, startOffset: Int): QNameResult? {
        val sb = StringBuilder(64)
        var offset = startOffset
        var jumped = false
        var nextOffsetAfterName = -1
        var jumpCount = 0

        while (offset < data.size) {
            val len = data[offset].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) nextOffsetAfterName = offset + 1
                break
            }
            // Check pointer (top two bits = 11)
            if ((len and 0xC0) == 0xC0) {
                if (offset + 1 >= data.size) return null
                if (!jumped) {
                    nextOffsetAfterName = offset + 2
                }
                val pointer = ((len and 0x3F) shl 8) or (data[offset + 1].toInt() and 0xFF)
                if (pointer >= data.size || ++jumpCount > 8) return null
                offset = pointer
                jumped = true
            } else {
                offset++
                if (offset + len > data.size) return null
                if (sb.isNotEmpty()) sb.append('.')
                for (i in 0 until len) {
                    sb.append((data[offset + i].toInt() and 0xFF).toChar())
                }
                offset += len
            }
        }

        if (nextOffsetAfterName == -1 || sb.isEmpty()) return null
        return QNameResult(sb.toString().lowercase(), nextOffsetAfterName)
    }

    private fun computeIpChecksum(header: ByteArray, length: Int): Int {
        var sum = 0L
        var i = 0
        while (i < length) {
            if (i == 10) {
                i += 2
                continue
            }
            val word = ((header[i].toInt() and 0xFF) shl 8) or (header[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun computeUdpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        packet: ByteArray,
        udpOffset: Int,
        udpLength: Int
    ): Int {
        var sum = 0L
        // Pseudo-header: srcIp + dstIp + zero + proto(17) + udpLength
        sum += ((srcIp[0].toInt() and 0xFF) shl 8) or (srcIp[1].toInt() and 0xFF)
        sum += ((srcIp[2].toInt() and 0xFF) shl 8) or (srcIp[3].toInt() and 0xFF)
        sum += ((dstIp[0].toInt() and 0xFF) shl 8) or (dstIp[1].toInt() and 0xFF)
        sum += ((dstIp[2].toInt() and 0xFF) shl 8) or (dstIp[3].toInt() and 0xFF)
        sum += IP_PROTO_UDP.toLong()
        sum += udpLength.toLong()

        var i = 0
        while (i + 1 < udpLength) {
            if (i == 6) {
                i += 2
                continue
            }
            val hi = packet[udpOffset + i].toInt() and 0xFF
            val lo = packet[udpOffset + i + 1].toInt() and 0xFF
            sum += (hi shl 8) or lo
            i += 2
        }
        if (i < udpLength) {
            sum += (packet[udpOffset + i].toInt() and 0xFF) shl 8
        }

        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        val result = (sum.inv() and 0xFFFF).toInt()
        return if (result == 0) 0xFFFF else result
    }
}
