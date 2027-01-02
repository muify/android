package com.muify.app.torrent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.muify.app.MainActivity
import com.muify.app.MuifyApplication
import com.muify.app.R
import com.muify.app.download.DownloadService
import com.muify.app.ui.util.formatBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the process alive while torrent downloads run and mirrors their
 * progress in a low-priority notification. The queue and libtorrent session live in [TorrentEngine].
 */
class TorrentService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var deferredNotifyJob: Job? = null
    private var lastSummary: String = ""
    private var lastNotifyAt: Long = 0L
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val engine = (application as MuifyApplication).container.torrents
        collectJob = serviceScope.launch {
            engine.tasks.collectLatest { tasks -> render(tasks) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val tasks = (application as MuifyApplication).container.torrents.tasks.value
        if (tasks.none { it.isActive }) {
            // Starting a foreground service requires startForeground() even when the queue is empty.
            if (startForegroundSafely(idleNotification())) foregroundStarted = true
            stopSelfSafely()
            return START_NOT_STICKY
        }
        render(tasks)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        deferredNotifyJob?.cancel()
        deferredNotifyJob = null
        collectJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun render(tasks: List<TorrentTask>) {
        val active = tasks.filter { it.isActive }
        if (active.isEmpty()) {
            if (foregroundStarted) stopSelfSafely() else stopSelf()
            return
        }
        val current = active.firstOrNull { it.status == TorrentTaskStatus.DOWNLOADING } ?: active.first()
        val percent = if (current.status == TorrentTaskStatus.DOWNLOADING || current.status == TorrentTaskStatus.IMPORTING) {
            (current.progress * 100f).toInt().coerceIn(0, 100)
        } else {
            -1
        }
        // Key only on count, task id, status, and whole-percent progress so rate/peer jitter
        // never triggers redundant system_server + SystemUI notification updates.
        val summary = "${active.size}|${current.id}|${current.status}|$percent"
        val now = SystemClock.elapsedRealtime()
        if (!foregroundStarted) {
            val notification = buildNotification(active, current, percent)
            if (startForegroundSafely(notification)) {
                foregroundStarted = true
                lastSummary = summary
                lastNotifyAt = now
            } else {
                stopSelf()
            }
            return
        }
        if (summary == lastSummary) return
        val elapsed = now - lastNotifyAt
        if (elapsed < NOTIFY_MIN_INTERVAL_MS) {
            if (deferredNotifyJob?.isActive != true) {
                val delayMs = (NOTIFY_MIN_INTERVAL_MS - elapsed).coerceAtLeast(50L)
                deferredNotifyJob = serviceScope.launch {
                    delay(delayMs)
                    deferredNotifyJob = null
                    render((application as MuifyApplication).container.torrents.tasks.value)
                }
            }
            return
        }
        deferredNotifyJob?.cancel()
        deferredNotifyJob = null
        lastSummary = summary
        lastNotifyAt = now
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, buildNotification(active, current, percent))
    }

    private fun startForegroundSafely(notification: Notification): Boolean =
        runCatching { startForeground(NOTIFICATION_ID, notification) }
            .onFailure { Log.w(TAG, "Could not enter foreground", it) }
            .isSuccess

    private fun idleNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(DownloadService.EXTRA_OPEN_DOWNLOADS, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_muify)
            .setContentTitle("Muify downloads")
            .setContentText("Checking the torrent queue…")
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun buildNotification(active: List<TorrentTask>, current: TorrentTask, percent: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(DownloadService.EXTRA_OPEN_DOWNLOADS, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = when {
            active.size > 1 -> "Downloading ${active.size} torrents"
            current.sourceKind == TorrentSourceKind.MAGNET.name && !current.metadataReady -> "Fetching torrent details"
            else -> current.name
        }
        val text = when (current.status) {
            TorrentTaskStatus.FETCHING_METADATA -> "Waiting for torrent metadata…"
            TorrentTaskStatus.CHECKING -> "Checking downloaded pieces…"
            TorrentTaskStatus.IMPORTING -> "Adding audio to your library…"
            else -> buildString {
                append(percent).append('%')
                if (current.downloadRate > 0L) append(" · ").append(formatBytes(current.downloadRate)).append("/s")
                if (current.numPeers > 0) append(" · ").append(current.numPeers).append(" peers")
            }
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_muify)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (percent >= 0) builder.setProgress(100, percent, false) else builder.setProgress(0, 0, true)
        if (active.size > 1) {
            builder.setSubText("${active.count { it.status == TorrentTaskStatus.DOWNLOADING }} downloading · ${active.size} active")
        }
        return builder.build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Torrent downloads",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Progress for licensed torrent downloads"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun stopSelfSafely() {
        deferredNotifyJob?.cancel()
        deferredNotifyJob = null
        if (foregroundStarted) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            foregroundStarted = false
        }
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        stopSelf()
    }

    companion object {
        private const val TAG = "TorrentService"
        private const val CHANNEL_ID = "muify_torrents"
        private const val NOTIFICATION_ID = 4103
        private const val NOTIFY_MIN_INTERVAL_MS = 3_000L

        fun ensureRunning(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, TorrentService::class.java))
            }.onFailure { Log.w(TAG, "Could not start TorrentService", it) }
        }
    }
}
