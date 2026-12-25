package com.kirex.netwatch.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kirex.netwatch.BuildConfig
import com.kirex.netwatch.attribution.TrackerClassification
import com.kirex.netwatch.data.AppSummary
import com.kirex.netwatch.data.ConnectionLogEntity
import com.kirex.netwatch.data.ExperimentTrialEntity
import com.kirex.netwatch.data.LogStats
import com.kirex.netwatch.data.RepeatedConnectionAlert
import com.kirex.netwatch.data.ResearchEventEntity
import com.kirex.netwatch.data.SessionSummary
import com.kirex.netwatch.updater.ReleaseUpdateInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
private val DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetWatchScreen(
    viewModel: MainViewModel,
    onStartVpnCapture: () -> Unit,
    onStartVpnFreeCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onPickScreenshot: ((Uri?) -> Unit) -> Unit,
    onRequestExport: (ExportFormat) -> Unit
) {
    val isVpnCapturing by viewModel.isVpnCapturing.collectAsStateWithLifecycle()
    val isVpnFreeCapturing by viewModel.isVpnFreeCapturing.collectAsStateWithLifecycle()
    val isCapturing = isVpnCapturing || isVpnFreeCapturing
    val isMicActive by viewModel.isMicActive.collectAsStateWithLifecycle()
    val hasUsageStatsPermission by viewModel.hasUsageStatsPermission.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val micEventCount by viewModel.micEventCount.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val appSummaries by viewModel.appSummaries.collectAsStateWithLifecycle()
    val repeatedAlerts by viewModel.repeatedAlerts.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val sessionComparison by viewModel.sessionComparison.collectAsStateWithLifecycle()
    val researchEvents by viewModel.researchEvents.collectAsStateWithLifecycle()
    val experimentTrials by viewModel.experimentTrials.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedProtocol by viewModel.selectedProtocol.collectAsStateWithLifecycle()
    val trackersOnly by viewModel.trackersOnly.collectAsStateWithLifecycle()
    val screenOffOnly by viewModel.screenOffOnly.collectAsStateWithLifecycle()
    val privateDnsActive by viewModel.privateDnsActive.collectAsStateWithLifecycle()
    val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
    val isCheckingUpdate by viewModel.isCheckingUpdate.collectAsStateWithLifecycle()
    val updateProgress by viewModel.updateDownloadProgress.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showExportMenu by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showMarkerDialog by remember { mutableStateOf(false) }
    var dismissPrivateDnsBanner by remember { mutableStateOf(false) }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeStatusMessage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Kirex NetWatch", fontWeight = FontWeight.Bold)
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} · Research Lab",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showMarkerDialog = true }) {
                        Icon(Icons.Default.Flag, contentDescription = "Add experiment marker")
                    }
                    IconButton(
                        onClick = { viewModel.checkForUpdates(silent = false) },
                        enabled = !isCheckingUpdate
                    ) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = "Check for updates")
                    }
                    Box {
                        IconButton(onClick = { showExportMenu = true }) {
                            Icon(Icons.Default.Download, contentDescription = "Export logs")
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Export Experiment ZIP (All + Screenshots)") },
                                onClick = {
                                    showExportMenu = false
                                    onRequestExport(ExportFormat.ZIP)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export Timeline CSV") },
                                onClick = {
                                    showExportMenu = false
                                    onRequestExport(ExportFormat.CSV)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export Full JSON Bundle") },
                                onClick = {
                                    showExportMenu = false
                                    onRequestExport(ExportFormat.JSON)
                                }
                            )
                        }
                    }
                    IconButton(onClick = { showClearDialog = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Clear all logs")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp)
        ) {
            availableUpdate?.let { update ->
                UpdateAvailableBanner(
                    update = update,
                    progress = updateProgress,
                    onInstallClick = viewModel::downloadAndInstallUpdate
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (privateDnsActive && !dismissPrivateDnsBanner) {
                PrivateDnsWarningBanner(onDismiss = { dismissPrivateDnsBanner = true })
                Spacer(modifier = Modifier.height(8.dp))
            }

            CaptureControlCard(
                isVpnCapturing = isVpnCapturing,
                isVpnFreeCapturing = isVpnFreeCapturing,
                hasUsageStatsPermission = hasUsageStatsPermission,
                isMicActive = isMicActive,
                stats = stats,
                micEventCount = micEventCount,
                onStartVpn = {
                    viewModel.refreshDeviceChecks()
                    onStartVpnCapture()
                },
                onStartVpnFree = {
                    viewModel.refreshDeviceChecks()
                    onStartVpnFreeCapture()
                },
                onStop = onStopCapture
            )

            Spacer(modifier = Modifier.height(8.dp))

            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Timeline") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Insights") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Lab (${experimentTrials.size})") }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            when (selectedTab) {
                0 -> TimelineTab(
                    isCapturing = isCapturing,
                    logs = logs,
                    searchQuery = searchQuery,
                    selectedProtocol = selectedProtocol,
                    trackersOnly = trackersOnly,
                    screenOffOnly = screenOffOnly,
                    onSearchChange = viewModel::updateSearchQuery,
                    onProtocolSelect = viewModel::selectProtocol,
                    onToggleTrackersOnly = viewModel::toggleTrackersOnly,
                    onToggleScreenOffOnly = viewModel::toggleScreenOffOnly
                )

                1 -> InsightsTab(
                    summaries = appSummaries,
                    alerts = repeatedAlerts,
                    sessions = sessions,
                    comparison = sessionComparison,
                    onCompareSessions = viewModel::compareSessions,
                    onClearComparison = viewModel::clearSessionComparison,
                    onFilterByApp = { pkg ->
                        viewModel.updateSearchQuery(pkg)
                        selectedTab = 0
                    }
                )

                2 -> ExperimentLabTab(
                    trials = experimentTrials,
                    events = researchEvents,
                    onAssignRandomTrial = { viewModel.createRandomBlindedTrial(includeCoLocation = true) },
                    onLogTrialPhase = viewModel::logTrialPhase,
                    onPickScreenshot = onPickScreenshot,
                    onQuickMarker = { label -> viewModel.addExperimentMarker(label) },
                    onOpenCustomMarker = { showMarkerDialog = true }
                )
            }
        }
    }

    if (showMarkerDialog) {
        ExperimentMarkerDialog(
            onDismiss = { showMarkerDialog = false },
            onSave = { label, details ->
                showMarkerDialog = false
                viewModel.addExperimentMarker(label, details)
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear all data?") },
            text = { Text("This deletes all recorded connections, DNS history, mic events, and experiment trials from this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        viewModel.clearAllData()
                    }
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun UpdateAvailableBanner(
    update: ReleaseUpdateInfo,
    progress: Float?,
    onInstallClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E3A5F))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Update available: v${update.versionName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Signed APK verified with SHA-256",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFBAE6FD)
                    )
                }
                Button(
                    onClick = onInstallClick,
                    enabled = progress == null
                ) {
                    Text(if (progress == null) "Update" else "${(progress * 100).toInt()}%")
                }
            }
            if (progress != null) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun PrivateDnsWarningBanner(onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF422006))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Private DNS is ON — TLS/QUIC SNI still works, but disable Private DNS during tests to also capture UDP/53 DNS answers.",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFFDE68A),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color(0xFFFDE68A))
            }
        }
    }
}

@Composable
private fun CaptureControlCard(
    isVpnCapturing: Boolean,
    isVpnFreeCapturing: Boolean,
    hasUsageStatsPermission: Boolean,
    isMicActive: Boolean,
    stats: LogStats,
    micEventCount: Int,
    onStartVpn: () -> Unit,
    onStartVpnFree: () -> Unit,
    onStop: () -> Unit
) {
    val isCapturing = isVpnCapturing || isVpnFreeCapturing
    val statusText = when {
        isVpnCapturing -> "Full VPN Mode Active"
        isVpnFreeCapturing -> "VPN-Free Mode Active (UsageStats)"
        else -> "Capture Stopped"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isVpnCapturing -> Color(0xFF22C55E)
                                        isVpnFreeCapturing -> Color(0xFF38BDF8)
                                        else -> Color(0xFF94A3B8)
                                    }
                                )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (isMicActive) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isMicActive) "MIC RECORDING ACTIVE" else "Mic idle",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isMicActive) FontWeight.Bold else FontWeight.Normal,
                            color = if (isMicActive) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isCapturing) {
                    Button(
                        onClick = onStop,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stop")
                    }
                }
            }

            if (!isCapturing) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onStartVpn,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Full VPN", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onStartVpnFree,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (hasUsageStatsPermission) "VPN-Free" else "VPN-Free (Grant)",
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StatItem(label = "Flows", value = stats.totalConnections.toString())
                StatItem(
                    label = "Trackers",
                    value = stats.trackerConnections.toString(),
                    highlightColor = if (stats.trackerConnections > 0) Color(0xFFF59E0B) else null
                )
                StatItem(label = "Uploaded", value = formatBytes(stats.totalBytesSent))
                StatItem(
                    label = "Mic Hits",
                    value = micEventCount.toString(),
                    highlightColor = if (micEventCount > 0) Color(0xFFEF4444) else null
                )
            }
        }
    }
}

@Composable
private fun StatItem(label: String, value: String, highlightColor: Color? = null) {
    Column {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = highlightColor ?: MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TimelineTab(
    isCapturing: Boolean,
    logs: List<ConnectionLogEntity>,
    searchQuery: String,
    selectedProtocol: String,
    trackersOnly: Boolean,
    screenOffOnly: Boolean,
    onSearchChange: (String) -> Unit,
    onProtocolSelect: (String) -> Unit,
    onToggleTrackersOnly: () -> Unit,
    onToggleScreenOffOnly: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Filter app, domain, tracker, or IP...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear filter")
                    }
                }
            }
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("ALL", "TCP", "UDP", "DNS", "NETSTATS").forEach { proto ->
                FilterChip(
                    selected = selectedProtocol == proto,
                    onClick = { onProtocolSelect(proto) },
                    label = { Text(proto) }
                )
            }
            FilterChip(
                selected = trackersOnly,
                onClick = onToggleTrackersOnly,
                label = { Text("Trackers") }
            )
            FilterChip(
                selected = screenOffOnly,
                onClick = onToggleScreenOffOnly,
                label = { Text("Screen-Off") }
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isCapturing) {
                        "Listening for connections...\nOpen an app or lock your screen to catch background activity."
                    } else {
                        "No matching records yet.\nTap Full VPN or VPN-Free to begin logging."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(logs, key = { it.id }) { entry ->
                    ConnectionLogCard(entry)
                }
            }
        }
    }
}

@Composable
private fun ConnectionLogCard(entry: ConnectionLogEntity) {
    val instant = remember(entry.timestampMs) { Instant.ofEpochMilli(entry.timestampMs) }
    val timeText = remember(entry.timestampMs) { TIME_FORMATTER.format(instant) }
    val dateText = remember(entry.timestampMs) { DATE_FORMATTER.format(instant) }
    val isTracker = entry.trackerCategory != TrackerClassification.CATEGORY_NORMAL
    val isBackground = !entry.screenOn || entry.deviceLocked

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isTracker) Color(0xFF2B1F16) else MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.appName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (entry.appVersion.isNotBlank()) {
                            "${entry.packageName} · v${entry.appVersion}"
                        } else {
                            entry.packageName
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (entry.batteryPct >= 0) "$dateText · ${entry.batteryPct}%" else dateText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            val displayHost = entry.domain ?: entry.destinationIp
            Text(
                text = if (entry.domainInferred && entry.domain != null) "$displayHost (inferred)" else displayHost,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = if (isTracker) Color(0xFFFBBF24) else MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "${entry.destinationIp}:${entry.destinationPort} · ↑${formatBytes(entry.bytesSent)} ↓${formatBytes(entry.bytesReceived)}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallBadge(text = entry.protocol, containerColor = protocolColor(entry.protocol))
                SmallBadge(text = entry.detectionSource, containerColor = Color(0xFF334155))
                if (entry.networkType != "UNKNOWN") {
                    SmallBadge(text = entry.networkType, containerColor = Color(0xFF1D4ED8))
                }
                if (entry.connectionResult != "ACTIVE" && entry.connectionResult != "ESTABLISHED" && entry.connectionResult != "SENT") {
                    SmallBadge(
                        text = entry.connectionResult,
                        containerColor = if (entry.connectionResult.contains("FAIL") || entry.connectionResult.contains("ERROR") || entry.connectionResult.contains("RESET")) {
                            Color(0xFFB91C1C)
                        } else {
                            Color(0xFF475569)
                        }
                    )
                }
                if (isTracker) {
                    SmallBadge(
                        text = entry.trackerOwner ?: entry.trackerCategory,
                        containerColor = trackerColor(entry.trackerCategory)
                    )
                }
                if (isBackground) {
                    SmallBadge(text = "SCREEN OFF", containerColor = Color(0xFF7F1D1D))
                } else if (!entry.foregroundApp.isNullOrBlank() && entry.foregroundApp != entry.packageName) {
                    SmallBadge(text = "BG (in: ${entry.foregroundApp.substringAfterLast('.')})", containerColor = Color(0xFF4C1D95))
                }
                if (entry.durationMs >= 1000L) {
                    SmallBadge(text = "${entry.durationMs / 1000}s", containerColor = Color(0xFF1E293B))
                }
            }
        }
    }
}

@Composable
private fun InsightsTab(
    summaries: List<AppSummary>,
    alerts: List<RepeatedConnectionAlert>,
    sessions: List<SessionSummary>,
    comparison: SessionComparison?,
    onCompareSessions: (SessionSummary, SessionSummary) -> Unit,
    onClearComparison: () -> Unit,
    onFilterByApp: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (alerts.isNotEmpty()) {
            item {
                Text(
                    text = "Repeated-Connection & Retry Alerts",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFFCA5A5)
                )
            }
            items(alerts.take(8)) { alert ->
                val isFailure = alert.connectionResult.contains("FAIL") ||
                    alert.connectionResult.contains("RESET") ||
                    alert.connectionResult.contains("ERROR") ||
                    alert.connectionResult.contains("TIMEOUT")
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onFilterByApp(alert.packageName) },
                    colors = CardDefaults.cardColors(
                        containerColor = if (isFailure) Color(0xFF3F1518) else MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${alert.appName} · ${alert.attemptCount}x",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            SmallBadge(
                                text = alert.connectionResult,
                                containerColor = if (isFailure) Color(0xFFDC2626) else Color(0xFF0284C7)
                            )
                        }
                        Text(
                            text = "${alert.target} (↑${formatBytes(alert.totalBytesSent)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Compare Two Sessions",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            if (sessions.size < 2) {
                Text(
                    text = "Record at least 2 capture sessions to compare them side-by-side.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onCompareSessions(sessions[1], sessions[0]) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Compare Latest 2 Sessions", style = MaterialTheme.typography.labelSmall)
                    }
                    if (comparison != null) {
                        OutlinedButton(
                            onClick = onClearComparison,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Hide", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                comparison?.let { cmp ->
                    Spacer(modifier = Modifier.height(8.dp))
                    SessionComparisonCard(cmp)
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Top Apps (by Screen-Off Upload)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }

        if (summaries.isEmpty()) {
            item {
                Text(
                    text = "No per-app stats yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(summaries, key = { it.packageName }) { item ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onFilterByApp(item.packageName) },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.appName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (item.appVersion.isNotBlank()) {
                                        "${item.packageName} · v${item.appVersion}"
                                    } else {
                                        item.packageName
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (item.trackerCount > 0) {
                                SmallBadge(text = "${item.trackerCount} trackers", containerColor = Color(0xFFD97706))
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (item.failedCount > 0) {
                                    "Flows: ${item.connectionCount} (${item.failedCount} failed) · Servers: ${item.uniqueServers}"
                                } else {
                                    "Flows: ${item.connectionCount} · Servers: ${item.uniqueServers}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "↑Total: ${formatBytes(item.totalBytesSent)} · ↑Locked: ${formatBytes(item.screenOffBytesSent)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = if (item.screenOffBytesSent > 20_000L) Color(0xFFF87171) else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionComparisonCard(cmp: SessionComparison) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Previous (${cmp.sessionA.sessionId}) vs Latest (${cmp.sessionB.sessionId})",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFBAE6FD)
            )
            Text(
                text = "Flows: ${cmp.sessionA.totalConnections} → ${cmp.sessionB.totalConnections} · Failed: ${cmp.sessionA.failedConnections} → ${cmp.sessionB.failedConnections}",
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = "Trackers: ${cmp.sessionA.trackerConnections} → ${cmp.sessionB.trackerConnections} · Servers: ${cmp.sessionA.uniqueServers} → ${cmp.sessionB.uniqueServers}",
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = "Uploaded: ${formatBytes(cmp.sessionA.totalBytesSent)} → ${formatBytes(cmp.sessionB.totalBytesSent)} (Locked: ${formatBytes(cmp.sessionA.screenOffBytesSent)} → ${formatBytes(cmp.sessionB.screenOffBytesSent)})",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace
            )
            if (cmp.newTargetsInB.isNotEmpty()) {
                Text(
                    text = "New servers in latest (${cmp.newTargetsInB.size}): ${cmp.newTargetsInB.take(5).joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFFDE68A)
                )
            }
        }
    }
}

@Composable
private fun ExperimentLabTab(
    trials: List<ExperimentTrialEntity>,
    events: List<ResearchEventEntity>,
    onAssignRandomTrial: () -> Unit,
    onLogTrialPhase: (String, String, String, String, String, Uri?) -> Unit,
    onPickScreenshot: ((Uri?) -> Unit) -> Unit,
    onQuickMarker: (String) -> Unit,
    onOpenCustomMarker: () -> Unit
) {
    var pendingAdTrial by remember { mutableStateOf<ExperimentTrialEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Blinded Experiment Mode",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Assigns random treatments using neutral trial codes (T-001...) so you never type spoken product names on this phone.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFCBD5E1)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = onAssignRandomTrial) {
                        Text("Assign Random Trial")
                    }
                }
            }
        }

        val latestTrial = trials.firstOrNull()
        if (latestTrial != null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onLogTrialPhase(
                                latestTrial.trialCode,
                                latestTrial.treatment,
                                "TRIGGER_LOGGED",
                                "",
                                "Trigger executed",
                                null
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Log Trigger (${latestTrial.trialCode})", maxLines = 1)
                    }
                    Button(
                        onClick = { pendingAdTrial = latestTrial },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Log Ad + Shot", maxLines = 1)
                    }
                }
            }
        }

        item {
            Text(
                text = "Quick Markers",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Spoke Trigger", "Placed Order", "Friend Searched", "Saw Ad").forEach { preset ->
                    OutlinedButton(
                        onClick = { onQuickMarker(preset) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(preset, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Button(
                    onClick = onOpenCustomMarker,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("+ Custom", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        items(trials, key = { "trial-${it.id}" }) { trial ->
            val timeText = remember(trial.timestampMs) { TIME_FORMATTER.format(Instant.ofEpochMilli(trial.timestampMs)) }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SmallBadge(text = trial.trialCode, containerColor = Color(0xFF0284C7))
                            SmallBadge(text = trial.treatment, containerColor = Color(0xFF7C3AED))
                            SmallBadge(text = trial.phase, containerColor = Color(0xFF16A34A))
                        }
                        Text(text = timeText, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    }
                    if (trial.adPlatform.isNotBlank() || trial.notes.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = listOf(trial.adPlatform, trial.notes).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (!trial.screenshotPath.isNullOrBlank()) {
                        Text(
                            text = "Screenshot attached (SHA-256: ${trial.screenshotSha256?.take(12)}...)",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF38BDF8)
                        )
                    }
                }
            }
        }

        items(events, key = { "event-${it.id}" }) { event ->
            val instant = remember(event.timestampMs) { Instant.ofEpochMilli(event.timestampMs) }
            val timeText = remember(event.timestampMs) { TIME_FORMATTER.format(instant) }
            val dateText = remember(event.timestampMs) { DATE_FORMATTER.format(instant) }
            val isMic = event.eventType.startsWith("MIC_")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (event.eventType == "MIC_START") Color(0xFF3F1518) else MaterialTheme.colorScheme.surfaceContainerHigh
                )
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SmallBadge(
                            text = event.eventType,
                            containerColor = if (isMic) Color(0xFFDC2626) else Color(0xFF0284C7)
                        )
                        Text(
                            text = "$dateText $timeText",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = event.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (event.details.isNotBlank()) {
                        Text(
                            text = event.details,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    pendingAdTrial?.let { trial ->
        LogAdSightingDialog(
            trial = trial,
            onPickScreenshot = onPickScreenshot,
            onDismiss = { pendingAdTrial = null },
            onSave = { platform, notes, uri ->
                pendingAdTrial = null
                onLogTrialPhase(trial.trialCode, trial.treatment, "AD_SIGHTING", platform, notes, uri)
            }
        )
    }
}

@Composable
private fun LogAdSightingDialog(
    trial: ExperimentTrialEntity,
    onPickScreenshot: ((Uri?) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String, Uri?) -> Unit
) {
    var platform by remember { mutableStateOf("TikTok") }
    var notes by remember { mutableStateOf("") }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Ad Sighting (${trial.trialCode})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = platform,
                    onValueChange = { platform = it },
                    label = { Text("Platform (TikTok, YouTube, Meta, X)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Neutral notes (avoid typing spoken word)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { onPickScreenshot { uri -> pickedUri = uri } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (pickedUri != null) "Screenshot Selected ✓" else "Attach Screenshot")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(platform, notes, pickedUri) }) {
                Text("Save Sighting")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun ExperimentMarkerDialog(
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var details by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Experiment Marker") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Event label (use neutral code for speech tests)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it },
                    label = { Text("Optional notes") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(label, details) },
                enabled = label.isNotBlank()
            ) {
                Text("Save Marker")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun SmallBadge(text: String, containerColor: Color) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White
        )
    }
}

private fun protocolColor(protocol: String): Color = when (protocol) {
    "DNS" -> Color(0xFF0284C7)
    "TCP" -> Color(0xFF16A34A)
    "UDP" -> Color(0xFF9333EA)
    "NETSTATS" -> Color(0xFF0D9488)
    else -> Color(0xFF475569)
}

private fun trackerColor(category: String): Color = when (category) {
    TrackerClassification.CATEGORY_DATA_BROKER -> Color(0xFFDC2626)
    TrackerClassification.CATEGORY_AD_TRACKER -> Color(0xFFD97706)
    TrackerClassification.CATEGORY_SOCIAL_SDK -> Color(0xFFEA580C)
    TrackerClassification.CATEGORY_ANALYTICS -> Color(0xFF7C3AED)
    else -> Color(0xFF475569)
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "${bytes}B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1fKB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2fMB", mb)
}
