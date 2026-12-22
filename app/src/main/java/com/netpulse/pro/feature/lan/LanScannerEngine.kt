package com.netpulse.pro.feature.lan

import com.netpulse.pro.core.data.AssetRepository
import com.netpulse.pro.core.data.local.LanDeviceEntity
import com.netpulse.pro.core.network.CidrCalculator
import com.netpulse.pro.core.network.PingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.FileReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.util.concurrent.atomic.AtomicInteger

data class SecurityFinding(
    val title: String,
    val severity: String, // CRITICAL, HIGH, MEDIUM, INFO
    val detail: String
)

object LanScannerEngine {

    private val PROBE_PORTS = listOf(80, 443, 22, 445, 554, 8080, 8291, 8000, 37777, 139, 9100)

    /**
     * Scans the subnet using Semaphore(64) concurrency limit to prevent ANR or socket exhaustion.
     */
    suspend fun scanSubnet(
        localIp: String,
        prefixLength: Int,
        gatewayIp: String,
        assetRepository: AssetRepository,
        previousTrustedIps: Set<String>,
        onProgress: (done: Int, total: Int) -> Unit
    ): List<LanDeviceEntity> = withContext(Dispatchers.IO) {
        val hosts = CidrCalculator.enumerateHosts(localIp, prefixLength, maxHosts = 254)
        if (hosts.isEmpty()) return@withContext emptyList()

        val ouiMap = assetRepository.loadOuiMap()
        val semaphore = Semaphore(64)
        val completed = AtomicInteger(0)

        val discovered = coroutineScope {
            hosts.map { ip ->
                async {
                    semaphore.withPermit {
                        val entity = probeHost(ip, localIp, gatewayIp, ouiMap, previousTrustedIps)
                        val done = completed.incrementAndGet()
                        if (done % 8 == 0 || done == hosts.size) {
                            onProgress(done, hosts.size)
                        }
                        entity
                    }
                }
            }.awaitAll().filterNotNull()
        }

        // Enrich MAC from /proc/net/arp after probing
        val arpTable = readArpTable()
        discovered.map { dev ->
            val arpMac = arpTable[dev.ip] ?: dev.mac
            val vendor = if (arpMac != "—") AssetRepository.lookupVendorFromMap(ouiMap, arpMac) else dev.vendor
            dev.copy(mac = arpMac, vendor = vendor)
        }.sortedWith(compareByDescending<LanDeviceEntity> { it.isGateway }.thenBy { CidrCalculator.ipToInt(it.ip) ?: 0 })
    }

    private fun probeHost(
        ip: String,
        localIp: String,
        gatewayIp: String,
        ouiMap: Map<String, String>,
        previousTrustedIps: Set<String>
    ): LanDeviceEntity? {
        var alive = ip == localIp
        var rtt = -1.0
        val openPorts = mutableListOf<Int>()

        // Fast ICMP reachability check via InetAddress
        val addr = runCatching { InetAddress.getByName(ip) }.getOrNull() ?: return null
        if (!alive) {
            val startNs = System.nanoTime()
            if (runCatching { addr.isReachable(350) }.getOrDefault(false)) {
                alive = true
                rtt = (System.nanoTime() - startNs) / 1_000_000.0
            }
        }

        // Fast TCP probe on common ports (detects hosts even when ICMP is blocked)
        for (p in PROBE_PORTS) {
            val r = tcpQuickProbe(ip, p, 200)
            if (r != null) {
                alive = true
                if (rtt < 0) rtt = r
                openPorts.add(p)
                if (openPorts.size >= 4) break
            }
        }

        if (!alive) return null

        val netbiosName = queryNetBiosName(ip)
        val hostname = netbiosName
            ?: runCatching { addr.canonicalHostName }.getOrNull()?.takeIf { it != ip }.orEmpty()
        val mac = readArpTable()[ip] ?: "—"
        val vendor = if (mac != "—") AssetRepository.lookupVendorFromMap(ouiMap, mac) else "Không rõ"

        return LanDeviceEntity(
            ip = ip,
            mac = mac,
            hostname = hostname,
            vendor = vendor,
            openPorts = openPorts.joinToString(","),
            isTrusted = previousTrustedIps.isEmpty() || ip in previousTrustedIps || ip == localIp || ip == gatewayIp,
            isGateway = ip == gatewayIp,
            lastSeenMs = System.currentTimeMillis(),
            rttMs = rtt
        )
    }

    private fun tcpQuickProbe(ip: String, port: Int, timeoutMs: Int): Double? {
        return runCatching {
            SocketChannel.open().use { ch ->
                ch.socket().connect(InetSocketAddress(ip, port), timeoutMs)
                0.0
            }
        }.getOrNull()?.let {
            // Accurate quick measure
            PingEngine.tcpPing(ip, port, timeoutMs)
        }
    }

    private fun queryNetBiosName(ip: String): String? {
        return runCatching {
            val query = byteArrayOf(
                0x80.toByte(), 0x94.toByte(), 0x00, 0x00, 0x00, 0x01, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x20, 0x43, 0x4B, 0x41, 0x41, 0x41, 0x41,
                0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
                0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
                0x41, 0x41, 0x41, 0x41, 0x00, 0x00, 0x21, 0x00, 0x01
            )
            DatagramSocket().use { sock ->
                sock.soTimeout = 250
                sock.send(DatagramPacket(query, query.size, InetAddress.getByName(ip), 137))
                val resp = ByteArray(1024)
                val pkt = DatagramPacket(resp, resp.size)
                sock.receive(pkt)
                if (pkt.length > 57) {
                    val count = resp[56].toInt() and 0xFF
                    if (count > 0) {
                        val name = String(resp, 57, 15, Charsets.US_ASCII).trim()
                        if (name.isNotBlank()) return name
                    }
                }
            }
            null
        }.getOrNull()
    }

    /**
     * Reads `/proc/net/arp` (works on older Android; gracefully returns empty on Android 10+ if restricted).
     */
    fun readArpTable(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        runCatching {
            BufferedReader(FileReader("/proc/net/arp")).useLines { lines ->
                lines.drop(1).forEach { line ->
                    val cols = line.trim().split(Regex("\\s+"))
                    if (cols.size >= 4) {
                        val ip = cols[0]
                        val mac = cols[3].uppercase()
                        if (mac != "00:00:00:00:00:00" && mac.contains(":")) {
                            map[ip] = mac
                        }
                    }
                }
            }
        }
        return map
    }

    suspend fun auditRouterSecurity(gatewayIp: String): List<SecurityFinding> = withContext(Dispatchers.IO) {
        if (gatewayIp == "—" || !CidrCalculator.isValidIpv4(gatewayIp)) {
            return@withContext emptyList()
        }
        val findings = mutableListOf<SecurityFinding>()
        val checks = listOf(
            Triple(21, "FTP (21)", "CRITICAL" to "Truyền mật khẩu dạng plaintext trên Router."),
            Triple(23, "Telnet (23)", "CRITICAL" to "Dịch vụ điều khiển từ xa không mã hóa, nguy cơ bị chiếm quyền rất cao."),
            Triple(445, "SMB (445)", "HIGH" to "Cổng chia sẻ file Windows mở trên Gateway — rủi ro mã độc/ransomware."),
            Triple(7547, "TR-069 (7547)", "CRITICAL" to "Cổng quản trị từ xa của nhà mạng từng bị botnet Mirai khai thác."),
            Triple(8080, "HTTP-Alt (8080)", "MEDIUM" to "Giao diện web quản trị phụ đang mở qua HTTP không mã hóa.")
        )
        for ((port, name, meta) in checks) {
            if (PingEngine.tcpPing(gatewayIp, port, 450) != null) {
                findings.add(SecurityFinding("Cổng nhạy cảm mở: $name", meta.first, meta.second))
            }
        }

        // UPnP SSDP check
        val upnpFound = runCatching {
            val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n"
            DatagramSocket().use { sock ->
                sock.soTimeout = 700
                val data = msg.toByteArray()
                sock.send(DatagramPacket(data, data.size, InetAddress.getByName("239.255.255.250"), 1900))
                val buf = ByteArray(1024)
                val pkt = DatagramPacket(buf, buf.size)
                sock.receive(pkt)
                String(buf, 0, pkt.length).contains("200 OK")
            }
        }.getOrDefault(false)

        if (upnpFound) {
            findings.add(
                SecurityFinding(
                    "UPnP / SSDP đang bật",
                    "MEDIUM",
                    "Thiết bị độc hại trong LAN có thể tự mở cổng NAT trên Router thông qua UPnP."
                )
            )
        }

        if (findings.isEmpty()) {
            findings.add(
                SecurityFinding(
                    "Gateway $gatewayIp an toàn",
                    "INFO",
                    "Không phát hiện cổng nhạy cảm (21, 23, 445, 7547, 8080) hoặc UPnP IGD phản hồi."
                )
            )
        }
        findings
    }
}
