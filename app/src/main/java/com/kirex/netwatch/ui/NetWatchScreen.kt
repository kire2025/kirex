package com.kirex.netwatch.ui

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
import com.kirex.netwatch.data.LogStats
import com.kirex.netwatch.data.ResearchEventEntity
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
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onRequestExport: (ExportFormat) -> Unit
) {
    val isCapturing by viewModel.isCapturing.collectAsStateWithLifecycle()
    val isMicActive by viewModel.isMicActive.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val micEventCount by viewModel.micEventCount.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val appSummaries by viewModel.appSummaries.collectAsStateWithLifecycle()
    val researchEvents by viewModel.researchEvents.collectAsStateWithLifecycle()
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
                isCapturing = isCapturing,
                isMicActive = isMicActive,
                stats = stats,
                micEventCount = micEventCount,
                onStart = {
                    viewModel.refreshDeviceChecks()
                    onStartCapture()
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
                    text = { Text("By App (${appSummaries.size})") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Events (${researchEvents.size})") }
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

                1 -> AppSummaryTab(
                    summaries = appSummaries,
                    onAppClick = { pkg ->
                        viewModel.updateSearchQuery(pkg)
                        selectedTab = 0
                    }
                )

                2 -> ResearchEventsTab(
                    events = researchEvents,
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
            text = { Text("This deletes all recorded connections, mic events, and experiment markers from this device.") },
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
                text = "Private DNS is ON — TLS/QUIC SNI still works, but disable Private DNS during tests to also log UDP/53 DNS queries.",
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
    isCapturing: Boolean,
    isMicActive: Boolean,
    stats: LogStats,
    micEventCount: Int,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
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
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (isCapturing) Color(0xFF22C55E) else Color(0xFF94A3B8))
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isCapturing) "Capture Active" else "Capture Stopped",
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

                Button(
                    onClick = if (isCapturing) onStop else onStart,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isCapturing) Color(0xFFDC2626) else MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        imageVector = if (isCapturing) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isCapturing) "Stop" else "Start")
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
            listOf("ALL", "TCP", "UDP", "DNS").forEach { proto ->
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
                        "No matching records yet.\nTap Start to begin logging."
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
                        text = entry.packageName,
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
                        text = dateText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = entry.domain ?: entry.destinationIp,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = if (isTracker) Color(0xFFFBBF24) else MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${entry.destinationIp}:${entry.destinationPort} · ↑${formatBytes(entry.bytesSent)} ↓${formatBytes(entry.bytesReceived)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallBadge(text = entry.protocol, containerColor = protocolColor(entry.protocol))
                SmallBadge(text = entry.detectionSource, containerColor = Color(0xFF334155))
                if (isTracker) {
                    SmallBadge(
                        text = entry.trackerOwner ?: entry.trackerCategory,
                        containerColor = trackerColor(entry.trackerCategory)
                    )
                }
                if (isBackground) {
                    SmallBadge(text = "SCREEN OFF", containerColor = Color(0xFF7F1D1D))
                }
                if (entry.durationMs >= 1000L) {
                    SmallBadge(
                        text = "${entry.durationMs / 1000}s",
                        containerColor = Color(0xFF1E293B)
                    )
                }
            }
        }
    }
}

@Composable
private fun AppSummaryTab(
    summaries: List<AppSummary>,
    onAppClick: (String) -> Unit
) {
    if (summaries.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "No per-app stats yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(summaries, key = { it.packageName }) { item ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAppClick(item.packageName) },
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
                                text = item.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (item.trackerCount > 0) {
                            SmallBadge(
                                text = "${item.trackerCount} trackers",
                                containerColor = Color(0xFFD97706)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Flows: ${item.connectionCount} · Servers: ${item.uniqueServers}",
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

@Composable
private fun ResearchEventsTab(
    events: List<ResearchEventEntity>,
    onQuickMarker: (String) -> Unit,
    onOpenCustomMarker: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = "Quick Experiment Markers",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "Spoke Trigger Word",
                "Placed Order",
                "Friend Searched Nearby",
                "Saw Matching Ad"
            ).forEach { preset ->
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

        Spacer(modifier = Modifier.height(8.dp))

        if (events.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No microphone activations or markers logged yet.\nUse the buttons above before/after speech or order tests.",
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
                items(events, key = { it.id }) { event ->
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
        }
    }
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
                    label = { Text("Event label (e.g., Spoke 'bagpipe reeds')") },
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
