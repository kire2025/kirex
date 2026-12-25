package com.kirex.netwatch.packet

/**
 * Generates an ICMPv6 Destination Unreachable (Code 1: Administratively Prohibited) packet
 * when IPv6 traffic enters the VPN tunnel, triggering instant Happy Eyeballs fallback to IPv4
 * so no app traffic silently bypasses monitoring over IPv6.
 */
object IpV6Fallback {
    private const val IPV6_HEADER_LEN = 40
    private const val NEXT_HEADER_ICMPV6 = 58
    private const val ICMPV6_DEST_UNREACHABLE = 1
    private const val ICMPV6_CODE_ADMIN_PROHIBITED = 1

    fun isIpv6(buffer: ByteArray, length: Int): Boolean {
        if (length < IPV6_HEADER_LEN) return false
        val version = (buffer[0].toInt() and 0xF0) ushr 4
        return version == 6
    }

    fun buildAdminProhibitedReply(originalPacket: ByteArray, originalLength: Int): ByteArray? {
        if (!isIpv6(originalPacket, originalLength)) return null

        // Do not reply to ICMPv6 error packets to avoid loops
        val origNextHeader = originalPacket[6].toInt() and 0xFF
        if (origNextHeader == NEXT_HEADER_ICMPV6) return null

        // RFC 4443: include as much of invoking packet as fits within 1280-byte IPv6 minimum MTU
        val quotedLen = originalLength.coerceAtMost(1280 - IPV6_HEADER_LEN - 8)
        val icmpLen = 8 + quotedLen
        val totalLen = IPV6_HEADER_LEN + icmpLen
        val reply = ByteArray(totalLen)

        // IPv6 header (40 bytes)
        reply[0] = 0x60.toByte() // Version 6
        reply[4] = ((icmpLen ushr 8) and 0xFF).toByte()
        reply[5] = (icmpLen and 0xFF).toByte()
        reply[6] = NEXT_HEADER_ICMPV6.toByte()
        reply[7] = 64.toByte() // Hop limit

        // Swap src <-> dst (bytes 8..23 are src, 24..39 are dst)
        System.arraycopy(originalPacket, 24, reply, 8, 16)
        System.arraycopy(originalPacket, 8, reply, 24, 16)

        // ICMPv6 header: Type(1), Code(1), Checksum(2), Unused(4)
        reply[40] = ICMPV6_DEST_UNREACHABLE.toByte()
        reply[41] = ICMPV6_CODE_ADMIN_PROHIBITED.toByte()
        reply[42] = 0
        reply[43] = 0
        // bytes 44..47 remain 0 (unused)
        System.arraycopy(originalPacket, 0, reply, 48, quotedLen)

        val checksum = computeIcmpV6Checksum(reply, icmpLen)
        reply[42] = ((checksum ushr 8) and 0xFF).toByte()
        reply[43] = (checksum and 0xFF).toByte()

        return reply
    }

    private fun computeIcmpV6Checksum(packet: ByteArray, icmpLen: Int): Int {
        var sum = 0L

        // Pseudo-header: src IPv6 (16B) + dst IPv6 (16B)
        var i = 8
        while (i < 40) {
            sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            i += 2
        }
        // Upper-layer packet length (32-bit) + Next Header (58)
        sum += (icmpLen ushr 16) and 0xFFFF
        sum += icmpLen and 0xFFFF
        sum += NEXT_HEADER_ICMPV6

        // ICMPv6 payload
        var p = 40
        val end = 40 + icmpLen
        while (p + 1 < end) {
            sum += ((packet[p].toInt() and 0xFF) shl 8) or (packet[p + 1].toInt() and 0xFF)
            p += 2
        }
        if (p < end) {
            sum += (packet[p].toInt() and 0xFF) shl 8
        }

        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }
}
