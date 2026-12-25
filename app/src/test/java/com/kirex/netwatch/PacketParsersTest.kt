package com.kirex.netwatch

import com.kirex.netwatch.data.ConnectionLogEntity
import com.kirex.netwatch.data.LogExporter
import com.kirex.netwatch.packet.DnsCache
import com.kirex.netwatch.packet.DnsParser
import com.kirex.netwatch.packet.HttpHostParser
import com.kirex.netwatch.packet.IpV4Packet
import com.kirex.netwatch.packet.TcpHeader
import com.kirex.netwatch.packet.TlsSniParser
import com.kirex.netwatch.packet.UdpHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class PacketParsersTest {

    @Test
    fun buildAndParseIpv4UdpPacketRoundTrip() {
        val srcIp = byteArrayOf(10, 10, 0, 2)
        val dstIp = byteArrayOf(1, 1, 1, 1)
        val payload = "hello-udp".toByteArray()

        val raw = IpV4Packet.buildUdpPacket(srcIp, 54321, dstIp, 53, payload)
        val ip = IpV4Packet.parse(raw, raw.size)
        assertNotNull(ip)
        assertEquals("10.10.0.2", ip!!.sourceIp)
        assertEquals("1.1.1.1", ip.destIp)
        assertEquals(IpV4Packet.PROTOCOL_UDP, ip.protocol)
        // Valid IPv4 header checksum evaluates to 0 when recomputed over header including checksum
        assertEquals(0, IpV4Packet.computeChecksum(raw, 0, ip.headerLength))

        val udp = UdpHeader.parse(raw, ip.payloadOffset, ip.payloadLength)
        assertNotNull(udp)
        assertEquals(54321, udp!!.sourcePort)
        assertEquals(53, udp.destPort)
        assertEquals("hello-udp", String(raw, udp.payloadOffset, udp.payloadLength))
    }

    @Test
    fun buildAndParseIpv4TcpPacketRoundTrip() {
        val srcIp = byteArrayOf(10, 10, 0, 2)
        val dstIp = byteArrayOf(142.toByte(), 250.toByte(), 190.toByte(), 46)
        val payload = "TLS_DATA".toByteArray()

        val raw = IpV4Packet.buildTcpPacket(
            srcIp = srcIp,
            srcPort = 41234,
            dstIp = dstIp,
            dstPort = 443,
            seqNum = 0x80000001L,
            ackNum = 0x00001234L,
            flags = TcpHeader.FLAG_PSH or TcpHeader.FLAG_ACK,
            payload = payload
        )

        val ip = IpV4Packet.parse(raw, raw.size)!!
        val tcp = TcpHeader.parse(raw, ip.payloadOffset, ip.payloadLength)!!

        assertEquals(41234, tcp.sourcePort)
        assertEquals(443, tcp.destPort)
        assertEquals(0x80000001L, tcp.seqNum)
        assertEquals(0x00001234L, tcp.ackNum)
        assertTrue(tcp.isPsh && tcp.isAck && !tcp.isSyn)
        assertEquals("TLS_DATA", String(raw, tcp.payloadOffset, tcp.payloadLength))
    }

    @Test
    fun parsesDnsQueryAndCompressedResponse() {
        // Minimal DNS query for analytics.tiktok.com
        val query = ByteArrayOutputStream().apply {
            // Header: ID=0x1234, Flags=0x0100 (standard query), QDCOUNT=1, AN/NS/AR=0
            write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
            // QNAME: analytics.tiktok.com
            write(9); write("analytics".toByteArray())
            write(6); write("tiktok".toByteArray())
            write(3); write("com".toByteArray())
            write(0)
            // QTYPE=A (1), QCLASS=IN (1)
            write(byteArrayOf(0x00, 0x01, 0x00, 0x01))
        }.toByteArray()

        assertEquals("analytics.tiktok.com", DnsParser.parseQueryDomain(query, 0, query.size))

        // DNS response with pointer compression (0xC0 0x0C) returning A=23.45.67.89
        val response = ByteArrayOutputStream().apply {
            // Header: ID=0x1234, Flags=0x8180 (response), QDCOUNT=1, ANCOUNT=1
            write(byteArrayOf(0x12, 0x34, 0x81.toByte(), 0x80.toByte(), 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00))
            write(9); write("analytics".toByteArray())
            write(6); write("tiktok".toByteArray())
            write(3); write("com".toByteArray())
            write(0)
            write(byteArrayOf(0x00, 0x01, 0x00, 0x01))
            // Answer: pointer to offset 12, TYPE=A, CLASS=IN, TTL=300, RDLEN=4, IP=23.45.67.89
            write(byteArrayOf(0xC0.toByte(), 0x0C))
            write(byteArrayOf(0x00, 0x01, 0x00, 0x01))
            write(byteArrayOf(0x00, 0x00, 0x01, 0x2C))
            write(byteArrayOf(0x00, 0x04, 23, 45, 67, 89))
        }.toByteArray()

        val mappings = DnsParser.parseResponseMappings(response, 0, response.size)
        assertEquals(1, mappings.size)
        assertEquals("analytics.tiktok.com", mappings[0].domain)
        assertEquals("23.45.67.89", mappings[0].ip)
        assertEquals(300L, mappings[0].ttlSeconds)
    }

    @Test
    fun extractsTlsClientHelloSni() {
        val hostname = "graph.facebook.com"
        val hostBytes = hostname.toByteArray(Charsets.US_ASCII)

        val sniExtension = ByteArrayOutputStream().apply {
            val listLen = 1 + 2 + hostBytes.size
            val extLen = 2 + listLen
            write(byteArrayOf(0x00, 0x00)) // extension type: server_name
            write(byteArrayOf((extLen ushr 8).toByte(), (extLen and 0xFF).toByte()))
            write(byteArrayOf((listLen ushr 8).toByte(), (listLen and 0xFF).toByte()))
            write(0x00) // host_name
            write(byteArrayOf((hostBytes.size ushr 8).toByte(), (hostBytes.size and 0xFF).toByte()))
            write(hostBytes)
        }.toByteArray()

        val clientHelloBody = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x03, 0x03)) // TLS 1.2 legacy version
            write(ByteArray(32) { 0x11 }) // random
            write(0x00) // session id len = 0
            write(byteArrayOf(0x00, 0x02, 0x13, 0x01)) // 1 cipher suite
            write(byteArrayOf(0x01, 0x00)) // 1 compression method
            write(byteArrayOf((sniExtension.size ushr 8).toByte(), (sniExtension.size and 0xFF).toByte()))
            write(sniExtension)
        }.toByteArray()

        val handshake = ByteArrayOutputStream().apply {
            val bodyLen = clientHelloBody.size
            write(0x01) // ClientHello
            write(byteArrayOf(((bodyLen ushr 16) and 0xFF).toByte(), ((bodyLen ushr 8) and 0xFF).toByte(), (bodyLen and 0xFF).toByte()))
            write(clientHelloBody)
        }.toByteArray()

        val tlsRecord = ByteArrayOutputStream().apply {
            val recLen = handshake.size
            write(0x16) // Handshake
            write(byteArrayOf(0x03, 0x01))
            write(byteArrayOf((recLen ushr 8).toByte(), (recLen and 0xFF).toByte()))
            write(handshake)
        }.toByteArray()

        assertEquals(hostname, TlsSniParser.extractSni(tlsRecord, 0, tlsRecord.size))
        assertNull(TlsSniParser.extractSni(byteArrayOf(0x16, 0x03, 0x01), 0, 3))
    }

    @Test
    fun extractsHttpHostHeader() {
        val req = "GET /v1/events HTTP/1.1\r\nHost: API.Example.com:8080\r\nUser-Agent: Test\r\n\r\n"
            .toByteArray(Charsets.ISO_8859_1)
        assertEquals("api.example.com", HttpHostParser.extractHost(req, 0, req.size))
    }

    @Test
    fun dnsCacheRespectsTtl() {
        var now = 1_000L
        val cache = DnsCache(clockMs = { now })
        cache.put("1.2.3.4", "tracker.example.com", ttlSeconds = 60L)
        assertEquals("tracker.example.com", cache.get("1.2.3.4"))

        now += 61_000L
        assertNull(cache.get("1.2.3.4"))
    }

    @Test
    fun exportsCsvAndJsonWithEscaping() {
        val logs = listOf(
            ConnectionLogEntity(
                id = 1,
                timestampMs = 1_700_000_000_000L,
                uid = 10234,
                appName = "Shop, \"Fast\"",
                packageName = "com.example.shop",
                protocol = "TCP",
                domain = "analytics.tiktok.com",
                destinationIp = "23.45.67.89",
                destinationPort = 443,
                sourcePort = 51234,
                detectionSource = "TLS_SNI"
            )
        )

        val csv = LogExporter.toCsv(logs)
        assertTrue(csv.contains("\"Shop, \"\"Fast\"\"\""))
        assertTrue(csv.contains("analytics.tiktok.com"))

        val json = LogExporter.toJson(logs)
        assertTrue(json.contains("\"app_name\": \"Shop, \\\"Fast\\\"\""))
        assertTrue(json.contains("\"detection_source\": \"TLS_SNI\""))
    }
}
