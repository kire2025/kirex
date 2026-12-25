package com.kirex.netwatch.packet

import java.net.InetAddress

data class IpV4Packet(
    val version: Int,
    val headerLength: Int,
    val protocol: Int,
    val totalLength: Int,
    val sourceIpBytes: ByteArray,
    val destIpBytes: ByteArray,
    val sourceIp: String,
    val destIp: String,
    val payloadOffset: Int,
    val payloadLength: Int
) {
    companion object {
        const val PROTOCOL_TCP = 6
        const val PROTOCOL_UDP = 17
        private const val MIN_HEADER_SIZE = 20

        fun parse(buffer: ByteArray, length: Int): IpV4Packet? {
            if (length < MIN_HEADER_SIZE) return null

            val versionAndIhl = buffer[0].toInt() and 0xFF
            val version = versionAndIhl ushr 4
            if (version != 4) return null

            val ihl = (versionAndIhl and 0x0F) * 4
            if (ihl < MIN_HEADER_SIZE || ihl > length) return null

            val totalLength = (((buffer[2].toInt() and 0xFF) shl 8) or (buffer[3].toInt() and 0xFF))
                .coerceAtMost(length)
            if (totalLength < ihl) return null

            val protocol = buffer[9].toInt() and 0xFF
            val srcBytes = buffer.copyOfRange(12, 16)
            val dstBytes = buffer.copyOfRange(16, 20)

            return IpV4Packet(
                version = version,
                headerLength = ihl,
                protocol = protocol,
                totalLength = totalLength,
                sourceIpBytes = srcBytes,
                destIpBytes = dstBytes,
                sourceIp = bytesToIp(srcBytes),
                destIp = bytesToIp(dstBytes),
                payloadOffset = ihl,
                payloadLength = totalLength - ihl
            )
        }

        fun bytesToIp(bytes: ByteArray, offset: Int = 0): String {
            return "${bytes[offset].toInt() and 0xFF}." +
                "${bytes[offset + 1].toInt() and 0xFF}." +
                "${bytes[offset + 2].toInt() and 0xFF}." +
                "${bytes[offset + 3].toInt() and 0xFF}"
        }

        fun ipToBytes(ip: String): ByteArray = InetAddress.getByName(ip).address

        fun computeChecksum(data: ByteArray, offset: Int, length: Int): Int {
            var sum = 0L
            var i = offset
            val end = offset + length
            while (i + 1 < end) {
                val word = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
                sum += word
                i += 2
            }
            if (i < end) {
                sum += (data[i].toInt() and 0xFF) shl 8
            }
            while ((sum ushr 16) != 0L) {
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            return (sum.inv() and 0xFFFF).toInt()
        }

        fun computeTransportChecksum(
            srcIp: ByteArray,
            dstIp: ByteArray,
            protocol: Int,
            transportData: ByteArray,
            transportOffset: Int,
            transportLength: Int
        ): Int {
            var sum = 0L

            // Pseudo-header: src IP (4 bytes) + dst IP (4 bytes)
            sum += ((srcIp[0].toInt() and 0xFF) shl 8) or (srcIp[1].toInt() and 0xFF)
            sum += ((srcIp[2].toInt() and 0xFF) shl 8) or (srcIp[3].toInt() and 0xFF)
            sum += ((dstIp[0].toInt() and 0xFF) shl 8) or (dstIp[1].toInt() and 0xFF)
            sum += ((dstIp[2].toInt() and 0xFF) shl 8) or (dstIp[3].toInt() and 0xFF)
            sum += protocol and 0xFF
            sum += transportLength and 0xFFFF

            var i = transportOffset
            val end = transportOffset + transportLength
            while (i + 1 < end) {
                sum += ((transportData[i].toInt() and 0xFF) shl 8) or
                    (transportData[i + 1].toInt() and 0xFF)
                i += 2
            }
            if (i < end) {
                sum += (transportData[i].toInt() and 0xFF) shl 8
            }

            while ((sum ushr 16) != 0L) {
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            return (sum.inv() and 0xFFFF).toInt()
        }

        fun buildUdpPacket(
            srcIp: ByteArray,
            srcPort: Int,
            dstIp: ByteArray,
            dstPort: Int,
            payload: ByteArray,
            payloadLength: Int = payload.size
        ): ByteArray {
            val ipHeaderLen = 20
            val udpLen = 8 + payloadLength
            val totalLen = ipHeaderLen + udpLen
            val packet = ByteArray(totalLen)

            writeIpv4Header(packet, totalLen, PROTOCOL_UDP, srcIp, dstIp)

            // UDP header
            packet[20] = (srcPort ushr 8).toByte()
            packet[21] = (srcPort and 0xFF).toByte()
            packet[22] = (dstPort ushr 8).toByte()
            packet[23] = (dstPort and 0xFF).toByte()
            packet[24] = (udpLen ushr 8).toByte()
            packet[25] = (udpLen and 0xFF).toByte()
            packet[26] = 0
            packet[27] = 0

            System.arraycopy(payload, 0, packet, 28, payloadLength)

            val udpChecksum = computeTransportChecksum(
                srcIp = srcIp,
                dstIp = dstIp,
                protocol = PROTOCOL_UDP,
                transportData = packet,
                transportOffset = 20,
                transportLength = udpLen
            )
            val finalChecksum = if (udpChecksum == 0) 0xFFFF else udpChecksum
            packet[26] = (finalChecksum ushr 8).toByte()
            packet[27] = (finalChecksum and 0xFF).toByte()

            return packet
        }

        fun buildTcpPacket(
            srcIp: ByteArray,
            srcPort: Int,
            dstIp: ByteArray,
            dstPort: Int,
            seqNum: Long,
            ackNum: Long,
            flags: Int,
            windowSize: Int = 65535,
            payload: ByteArray? = null,
            payloadOffset: Int = 0,
            payloadLength: Int = payload?.size ?: 0
        ): ByteArray {
            val ipHeaderLen = 20
            val tcpHeaderLen = 20
            val tcpTotalLen = tcpHeaderLen + payloadLength
            val totalLen = ipHeaderLen + tcpTotalLen
            val packet = ByteArray(totalLen)

            writeIpv4Header(packet, totalLen, PROTOCOL_TCP, srcIp, dstIp)

            // TCP header (20 bytes)
            packet[20] = (srcPort ushr 8).toByte()
            packet[21] = (srcPort and 0xFF).toByte()
            packet[22] = (dstPort ushr 8).toByte()
            packet[23] = (dstPort and 0xFF).toByte()

            packet[24] = ((seqNum ushr 24) and 0xFF).toByte()
            packet[25] = ((seqNum ushr 16) and 0xFF).toByte()
            packet[26] = ((seqNum ushr 8) and 0xFF).toByte()
            packet[27] = (seqNum and 0xFF).toByte()

            packet[28] = ((ackNum ushr 24) and 0xFF).toByte()
            packet[29] = ((ackNum ushr 16) and 0xFF).toByte()
            packet[30] = ((ackNum ushr 8) and 0xFF).toByte()
            packet[31] = (ackNum and 0xFF).toByte()

            // Data offset = 5 (20 bytes) << 4
            packet[32] = 0x50.toByte()
            packet[33] = (flags and 0x3F).toByte()
            packet[34] = ((windowSize ushr 8) and 0xFF).toByte()
            packet[35] = (windowSize and 0xFF).toByte()
            packet[36] = 0 // checksum high
            packet[37] = 0 // checksum low
            packet[38] = 0 // urgent pointer
            packet[39] = 0

            if (payload != null && payloadLength > 0) {
                System.arraycopy(payload, payloadOffset, packet, 40, payloadLength)
            }

            val tcpChecksum = computeTransportChecksum(
                srcIp = srcIp,
                dstIp = dstIp,
                protocol = PROTOCOL_TCP,
                transportData = packet,
                transportOffset = 20,
                transportLength = tcpTotalLen
            )
            packet[36] = (tcpChecksum ushr 8).toByte()
            packet[37] = (tcpChecksum and 0xFF).toByte()

            return packet
        }

        private fun writeIpv4Header(
            packet: ByteArray,
            totalLen: Int,
            protocol: Int,
            srcIp: ByteArray,
            dstIp: ByteArray
        ) {
            packet[0] = 0x45.toByte() // IPv4, IHL=5 (20 bytes)
            packet[1] = 0x00 // DSCP/ECN
            packet[2] = (totalLen ushr 8).toByte()
            packet[3] = (totalLen and 0xFF).toByte()
            packet[4] = 0x00 // Identification
            packet[5] = 0x00
            packet[6] = 0x40.toByte() // Don't Fragment
            packet[7] = 0x00
            packet[8] = 64.toByte() // TTL
            packet[9] = protocol.toByte()
            packet[10] = 0x00 // Checksum placeholder
            packet[11] = 0x00
            System.arraycopy(srcIp, 0, packet, 12, 4)
            System.arraycopy(dstIp, 0, packet, 16, 4)

            val ipChecksum = computeChecksum(packet, 0, 20)
            packet[10] = (ipChecksum ushr 8).toByte()
            packet[11] = (ipChecksum and 0xFF).toByte()
        }
    }
}
