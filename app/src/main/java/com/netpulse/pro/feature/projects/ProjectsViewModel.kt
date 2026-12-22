package com.netpulse.pro.feature.projects

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netpulse.pro.NetPulseApp
import com.netpulse.pro.core.data.local.ProjectSiteEntity
import com.netpulse.pro.core.data.local.WatchedHostEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProjectsUiState(
    val isWatcherRunning: Boolean = false,
    val statusMessage: String? = null
)

class ProjectsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NetPulseApp
    private val dao = app.database.dao()

    private val _state = MutableStateFlow(ProjectsUiState())
    val state: StateFlow<ProjectsUiState> = _state.asStateFlow()

    val watchedHosts = dao.observeWatchedHosts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hostEvents = dao.observeHostEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sites = dao.observeProjectSites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val audits = dao.observeAuditRecords()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lanDevices = dao.observeLanDevices()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addWatchedHost(name: String, target: String, mode: String, intervalSec: Int) {
        if (target.isBlank()) return
        viewModelScope.launch {
            dao.insertWatchedHost(
                WatchedHostEntity(
                    name = name.ifBlank { target },
                    target = target.trim(),
                    mode = mode,
                    intervalSec = intervalSec.coerceIn(10, 300)
                )
            )
        }
    }

    fun deleteWatchedHost(host: WatchedHostEntity) {
        viewModelScope.launch { dao.deleteWatchedHost(host) }
    }

    fun toggleWatcherService() {
        val next = !_state.value.isWatcherRunning
        if (next) {
            val intent = Intent(app, HostWatcherService::class.java).apply { action = HostWatcherService.ACTION_START }
            ContextCompat.startForegroundService(app, intent)
        } else {
            val intent = Intent(app, HostWatcherService::class.java).apply { action = HostWatcherService.ACTION_STOP }
            app.startService(intent)
        }
        _state.update {
            it.copy(
                isWatcherRunning = next,
                statusMessage = if (next) "Host Watcher 24/7 đang chạy nền (dataSync)." else "Đã dừng Host Watcher."
            )
        }
    }

    fun addSite(name: String, customer: String, address: String, technician: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            dao.insertSite(
                ProjectSiteEntity(
                    name = name.trim(),
                    customer = customer.trim(),
                    address = address.trim(),
                    technician = technician.trim()
                )
            )
            _state.update { it.copy(statusMessage = "Đã tạo hồ sơ công trình: $name") }
        }
    }

    fun deleteSite(site: ProjectSiteEntity) {
        viewModelScope.launch { dao.deleteSite(site) }
    }

    fun clearHostEvents() {
        viewModelScope.launch { dao.clearHostEvents() }
    }
}
