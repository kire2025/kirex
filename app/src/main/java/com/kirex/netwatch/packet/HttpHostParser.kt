package com.kirex.netwatch.packet

object HttpHostParser {
    private val HTTP_METHODS = listOf(
        "GET ", "POST ", "HEAD ", "PUT ", "DELETE ", "OPTIONS ", "PATCH ", "CONNECT "
    )

    fun extractHost(payload: ByteArray, offset: Int, length: Int): String? {
        if (length < 16 || offset + length > payload.size) return null
        val inspectLen = length.coerceAtMost(1024)
        val text = String(payload, offset, inspectLen, Charsets.ISO_8859_1)

        if (HTTP_METHODS.none { text.startsWith(it) }) return null

        val lines = text.split("\r\n", "\n")
        for (line in lines) {
            if (line.isEmpty()) break
            if (line.startsWith("Host:", ignoreCase = true)) {
                val rawHost = line.substring(5).trim()
                if (rawHost.isNotEmpty()) {
                    return rawHost.substringBefore(':').lowercase()
                }
            }
        }
        return null
    }
}
