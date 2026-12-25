package com.kirex.netwatch.monitor

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import android.os.Process
import com.kirex.netwatch.attribution.AppResolver
import com.kirex.netwatch.data.ConnectionLogEntity

data class NetUsageSample(
    val uid: Int,
    val transport: String, // "WIFI" or "CELL"
    val isForeground: Boolean,
    val txBytes: Long,
    val rxBytes: Long
)

data class NetUsageDelta(
    val uid: Int,
    val transport: String,
    val isForeground: Boolean,
    val deltaTxBytes: Long,
    val deltaRxBytes: Long
)

/**
 * Pure-Kotlin delta calculator over cumulative NetworkStatsManager counters.
 * First snapshot establishes a baseline (returns empty); subsequent polls emit
 * only positive byte increments per (uid, transport, foreground/background).
 */
class NetStatsDeltaCalculator {
    private data class Key(val uid: Int, val transport: String, val isForeground: Boolean)
    private data class Totals(val tx: Long, val rx: Long)

    private var baselineInitialized = false
    private val lastTotals = HashMap<Key, Totals>()

    fun computeDeltas(samples: List<NetUsageSample>): List<NetUsageDelta> {
        // Aggregate buckets sharing the same (uid, transport, isForeground)
        val aggregated = HashMap<Key, Totals>()
        for (sample in samples) {
            if (sample.uid < 0) continue
            val key = Key(sample.uid, sample.transport, sample.isForeground)
            val prev = aggregated[key]
            aggregated[key] = if (prev == null) {
                Totals(sample.txBytes, sample.rxBytes)
            } else {
                Totals(prev.tx + sample.txBytes, prev.rx + sample.rxBytes)
            }
        }

        if (!baselineInitialized) {
            lastTotals.clear()
            lastTotals.putAll(aggregated)
            baselineInitialized = true
            return emptyList()
        }

        val deltas = mutableListOf<NetUsageDelta>()
        for ((key, current) in aggregated) {
            val previous = lastTotals[key]
            val deltaTx = if (previous == null) current.tx else (current.tx - previous.tx).coerceAtLeast(0L)
            val deltaRx = if (previous == null) current.rx else (current.rx - previous.rx).coerceAtLeast(0L)
            lastTotals[key] = current

            if (deltaTx > 0L || deltaRx > 0L) {
                deltas.add(
                    NetUsageDelta(
                        uid = key.uid,
                        transport = key.transport,
                        isForeground = key.isForeground,
                        deltaTxBytes = deltaTx,
                        deltaRxBytes = deltaRx
                    )
                )
            }
        }
        return deltas
    }

    fun reset() {
        baselineInitialized = false
        lastTotals.clear()
    }
}

import java.util.UUID

/**
 * Polls Android's NetworkStatsManager to attribute per-app upload/download byte spikes
 * without requiring VpnService (useful when apps block VPNs or another VPN is active).
 */
class NetworkStatsTracker(
    private val sessionId: String,
    private val context: Context,
    private val appResolver: AppResolver,
    private val deviceContextMonitor: DeviceContextMonitor
) {
    private val networkStatsManager =
        context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
    private val deltaCalculator = NetStatsDeltaCalculator()
    private val sessionStartMs = System.currentTimeMillis() - 60_000L

    fun resetBaseline() {
        deltaCalculator.reset()
        pollChanges() // Prime baseline immediately
    }

    fun pollChanges(): List<ConnectionLogEntity> {
        if (!hasUsageStatsPermission(context)) return emptyList()

        val now = System.currentTimeMillis()
        val samples = mutableListOf<NetUsageSample>()

        collectTransportSamples(NetworkCapabilities.TRANSPORT_WIFI, "WIFI", sessionStartMs, now, samples)
        collectTransportSamples(NetworkCapabilities.TRANSPORT_CELLULAR, "CELL", sessionStartMs, now, samples)

        val deltas = deltaCalculator.computeDeltas(samples)
        if (deltas.isEmpty()) return emptyList()

        val state = deviceContextMonitor.snapshot()
        return deltas.map { delta ->
            val app = appResolver.resolveUid(delta.uid)
            val fgLabel = if (delta.isForeground) "Foreground" else "Background"
            val transportLabel = if (delta.transport == "WIFI") "Wi-Fi" else "Cellular"
            val networkType = if (delta.transport == "WIFI") "WIFI" else "CELLULAR"
            ConnectionLogEntity(
                connectionId = UUID.randomUUID().toString().replace("-", "").take(12),
                sessionId = sessionId,
                timestampMs = (now - POLL_INTERVAL_MS).coerceAtLeast(0L),
                endTimestampMs = now,
                uid = app.uid,
                appName = app.appName,
                packageName = app.packageName,
                appVersion = app.appVersion,
                protocol = "NETSTATS",
                domain = "$transportLabel · $fgLabel",
                domainInferred = false,
                destinationIp = "No-VPN",
                destinationPort = 0,
                sourcePort = 0,
                detectionSource = "VPN_FREE_${delta.transport}",
                connectionResult = "NO_VPN_POLL",
                bytesSent = delta.deltaTxBytes,
                bytesReceived = delta.deltaRxBytes,
                durationMs = POLL_INTERVAL_MS,
                networkType = networkType,
                screenOn = state.screenOn,
                deviceLocked = state.deviceLocked,
                foregroundApp = state.foregroundApp,
                batteryPct = state.batteryPct
            )
        }
    }

    private fun collectTransportSamples(
        transportType: Int,
        transportLabel: String,
        startTimeMs: Long,
        endTimeMs: Long,
        out: MutableList<NetUsageSample>
    ) {
        try {
            val stats = networkStatsManager.querySummary(transportType, null, startTimeMs, endTimeMs)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                if (bucket.txBytes <= 0L && bucket.rxBytes <= 0L) continue
                val isFg = bucket.state == NetworkStats.Bucket.STATE_FOREGROUND
                out.add(
                    NetUsageSample(
                        uid = bucket.uid,
                        transport = transportLabel,
                        isForeground = isFg,
                        txBytes = bucket.txBytes,
                        rxBytes = bucket.rxBytes
                    )
                )
            }
            stats.close()
        } catch (_: SecurityException) {
            // Usage Access permission revoked
        } catch (_: Exception) {
        }
    }

    companion object {
        const val POLL_INTERVAL_MS = 15_000L

        fun hasUsageStatsPermission(context: Context): Boolean {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
