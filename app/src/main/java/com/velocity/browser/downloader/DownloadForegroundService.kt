package com.velocity.browser.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.velocity.browser.MainActivity
import com.velocity.browser.R
import com.velocity.browser.VelocityApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Unthrottled foreground download service holding partial WakeLock and WifiLock while active
 * so Android Doze mode does not throttle throughput when the screen turns off.
 */
class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var monitorJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? VelocityApplication
        if (app == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val coordinator = app.downloadCoordinator

        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                coordinator.pauseAll()
                stopSelfWithLocks()
                return START_NOT_STICKY
            }
            ACTION_RESUME_ALL -> {
                coordinator.resumeAll()
            }
            ACTION_CANCEL_ALL -> {
                coordinator.cancelAll()
                stopSelfWithLocks()
                return START_NOT_STICKY
            }
        }

        acquireLocks()
        val initialNotification = buildProgressNotification(
            title = "Velocity Turbo Download",
            text = "Preparing parallel streams…",
            progress = 0,
            indeterminate = true,
            isPaused = false
        )
        if (!startForegroundSafely(initialNotification)) {
            releaseLocks()
            stopSelf()
            return START_NOT_STICKY
        }

        if (monitorJob == null || monitorJob?.isActive != true) {
            monitorJob = serviceScope.launch {
                var idleTicks = 0
                while (isActive) {
                    val downloads = coordinator.allDownloads.value
                    val active = downloads.filter {
                        it.status == DownloadStatus.DOWNLOADING.wire ||
                            it.status == DownloadStatus.PROBING.wire ||
                            it.status == DownloadStatus.QUEUED.wire
                    }
                    val totalSpeed = coordinator.totalSpeedBytesPerSec.value

                    if (active.isEmpty() && coordinator.activeDownloadIds().isEmpty()) {
                        idleTicks++
                        if (idleTicks >= 2) {
                            stopSelfWithLocks()
                            break
                        }
                    } else {
                        idleTicks = 0
                        val totalBytes = active.sumOf { if (it.totalBytes > 0L) it.totalBytes else 0L }
                        val downloadedBytes = active.sumOf { it.downloadedBytes }
                        val pct = if (totalBytes > 0L) {
                            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        } else 0
                        val remaining = (totalBytes - downloadedBytes).coerceAtLeast(0L)
                        val eta = DownloadUtils.formatEta(remaining, totalSpeed)
                        val speedStr = DownloadUtils.formatSpeed(totalSpeed)
                        val headline = if (active.size == 1) {
                            active.first().fileName
                        } else {
                            "${active.size} active downloads"
                        }
                        val statusLine = "$speedStr • $pct% • ETA $eta"
                        val notification = buildProgressNotification(
                            title = headline,
                            text = statusLine,
                            progress = pct,
                            indeterminate = totalBytes <= 0L,
                            isPaused = false
                        )
                        runCatching {
                            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                            nm?.notify(NOTIFICATION_ID, notification)
                        }
                    }
                    delay(1000L)
                }
            }
        }

        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        (application as? VelocityApplication)?.downloadCoordinator?.pauseAll()
        stopSelfWithLocks()
    }

    override fun onDestroy() {
        releaseLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafely(notification: Notification): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        }.getOrDefault(false)
    }

    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VelocityBrowser::DownloadWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(6 * 60 * 60 * 1000L)
            }
        }

        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "VelocityBrowser::DownloadWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
    }

    private fun stopSelfWithLocks() {
        releaseLocks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean,
        isPaused: Boolean
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
        }
        val contentPi = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseOrResumeAction = if (isPaused) {
            NotificationCompat.Action.Builder(
                0,
                "Resume",
                serviceActionIntent(ACTION_RESUME_ALL, 101)
            ).build()
        } else {
            NotificationCompat.Action.Builder(
                0,
                "Pause",
                serviceActionIntent(ACTION_PAUSE_ALL, 102)
            ).build()
        }

        val cancelAction = NotificationCompat.Action.Builder(
            0,
            "Cancel",
            serviceActionIntent(ACTION_CANCEL_ALL, 103)
        ).build()

        return NotificationCompat.Builder(this, CHANNEL_ACTIVE)
            .setSmallIcon(R.drawable.ic_download_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setColor(0xFF00E5FF.toInt())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPi)
            .setProgress(100, progress, indeterminate)
            .addAction(pauseOrResumeAction)
            .addAction(cancelAction)
            .build()
    }

    private fun serviceActionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, DownloadForegroundService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val CHANNEL_ACTIVE = "velocity_downloads_active"
        const val CHANNEL_DONE = "velocity_downloads_done"
        private const val NOTIFICATION_ID = 7001

        const val ACTION_START = "com.velocity.browser.action.START_DOWNLOAD_SERVICE"
        const val ACTION_PAUSE_ALL = "com.velocity.browser.action.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.velocity.browser.action.RESUME_ALL"
        const val ACTION_CANCEL_ALL = "com.velocity.browser.action.CANCEL_ALL"

        fun ensureNotificationChannels(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val activeChannel = NotificationChannel(
                CHANNEL_ACTIVE,
                context.getString(R.string.download_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.download_channel_desc)
                setShowBadge(false)
            }
            val doneChannel = NotificationChannel(
                CHANNEL_DONE,
                context.getString(R.string.download_done_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.download_done_channel_desc)
            }
            nm.createNotificationChannel(activeChannel)
            nm.createNotificationChannel(doneChannel)
        }

        fun startOrUpdate(context: Context) {
            ensureNotificationChannels(context)
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun postCompletionNotification(
            context: Context,
            downloadId: Long,
            fileName: String,
            success: Boolean,
            error: String? = null
        ) {
            ensureNotificationChannels(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
            }
            val pi = PendingIntent.getActivity(
                context,
                (2000 + (downloadId % 1000)).toInt(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_download_notification)
                .setContentTitle(if (success) "Download Complete" else "Download Failed")
                .setContentText(if (success) fileName else "$fileName — ${error ?: "Error"}")
                .setColor(if (success) 0xFF00E5FF.toInt() else 0xFFFF5252.toInt())
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            runCatching {
                nm.notify((8000 + (downloadId % 1000)).toInt(), notification)
            }
        }
    }
}
