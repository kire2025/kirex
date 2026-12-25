package com.kirex.netwatch.monitor

import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.kirex.netwatch.BuildConfig

data class DeviceStateSnapshot(
    val screenOn: Boolean,
    val deviceLocked: Boolean,
    val networkType: String,
    val foregroundApp: String?,
    val batteryPct: Int,
    val isCharging: Boolean,
    val batterySaverOn: Boolean
)

class DeviceContextMonitor(private val context: Context) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val usageStatsManager =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

    @Volatile
    private var lastForegroundApp: String? = null

    @Volatile
    private var lastForegroundCheckMs: Long = 0L

    fun snapshot(): DeviceStateSnapshot {
        val screenOn = powerManager.isInteractive
        val locked = keyguardManager.isDeviceLocked
        val netType = resolveUnderlyingNetworkType()
        val fgApp = if (screenOn && !locked) resolveForegroundApp() else null
        val (batteryPct, charging) = readBatteryState()

        return DeviceStateSnapshot(
            screenOn = screenOn,
            deviceLocked = locked,
            networkType = netType,
            foregroundApp = fgApp,
            batteryPct = batteryPct,
            isCharging = charging,
            batterySaverOn = powerManager.isPowerSaveMode
        )
    }

    fun isPrivateDnsActive(): Boolean {
        return try {
            val activeNetwork = connectivityManager.activeNetwork ?: return false
            val linkProps = connectivityManager.getLinkProperties(activeNetwork) ?: return false
            linkProps.isPrivateDnsActive
        } catch (_: Exception) {
            false
        }
    }

    fun resolveUnderlyingNetworkType(): String {
        return try {
            // Inspect active network first; if it's our own VPN, check underlying physical networks
            val active = connectivityManager.activeNetwork
            val activeCaps = active?.let { connectivityManager.getNetworkCapabilities(it) }
            if (activeCaps != null && !activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return transportLabel(activeCaps)
            }

            // Look for an underlying validated internet-capable physical network
            @Suppress("DEPRECATION")
            val allNetworks = connectivityManager.allNetworks
            var fallback: String? = null
            for (net in allNetworks) {
                val caps = connectivityManager.getNetworkCapabilities(net) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                val label = transportLabel(caps)
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    return label
                }
                if (fallback == null) fallback = label
            }
            fallback ?: "NONE"
        } catch (_: Exception) {
            "UNKNOWN"
        }
    }

    private fun transportLabel(caps: NetworkCapabilities): String = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
        else -> "OTHER"
    }

    private fun resolveForegroundApp(): String? {
        if (!NetworkStatsTracker.hasUsageStatsPermission(context)) return null
        val now = System.currentTimeMillis()
        if (now - lastForegroundCheckMs < 2_000L) {
            return lastForegroundApp
        }
        lastForegroundCheckMs = now

        return try {
            val events = usageStatsManager.queryEvents(now - 60_000L, now)
            val event = UsageEvents.Event()
            var latestPkg: String? = lastForegroundApp
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                @Suppress("DEPRECATION")
                val isResume = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                if (isResume && !event.packageName.isNullOrBlank()) {
                    latestPkg = event.packageName
                }
            }
            lastForegroundApp = latestPkg
            latestPkg
        } catch (_: Exception) {
            lastForegroundApp
        }
    }

    fun readBatteryState(): Pair<Int, Boolean> {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            pct to charging
        } catch (_: Exception) {
            -1 to false
        }
    }

    fun buildSessionSettingsSummary(captureMode: String): String {
        val snap = snapshot()
        return buildString {
            append("mode=").append(captureMode)
            append(", netwatch=").append(BuildConfig.VERSION_NAME)
            append(", android=").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")")
            append(", device=").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
            append(", net=").append(snap.networkType)
            append(", private_dns=").append(isPrivateDnsActive())
            append(", battery=").append(snap.batteryPct).append("% (charging=").append(snap.isCharging).append(")")
            append(", battery_saver=").append(snap.batterySaverOn)
            append(", usage_access=").append(NetworkStatsTracker.hasUsageStatsPermission(context))
        }
    }

    fun registerNetworkChangeCallback(onNetworkChanged: (String, DeviceStateSnapshot) -> Unit): NetworkCallbackHandle {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        var lastType = resolveUnderlyingNetworkType()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = checkChange()
            override fun onLost(network: Network) = checkChange()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = checkChange()

            private fun checkChange() {
                val current = resolveUnderlyingNetworkType()
                if (current != lastType) {
                    val prev = lastType
                    lastType = current
                    onNetworkChanged("$prev -> $current", snapshot())
                }
            }
        }

        try {
            connectivityManager.registerNetworkCallback(request, callback)
        } catch (_: Exception) {
        }
        return NetworkCallbackHandle(connectivityManager, callback)
    }

    class NetworkCallbackHandle(
        private val cm: ConnectivityManager,
        private val callback: ConnectivityManager.NetworkCallback
    ) {
        fun unregister() {
            try {
                cm.unregisterNetworkCallback(callback)
            } catch (_: Exception) {
            }
        }
    }
}
