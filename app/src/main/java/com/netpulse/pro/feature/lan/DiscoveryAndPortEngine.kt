package com.netpulse.pro.feature.lan

import com.netpulse.pro.core.data.AssetRepository
import com.netpulse.pro.core.model.PortServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.util.UUID

data class OpenPortResult(
    val port: Int,
    val service: PortServiceInfo,
    val banner: String,
    val rttMs: Double
)

data class DiscoveredIotDevice(
    val ip: String,
    val type: String, // ONVIF Camera, UPnP/SSDP
    val title: String,
    val locationOrUrl: String,
    val rawDetail: String
)

object DiscoveryAndPortEngine {

    val COMMON_PORTS = listOf(
        21, 22, 23, 25, 53, 80, 110, 123, 135, 137, 139, 143, 161, 443, 445,
        514, 554, 631, 993, 995, 1433, 1723, 1883, 1900, 3306, 3389, 5000,
        5001, 5060, 5432, 5555, 5900, 6379, 7547, 8000, 8080, 8081, 8291,
        8443, 8554, 8728, 8883, 9000, 9100, 10001, 27017, 37777
    )

    /**
     * Non-blocking NIO SocketChannel TCP port scanner with banner grabbing and Semaphore(64).
     */
    suspend fun scanPorts(
        host: String,
        ports: List<Int>,
        assetRepository: AssetRepository,
        timeoutMs: Int = 550,
        onProgress: (done: Int, total: Int) -> Unit
    ): List<OpenPortResult> = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty() || ports.isEmpty()) return@withContext emptyList()
        val semaphore = Semaphore(64)
        var doneCount = 0

        val results = coroutineScope {
            ports.map { port ->
                async {
                    semaphore.withPermit {
                        val res = checkPortWithBanner(cleanHost, port, assetRepository, timeoutMs)
                        synchronized(this) {
                            doneCount++
                            if (doneCount % 5 == 0 || doneCount == ports.size) {
                                onProgress(doneCount, ports.size)
                            }
                        }
                        res
                    }
                }
            }.awaitAll().filterNotNull()
        }
        results.sortedBy { it.port }
    }

    private fun checkPortWithBanner(
        host: String,
        port: Int,
        assetRepository: AssetRepository,
        timeoutMs: Int
    ): OpenPortResult? {
        return runCatching {
            val startNs = System.nanoTime()
            SocketChannel.open().use { channel ->
                channel.socket().connect(InetSocketAddress(host, port), timeoutMs)
                val rttMs = (System.nanoTime() - startNs) / 1_000_000.0
                channel.socket().soTimeout = 450

                // Grab banner for HTTP / plain text services
                val banner = runCatching {
                    val buf = ByteBuffer.allocate(256)
                    if (port in listOf(80, 8080, 8081, 8443, 5000)) {
                        val req = "HEAD / HTTP/1.0\r\nHost: $host\r\n\r\n".toByteArray()
                        channel.write(ByteBuffer.wrap(req))
                    }
                    channel.configureBlocking(false)
                    var read = 0
                    val deadline = System.currentTimeMillis() + 300
                    while (System.currentTimeMillis() < deadline && read == 0) {
                        read = channel.read(buf)
                        if (read == 0) Thread.sleep(25)
                    }
                    if (read > 0) {
                        String(buf.array(), 0, read, Charsets.UTF_8)
                            .lineSequence()
                            .firstOrNull { it.isNotBlank() }
                            .orEmpty()
                            .take(90)
                    } else ""
                }.getOrDefault("")

                OpenPortResult(
                    port = port,
                    service = assetRepository.lookupPort(port),
                    banner = banner,
                    rttMs = rttMs
                )
            }
        }.getOrNull()
    }

    /**
     * Discovers ONVIF IP Cameras via WS-Discovery UDP Multicast 239.255.255.250:3702
     * and UPnP/IoT devices via SSDP 239.255.255.250:1900.
     */
    suspend fun discoverOnvifAndSsdp(): List<DiscoveredIotDevice> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, DiscoveredIotDevice>()

        // 1. ONVIF WS-Discovery
        runCatching {
            val msgId = UUID.randomUUID().toString()
            val soap = """
                <?xml version="1.0" encoding="UTF-8"?>
                <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
                    xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                    xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                    xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
                  <e:Header>
                    <w:MessageID>uuid:$msgId</w:MessageID>
                    <w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
                    <w:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
                  </e:Header>
                  <e:Body>
                    <d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe>
                  </e:Body>
                </e:Envelope>
            """.trimIndent()
            DatagramSocket().use { sock ->
                sock.soTimeout = 1500
                val data = soap.toByteArray(Charsets.UTF_8)
                sock.send(DatagramPacket(data, data.size, InetAddress.getByName("239.255.255.250"), 3702))
                val buf = ByteArray(8192)
                val endAt = System.currentTimeMillis() + 1800
                while (System.currentTimeMillis() < endAt) {
                    val pkt = DatagramPacket(buf, buf.size)
                    if (runCatching { sock.receive(pkt) }.isFailure) break
                    val ip = pkt.address.hostAddress ?: continue
                    val body = String(buf, 0, pkt.length, Charsets.UTF_8)
                    val xaddr = Regex("<[^>]*XAddrs>([^<]+)</[^>]*XAddrs>").find(body)?.groupValues?.get(1)?.trim().orEmpty()
                    val nameScope = Regex("onvif://www.onvif.org/name/([^\\s<]+)").find(body)?.groupValues?.get(1)?.replace("%20", " ")
                        ?: "ONVIF Camera / NVR"
                    found["ONVIF-$ip"] = DiscoveredIotDevice(
                        ip = ip,
                        type = "ONVIF Camera",
                        title = nameScope,
                        locationOrUrl = xaddr.ifBlank { "http://$ip/" },
                        rawDetail = body.take(240)
                    )
                }
            }
        }

        // 2. SSDP / UPnP (NAS, Router, SmartTV, Printer)
        runCatching {
            val ssdp = "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 2\r\n" +
                "ST: ssdp:all\r\n\r\n"
            DatagramSocket().use { sock ->
                sock.soTimeout = 1200
                val data = ssdp.toByteArray(Charsets.US_ASCII)
                sock.send(DatagramPacket(data, data.size, InetAddress.getByName("239.255.255.250"), 1900))
                val buf = ByteArray(4096)
                val endAt = System.currentTimeMillis() + 1800
                while (System.currentTimeMillis() < endAt) {
                    val pkt = DatagramPacket(buf, buf.size)
                    if (runCatching { sock.receive(pkt) }.isFailure) break
                    val ip = pkt.address.hostAddress ?: continue
                    val body = String(buf, 0, pkt.length, Charsets.UTF_8)
                    val loc = Regex("(?i)LOCATION:\\s*(.+)").find(body)?.groupValues?.get(1)?.trim().orEmpty()
                    val server = Regex("(?i)SERVER:\\s*(.+)").find(body)?.groupValues?.get(1)?.trim().orEmpty()
                    val key = "SSDP-$ip"
                    if (!found.containsKey(key)) {
                        found[key] = DiscoveredIotDevice(
                            ip = ip,
                            type = "UPnP / IoT",
                            title = server.ifBlank { "Thiết bị UPnP ($ip)" },
                            locationOrUrl = loc.ifBlank { "http://$ip/" },
                            rawDetail = body.lines().take(5).joinToString(" | ")
                        )
                    }
                }
            }
        }

        found.values.toList()
    }
}
