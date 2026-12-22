package com.netpulse.pro.feature.speed

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import com.netpulse.pro.core.network.PingEngine
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

data class SpeedtestProgress(
    val phase: String = "Sẵn sàng",
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val idlePingMs: Double = 0.0,
    val loadedPingMs: Double = 0.0,
    val jitterMs: Double = 0.0,
    val lossPercent: Double = 0.0,
    val bufferbloatGrade: String = "—",
    val progress: Float = 0f,
    val throughputHistory: List<Float> = emptyList(),
    val isRunning: Boolean = false,
    val errorMessage: String? = null
)

object SpeedtestEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun runFullTest(
        threads: Int = 4,
        onUpdate: (SpeedtestProgress) -> Unit
    ): SpeedtestProgress = withContext(Dispatchers.IO) {
        val history = mutableListOf<Float>()
        val runningFlag = AtomicBoolean(true)

        // 1. Idle Ping
        onUpdate(SpeedtestProgress(phase = "1/3 Đo Idle Ping & Jitter...", progress = 0.08f, isRunning = true))
        val idleStats = PingEngine.pingBurst("1.1.1.1", count = 5, timeoutSec = 2)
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

        // 2. Multi-threaded Download + Loaded Ping
        val dlBytes = AtomicLong(0L)
        val loadedRtts = mutableListOf<Double>()
        val dlStartNs = System.nanoTime()
        val dlDurationMs = 7000L

        val dlSuccess = runCatching {
            coroutineScope {
                val pingJob = async {
                    while (runningFlag.get() && (System.nanoTime() - dlStartNs) / 1_000_000 < dlDurationMs) {
                        val s = PingEngine.pingOnce("1.1.1.1", timeoutSec = 1)
                        s.rttMs?.let { synchronized(loadedRtts) { loadedRtts.add(it) } }
                        delay(600L)
                    }
                }
                val tickerJob = async {
                    while (runningFlag.get() && (System.nanoTime() - dlStartNs) / 1_000_000 < dlDurationMs) {
                        val elapsedSec = ((System.nanoTime() - dlStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                        val mbps = (dlBytes.get() * 8.0) / elapsedSec / 1_000_000.0
                        history.add(mbps.toFloat())
                        val p = 0.1f + (elapsedSec / 7.0).toFloat().coerceIn(0f, 1f) * 0.45f
                        onUpdate(
                            SpeedtestProgress(
                                phase = "2/3 Đang đo Download đa luồng ($threads luồng)...",
                                downloadMbps = mbps,
                                idlePingMs = idlePing,
                                loadedPingMs = synchronized(loadedRtts) { loadedRtts.lastOrNull() ?: idlePing },
                                jitterMs = jitter,
                                lossPercent = loss,
                                progress = p,
                                throughputHistory = history.toList(),
                                isRunning = true
                            )
                        )
                        delay(250L)
                    }
                }
                val workers = (1..threads).map {
                    async {
                        val buf = ByteArray(32 * 1024)
                        while ((System.nanoTime() - dlStartNs) / 1_000_000 < dlDurationMs) {
                            runCatching {
                                val req = Request.Builder()
                                    .url("https://speed.cloudflare.com/__down?bytes=20000000")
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
                workers.awaitAll()
                runningFlag.set(false)
                pingJob.await()
                tickerJob.await()
            }
        }.isSuccess

        val dlElapsedSec = ((System.nanoTime() - dlStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
        val finalDlMbps = if (dlSuccess) (dlBytes.get() * 8.0) / dlElapsedSec / 1_000_000.0 else 0.0

        // 3. Multi-threaded Upload
        val ulBytes = AtomicLong(0L)
        val ulStartNs = System.nanoTime()
        val ulDurationMs = 6000L
        val ulRunning = AtomicBoolean(true)

        coroutineScope {
            val ticker = async {
                while (ulRunning.get() && (System.nanoTime() - ulStartNs) / 1_000_000 < ulDurationMs) {
                    val elapsedSec = ((System.nanoTime() - ulStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                    val mbps = (ulBytes.get() * 8.0) / elapsedSec / 1_000_000.0
                    val p = 0.55f + (elapsedSec / 6.0).toFloat().coerceIn(0f, 1f) * 0.42f
                    onUpdate(
                        SpeedtestProgress(
                            phase = "3/3 Đang đo Upload đa luồng ($threads luồng)...",
                            downloadMbps = finalDlMbps,
                            uploadMbps = mbps,
                            idlePingMs = idlePing,
                            loadedPingMs = synchronized(loadedRtts) { if (loadedRtts.isNotEmpty()) loadedRtts.average() else idlePing },
                            jitterMs = jitter,
                            lossPercent = loss,
                            progress = p,
                            throughputHistory = history.toList(),
                            isRunning = true
                        )
                    )
                    delay(250L)
                }
            }
            val ulWorkers = (1..minOf(threads, 3)).map {
                async {
                    val chunk = ByteArray(16 * 1024) { 0x41 }
                    val chunkSizeTotal = 2 * 1024 * 1024L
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
            ticker.await()
        }

        val ulElapsedSec = ((System.nanoTime() - ulStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
        val finalUlMbps = (ulBytes.get() * 8.0) / ulElapsedSec / 1_000_000.0
        val avgLoadedPing = synchronized(loadedRtts) { if (loadedRtts.isNotEmpty()) loadedRtts.average() else idlePing }
        val bloatDelta = abs(avgLoadedPing - idlePing)
        val grade = when {
            bloatDelta < 5 -> "A+"
            bloatDelta < 30 -> "A"
            bloatDelta < 60 -> "B"
            bloatDelta < 150 -> "C"
            bloatDelta < 300 -> "D"
            else -> "F"
        }

        val result = SpeedtestProgress(
            phase = "Hoàn tất",
            downloadMbps = finalDlMbps,
            uploadMbps = finalUlMbps,
            idlePingMs = idlePing,
            loadedPingMs = avgLoadedPing,
            jitterMs = jitter,
            lossPercent = loss,
            bufferbloatGrade = grade,
            progress = 1f,
            throughputHistory = history.toList(),
            isRunning = false
        )
        onUpdate(result)
        result
    }
}
