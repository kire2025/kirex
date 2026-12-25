package com.kirex.netwatch.vpn

import android.net.VpnService
import android.util.Log
import com.kirex.netwatch.attribution.AppIdentity
import com.kirex.netwatch.attribution.AppResolver
import com.kirex.netwatch.data.ConnectionLogEntity
import com.kirex.netwatch.packet.DnsCache
import com.kirex.netwatch.packet.DnsParser
import com.kirex.netwatch.packet.HttpHostParser
import com.kirex.netwatch.packet.IpV4Packet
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Passive user-space IPv4 TCP/UDP forwarder for Android VpnService.
 * Forwards traffic via protected sockets while extracting app UID, DNS queries/responses,
 * TLS SNI hostnames, and HTTP Host headers.
 */
class PacketForwarder(
    private val vpnService: VpnService,
    private val tunInput: FileInputStream,
    private val tunOutput: FileOutputStream,
    private val appResolver: AppResolver,
    private val onConnectionLogged: (ConnectionLogEntity) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val tunWriteLock = Any()
    private val dnsCache = DnsCache()

    private val selector: Selector = Selector.open()
    private val tcpSessions = ConcurrentHashMap<String, TcpSession>()
    private val udpSessions = ConcurrentHashMap<String, UdpSession>()
    private val pendingSelectorActions = ConcurrentLinkedQueue<() -> Unit>()

    private var readerThread: Thread? = null
    private var selectorThread: Thread? = null

    private enum class TcpState { SYN_SENT, ESTABLISHED, CLOSING }

    private class TcpSession(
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
        val pendingWrites: ConcurrentLinkedQueue<ByteBuffer> = ConcurrentLinkedQueue()
    )

    private class UdpSession(
        val key: String,
        val srcIpBytes: ByteArray,
        val dstIpBytes: ByteArray,
        val srcIp: String,
        val dstIp: String,
        val srcPort: Int,
        val dstPort: Int,
        val app: AppIdentity,
        val channel: DatagramChannel,
        @Volatile var lastActiveMs: Long = System.currentTimeMillis()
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

        tcpSessions.values.forEach { closeQuietly(it.channel) }
        udpSessions.values.forEach { closeQuietly(it.channel) }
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
            tcpSessions.remove(key)?.let { closeTcpSession(it, sendRst = false) }
            return
        }

        if (tcp.isSyn && !tcp.isAck) {
            // Tear down any stale session reusing the same 4-tuple
            tcpSessions.remove(key)?.let { closeTcpSession(it, sendRst = false) }
            openTcpSession(key, ip, tcp)
            return
        }

        val session = tcpSessions[key]
        if (session == null) {
            // Unknown active TCP flow -> send RST so the app cleanly re-establishes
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
            ensureTcpLogged(session, domain = dnsCache.get(session.dstIp), source = if (dnsCache.get(session.dstIp) != null) "DNS_CACHE" else "RAW_IP")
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
            tcpSessions.remove(key)
            closeTcpSession(session, sendRst = false)
            return
        }

        if (tcp.payloadLength > 0 && session.state == TcpState.ESTABLISHED) {
            if (tcp.seqNum != session.clientNextSeq) {
                // Retransmission or out-of-order segment: re-ACK expected sequence number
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

            if (!session.logged) {
                inspectAndLogTcpPayload(session, buffer, tcp.payloadOffset, tcp.payloadLength)
            }

            val payloadCopy = buffer.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength)
            session.clientNextSeq = (session.clientNextSeq + tcp.payloadLength) and 0xFFFFFFFFL

            // Immediately ACK client payload so TCP flow stays responsive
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

        // Resolve app UID immediately while the local socket is active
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
            } catch (e: Exception) {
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
            ensureTcpLogged(session, domain = sni, source = "TLS_SNI")
            return
        }

        val httpHost = HttpHostParser.extractHost(buffer, offset, length)
        if (httpHost != null) {
            ensureTcpLogged(session, domain = httpHost, source = "HTTP_HOST")
            return
        }

        val cachedDomain = dnsCache.get(session.dstIp)
        ensureTcpLogged(
            session = session,
            domain = cachedDomain,
            source = if (cachedDomain != null) "DNS_CACHE" else "RAW_IP"
        )
    }

    private fun ensureTcpLogged(session: TcpSession, domain: String?, source: String) {
        if (session.logged) return
        session.logged = true
        onConnectionLogged(
            ConnectionLogEntity(
                timestampMs = session.createdAtMs,
                uid = session.app.uid,
                appName = session.app.appName,
                packageName = session.app.packageName,
                protocol = "TCP",
                domain = domain,
                destinationIp = session.dstIp,
                destinationPort = session.dstPort,
                sourcePort = session.srcPort,
                detectionSource = source
            )
        )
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
            } catch (e: Exception) {
                closeQuietly(channel)
                return
            }

            val created = UdpSession(
                key = key,
                srcIpBytes = ip.sourceIpBytes,
                dstIpBytes = ip.destIpBytes,
                srcIp = ip.sourceIp,
                dstIp = ip.destIp,
                srcPort = udp.sourcePort,
                dstPort = udp.destPort,
                app = app,
                channel = channel,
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

        if (isDns && queriedDomain != null) {
            onConnectionLogged(
                ConnectionLogEntity(
                    timestampMs = now,
                    uid = session.app.uid,
                    appName = session.app.appName,
                    packageName = session.app.packageName,
                    protocol = "DNS",
                    domain = queriedDomain,
                    destinationIp = session.dstIp,
                    destinationPort = session.dstPort,
                    sourcePort = session.srcPort,
                    detectionSource = "DNS_QUERY"
                )
            )
        } else if (isNewFlow && !isDns) {
            val cachedDomain = dnsCache.get(session.dstIp)
            onConnectionLogged(
                ConnectionLogEntity(
                    timestampMs = now,
                    uid = session.app.uid,
                    appName = session.app.appName,
                    packageName = session.app.packageName,
                    protocol = "UDP",
                    domain = cachedDomain,
                    destinationIp = session.dstIp,
                    destinationPort = session.dstPort,
                    sourcePort = session.srcPort,
                    detectionSource = if (cachedDomain != null) "DNS_CACHE" else "RAW_IP"
                )
            )
        }

        try {
            val payloadBuffer = ByteBuffer.wrap(buffer, udp.payloadOffset, udp.payloadLength)
            session.channel.write(payloadBuffer)
        } catch (_: Exception) {
            udpSessions.remove(key)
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
                    // Remote server closed connection
                    ensureTcpLogged(
                        session = session,
                        domain = dnsCache.get(session.dstIp),
                        source = if (dnsCache.get(session.dstIp) != null) "DNS_CACHE" else "RAW_IP"
                    )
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
                    tcpSessions.remove(session.key)
                    closeTcpSession(session, sendRst = false)
                } else if (bytesRead > 0) {
                    session.lastActiveMs = System.currentTimeMillis()
                    // For server-speaks-first protocols (SSH/SMTP), ensure the connection is logged
                    if (!session.logged && session.lastActiveMs - session.createdAtMs > 200L) {
                        val cached = dnsCache.get(session.dstIp)
                        ensureTcpLogged(session, cached, if (cached != null) "DNS_CACHE" else "RAW_IP")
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
            val payload = udpReadBuffer.array()

            if (session.dstPort == 53) {
                val mappings = DnsParser.parseResponseMappings(payload, 0, bytesRead)
                for (m in mappings) {
                    dnsCache.put(m.ip, m.domain, m.ttlSeconds)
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
            udpSessions.remove(session.key)
            closeQuietly(session.channel)
        }
    }

    private fun evictStaleSessions(now: Long) {
        val tcpIter = tcpSessions.entries.iterator()
        while (tcpIter.hasNext()) {
            val session = tcpIter.next().value
            if (!session.logged && now - session.createdAtMs > 2_000L) {
                val cached = dnsCache.get(session.dstIp)
                ensureTcpLogged(session, cached, if (cached != null) "DNS_CACHE" else "RAW_IP")
            }
            if (now - session.lastActiveMs > TCP_IDLE_TIMEOUT_MS) {
                tcpIter.remove()
                closeTcpSession(session, sendRst = false)
            }
        }

        val udpIter = udpSessions.entries.iterator()
        while (udpIter.hasNext()) {
            val session = udpIter.next().value
            if (now - session.lastActiveMs > UDP_IDLE_TIMEOUT_MS) {
                udpIter.remove()
                closeQuietly(session.channel)
            }
        }
    }

    private fun closeTcpSession(session: TcpSession, sendRst: Boolean) {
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
