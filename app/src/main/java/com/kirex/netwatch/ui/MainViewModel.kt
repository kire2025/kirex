package com.kirex.netwatch.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kirex.netwatch.data.AppDatabase
import com.kirex.netwatch.data.AppSummary
import com.kirex.netwatch.data.ConnectionLogEntity
import com.kirex.netwatch.data.ExperimentRandomizer
import com.kirex.netwatch.data.ExperimentTrialEntity
import com.kirex.netwatch.data.LogExporter
import com.kirex.netwatch.data.LogStats
import com.kirex.netwatch.data.RepeatedConnectionAlert
import com.kirex.netwatch.data.ResearchEventEntity
import com.kirex.netwatch.data.SessionSummary
import com.kirex.netwatch.monitor.DeviceContextMonitor
import com.kirex.netwatch.monitor.MicActivityMonitor
import com.kirex.netwatch.monitor.NetworkStatsTracker
import com.kirex.netwatch.monitor.VpnFreeMonitorService
import com.kirex.netwatch.updater.ReleaseUpdateInfo
import com.kirex.netwatch.updater.UpdateManager
import com.kirex.netwatch.vpn.NetWatchVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ExportFormat(val mimeType: String, val extension: String) {
    CSV("text/csv", "csv"),
    JSON("application/json", "json"),
    ZIP("application/zip", "zip")
}

data class SessionComparison(
    val sessionA: SessionSummary,
    val sessionB: SessionSummary,
    val newTargetsInB: List<String>
)

private data class LogFilter(
    val query: String,
    val protocol: String,
    val trackersOnly: Boolean,
    val screenOffOnly: Boolean
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getInstance(application)
    private val logDao = db.connectionLogDao()
    private val eventDao = db.researchEventDao()
    private val dnsDao = db.dnsMappingDao()
    private val trialDao = db.experimentTrialDao()
    private val deviceContextMonitor = DeviceContextMonitor(application)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedProtocol = MutableStateFlow("ALL")
    val selectedProtocol: StateFlow<String> = _selectedProtocol.asStateFlow()

    private val _trackersOnly = MutableStateFlow(false)
    val trackersOnly: StateFlow<Boolean> = _trackersOnly.asStateFlow()

    private val _screenOffOnly = MutableStateFlow(false)
    val screenOffOnly: StateFlow<Boolean> = _screenOffOnly.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _privateDnsActive = MutableStateFlow(false)
    val privateDnsActive: StateFlow<Boolean> = _privateDnsActive.asStateFlow()

    private val _hasUsageStatsPermission = MutableStateFlow(false)
    val hasUsageStatsPermission: StateFlow<Boolean> = _hasUsageStatsPermission.asStateFlow()

    private val _availableUpdate = MutableStateFlow<ReleaseUpdateInfo?>(null)
    val availableUpdate: StateFlow<ReleaseUpdateInfo?> = _availableUpdate.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _updateDownloadProgress = MutableStateFlow<Float?>(null)
    val updateDownloadProgress: StateFlow<Float?> = _updateDownloadProgress.asStateFlow()

    private val _sessionComparison = MutableStateFlow<SessionComparison?>(null)
    val sessionComparison: StateFlow<SessionComparison?> = _sessionComparison.asStateFlow()

    val isVpnCapturing: StateFlow<Boolean> = NetWatchVpnService.isRunning
    val isVpnFreeCapturing: StateFlow<Boolean> = VpnFreeMonitorService.isRunning
    val isMicActive: StateFlow<Boolean> = MicActivityMonitor.isMicActive

    val stats: StateFlow<LogStats> = logDao.observeStats().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LogStats()
    )

    val micEventCount: StateFlow<Int> = eventDao.observeMicStartCount().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = 0
    )

    val appSummaries: StateFlow<List<AppSummary>> = logDao.observeAppSummaries().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val repeatedAlerts: StateFlow<List<RepeatedConnectionAlert>> =
        logDao.observeRepeatedConnectionAlerts(minAttempts = 4).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val sessions: StateFlow<List<SessionSummary>> = logDao.observeSessions().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val researchEvents: StateFlow<List<ResearchEventEntity>> = eventDao.observeRecent(200).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val experimentTrials: StateFlow<List<ExperimentTrialEntity>> = trialDao.observeRecent(200).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val logs: StateFlow<List<ConnectionLogEntity>> =
        combine(_searchQuery, _selectedProtocol, _trackersOnly, _screenOffOnly) { q, p, t, s ->
            LogFilter(q.trim(), p, t, s)
        }.flatMapLatest { filter ->
            logDao.observeFiltered(
                query = filter.query,
                protocol = filter.protocol,
                trackersOnly = filter.trackersOnly,
                screenOffOnly = filter.screenOffOnly,
                limit = 500
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    init {
        refreshDeviceChecks()
        checkForUpdates(silent = true)
    }

    fun refreshDeviceChecks() {
        _privateDnsActive.value = deviceContextMonitor.isPrivateDnsActive()
        _hasUsageStatsPermission.value = NetworkStatsTracker.hasUsageStatsPermission(getApplication())
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectProtocol(protocol: String) {
        _selectedProtocol.value = protocol
    }

    fun toggleTrackersOnly() {
        _trackersOnly.value = !_trackersOnly.value
    }

    fun toggleScreenOffOnly() {
        _screenOffOnly.value = !_screenOffOnly.value
    }

    fun addExperimentMarker(label: String, details: String = "") {
        val cleanLabel = label.trim()
        if (cleanLabel.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val state = deviceContextMonitor.snapshot()
            eventDao.insert(
                ResearchEventEntity(
                    timestampMs = System.currentTimeMillis(),
                    eventType = "MARKER",
                    label = cleanLabel,
                    details = details.trim(),
                    screenOn = state.screenOn,
                    deviceLocked = state.deviceLocked
                )
            )
            _statusMessage.value = "Marker logged: $cleanLabel"
        }
    }

    fun createRandomBlindedTrial(includeCoLocation: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = trialDao.getAllForExport()
            val nextCode = ExperimentRandomizer.nextTrialCode(existing.distinctBy { it.trialCode }.size)
            val treatment = ExperimentRandomizer.assignRandomTreatment(includeCoLocation)
            val snap = deviceContextMonitor.snapshot()
            val activeSession = NetWatchVpnService.currentSessionId.value.ifBlank {
                VpnFreeMonitorService.currentSessionId.value
            }

            trialDao.insert(
                ExperimentTrialEntity(
                    timestampMs = System.currentTimeMillis(),
                    sessionId = activeSession,
                    trialCode = nextCode,
                    treatment = treatment,
                    phase = "ASSIGNED",
                    notes = "Keep spoken product name off this phone",
                    screenOn = snap.screenOn,
                    networkType = snap.networkType,
                    batteryPct = snap.batteryPct
                )
            )
            _statusMessage.value = "$nextCode assigned: $treatment"
        }
    }

    fun logTrialPhase(
        trialCode: String,
        treatment: String,
        phase: String,
        adPlatform: String = "",
        notes: String = "",
        screenshotUri: Uri? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val snap = deviceContextMonitor.snapshot()
            val activeSession = NetWatchVpnService.currentSessionId.value.ifBlank {
                VpnFreeMonitorService.currentSessionId.value
            }
            val copied = screenshotUri?.let {
                ExperimentRandomizer.copyScreenshotToAppStorage(getApplication(), it, trialCode)
            }

            trialDao.insert(
                ExperimentTrialEntity(
                    timestampMs = System.currentTimeMillis(),
                    sessionId = activeSession,
                    trialCode = trialCode,
                    treatment = treatment,
                    phase = phase,
                    adPlatform = adPlatform.trim(),
                    notes = notes.trim(),
                    screenshotPath = copied?.first,
                    screenshotSha256 = copied?.second,
                    screenOn = snap.screenOn,
                    networkType = snap.networkType,
                    batteryPct = snap.batteryPct
                )
            )
            _statusMessage.value = if (copied != null) {
                "Logged $phase for $trialCode (with screenshot)"
            } else {
                "Logged $phase for $trialCode"
            }
        }
    }

    fun compareSessions(sessionA: SessionSummary, sessionB: SessionSummary) {
        viewModelScope.launch(Dispatchers.IO) {
            val targetsA = logDao.getTargetsForSession(sessionA.sessionId).toSet()
            val targetsB = logDao.getTargetsForSession(sessionB.sessionId)
            val newInB = targetsB.filter { it !in targetsA }.sorted()
            _sessionComparison.value = SessionComparison(
                sessionA = sessionA,
                sessionB = sessionB,
                newTargetsInB = newInB
            )
        }
    }

    fun clearSessionComparison() {
        _sessionComparison.value = null
    }

    fun clearAllData() {
        viewModelScope.launch(Dispatchers.IO) {
            logDao.clearAll()
            eventDao.clearAll()
            dnsDao.clearAll()
            trialDao.clearAll()
            _sessionComparison.value = null
            _statusMessage.value = "Cleared all logs, DNS history, events, and trials"
        }
    }

    fun exportLogs(uri: Uri, format: ExportFormat) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val allLogs = logDao.getAllForExport()
                    val allEvents = eventDao.getAllForExport()
                    val allTrials = trialDao.getAllForExport()
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        when (format) {
                            ExportFormat.CSV -> out.write(LogExporter.toCsv(allLogs, allEvents).toByteArray(Charsets.UTF_8))
                            ExportFormat.JSON -> out.write(LogExporter.toJson(allLogs, allEvents, allTrials).toByteArray(Charsets.UTF_8))
                            ExportFormat.ZIP -> LogExporter.writeExperimentZipBundle(out, allLogs, allEvents, allTrials)
                        }
                    } ?: return@withContext "Unable to open output file"
                    "Exported ${allLogs.size} flows, ${allEvents.size} events, ${allTrials.size} trials (${format.name})"
                } catch (e: Exception) {
                    "Export failed: ${e.message}"
                }
            }
            _statusMessage.value = result
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_isCheckingUpdate.value) return
        viewModelScope.launch {
            _isCheckingUpdate.value = true
            val result = UpdateManager.checkForUpdate()
            _isCheckingUpdate.value = false
            result.onSuccess { info ->
                _availableUpdate.value = info
                if (!silent) {
                    _statusMessage.value = if (info != null) {
                        "Update available: v${info.versionName}"
                    } else {
                        "You are on the latest version"
                    }
                }
            }.onFailure { err ->
                if (!silent) {
                    _statusMessage.value = "Update check failed: ${err.message}"
                }
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val update = _availableUpdate.value ?: return
        if (_updateDownloadProgress.value != null) return
        viewModelScope.launch {
            _updateDownloadProgress.value = 0f
            val result = UpdateManager.downloadAndVerifyApk(
                context = getApplication(),
                update = update,
                onProgress = { progress -> _updateDownloadProgress.value = progress }
            )
            _updateDownloadProgress.value = null
            result.onSuccess { apkFile ->
                try {
                    UpdateManager.launchInstall(getApplication(), apkFile)
                } catch (e: Exception) {
                    _statusMessage.value = "Unable to launch installer: ${e.message}"
                }
            }.onFailure { err ->
                _statusMessage.value = "Update download failed: ${err.message}"
            }
        }
    }

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }
}
