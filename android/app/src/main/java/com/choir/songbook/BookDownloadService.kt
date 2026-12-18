package com.choir.songbook

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** 独立于页面的歌本下载服务：后台/息屏继续下载、校验并安装。 */
class BookDownloadService : Service() {

    data class Progress(
        val id: String,
        val name: String,
        val done: Long,
        val total: Long,
        val active: Boolean
    )

    companion object {
        private const val TAG = "BookDownload"
        private const val CHANNEL = "book_downloads"
        private const val NOTIFICATION_ID = 3101
        private const val EXTRA_ID = "id"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_VERSION = "version"
        private const val EXTRA_BYTES = "bytes"
        private const val EXTRA_SHA256 = "sha256"
        private const val EXTRA_URL = "url"
        private const val WAKE_LOCK_TIMEOUT = 4 * 60 * 60 * 1000L

        private val jobs = ConcurrentHashMap<String, Progress>()

        fun current(id: String): Progress? = jobs[id]
        fun activeIds(): Set<String> = jobs.values.filter { it.active }.map { it.id }.toSet()

        fun start(context: Context, entry: BookInstaller.Entry): Boolean {
            val active = jobs[entry.id]
            if (active?.active == true) return false
            val intent = Intent(context, BookDownloadService::class.java).apply {
                putExtra(EXTRA_ID, entry.id)
                putExtra(EXTRA_NAME, entry.name)
                putExtra(EXTRA_VERSION, entry.version)
                putExtra(EXTRA_BYTES, entry.bytes)
                putExtra(EXTRA_SHA256, entry.sha256)
                putExtra(EXTRA_URL, entry.url)
            }
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                Log.e(TAG, "start service failed", e)
                false
            }
        }

        fun openManagerIntent(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context, 0, Intent(context, BookManagerActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var running = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val entry = intent?.toEntry() ?: run {
            stopIfIdle()
            return START_NOT_STICKY
        }
        if (jobs[entry.id]?.active == true) {
            stopIfIdle()
            return START_NOT_STICKY
        }
        ensureChannel()
        running++
        jobs[entry.id] = Progress(entry.id, entry.name, 0, entry.bytes, true)
        startForegroundWithType(summaryNotification())
        acquireWakeLock()
        scope.launch {
            var lastNotification = 0L
            val ok = try {
                BookInstaller.install(applicationContext, entry) { done, total ->
                    jobs[entry.id] = Progress(entry.id, entry.name, done, total, true)
                    val now = System.currentTimeMillis()
                    if (now - lastNotification >= 500L || (total > 0 && done >= total)) {
                        lastNotification = now
                        notifyProgress()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "install failed: ${entry.id}", e)
                false
            }
            jobs.remove(entry.id)
            running = (running - 1).coerceAtLeast(0)
            notifyFinished(entry.name, ok)
            if (running == 0) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                releaseWakeLock()
            } else {
                notifyProgress()
            }
            stopIfIdle()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun stopIfIdle() {
        if (running == 0) stopSelf()
    }

    private fun startForegroundWithType(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notification(name: String, progress: Int, ongoing: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.book_download_notification_title))
            .setContentText(getString(R.string.book_download_notification_progress, name, progress))
            .setContentIntent(openManagerIntent(this))
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setProgress(100, progress, false)
            .build()

    private fun notifyProgress() {
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, summaryNotification())
    }

    /** 多本同时下载时，前台通知显示正在下载的总数和第一本，不串书。 */
    private fun summaryNotification(): Notification {
        val active = jobs.values.filter { it.active }
        val first = active.firstOrNull()
        val text = if (active.size > 1) {
            getString(R.string.book_download_notification_multiple, active.size, first?.name.orEmpty())
        } else {
            getString(
                R.string.book_download_notification_progress,
                first?.name.orEmpty(),
                first?.let { percent(it.done, it.total) } ?: 0
            )
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.book_download_notification_title))
            .setContentText(text)
            .setContentIntent(openManagerIntent(this))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, first?.let { percent(it.done, it.total) } ?: 0, false)
            .build()
    }

    private fun notifyFinished(name: String, ok: Boolean) {
        // 用另一个 id，避免覆盖仍在运行的其他歌本下载通知。
        val text = getString(
            if (ok) R.string.book_download_notification_success
            else R.string.book_download_notification_failed,
            name
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.book_download_notification_title))
            .setContentText(text)
            .setContentIntent(openManagerIntent(this))
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID + name.hashCode().and(0x3fff), notification)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(
            CHANNEL,
            getString(R.string.book_download_notification_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply { setShowBadge(false) }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(PowerManager::class.java) ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cantico:book-download").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT)
            }
        } catch (e: Exception) {
            Log.w(TAG, "wake lock failed", e)
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun percent(done: Long, total: Long): Int =
        if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0

    private fun Intent.toEntry(): BookInstaller.Entry? {
        val id = getStringExtra(EXTRA_ID)?.trim().orEmpty()
        val url = getStringExtra(EXTRA_URL)?.trim().orEmpty()
        if (id.isEmpty() || url.isEmpty()) return null
        return BookInstaller.Entry(
            id = id,
            name = getStringExtra(EXTRA_NAME) ?: id,
            version = getIntExtra(EXTRA_VERSION, 1),
            bytes = getLongExtra(EXTRA_BYTES, 0L),
            sha256 = getStringExtra(EXTRA_SHA256).orEmpty(),
            url = url
        )
    }
}
