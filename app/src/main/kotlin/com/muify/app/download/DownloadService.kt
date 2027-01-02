package com.muify.app.download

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
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.DownloadStatus
import com.muify.app.model.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the process alive while downloads run and mirrors their
 * progress in a low-priority notification. The actual queue lives in [DownloadEngine].
 */
class DownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var deferredNotifyJob: Job? = null
    private var lastSummary: String = ""
    private var lastNotifyAt: Long = 0L
    private var foregroundStarted = false
    private var channelLanguage: String? = null

    private fun appStrings(): AppStrings {
        val app = application as? MuifyApplication ?: return stringsFor(null)
        return stringsFor(app.container.repository.data.value.settings.language)
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val engine = (application as MuifyApplication).container.downloads
        collectJob = serviceScope.launch {
            engine.tasks.collectLatest { tasks -> render(tasks) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val tasks = (application as MuifyApplication).container.downloads.tasks.value
        if (tasks.none { it.isActive }) {
            // We may have been started with startForegroundService(): always enter the foreground
            // before stopping, otherwise Android throws ForegroundServiceDidNotStartInTimeException.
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

    private fun render(tasks: List<DownloadTask>) {
        ensureChannelLanguage()
        val active = tasks.filter { it.isActive }
        if (active.isEmpty()) {
            if (foregroundStarted) stopSelfSafely() else stopSelf()
            return
        }
        val current = active.firstOrNull { it.status == DownloadStatus.RUNNING } ?: active.first()
        val percent = current.progress?.let { (it * 100).toInt() }
        val summary = "${active.size}|${current.trackId}|${current.status}|${percent ?: -1}"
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
        // Skip identical notifications entirely; rate-limit real changes and keep the trailing update.
        if (summary == lastSummary) return
        val elapsed = now - lastNotifyAt
        if (elapsed < NOTIFY_MIN_INTERVAL_MS) {
            if (deferredNotifyJob?.isActive != true) {
                val delayMs = (NOTIFY_MIN_INTERVAL_MS - elapsed).coerceAtLeast(50L)
                deferredNotifyJob = serviceScope.launch {
                    delay(delayMs)
                    deferredNotifyJob = null
                    render((application as MuifyApplication).container.downloads.tasks.value)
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
            putExtra(EXTRA_OPEN_DOWNLOADS, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val s = appStrings()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_muify)
            .setContentTitle(s["service.downloads.idle_title"])
            .setContentText(s["service.downloads.idle_text"])
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun buildNotification(active: List<DownloadTask>, current: DownloadTask, percent: Int?): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DOWNLOADS, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val s = appStrings()
        val title = if (active.size == 1) {
            s.format("service.downloads.title_one", current.title)
        } else {
            s.format("service.downloads.title_many", active.size)
        }
        val text = when {
            percent != null -> "${current.artist} · $percent%"
            current.status == DownloadStatus.QUEUED -> s["service.downloads.waiting"]
            else -> current.artist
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
        if (percent != null) {
            builder.setProgress(100, percent.coerceIn(0, 100), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        if (active.size > 1) {
            builder.setSubText(
                s.format(
                    "service.downloads.subtext",
                    active.count { it.status == DownloadStatus.RUNNING },
                    active.size,
                ),
            )
        }
        return builder.build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val s = appStrings()
        channelLanguage = s.language
        val channel = NotificationChannel(
            CHANNEL_ID,
            s["service.downloads.channel_name"],
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = s["service.downloads.channel_desc"]
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /** Recreates the channel with the stored-language name when the user switches language. */
    private fun ensureChannelLanguage() {
        val language = appStrings().language
        if (language != channelLanguage) createChannel()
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
        private const val TAG = "DownloadService"
        private const val CHANNEL_ID = "muify_downloads"
        private const val NOTIFICATION_ID = 4102
        private const val NOTIFY_MIN_INTERVAL_MS = 1_000L
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"

        fun ensureRunning(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            }.onFailure { Log.w(TAG, "Could not start DownloadService", it) }
        }
    }
}
