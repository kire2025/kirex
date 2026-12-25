package com.kirex.netwatch.vpn

import android.net.VpnService
import android.util.Log
import com.kirex.netwatch.attribution.AppIdentity
import com.kirex.netwatch.attribution.AppResolver
import com.kirex.netwatch.attribution.TrackerClassifier
import com.kirex.netwatch.data.ConnectionLogEntity
import com.kirex.netwatch.data.DnsMappingEntity
import com.kirex.netwatch.monitor.DeviceContextMonitor
import com.kirex.netwatch.packet.DnsCache
import com.kirex.netwatch.packet.DnsParser
import com.kirex.netwatch.packet.HttpHostParser
import com.kirex.netwatch.packet.IpV4Packet
import com.kirex.netwatch.packet.IpV6Fallback
import com.kirex.netwatch.packet.QuicSniParser
import com.kirex.netwatch.packet.TcpHeader
import com.kirex.netwatch.packet.TlsSniParser
import com.kirex.netwatch.packet.UdpHeader
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Passive user-space IPv4 TCP/UDP forwarder with instant IPv6->IPv4 Happy Eyeballs fallback,
 * TLS SNI, QUIC Initial SNI, persistent DNS inference, per-flow connection IDs,
 * start/end timestamps, byte/duration accounting, screen/lock/battery/foreground-app tagging,
 * and offline tracker classification.
 */
class PacketForwarder(
    private val sessionId: String,
    private val vpnService: VpnService,
    private val tunInput: FileInputStream,
    private val tunOutput: FileOutputStream,
    private val appResolver: AppResolver,
    private val deviceContextMonitor: DeviceContextMonitor,
    private val initialDnsMappings: List<DnsMappingEntity> = emptyList(),
    private val onDnsLearned: (DnsMappingEntity) -> Unit = {},
    private val onConnectionLogged: (ConnectionLogEntity, (Long) -> Unit) -> Unit,
    private val onFlowMetricsUpdated: (Long, Long, Long, Long, Long, String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val tunWriteLock = Any()
    private val dnsCache = DnsCache().apply { preload(initialDnsMappings) }

    private val selector: Selector = Selector.open()
    private val tcpSessions = ConcurrentHashMap<String, TcpSession>()
    private val udpSessions = ConcurrentHashMap<String, UdpSession>()
    private val pendingSelectorActions = ConcurrentLinkedQueue<() -> Unit>()

    private var readerThread: Thread? = null
    private var selectorThread: Thread? = null

    private enum class TcpState { SYN_SENT, ESTABLISHED, CLOSING }

    private class TcpSession(
        val connectionId: String,
        val key: String,
        val srcIpBytes: ByteArray,
        val dstIpBytes: ByteArray,
        val srcIp: String,
        val dstIp: String,
        val srcPort: Int,
        val dstPort: Int,
        val app: AppIdentity,
        val channel: SocketChannel,
        val createdAtMs: Long,
        var mySeq: Long,
        var clientNextSeq: Long,
        @Volatile var state: TcpState = TcpState.SYN_SENT,
        @Volatile var lastActiveMs: Long = createdAtMs,
        @Volatile var logged: Boolean = false,
        @Volatile var dbRowId: Long = -1L,
        @Volatile var bytesSent: Long = 0L,
        @Volatile var bytesReceived: Long = 0L,
        @Volatile var lastFlushedBytes: Long = 0L,
        @Volatile var resultStatus: String = "ESTABLISHED",
        @Volatile var lastFlushedResult: String = "ESTABLISHED",
        val pendingWrites: ConcurrentLinkedQueue<ByteBuffer> = ConcurrentLinkedQueue()
    )

    private class UdpSession(
        val connectionId: String,
        val key: String,
        val srcIpBytes: ByteArray,
        val dstIpBytes: ByteArray,
        val srcIp: String,
        val dstIp: String,
        val srcPort: Int,
        val dstPort: Int,
        val app: AppIdentity,
        val channel: DatagramChannel,
        val createdAtMs: Long,
        @Volatile var lastActiveMs: Long = createdAtMs,
        @Volatile var dbRowId: Long = -1L,
        @Volatile var bytesSent: Long = 0L,
        @Volatile var bytesReceived: Long = 0L,
        @Volatile var lastFlushedBytes: Long = 0L,
        @Volatile var resultStatus: String = "ACTIVE"
    )

    fun start() {
        if (!running.compareAndSet(false, true)) return

        selectorThread = Thread({ runSelectorLoop() }, "NetWatch-Selector").apply {
            isDaemon = true
            start()
        }
        readerThread = Thread({ runTunReaderLoop() }, "NetWatch-TunReader").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        selector.wakeup()
        readerThread?.interrupt()
        selectorThread?.interrupt()

        tcpSessions.values.forEach {
            flushTcpMetrics(it, force = true)
            closeQuietly(it.channel)
        }
        udpSessions.values.forEach {
            flushUdpMetrics(it, force = true)
            closeQuietly(it.channel)
        }
        tcpSessions.clear()
        udpSessions.clear()
        try {
            selector.close()
        } catch (_: Exception) {
        }
    }

    private fun runTunReaderLoop() {
        val packetBuf = ByteArray(32767)
        while (running.get()) {
            val length = try {
                tunInput.read(packetBuf)
            } catch (e: Exception) {
                if (running.get()) Log.w(TAG, "TUN read ended: ${e.message}")
                break
            }
            if (length <= 0) continue

            // Force instant Happy Eyeballs fallback to IPv4 so IPv6 never bypasses monitoring
            if (IpV6Fallback.isIpv6(packetBuf, length)) {
                IpV6Fallback.buildAdminProhibitedReply(packetBuf, length)?.let { writeToTun(it) }
                continue
            }

            val ipPacket = IpV4Packet.parse(packetBuf, length) ?: continue
            when (ipPacket.protocol) {
                IpV4Packet.PROTOCOL_TCP -> handleOutgoingTcp(packetBuf, ipPacket)
                IpV4Packet.PROTOCOL_UDP -> handleOutgoingUdp(packetBuf, ipPacket)
            }
        }
    }

    private fun handleOutgoingTcp(buffer: ByteArray, ip: IpV4Packet) {
        val tcp = TcpHeader.parse(buffer, ip.payloadOffset, ip.payloadLength) ?: return
        val key = flowKey(ip.sourceIp, tcp.sourcePort, ip.destIp, tcp.destPort)

        if (tcp.isRst) {
            tcpSessions.remove(key)?.let {
                it.resultStatus = "RESET_BY_PEER"
                closeTcpSession(it, sendRst = false)
            }
            return
        }

        if (tcp.isSyn && !tcp.isAck) {
            tcpSessions.remove(key)?.let { closeTcpSession(it, sendRst = false) }
            openTcpSession(key, ip, tcp)
            return
        }

        val session = tcpSessions[key]
        if (session == null) {
            if (!tcp.isFin) {
                sendTcpControl(
                    srcIp = ip.destIpBytes,
                    srcPort = tcp.destPort,
                    dstIp = ip.sourceIpBytes,
                    dstPort = tcp.sourcePort,
                    seq = tcp.ackNum,
                    ack = (tcp.seqNum + tcp.payloadLength.coerceAtLeast(1)) and 0xFFFFFFFFL,
                    flags = TcpHeader.FLAG_RST or TcpHeader.FLAG_ACK
                )
            }
            return
        }

        session.lastActiveMs = System.currentTimeMillis()

        if (tcp.isFin) {
            if (tcp.seqNum == session.clientNextSeq) {
                session.clientNextSeq = (session.clientNextSeq + 1L) and 0xFFFFFFFFL
            }
            logTcpWithInferredDns(session)
            sendTcpControl(
                srcIp = session.dstIpBytes,
                srcPort = session.dstPort,
                dstIp = session.srcIpBytes,
                dstPort = session.srcPort,
                seq = session.mySeq,
                ack = session.clientNextSeq,
                flags = TcpHeader.FLAG_FIN or TcpHeader.FLAG_ACK
            )
            session.mySeq = (session.mySeq + 1L) and 0xFFFFFFFFL
            session.resultStatus = "CLOSED_SUCCESS"
            tcpSessions.remove(key)
            closeTcpSession(session, sendRst = false)
            return
        }

        if (tcp.payloadLength > 0 && session.state == TcpState.ESTABLISHED) {
            if (tcp.seqNum != session.clientNextSeq) {
                sendTcpControl(
                    srcIp = session.dstIpBytes,
                    srcPort = session.dstPort,
                    dstIp = session.srcIpBytes,
                    dstPort = session.srcPort,
                    seq = session.mySeq,
                    ack = session.clientNextSeq,
                    flags = TcpHeader.FLAG_ACK
                )
                return
            }

            session.bytesSent += tcp.payloadLength

            if (!session.logged) {
                inspectAndLogTcpPayload(session, buffer, tcp.payloadOffset, tcp.payloadLength)
            }

            val payloadCopy = buffer.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength)
            session.clientNextSeq = (session.clientNextSeq + tcp.payloadLength) and 0xFFFFFFFFL

            sendTcpControl(
                srcIp = session.dstIpBytes,
                srcPort = session.dstPort,
                dstIp = session.srcIpBytes,
                dstPort = session.srcPort,
                seq = session.mySeq,
                ack = session.clientNextSeq,
                flags = TcpHeader.FLAG_ACK
            )

            session.pendingWrites.add(ByteBuffer.wrap(payloadCopy))
            enqueueSelectorAction {
                val selKey = session.channel.keyFor(selector)
                if (selKey != null && selKey.isValid) {
                    selKey.interestOps(selKey.interestOps() or SelectionKey.OP_WRITE)
                }
            }
        }
    }

    private fun openTcpSession(key: String, ip: IpV4Packet, tcp: TcpHeader) {
        if (tcpSessions.size >= MAX_TCP_SESSIONS) {
            evictStaleSessions(System.currentTimeMillis())
        }

        val app = appResolver.resolveForConnection(
            ipProtocol = IpV4Packet.PROTOCOL_TCP,
            srcIpBytes = ip.sourceIpBytes,
            srcPort = tcp.sourcePort,
            dstIpBytes = ip.destIpBytes,
            dstPort = tcp.destPort
        )

        val channel = try {
            SocketChannel.open().apply {
                configureBlocking(false)
                socket().tcpNoDelay = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to open TCP channel: ${e.message}")
            return
        }

        if (!vpnService.protect(channel.socket())) {
            closeQuietly(channel)
            return
        }

        val now = System.currentTimeMillis()
        val session = TcpSession(
            connectionId = UUID.randomUUID().toString().replace("-", "").take(12),
            key = key,
            srcIpBytes = ip.sourceIpBytes,
            dstIpBytes = ip.destIpBytes,
            srcIp = ip.sourceIp,
            dstIp = ip.destIp,
            srcPort = tcp.sourcePort,
            dstPort = tcp.destPort,
            app = app,
            channel = channel,
            createdAtMs = now,
            mySeq = Random.nextLong(1L, 0x7FFFFFFFL),
            clientNextSeq = (tcp.seqNum + 1L) and 0xFFFFFFFFL
        )
        tcpSessions[key] = session

        enqueueSelectorAction {
            try {
                val remote = InetSocketAddress(InetAddress.getByAddress(ip.destIpBytes), tcp.destPort)
                val connectedImmediately = channel.connect(remote)
                if (connectedImmediately) {
                    onTcpConnected(session)
                    channel.register(selector, SelectionKey.OP_READ, session)
                } else {
                    channel.register(selector, SelectionKey.OP_CONNECT, session)
                }
            } catch (_: Exception) {
                session.resultStatus = "FAILED_CONNECT"
                logTcpWithInferredDns(session)
                tcpSessions.remove(key)
                closeTcpSession(session, sendRst = true)
            }
        }
    }

    private fun onTcpConnected(session: TcpSession) {
        session.state = TcpState.ESTABLISHED
        sendTcpControl(
            srcIp = session.dstIpBytes,
            srcPort = session.dstPort,
            dstIp = session.srcIpBytes,
            dstPort = session.srcPort,
            seq = session.mySeq,
            ack = session.clientNextSeq,
            flags = TcpHeader.FLAG_SYN or TcpHeader.FLAG_ACK
        )
        session.mySeq = (session.mySeq + 1L) and 0xFFFFFFFFL
    }

    private fun inspectAndLogTcpPayload(
        session: TcpSession,
        buffer: ByteArray,
        offset: Int,
        length: Int
    ) {
        val sni = TlsSniParser.extractSni(buffer, offset, length)
        if (sni != null) {
            recordLearnedIp(session.dstIp, sni, "TLS_SNI")
            ensureTcpLogged(session, domain = sni, inferred = false, source = "TLS_SNI")
            return
        }

        val httpHost = HttpHostParser.extractHost(buffer, offset, length)
        if (httpHost != null) {
            recordLearnedIp(session.dstIp, httpHost, "HTTP_HOST")
            ensureTcpLogged(session, domain = httpHost, inferred = false, source = "HTTP_HOST")
            return
        }

        logTcpWithInferredDns(session)
    }

    private fun logTcpWithInferredDns(session: TcpSession) {
        val inferred = dnsCache.lookupInferred(session.dstIp)
        ensureTcpLogged(
            session = session,
            domain = inferred?.domain,
            inferred = inferred?.inferred ?: false,
            source = inferred?.detectionSource ?: "RAW_IP"
        )
    }

    private fun recordLearnedIp(ip: String, domain: String, source: String) {
        val now = System.currentTimeMillis()
        dnsCache.putPersistent(ip, domain, now)
        onDnsLearned(DnsMappingEntity(ip = ip, domain = domain.lowercase(), source = source, lastSeenMs = now))
    }

    private fun ensureTcpLogged(
        session: TcpSession,
        domain: String?,
        inferred: Boolean,
        source: String
    ) {
        if (session.logged) return
        session.logged = true
        val state = deviceContextMonitor.snapshot()
        val tracker = TrackerClassifier.classify(domain)
        onConnectionLogged(
            ConnectionLogEntity(
                connectionId = session.connectionId,
                sessionId = sessionId,
                timestampMs = session.createdAtMs,
                endTimestampMs = session.lastActiveMs,
                uid = session.app.uid,
                appName = session.app.appName,
                packageName = session.app.packageName,
                appVersion = session.app.appVersion,
                protocol = "TCP",
                domain = domain,
                domainInferred = inferred,
                destinationIp = session.dstIp,
                destinationPort = session.dstPort,
                sourcePort = session.srcPort,
                detectionSource = source,
                connectionResult = session.resultStatus,
                bytesSent = session.bytesSent,
                bytesReceived = session.bytesReceived,
                durationMs = (session.lastActiveMs - session.createdAtMs).coerceAtLeast(0L),
                networkType = state.networkType,
                screenOn = state.screenOn,
                deviceLocked = state.deviceLocked,
                foregroundApp = state.foregroundApp,
                batteryPct = state.batteryPct,
                trackerCategory = tracker.category,
                trackerOwner = tracker.owner
            )
        ) { rowId ->
            session.dbRowId = rowId
            flushTcpMetrics(session, force = false)
        }
    }

    private fun handleOutgoingUdp(buffer: ByteArray, ip: IpV4Packet) {
        val udp = UdpHeader.parse(buffer, ip.payloadOffset, ip.payloadLength) ?: return
        val key = flowKey(ip.sourceIp, udp.sourcePort, ip.destIp, udp.destPort)
        val now = System.currentTimeMillis()

        val isDns = udp.destPort == 53
        val queriedDomain = if (isDns) {
            DnsParser.parseQueryDomain(buffer, udp.payloadOffset, udp.payloadLength)
        } else {
            null
        }

        var session = udpSessions[key]
        val isNewFlow = session == null

        if (session == null) {
            if (udpSessions.size >= MAX_UDP_SESSIONS) {
                evictStaleSessions(now)
            }
            val app = appResolver.resolveForConnection(
                ipProtocol = IpV4Packet.PROTOCOL_UDP,
                srcIpBytes = ip.sourceIpBytes,
                srcPort = udp.sourcePort,
                dstIpBytes = ip.destIpBytes,
                dstPort = udp.destPort
            )

            val channel = try {
                DatagramChannel.open().apply { configureBlocking(false) }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to open UDP channel: ${e.message}")
                return
            }

            if (!vpnService.protect(channel.socket())) {
                closeQuietly(channel)
                return
            }

            try {
                channel.connect(InetSocketAddress(InetAddress.getByAddress(ip.destIpBytes), udp.destPort))
            } catch (_: Exception) {
                closeQuietly(channel)
                return
            }

            val created = UdpSession(
                connectionId = UUID.randomUUID().toString().replace("-", "").take(12),
                key = key,
                srcIpBytes = ip.sourceIpBytes,
                dstIpBytes = ip.destIpBytes,
                srcIp = ip.sourceIp,
                dstIp = ip.destIp,
                srcPort = udp.sourcePort,
                dstPort = udp.destPort,
                app = app,
                channel = channel,
                createdAtMs = now,
                lastActiveMs = now
            )
            udpSessions[key] = created
            session = created

            enqueueSelectorAction {
                try {
                    if (created.channel.isOpen) {
                        created.channel.register(selector, SelectionKey.OP_READ, created)
                    }
                } catch (_: Exception) {
                    udpSessions.remove(key)
                    closeQuietly(created.channel)
                }
            }
        }

        session.lastActiveMs = now
        session.bytesSent += udp.payloadLength

        if (isDns && queriedDomain != null) {
            val state = deviceContextMonitor.snapshot()
            val tracker = TrackerClassifier.classify(queriedDomain)
            onConnectionLogged(
                ConnectionLogEntity(
                    connectionId = UUID.randomUUID().toString().replace("-", "").take(12),
                    sessionId = sessionId,
                    timestampMs = now,
                    endTimestampMs = now,
                    uid = session.app.uid,
                    appName = session.app.appName,
                    packageName = session.app.packageName,
                    appVersion = session.app.appVersion,
                    protocol = "DNS",
                    domain = queriedDomain,
                    domainInferred = false,
                    destinationIp = session.dstIp,
                    destinationPort = session.dstPort,
                    sourcePort = session.srcPort,
                    detectionSource = "DNS_QUERY",
                    connectionResult = "SENT",
                    bytesSent = udp.payloadLength.toLong(),
                    networkType = state.networkType,
                    screenOn = state.screenOn,
                    deviceLocked = state.deviceLocked,
                    foregroundApp = state.foregroundApp,
                    batteryPct = state.batteryPct,
                    trackerCategory = tracker.category,
                    trackerOwner = tracker.owner
                )
            ) { /* DNS queries are single-shot logs */ }
        } else if (isNewFlow && !isDns) {
            val quicSni = QuicSniParser.extractSni(buffer, udp.payloadOffset, udp.payloadLength)
            if (quicSni != null) {
                recordLearnedIp(session.dstIp, quicSni, "QUIC_SNI")
            }
            val inferred = if (quicSni == null) dnsCache.lookupInferred(session.dstIp) else null
            val resolvedDomain = quicSni ?: inferred?.domain
            val isInferred = quicSni == null && (inferred?.inferred ?: false)
            val detectionSource = when {
                quicSni != null -> "QUIC_SNI"
                inferred != null -> inferred.detectionSource
                else -> "RAW_IP"
            }
            val state = deviceContextMonitor.snapshot()
            val tracker = TrackerClassifier.classify(resolvedDomain)
            val targetSession = session
            onConnectionLogged(
                ConnectionLogEntity(
                    connectionId = targetSession.connectionId,
                    sessionId = sessionId,
                    timestampMs = now,
                    endTimestampMs = now,
                    uid = targetSession.app.uid,
                    appName = targetSession.app.appName,
                    packageName = targetSession.app.packageName,
                    appVersion = targetSession.app.appVersion,
                    protocol = "UDP",
                    domain = resolvedDomain,
                    domainInferred = isInferred,
                    destinationIp = targetSession.dstIp,
                    destinationPort = targetSession.dstPort,
                    sourcePort = targetSession.srcPort,
                    detectionSource = detectionSource,
                    connectionResult = targetSession.resultStatus,
                    bytesSent = targetSession.bytesSent,
                    bytesReceived = targetSession.bytesReceived,
                    durationMs = 0L,
                    networkType = state.networkType,
                    screenOn = state.screenOn,
                    deviceLocked = state.deviceLocked,
                    foregroundApp = state.foregroundApp,
                    batteryPct = state.batteryPct,
                    trackerCategory = tracker.category,
                    trackerOwner = tracker.owner
                )
            ) { rowId ->
                targetSession.dbRowId = rowId
                flushUdpMetrics(targetSession, force = false)
            }
        }

        try {
            val payloadBuffer = ByteBuffer.wrap(buffer, udp.payloadOffset, udp.payloadLength)
            session.channel.write(payloadBuffer)
        } catch (_: Exception) {
            session.resultStatus = "WRITE_ERROR"
            udpSessions.remove(key)
            flushUdpMetrics(session, force = true)
            closeQuietly(session.channel)
        }
    }

    private fun runSelectorLoop() {
        val readBuffer = ByteBuffer.allocate(TCP_MSS)
        val udpReadBuffer = ByteBuffer.allocate(4096)
        var lastCleanupMs = System.currentTimeMillis()

        while (running.get()) {
            try {
                while (true) {
                    val action = pendingSelectorActions.poll() ?: break
                    action()
                }

                val ready = selector.select(250L)
                if (ready > 0) {
                    val iterator = selector.selectedKeys().iterator()
                    while (iterator.hasNext()) {
                        val key = iterator.next()
                        iterator.remove()
                        if (!key.isValid) continue

                        when (val attachment = key.attachment()) {
                            is TcpSession -> handleTcpSelection(key, attachment, readBuffer)
                            is UdpSession -> handleUdpSelection(key, attachment, udpReadBuffer)
                        }
                    }
                }

                val now = System.currentTimeMillis()
                if (now - lastCleanupMs >= CLEANUP_INTERVAL_MS) {
                    evictStaleSessions(now)
                    lastCleanupMs = now
                }
            } catch (e: Exception) {
                if (running.get()) {
                    Log.w(TAG, "Selector loop error: ${e.message}")
                }
            }
        }
    }

    private fun handleTcpSelection(
        key: SelectionKey,
        session: TcpSession,
        readBuffer: ByteBuffer
    ) {
        try {
            if (key.isConnectable) {
                if (session.channel.finishConnect()) {
                    onTcpConnected(session)
                    val ops = if (session.pendingWrites.isNotEmpty()) {
                        SelectionKey.OP_READ or SelectionKey.OP_WRITE
                    } else {
                        SelectionKey.OP_READ
                    }
                    key.interestOps(ops)
                }
            }

            if (key.isValid && key.isWritable) {
                while (true) {
                    val nextBuf = session.pendingWrites.peek() ?: break
                    session.channel.write(nextBuf)
                    if (nextBuf.hasRemaining()) break
                    session.pendingWrites.poll()
                }
                if (session.pendingWrites.isEmpty()) {
                    key.interestOps(key.interestOps() and SelectionKey.OP_WRITE.inv())
                }
            }

            if (key.isValid && key.isReadable) {
                readBuffer.clear()
                val bytesRead = session.channel.read(readBuffer)
                if (bytesRead == -1) {
                    logTcpWithInferredDns(session)
                    sendTcpControl(
                        srcIp = session.dstIpBytes,
                        srcPort = session.dstPort,
                        dstIp = session.srcIpBytes,
                        dstPort = session.srcPort,
                        seq = session.mySeq,
                        ack = session.clientNextSeq,
                        flags = TcpHeader.FLAG_FIN or TcpHeader.FLAG_ACK
                    )
                    session.mySeq = (session.mySeq + 1L) and 0xFFFFFFFFL
                    session.resultStatus = "CLOSED_SUCCESS"
                    tcpSessions.remove(session.key)
                    closeTcpSession(session, sendRst = false)
                } else if (bytesRead > 0) {
                    session.lastActiveMs = System.currentTimeMillis()
                    session.bytesReceived += bytesRead
                    if (!session.logged && session.lastActiveMs - session.createdAtMs > 200L) {
                        logTcpWithInferredDns(session)
                    }
                    val packet = IpV4Packet.buildTcpPacket(
                        srcIp = session.dstIpBytes,
                        srcPort = session.dstPort,
                        dstIp = session.srcIpBytes,
                        dstPort = session.srcPort,
                        seqNum = session.mySeq,
                        ackNum = session.clientNextSeq,
                        flags = TcpHeader.FLAG_PSH or TcpHeader.FLAG_ACK,
                        payload = readBuffer.array(),
                        payloadOffset = 0,
                        payloadLength = bytesRead
                    )
                    session.mySeq = (session.mySeq + bytesRead) and 0xFFFFFFFFL
                    writeToTun(packet)
                }
            }
        } catch (_: Exception) {
            if (session.state == TcpState.SYN_SENT) {
                session.resultStatus = "FAILED_CONNECT"
                logTcpWithInferredDns(session)
            } else {
                session.resultStatus = "READ_ERROR"
            }
            tcpSessions.remove(session.key)
            closeTcpSession(session, sendRst = true)
        }
    }

    private fun handleUdpSelection(
        key: SelectionKey,
        session: UdpSession,
        udpReadBuffer: ByteBuffer
    ) {
        if (!key.isReadable) return
        try {
            udpReadBuffer.clear()
            val bytesRead = session.channel.read(udpReadBuffer)
            if (bytesRead <= 0) return

            session.lastActiveMs = System.currentTimeMillis()
            session.bytesReceived += bytesRead
            val payload = udpReadBuffer.array()

            if (session.dstPort == 53) {
                val mappings = DnsParser.parseResponseMappings(payload, 0, bytesRead)
                val now = System.currentTimeMillis()
                for (m in mappings) {
                    dnsCache.put(m.ip, m.domain, m.ttlSeconds)
                    onDnsLearned(
                        DnsMappingEntity(
                            ip = m.ip,
                            domain = m.domain.lowercase(),
                            source = "DNS_ANSWER",
                            lastSeenMs = now
                        )
                    )
                }
            }

            val responsePacket = IpV4Packet.buildUdpPacket(
                srcIp = session.dstIpBytes,
                srcPort = session.dstPort,
                dstIp = session.srcIpBytes,
                dstPort = session.srcPort,
                payload = payload,
                payloadLength = bytesRead
            )
            writeToTun(responsePacket)
        } catch (_: Exception) {
            session.resultStatus = "READ_ERROR"
            udpSessions.remove(session.key)
            flushUdpMetrics(session, force = true)
            closeQuietly(session.channel)
        }
    }

    private fun evictStaleSessions(now: Long) {
        val tcpIter = tcpSessions.entries.iterator()
        while (tcpIter.hasNext()) {
            val session = tcpIter.next().value
            if (!session.logged && now - session.createdAtMs > 2_000L) {
                logTcpWithInferredDns(session)
            }
            if (now - session.lastActiveMs > TCP_IDLE_TIMEOUT_MS) {
                session.resultStatus = "TIMEOUT_IDLE"
                tcpIter.remove()
                closeTcpSession(session, sendRst = false)
            } else {
                flushTcpMetrics(session, force = false)
            }
        }

        val udpIter = udpSessions.entries.iterator()
        while (udpIter.hasNext()) {
            val session = udpIter.next().value
            if (now - session.lastActiveMs > UDP_IDLE_TIMEOUT_MS) {
                session.resultStatus = "CLOSED_SUCCESS"
                udpIter.remove()
                flushUdpMetrics(session, force = true)
                closeQuietly(session.channel)
            } else {
                flushUdpMetrics(session, force = false)
            }
        }
    }

    private fun flushTcpMetrics(session: TcpSession, force: Boolean) {
        val rowId = session.dbRowId
        if (rowId <= 0L) return
        val total = session.bytesSent + session.bytesReceived
        if (!force && total == session.lastFlushedBytes && session.resultStatus == session.lastFlushedResult) return
        session.lastFlushedBytes = total
        session.lastFlushedResult = session.resultStatus
        val duration = (session.lastActiveMs - session.createdAtMs).coerceAtLeast(0L)
        onFlowMetricsUpdated(
            rowId,
            session.bytesSent,
            session.bytesReceived,
            duration,
            session.lastActiveMs,
            session.resultStatus
        )
    }

    private fun flushUdpMetrics(session: UdpSession, force: Boolean) {
        val rowId = session.dbRowId
        if (rowId <= 0L) return
        val total = session.bytesSent + session.bytesReceived
        if (!force && total == session.lastFlushedBytes && session.resultStatus == "ACTIVE") return
        session.lastFlushedBytes = total
        val duration = (session.lastActiveMs - session.createdAtMs).coerceAtLeast(0L)
        onFlowMetricsUpdated(
            rowId,
            session.bytesSent,
            session.bytesReceived,
            duration,
            session.lastActiveMs,
            session.resultStatus
        )
    }

    private fun closeTcpSession(session: TcpSession, sendRst: Boolean) {
        flushTcpMetrics(session, force = true)
        if (sendRst) {
            sendTcpControl(
                srcIp = session.dstIpBytes,
                srcPort = session.dstPort,
                dstIp = session.srcIpBytes,
                dstPort = session.srcPort,
                seq = session.mySeq,
                ack = session.clientNextSeq,
                flags = TcpHeader.FLAG_RST or TcpHeader.FLAG_ACK
            )
        }
        closeQuietly(session.channel)
    }

    private fun sendTcpControl(
        srcIp: ByteArray,
        srcPort: Int,
        dstIp: ByteArray,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int
    ) {
        val packet = IpV4Packet.buildTcpPacket(
            srcIp = srcIp,
            srcPort = srcPort,
            dstIp = dstIp,
            dstPort = dstPort,
            seqNum = seq,
            ackNum = ack,
            flags = flags
        )
        writeToTun(packet)
    }

    private fun writeToTun(packet: ByteArray) {
        synchronized(tunWriteLock) {
            try {
                tunOutput.write(packet)
            } catch (_: Exception) {
            }
        }
    }

    private fun enqueueSelectorAction(action: () -> Unit) {
        pendingSelectorActions.add(action)
        selector.wakeup()
    }

    private fun flowKey(srcIp: String, srcPort: Int, dstIp: String, dstPort: Int): String =
        "$srcIp:$srcPort->$dstIp:$dstPort"

    private fun closeQuietly(channel: AutoCloseable) {
        try {
            channel.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "PacketForwarder"
        private const val TCP_MSS = 1360
        private const val MAX_TCP_SESSIONS = 512
        private const val MAX_UDP_SESSIONS = 512
        private const val TCP_IDLE_TIMEOUT_MS = 120_000L
        private const val UDP_IDLE_TIMEOUT_MS = 60_000L
        private const val CLEANUP_INTERVAL_MS = 10_000L
    }
}
