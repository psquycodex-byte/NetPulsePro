package com.netpulse.pro.feature.rf

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.netpulse.pro.core.model.CrossToolAction
import com.netpulse.pro.core.model.CrossToolTarget
import com.netpulse.pro.core.model.WifiBand
import com.netpulse.pro.core.theme.BgDark
import com.netpulse.pro.core.theme.CyanAccent
import com.netpulse.pro.core.theme.SignalGreen
import com.netpulse.pro.core.theme.SignalYellow
import com.netpulse.pro.core.theme.TextMuted
import com.netpulse.pro.core.theme.TextPrimary
import com.netpulse.pro.core.theme.TextSecondary
import com.netpulse.pro.core.ui.CompactActionButton
import com.netpulse.pro.core.ui.CrossToolBus
import com.netpulse.pro.core.ui.FlukeCard
import com.netpulse.pro.core.ui.MissingPermissionCard
import com.netpulse.pro.core.ui.MonoText
import com.netpulse.pro.core.ui.SectionHeader
import com.netpulse.pro.core.ui.SignalBadge
import com.netpulse.pro.core.ui.StatusPill
import com.netpulse.pro.core.ui.WifiDisabledCard
import com.netpulse.pro.core.ui.WifiThrottlingWarningCard
import java.util.Locale

@Composable
fun RfAnalyzerScreen(
    onRequestPermissions: () -> Unit,
    onOpenCrossTool: (CrossToolTarget) -> Unit,
    vm: RfViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    val heatmapSamples by vm.heatmapSamples.collectAsState()
    val cellLogs by vm.cellLogs.collectAsState()
    val pendingAction by CrossToolBus.pendingAction.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(pendingAction) {
        val action = pendingAction
        if (action is CrossToolAction.SignalMeter) {
            vm.focusMeterOnBssid(action.bssid)
            CrossToolBus.consume()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "ĐO SÓNG RF & PHỔ KÊNH",
                        color = CyanAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = "${state.aps.size} Access Point • Băng tần ${state.selectedBand.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                IconButton(onClick = { vm.triggerRescan() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Quét lại", tint = CyanAccent)
                }
            }
        }

        // Sub-tab selector
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RfSubTab.entries.forEach { tab ->
                    CompactActionButton(
                        label = tab.label,
                        selected = state.selectedTab == tab,
                        onClick = { vm.selectTab(tab) }
                    )
                }
            }
        }

        if (!state.hasLocationPerm) {
            item { MissingPermissionCard(onRequestPermissions = onRequestPermissions) }
        }
        if (!state.isWifiEnabled && state.selectedTab != RfSubTab.CELL) {
            item {
                WifiDisabledCard(onOpenWifiSettings = {
                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                })
            }
        }
        if (state.isThrottleEnabled && (state.selectedTab == RfSubTab.CHANNELS || state.selectedTab == RfSubTab.TIME)) {
            item {
                WifiThrottlingWarningCard(onOpenDevSettings = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                    }
                })
            }
        }

        when (state.selectedTab) {
            RfSubTab.CHANNELS -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(WifiBand.BAND_2_4, WifiBand.BAND_5, WifiBand.BAND_6).forEach { band ->
                            CompactActionButton(
                                label = band.label,
                                selected = state.selectedBand == band,
                                onClick = { vm.selectBand(band) }
                            )
                        }
                    }
                }
                item {
                    FlukeCard {
                        SectionHeader(
                            title = "Đồ thị phổ kênh (${state.selectedBand.label})",
                            subtitle = "Parabol theo băng thông thực 20/40/80/160/320 MHz"
                        )
                        Spacer(Modifier.height(8.dp))
                        ChannelGraphCanvas(aps = state.aps, band = state.selectedBand)
                    }
                }
                state.recommendedChannel?.let { best ->
                    item {
                        FlukeCard(borderColor = SignalGreen.copy(alpha = 0.5f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("KÊNH GỢI Ý TỐI ƯU NHẤT", fontSize = 11.sp, color = SignalGreen, fontWeight = FontWeight.Bold)
                                    MonoText(
                                        text = "CH ${best.channel} (${best.frequencyMhz} MHz)",
                                        fontSize = 16.sp,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "${best.apCount} AP đồng kênh • ${best.overlappingCount} chồng lấn",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Star, null, tint = SignalYellow, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    MonoText("${best.scoreStars}/5", color = SignalYellow, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                val filtered = state.aps.filter { it.band == state.selectedBand }
                items(filtered, key = { it.bssid }) { ap ->
                    FlukeCard(
                        borderColor = if (ap.isCurrent) CyanAccent.copy(alpha = 0.55f) else com.netpulse.pro.core.theme.BorderDark,
                        onClick = {
                            onOpenCrossTool(CrossToolTarget(ap.bssid, ap.ssid, isBssid = true, mac = ap.bssid))
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        ap.ssid,
                                        fontWeight = FontWeight.Bold,
                                        color = if (ap.isCurrent) CyanAccent else TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (ap.isCurrent) {
                                        Spacer(Modifier.width(6.dp))
                                        StatusPill("ĐANG KẾT NỐI", CyanAccent)
                                    }
                                }
                                MonoText(
                                    "${ap.bssid} • CH ${ap.channel} (${ap.channelWidthMhz}MHz) • ${ap.standard}",
                                    fontSize = 10.sp,
                                    color = TextMuted
                                )
                                Text(
                                    "${ap.vendor} • ~${String.format(Locale.US, "%.1f", ap.estimatedDistanceMeters)}m",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            SignalBadge(ap.rssi)
                        }
                    }
                }
            }

            RfSubTab.TIME -> {
                item {
                    FlukeCard {
                        SectionHeader(
                            title = "Cường độ sóng theo thời gian",
                            subtitle = "Theo dõi rớt sóng / chập chờn của các AP mạnh nhất"
                        )
                        Spacer(Modifier.height(8.dp))
                        TimeGraphCanvas(series = state.timeSeries, aps = state.aps)
                    }
                }
            }

            RfSubTab.METER -> {
                item {
                    SignalMeterView(
                        targetAp = vm.findMeterTargetAp(),
                        beepEnabled = state.beepEnabled,
                        rttSupported = state.rttSupported,
                        rttDistanceMeters = state.rttDistanceMeters,
                        onToggleBeep = { vm.setBeepEnabled(!state.beepEnabled) },
                        onRunRtt = { vm.runRttRangingIfSupported() }
                    )
                }
            }

            RfSubTab.CELL -> {
                item {
                    CellularMonitorView(
                        cells = state.cells,
                        isLogging = state.isLoggingCells,
                        logs = cellLogs,
                        onToggleLogging = { vm.toggleCellLogging() },
                        onClearLogs = { vm.clearCellLogs() }
                    )
                }
            }

            RfSubTab.ROAMING -> {
                item {
                    RoamingMonitorView(
                        isMonitoring = state.isRoamingMonitoring,
                        currentBssid = state.currentBssid,
                        currentRssi = state.currentRssi,
                        currentPingMs = state.currentPingMs,
                        lostCount = state.roamingLostCount,
                        events = state.roamingEvents,
                        onToggleMonitor = { vm.toggleRoamingMonitor() }
                    )
                }
            }

            RfSubTab.HEATMAP -> {
                item {
                    HeatmapView(
                        imageUri = state.heatmapImageUri,
                        samples = heatmapSamples,
                        lastTapStatus = state.lastTapStatus,
                        onImagePicked = { vm.setHeatmapImageUri(it) },
                        onTapPoint = { x, y -> vm.recordHeatmapTap(x, y) },
                        onClearSamples = { vm.clearHeatmapSamples() }
                    )
                }
            }
        }
    }
}
