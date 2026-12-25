package com.kirex.netwatch.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import com.kirex.netwatch.monitor.NetworkStatsTracker
import com.kirex.netwatch.monitor.VpnFreeMonitorService
import com.kirex.netwatch.vpn.NetWatchVpnService
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var pendingExportFormat: ExportFormat = ExportFormat.CSV

    private var pendingStartVpnFree: Boolean = false

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                VpnFreeMonitorService.stop(this)
                NetWatchVpnService.start(this)
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (pendingStartVpnFree) {
                pendingStartVpnFree = false
                startVpnFreeInternal()
            } else {
                requestVpnAndStart()
            }
        }

    private val usageAccessLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            viewModel.refreshDeviceChecks()
            if (NetworkStatsTracker.hasUsageStatsPermission(this)) {
                NetWatchVpnService.stop(this)
                VpnFreeMonitorService.start(this)
            }
        }

    private var pendingScreenshotCallback: ((Uri?) -> Unit)? = null

    private val pickScreenshotLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            pendingScreenshotCallback?.invoke(uri)
            pendingScreenshotCallback = null
        }

    private val createDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            if (uri != null) {
                viewModel.exportLogs(uri, pendingExportFormat)
            }
        }

    private val NetWatchDarkColors = darkColorScheme(
        primary = Color(0xFF38BDF8),
        onPrimary = Color(0xFF082F49),
        secondary = Color(0xFF22C55E),
        background = Color(0xFF0B1120),
        surface = Color(0xFF0F172A),
        surfaceVariant = Color(0xFF1E293B),
        surfaceContainerHigh = Color(0xFF162032),
        onBackground = Color(0xFFF1F5F9),
        onSurface = Color(0xFFF1F5F9),
        onSurfaceVariant = Color(0xFF94A3B8)
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = NetWatchDarkColors) {
                NetWatchScreen(
                    viewModel = viewModel,
                    onStartVpnCapture = { startCaptureFlow(vpnFree = false) },
                    onStartVpnFreeCapture = { startCaptureFlow(vpnFree = true) },
                    onStopCapture = {
                        NetWatchVpnService.stop(this)
                        VpnFreeMonitorService.stop(this)
                    },
                    onPickScreenshot = { callback ->
                        pendingScreenshotCallback = callback
                        pickScreenshotLauncher.launch("image/*")
                    },
                    onRequestExport = ::launchExportPicker
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshDeviceChecks()
    }

    private fun startCaptureFlow(vpnFree: Boolean) {
        pendingStartVpnFree = vpnFree
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        if (vpnFree) {
            startVpnFreeInternal()
        } else {
            requestVpnAndStart()
        }
    }

    private fun startVpnFreeInternal() {
        if (!NetworkStatsTracker.hasUsageStatsPermission(this)) {
            usageAccessLauncher.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            return
        }
        NetWatchVpnService.stop(this)
        VpnFreeMonitorService.start(this)
    }

    private fun requestVpnAndStart() {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            VpnFreeMonitorService.stop(this)
            NetWatchVpnService.start(this)
        }
    }

    private fun launchExportPicker(format: ExportFormat) {
        pendingExportFormat = format
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
            .withZone(ZoneOffset.UTC)
            .format(Instant.now())
        val fileName = "kirex_netwatch_${stamp}.${format.extension}"
        createDocumentLauncher.launch(fileName)
    }
}
