package com.kirex.netwatch.packet

data class DnsIpMapping(
    val domain: String,
    val ip: String,
    val ttlSeconds: Long
)

object DnsParser {
    private const val DNS_HEADER_SIZE = 12
    private const val TYPE_A = 1
    private const val MAX_POINTER_JUMPS = 16

    fun parseQueryDomain(payload: ByteArray, offset: Int, length: Int): String? {
        if (length < DNS_HEADER_SIZE || offset + length > payload.size) return null

        val flags = readU16(payload, offset + 2)
        val isResponse = (flags and 0x8000) != 0
        if (isResponse) return null

        val qdCount = readU16(payload, offset + 4)
        if (qdCount < 1) return null

        val (domain, _) = readDomainName(payload, offset, offset + length, offset + DNS_HEADER_SIZE)
            ?: return null
        return domain.lowercase().takeIf { it.isNotBlank() }
    }

    fun parseResponseMappings(payload: ByteArray, offset: Int, length: Int): List<DnsIpMapping> {
        if (length < DNS_HEADER_SIZE || offset + length > payload.size) return emptyList()

        val end = offset + length
        val flags = readU16(payload, offset + 2)
        val isResponse = (flags and 0x8000) != 0
        if (!isResponse) return emptyList()

        val qdCount = readU16(payload, offset + 4)
        val anCount = readU16(payload, offset + 6)
        if (anCount < 1) return emptyList()

        var pos = offset + DNS_HEADER_SIZE
        var queriedDomain: String? = null

        for (i in 0 until qdCount) {
            val (name, nextPos) = readDomainName(payload, offset, end, pos) ?: return emptyList()
            if (i == 0 && name.isNotBlank()) {
                queriedDomain = name.lowercase()
            }
            pos = nextPos + 4 // QTYPE (2) + QCLASS (2)
            if (pos > end) return emptyList()
        }

        val mappings = mutableListOf<DnsIpMapping>()
        for (i in 0 until anCount) {
            val (rrName, nextPos) = readDomainName(payload, offset, end, pos) ?: break
            if (nextPos + 10 > end) break

            val rrType = readU16(payload, nextPos)
            val ttl = readU32(payload, nextPos + 4)
            val rdLength = readU16(payload, nextPos + 8)
            val rdataOffset = nextPos + 10

            if (rdataOffset + rdLength > end) break

            if (rrType == TYPE_A && rdLength == 4) {
                val ip = IpV4Packet.bytesToIp(payload, rdataOffset)
                // Prefer the originally queried domain so CNAME chains to CDNs still attribute to the requested host.
                val domainToStore = queriedDomain ?: rrName.lowercase()
                if (domainToStore.isNotBlank()) {
                    mappings.add(DnsIpMapping(domain = domainToStore, ip = ip, ttlSeconds = ttl))
                }
            }
            pos = rdataOffset + rdLength
        }

        return mappings
    }

    private fun readDomainName(
        buf: ByteArray,
        dnsStart: Int,
        dnsEnd: Int,
        startPos: Int
    ): Pair<String, Int>? {
        val labels = mutableListOf<String>()
        var pos = startPos
        var endPosAfterName = -1
        var jumped = false
        var jumps = 0

        while (pos < dnsEnd) {
            val len = buf[pos].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) endPosAfterName = pos + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= dnsEnd) return null
                val pointer = ((len and 0x3F) shl 8) or (buf[pos + 1].toInt() and 0xFF)
                val target = dnsStart + pointer
                if (target < dnsStart || target >= dnsEnd) return null
                if (!jumped) {
                    endPosAfterName = pos + 2
                    jumped = true
                }
                pos = target
                jumps++
                if (jumps > MAX_POINTER_JUMPS) return null
            } else {
                pos++
                if (pos + len > dnsEnd) return null
                labels.add(String(buf, pos, len, Charsets.US_ASCII))
                pos += len
            }
        }

        if (endPosAfterName == -1) return null
        return Pair(labels.joinToString("."), endPosAfterName)
    }

    private fun readU16(buf: ByteArray, pos: Int): Int {
        return ((buf[pos].toInt() and 0xFF) shl 8) or (buf[pos + 1].toInt() and 0xFF)
    }

    private fun readU32(buf: ByteArray, pos: Int): Long {
        return ((buf[pos].toLong() and 0xFF) shl 24) or
            ((buf[pos + 1].toLong() and 0xFF) shl 16) or
            ((buf[pos + 2].toLong() and 0xFF) shl 8) or
            (buf[pos + 3].toLong() and 0xFF)
    }
}
