package com.netpulse.pro.feature.dashboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netpulse.pro.NetPulseApp
import com.netpulse.pro.core.data.local.AuditRecordEntity
import com.netpulse.pro.core.model.AutoAuditReport
import com.netpulse.pro.core.model.HopLatency
import com.netpulse.pro.core.model.HopStatus
import com.netpulse.pro.core.model.LiveNetworkInfo
import com.netpulse.pro.core.network.PingEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class DashboardUiState(
    val netInfo: LiveNetworkInfo = LiveNetworkInfo(),
    val hasLocationPerm: Boolean = false,
    val isThrottleEnabled: Boolean = false,
    val hops: List<HopLatency> = listOf(
        HopLatency("Gateway", "—", null, 0.0, HopStatus.UNKNOWN),
        HopLatency("Hop 2 (ISP)", "—", null, 0.0, HopStatus.UNKNOWN),
        HopLatency("Internet", "1.1.1.1", null, 0.0, HopStatus.UNKNOWN)
    ),
    val isCheckingHops: Boolean = false,
    val isAuditing: Boolean = false,
    val auditProgressStep: Int = 0,
    val auditProgressLabel: String = "",
    val lastAudit: AutoAuditReport? = null,
    val savedMessage: String? = null
)

class DashboardViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NetPulseApp
    private val provider = app.networkInfoProvider
    private val dao = app.database.dao()

    private val _state = MutableStateFlow(DashboardUiState())
    val state: StateFlow<DashboardUiState> = _state.asStateFlow()

    init {
        startLivePolling()
        refreshWanAndHops()
    }

    private fun startLivePolling() {
        viewModelScope.launch {
            while (isActive) {
                val info = provider.readLiveNetworkInfo(includeCachedWan = true)
                _state.update {
                    it.copy(
                        netInfo = info,
                        hasLocationPerm = provider.hasLocationPermission(),
                        isThrottleEnabled = provider.isScanThrottleEnabled()
                    )
                }
                delay(2000L)
            }
        }
    }

    fun refreshWanAndHops() {
        viewModelScope.launch {
            val wan = provider.fetchWanInfo(forceRefresh = true)
            if (wan != null) {
                _state.update {
                    it.copy(netInfo = provider.readLiveNetworkInfo(includeCachedWan = true))
                }
            }
            checkThreeHopLatency()
        }
    }

    fun checkThreeHopLatency() {
        if (_state.value.isCheckingHops) return
        viewModelScope.launch {
            _state.update { it.copy(isCheckingHops = true) }
            val info = provider.readLiveNetworkInfo(includeCachedWan = true)
            val gw = info.gatewayIp

            val gwDeferred = async {
                if (gw != "—") PingEngine.pingBurst(gw, count = 2, timeoutSec = 2) else null
            }
            val hop2Deferred = async {
                val (hopIp, rtt) = PingEngine.pingWithTtl("1.1.1.1", ttl = 2, timeoutSec = 2)
                hopIp to rtt
            }
            val inetDeferred = async {
                PingEngine.pingBurst("1.1.1.1", count = 2, timeoutSec = 2)
            }

            val gwStats = gwDeferred.await()
            val (hop2Ip, hop2Rtt) = hop2Deferred.await()
            val inetStats = inetDeferred.await()

            val hops = listOf(
                HopLatency(
                    label = "Gateway",
                    host = gw,
                    rttMs = gwStats?.takeIf { it.received > 0 }?.avgMs,
                    lossPercent = gwStats?.lossPercent ?: 100.0,
                    status = hopStatusFor(gwStats?.takeIf { it.received > 0 }?.avgMs, gwStats?.lossPercent ?: 100.0, 5.0, 20.0)
                ),
                HopLatency(
                    label = "Hop 2 (ISP)",
                    host = hop2Ip ?: "—",
                    rttMs = hop2Rtt,
                    lossPercent = if (hop2Rtt != null) 0.0 else 100.0,
                    status = hopStatusFor(hop2Rtt, if (hop2Rtt != null) 0.0 else 100.0, 25.0, 60.0)
                ),
                HopLatency(
                    label = "Internet",
                    host = "1.1.1.1",
                    rttMs = inetStats.takeIf { it.received > 0 }?.avgMs,
                    lossPercent = inetStats.lossPercent,
                    status = hopStatusFor(inetStats.takeIf { it.received > 0 }?.avgMs, inetStats.lossPercent, 40.0, 80.0)
                )
            )
            _state.update { it.copy(hops = hops, isCheckingHops = false) }
        }
    }

    fun runAutoAudit() {
        if (_state.value.isAuditing) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isAuditing = true,
                    auditProgressStep = 0,
                    auditProgressLabel = "Khởi động Auto-Audit...",
                    savedMessage = null
                )
            }
            val report = AutoAuditEngine.runFullAudit(provider) { step, label ->
                _state.update { it.copy(auditProgressStep = step, auditProgressLabel = label) }
            }
            _state.update {
                it.copy(
                    isAuditing = false,
                    auditProgressStep = 5,
                    auditProgressLabel = "Hoàn tất",
                    lastAudit = report
                )
            }
        }
    }

    fun saveLastAuditToRoom() {
        val report = _state.value.lastAudit ?: return
        viewModelScope.launch {
            val stepsArr = JSONArray()
            report.steps.forEach { s ->
                stepsArr.put(
                    JSONObject().apply {
                        put("title", s.title)
                        put("detail", s.detail)
                        put("score", s.score)
                        put("maxScore", s.maxScore)
                    }
                )
            }
            val recArr = JSONArray(report.recommendations)
            val summaryJson = JSONObject().apply {
                put("steps", stepsArr)
                put("recommendations", recArr)
            }.toString()

            dao.insertAuditRecord(
                AuditRecordEntity(
                    ssid = report.ssid,
                    bssid = report.bssid,
                    wanIp = report.wanIp,
                    ispName = report.ispName,
                    score = report.totalScore,
                    summaryJson = summaryJson
                )
            )
            _state.update { it.copy(savedMessage = "Đã lưu biên bản Auto-Audit (${report.totalScore}/100) vào Công trình!") }
        }
    }

    private fun hopStatusFor(rtt: Double?, loss: Double, goodMax: Double, warnMax: Double): HopStatus {
        if (rtt == null || loss >= 100.0) return HopStatus.BAD
        if (loss > 0.0) return HopStatus.WARN
        return when {
            rtt <= goodMax -> HopStatus.GOOD
            rtt <= warnMax -> HopStatus.WARN
            else -> HopStatus.BAD
        }
    }
}
