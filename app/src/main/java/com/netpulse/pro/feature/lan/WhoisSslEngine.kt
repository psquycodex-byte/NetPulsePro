package com.netpulse.pro.feature.lan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

data class HttpSslReport(
    val url: String,
    val statusCode: Int,
    val tlsProtocol: String,
    val headers: List<Pair<String, String>>,
    val certSubject: String,
    val certIssuer: String,
    val certValidFrom: String,
    val certValidTo: String,
    val certDaysLeft: Long,
    val certSans: List<String>,
    val error: String? = null
)

object WhoisSslEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Queries WHOIS via TCP port 43 with RDAP HTTPS fallback.
     */
    suspend fun queryWhois(target: String): String = withContext(Dispatchers.IO) {
        val clean = target.trim().removePrefix("https://").removePrefix("http://").substringBefore("/")
        if (clean.isEmpty()) return@withContext "Chưa nhập IP/Domain."

        val server = when {
            clean.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")) -> "whois.apnic.net"
            clean.endsWith(".vn") -> "whois.vnnic.vn"
            clean.endsWith(".com") || clean.endsWith(".net") -> "whois.verisign-grs.com"
            clean.endsWith(".org") -> "whois.pir.org"
            else -> "whois.iana.org"
        }

        val tcpResult = runCatching {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(server, 43), 4000)
                sock.soTimeout = 5000
                val out = sock.getOutputStream()
                out.write("$clean\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
                BufferedReader(InputStreamReader(sock.getInputStream())).readText()
            }
        }.getOrNull()

        if (!tcpResult.isNullOrBlank()) {
            return@withContext "=== WHOIS ($server) ===\n$tcpResult"
        }

        // RDAP fallback
        runCatching {
            val isIp = clean.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))
            val url = if (isIp) "https://rdap.org/ip/$clean" else "https://rdap.org/domain/$clean"
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                "=== RDAP FALLBACK ($url) ===\nHTTP ${resp.code}\n${resp.body?.string()?.take(2500).orEmpty()}"
            }
        }.getOrElse { "Lỗi truy vấn Whois/RDAP: ${it.message}" }
    }

    /**
     * Inspects HTTP status, headers, TLS version, and X509Certificate details (Issuer, Validity, SAN).
     */
    suspend fun inspectHttpSsl(input: String): HttpSslReport = withContext(Dispatchers.IO) {
        val clean = input.trim()
        val url = when {
            clean.startsWith("http://") || clean.startsWith("https://") -> clean
            else -> "https://$clean"
        }

        runCatching {
            var certSubject = "—"
            var certIssuer = "—"
            var validFrom = "—"
            var validTo = "—"
            var daysLeft = 0L
            var sans = emptyList<String>()
            var tlsProto = "HTTP (Không mã hóa)"
            val headers = mutableListOf<Pair<String, String>>()
            val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())

            val conn = java.net.URL(url).openConnection()
            conn.connectTimeout = 5000
            conn.readTimeout = 6000
            conn.connect()

            val code = (conn as? java.net.HttpURLConnection)?.responseCode ?: 0
            conn.headerFields.forEach { (k, v) ->
                if (k != null) headers.add(k to v.joinToString(", "))
            }

            if (conn is HttpsURLConnection) {
                tlsProto = conn.cipherSuite.orEmpty()
                val certs = runCatching { conn.serverCertificates }.getOrNull()
                val leaf = certs?.firstOrNull() as? X509Certificate
                if (leaf != null) {
                    certSubject = leaf.subjectX500Principal.name
                    certIssuer = leaf.issuerX500Principal.name
                    validFrom = sdf.format(leaf.notBefore)
                    validTo = sdf.format(leaf.notAfter)
                    daysLeft = ((leaf.notAfter.time - System.currentTimeMillis()) / 86_400_000L)
                    sans = runCatching {
                        leaf.subjectAlternativeNames?.mapNotNull { it.getOrNull(1)?.toString() }.orEmpty()
                    }.getOrDefault(emptyList())
                }
            }

            HttpSslReport(
                url = url,
                statusCode = code,
                tlsProtocol = tlsProto,
                headers = headers.take(18),
                certSubject = certSubject,
                certIssuer = certIssuer,
                certValidFrom = validFrom,
                certValidTo = validTo,
                certDaysLeft = daysLeft,
                certSans = sans.take(12)
            )
        }.getOrElse { err ->
            HttpSslReport(
                url = url,
                statusCode = 0,
                tlsProtocol = "—",
                headers = emptyList(),
                certSubject = "—",
                certIssuer = "—",
                certValidFrom = "—",
                certValidTo = "—",
                certDaysLeft = 0,
                certSans = emptyList(),
                error = err.message ?: "Lỗi kết nối SSL/HTTP"
            )
        }
    }
}
