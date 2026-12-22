package com.netpulse.pro.feature.rf

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.wifi.rtt.RangingRequest
import android.net.wifi.rtt.RangingResult
import android.net.wifi.rtt.RangingResultCallback
import android.net.wifi.rtt.WifiRttManager
import android.os.Build
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netpulse.pro.NetPulseApp
import com.netpulse.pro.core.data.local.CellLogEntity
import com.netpulse.pro.core.data.local.HeatmapSampleEntity
import com.netpulse.pro.core.model.CellRadioInfo
import com.netpulse.pro.core.model.ChannelScore
import com.netpulse.pro.core.model.RoamingEvent
import com.netpulse.pro.core.model.WifiApInfo
import com.netpulse.pro.core.model.WifiBand
import com.netpulse.pro.core.network.ChannelRatingEngine
import com.netpulse.pro.core.network.PingEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RfSubTab(val label: String) {
    CHANNELS("Phổ kênh"),
    TIME("Thời gian"),
    METER("Đồng hồ bíp"),
    CELL("4G/5G BTS"),
    ROAMING("Mesh Roam"),
    HEATMAP("Heatmap")
}

data class RfUiState(
    val selectedTab: RfSubTab = RfSubTab.CHANNELS,
    val selectedBand: WifiBand = WifiBand.BAND_2_4,
    val aps: List<WifiApInfo> = emptyList(),
    val channelScores: List<ChannelScore> = emptyList(),
    val recommendedChannel: ChannelScore? = null,
    val timeSeries: Map<String, List<Pair<Long, Int>>> = emptyMap(),
    val isThrottleEnabled: Boolean = false,
    val hasLocationPerm: Boolean = false,
    val isWifiEnabled: Boolean = false,
    // Signal Meter
    val meterTargetBssid: String? = null,
    val beepEnabled: Boolean = false,
    val rttSupported: Boolean = false,
    val rttDistanceMeters: Double? = null,
    // Cellular
    val cells: List<CellRadioInfo> = emptyList(),
    val isLoggingCells: Boolean = false,
    // Roaming Monitor
    val isRoamingMonitoring: Boolean = false,
    val roamingEvents: List<RoamingEvent> = emptyList(),
    val currentBssid: String = "—",
    val currentRssi: Int = -127,
    val currentPingMs: Double? = null,
    val roamingLostCount: Int = 0,
    // Heatmap
    val heatmapImageUri: String? = null,
    val lastTapStatus: String? = null
)

class RfViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NetPulseApp
    private val provider = app.networkInfoProvider
    private val dao = app.database.dao()
    private val telephonyManager = app.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    private val locationManager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val _state = MutableStateFlow(RfUiState())
    val state: StateFlow<RfUiState> = _state.asStateFlow()

    val heatmapSamples = dao.observeHeatmapSamples()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cellLogs = dao.observeCellLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var toneGenerator: ToneGenerator? = null
    private var beepJob: Job? = null
    private var roamingJob: Job? = null
    private var cellPollJob: Job? = null

    init {
        val rttAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            app.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)
        _state.update {
            it.copy(
                rttSupported = rttAvailable,
                isThrottleEnabled = provider.isScanThrottleEnabled(),
                hasLocationPerm = provider.hasLocationPermission(),
                isWifiEnabled = provider.isWifiEnabled()
            )
        }
        observeWifiScans()
        startTimeSeriesTicker()
        startCellPolling()
    }

    fun selectTab(tab: RfSubTab) {
        _state.update { it.copy(selectedTab = tab) }
        if (tab != RfSubTab.METER) {
            setBeepEnabled(false)
        }
    }

    fun selectBand(band: WifiBand) {
        _state.update { s ->
            val scores = ChannelRatingEngine.rateChannels(s.aps, band)
            val best = ChannelRatingEngine.recommendBestChannel(s.aps, band)
            s.copy(selectedBand = band, channelScores = scores, recommendedChannel = best)
        }
    }

    fun triggerRescan() {
        provider.triggerWifiScan()
        val aps = provider.getCurrentScanResults()
        applyApList(aps)
    }

    fun focusMeterOnBssid(bssid: String) {
        _state.update { it.copy(meterTargetBssid = bssid.uppercase(), selectedTab = RfSubTab.METER) }
    }

    fun setBeepEnabled(enabled: Boolean) {
        _state.update { it.copy(beepEnabled = enabled) }
        beepJob?.cancel()
        if (!enabled) {
            runCatching { toneGenerator?.release() }
            toneGenerator = null
            return
        }
        beepJob = viewModelScope.launch {
            runCatching {
                toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            }
            while (isActive && _state.value.beepEnabled) {
                val target = findMeterTargetAp()
                val rssi = target?.rssi ?: -95
                val intervalMs = when {
                    rssi > -45 -> 160L
                    rssi > -55 -> 260L
                    rssi > -65 -> 420L
                    rssi > -75 -> 680L
                    else -> 1100L
                }
                val tone = if (rssi > -55) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP
                runCatching { toneGenerator?.startTone(tone, 65) }
                delay(intervalMs)
            }
        }
    }

    fun findMeterTargetAp(): WifiApInfo? {
        val s = _state.value
        val target = s.meterTargetBssid
        return if (!target.isNullOrBlank()) {
            s.aps.firstOrNull { it.bssid.equals(target, ignoreCase = true) }
        } else {
            s.aps.firstOrNull { it.isCurrent } ?: s.aps.firstOrNull()
        }
    }

    @SuppressLint("MissingPermission")
    fun runRttRangingIfSupported() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !_state.value.rttSupported) return
        val rttManager = app.getSystemService(Context.WIFI_RTT_RANGING_SERVICE) as? WifiRttManager ?: return
        if (!rttManager.isAvailable) return
        val target = findMeterTargetAp() ?: return
        if (!target.isRttResponder) return
        runCatching {
            val sr = (app.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager)
                .scanResults.firstOrNull { it.BSSID.equals(target.bssid, ignoreCase = true) } ?: return
            val req = RangingRequest.Builder().addAccessPoint(sr).build()
            rttManager.startRanging(req, app.mainExecutor, object : RangingResultCallback() {
                override fun onRangingFailure(code: Int) {}
                override fun onRangingResults(results: MutableList<RangingResult>) {
                    val ok = results.firstOrNull { it.status == RangingResult.STATUS_SUCCESS } ?: return
                    _state.update { it.copy(rttDistanceMeters = ok.distanceMm / 1000.0) }
                }
            })
        }
    }

    private fun observeWifiScans() {
        viewModelScope.launch {
            provider.observeScanResults().collect { aps ->
                applyApList(aps)
            }
        }
    }

    private fun applyApList(aps: List<WifiApInfo>) {
        val now = System.currentTimeMillis()
        _state.update { s ->
            val scores = ChannelRatingEngine.rateChannels(aps, s.selectedBand)
            val best = ChannelRatingEngine.recommendBestChannel(aps, s.selectedBand)
            val nextSeries = s.timeSeries.toMutableMap()
            aps.take(8).forEach { ap ->
                val list = (nextSeries[ap.bssid] ?: emptyList()) + (now to ap.rssi)
                nextSeries[ap.bssid] = list.takeLast(60)
            }
            s.copy(
                aps = aps,
                channelScores = scores,
                recommendedChannel = best,
                timeSeries = nextSeries,
                hasLocationPerm = provider.hasLocationPermission(),
                isWifiEnabled = provider.isWifiEnabled(),
                isThrottleEnabled = provider.isScanThrottleEnabled()
            )
        }
    }

    private fun startTimeSeriesTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(2000L)
                val live = provider.readLiveNetworkInfo(includeCachedWan = false)
                val now = System.currentTimeMillis()
                if (live.isWifi && live.bssid != "—" && live.rssi > -120) {
                    _state.update { s ->
                        val next = s.timeSeries.toMutableMap()
                        val list = (next[live.bssid] ?: emptyList()) + (now to live.rssi)
                        next[live.bssid] = list.takeLast(60)
                        s.copy(timeSeries = next, currentBssid = live.bssid, currentRssi = live.rssi)
                    }
                }
            }
        }
    }

    fun toggleCellLogging() {
        _state.update { it.copy(isLoggingCells = !it.isLoggingCells) }
    }

    fun clearCellLogs() {
        viewModelScope.launch { dao.clearCellLogs() }
    }

    private fun startCellPolling() {
        cellPollJob = viewModelScope.launch {
            while (isActive) {
                if (provider.hasLocationPermission()) {
                    val cells = readCellularInfo()
                    _state.update { it.copy(cells = cells) }
                    if (_state.value.isLoggingCells) {
                        val primary = cells.firstOrNull { it.isRegistered } ?: cells.firstOrNull()
                        if (primary != null) {
                            val loc = getLastKnownLocation()
                            dao.insertCellLog(
                                CellLogEntity(
                                    networkType = primary.type,
                                    badge = primary.networkBadge,
                                    operator = primary.operator,
                                    band = primary.band,
                                    pci = primary.pci,
                                    enbOrGnb = primary.enbOrGnb,
                                    rsrpDbm = primary.rsrpDbm,
                                    rsrqDb = primary.rsrqDb,
                                    sinrDb = primary.sinrDb,
                                    latitude = loc?.first,
                                    longitude = loc?.second
                                )
                            )
                        }
                    }
                }
                delay(3000L)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun readCellularInfo(): List<CellRadioInfo> {
        val list = mutableListOf<CellRadioInfo>()
        val all = runCatching { telephonyManager.allCellInfo }.getOrNull() ?: return list
        val opName = telephonyManager.networkOperatorName.orEmpty().ifBlank { "Carrier" }

        for (info in all) {
            when (info) {
                is CellInfoLte -> {
                    val id: CellIdentityLte = info.cellIdentity
                    val sig: CellSignalStrengthLte = info.cellSignalStrength
                    val ci = id.ci.toLong()
                    val enb = if (ci in 0 until Int.MAX_VALUE) ci / 256L else -1L
                    val sector = if (ci in 0 until Int.MAX_VALUE) (ci % 256L).toInt() else -1
                    val bandInt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        id.bands.firstOrNull() ?: 0
                    } else 0
                    val rsrp = sig.rsrp.takeIf { it in -150..-40 }
                    val rsrq = sig.rsrq.takeIf { it in -35..5 }
                    val sinr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        sig.rssnr.takeIf { it in -25..40 }
                    } else null
                    val badge = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && id.bands.size > 1) "4G+ (CA)" else "4G LTE"
                    list.add(
                        CellRadioInfo(
                            type = "LTE",
                            isRegistered = info.isRegistered,
                            operator = id.operatorAlphaLong?.toString()?.ifBlank { opName } ?: opName,
                            mcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) id.mccString.orEmpty() else "",
                            mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) id.mncString.orEmpty() else "",
                            band = if (bandInt > 0) "B$bandInt" else "EARFCN ${id.earfcn}",
                            earfcnOrNrarfcn = id.earfcn,
                            pci = id.pci.takeIf { it in 0..503 } ?: -1,
                            tac = id.tac.takeIf { it in 0..65535 } ?: -1,
                            ci = ci,
                            enbOrGnb = enb,
                            sector = sector,
                            rsrpDbm = rsrp,
                            rsrqDb = rsrq,
                            sinrDb = sinr,
                            networkBadge = badge
                        )
                    )
                }
                else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info is CellInfoNr) {
                    val id = info.cellIdentity as? CellIdentityNr ?: continue
                    val sig = info.cellSignalStrength as? CellSignalStrengthNr ?: continue
                    val nci = id.nci
                    val gnb = if (nci > 0) nci / 16384L else -1L
                    val bandInt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        id.bands.firstOrNull() ?: 0
                    } else 0
                    list.add(
                        CellRadioInfo(
                            type = "NR",
                            isRegistered = info.isRegistered,
                            operator = id.operatorAlphaLong?.toString()?.ifBlank { opName } ?: opName,
                            mcc = id.mccString.orEmpty(),
                            mnc = id.mncString.orEmpty(),
                            band = if (bandInt > 0) "n$bandInt" else "NR ${id.nrarfcn}",
                            earfcnOrNrarfcn = id.nrarfcn,
                            pci = id.pci.takeIf { it in 0..1007 } ?: -1,
                            tac = id.tac.takeIf { it in 0..16777215 } ?: -1,
                            ci = nci,
                            enbOrGnb = gnb,
                            sector = if (nci > 0) (nci % 16384L).toInt() else -1,
                            rsrpDbm = sig.ssRsrp.takeIf { it in -156..-31 },
                            rsrqDb = sig.ssRsrq.takeIf { it in -43..20 },
                            sinrDb = sig.ssSinr.takeIf { it in -23..40 },
                            networkBadge = "5G NR"
                        )
                    )
                }
            }
        }
        return list.sortedByDescending { it.isRegistered }
    }

    @SuppressLint("MissingPermission")
    private fun getLastKnownLocation(): Pair<Double, Double>? {
        return runCatching {
            val loc = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            loc?.let { it.latitude to it.longitude }
        }.getOrNull()
    }

    // Roaming Monitor (500ms polling + parallel ping)
    fun toggleRoamingMonitor() {
        if (_state.value.isRoamingMonitoring) {
            roamingJob?.cancel()
            _state.update { it.copy(isRoamingMonitoring = false) }
            return
        }
        _state.update { it.copy(isRoamingMonitoring = true, roamingEvents = emptyList(), roamingLostCount = 0) }
        roamingJob = viewModelScope.launch {
            var lastBssid: String? = null
            var lastRssi = -127
            var outageStartMs: Long? = null
            var outageLoss = 0

            while (isActive && _state.value.isRoamingMonitoring) {
                val live = provider.readLiveNetworkInfo(includeCachedWan = false)
                val target = if (live.gatewayIp != "—") live.gatewayIp else "1.1.1.1"
                val ping = PingEngine.pingOnce(target, timeoutSec = 1)
                val now = System.currentTimeMillis()

                if (ping.rttMs == null) {
                    if (outageStartMs == null) outageStartMs = now
                    outageLoss++
                    _state.update { it.copy(roamingLostCount = it.roamingLostCount + 1) }
                }

                if (lastBssid != null && live.bssid != "—" && live.bssid != lastBssid) {
                    val downtime = outageStartMs?.let { now - it } ?: 0L
                    val event = RoamingEvent(
                        fromBssid = lastBssid!!,
                        toBssid = live.bssid,
                        fromRssi = lastRssi,
                        toRssi = live.rssi,
                        lostPackets = outageLoss,
                        downtimeMs = downtime
                    )
                    _state.update { s ->
                        s.copy(roamingEvents = listOf(event) + s.roamingEvents.take(49))
                    }
                    outageStartMs = null
                    outageLoss = 0
                } else if (ping.rttMs != null && outageStartMs != null) {
                    outageStartMs = null
                    outageLoss = 0
                }

                if (live.bssid != "—") {
                    lastBssid = live.bssid
                    lastRssi = live.rssi
                }

                _state.update {
                    it.copy(
                        currentBssid = live.bssid,
                        currentRssi = live.rssi,
                        currentPingMs = ping.rttMs
                    )
                }
                delay(500L)
            }
        }
    }

    // Heatmap methods
    fun setHeatmapImageUri(uri: String?) {
        _state.update { it.copy(heatmapImageUri = uri) }
    }

    fun recordHeatmapTap(xFraction: Float, yFraction: Float) {
        val live = provider.readLiveNetworkInfo(includeCachedWan = false)
        val rssi = if (live.isWifi && live.rssi > -120) live.rssi else {
            _state.update { it.copy(lastTapStatus = "Không thể lấy RSSI: hãy kết nối Wi-Fi trước.") }
            return
        }
        viewModelScope.launch {
            dao.insertHeatmapSample(
                HeatmapSampleEntity(
                    xFraction = xFraction.coerceIn(0f, 1f),
                    yFraction = yFraction.coerceIn(0f, 1f),
                    rssiDbm = rssi,
                    ssid = live.ssid,
                    bssid = live.bssid
                )
            )
            _state.update {
                it.copy(lastTapStatus = "Đã ghi mẫu $rssi dBm tại (${(xFraction * 100).toInt()}%, ${(yFraction * 100).toInt()}%)")
            }
        }
    }

    fun clearHeatmapSamples() {
        viewModelScope.launch {
            dao.clearHeatmapSamples()
            _state.update { it.copy(lastTapStatus = "Đã xóa toàn bộ mẫu nhiệt.") }
        }
    }

    override fun onCleared() {
        super.onCleared()
        setBeepEnabled(false)
        roamingJob?.cancel()
        cellPollJob?.cancel()
    }
}
