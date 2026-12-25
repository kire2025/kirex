package com.kirex.netwatch.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kirex.netwatch.data.AppDatabase
import com.kirex.netwatch.data.ConnectionLogEntity
import com.kirex.netwatch.data.LogExporter
import com.kirex.netwatch.data.LogStats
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
    JSON("application/json", "json")
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getInstance(application).connectionLogDao()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedProtocol = MutableStateFlow("ALL")
    val selectedProtocol: StateFlow<String> = _selectedProtocol.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val isCapturing: StateFlow<Boolean> = NetWatchVpnService.isRunning

    val stats: StateFlow<LogStats> = dao.observeStats().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LogStats()
    )

    val logs: StateFlow<List<ConnectionLogEntity>> =
        combine(_searchQuery, _selectedProtocol) { query, protocol -> query.trim() to protocol }
            .flatMapLatest { (query, protocol) ->
                dao.observeFiltered(query = query, protocol = protocol, limit = 500)
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectProtocol(protocol: String) {
        _selectedProtocol.value = protocol
    }

    fun clearLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearAll()
            _statusMessage.value = "All connection logs cleared"
        }
    }

    fun exportLogs(uri: Uri, format: ExportFormat) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val allLogs = dao.getAllForExport()
                    val content = when (format) {
                        ExportFormat.CSV -> LogExporter.toCsv(allLogs)
                        ExportFormat.JSON -> LogExporter.toJson(allLogs)
                    }
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    } ?: return@withContext "Unable to open output file"
                    "Exported ${allLogs.size} records as ${format.name}"
                } catch (e: Exception) {
                    "Export failed: ${e.message}"
                }
            }
            _statusMessage.value = result
        }
    }

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }
}
