package com.kirex.netwatch.packet

object TlsSniParser {
    private const val TLS_HANDSHAKE_CONTENT_TYPE = 0x16
    private const val TLS_CLIENT_HELLO = 0x01
    private const val EXT_SERVER_NAME = 0x0000
    private const val SNI_HOST_NAME_TYPE = 0x00

    /**
     * Extracts the Server Name Indication (SNI) hostname from a full TLS record (TCP).
     */
    fun extractSni(payload: ByteArray, offset: Int, length: Int): String? {
        val end = offset + length
        if (length < 43 || end > payload.size) return null

        // TLS record header (5 bytes): ContentType(1) + Version(2) + Length(2)
        if ((payload[offset].toInt() and 0xFF) != TLS_HANDSHAKE_CONTENT_TYPE) return null

        return extractSniFromHandshake(payload, offset + 5, length - 5)
    }

    /**
     * Extracts SNI directly from a TLS Handshake ClientHello message (used by both TLS and QUIC CRYPTO frames).
     */
    fun extractSniFromHandshake(payload: ByteArray, offset: Int, length: Int): String? {
        val end = offset + length
        if (length < 38 || end > payload.size) return null

        var pos = offset
        // Handshake header (4 bytes): Type(1) + Length(3)
        if ((payload[pos].toInt() and 0xFF) != TLS_CLIENT_HELLO) return null
        pos += 4

        // ClientVersion (2) + Random (32)
        pos += 34
        if (pos + 1 > end) return null

        // Session ID
        val sessionIdLen = payload[pos].toInt() and 0xFF
        pos += 1 + sessionIdLen
        if (pos + 2 > end) return null

        // Cipher Suites
        val cipherSuitesLen = readU16(payload, pos)
        pos += 2 + cipherSuitesLen
        if (pos + 1 > end) return null

        // Compression Methods
        val compressionMethodsLen = payload[pos].toInt() and 0xFF
        pos += 1 + compressionMethodsLen
        if (pos + 2 > end) return null

        // Extensions total length
        val extensionsLen = readU16(payload, pos)
        pos += 2
        val extensionsEnd = (pos + extensionsLen).coerceAtMost(end)

        while (pos + 4 <= extensionsEnd) {
            val extType = readU16(payload, pos)
            val extLen = readU16(payload, pos + 2)
            pos += 4
            if (pos + extLen > extensionsEnd) return null

            if (extType == EXT_SERVER_NAME) {
                var sniPos = pos
                if (sniPos + 2 > pos + extLen) return null
                val listLen = readU16(payload, sniPos)
                sniPos += 2
                val listEnd = (sniPos + listLen).coerceAtMost(pos + extLen)

                while (sniPos + 3 <= listEnd) {
                    val nameType = payload[sniPos].toInt() and 0xFF
                    val nameLen = readU16(payload, sniPos + 1)
                    sniPos += 3
                    if (sniPos + nameLen > listEnd) return null
                    if (nameType == SNI_HOST_NAME_TYPE && nameLen > 0) {
                        return String(payload, sniPos, nameLen, Charsets.US_ASCII).lowercase()
                    }
                    sniPos += nameLen
                }
                return null
            }

            pos += extLen
        }

        return null
    }

    private fun readU16(buf: ByteArray, pos: Int): Int {
        return ((buf[pos].toInt() and 0xFF) shl 8) or (buf[pos + 1].toInt() and 0xFF)
    }
}
