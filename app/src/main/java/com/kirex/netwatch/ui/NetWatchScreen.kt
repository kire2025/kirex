package com.kirex.netwatch.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
private val DATE_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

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
    var inspectedLog by remember { mutableStateOf<ConnectionLogEntity?>(null) }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeStatusMessage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isVpnCapturing -> Color(0xFF22C55E)
                                        isVpnFreeCapturing -> Color(0xFF38BDF8)
                                        else -> Color(0xFF64748B)
                                    }
                                )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Kirex NetWatch",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} · ${
                                    when {
                                        isVpnCapturing -> "Full VPN Active"
                                        isVpnFreeCapturing -> "VPN-Free Active"
                                        else -> "Standby"
                                    }
                                }",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showMarkerDialog = true }) {
                        Icon(Icons.Default.Flag, contentDescription = "Add marker")
                    }
                    IconButton(
                        onClick = { viewModel.checkForUpdates(silent = false) },
                        enabled = !isCheckingUpdate
                    ) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = "Check updates")
                    }
                    Box {
                        IconButton(onClick = { showExportMenu = true }) {
                            Icon(Icons.Default.Download, contentDescription = "Export")
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Export Experiment ZIP (All + Shots)") },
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
                        Icon(Icons.Default.Delete, contentDescription = "Clear data")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("Timeline") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Analytics, contentDescription = null) },
                    label = { Text("Insights") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Science, contentDescription = null) },
                    label = { Text("Lab (${experimentTrials.size})") }
                )
            }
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
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (privateDnsActive && !dismissPrivateDnsBanner) {
                PrivateDnsWarningBanner(onDismiss = { dismissPrivateDnsBanner = true })
                Spacer(modifier = Modifier.height(6.dp))
            }

            CompactCapturePanel(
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
                    onToggleScreenOffOnly = viewModel::toggleScreenOffOnly,
                    onLogClick = { inspectedLog = it }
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

    inspectedLog?.let { entry ->
        ConnectionDetailSheet(
            entry = entry,
            onDismiss = { inspectedLog = null },
            onFilterApp = { pkg ->
                viewModel.updateSearchQuery(pkg)
                inspectedLog = null
            },
            onFilterDomain = { host ->
                viewModel.updateSearchQuery(host)
                inspectedLog = null
            }
        )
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
private fun CompactCapturePanel(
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

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, Color(0xFF334155))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = if (isMicActive) Color(0xFF7F1D1D) else Color(0xFF0F172A),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = if (isMicActive) Color(0xFFFCA5A5) else Color(0xFF94A3B8)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isMicActive) "MIC LIVE" else "Mic Idle",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isMicActive) Color(0xFFFCA5A5) else Color(0xFF94A3B8)
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                if (isCapturing) {
                    Button(
                        onClick = onStop,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stop", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    OutlinedButton(
                        onClick = onStartVpnFree,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (hasUsageStatsPermission) "VPN-Free" else "VPN-Free*",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Button(
                        onClick = onStartVpn,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text("Full VPN", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = Color(0xFF334155), thickness = 0.5.dp)
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricTile("Flows", stats.totalConnections.toString())
                MetricTile(
                    "Trackers",
                    stats.trackerConnections.toString(),
                    if (stats.trackerConnections > 0) Color(0xFFF59E0B) else null
                )
                MetricTile("Uploaded", formatBytes(stats.totalBytesSent))
                MetricTile(
                    "Mic Hits",
                    micEventCount.toString(),
                    if (micEventCount > 0) Color(0xFFEF4444) else null
                )
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, valueColor: Color? = null) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = valueColor ?: MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0C4A6E))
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
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Signed APK · SHA-256 verified",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFBAE6FD)
                    )
                }
                Button(
                    onClick = onInstallClick,
                    enabled = progress == null,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(if (progress == null) "Update" else "${(progress * 100).toInt()}%")
                }
            }
            if (progress != null) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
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
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Private DNS is ON — turn it off during tests to capture UDP/53 DNS answers.",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFFDE68A),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color(0xFFFDE68A))
            }
        }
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
    onToggleScreenOffOnly: () -> Unit,
    onLogClick: (ConnectionLogEntity) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            placeholder = { Text("Search app, domain, tracker, or IP...") },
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
                    label = { Text(proto, style = MaterialTheme.typography.labelSmall) }
                )
            }
            FilterChip(
                selected = trackersOnly,
                onClick = onToggleTrackersOnly,
                label = { Text("Trackers", style = MaterialTheme.typography.labelSmall) }
            )
            FilterChip(
                selected = screenOffOnly,
                onClick = onToggleScreenOffOnly,
                label = { Text("Screen-Off", style = MaterialTheme.typography.labelSmall) }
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
                        "Listening for connections...\nOpen any app or lock your screen to catch background activity."
                    } else {
                        "No matching records yet.\nTap Full VPN or VPN-Free above to begin logging."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(logs, key = { it.id }) { entry ->
                    ConnectionLogCard(entry, onClick = { onLogClick(entry) })
                }
            }
        }
    }
}

@Composable
private fun ConnectionLogCard(
    entry: ConnectionLogEntity,
    onClick: () -> Unit
) {
    val timeText = remember(entry.timestampMs) {
        TIME_FORMATTER.format(Instant.ofEpochMilli(entry.timestampMs))
    }
    val isTracker = entry.trackerCategory != TrackerClassification.CATEGORY_NORMAL
    val isFailure = entry.connectionResult.contains("FAIL") ||
        entry.connectionResult.contains("ERROR") ||
        entry.connectionResult.contains("RESET")
    val isBackground = !entry.screenOn || entry.deviceLocked

    val accentColor = when {
        isFailure -> Color(0xFFEF4444)
        isTracker -> Color(0xFFF59E0B)
        else -> Color(0xFF22C55E)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isFailure) {
                Color(0xFF271418)
            } else if (isTracker) {
                Color(0xFF251E15)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            }
        ),
        border = BorderStroke(0.5.dp, Color(0xFF1E293B))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            // Row 1: Status dot + App Name + Timestamp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = entry.appName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Row 2: Domain / IP + Bytes
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val host = entry.domain ?: entry.destinationIp
                Text(
                    text = if (entry.domainInferred && entry.domain != null) "$host (inferred)" else host,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    color = if (isTracker) Color(0xFFFBBF24) else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "↑${formatBytes(entry.bytesSent)} ↓${formatBytes(entry.bytesReceived)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Row 3: Concise metadata line + key badges
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallBadge(text = entry.protocol, containerColor = protocolColor(entry.protocol))
                if (entry.networkType != "UNKNOWN") {
                    SmallBadge(text = entry.networkType, containerColor = Color(0xFF1E3A8A))
                }
                if (isTracker) {
                    SmallBadge(
                        text = entry.trackerOwner ?: entry.trackerCategory,
                        containerColor = trackerColor(entry.trackerCategory)
                    )
                }
                if (isFailure || entry.connectionResult == "TIMEOUT_IDLE") {
                    SmallBadge(
                        text = entry.connectionResult,
                        containerColor = if (isFailure) Color(0xFFB91C1C) else Color(0xFF475569)
                    )
                }
                if (isBackground) {
                    SmallBadge(text = "SCREEN OFF", containerColor = Color(0xFF7F1D1D))
                }
                val metaParts = buildList {
                    if (entry.appVersion.isNotBlank()) add("v${entry.appVersion.substringBefore(" ")}")
                    if (entry.durationMs >= 1000L) add("${entry.durationMs / 1000}s")
                    if (entry.batteryPct >= 0) add("${entry.batteryPct}%")
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionDetailSheet(
    entry: ConnectionLogEntity,
    onDismiss: () -> Unit,
    onFilterApp: (String) -> Unit,
    onFilterDomain: (String) -> Unit
) {
    val startText = remember(entry.timestampMs) {
        TIME_FORMATTER.format(Instant.ofEpochMilli(entry.timestampMs))
    }
    val endMs = if (entry.endTimestampMs > 0L) entry.endTimestampMs else entry.timestampMs
    val endText = remember(endMs) { TIME_FORMATTER.format(Instant.ofEpochMilli(endMs)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = entry.appName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${entry.packageName} ${if (entry.appVersion.isNotBlank()) "· v${entry.appVersion}" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = Color(0xFF334155))

            DetailRow("Connection ID", entry.connectionId.ifBlank { "—" })
            DetailRow("Session ID", entry.sessionId.ifBlank { "—" })
            DetailRow("Domain", (entry.domain ?: "—") + if (entry.domainInferred) " (inferred)" else "")
            DetailRow("Destination", "${entry.destinationIp}:${entry.destinationPort} (src :${entry.sourcePort})")
            DetailRow("Detection", entry.detectionSource)
            DetailRow("Result", entry.connectionResult)
            DetailRow("Start / End", "$startText → $endText (${entry.durationMs} ms)")
            DetailRow("Bytes", "↑ ${formatBytes(entry.bytesSent)} (${entry.bytesSent} B) / ↓ ${formatBytes(entry.bytesReceived)} (${entry.bytesReceived} B)")
            DetailRow("Network", entry.networkType)
            DetailRow("Screen / Lock", "screenOn=${entry.screenOn}, locked=${entry.deviceLocked}")
            DetailRow("Foreground App", entry.foregroundApp ?: "—")
            DetailRow("Battery", if (entry.batteryPct >= 0) "${entry.batteryPct}%" else "—")
            DetailRow("Tracker", entry.trackerOwner?.let { "$it (${entry.trackerCategory})" } ?: entry.trackerCategory)

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onFilterApp(entry.packageName) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Filter App", maxLines = 1)
                }
                val target = entry.domain ?: entry.destinationIp
                Button(
                    onClick = { onFilterDomain(target) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Filter Target", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f)
        )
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
    var selectedSessionAIdx by remember(sessions) { mutableIntStateOf(if (sessions.size >= 2) 1 else 0) }
    var selectedSessionBIdx by remember(sessions) { mutableIntStateOf(0) }
    var showMenuA by remember { mutableStateOf(false) }
    var showMenuB by remember { mutableStateOf(false) }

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
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${alert.appName} · ${alert.attemptCount}x",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        val sA = sessions[selectedSessionAIdx.coerceIn(sessions.indices)]
                        OutlinedButton(
                            onClick = { showMenuA = true },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "A: ${DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(sA.startedAtMs))}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                        DropdownMenu(expanded = showMenuA, onDismissRequest = { showMenuA = false }) {
                            sessions.forEachIndexed { idx, s ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(s.startedAtMs))} (${s.totalConnections} flows)")
                                    },
                                    onClick = {
                                        selectedSessionAIdx = idx
                                        showMenuA = false
                                    }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        val sB = sessions[selectedSessionBIdx.coerceIn(sessions.indices)]
                        OutlinedButton(
                            onClick = { showMenuB = true },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "B: ${DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(sB.startedAtMs))}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                        DropdownMenu(expanded = showMenuB, onDismissRequest = { showMenuB = false }) {
                            sessions.forEachIndexed { idx, s ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(s.startedAtMs))} (${s.totalConnections} flows)")
                                    },
                                    onClick = {
                                        selectedSessionBIdx = idx
                                        showMenuB = false
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val sA = sessions[selectedSessionAIdx.coerceIn(sessions.indices)]
                            val sB = sessions[selectedSessionBIdx.coerceIn(sessions.indices)]
                            onCompareSessions(sA, sB)
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Compare A vs B", style = MaterialTheme.typography.labelSmall)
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
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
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
                                text = "↑${formatBytes(item.totalBytesSent)} (Off: ${formatBytes(item.screenOffBytesSent)})",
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
                text = "Session A (${cmp.sessionA.sessionId}) → Session B (${cmp.sessionB.sessionId})",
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
                text = "Uploaded: ${formatBytes(cmp.sessionA.totalBytesSent)} → ${formatBytes(cmp.sessionB.totalBytesSent)} (Off: ${formatBytes(cmp.sessionA.screenOffBytesSent)} → ${formatBytes(cmp.sessionB.screenOffBytesSent)})",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace
            )
            if (cmp.newTargetsInB.isNotEmpty()) {
                Text(
                    text = "New servers in B (${cmp.newTargetsInB.size}): ${cmp.newTargetsInB.take(6).joinToString(", ")}",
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
    var showEventsFeed by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                border = BorderStroke(1.dp, Color(0xFF334155))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Blinded Experiment Protocol",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "1. Assign random trial (T-001...) · 2. Log trigger without typing product names · 3. Log ad sighting + screenshot.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFCBD5E1)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    val latestTrial = trials.firstOrNull()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onAssignRandomTrial,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text("1. New Trial", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        if (latestTrial != null) {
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
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text("2. Trigger (${latestTrial.trialCode})", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            Button(
                                onClick = { pendingAdTrial = latestTrial },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text("3. Ad + Shot", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        item {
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
                    Text("+ Marker", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !showEventsFeed,
                    onClick = { showEventsFeed = false },
                    label = { Text("Trials (${trials.size})") }
                )
                FilterChip(
                    selected = showEventsFeed,
                    onClick = { showEventsFeed = true },
                    label = { Text("System & Mic Events (${events.size})") }
                )
            }
        }

        if (!showEventsFeed) {
            if (trials.isEmpty()) {
                item {
                    Text(
                        text = "No blinded trials yet. Tap '1. New Trial' to assign your first randomized treatment.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(trials, key = { "trial-${it.id}" }) { trial ->
                    val timeText = remember(trial.timestampMs) { TIME_FORMATTER.format(Instant.ofEpochMilli(trial.timestampMs)) }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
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
            }
        } else {
            items(events, key = { "event-${it.id}" }) { event ->
                val instant = remember(event.timestampMs) { Instant.ofEpochMilli(event.timestampMs) }
                val timeText = remember(event.timestampMs) { TIME_FORMATTER.format(instant) }
                val isMic = event.eventType.startsWith("MIC_")

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (event.eventType == "MIC_START") Color(0xFF3F1518) else MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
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
                                text = timeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = event.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (event.details.isNotBlank()) {
                            Text(
                                text = event.details,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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
