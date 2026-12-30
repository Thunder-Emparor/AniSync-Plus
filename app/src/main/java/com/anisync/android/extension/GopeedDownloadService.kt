package com.anisync.android.extension

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.anisync.android.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps the Gopeed engine alive in the background during active Anime / Manga downloads and
 * surfaces live notification progress + aggregate speed.
 */
@AndroidEntryPoint
class GopeedDownloadService : Service() {

    @Inject
    lateinit var extensionRepository: ExtensionRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat(
            title = "Gopeed Downloads",
            content = "Preparing downloads…",
            progressPercent = 0,
            indeterminate = true,
        )

        if (monitorJob == null) {
            monitorJob = serviceScope.launch {
                extensionRepository.downloads.collectLatest { map ->
                    val active = map.values.filter {
                        it.status == ExtensionDownloadStatus.DOWNLOADING ||
                            it.status == ExtensionDownloadStatus.QUEUED
                    }
                    if (active.isEmpty()) {
                        stopForegroundCompat()
                        stopSelf()
                        return@collectLatest
                    }
                    val totalProgress = (active.sumOf { it.progress.toDouble() } / active.size * 100.0)
                        .toInt()
                        .coerceIn(0, 100)
                    val speedBytes = active.sumOf { it.speedBytesPerSec }
                    val speedLabel = formatDownloadSpeed(speedBytes)
                    val current = active.firstOrNull { it.status == ExtensionDownloadStatus.DOWNLOADING }
                        ?: active.first()
                    startForegroundCompat(
                        title = "Downloading (${active.size}) · $speedLabel",
                        content = "${current.mediaTitle} — ${current.itemTitle}",
                        progressPercent = totalProgress,
                        indeterminate = totalProgress == 0,
                    )
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        monitorJob?.cancel()
        serviceScope.cancel()
    }

    private fun startForegroundCompat(
        title: String,
        content: String,
        progressPercent: Int,
        indeterminate: Boolean,
    ) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(content)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progressPercent, indeterminate)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Extension Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Active Gopeed anime & manga downloads"
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "gopeed_downloads"
        private const val NOTIFICATION_ID = 7401

        fun start(context: Context) {
            val intent = Intent(context, GopeedDownloadService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun formatDownloadSpeed(bytesPerSec: Long): String {
            return when {
                bytesPerSec <= 0L -> "0 KB/s"
                bytesPerSec < 1024L -> "$bytesPerSec B/s"
                bytesPerSec < 1024L * 1024L -> "%.1f KB/s".format(bytesPerSec / 1024.0)
                else -> "%.2f MB/s".format(bytesPerSec / (1024.0 * 1024.0))
            }
        }
    }
}
