package com.netpulse.pro.feature.speed

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netpulse.pro.NetPulseApp
import com.netpulse.pro.core.data.local.AuditRecordEntity
import com.netpulse.pro.core.model.PingSample
import com.netpulse.pro.core.model.PingStats
import com.netpulse.pro.core.network.DnsEngine
import com.netpulse.pro.core.network.PingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class SpeedSubTab(val label: String) {
    SPEEDTEST("Speedtest"),
    QOE("QoE Web/Video"),
    LAN_PERF("LAN D2D"),
    PING("Live Ping"),
    TRACE("Geo-Trace")
}

data class WebQoeResult(
    val url: String,
    val statusCode: Int,
    val ttfbMs: Long,
    val totalMs: Long,
    val bytes: Long,
    val error: String? = null
)

data class TraceHop(
    val ttl: Int,
    val ip: String?,
    val hostname: String?,
    val rttMs: Double?,
    val asn: String = "",
    val org: String = "",
    val city: String = "",
    val country: String = "",
    val lat: Double? = null,
    val lon: Double? = null
)

data class SpeedUiState(
    val selectedTab: SpeedSubTab = SpeedSubTab.SPEEDTEST,
    val speedtest: SpeedtestProgress = SpeedtestProgress(),
    // QoE
    val webResults: List<WebQoeResult> = emptyList(),
    val isTestingWeb: Boolean = false,
    val videoUrl: String = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
    val isTestingVideo: Boolean = false,
    val videoStartupMs: Long? = null,
    val videoBitrateKbps: Int? = null,
    val videoRebufferCount: Int = 0,
    // LAN D2D
    val isLanServerRunning: Boolean = false,
    val lanServerStatus: String = "Sẵn sàng",
    val discoveredPeers: List<Pair<String, String>> = emptyList(),
    val lanClientTargetIp: String = "",
    val isLanClientRunning: Boolean = false,
    val lanLiveMbps: Double = 0.0,
    val lanResult: LanSpeedResult? = null,
    val lanError: String? = null,
    // Live Ping
    val pingTarget: String = "1.1.1.1",
    val isPinging: Boolean = false,
    val pingStats: PingStats = PingStats("1.1.1.1"),
    val vibrateOnLoss: Boolean = true,
    // Geo-Traceroute
    val traceTarget: String = "1.1.1.1",
    val isTracing: Boolean = false,
    val traceHops: List<TraceHop> = emptyList()
)

class SpeedViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NetPulseApp
    private val dao = app.database.dao()
    private val lanEngine = LanSpeedtestEngine(app)
    private val vibrator = app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _state = MutableStateFlow(SpeedUiState())
    val state: StateFlow<SpeedUiState> = _state.asStateFlow()

    private var pingJob: Job? = null
    private var traceJob: Job? = null
    private var lanServerJob: Job? = null

    fun selectTab(tab: SpeedSubTab) {
        _state.update { it.copy(selectedTab = tab) }
    }

    fun startSpeedtest() {
        if (_state.value.speedtest.isRunning) return
        viewModelScope.launch {
            val res = SpeedtestEngine.runFullTest(threads = 4) { progress ->
                _state.update { it.copy(speedtest = progress) }
            }
            if (res.downloadMbps > 0) {
                val info = app.networkInfoProvider.readLiveNetworkInfo(includeCachedWan = true)
                dao.insertAuditRecord(
                    AuditRecordEntity(
                        ssid = info.ssid,
                        bssid = info.bssid,
                        wanIp = info.wanIp,
                        ispName = info.ispName,
                        score = when (res.bufferbloatGrade) {
                            "A+", "A" -> 90
                            "B" -> 78
                            "C" -> 65
                            else -> 50
                        },
                        summaryJson = "{\"type\":\"speedtest\"}",
                        downloadMbps = res.downloadMbps,
                        uploadMbps = res.uploadMbps,
                        idlePingMs = res.idlePingMs,
                        loadedPingMs = res.loadedPingMs,
                        bufferbloatGrade = res.bufferbloatGrade
                    )
                )
            }
        }
    }

    // QoE Web
    fun runWebQoe() {
        if (_state.value.isTestingWeb) return
        val urls = listOf(
            "https://www.google.com",
            "https://www.cloudflare.com",
            "https://vnexpress.net",
            "https://www.facebook.com",
            "https://github.com"
        )
        viewModelScope.launch {
            _state.update { it.copy(isTestingWeb = true, webResults = emptyList()) }
            val results = mutableListOf<WebQoeResult>()
            for (u in urls) {
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        val startNs = System.nanoTime()
                        val req = Request.Builder().url(u).build()
                        httpClient.newCall(req).execute().use { resp ->
                            val ttfbMs = (System.nanoTime() - startNs) / 1_000_000L
                            val bytes = resp.body?.bytes()?.size?.toLong() ?: 0L
                            val totalMs = (System.nanoTime() - startNs) / 1_000_000L
                            WebQoeResult(u, resp.code, ttfbMs, totalMs, bytes)
                        }
                    }.getOrElse { ex ->
                        WebQoeResult(u, 0, 0, 0, 0, error = ex.message ?: "Lỗi kết nối")
                    }
                }
                results.add(r)
                _state.update { it.copy(webResults = results.toList()) }
            }
            _state.update { it.copy(isTestingWeb = false) }
        }
    }

    fun updateVideoUrl(url: String) = _state.update { it.copy(videoUrl = url) }
    fun setVideoTesting(active: Boolean) = _state.update {
        it.copy(isTestingVideo = active, videoStartupMs = null, videoBitrateKbps = null, videoRebufferCount = 0)
    }
    fun updateVideoStats(startupMs: Long?, bitrateKbps: Int?, rebuffers: Int) = _state.update {
        it.copy(videoStartupMs = startupMs ?: it.videoStartupMs, videoBitrateKbps = bitrateKbps ?: it.videoBitrateKbps, videoRebufferCount = rebuffers)
    }

    // LAN D2D
    fun toggleLanServer() {
        if (_state.value.isLanServerRunning) {
            lanEngine.stopServer()
            lanServerJob?.cancel()
            _state.update { it.copy(isLanServerRunning = false, lanServerStatus = "Đã dừng Server") }
            return
        }
        _state.update { it.copy(isLanServerRunning = true, lanServerStatus = "Đang khởi động Server...") }
        lanServerJob = viewModelScope.launch {
            lanEngine.startServer { status ->
                _state.update { it.copy(lanServerStatus = status) }
            }
        }
    }

    fun discoverLanPeers() {
        _state.update { it.copy(discoveredPeers = emptyList()) }
        lanEngine.startDiscovery { name, host ->
            _state.update { s ->
                val list = (s.discoveredPeers + (name to host)).distinctBy { it.second }
                s.copy(discoveredPeers = list, lanClientTargetIp = s.lanClientTargetIp.ifBlank { host })
            }
        }
    }

    fun updateLanClientIp(ip: String) = _state.update { it.copy(lanClientTargetIp = ip) }

    fun runLanClientTest() {
        val target = _state.value.lanClientTargetIp.trim()
        if (target.isEmpty() || _state.value.isLanClientRunning) return
        viewModelScope.launch {
            _state.update { it.copy(isLanClientRunning = true, lanLiveMbps = 0.0, lanResult = null, lanError = null) }
            val result = lanEngine.runClientTest(target) { live ->
                _state.update { it.copy(lanLiveMbps = live) }
            }
            result.onSuccess { res ->
                _state.update { it.copy(isLanClientRunning = false, lanResult = res, lanLiveMbps = res.mbps) }
            }.onFailure { err ->
                _state.update { it.copy(isLanClientRunning = false, lanError = err.message ?: "Không kết nối được Server") }
            }
        }
    }

    // Live Ping
    fun updatePingTarget(host: String) = _state.update { it.copy(pingTarget = host) }
    fun toggleVibrateOnLoss() = _state.update { it.copy(vibrateOnLoss = !it.vibrateOnLoss) }

    fun startOrStopPing(forceHost: String? = null) {
        if (forceHost != null) {
            pingJob?.cancel()
            _state.update { it.copy(pingTarget = forceHost, isPinging = false, selectedTab = SpeedSubTab.PING) }
        } else if (_state.value.isPinging) {
            pingJob?.cancel()
            _state.update { it.copy(isPinging = false) }
            return
        }

        val target = (forceHost ?: _state.value.pingTarget).trim()
        if (target.isEmpty()) return

        _state.update { it.copy(isPinging = true, pingStats = PingStats(target)) }
        pingJob = viewModelScope.launch {
            val samples = mutableListOf<PingSample>()
            var seq = 1
            var consecutiveLoss = 0
            while (isActive && _state.value.isPinging) {
                val sample = PingEngine.pingOnce(target, seq = seq++, timeoutSec = 2)
                samples.add(sample)
                if (sample.rttMs == null) {
                    consecutiveLoss++
                    if (consecutiveLoss >= 2 && _state.value.vibrateOnLoss) {
                        vibrateAlert()
                    }
                } else {
                    consecutiveLoss = 0
                }
                val window = samples.takeLast(120)
                _state.update { it.copy(pingStats = PingEngine.computeStats(target, window)) }
                delay(700L)
            }
        }
    }

    private fun vibrateAlert() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(180)
            }
        }
    }

    // Visual Geo-Traceroute
    fun updateTraceTarget(target: String) = _state.update { it.copy(traceTarget = target) }

    fun startOrStopTrace(forceTarget: String? = null) {
        if (forceTarget != null) {
            traceJob?.cancel()
            _state.update { it.copy(traceTarget = forceTarget, isTracing = false, selectedTab = SpeedSubTab.TRACE) }
        } else if (_state.value.isTracing) {
            traceJob?.cancel()
            _state.update { it.copy(isTracing = false) }
            return
        }

        val target = (forceTarget ?: _state.value.traceTarget).trim()
        if (target.isEmpty()) return

        _state.update { it.copy(isTracing = true, traceHops = emptyList()) }
        traceJob = viewModelScope.launch {
            val destIp = withContext(Dispatchers.IO) {
                runCatching { java.net.InetAddress.getByName(target).hostAddress }.getOrNull() ?: target
            }
            val hops = mutableListOf<TraceHop>()
            for (ttl in 1..24) {
                if (!isActive || !_state.value.isTracing) break
                val (ip, rtt) = PingEngine.pingWithTtl(destIp, ttl = ttl, timeoutSec = 2)
                val ptr = ip?.let { DnsEngine.reverseLookup(it) }
                val geo = ip?.let { lookupIpGeo(it) }
                hops.add(
                    TraceHop(
                        ttl = ttl,
                        ip = ip,
                        hostname = ptr,
                        rttMs = rtt,
                        asn = geo?.asn.orEmpty(),
                        org = geo?.org.orEmpty(),
                        city = geo?.city.orEmpty(),
                        country = geo?.country.orEmpty(),
                        lat = geo?.lat,
                        lon = geo?.lon
                    )
                )
                _state.update { it.copy(traceHops = hops.toList()) }
                if (ip != null && ip == destIp) break
            }
            _state.update { it.copy(isTracing = false) }
        }
    }

    private data class GeoInfo(val asn: String, val org: String, val city: String, val country: String, val lat: Double?, val lon: Double?)

    private suspend fun lookupIpGeo(ip: String): GeoInfo? = withContext(Dispatchers.IO) {
        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.16.")) {
            return@withContext GeoInfo("LAN", "Mạng nội bộ", "", "", null, null)
        }
        runCatching {
            val req = Request.Builder().url("https://ipwho.is/$ip").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string() ?: return@use null)
                if (!json.optBoolean("success", false)) return@use null
                val conn = json.optJSONObject("connection")
                GeoInfo(
                    asn = conn?.optInt("asn", 0)?.takeIf { it > 0 }?.let { "AS$it" } ?: "",
                    org = conn?.optString("isp").orEmpty(),
                    city = json.optString("city").orEmpty(),
                    country = json.optString("country").orEmpty(),
                    lat = json.optDouble("latitude").takeIf { !it.isNaN() },
                    lon = json.optDouble("longitude").takeIf { !it.isNaN() }
                )
            }
        }.getOrNull()
    }

    override fun onCleared() {
        super.onCleared()
        pingJob?.cancel()
        traceJob?.cancel()
        lanEngine.stopServer()
        lanEngine.stopDiscovery()
    }
}
