package com.exo.musicplayer.data.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.exo.musicplayer.R

/**
 * Lightweight foreground notification service that keeps Android from killing or
 * throttling in-app APK update downloads when the user switches apps or locks the screen.
 */
class UpdateDownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
                val downloaded = intent.getLongExtra(EXTRA_DOWNLOADED, 0L)
                val total = intent.getLongExtra(EXTRA_TOTAL, -1L)
                val notification = buildNotification(this, version, downloaded, total)
                startForegroundCompat(notification)
            }
            else -> {
                val version = intent?.getStringExtra(EXTRA_VERSION).orEmpty()
                val notification = buildNotification(this, version, 0L, -1L)
                startForegroundCompat(notification)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        private const val CHANNEL_ID = "lucense_updates"
        private const val NOTIFICATION_ID = 4107
        private const val ACTION_START = "com.exo.musicplayer.action.UPDATE_DOWNLOAD_START"
        private const val ACTION_UPDATE = "com.exo.musicplayer.action.UPDATE_DOWNLOAD_PROGRESS"
        private const val ACTION_STOP = "com.exo.musicplayer.action.UPDATE_DOWNLOAD_STOP"
        private const val EXTRA_VERSION = "version"
        private const val EXTRA_DOWNLOADED = "downloaded"
        private const val EXTRA_TOTAL = "total"

        @Volatile
        private var active = false

        fun start(context: Context, version: String) {
            val intent = Intent(context, UpdateDownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_VERSION, version)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
                active = true
            }
        }

        fun updateProgress(context: Context, version: String, downloadedBytes: Long, totalBytes: Long) {
            if (!active) return
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            ensureChannel(context)
            runCatching {
                mgr.notify(NOTIFICATION_ID, buildNotification(context, version, downloadedBytes, totalBytes))
            }
        }

        fun stop(context: Context) {
            val wasActive = active
            active = false
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            runCatching { mgr?.cancel(NOTIFICATION_ID) }
            if (!wasActive) return
            runCatching {
                context.stopService(Intent(context, UpdateDownloadService::class.java))
            }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "App updates",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress while downloading Lucense updates."
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }

        private fun buildNotification(
            context: Context,
            version: String,
            downloadedBytes: Long,
            totalBytes: Long
        ): Notification {
            val title = if (version.isNotBlank()) "Downloading Lucense $version" else "Downloading Lucense update"
            val doneLabel = AndroidAppUpdater.formatMegabytes(downloadedBytes)
            val totalLabel = AndroidAppUpdater.formatMegabytes(totalBytes)
            val text = when {
                doneLabel.isNotEmpty() && totalLabel.isNotEmpty() -> "$doneLabel / $totalLabel"
                doneLabel.isNotEmpty() -> doneLabel
                else -> "Starting download…"
            }
            val indeterminate = totalBytes <= 0L
            val max = if (indeterminate) 0 else 100
            val progress = if (indeterminate) 0 else ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setProgress(max, progress, indeterminate)
                .build()
        }
    }
}
