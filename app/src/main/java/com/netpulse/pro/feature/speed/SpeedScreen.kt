package com.netpulse.pro.feature.speed

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.netpulse.pro.core.model.CrossToolAction
import com.netpulse.pro.core.model.CrossToolTarget
import com.netpulse.pro.core.theme.BgDark
import com.netpulse.pro.core.theme.BorderDark
import com.netpulse.pro.core.theme.CyanAccent
import com.netpulse.pro.core.theme.SignalGreen
import com.netpulse.pro.core.theme.SignalRed
import com.netpulse.pro.core.theme.SignalYellow
import com.netpulse.pro.core.theme.SurfaceVariantDark
import com.netpulse.pro.core.theme.TextMuted
import com.netpulse.pro.core.theme.TextPrimary
import com.netpulse.pro.core.theme.TextSecondary
import com.netpulse.pro.core.ui.CompactActionButton
import com.netpulse.pro.core.ui.CrossToolBus
import com.netpulse.pro.core.ui.FlukeCard
import com.netpulse.pro.core.ui.KeyValueRow
import com.netpulse.pro.core.ui.MetricChip
import com.netpulse.pro.core.ui.MonoText
import com.netpulse.pro.core.ui.SectionHeader
import com.netpulse.pro.core.ui.StatusPill
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.Locale

@Composable
fun SpeedScreen(
    onOpenCrossTool: (CrossToolTarget) -> Unit,
    vm: SpeedViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    val pendingAction by CrossToolBus.pendingAction.collectAsState()

    LaunchedEffect(pendingAction) {
        when (val action = pendingAction) {
            is CrossToolAction.Ping -> {
                vm.startOrStopPing(forceHost = action.host)
                CrossToolBus.consume()
            }
            is CrossToolAction.Traceroute -> {
                vm.startOrStopTrace(forceTarget = action.host)
                CrossToolBus.consume()
            }
            else -> {}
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
            Column {
                Text("TỐC ĐỘ & ĐỘ TRỄ", color = CyanAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Speedtest • QoE ExoPlayer • LAN D2D • Live Ping • Geo-Traceroute", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpeedSubTab.entries.forEach { tab ->
                    CompactActionButton(
                        label = tab.label,
                        selected = state.selectedTab == tab,
                        onClick = { vm.selectTab(tab) }
                    )
                }
            }
        }

        when (state.selectedTab) {
            SpeedSubTab.SPEEDTEST -> {
                item {
                    val sp = state.speedtest
                    val activeAccent = if (sp.isMeasuringUpload) SignalGreen else CyanAccent
                    FlukeCard(borderColor = activeAccent.copy(alpha = 0.45f)) {
                        SectionHeader(title = "Speedtest đa luồng & Bufferbloat", subtitle = sp.phase)
                        Spacer(Modifier.height(10.dp))

                        OoklaSpeedometerGauge(
                            mbps = if (sp.isRunning) sp.liveMbps else sp.downloadMbps,
                            isUpload = sp.isMeasuringUpload,
                            label = if (sp.isRunning) {
                                if (sp.isMeasuringUpload) "UPLOAD LIVE" else "DOWNLOAD LIVE"
                            } else "DOWNLOAD"
                        )

                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricChip("DOWNLOAD", "${fmt(sp.downloadMbps)} Mbps", Modifier.weight(1f), CyanAccent)
                            MetricChip("UPLOAD", "${fmt(sp.uploadMbps)} Mbps", Modifier.weight(1f), SignalGreen)
                            MetricChip(
                                "BLOAT",
                                sp.bufferbloatGrade,
                                Modifier.weight(0.68f),
                                when (sp.bufferbloatGrade) {
                                    "A+", "A" -> SignalGreen
                                    "B", "C" -> SignalYellow
                                    "D", "F" -> SignalRed
                                    else -> TextMuted
                                }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetricChip("Idle Ping", "${fmt(sp.idlePingMs)} ms", Modifier.weight(1f))
                            MetricChip("DL Loaded", "${fmt(if (sp.dlLoadedPingMs > 0) sp.dlLoadedPingMs else sp.loadedPingMs)} ms", Modifier.weight(1f), CyanAccent)
                            MetricChip("UL Loaded", "${fmt(if (sp.ulLoadedPingMs > 0) sp.ulLoadedPingMs else sp.loadedPingMs)} ms", Modifier.weight(1f), SignalGreen)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetricChip("Jitter", "${fmt(sp.jitterMs)} ms", Modifier.weight(1f))
                            MetricChip("Packet Loss", "${sp.lossPercent.toInt()}%", Modifier.weight(1f), if (sp.lossPercent > 0) SignalRed else SignalGreen)
                            MetricChip("Server", sp.serverLabel.take(14), Modifier.weight(1.3f), TextSecondary)
                        }

                        if (sp.throughputHistory.size >= 2 || sp.ulHistory.size >= 2) {
                            Spacer(Modifier.height(10.dp))
                            DualThroughputGraph(
                                dlValues = sp.throughputHistory,
                                ulValues = sp.ulHistory,
                                modifier = Modifier.fillMaxWidth().height(96.dp)
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { sp.progress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = activeAccent,
                            trackColor = SurfaceVariantDark
                        )
                        sp.errorMessage?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it, style = MaterialTheme.typography.bodySmall, color = SignalRed)
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { vm.startSpeedtest() },
                            enabled = !sp.isRunning,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (sp.isRunning) "Đang đo..." else "Bắt đầu Speedtest", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            SpeedSubTab.QOE -> {
                item {
                    FlukeCard {
                        SectionHeader(title = "QoE Web (TTFB thực)", subtitle = "Đo thời gian phản hồi thật qua OkHttp")
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { vm.runWebQoe() },
                            enabled = !state.isTestingWeb,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(if (state.isTestingWeb) "Đang kiểm tra..." else "Đo tốc độ mở Web", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        state.webResults.forEach { w ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(w.url.removePrefix("https://"), fontSize = 13.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        w.error ?: "HTTP ${w.statusCode} • ${(w.bytes / 1024)} KB",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (w.error == null) TextSecondary else SignalRed
                                    )
                                }
                                MonoText(
                                    if (w.error == null) "TTFB ${w.ttfbMs}ms | ${w.totalMs}ms" else "ERR",
                                    fontSize = 11.sp,
                                    color = if (w.error == null) CyanAccent else SignalRed
                                )
                            }
                        }
                    }
                }
                item {
                    VideoQoeCard(
                        url = state.videoUrl,
                        isPlaying = state.isTestingVideo,
                        startupMs = state.videoStartupMs,
                        bitrateKbps = state.videoBitrateKbps,
                        rebuffers = state.videoRebufferCount,
                        onUrlChange = vm::updateVideoUrl,
                        onToggle = { vm.setVideoTesting(!state.isTestingVideo) },
                        onStats = vm::updateVideoStats
                    )
                }
            }

            SpeedSubTab.LAN_PERF -> {
                item {
                    FlukeCard {
                        SectionHeader(
                            title = "LAN Speedtest Server (Máy nhận)",
                            subtitle = "Quảng bá qua mDNS _netpulse._tcp để máy Android khác kết nối"
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(state.lanServerStatus, style = MaterialTheme.typography.bodySmall, color = CyanAccent)
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { vm.toggleLanServer() },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isLanServerRunning) SignalRed else SignalGreen,
                                contentColor = BgDark
                            ),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(if (state.isLanServerRunning) "Dừng LAN Server" else "Bật LAN Server (Cổng 52099)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item {
                    FlukeCard {
                        SectionHeader(title = "LAN Speedtest Client (Máy gửi)", subtitle = "Đo thông lượng nội bộ TCP đa luồng không cần Internet")
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = state.lanClientTargetIp,
                                onValueChange = vm::updateLanClientIp,
                                label = { Text("IP máy Server LAN", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(onClick = { vm.discoverLanPeers() }, shape = RoundedCornerShape(8.dp)) {
                                Icon(Icons.Default.Search, null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Tìm", fontSize = 12.sp, color = CyanAccent)
                            }
                        }
                        if (state.discoveredPeers.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            state.discoveredPeers.forEach { (name, ip) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { vm.updateLanClientIp(ip) }.padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(name, color = TextPrimary, fontSize = 12.sp)
                                    MonoText(ip, color = CyanAccent, fontSize = 12.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { vm.runLanClientTest() },
                            enabled = !state.isLanClientRunning && state.lanClientTargetIp.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = BgDark),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(if (state.isLanClientRunning) "Đang bắn TCP... ${fmt(state.lanLiveMbps)} Mbps" else "Bắt đầu đo băng thông LAN", fontWeight = FontWeight.Bold)
                        }
                        state.lanResult?.let { r ->
                            Spacer(Modifier.height(8.dp))
                            MetricChip("Thông lượng LAN thực", "${fmt(r.mbps)} Mbps (${fmt(r.totalMegabytes)} MB)", valueColor = SignalGreen)
                        }
                        state.lanError?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it, style = MaterialTheme.typography.bodySmall, color = SignalRed)
                        }
                    }
                }
            }

            SpeedSubTab.PING -> {
                item {
                    val ps = state.pingStats
                    FlukeCard {
                        SectionHeader(title = "Live Ping (/system/bin/ping)", subtitle = "Tự fallback TCP Ping nếu Router/ISP chặn ICMP")
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = state.pingTarget,
                            onValueChange = vm::updatePingTarget,
                            label = { Text("IP / Domain", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Rung cảnh báo khi rớt 2 gói liên tiếp", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            Switch(checked = state.vibrateOnLoss, onCheckedChange = { vm.toggleVibrateOnLoss() })
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { vm.startOrStopPing() },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isPinging) SignalRed else CyanAccent,
                                contentColor = BgDark
                            ),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(if (state.isPinging) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isPinging) "Dừng Ping" else "Bắt đầu Live Ping", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetricChip("MIN", "${fmt(ps.minMs)}", Modifier.weight(1f), SignalGreen)
                            MetricChip("AVG", "${fmt(ps.avgMs)}", Modifier.weight(1f), CyanAccent)
                            MetricChip("MAX", "${fmt(ps.maxMs)}", Modifier.weight(1f), SignalYellow)
                            MetricChip("LOSS", "${ps.lossPercent.toInt()}%", Modifier.weight(1f), if (ps.lossPercent > 0) SignalRed else SignalGreen)
                        }
                        if (ps.samples.size >= 2) {
                            Spacer(Modifier.height(8.dp))
                            SparklineCanvas(
                                values = ps.samples.map { (it.rttMs ?: 0.0).toFloat() },
                                color = SignalGreen,
                                modifier = Modifier.fillMaxWidth().height(100.dp)
                            )
                        }
                    }
                }
                items(state.pingStats.samples.reversed().take(20)) { s ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceVariantDark)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MonoText("#${s.seq} ${s.host}${if (s.usedFallbackTcp) " [TCP]" else ""}", fontSize = 11.sp, color = TextSecondary)
                        MonoText(
                            s.rttMs?.let { "${fmt(it)} ms" + (s.ttl?.let { t -> " (TTL=$t)" } ?: "") } ?: "TIMEOUT",
                            fontSize = 11.sp,
                            color = if (s.rttMs != null) SignalGreen else SignalRed,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            SpeedSubTab.TRACE -> {
                item {
                    FlukeCard {
                        SectionHeader(title = "Visual Geo-Traceroute", subtitle = "Truy vết TTL 1..24 + vẽ tuyến đường lên bản đồ OSMDroid")
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = state.traceTarget,
                                onValueChange = vm::updateTraceTarget,
                                label = { Text("IP / Domain đích", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { vm.startOrStopTrace() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (state.isTracing) SignalRed else CyanAccent,
                                    contentColor = BgDark
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(if (state.isTracing) "Dừng" else "Trace", fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        GeoTraceMap(hops = state.traceHops)
                    }
                }
                items(state.traceHops, key = { it.ttl }) { hop ->
                    FlukeCard(
                        onClick = if (hop.ip != null) {
                            { onOpenCrossTool(CrossToolTarget(hop.ip, "Hop #${hop.ttl} (${hop.ip})", isIp = true)) }
                        } else null
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                MonoText("#${hop.ttl}  ${hop.ip ?: "* * *"}", fontSize = 12.sp, color = if (hop.ip != null) CyanAccent else TextMuted, fontWeight = FontWeight.Bold)
                                if (!hop.hostname.isNullOrBlank()) {
                                    Text(hop.hostname, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                                val meta = listOf(hop.asn, hop.org, hop.city, hop.country).filter { it.isNotBlank() }.joinToString(" • ")
                                if (meta.isNotBlank()) {
                                    Text(meta, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                            }
                            MonoText(
                                hop.rttMs?.let { "${fmt(it)} ms" } ?: "—",
                                fontSize = 12.sp,
                                color = if (hop.rttMs != null) SignalGreen else SignalRed
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SparklineCanvas(
    values: List<Float>,
    color: Color,
    modifier: Modifier = Modifier
) {
    val maxVal = (values.maxOrNull() ?: 10f).coerceAtLeast(1f)
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF070A10))
            .border(1.dp, BorderDark, RoundedCornerShape(8.dp))
            .padding(8.dp)
    ) {
        if (values.size < 2) return@Canvas
        val path = Path()
        val stepX = size.width / (values.size - 1).coerceAtLeast(1)
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = size.height * (1f - (v / maxVal).coerceIn(0f, 1f))
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 3f))
    }
}

@Composable
private fun VideoQoeCard(
    url: String,
    isPlaying: Boolean,
    startupMs: Long?,
    bitrateKbps: Int?,
    rebuffers: Int,
    onUrlChange: (String) -> Unit,
    onToggle: () -> Unit,
    onStats: (Long?, Int?, Int) -> Unit
) {
    val context = LocalContext.current
    FlukeCard {
        SectionHeader(title = "QoE Video Streaming (Media3 ExoPlayer)", subtitle = "Test stream HLS/DASH thực tế")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = url,
            onValueChange = onUrlChange,
            label = { Text("URL luồng video (HLS/DASH/MP4)", fontSize = 12.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onToggle,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = if (isPlaying) SignalRed else CyanAccent, contentColor = BgDark),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(if (isPlaying) "Dừng phát video" else "Test phát Video Streaming", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricChip("Mở video", startupMs?.let { "${it}ms" } ?: "—", Modifier.weight(1f), CyanAccent)
            MetricChip("Bitrate", bitrateKbps?.let { "${it} kbps" } ?: "—", Modifier.weight(1f), SignalGreen)
            MetricChip("Rebuffer", "$rebuffers lần", Modifier.weight(1f), if (rebuffers > 0) SignalYellow else SignalGreen)
        }

        if (isPlaying) {
            Spacer(Modifier.height(8.dp))
            val startTime = remember(url) { System.currentTimeMillis() }
            val exoPlayer = remember(url) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(url))
                    var recordedStartup = false
                    var rebufferCount = 0
                    addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_READY && !recordedStartup) {
                                recordedStartup = true
                                val dt = System.currentTimeMillis() - startTime
                                val br = videoFormat?.bitrate?.takeIf { it > 0 }?.div(1000)
                                onStats(dt, br, rebufferCount)
                            } else if (state == Player.STATE_BUFFERING && recordedStartup) {
                                rebufferCount++
                                onStats(null, videoFormat?.bitrate?.takeIf { it > 0 }?.div(1000), rebufferCount)
                            }
                        }
                    })
                    prepare()
                    playWhenReady = true
                }
            }
            DisposableEffect(exoPlayer) {
                onDispose { exoPlayer.release() }
            }
            AndroidView(
                factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer } },
                modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(8.dp))
            )
        }
    }
}

@Composable
private fun GeoTraceMap(hops: List<TraceHop>) {
    val geoPoints = hops.mapNotNull { h ->
        if (h.lat != null && h.lon != null) h to GeoPoint(h.lat, h.lon) else null
    }
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, BorderDark, RoundedCornerShape(10.dp)),
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                controller.setZoom(3.5)
                controller.setCenter(GeoPoint(16.0, 108.0)) // Vietnam default center
            }
        },
        update = { map ->
            map.overlays.clear()
            if (geoPoints.isNotEmpty()) {
                val line = Polyline().apply {
                    setPoints(geoPoints.map { it.second })
                    outlinePaint.color = android.graphics.Color.CYAN
                    outlinePaint.strokeWidth = 5f
                }
                map.overlays.add(line)
                geoPoints.forEach { (hop, pt) ->
                    val marker = Marker(map).apply {
                        position = pt
                        title = "#${hop.ttl} ${hop.ip}"
                        snippet = "${hop.city} ${hop.country} (${hop.rttMs?.let { fmt(it) } ?: "—"} ms)"
                    }
                    map.overlays.add(marker)
                }
                map.controller.setCenter(geoPoints.last().second)
            }
            map.invalidate()
        }
    )
}

@Composable
private fun OoklaSpeedometerGauge(
    mbps: Double,
    isUpload: Boolean,
    label: String
) {
    // Non-linear scale: 0, 10, 50, 100, 250, 500, 1000 Mbps across 270 deg
    val marks = listOf(0.0, 10.0, 50.0, 100.0, 250.0, 500.0, 1000.0)
    val rawNorm = run {
        val clamped = mbps.coerceIn(0.0, 1000.0)
        var frac = 0.0
        for (i in 0 until marks.lastIndex) {
            if (clamped <= marks[i + 1]) {
                val seg = (clamped - marks[i]) / (marks[i + 1] - marks[i])
                frac = (i + seg) / (marks.size - 1)
                break
            }
        }
        if (clamped >= 1000.0) 1.0 else frac
    }.toFloat()

    val animNorm by animateFloatAsState(
        targetValue = rawNorm,
        animationSpec = tween(durationMillis = 260),
        label = "speedGauge"
    )
    val accent = if (isUpload) SignalGreen else CyanAccent
    val secondaryAccent = if (isUpload) CyanAccent else Color(0xFF2979FF)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(220.dp)) {
            val stroke = 14.dp.toPx()
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(stroke / 2f, stroke / 2f)
            val startAngle = 135f
            val sweepTotal = 270f

            // Track arc
            drawArc(
                color = SurfaceVariantDark,
                startAngle = startAngle,
                sweepAngle = sweepTotal,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )

            // Active gradient arc
            if (animNorm > 0.005f) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(secondaryAccent, accent, accent)),
                    startAngle = startAngle,
                    sweepAngle = sweepTotal * animNorm,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }

            // Scale labels
            val cx = size.width / 2f
            val cy = size.height / 2f
            val labelRadius = arcSize.width / 2f - 22.dp.toPx()
            val tickPaint = android.graphics.Paint().apply {
                color = android.graphics.Color.parseColor("#94A3B8")
                textSize = 9.5.sp.toPx()
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
            }
            marks.forEachIndexed { idx, value ->
                val f = idx.toFloat() / (marks.size - 1)
                val angleRad = Math.toRadians((startAngle + f * sweepTotal).toDouble())
                val tx = cx + (labelRadius * kotlin.math.cos(angleRad)).toFloat()
                val ty = cy + (labelRadius * kotlin.math.sin(angleRad)).toFloat() + 4f
                val lbl = if (value >= 1000.0) "1G" else value.toInt().toString()
                drawContext.canvas.nativeCanvas.drawText(lbl, tx, ty, tickPaint)
            }

            // Smooth needle
            val needleAngle = Math.toRadians((startAngle + animNorm * sweepTotal).toDouble())
            val needleLen = arcSize.width / 2f - 34.dp.toPx()
            val nx = cx + (needleLen * kotlin.math.cos(needleAngle)).toFloat()
            val ny = cy + (needleLen * kotlin.math.sin(needleAngle)).toFloat()
            drawLine(
                color = Color.White,
                start = Offset(cx, cy),
                end = Offset(nx, ny),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = accent, radius = 7.dp.toPx(), center = Offset(cx, cy))
        }

        Column(
            modifier = Modifier.padding(top = 86.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, letterSpacing = 1.sp)
            MonoText(
                text = fmt(mbps),
                color = accent,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )
            MonoText(
                text = "Mbps (${fmt(mbps / 8.0)} MB/s)",
                color = TextMuted,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun DualThroughputGraph(
    dlValues: List<Float>,
    ulValues: List<Float>,
    modifier: Modifier = Modifier
) {
    val maxVal = (maxOf(dlValues.maxOrNull() ?: 10f, ulValues.maxOrNull() ?: 10f)).coerceAtLeast(10f) * 1.15f
    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF070A10))
                .border(1.dp, BorderDark, RoundedCornerShape(8.dp))
                .padding(8.dp)
        ) {
            // Subtle mid horizontal grid
            drawLine(BorderDark, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 1f)

            fun drawSeries(vals: List<Float>, col: Color) {
                if (vals.size < 2) return
                val linePath = Path()
                val fillPath = Path()
                val stepX = size.width / (vals.size - 1).coerceAtLeast(1)
                vals.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val y = size.height * (1f - (v / maxVal).coerceIn(0f, 1f))
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, size.height)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                fillPath.lineTo(size.width, size.height)
                fillPath.close()
                drawPath(fillPath, col.copy(alpha = 0.14f))
                drawPath(linePath, col, style = Stroke(width = 3f, cap = StrokeCap.Round))
            }

            drawSeries(dlValues, CyanAccent)
            drawSeries(ulValues, SignalGreen)
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MonoText("● DL (Cyan)", fontSize = 9.sp, color = CyanAccent)
            MonoText("● UL (Green)", fontSize = 9.sp, color = SignalGreen)
            MonoText("Peak: ${fmt(maxVal / 1.15)} Mbps", fontSize = 9.sp, color = TextMuted)
        }
    }
}

private fun fmt(v: Double): String = String.format(Locale.US, "%.1f", v)
