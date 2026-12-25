package com.kirex.netwatch.monitor

import android.app.KeyguardManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager

data class DeviceStateSnapshot(
    val screenOn: Boolean,
    val deviceLocked: Boolean
)

class DeviceContextMonitor(context: Context) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun snapshot(): DeviceStateSnapshot {
        return DeviceStateSnapshot(
            screenOn = powerManager.isInteractive,
            deviceLocked = keyguardManager.isDeviceLocked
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
}
