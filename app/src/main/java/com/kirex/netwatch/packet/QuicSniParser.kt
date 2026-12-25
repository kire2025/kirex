package com.kirex.netwatch.packet

import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Extracts the SNI hostname from QUIC v1 (RFC 9001) and QUIC v2 (RFC 9369) Initial packets
 * sent over UDP (typically port 443) by decrypting the Initial packet using its public
 * version-specific salt and destination connection ID.
 */
object QuicSniParser {
    private const val QUIC_V1 = 0x00000001
    private const val QUIC_V2 = 0x6b3343cf

    private val QUIC_V1_SALT = hexToBytes("38762cf7f55934b34d179ae6a4c80cadccbb7f0a")
    private val QUIC_V2_SALT = hexToBytes("0dede3def700a6db819381be6e269dcbf9bd2ed9")

    fun extractSni(payload: ByteArray, offset: Int, length: Int): String? {
        if (length < 64 || offset + length > payload.size) return null

        val end = offset + length
        val firstByte = payload[offset].toInt() and 0xFF
        // Must be Long Header (0x80) with Fixed Bit (0x40)
        if ((firstByte and 0xC0) != 0xC0) return null

        val version = ((payload[offset + 1].toInt() and 0xFF) shl 24) or
            ((payload[offset + 2].toInt() and 0xFF) shl 16) or
            ((payload[offset + 3].toInt() and 0xFF) shl 8) or
            (payload[offset + 4].toInt() and 0xFF)

        val packetType = (firstByte and 0x30) ushr 4
        val isV1Initial = version == QUIC_V1 && packetType == 0
        val isV2Initial = version == QUIC_V2 && packetType == 1
        if (!isV1Initial && !isV2Initial) return null

        var pos = offset + 5
        if (pos >= end) return null

        val dcidLen = payload[pos].toInt() and 0xFF
        pos += 1
        if (dcidLen > 20 || pos + dcidLen >= end) return null
        val dcid = payload.copyOfRange(pos, pos + dcidLen)
        pos += dcidLen

        val scidLen = payload[pos].toInt() and 0xFF
        pos += 1
        if (scidLen > 20 || pos + scidLen >= end) return null
        pos += scidLen

        // Token length + token
        val (tokenLen, afterTokenLen) = readVarInt(payload, pos, end) ?: return null
        pos = afterTokenLen + tokenLen.toInt()
        if (tokenLen < 0 || pos >= end) return null

        // Payload length (covers Packet Number + encrypted payload + 16-byte AEAD tag)
        val (quicPayloadLenLong, pnOffset) = readVarInt(payload, pos, end) ?: return null
        val quicPayloadLen = quicPayloadLenLong.toInt()
        if (quicPayloadLen < 20 || pnOffset + quicPayloadLen > end) return null

        // Need 4 + 16 bytes starting at pnOffset for header protection sample
        val sampleOffset = pnOffset + 4
        if (sampleOffset + 16 > pnOffset + quicPayloadLen) return null

        return try {
            val salt = if (isV1Initial) QUIC_V1_SALT else QUIC_V2_SALT
            val keyLabel = if (isV1Initial) "quic key" else "quicv2 key"
            val ivLabel = if (isV1Initial) "quic iv" else "quicv2 iv"
            val hpLabel = if (isV1Initial) "quic hp" else "quicv2 hp"

            val initialSecret = hkdfExtract(salt, dcid)
            val clientInitialSecret = hkdfExpandLabel(initialSecret, "client in", 32)
            val key = hkdfExpandLabel(clientInitialSecret, keyLabel, 16)
            val iv = hkdfExpandLabel(clientInitialSecret, ivLabel, 12)
            val hpKey = hkdfExpandLabel(clientInitialSecret, hpLabel, 16)

            // Remove header protection (AES-128-ECB)
            val sample = payload.copyOfRange(sampleOffset, sampleOffset + 16)
            val hpCipher = Cipher.getInstance("AES/ECB/NoPadding")
            hpCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(hpKey, "AES"))
            val mask = hpCipher.doFinal(sample)

            val unprotectedFirstByte = (firstByte xor (mask[0].toInt() and 0x0F)) and 0xFF
            val pnLen = (unprotectedFirstByte and 0x03) + 1
            if (pnOffset + pnLen + 16 > pnOffset + quicPayloadLen) return null

            // Build AAD (unprotected header including unprotected packet number)
            val headerLen = (pnOffset - offset) + pnLen
            val aad = payload.copyOfRange(offset, offset + headerLen)
            aad[0] = unprotectedFirstByte.toByte()

            var packetNumber = 0L
            for (i in 0 until pnLen) {
                val unmasked = ((payload[pnOffset + i].toInt() and 0xFF) xor (mask[1 + i].toInt() and 0xFF))
                aad[(pnOffset - offset) + i] = unmasked.toByte()
                packetNumber = (packetNumber shl 8) or unmasked.toLong()
            }

            // Build 12-byte GCM nonce = iv XOR padded packetNumber
            val nonce = iv.copyOf()
            for (i in 0 until 8) {
                val shift = (7 - i) * 8
                val pnByte = ((packetNumber ushr shift) and 0xFF).toInt()
                nonce[4 + i] = ((nonce[4 + i].toInt() and 0xFF) xor pnByte).toByte()
            }

            val cipherOffset = pnOffset + pnLen
            val cipherLen = quicPayloadLen - pnLen
            val gcm = Cipher.getInstance("AES/GCM/NoPadding")
            gcm.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            gcm.updateAAD(aad)
            val plaintext = gcm.doFinal(payload, cipherOffset, cipherLen)

            extractSniFromCryptoFrames(plaintext)
        } catch (_: Exception) {
            null
        }
    }

    private fun extractSniFromCryptoFrames(frames: ByteArray): String? {
        var pos = 0
        val end = frames.size
        // Reassemble CRYPTO frame fragments at offset 0 (usually a single frame in Initial)
        while (pos < end) {
            val frameType = frames[pos].toInt() and 0xFF
            pos++
            when (frameType) {
                0x00 -> continue // PADDING
                0x01 -> continue // PING
                0x06 -> { // CRYPTO frame
                    val (cryptoOffset, afterOffset) = readVarInt(frames, pos, end) ?: return null
                    val (cryptoLenLong, dataStart) = readVarInt(frames, afterOffset, end) ?: return null
                    val cryptoLen = cryptoLenLong.toInt()
                    if (cryptoLen < 0 || dataStart + cryptoLen > end) return null
                    if (cryptoOffset == 0L) {
                        val sni = TlsSniParser.extractSniFromHandshake(frames, dataStart, cryptoLen)
                        if (sni != null) return sni
                    }
                    pos = dataStart + cryptoLen
                }
                else -> {
                    // Stop scanning on unrecognized/other frame types inside Initial
                    return null
                }
            }
        }
        return null
    }

    private fun readVarInt(buf: ByteArray, pos: Int, end: Int): Pair<Long, Int>? {
        if (pos >= end) return null
        val first = buf[pos].toInt() and 0xFF
        val prefix = first ushr 6
        val byteLen = 1 shl prefix
        if (pos + byteLen > end) return null

        var value = (first and 0x3F).toLong()
        for (i in 1 until byteLen) {
            value = (value shl 8) or (buf[pos + i].toLong() and 0xFF)
        }
        return value to (pos + byteLen)
    }

    private fun hkdfExtract(salt: ByteArray, ikm: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        return mac.doFinal(ikm)
    }

    private fun hkdfExpandLabel(secret: ByteArray, label: String, length: Int): ByteArray {
        val fullLabel = ("tls13 $label").toByteArray(Charsets.US_ASCII)
        val info = ByteBuffer.allocate(2 + 1 + fullLabel.size + 1 + 1).apply {
            putShort(length.toShort())
            put(fullLabel.size.toByte())
            put(fullLabel)
            put(0.toByte()) // empty context
            put(1.toByte()) // HKDF counter = 1 (sufficient for length <= 32)
        }.array()

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        return mac.doFinal(info).copyOf(length)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}
