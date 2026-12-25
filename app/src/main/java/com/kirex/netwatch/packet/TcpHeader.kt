package com.kirex.netwatch.packet

data class TcpHeader(
    val sourcePort: Int,
    val destPort: Int,
    val seqNum: Long,
    val ackNum: Long,
    val headerLength: Int,
    val flags: Int,
    val windowSize: Int,
    val payloadOffset: Int,
    val payloadLength: Int
) {
    val isFin: Boolean get() = (flags and FLAG_FIN) != 0
    val isSyn: Boolean get() = (flags and FLAG_SYN) != 0
    val isRst: Boolean get() = (flags and FLAG_RST) != 0
    val isPsh: Boolean get() = (flags and FLAG_PSH) != 0
    val isAck: Boolean get() = (flags and FLAG_ACK) != 0

    companion object {
        const val FLAG_FIN = 0x01
        const val FLAG_SYN = 0x02
        const val FLAG_RST = 0x04
        const val FLAG_PSH = 0x08
        const val FLAG_ACK = 0x10
        private const val MIN_TCP_HEADER_SIZE = 20

        fun parse(buffer: ByteArray, offset: Int, length: Int): TcpHeader? {
            if (length < MIN_TCP_HEADER_SIZE || offset + length > buffer.size) return null

            val srcPort = ((buffer[offset].toInt() and 0xFF) shl 8) or (buffer[offset + 1].toInt() and 0xFF)
            val dstPort = ((buffer[offset + 2].toInt() and 0xFF) shl 8) or (buffer[offset + 3].toInt() and 0xFF)

            val seqNum = readUnsignedInt(buffer, offset + 4)
            val ackNum = readUnsignedInt(buffer, offset + 8)

            val dataOffsetWords = (buffer[offset + 12].toInt() and 0xF0) ushr 4
            val headerLen = dataOffsetWords * 4
            if (headerLen < MIN_TCP_HEADER_SIZE || headerLen > length) return null

            val flags = buffer[offset + 13].toInt() and 0x3F
            val windowSize = ((buffer[offset + 14].toInt() and 0xFF) shl 8) or
                (buffer[offset + 15].toInt() and 0xFF)

            return TcpHeader(
                sourcePort = srcPort,
                destPort = dstPort,
                seqNum = seqNum,
                ackNum = ackNum,
                headerLength = headerLen,
                flags = flags,
                windowSize = windowSize,
                payloadOffset = offset + headerLen,
                payloadLength = length - headerLen
            )
        }

        private fun readUnsignedInt(buf: ByteArray, offset: Int): Long {
            return ((buf[offset].toLong() and 0xFF) shl 24) or
                ((buf[offset + 1].toLong() and 0xFF) shl 16) or
                ((buf[offset + 2].toLong() and 0xFF) shl 8) or
                (buf[offset + 3].toLong() and 0xFF)
        }
    }
}
