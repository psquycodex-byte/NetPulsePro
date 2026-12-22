package com.netpulse.pro.feature.speed

import com.netpulse.pro.core.network.PingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

data class SpeedtestProgress(
    val phase: String = "Sẵn sàng",
    val serverLabel: String = "Cloudflare Edge",
    val liveMbps: Double = 0.0,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val idlePingMs: Double = 0.0,
    val loadedPingMs: Double = 0.0,
    val dlLoadedPingMs: Double = 0.0,
    val ulLoadedPingMs: Double = 0.0,
    val jitterMs: Double = 0.0,
    val lossPercent: Double = 0.0,
    val bufferbloatGrade: String = "—",
    val progress: Float = 0f,
    val throughputHistory: List<Float> = emptyList(),
    val ulHistory: List<Float> = emptyList(),
    val isMeasuringUpload: Boolean = false,
    val isRunning: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Ookla / Waveform-grade multi-threaded speedtest engine.
 * Fixes the 0.0 Mbps download bug caused by coroutineScope failure cancellation,
 * adds warm-up trimming, sliding-window live throughput, multi-CDN fallback,
 * and separate Download / Upload Loaded Ping measurements.
 */
object SpeedtestEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .protocols(listOf(Protocol.HTTP_1_1)) // Avoid HTTP/2 single-TCP-conn bottleneck during multi-stream test
        .connectionPool(ConnectionPool(8, 30, TimeUnit.SECONDS))
        .build()

    private val DOWNLOAD_ENDPOINTS = listOf(
        "Cloudflare Edge" to "https://speed.cloudflare.com/__down?bytes=25000000",
        "OVH Singapore/EU" to "https://proof.ovh.net/files/100Mb.dat",
        "Hetzner Speed" to "https://nbg1-speed.hetzner.com/100MB.bin"
    )

    suspend fun runFullTest(
        threads: Int = 4,
        onUpdate: (SpeedtestProgress) -> Unit
    ): SpeedtestProgress = withContext(Dispatchers.IO) {
        val dlHistory = mutableListOf<Float>()
        val ulHistory = mutableListOf<Float>()

        // 1. Idle Ping + Jitter + Loss (6 samples)
        onUpdate(SpeedtestProgress(phase = "1/3 Đo Idle Ping & Jitter...", progress = 0.06f, isRunning = true))
        val idleStats = PingEngine.pingBurst("1.1.1.1", count = 6, timeoutSec = 2)
        if (idleStats.received == 0) {
            val fail = SpeedtestProgress(
                phase = "Lỗi kết nối",
                isRunning = false,
                errorMessage = "Không thể kết nối Internet (1.1.1.1 timeout)."
            )
            onUpdate(fail)
            return@withContext fail
        }

        val idlePing = idleStats.avgMs
        val jitter = idleStats.jitterMs
        val loss = idleStats.lossPercent

        // Select fastest reachable download CDN
        var selectedLabel = DOWNLOAD_ENDPOINTS.first().first
        var selectedUrl = DOWNLOAD_ENDPOINTS.first().second
        for ((label, url) in DOWNLOAD_ENDPOINTS) {
            val ok = runCatching {
                val req = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
                client.newCall(req).execute().use { resp -> resp.isSuccessful }
            }.getOrDefault(false)
            if (ok) {
                selectedLabel = label
                selectedUrl = url
                break
            }
        }

        // 2. Multi-threaded Download + DL Loaded Ping (8s, warm-up 1.2s trimmed for final accuracy)
        val dlBytes = AtomicLong(0L)
        val dlLoadedRtts = mutableListOf<Double>()
        val dlRunning = AtomicBoolean(true)
        val dlStartNs = System.nanoTime()
        val dlDurationMs = 8000L
        val warmUpMs = 1200L
        var dlSteadyStartBytes = -1L
        var dlSteadyStartNs = -1L

        supervisorScope {
            val pingJob = async {
                while (dlRunning.get() && (System.nanoTime() - dlStartNs) / 1_000_000 < dlDurationMs) {
                    runCatching {
                        val s = PingEngine.pingOnce("1.1.1.1", timeoutSec = 1)
                        s.rttMs?.let { synchronized(dlLoadedRtts) { dlLoadedRtts.add(it) } }
                    }
                    delay(500L)
                }
            }

            val tickerJob = async {
                var lastBytes = 0L
                var lastNs = dlStartNs
                var smoothMbps = 0.0
                while (dlRunning.get() && (System.nanoTime() - dlStartNs) / 1_000_000 < dlDurationMs) {
                    delay(200L)
                    val nowNs = System.nanoTime()
                    val elapsedMs = (nowNs - dlStartNs) / 1_000_000
                    val curBytes = dlBytes.get()

                    if (elapsedMs >= warmUpMs && dlSteadyStartBytes < 0) {
                        dlSteadyStartBytes = curBytes
                        dlSteadyStartNs = nowNs
                    }

                    val dtSec = ((nowNs - lastNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    val instantMbps = ((curBytes - lastBytes).coerceAtLeast(0L) * 8.0) / dtSec / 1_000_000.0
                    smoothMbps = if (smoothMbps == 0.0) instantMbps else smoothMbps * 0.45 + instantMbps * 0.55
                    lastBytes = curBytes
                    lastNs = nowNs

                    dlHistory.add(smoothMbps.toFloat())
                    val p = 0.10f + (elapsedMs.toFloat() / dlDurationMs).coerceIn(0f, 1f) * 0.44f
                    onUpdate(
                        SpeedtestProgress(
                            phase = "2/3 Download đa luồng ($threads luồng) • $selectedLabel",
                            serverLabel = selectedLabel,
                            liveMbps = smoothMbps,
                            downloadMbps = smoothMbps,
                            idlePingMs = idlePing,
                            dlLoadedPingMs = synchronized(dlLoadedRtts) { dlLoadedRtts.lastOrNull() ?: idlePing },
                            loadedPingMs = synchronized(dlLoadedRtts) { dlLoadedRtts.lastOrNull() ?: idlePing },
                            jitterMs = jitter,
                            lossPercent = loss,
                            progress = p,
                            throughputHistory = dlHistory.toList(),
                            ulHistory = emptyList(),
                            isMeasuringUpload = false,
                            isRunning = true
                        )
                    )
                }
            }

            val dlWorkers = (1..threads).map { idx ->
                async {
                    val buf = ByteArray(64 * 1024)
                    val workerUrl = if (idx == 0) selectedUrl else selectedUrl
                    while ((System.nanoTime() - dlStartNs) / 1_000_000 < dlDurationMs) {
                        runCatching {
                            val req = Request.Builder()
                                .url(workerUrl)
                                .header("Cache-Control", "no-cache")
                                .header("Connection", "keep-alive")
                                .build()
                            client.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use
                                val stream = resp.body?.byteStream() ?: return@use
                                while ((System.nanoTime() - dlStartNs) / 1_000_000 < dlDurationMs) {
                                    val r = stream.read(buf)
                                    if (r <= 0) break
                                    dlBytes.addAndGet(r.toLong())
                                }
                            }
                        }
                    }
                }
            }

            dlWorkers.awaitAll()
            dlRunning.set(false)
            runCatching { pingJob.await() }
            runCatching { tickerJob.await() }
        }

        val dlEndNs = System.nanoTime()
        val finalDlBytes = dlBytes.get()
        val finalDlMbps = if (dlSteadyStartBytes >= 0 && finalDlBytes > dlSteadyStartBytes && (dlEndNs - dlSteadyStartNs) > 300_000_000L) {
            val steadySec = (dlEndNs - dlSteadyStartNs) / 1_000_000_000.0
            ((finalDlBytes - dlSteadyStartBytes) * 8.0) / steadySec / 1_000_000.0
        } else {
            val totalSec = ((dlEndNs - dlStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
            (finalDlBytes * 8.0) / totalSec / 1_000_000.0
        }
        val avgDlLoadedPing = synchronized(dlLoadedRtts) { if (dlLoadedRtts.isNotEmpty()) dlLoadedRtts.average() else idlePing }

        // 3. Multi-threaded Upload + UL Loaded Ping (7s, warm-up 1.2s trimmed)
        val ulBytes = AtomicLong(0L)
        val ulLoadedRtts = mutableListOf<Double>()
        val ulRunning = AtomicBoolean(true)
        val ulStartNs = System.nanoTime()
        val ulDurationMs = 7000L
        var ulSteadyStartBytes = -1L
        var ulSteadyStartNs = -1L

        supervisorScope {
            val ulPingJob = async {
                while (ulRunning.get() && (System.nanoTime() - ulStartNs) / 1_000_000 < ulDurationMs) {
                    runCatching {
                        val s = PingEngine.pingOnce("1.1.1.1", timeoutSec = 1)
                        s.rttMs?.let { synchronized(ulLoadedRtts) { ulLoadedRtts.add(it) } }
                    }
                    delay(500L)
                }
            }

            val ticker = async {
                var lastBytes = 0L
                var lastNs = ulStartNs
                var smoothMbps = 0.0
                while (ulRunning.get() && (System.nanoTime() - ulStartNs) / 1_000_000 < ulDurationMs) {
                    delay(200L)
                    val nowNs = System.nanoTime()
                    val elapsedMs = (nowNs - ulStartNs) / 1_000_000
                    val curBytes = ulBytes.get()

                    if (elapsedMs >= warmUpMs && ulSteadyStartBytes < 0) {
                        ulSteadyStartBytes = curBytes
                        ulSteadyStartNs = nowNs
                    }

                    val dtSec = ((nowNs - lastNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    val instantMbps = ((curBytes - lastBytes).coerceAtLeast(0L) * 8.0) / dtSec / 1_000_000.0
                    smoothMbps = if (smoothMbps == 0.0) instantMbps else smoothMbps * 0.45 + instantMbps * 0.55
                    lastBytes = curBytes
                    lastNs = nowNs

                    ulHistory.add(smoothMbps.toFloat())
                    val p = 0.54f + (elapsedMs.toFloat() / ulDurationMs).coerceIn(0f, 1f) * 0.44f
                    onUpdate(
                        SpeedtestProgress(
                            phase = "3/3 Upload đa luồng ($threads luồng) • Cloudflare Edge",
                            serverLabel = selectedLabel,
                            liveMbps = smoothMbps,
                            downloadMbps = finalDlMbps,
                            uploadMbps = smoothMbps,
                            idlePingMs = idlePing,
                            dlLoadedPingMs = avgDlLoadedPing,
                            ulLoadedPingMs = synchronized(ulLoadedRtts) { ulLoadedRtts.lastOrNull() ?: idlePing },
                            loadedPingMs = synchronized(ulLoadedRtts) { ulLoadedRtts.lastOrNull() ?: avgDlLoadedPing },
                            jitterMs = jitter,
                            lossPercent = loss,
                            progress = p,
                            throughputHistory = dlHistory.toList(),
                            ulHistory = ulHistory.toList(),
                            isMeasuringUpload = true,
                            isRunning = true
                        )
                    )
                }
            }

            val ulWorkers = (1..minOf(threads, 4)).map {
                async {
                    val chunk = ByteArray(32 * 1024) { 0x41 }
                    val chunkSizeTotal = 4 * 1024 * 1024L
                    while ((System.nanoTime() - ulStartNs) / 1_000_000 < ulDurationMs) {
                        runCatching {
                            val body = object : RequestBody() {
                                override fun contentType() = "application/octet-stream".toMediaType()
                                override fun contentLength(): Long = chunkSizeTotal
                                override fun writeTo(sink: BufferedSink) {
                                    var written = 0L
                                    while (written < chunkSizeTotal && (System.nanoTime() - ulStartNs) / 1_000_000 < ulDurationMs) {
                                        val toWrite = minOf(chunk.size.toLong(), chunkSizeTotal - written).toInt()
                                        sink.write(chunk, 0, toWrite)
                                        written += toWrite
                                        ulBytes.addAndGet(toWrite.toLong())
                                    }
                                    sink.flush()
                                }
                            }
                            val req = Request.Builder()
                                .url("https://speed.cloudflare.com/__up")
                                .post(body)
                                .build()
                            client.newCall(req).execute().close()
                        }
                    }
                }
            }

            ulWorkers.awaitAll()
            ulRunning.set(false)
            runCatching { ulPingJob.await() }
            runCatching { ticker.await() }
        }

        val ulEndNs = System.nanoTime()
        val finalUlBytes = ulBytes.get()
        val finalUlMbps = if (ulSteadyStartBytes >= 0 && finalUlBytes > ulSteadyStartBytes && (ulEndNs - ulSteadyStartNs) > 300_000_000L) {
            val steadySec = (ulEndNs - ulSteadyStartNs) / 1_000_000_000.0
            ((finalUlBytes - ulSteadyStartBytes) * 8.0) / steadySec / 1_000_000.0
        } else {
            val totalSec = ((ulEndNs - ulStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
            (finalUlBytes * 8.0) / totalSec / 1_000_000.0
        }

        val avgUlLoadedPing = synchronized(ulLoadedRtts) { if (ulLoadedRtts.isNotEmpty()) ulLoadedRtts.average() else idlePing }
        val worstLoadedPing = maxOf(avgDlLoadedPing, avgUlLoadedPing)
        val bloatDelta = abs(worstLoadedPing - idlePing)
        val grade = when {
            bloatDelta < 5 -> "A+"
            bloatDelta < 30 -> "A"
            bloatDelta < 60 -> "B"
            bloatDelta < 150 -> "C"
            bloatDelta < 300 -> "D"
            else -> "F"
        }

        val result = SpeedtestProgress(
            phase = "Hoàn tất • $selectedLabel",
            serverLabel = selectedLabel,
            liveMbps = finalDlMbps,
            downloadMbps = finalDlMbps,
            uploadMbps = finalUlMbps,
            idlePingMs = idlePing,
            dlLoadedPingMs = avgDlLoadedPing,
            ulLoadedPingMs = avgUlLoadedPing,
            loadedPingMs = worstLoadedPing,
            jitterMs = jitter,
            lossPercent = loss,
            bufferbloatGrade = grade,
            progress = 1f,
            throughputHistory = dlHistory.toList(),
            ulHistory = ulHistory.toList(),
            isMeasuringUpload = false,
            isRunning = false,
            errorMessage = if (finalDlMbps <= 0.1) "Cảnh báo: không tải được dữ liệu từ CDN. Thử chuyển mạng hoặc tắt VPN." else null
        )
        onUpdate(result)
        result
    }
}
