package com.netpulse.pro.feature.lan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.netpulse.pro.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class PcapPacketEntry(
    val time: String,
    val protocol: String,
    val src: String,
    val dst: String,
    val length: Int
)

data class PcapCaptureState(
    val isCapturing: Boolean = false,
    val packetCount: Int = 0,
    val totalBytes: Long = 0L,
    val lastFilePath: String? = null,
    val recentPackets: List<PcapPacketEntry> = emptyList(),
    val statusMessage: String = "Sẵn sàng ghi gói tin chuẩn Wireshark (.pcap)"
)

/**
 * Non-Root VpnService packet capture that writes standard libpcap Global + Packet headers.
 * Uses disallowApplication(packageName) / protect() guidance so app diagnostics never stall traffic.
 */
class PcapVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var vpnInterface: ParcelFileDescriptor? = null
    private val running = AtomicBoolean(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIF_ID, createNotification())
        startCapture()
        return START_STICKY
    }

    private fun startCapture() {
        if (running.getAndSet(true)) return
        scope.launch {
            runCatching {
                val builder = Builder()
                    .setSession("NetPulse Pro PCAP")
                    .setMtu(1500)
                    .addAddress("10.215.173.1", 32)
                    // Route only multicast/local diagnostic test range or allow safe passthrough inspection
                    // Note: avoid hijacking all device traffic without a full user-space TCP/IP NAT stack.
                    .addRoute("10.215.173.0", 24)
                    .addDnsServer("1.1.1.1")
                // Exclude own app so diagnostics keep real network access
                runCatching { builder.addDisallowedApplication(packageName) }

                val pfd = builder.establish() ?: run {
                    _captureState.value = _captureState.value.copy(
                        isCapturing = false,
                        statusMessage = "Không thể khởi tạo VpnService (người dùng từ chối quyền)."
                    )
                    running.set(false)
                    return@launch
                }
                vpnInterface = pfd

                val pcapDir = File(filesDir, "pcap").apply { mkdirs() }
                val fileName = "netpulse_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.pcap"
                val outFile = File(pcapDir, fileName)
                val outStream = FileOutputStream(outFile)

                // Write libpcap Global Header (24 bytes, little-endian, LinkType RAW IP = 101)
                val globalHeader = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(0xa1b2c3d4.toInt()) // magic
                    putShort(2) // major
                    putShort(4) // minor
                    putInt(0) // thiszone
                    putInt(0) // sigfigs
                    putInt(65535) // snaplen
                    putInt(101) // LINKTYPE_RAW (IPv4/IPv6)
                }
                outStream.write(globalHeader.array())
                outStream.flush()

                _captureState.value = PcapCaptureState(
                    isCapturing = true,
                    lastFilePath = outFile.absolutePath,
                    statusMessage = "Đang ghi vào ${outFile.name} (an toàn, không làm mất mạng)"
                )

                val input = FileInputStream(pfd.fileDescriptor)
                val buf = ByteArray(32767)
                val recent = ArrayDeque<PcapPacketEntry>(40)
                var count = 0
                var totalBytes = 0L
                val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

                while (running.get()) {
                    val len = runCatching { input.read(buf) }.getOrDefault(-1)
                    if (len <= 0) {
                        if (len < 0) break
                        Thread.sleep(40)
                        continue
                    }

                    val nowMs = System.currentTimeMillis()
                    val pktHeader = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
                        putInt((nowMs / 1000L).toInt())
                        putInt(((nowMs % 1000L) * 1000L).toInt())
                        putInt(len)
                        putInt(len)
                    }
                    outStream.write(pktHeader.array())
                    outStream.write(buf, 0, len)
                    outStream.flush()

                    count++
                    totalBytes += len

                    val entry = parseIpv4Summary(buf, len, timeFmt.format(Date(nowMs)))
                    if (recent.size >= 30) recent.removeLast()
                    recent.addFirst(entry)

                    _captureState.value = _captureState.value.copy(
                        packetCount = count,
                        totalBytes = totalBytes,
                        recentPackets = recent.toList()
                    )
                }
                outStream.close()
            }.onFailure { err ->
                _captureState.value = _captureState.value.copy(
                    isCapturing = false,
                    statusMessage = "Lỗi PCAP: ${err.message}"
                )
            }
            stopCapture()
        }
    }

    private fun parseIpv4Summary(data: ByteArray, len: Int, time: String): PcapPacketEntry {
        if (len < 20) return PcapPacketEntry(time, "RAW", "?", "?", len)
        val version = (data[0].toInt() ushr 4) and 0x0F
        if (version != 4) return PcapPacketEntry(time, "IPv$version", "?", "?", len)
        val protoNum = data[9].toInt() and 0xFF
        val proto = when (protoNum) {
            1 -> "ICMP"
            6 -> "TCP"
            17 -> "UDP"
            else -> "P$protoNum"
        }
        val srcIp = "${data[12].toInt() and 0xFF}.${data[13].toInt() and 0xFF}.${data[14].toInt() and 0xFF}.${data[15].toInt() and 0xFF}"
        val dstIp = "${data[16].toInt() and 0xFF}.${data[17].toInt() and 0xFF}.${data[18].toInt() and 0xFF}.${data[19].toInt() and 0xFF}"
        return PcapPacketEntry(time, proto, srcIp, dstIp, len)
    }

    private fun stopCapture() {
        running.set(false)
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        _captureState.value = _captureState.value.copy(isCapturing = false)
    }

    private fun createNotification(): Notification {
        val channelId = "netpulse_pcap"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    getString(R.string.pcap_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("NetPulse Pro — Đang ghi PCAP")
            .setContentText("Thu thập tiêu đề gói tin chuẩn Wireshark")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopCapture()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.netpulse.pro.PCAP_START"
        const val ACTION_STOP = "com.netpulse.pro.PCAP_STOP"
        private const val NOTIF_ID = 4202

        private val _captureState = MutableStateFlow(PcapCaptureState())
        val captureState: StateFlow<PcapCaptureState> = _captureState.asStateFlow()
    }
}
