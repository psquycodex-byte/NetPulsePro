package com.netpulse.pro.core.network

import com.netpulse.pro.core.model.PingSample
import com.netpulse.pro.core.model.PingStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs

object PingEngine {

    private val TIME_REGEX = Regex("time=([0-9]+(?:\\.[0-9]+)?)\\s*ms", RegexOption.IGNORE_CASE)
    private val TTL_REGEX = Regex("ttl=([0-9]+)", RegexOption.IGNORE_CASE)

    /**
     * Parses a single stdout line from `/system/bin/ping`.
     */
    fun parsePingLine(line: String, seq: Int, host: String): PingSample? {
        val timeMatch = TIME_REGEX.find(line) ?: return null
        val rtt = timeMatch.groupValues[1].toDoubleOrNull() ?: return null
        val ttl = TTL_REGEX.find(line)?.groupValues?.get(1)?.toIntOrNull()
        return PingSample(seq = seq, host = host, rttMs = rtt, ttl = ttl, usedFallbackTcp = false)
    }

    /**
     * Executes a single real ICMP echo via `/system/bin/ping` with TCP probe fallback.
     */
    suspend fun pingOnce(
        host: String,
        seq: Int = 1,
        timeoutSec: Int = 2,
        fallbackPorts: List<Int> = listOf(443, 80, 53, 22)
    ): PingSample = withContext(Dispatchers.IO) {
        val sanitized = host.trim()
        if (sanitized.isEmpty()) {
            return@withContext PingSample(seq = seq, host = host, rttMs = null, ttl = null)
        }

        // 1. Try real /system/bin/ping
        val icmpResult = runCatching {
            val pb = ProcessBuilder(
                "/system/bin/ping",
                "-c", "1",
                "-W", timeoutSec.coerceIn(1, 5).toString(),
                sanitized
            )
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            var parsed: PingSample? = null
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val sample = parsePingLine(line!!, seq, sanitized)
                if (sample != null) parsed = sample
            }
            proc.waitFor()
            parsed
        }.getOrNull()

        if (icmpResult != null) return@withContext icmpResult

        // 2. Fallback TCP Ping when ICMP is blocked by router/firewall/carrier
        for (port in fallbackPorts) {
            val tcpRtt = tcpPing(sanitized, port, timeoutSec * 700)
            if (tcpRtt != null) {
                return@withContext PingSample(
                    seq = seq,
                    host = sanitized,
                    rttMs = tcpRtt,
                    ttl = null,
                    usedFallbackTcp = true
                )
            }
        }

        PingSample(seq = seq, host = sanitized, rttMs = null, ttl = null)
    }

    fun tcpPing(host: String, port: Int, timeoutMs: Int = 1000): Double? {
        return runCatching {
            Socket().use { socket ->
                val start = System.nanoTime()
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                val end = System.nanoTime()
                (end - start) / 1_000_000.0
            }
        }.getOrNull()
    }

    suspend fun pingBurst(host: String, count: Int = 4, timeoutSec: Int = 2): PingStats {
        val samples = mutableListOf<PingSample>()
        for (i in 1..count) {
            samples.add(pingOnce(host, seq = i, timeoutSec = timeoutSec))
        }
        return computeStats(host, samples)
    }

    fun computeStats(host: String, samples: List<PingSample>): PingStats {
        val transmitted = samples.size
        val validRtts = samples.mapNotNull { it.rttMs }
        val received = validRtts.size
        val loss = if (transmitted > 0) ((transmitted - received) * 100.0 / transmitted) else 0.0
        val min = validRtts.minOrNull() ?: 0.0
        val max = validRtts.maxOrNull() ?: 0.0
        val avg = if (validRtts.isNotEmpty()) validRtts.average() else 0.0
        val jitter = if (validRtts.size >= 2) {
            var diffSum = 0.0
            for (i in 1 until validRtts.size) {
                diffSum += abs(validRtts[i] - validRtts[i - 1])
            }
            diffSum / (validRtts.size - 1)
        } else 0.0

        return PingStats(
            host = host,
            transmitted = transmitted,
            received = received,
            minMs = min,
            avgMs = avg,
            maxMs = max,
            jitterMs = jitter,
            lossPercent = loss,
            samples = samples
        )
    }

    /**
     * Runs traceroute hop with specific TTL using `/system/bin/ping -t <ttl>`.
     */
    suspend fun pingWithTtl(host: String, ttl: Int, timeoutSec: Int = 2): Pair<String?, Double?> =
        withContext(Dispatchers.IO) {
            val fromIpRegex = Regex("From\\s+([0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+|\\S+)", RegexOption.IGNORE_CASE)
            val replyIpRegex = Regex("bytes from\\s+([0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+|\\S+)", RegexOption.IGNORE_CASE)
            runCatching {
                val startNs = System.nanoTime()
                val pb = ProcessBuilder(
                    "/system/bin/ping",
                    "-c", "1",
                    "-t", ttl.coerceIn(1, 64).toString(),
                    "-W", timeoutSec.coerceIn(1, 4).toString(),
                    host.trim()
                )
                pb.redirectErrorStream(true)
                val proc = pb.start()
                val output = proc.inputStream.bufferedReader().readText()
                proc.waitFor()
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

                val timeMatch = TIME_REGEX.find(output)?.groupValues?.get(1)?.toDoubleOrNull()
                val replyMatch = replyIpRegex.find(output)?.groupValues?.get(1)?.trimEnd(':')
                if (replyMatch != null) {
                    return@runCatching replyMatch to (timeMatch ?: elapsedMs)
                }
                val fromMatch = fromIpRegex.find(output)?.groupValues?.get(1)?.trimEnd(':', ',')
                if (fromMatch != null) {
                    return@runCatching fromMatch to elapsedMs
                }
                null to null
            }.getOrDefault(null to null)
        }
}
