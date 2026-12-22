package com.netpulse.pro.feature.dashboard

import com.netpulse.pro.core.model.AutoAuditReport
import com.netpulse.pro.core.model.AutoAuditStepResult
import com.netpulse.pro.core.model.WifiBand
import com.netpulse.pro.core.network.ChannelRatingEngine
import com.netpulse.pro.core.network.DnsEngine
import com.netpulse.pro.core.network.NetworkInfoProvider
import com.netpulse.pro.core.network.PingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

object AutoAuditEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val RISKY_ROUTER_PORTS = listOf(
        21 to "FTP",
        23 to "Telnet",
        445 to "SMB",
        7547 to "TR-069",
        8080 to "HTTP-Alt"
    )

    suspend fun runFullAudit(
        networkInfoProvider: NetworkInfoProvider,
        onProgress: (stepIndex: Int, stepTitle: String) -> Unit
    ): AutoAuditReport = withContext(Dispatchers.IO) {
        val info = networkInfoProvider.readLiveNetworkInfo(includeCachedWan = true)
        val steps = mutableListOf<AutoAuditStepResult>()
        val recommendations = mutableListOf<String>()

        // 1. Wi-Fi Channel Interference Check (20 pts)
        onProgress(1, "Đang kiểm tra nhiễu kênh Wi-Fi...")
        val aps = networkInfoProvider.getCurrentScanResults(info.bssid)
        val currentBand = ChannelRatingEngine.frequencyToBand(info.frequencyMhz)
        val currentScore = if (info.isWifi && info.channel > 0) {
            ChannelRatingEngine.rateChannels(aps, currentBand)
                .firstOrNull { it.channel == info.channel }
        } else null
        val bestCh = if (info.isWifi) ChannelRatingEngine.recommendBestChannel(aps, currentBand) else null
        val wifiPts = when {
            !info.isWifi -> 10
            currentScore == null -> 15
            else -> ((currentScore.scoreStars / 5.0) * 20.0).toInt().coerceIn(2, 20)
        }
        val wifiDetail = when {
            !info.isWifi -> "Đang dùng ${if (info.isCellular) "4G/5G" else "ngoại tuyến"}, bỏ qua chấm nhiễu Wi-Fi."
            currentScore == null -> "Chưa có dữ liệu quét kênh (kiểm tra quyền Vị trí/GPS)."
            else -> "Kênh ${info.channel} (${currentBand.label}) đạt ${currentScore.scoreStars}/5★ (${currentScore.apCount} AP trùng, ${currentScore.overlappingCount} lân cận)."
        }
        if (info.isWifi && currentScore != null && currentScore.scoreStars < 3.5 && bestCh != null && bestCh.channel != info.channel) {
            recommendations.add("Đổi kênh Router từ CH ${info.channel} sang CH ${bestCh.channel} (${bestCh.scoreStars}★) để giảm nhiễu.")
        }
        if (info.isWifi && info.rssi < -70) {
            recommendations.add("Tín hiệu Wi-Fi yếu (${info.rssi} dBm), cân nhắc bố trí lại AP hoặc thêm node Mesh.")
        }
        steps.add(AutoAuditStepResult("wifi", "1. Nhiễu kênh Wi-Fi", wifiDetail, wifiPts, 20, wifiPts >= 14))

        // 2. Ping Gateway & Internet (20 pts)
        onProgress(2, "Đang đo độ trễ Gateway & Internet...")
        val gwStats = if (info.gatewayIp != "—") PingEngine.pingBurst(info.gatewayIp, count = 4, timeoutSec = 2) else null
        val inetStats = PingEngine.pingBurst("1.1.1.1", count = 4, timeoutSec = 2)
        var pingPts = 0
        if (gwStats != null && gwStats.received > 0) {
            pingPts += when {
                gwStats.avgMs < 5 && gwStats.lossPercent == 0.0 -> 10
                gwStats.avgMs < 15 && gwStats.lossPercent == 0.0 -> 8
                gwStats.lossPercent < 25 -> 5
                else -> 2
            }
        }
        if (inetStats.received > 0) {
            pingPts += when {
                inetStats.avgMs < 35 && inetStats.lossPercent == 0.0 -> 10
                inetStats.avgMs < 70 && inetStats.lossPercent == 0.0 -> 8
                inetStats.lossPercent < 25 -> 5
                else -> 2
            }
        }
        val pingDetail = buildString {
            append(if (gwStats != null && gwStats.received > 0) "GW: ${fmt(gwStats.avgMs)}ms (${gwStats.lossPercent.toInt()}% loss)" else "GW: Không phản hồi")
            append(" | ")
            append(if (inetStats.received > 0) "1.1.1.1: ${fmt(inetStats.avgMs)}ms (${inetStats.lossPercent.toInt()}% loss)" else "1.1.1.1: Mất kết nối")
        }
        if (gwStats != null && gwStats.avgMs > 15) {
            recommendations.add("Độ trễ nội bộ tới Gateway cao (${fmt(gwStats.avgMs)} ms) — kiểm tra sóng Wi-Fi hoặc quá tải Router.")
        }
        if (inetStats.lossPercent > 0) {
            recommendations.add("Có rớt gói ra Internet (${inetStats.lossPercent.toInt()}%) — kiểm tra đường truyền nhà mạng.")
        }
        steps.add(AutoAuditStepResult("ping", "2. Ping Gateway & Internet", pingDetail, pingPts, 20, pingPts >= 14))

        // 3. DNS Benchmark (20 pts)
        onProgress(3, "Đang đo benchmark DNS...")
        val ispDns = info.dnsServers.firstOrNull()
        val dnsResults = DnsEngine.benchmark(ispDns, listOf("google.com", "cloudflare.com"))
        val fastest = dnsResults.firstOrNull { it.avgMs != null }
        val dnsPts = when {
            fastest?.avgMs == null -> 0
            fastest.avgMs < 30 -> 20
            fastest.avgMs < 60 -> 16
            fastest.avgMs < 120 -> 11
            else -> 6
        }
        val dnsDetail = if (fastest?.avgMs != null) {
            "Nhanh nhất: ${fastest.name} (${fastest.serverIp}) ~ ${fmt(fastest.avgMs)} ms"
        } else {
            "Không phân giải được DNS (kiểm tra kết nối Internet)."
        }
        if (fastest != null && ispDns != null && fastest.serverIp != ispDns) {
            recommendations.add("Đổi DNS trên Router sang ${fastest.serverIp} (${fastest.name}) để tăng tốc độ phản hồi web.")
        }
        steps.add(AutoAuditStepResult("dns", "3. DNS Benchmark", dnsDetail, dnsPts, 20, dnsPts >= 14))

        // 4. Quick Speedtest + Loaded Ping / Bufferbloat (20 pts)
        onProgress(4, "Đang đo tốc độ tải & Bufferbloat...")
        val idleMs = inetStats.avgMs
        val dlMbps = measureQuickDownloadMbps()
        val loadedSample = PingEngine.pingOnce("1.1.1.1", timeoutSec = 2)
        val loadedMs = loadedSample.rttMs ?: idleMs
        val deltaMs = (loadedMs - idleMs).coerceAtLeast(0.0)
        val grade = when {
            dlMbps <= 0.0 -> "—"
            deltaMs < 5 -> "A+"
            deltaMs < 30 -> "A"
            deltaMs < 60 -> "B"
            deltaMs < 150 -> "C"
            deltaMs < 300 -> "D"
            else -> "F"
        }
        val speedPts = when {
            dlMbps >= 80 && deltaMs < 30 -> 20
            dlMbps >= 30 && deltaMs < 60 -> 16
            dlMbps >= 10 -> 11
            dlMbps > 0 -> 6
            else -> 0
        }
        val speedDetail = if (dlMbps > 0) {
            "Download: ${fmt(dlMbps)} Mbps | Loaded Ping: ${fmt(loadedMs)}ms | Bufferbloat: $grade"
        } else {
            "Không đo được tốc độ tải (mạng offline hoặc bị chặn)."
        }
        if (grade in listOf("D", "F")) {
            recommendations.add("Router bị Bufferbloat nặng (hạng $grade, trễ tăng +${fmt(deltaMs)}ms) — nên bật QoS/SQM (CAKE/fq_codel).")
        }
        steps.add(AutoAuditStepResult("speed", "4. Speedtest & Bufferbloat", speedDetail, speedPts, 20, speedPts >= 14))

        // 5. Router Sensitive Port Check (20 pts)
        onProgress(5, "Đang kiểm tra cổng nhạy cảm Router...")
        val openRisky = mutableListOf<String>()
        if (info.gatewayIp != "—") {
            for ((port, name) in RISKY_ROUTER_PORTS) {
                if (PingEngine.tcpPing(info.gatewayIp, port, 450) != null) {
                    openRisky.add("$port ($name)")
                }
            }
        }
        val secPts = when {
            info.gatewayIp == "—" -> 10
            openRisky.isEmpty() -> 20
            openRisky.size == 1 -> 12
            else -> 5
        }
        val secDetail = when {
            info.gatewayIp == "—" -> "Không xác định được Gateway."
            openRisky.isEmpty() -> "An toàn: Gateway ${info.gatewayIp} đóng hết cổng nhạy cảm (21, 23, 445, 7547, 8080)."
            else -> "Phát hiện cổng mở trên ${info.gatewayIp}: ${openRisky.joinToString(", ")}"
        }
        if (openRisky.isNotEmpty()) {
            recommendations.add("Tắt dịch vụ không cần thiết trên Router: ${openRisky.joinToString(", ")} để tránh bị tấn công.")
        }
        steps.add(AutoAuditStepResult("security", "5. Bảo mật cổng Router", secDetail, secPts, 20, secPts >= 14))

        val totalScore = steps.sumOf { it.score }.coerceIn(0, 100)
        if (recommendations.isEmpty()) {
            recommendations.add("Hệ thống mạng hoạt động ổn định, không phát hiện vấn đề nghiêm trọng.")
        }

        AutoAuditReport(
            totalScore = totalScore,
            steps = steps,
            recommendations = recommendations,
            ssid = info.ssid,
            bssid = info.bssid,
            wanIp = info.wanIp,
            ispName = info.ispName
        )
    }

    private fun measureQuickDownloadMbps(): Double {
        return runCatching {
            val bytesToFetch = 5_000_000
            val req = Request.Builder()
                .url("https://speed.cloudflare.com/__down?bytes=$bytesToFetch")
                .build()
            val startNs = System.nanoTime()
            var totalBytes = 0L
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching 0.0
                val stream = resp.body?.byteStream() ?: return@runCatching 0.0
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    totalBytes += read
                }
            }
            val elapsedSec = (System.nanoTime() - startNs) / 1_000_000_000.0
            if (elapsedSec > 0.05) (totalBytes * 8.0) / elapsedSec / 1_000_000.0 else 0.0
        }.getOrDefault(0.0)
    }

    private fun fmt(v: Double): String = String.format(Locale.US, "%.1f", v)
}
