package com.netpulse.pro.feature.speed

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class LanSpeedResult(
    val direction: String,
    val mbps: Double,
    val totalMegabytes: Double,
    val durationSec: Double
)

/**
 * Real Device-to-Device LAN Throughput engine using NsdManager (mDNS) + multi-stream TCP sockets.
 */
class LanSpeedtestEngine(private val context: Context) {

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val serviceType = "_netpulse._tcp."
    private val servicePort = 52099

    @Volatile
    private var serverSocket: ServerSocket? = null
    private val isServerRunning = AtomicBoolean(false)
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    suspend fun startServer(onClientStats: (String) -> Unit) = withContext(Dispatchers.IO) {
        if (isServerRunning.getAndSet(true)) return@withContext
        runCatching {
            val ss = ServerSocket(servicePort)
            serverSocket = ss
            registerMdnsService(servicePort)
            onClientStats("Server đang lắng nghe TCP cổng $servicePort (mDNS _netpulse._tcp)...")

            while (isServerRunning.get() && !ss.isClosed) {
                val client = runCatching { ss.accept() }.getOrNull() ?: break
                async {
                    client.use { sock ->
                        sock.receiveBufferSize = 256 * 1024
                        val buf = ByteArray(64 * 1024)
                        val input = sock.getInputStream()
                        var total = 0L
                        val start = System.nanoTime()
                        while (isServerRunning.get()) {
                            val r = runCatching { input.read(buf) }.getOrDefault(-1)
                            if (r <= 0) break
                            total += r
                        }
                        val sec = ((System.nanoTime() - start) / 1_000_000_000.0).coerceAtLeast(0.05)
                        val mbps = (total * 8.0) / sec / 1_000_000.0
                        onClientStats("Đã nhận ${"%.1f".format(total / 1_048_576.0)} MB từ ${sock.inetAddress.hostAddress} (${"%.1f".format(mbps)} Mbps)")
                    }
                }
            }
        }.onFailure {
            onClientStats("Lỗi Server: ${it.message}")
            stopServer()
        }
    }

    fun stopServer() {
        isServerRunning.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        registrationListener?.let {
            runCatching { nsdManager.unregisterService(it) }
        }
        registrationListener = null
    }

    suspend fun runClientTest(
        serverIp: String,
        port: Int = servicePort,
        durationSec: Int = 6,
        streams: Int = 4,
        onProgress: (Double) -> Unit
    ): Result<LanSpeedResult> = withContext(Dispatchers.IO) {
        runCatching {
            val totalBytes = AtomicLong(0L)
            val startNs = System.nanoTime()
            val endLimitMs = durationSec * 1000L

            coroutineScope {
                val workers = (1..streams).map {
                    async {
                        Socket().use { sock ->
                            sock.tcpNoDelay = true
                            sock.sendBufferSize = 256 * 1024
                            sock.connect(InetSocketAddress(serverIp.trim(), port), 3000)
                            val out = sock.getOutputStream()
                            val payload = ByteArray(64 * 1024) { 0x55 }
                            while ((System.nanoTime() - startNs) / 1_000_000 < endLimitMs) {
                                out.write(payload)
                                val current = totalBytes.addAndGet(payload.size.toLong())
                                val elapsed = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                                onProgress((current * 8.0) / elapsed / 1_000_000.0)
                            }
                            out.flush()
                        }
                    }
                }
                workers.awaitAll()
            }

            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
            val bytes = totalBytes.get()
            LanSpeedResult(
                direction = "Gửi tới $serverIp:$port ($streams luồng TCP)",
                mbps = (bytes * 8.0) / elapsedSec / 1_000_000.0,
                totalMegabytes = bytes / 1_048_576.0,
                durationSec = elapsedSec
            )
        }
    }

    fun startDiscovery(onFound: (String, String) -> Unit) {
        stopDiscovery()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String?) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("netpulse")) {
                    runCatching {
                        @Suppress("DEPRECATION")
                        nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(si: NsdServiceInfo?, err: Int) {}
                            override fun onServiceResolved(si: NsdServiceInfo) {
                                val host = si.host?.hostAddress ?: return
                                onFound(si.serviceName, host)
                            }
                        })
                    }
                }
            }
            override fun onServiceLost(service: NsdServiceInfo?) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
        }
        discoveryListener = listener
        runCatching { nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun stopDiscovery() {
        discoveryListener?.let { runCatching { nsdManager.stopServiceDiscovery(it) } }
        discoveryListener = null
    }

    private fun registerMdnsService(port: Int) {
        val info = NsdServiceInfo().apply {
            serviceName = "NetPulse-${android.os.Build.MODEL}"
            serviceType = this@LanSpeedtestEngine.serviceType
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo?) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo?) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {}
        }
        registrationListener = listener
        runCatching { nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }
}
