package com.netpulse.pro.feature.projects

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.netpulse.pro.NetPulseApp
import com.netpulse.pro.R
import com.netpulse.pro.core.data.local.HostEventEntity
import com.netpulse.pro.core.network.PingEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 24/7 Host Watcher Foreground Service compliant with Android 14-16 `dataSync` type.
 */
class HostWatcherService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = buildForegroundNotification("Đang giám sát danh sách Host 24/7...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notif,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else 0
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }

        startWatchLoop()
        return START_STICKY
    }

    private fun startWatchLoop() {
        scope.launch {
            val dao = (application as NetPulseApp).database.dao()
            while (isActive) {
                val hosts = dao.getEnabledWatchedHosts()
                val now = System.currentTimeMillis()
                for (host in hosts) {
                    val intervalMs = (host.intervalSec.coerceIn(10, 300)) * 1000L
                    if (now - host.lastCheckedMs < intervalMs) continue

                    val (isUp, rttMs) = if (host.mode.equals("HTTP", ignoreCase = true) || host.target.startsWith("http")) {
                        checkHttp(host.target)
                    } else {
                        val s = PingEngine.pingOnce(host.target, timeoutSec = 2)
                        (s.rttMs != null) to s.rttMs
                    }

                    val prevUp = host.lastStatusUp
                    val failures = if (isUp) 0 else host.consecutiveFailures + 1
                    dao.updateWatchedHost(
                        host.copy(
                            lastStatusUp = isUp,
                            lastRttMs = rttMs,
                            lastCheckedMs = now,
                            consecutiveFailures = failures
                        )
                    )

                    if (prevUp != null && prevUp != isUp) {
                        val msg = if (isUp) {
                            "${host.name} (${host.target}) đã hoạt động trở lại."
                        } else {
                            "CẢNH BÁO: ${host.name} (${host.target}) ngừng phản hồi!"
                        }
                        dao.insertHostEvent(
                            HostEventEntity(
                                hostId = host.id,
                                hostName = host.name,
                                target = host.target,
                                isUp = isUp,
                                rttMs = rttMs,
                                message = msg
                            )
                        )
                        postAlertNotification(msg, host.id.toInt())
                    }
                }
                delay(5000L)
            }
        }
    }

    private fun checkHttp(rawUrl: String): Pair<Boolean, Double?> {
        val url = if (rawUrl.startsWith("http")) rawUrl else "https://$rawUrl"
        return runCatching {
            val startNs = System.nanoTime()
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { resp ->
                val ms = (System.nanoTime() - startNs) / 1_000_000.0
                resp.isSuccessful to ms
            }
        }.getOrDefault(false to null)
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_STATUS, getString(R.string.watcher_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                    description = getString(R.string.watcher_channel_desc)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALERT, getString(R.string.alert_channel_name), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = getString(R.string.alert_channel_desc)
                    enableVibration(true)
                }
            )
        }
    }

    private fun buildForegroundNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setContentTitle("NetPulse Pro — Host Watcher")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
    }

    private fun postAlertNotification(message: String, idOffset: Int) {
        val nm = getSystemService(NotificationManager::class.java)
        val alert = NotificationCompat.Builder(this, CHANNEL_ALERT)
            .setContentTitle("Cảnh báo giám sát mạng")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify(5000 + idOffset, alert)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.netpulse.pro.WATCHER_START"
        const val ACTION_STOP = "com.netpulse.pro.WATCHER_STOP"
        private const val CHANNEL_STATUS = "netpulse_watcher_status"
        private const val CHANNEL_ALERT = "netpulse_watcher_alert"
        private const val NOTIF_ID = 4201
    }
}
