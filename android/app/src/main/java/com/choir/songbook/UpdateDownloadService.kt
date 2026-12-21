package com.choir.songbook

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 应用更新下载服务。
 *
 * 更新包下载以前跑在页面协程里，退到后台或息屏后会被系统掐断网络（实测 SocketException），
 * 所以改成前台服务：持有 dataSync 类型的前台通知与唤醒锁，锁屏也能把安装包下完。
 */
class UpdateDownloadService : Service() {

    companion object {
        private const val TAG = "UpdateDownload"
        private val running = AtomicBoolean(false)

        fun isRunning(): Boolean = running.get()

        fun start(context: Context): Boolean {
            if (running.get()) return false
            return try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, UpdateDownloadService::class.java)
                )
                true
            } catch (e: Exception) {
                Log.e(TAG, "start failed", e)
                false
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppUpdate.ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 必须立刻进前台，否则 Android 8+ 会在 5 秒内抛异常。
        val notification = AppUpdate.foregroundNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                AppUpdate.NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(AppUpdate.NOTIF_ID, notification)
        }

        if (!running.compareAndSet(false, true)) return START_NOT_STICKY

        scope.launch {
            AppUpdate.acquireWakeLock(this@UpdateDownloadService)
            val ok = try {
                AppUpdate.runDownload(this@UpdateDownloadService)
            } catch (e: Exception) {
                Log.e(TAG, "download crashed", e)
                false
            } finally {
                AppUpdate.releaseWakeLock()
            }
            AppUpdate.finishAfterDownload(this@UpdateDownloadService, ok)
            running.set(false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running.set(false)
        scope.cancel()
        super.onDestroy()
    }
}
