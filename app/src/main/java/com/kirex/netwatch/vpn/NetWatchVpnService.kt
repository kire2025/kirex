package com.kirex.netwatch.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.kirex.netwatch.attribution.AppResolver
import com.kirex.netwatch.data.AppDatabase
import com.kirex.netwatch.data.ResearchEventEntity
import com.kirex.netwatch.monitor.DeviceContextMonitor
import com.kirex.netwatch.monitor.MicActivityMonitor
import com.kirex.netwatch.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream

class NetWatchVpnService : VpnService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var vpnInterface: ParcelFileDescriptor? = null
    private var forwarder: PacketForwarder? = null
    private var micMonitor: MicActivityMonitor? = null
    private var networkCallbackHandle: DeviceContextMonitor.NetworkCallbackHandle? = null
    private var batterySampleJob: Job? = null
    private var contextMonitor: DeviceContextMonitor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
            return START_NOT_STICKY
        }

        startCapture()
        return START_STICKY
    }

    private fun startCapture() {
        if (_isRunning.value) return

        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val tunFd = try {
            Builder()
                .setSession("Kirex NetWatch")
                .setMtu(1500)
                .addAddress("10.10.0.2", 32)
                .addRoute("0.0.0.0", 0)
                // Capture IPv6 so IpV6Fallback forces immediate Happy Eyeballs IPv4 fallback (no IPv6 bypass)
                .addAddress("fd00:10:10::2", 128)
                .addRoute("::", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .addDisallowedApplication(packageName)
                .establish()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to establish VpnService interface", e)
            null
        }

        if (tunFd == null) {
            stopSelf()
            return
        }

        vpnInterface = tunFd
        val db = AppDatabase.getInstance(applicationContext)
        val logDao = db.connectionLogDao()
        val eventDao = db.researchEventDao()
        val dnsDao = db.dnsMappingDao()
        val appResolver = AppResolver(applicationContext)
        val deviceContextMonitor = DeviceContextMonitor(applicationContext)
        contextMonitor = deviceContextMonitor

        val sessionId = "vpn-" + java.time.Instant.now().toString().replace(":", "").take(15)
        _currentSessionId.value = sessionId

        val startSnap = deviceContextMonitor.snapshot()
        val settingsDetails = deviceContextMonitor.buildSessionSettingsSummary("FULL_VPN")
        serviceScope.launch {
            eventDao.insert(
                ResearchEventEntity(
                    timestampMs = System.currentTimeMillis(),
                    eventType = "SESSION_START",
                    label = "Full VPN capture started",
                    details = settingsDetails,
                    screenOn = startSnap.screenOn,
                    deviceLocked = startSnap.deviceLocked
                )
            )
        }

        networkCallbackHandle = deviceContextMonitor.registerNetworkChangeCallback { transition, snap ->
            serviceScope.launch {
                eventDao.insert(
                    ResearchEventEntity(
                        timestampMs = System.currentTimeMillis(),
                        eventType = "NET_CHANGE",
                        label = "Network changed: $transition",
                        details = "battery=${snap.batteryPct}% (charging=${snap.isCharging})",
                        screenOn = snap.screenOn,
                        deviceLocked = snap.deviceLocked
                    )
                )
            }
        }

        batterySampleJob = serviceScope.launch {
            while (isActive) {
                delay(10 * 60_000L)
                val snap = deviceContextMonitor.snapshot()
                eventDao.insert(
                    ResearchEventEntity(
                        timestampMs = System.currentTimeMillis(),
                        eventType = "BATTERY_SAMPLE",
                        label = "Battery: ${snap.batteryPct}%",
                        details = "charging=${snap.isCharging}, saver=${snap.batterySaverOn}, net=${snap.networkType}",
                        screenOn = snap.screenOn,
                        deviceLocked = snap.deviceLocked
                    )
                )
            }
        }

        val micActivityMonitor = MicActivityMonitor(
            context = applicationContext,
            deviceContextMonitor = deviceContextMonitor,
            onEvent = { event ->
                serviceScope.launch {
                    eventDao.insert(event)
                }
            }
        )
        micMonitor = micActivityMonitor
        micActivityMonitor.start()

        val initialDns = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            dnsDao.getRecentMappings(4096)
        }

        val packetForwarder = PacketForwarder(
            sessionId = sessionId,
            vpnService = this,
            tunInput = FileInputStream(tunFd.fileDescriptor),
            tunOutput = FileOutputStream(tunFd.fileDescriptor),
            appResolver = appResolver,
            deviceContextMonitor = deviceContextMonitor,
            initialDnsMappings = initialDns,
            onDnsLearned = { mapping ->
                serviceScope.launch {
                    dnsDao.upsert(mapping)
                }
            },
            onConnectionLogged = { entry, onInserted ->
                serviceScope.launch {
                    val rowId = logDao.insert(entry)
                    onInserted(rowId)
                }
            },
            onFlowMetricsUpdated = { rowId, bytesSent, bytesReceived, durationMs, endMs, result ->
                serviceScope.launch {
                    logDao.updateMetrics(rowId, bytesSent, bytesReceived, durationMs, endMs, result)
                }
            }
        )
        forwarder = packetForwarder
        packetForwarder.start()
        _isRunning.value = true
    }

    private fun stopCapture() {
        val wasRunning = _isRunning.compareAndSet(true, false)
        batterySampleJob?.cancel()
        batterySampleJob = null
        networkCallbackHandle?.unregister()
        networkCallbackHandle = null

        if (wasRunning) {
            val snap = contextMonitor?.snapshot()
            val eventDao = AppDatabase.getInstance(applicationContext).researchEventDao()
            if (snap != null) {
                serviceScope.launch {
                    eventDao.insert(
                        ResearchEventEntity(
                            timestampMs = System.currentTimeMillis(),
                            eventType = "SESSION_STOP",
                            label = "Full VPN capture stopped",
                            details = "battery=${snap.batteryPct}% (charging=${snap.isCharging}), net=${snap.networkType}",
                            screenOn = snap.screenOn,
                            deviceLocked = snap.deviceLocked
                        )
                    )
                }
            }
        }

        micMonitor?.stop()
        micMonitor = null

        forwarder?.stop()
        forwarder = null

        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onRevoke() {
        stopCapture()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopCapture()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Network Monitoring",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent status while Kirex NetWatch logs outgoing connections and mic activity"
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, NetWatchVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Kirex NetWatch active")
            .setContentText("Logging connections, byte counts & mic activity locally")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .build()
    }

    companion object {
        private const val TAG = "NetWatchVpnService"
        private const val CHANNEL_ID = "netwatch_vpn_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.kirex.netwatch.ACTION_START"
        const val ACTION_STOP = "com.kirex.netwatch.ACTION_STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _currentSessionId = MutableStateFlow("")
        val currentSessionId: StateFlow<String> = _currentSessionId.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, NetWatchVpnService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, NetWatchVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
