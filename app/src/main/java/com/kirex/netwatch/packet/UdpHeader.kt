package com.kirex.netwatch.packet

data class UdpHeader(
    val sourcePort: Int,
    val destPort: Int,
    val udpLength: Int,
    val payloadOffset: Int,
    val payloadLength: Int
) {
    companion object {
        private const val UDP_HEADER_SIZE = 8

        fun parse(buffer: ByteArray, offset: Int, length: Int): UdpHeader? {
            if (length < UDP_HEADER_SIZE || offset + length > buffer.size) return null

            val srcPort = ((buffer[offset].toInt() and 0xFF) shl 8) or (buffer[offset + 1].toInt() and 0xFF)
            val dstPort = ((buffer[offset + 2].toInt() and 0xFF) shl 8) or (buffer[offset + 3].toInt() and 0xFF)
            val udpLength = (((buffer[offset + 4].toInt() and 0xFF) shl 8) or
                (buffer[offset + 5].toInt() and 0xFF)).coerceAtMost(length)

            if (udpLength < UDP_HEADER_SIZE) return null

            return UdpHeader(
                sourcePort = srcPort,
                destPort = dstPort,
                udpLength = udpLength,
                payloadOffset = offset + UDP_HEADER_SIZE,
                payloadLength = udpLength - UDP_HEADER_SIZE
            )
        }
    }
}
