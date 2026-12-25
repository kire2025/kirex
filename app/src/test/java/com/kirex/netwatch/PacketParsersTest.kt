package com.kirex.netwatch

import com.kirex.netwatch.attribution.TrackerClassification
import com.kirex.netwatch.attribution.TrackerClassifier
import com.kirex.netwatch.data.ConnectionLogEntity
import com.kirex.netwatch.data.DnsMappingEntity
import com.kirex.netwatch.data.ExperimentTrialEntity
import com.kirex.netwatch.data.LogExporter
import com.kirex.netwatch.data.ResearchEventEntity
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import com.kirex.netwatch.monitor.NetStatsDeltaCalculator
import com.kirex.netwatch.monitor.NetUsageSample
import com.kirex.netwatch.packet.DnsCache
import com.kirex.netwatch.packet.DnsParser
import com.kirex.netwatch.packet.HttpHostParser
import com.kirex.netwatch.packet.IpV4Packet
import com.kirex.netwatch.packet.IpV6Fallback
import com.kirex.netwatch.packet.QuicSniParser
import com.kirex.netwatch.packet.TcpHeader
import com.kirex.netwatch.packet.TlsSniParser
import com.kirex.netwatch.packet.UdpHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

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
        val query = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
            write(9); write("analytics".toByteArray())
            write(6); write("tiktok".toByteArray())
            write(3); write("com".toByteArray())
            write(0)
            write(byteArrayOf(0x00, 0x01, 0x00, 0x01))
        }.toByteArray()

        assertEquals("analytics.tiktok.com", DnsParser.parseQueryDomain(query, 0, query.size))

        val response = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x12, 0x34, 0x81.toByte(), 0x80.toByte(), 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00))
            write(9); write("analytics".toByteArray())
            write(6); write("tiktok".toByteArray())
            write(3); write("com".toByteArray())
            write(0)
            write(byteArrayOf(0x00, 0x01, 0x00, 0x01))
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
        val handshake = buildClientHelloHandshake(hostname)
        val tlsRecord = ByteArrayOutputStream().apply {
            val recLen = handshake.size
            write(0x16)
            write(byteArrayOf(0x03, 0x01))
            write(byteArrayOf((recLen ushr 8).toByte(), (recLen and 0xFF).toByte()))
            write(handshake)
        }.toByteArray()

        assertEquals(hostname, TlsSniParser.extractSni(tlsRecord, 0, tlsRecord.size))
        assertNull(TlsSniParser.extractSni(byteArrayOf(0x16, 0x03, 0x01), 0, 3))
    }

    @Test
    fun extractsQuicV1InitialSni() {
        val hostname = "youtubei.googleapis.com"
        val handshake = buildClientHelloHandshake(hostname)

        // Wrap ClientHello in a QUIC CRYPTO frame (type=0x06, offset=0, length=varint)
        val cryptoFrame = ByteArrayOutputStream().apply {
            write(0x06) // CRYPTO frame
            write(0x00) // offset 0
            // 2-byte varint length (prefix 01)
            val len = handshake.size
            write(0x40 or ((len ushr 8) and 0x3F))
            write(len and 0xFF)
            write(handshake)
            // Pad to ensure >= 20 bytes after pnOffset for HP sample
            write(ByteArray(32))
        }.toByteArray()

        val dcid = byteArrayOf(0x83.toByte(), 0x94.toByte(), 0xc8.toByte(), 0xf0.toByte(), 0x3e, 0x51, 0x57, 0x08)
        val scid = byteArrayOf()

        // Derive RFC 9001 QUIC v1 client initial keys
        val salt = byteArrayOf(
            0x38, 0x76, 0x2c, 0xf7.toByte(), 0xf5.toByte(), 0x59, 0x34, 0xb3.toByte(),
            0x4d, 0x17, 0x9a.toByte(), 0xe6.toByte(), 0xa4.toByte(), 0xc8.toByte(), 0x0c, 0xad.toByte(),
            0xcc.toByte(), 0xbb.toByte(), 0x7f, 0x0a
        )
        val initialSecret = hmacSha256(salt, dcid)
        val clientSecret = hkdfExpandLabel(initialSecret, "client in", 32)
        val key = hkdfExpandLabel(clientSecret, "quic key", 16)
        val iv = hkdfExpandLabel(clientSecret, "quic iv", 12)
        val hpKey = hkdfExpandLabel(clientSecret, "quic hp", 16)

        val pnBytes = byteArrayOf(0x00, 0x00, 0x00, 0x02) // 4-byte packet number = 2
        val encryptedLen = pnBytes.size + cryptoFrame.size + 16 // +16 GCM tag

        // Unprotected header (AAD)
        val aad = ByteArrayOutputStream().apply {
            write(0xC3) // Long header(0x80) | Fixed(0x40) | Initial(0x00) | pnLen=4(0x03)
            write(byteArrayOf(0x00, 0x00, 0x00, 0x01)) // QUIC v1
            write(dcid.size); write(dcid)
            write(scid.size); write(scid)
            write(0x00) // token len = 0
            write(0x40 or ((encryptedLen ushr 8) and 0x3F))
            write(encryptedLen and 0xFF)
            write(pnBytes)
        }.toByteArray()

        val pnOffset = aad.size - pnBytes.size

        // Nonce = iv XOR packetNumber (2)
        val nonce = iv.copyOf()
        nonce[11] = ((nonce[11].toInt() and 0xFF) xor 0x02).toByte()

        val gcm = Cipher.getInstance("AES/GCM/NoPadding")
        gcm.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        gcm.updateAAD(aad)
        val ciphertext = gcm.doFinal(cryptoFrame)

        val packet = aad + ciphertext

        // Apply RFC 9001 header protection
        val sample = packet.copyOfRange(pnOffset + 4, pnOffset + 20)
        val hpCipher = Cipher.getInstance("AES/ECB/NoPadding")
        hpCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(hpKey, "AES"))
        val mask = hpCipher.doFinal(sample)

        packet[0] = ((packet[0].toInt() and 0xFF) xor (mask[0].toInt() and 0x0F)).toByte()
        for (i in 0 until 4) {
            packet[pnOffset + i] = ((packet[pnOffset + i].toInt() and 0xFF) xor (mask[1 + i].toInt() and 0xFF)).toByte()
        }

        assertEquals(hostname, QuicSniParser.extractSni(packet, 0, packet.size))
    }

    @Test
    fun buildsIpv6AdminProhibitedFallback() {
        val ipv6Tcp = ByteArray(60)
        ipv6Tcp[0] = 0x60.toByte() // Version 6
        ipv6Tcp[5] = 20 // Payload length
        ipv6Tcp[6] = 6 // Next header = TCP
        ipv6Tcp[7] = 64
        ipv6Tcp[8] = 0xfd.toByte(); ipv6Tcp[23] = 2 // src fd00::2
        ipv6Tcp[24] = 0x26; ipv6Tcp[39] = 1 // dst 2600::1

        assertTrue(IpV6Fallback.isIpv6(ipv6Tcp, ipv6Tcp.size))
        val reply = IpV6Fallback.buildAdminProhibitedReply(ipv6Tcp, ipv6Tcp.size)
        assertNotNull(reply)
        assertEquals(58, reply!![6].toInt() and 0xFF) // ICMPv6
        assertEquals(1, reply[40].toInt() and 0xFF) // Destination Unreachable
        assertEquals(1, reply[41].toInt() and 0xFF) // Code 1: Admin Prohibited
        // Verify src/dst swapped
        assertEquals(0x26, reply[8].toInt() and 0xFF)
        assertEquals(0xfd, reply[24].toInt() and 0xFF)
    }

    @Test
    fun classifiesKnownTrackerDomains() {
        val tiktok = TrackerClassifier.classify("analytics.tiktok.com")
        assertEquals(TrackerClassification.CATEGORY_AD_TRACKER, tiktok.category)
        assertEquals("TikTok", tiktok.owner)

        val metaSub = TrackerClassifier.classify("edge.graph.facebook.com")
        assertEquals(TrackerClassification.CATEGORY_SOCIAL_SDK, metaSub.category)
        assertEquals("Meta", metaSub.owner)

        val broker = TrackerClassifier.classify("idsync.rlcdn.com")
        assertEquals(TrackerClassification.CATEGORY_DATA_BROKER, broker.category)
        assertEquals("LiveRamp", broker.owner)

        val normal = TrackerClassifier.classify("wikipedia.org")
        assertEquals(TrackerClassification.CATEGORY_NORMAL, normal.category)
        assertNull(normal.owner)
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

        // Persistent history fallback marks domain as inferred
        val inferred = cache.lookupInferred("1.2.3.4")
        assertNotNull(inferred)
        assertEquals("tracker.example.com", inferred!!.domain)
        assertTrue(inferred.inferred)
        assertEquals("DNS_HISTORY_INFERRED", inferred.detectionSource)

        // Preloaded DB mappings resolve immediately
        cache.preload(listOf(DnsMappingEntity("9.9.9.9", "preloaded.example.com", "DNS_ANSWER", 500L)))
        assertEquals("preloaded.example.com", cache.lookupInferred("9.9.9.9")?.domain)
    }

    @Test
    fun exportsMergedCsvJsonAndZipWithExactMillisecondTimestamps() {
        val startMs = 1_798_180_123_456L
        val endMs = 1_798_180_127_656L
        val logs = listOf(
            ConnectionLogEntity(
                id = 1,
                connectionId = "conn1234abcd",
                sessionId = "vpn-20261225T11",
                timestampMs = startMs,
                endTimestampMs = endMs,
                uid = 10234,
                appName = "Shop, \"Fast\"",
                packageName = "com.example.shop",
                appVersion = "4.12.1 (41201)",
                protocol = "TCP",
                domain = "analytics.tiktok.com",
                domainInferred = true,
                destinationIp = "23.45.67.89",
                destinationPort = 443,
                sourcePort = 51234,
                detectionSource = "DNS_HISTORY_INFERRED",
                connectionResult = "FAILED_CONNECT",
                bytesSent = 42_500L,
                bytesReceived = 12_300L,
                durationMs = 4_200L,
                networkType = "WIFI",
                screenOn = false,
                deviceLocked = true,
                foregroundApp = "com.android.launcher",
                batteryPct = 84,
                trackerCategory = TrackerClassification.CATEGORY_AD_TRACKER,
                trackerOwner = "TikTok"
            )
        )
        val events = listOf(
            ResearchEventEntity(
                id = 1,
                timestampMs = startMs - 5_000L,
                eventType = "MARKER",
                label = "Spoke Trigger Word",
                details = "T-001",
                screenOn = false,
                deviceLocked = true
            ),
            ResearchEventEntity(
                id = 2,
                timestampMs = startMs - 3_000L,
                eventType = "MIC_START",
                label = "Microphone recording started",
                details = "active_sessions=1",
                screenOn = false,
                deviceLocked = true
            )
        )
        val trials = listOf(
            ExperimentTrialEntity(
                id = 1,
                timestampMs = startMs - 10_000L,
                sessionId = "vpn-20261225T11",
                trialCode = "T-001",
                treatment = "SPOKEN_ONLY",
                phase = "ASSIGNED",
                adPlatform = "TikTok",
                notes = "Blinded",
                screenOn = true,
                networkType = "WIFI",
                batteryPct = 85
            )
        )

        val csv = LogExporter.toCsv(logs, events)
        assertTrue(csv.contains(",1798180123456,"))
        assertTrue(csv.contains(",1798180127656,"))
        assertTrue(csv.contains("conn1234abcd,vpn-20261225T11,"))
        assertTrue(csv.contains("analytics.tiktok.com,true,"))
        assertTrue(csv.contains(",FAILED_CONNECT,42500,12300,4200,WIFI,false,true,com.android.launcher,84,AD_TRACKER,TikTok"))

        val json = LogExporter.toJson(logs, events, trials)
        assertTrue(json.contains("\"timestamp_ms\": 1798180123456"))
        assertTrue(json.contains("\"end_timestamp_ms\": 1798180127656"))
        assertTrue(json.contains("\"domain_inferred\": true"))
        assertTrue(json.contains("\"battery_pct\": 84"))
        assertTrue(json.contains("\"experiment_trials\""))

        val zipBytes = ByteArrayOutputStream()
        LogExporter.writeExperimentZipBundle(zipBytes, logs, events, trials)
        val zipNames = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(zipBytes.toByteArray())).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                zipNames.add(entry.name)
                zis.closeEntry()
            }
        }
        assertTrue(zipNames.contains("connections_and_events.csv"))
        assertTrue(zipNames.contains("experiment_trials.csv"))
        assertTrue(zipNames.contains("full_bundle.json"))
    }

    @Test
    fun computesNetworkStatsDeltasWithoutDoubleCounting() {
        val calc = NetStatsDeltaCalculator()

        // First poll sets baseline -> emits nothing
        val baseline = listOf(
            NetUsageSample(uid = 10100, transport = "WIFI", isForeground = false, txBytes = 1000L, rxBytes = 5000L),
            NetUsageSample(uid = 10100, transport = "WIFI", isForeground = false, txBytes = 200L, rxBytes = 300L)
        )
        assertTrue(calc.computeDeltas(baseline).isEmpty())

        // Second poll: uid 10100 uploads +1500B in background, new uid 10200 appears in foreground
        val second = listOf(
            NetUsageSample(uid = 10100, transport = "WIFI", isForeground = false, txBytes = 2700L, rxBytes = 5300L),
            NetUsageSample(uid = 10200, transport = "CELL", isForeground = true, txBytes = 800L, rxBytes = 2400L)
        )
        val deltas = calc.computeDeltas(second)
        assertEquals(2, deltas.size)

        val bgDelta = deltas.first { it.uid == 10100 }
        assertEquals(1500L, bgDelta.deltaTxBytes)
        assertEquals(0L, bgDelta.deltaRxBytes)
        assertEquals("WIFI", bgDelta.transport)

        val fgDelta = deltas.first { it.uid == 10200 }
        assertEquals(800L, fgDelta.deltaTxBytes)
        assertEquals(2400L, fgDelta.deltaRxBytes)
        assertTrue(fgDelta.isForeground)
    }

    private fun buildClientHelloHandshake(hostname: String): ByteArray {
        val hostBytes = hostname.toByteArray(Charsets.US_ASCII)
        val sniExtension = ByteArrayOutputStream().apply {
            val listLen = 1 + 2 + hostBytes.size
            val extLen = 2 + listLen
            write(byteArrayOf(0x00, 0x00))
            write(byteArrayOf((extLen ushr 8).toByte(), (extLen and 0xFF).toByte()))
            write(byteArrayOf((listLen ushr 8).toByte(), (listLen and 0xFF).toByte()))
            write(0x00)
            write(byteArrayOf((hostBytes.size ushr 8).toByte(), (hostBytes.size and 0xFF).toByte()))
            write(hostBytes)
        }.toByteArray()

        val clientHelloBody = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x03, 0x03))
            write(ByteArray(32) { 0x11 })
            write(0x00)
            write(byteArrayOf(0x00, 0x02, 0x13, 0x01))
            write(byteArrayOf(0x01, 0x00))
            write(byteArrayOf((sniExtension.size ushr 8).toByte(), (sniExtension.size and 0xFF).toByte()))
            write(sniExtension)
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            val bodyLen = clientHelloBody.size
            write(0x01)
            write(byteArrayOf(((bodyLen ushr 16) and 0xFF).toByte(), ((bodyLen ushr 8) and 0xFF).toByte(), (bodyLen and 0xFF).toByte()))
            write(clientHelloBody)
        }.toByteArray()
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun hkdfExpandLabel(secret: ByteArray, label: String, length: Int): ByteArray {
        val fullLabel = ("tls13 $label").toByteArray(Charsets.US_ASCII)
        val info = ByteBuffer.allocate(2 + 1 + fullLabel.size + 1 + 1).apply {
            putShort(length.toShort())
            put(fullLabel.size.toByte())
            put(fullLabel)
            put(0.toByte())
            put(1.toByte())
        }.array()
        return hmacSha256(secret, info).copyOf(length)
    }
}
