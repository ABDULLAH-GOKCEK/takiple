package com.yazili.cocuktakip.service

import java.nio.ByteBuffer

data class ParsedDnsPacket(
    val ipHeaderLength: Int,
    val udpPayloadOffset: Int,
    val srcIp: ByteArray,
    val dstIp: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val dnsPayload: ByteArray,
    val domainName: String,
    val isIpv6: Boolean = false
)

/**
 * IPv4 / UDP / DNS paket ayrıştırıcı ve engellenen alan adları için yerel yanıt oluşturucu.
 */
object DnsPacketHelper {

    fun parseIpv4UdpDns(packet: ByteArray, length: Int): ParsedDnsPacket? {
        if (length < 28) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null

        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return null // Sadece UDP

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)
        val srcPort = ((packet[ihl].toInt() and 0xFF) shl 8) or (packet[ihl + 1].toInt() and 0xFF)
        val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
        if (dstPort != 53) return null

        val dnsOffset = ihl + 8
        if (length <= dnsOffset + 12) return null
        val dnsPayload = packet.copyOfRange(dnsOffset, length)
        val domain = extractQName(dnsPayload) ?: return null

        return ParsedDnsPacket(
            ipHeaderLength = ihl,
            udpPayloadOffset = dnsOffset,
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = srcPort,
            dstPort = dstPort,
            dnsPayload = dnsPayload,
            domainName = domain
        )
    }

    fun parseIpv6UdpDns(packet: ByteArray, length: Int): ParsedDnsPacket? {
        if (length < 48) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 6) return null
        val payloadLen = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        if (packet[6].toInt() and 0xFF != 17) return null
        val srcIp = packet.copyOfRange(8, 24)
        val dstIp = packet.copyOfRange(24, 40)
        val srcPort = ((packet[40].toInt() and 0xFF) shl 8) or (packet[41].toInt() and 0xFF)
        val dstPort = ((packet[42].toInt() and 0xFF) shl 8) or (packet[43].toInt() and 0xFF)
        if (dstPort != 53) return null
        val dnsOffset = 48
        val end = minOf(length, 40 + payloadLen)
        if (end <= dnsOffset + 12) return null
        val dnsPayload = packet.copyOfRange(dnsOffset, end)
        val domain = extractQName(dnsPayload) ?: return null
        return ParsedDnsPacket(40, dnsOffset, srcIp, dstIp, srcPort, dstPort, dnsPayload, domain, isIpv6 = true)
    }

    fun extractQName(dns: ByteArray): String? {
        if (dns.size < 13) return null
        var idx = 12
        val parts = mutableListOf<String>()
        while (idx < dns.size) {
            val len = dns[idx].toInt() and 0xFF
            if (len == 0) break
            if (len > 63 || idx + 1 + len > dns.size) return null
            parts.add(String(dns, idx + 1, len, Charsets.US_ASCII))
            idx += 1 + len
        }
        return if (parts.isEmpty()) null else parts.joinToString(".")
    }

    fun buildBlockedDnsPayload(queryDns: ByteArray): ByteArray =
        buildErrorDnsPayload(queryDns, 3) // NXDOMAIN

    fun buildServFailDnsPayload(queryDns: ByteArray): ByteArray =
        buildErrorDnsPayload(queryDns, 2) // SERVFAIL

    fun buildErrorDnsPayload(queryDns: ByteArray, rcode: Int): ByteArray {
        val resp = queryDns.copyOf()
        if (resp.size >= 4) {
            resp[2] = ((resp[2].toInt() and 0x01) or 0x81).toByte()
            resp[3] = (0x80 or rcode).toByte()
            // Answer/Authority/Add count yok: üst sunucudan cevap da gelmediyse
            // ANCOUNT vb. alanları sıfırla (SERVFAIL/NXDOMAIN için doğru).
            if (resp.size >= 12) {
                resp[6] = 0; resp[7] = 0; resp[8] = 0; resp[9] = 0; resp[10] = 0; resp[11] = 0
            }
        }
        return resp
    }

    fun parseAnyUdpDns(packet: ByteArray, length: Int): ParsedDnsPacket? {
        if (length < 1) return null
        return when ((packet[0].toInt() ushr 4) and 0x0F) {
            4 -> parseIpv4UdpDns(packet, length)
            6 -> parseIpv6UdpDns(packet, length)
            else -> null
        }
    }

    fun buildUdpResponse(request: ParsedDnsPacket, dnsResponsePayload: ByteArray): ByteArray =
        if (request.isIpv6) buildIpv6UdpResponse(request, dnsResponsePayload)
        else buildIpv4UdpResponse(request, dnsResponsePayload)

    fun buildIpv6UdpResponse(request: ParsedDnsPacket, dnsResponsePayload: ByteArray): ByteArray {
        val udpLen = 8 + dnsResponsePayload.size
        val out = ByteArray(40 + udpLen)
        val buf = ByteBuffer.wrap(out)
        buf.put(0x60.toByte())
        buf.put(0.toByte()); buf.put(0.toByte()); buf.put(0.toByte())
        buf.putShort(udpLen.toShort())
        buf.put(17.toByte()) // UDP
        buf.put(64.toByte())
        buf.put(request.dstIp)
        buf.put(request.srcIp)
        buf.putShort(request.dstPort.toShort())
        buf.putShort(request.srcPort.toShort())
        buf.putShort(udpLen.toShort())
        buf.putShort(0)
        buf.put(dnsResponsePayload)
        // IPv6'da UDP checksum zorunlu: pseudo-header ile hesapla
        var sum = 0L
        fun add16(off: Int) {
            sum += (((out[off].toInt() and 0xFF) shl 8) or (out[off + 1].toInt() and 0xFF)).toLong()
        }
        for (i in 0 until 32 step 2) add16(8 + i)
        sum += udpLen.toLong()
        sum += 17L
        var i = 40
        while (i + 1 < out.size) { add16(i); i += 2 }
        if (i < out.size) sum += ((out[i].toInt() and 0xFF) shl 8).toLong()
        while ((sum ushr 16) != 0L) sum = (sum and 0xFFFFL) + (sum ushr 16)
        var csum = sum.inv().toInt() and 0xFFFF
        if (csum == 0) csum = 0xFFFF
        out[46] = ((csum ushr 8) and 0xFF).toByte()
        out[47] = (csum and 0xFF).toByte()
        return out
    }

    fun buildIpv4UdpResponse(request: ParsedDnsPacket, dnsResponsePayload: ByteArray): ByteArray {
        val ipHeaderLen = 20
        val udpLen = 8 + dnsResponsePayload.size
        val totalLen = ipHeaderLen + udpLen
        val out = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(out)

        // IPv4 Header
        buf.put(0x45.toByte()) // Version 4, IHL 5
        buf.put(0x00.toByte())
        buf.putShort(totalLen.toShort())
        buf.putShort(0) // Identification
        buf.putShort(0x4000.toShort()) // Don't fragment
        buf.put(64.toByte()) // TTL
        buf.put(17.toByte()) // UDP
        buf.putShort(0) // Checksum placeholder
        buf.put(request.dstIp) // Source becomes original destination
        buf.put(request.srcIp) // Destination becomes original source

        // IPv4 Header Checksum
        val ipChecksum = computeChecksum(out, 0, ipHeaderLen)
        out[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        out[11] = (ipChecksum and 0xFF).toByte()

        // UDP Header
        buf.position(ipHeaderLen)
        buf.putShort(request.dstPort.toShort())
        buf.putShort(request.srcPort.toShort())
        buf.putShort(udpLen.toShort())
        buf.putShort(0) // UDP checksum optional in IPv4 (0)
        buf.put(dnsResponsePayload)

        return out
    }

    private fun computeChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        while (i < offset + length) {
            val hi = (data[i].toInt() and 0xFF) shl 8
            val lo = if (i + 1 < offset + length) (data[i + 1].toInt() and 0xFF) else 0
            sum += (hi or lo).toLong()
            if ((sum and 0xFFFF0000L) != 0L) {
                sum = (sum and 0xFFFFL) + (sum ushr 16)
            }
            i += 2
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return sum.inv().toInt() and 0xFFFF
    }
}
