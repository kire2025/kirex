package com.kirex.netwatch.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.kirex.netwatch.attribution.AppResolver
import com.kirex.netwatch.data.AppDatabase
import com.kirex.netwatch.data.ResearchEventEntity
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

/**
 * Foreground monitor that tracks per-app upload/download byte deltas via NetworkStatsManager
 * and microphone recording events via AudioManager—without using VpnService.
 */
class VpnFreeMonitorService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var batterySampleJob: Job? = null
    private var micMonitor: MicActivityMonitor? = null
    private var networkCallbackHandle: DeviceContextMonitor.NetworkCallbackHandle? = null
    private var contextMonitor: DeviceContextMonitor? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMonitoring()
            stopSelf()
            return START_NOT_STICKY
        }

        startMonitoring()
        return START_STICKY
    }

    private fun startMonitoring() {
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

        val db = AppDatabase.getInstance(applicationContext)
        val logDao = db.connectionLogDao()
        val eventDao = db.researchEventDao()
        val appResolver = AppResolver(applicationContext)
        val deviceContextMonitor = DeviceContextMonitor(applicationContext)
        contextMonitor = deviceContextMonitor

        val sessionId = "nof-" + java.time.Instant.now().toString().replace(":", "").take(15)
        _currentSessionId.value = sessionId

        val startSnap = deviceContextMonitor.snapshot()
        val settingsDetails = deviceContextMonitor.buildSessionSettingsSummary("VPN_FREE")
        serviceScope.launch {
            eventDao.insert(
                ResearchEventEntity(
                    timestampMs = System.currentTimeMillis(),
                    eventType = "SESSION_START",
                    label = "VPN-Free capture started",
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

        val tracker = NetworkStatsTracker(
            sessionId = sessionId,
            context = applicationContext,
            appResolver = appResolver,
            deviceContextMonitor = deviceContextMonitor
        )

        _isRunning.value = true
        pollJob = serviceScope.launch {
            tracker.resetBaseline()
            while (isActive && _isRunning.value) {
                delay(NetworkStatsTracker.POLL_INTERVAL_MS)
                val entries = tracker.pollChanges()
                for (entry in entries) {
                    logDao.insert(entry)
                }
            }
        }
    }

    private fun stopMonitoring() {
        val wasRunning = _isRunning.compareAndSet(true, false)
        pollJob?.cancel()
        pollJob = null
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
                            label = "VPN-Free capture stopped",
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
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopMonitoring()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "VPN-Free Monitoring",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Tracks per-app upload/download bytes and mic activity without VpnService"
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
            2,
            Intent(this, VpnFreeMonitorService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Kirex NetWatch (VPN-Free Mode)")
            .setContentText("Logging per-app byte usage & mic activity without VPN")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "netwatch_vpnfree_channel"
        private const val NOTIFICATION_ID = 1002

        const val ACTION_START = "com.kirex.netwatch.VPN_FREE_START"
        const val ACTION_STOP = "com.kirex.netwatch.VPN_FREE_STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _currentSessionId = MutableStateFlow("")
        val currentSessionId: StateFlow<String> = _currentSessionId.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, VpnFreeMonitorService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, VpnFreeMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
