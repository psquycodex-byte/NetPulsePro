package com.netpulse.pro.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xbill.DNS.DClass
import org.xbill.DNS.Lookup
import org.xbill.DNS.Message
import org.xbill.DNS.Name
import org.xbill.DNS.Record
import org.xbill.DNS.ReverseMap
import org.xbill.DNS.SimpleResolver
import org.xbill.DNS.Type
import java.time.Duration

data class DnsRecordEntry(
    val type: String,
    val name: String,
    val ttl: Long,
    val value: String
)

data class DnsBenchmarkResult(
    val name: String,
    val serverIp: String,
    val avgMs: Double?,
    val minMs: Double?,
    val maxMs: Double?,
    val successCount: Int,
    val totalCount: Int
)

object DnsEngine {

    val BENCHMARK_SERVERS = listOf(
        "Cloudflare" to "1.1.1.1",
        "Google" to "8.8.8.8",
        "Quad9" to "9.9.9.9",
        "OpenDNS" to "208.67.222.222"
    )

    suspend fun lookup(
        domain: String,
        recordType: String = "A",
        serverIp: String? = null
    ): Result<Pair<List<DnsRecordEntry>, Long>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanDomain = domain.trim().removePrefix("https://").removePrefix("http://").substringBefore("/")
            val dnsType = when (recordType.uppercase()) {
                "A" -> Type.A
                "AAAA" -> Type.AAAA
                "CNAME" -> Type.CNAME
                "MX" -> Type.MX
                "TXT" -> Type.TXT
                "NS" -> Type.NS
                "PTR" -> Type.PTR
                else -> Type.A
            }

            val queryName = if (dnsType == Type.PTR && CidrCalculator.isValidIpv4(cleanDomain)) {
                ReverseMap.fromAddress(cleanDomain)
            } else {
                Name.fromString(if (cleanDomain.endsWith(".")) cleanDomain else "$cleanDomain.")
            }

            val resolver = if (!serverIp.isNullOrBlank()) {
                SimpleResolver(serverIp.trim()).apply {
                    timeout = Duration.ofSeconds(3)
                }
            } else {
                SimpleResolver("1.1.1.1").apply {
                    timeout = Duration.ofSeconds(3)
                }
            }

            val startNs = System.nanoTime()
            val query = Message.newQuery(Record.newRecord(queryName, dnsType, DClass.IN))
            val response = resolver.send(query)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

            val entries = response.getSection(1).map { rec ->
                DnsRecordEntry(
                    type = Type.string(rec.type),
                    name = rec.name.toString(true),
                    ttl = rec.ttl,
                    value = rec.rdataToString()
                )
            }
            entries to elapsedMs
        }
    }

    suspend fun reverseLookup(ip: String, serverIp: String? = null): String? = withContext(Dispatchers.IO) {
        runCatching {
            val res = lookup(ip, "PTR", serverIp).getOrNull()?.first?.firstOrNull()
            res?.value?.trimEnd('.')
        }.getOrNull()
    }

    suspend fun benchmark(
        ispDns: String?,
        testDomains: List<String> = listOf("google.com", "cloudflare.com", "facebook.com", "vnexpress.net")
    ): List<DnsBenchmarkResult> = withContext(Dispatchers.IO) {
        val servers = buildList {
            if (!ispDns.isNullOrBlank() && CidrCalculator.isValidIpv4(ispDns)) {
                add("ISP DNS" to ispDns)
            }
            addAll(BENCHMARK_SERVERS)
        }

        servers.map { (label, ip) ->
            val times = mutableListOf<Double>()
            for (domain in testDomains) {
                val r = runCatching {
                    val resolver = SimpleResolver(ip).apply { timeout = Duration.ofSeconds(2) }
                    val name = Name.fromString("$domain.")
                    val query = Message.newQuery(Record.newRecord(name, Type.A, DClass.IN))
                    val startNs = System.nanoTime()
                    val resp = resolver.send(query)
                    val ms = (System.nanoTime() - startNs) / 1_000_000.0
                    if (resp.getSection(1).isNotEmpty()) ms else null
                }.getOrNull()
                if (r != null) times.add(r)
            }
            DnsBenchmarkResult(
                name = label,
                serverIp = ip,
                avgMs = if (times.isNotEmpty()) times.average() else null,
                minMs = times.minOrNull(),
                maxMs = times.maxOrNull(),
                successCount = times.size,
                totalCount = testDomains.size
            )
        }.sortedBy { it.avgMs ?: Double.MAX_VALUE }
    }
}
