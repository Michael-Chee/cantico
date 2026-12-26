package com.choir.songbook

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * 冷启动自动检查一次，设置页可手动再查。
 * 仓库必须公开，手机才能读到 update.json。安装包放在 Gitee 发行版。
 * 歌页仍在本地；只有这一处会联网。
 *
 * 下载在应用内完成（不依赖系统下载管理器）：通知栏常驻进度条，
 * 单段最多重试 3 次，下完校验 APK 结构后自动拉起系统安装器。
 */
object AppUpdate {

    // 更新源由本团自己的仓库托管（发布权在团里，不依赖外部仓库的写权限）。
    const val MANIFEST_URL =
        "https://gitee.com/michael-chee-battista/choir-songbook/raw/master/update.json"

    private const val PREF = "app_update"
    private const val KEY_PARTS = "parts"
    private const val KEY_PART_INDEX = "part_index"
    private const val KEY_PART_SIZES = "part_sizes"
    private const val KEY_TOTAL_SIZE = "total_size"
    private const val KEY_SHA256 = "sha256"
    private const val KEY_VERSION = "version_name"
    private const val KEY_VERSION_CODE = "version_code"
    private const val KEY_LAST_OFFERED = "last_offered"
    private const val KEY_WAIT_INSTALL = "wait_install"
    /** 后台下载完成、等待用户回到 App 再拉起安装器。 */
    private const val KEY_READY_INSTALL = "ready_install"
    /** 是否已经提示过「允许后台运行」。 */
    private const val KEY_BATTERY_ASKED = "battery_asked"
    private const val APK_FILE = "cantico-update.apk"
    private const val PATCH_FILE = "cantico-update.patch"
    private const val KEY_PATCH_FROM = "patch_from"
    private const val KEY_PATCH_URL = "patch_url"
    private const val KEY_PATCH_SIZE = "patch_size"
    private const val KEY_PATCH_SHA = "patch_sha"
    private const val KEY_PATCH_FROM_SHA = "patch_from_sha"

    internal const val NOTIF_ID = 1001
    internal const val CHANNEL = "cantico_update"
    private const val REQ_NOTIF = 1002

    // Gitee 附件 CDN 不支持 Range 断点续传，单段中断只能从头下，
    // 因此超时要足够宽容、重试次数要足够多，避免弱网下反复判死。
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 60_000
    private const val STALL_LIMIT_MS = 90_000L
    private const val MAX_ATTEMPTS = 6
    private const val WAKE_LOCK_TIMEOUT_MS = 40L * 60L * 1000L

    private var launchChecked = false
    private var offering = false
    private var bound: FragmentActivity? = null
    /** 页面是否在前台（onResume 到 onPause 之间）。后台时不能直接拉起安装器，只能发通知。 */
    @Volatile
    private var hostResumed = false
    private val ui = Handler(Looper.getMainLooper())

    @Volatile
    private var downloading = false

    private var wakeLock: PowerManager.WakeLock? = null

    fun bind(activity: FragmentActivity) {
        bound = activity
    }

    fun unbind(activity: FragmentActivity) {
        if (bound === activity) {
            bound = null
            hostResumed = false
            // Activity 销毁时 dialog 可能没有走 dismiss，这里复位，避免以后永远不再提示。
            offering = false
        }
    }

    /** 页面进入后台（onPause）：此后下载完成不能直接拉起安装器，要改发通知。 */
    fun onHostPause(activity: FragmentActivity) {
        if (bound === activity) hostResumed = false
    }

    /** 每次进程冷启动检查一次。没有网或地址还没配置时安静跳过。 */
    fun checkOnLaunch(activity: FragmentActivity) {
        if (launchChecked || !isConfigured() || !isOnline(activity)) return
        launchChecked = true
        // 已经装上清单里的版本后，清掉占空间的安装包与分段。
        cleanupIfInstalled(activity)
        activity.lifecycleScope.launch {
            val remote = load() ?: return@launch
            if (!isAlive(activity)) return@launch
            // 同一版本自动提示一次即可，避免每次冷启动都弹；手动检查更新不受此限制。
            if (remote.versionCode > BuildConfig.VERSION_CODE &&
                remote.versionCode > prefs(activity).getInt(KEY_LAST_OFFERED, 0)
            ) {
                showOffer(activity, remote)
            }
        }
    }

    fun checkManual(activity: FragmentActivity, onStatus: (String) -> Unit) {
        if (!isConfigured()) {
            val msg = activity.getString(R.string.update_not_configured)
            onStatus(msg)
            toast(activity, msg)
            return
        }
        if (!isOnline(activity)) {
            val msg = activity.getString(R.string.update_failed)
            onStatus(msg)
            toast(activity, msg)
            return
        }
        onStatus(activity.getString(R.string.update_checking))
        activity.lifecycleScope.launch {
            val remote = load()
            if (!isAlive(activity)) return@launch
            when {
                remote == null -> {
                    val msg = activity.getString(R.string.update_failed)
                    onStatus(msg)
                    toast(activity, msg)
                }
                remote.versionCode > BuildConfig.VERSION_CODE -> {
                    onStatus(activity.getString(R.string.update_found_title, remote.versionName))
                    showOffer(activity, remote)
                }
                else -> {
                    val msg = activity.getString(R.string.update_latest, remote.versionName)
                    onStatus(msg)
                    toast(activity, msg)
                }
            }
        }
    }

    /** 从「允许安装未知应用」返回后继续下载；后台下完回到前台则直接安装。 */
    fun onHostResume(activity: FragmentActivity) {
        hostResumed = true
        val prefs = prefs(activity)
        if (prefs.getBoolean(KEY_WAIT_INSTALL, false)) {
            if (!canInstall(activity)) return
            prefs.edit().putBoolean(KEY_WAIT_INSTALL, false).apply()
            startDownload(activity, 0, fresh = true)
            return
        }
        if (prefs.getBoolean(KEY_READY_INSTALL, false) && !downloading) {
            prefs.edit().putBoolean(KEY_READY_INSTALL, false).apply()
            install(activity)
        }
    }

    private fun showOffer(activity: FragmentActivity, remote: Release) {
        if (offering || !isAlive(activity)) return
        offering = true
        prefs(activity).edit().putInt(KEY_LAST_OFFERED, remote.versionCode).apply()
        val builder = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_found_title, remote.versionName))
            .setOnDismissListener { offering = false }
        if (remote.parts.isEmpty()) {
            builder.setMessage(activity.getString(R.string.update_no_apk, remote.versionName))
            builder.setPositiveButton(android.R.string.ok, null)
        } else {
            val notes = remote.notes.ifBlank { activity.getString(R.string.update_notes_empty) }
            builder.setMessage(notes)
            builder.setPositiveButton(R.string.update_now) { _, _ -> beginDownload(activity, remote) }
            if (remote.force) {
                builder.setCancelable(false)
                builder.setNegativeButton(R.string.update_exit) { _, _ -> activity.finish() }
            } else {
                builder.setNegativeButton(R.string.update_later, null)
            }
        }
        builder.show()
    }

    private fun beginDownload(activity: FragmentActivity, remote: Release) {
        if (remote.parts.isEmpty() || remote.parts.any { !isHttps(it) }) {
            toast(activity, activity.getString(R.string.update_failed))
            return
        }
        activity.lifecycleScope.launch {
            // 已经下好并通过校验的同版本安装包：直接拉起安装器，不再重下 384MB。
            val ready = withContext(Dispatchers.IO) { readyPackage(activity) }
            if (!isAlive(activity)) return@launch
            if (ready != null && ready.versionCode == remote.versionCode) {
                Log.d("AppUpdate", "reuse verified package ${ready.versionCode}")
                install(activity)
                return@launch
            }
            requestNotificationPermission(activity)
            if (!canInstall(activity)) {
                prefs(activity).edit().putBoolean(KEY_WAIT_INSTALL, true).apply()
                toast(activity, activity.getString(R.string.update_need_permission))
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${activity.packageName}")
                })
                return@launch
            }
            maybeAskBattery(activity)
            // 同版本、同分段清单再点更新：保留已落盘的分段，从断点继续；只有换版本才清空重下。
            val sameJob = loadVersionCode(activity) == remote.versionCode &&
                loadParts(activity) == remote.parts
            if (!sameJob) {
                deleteReady(activity)
                saveJob(activity, remote.parts, remote.versionName, remote.versionCode, remote.sha256, 0, remote.totalSize)
            }
            savePatch(activity, remote.patch)
            startDownload(activity, 0, fresh = !sameJob)
        }
    }

    /**
     * 息屏下载需要豁免电池优化：MIUI 等系统会禁用唤醒锁并冻结后台进程，
     * 前台服务也不一定够。这里只提示一次，下载照常开始，不阻塞流程。
     */
    private fun maybeAskBattery(activity: FragmentActivity) {
        val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        if (pm.isIgnoringBatteryOptimizations(activity.packageName)) return
        val prefs = prefs(activity)
        if (prefs.getBoolean(KEY_BATTERY_ASKED, false)) return
        prefs.edit().putBoolean(KEY_BATTERY_ASKED, true).apply()
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_battery_title))
            .setMessage(activity.getString(R.string.update_battery_message))
            .setPositiveButton(activity.getString(R.string.update_battery_go)) { _, _ ->
                try {
                    activity.startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                            .setData(Uri.parse("package:${activity.packageName}"))
                    )
                } catch (_: Exception) {
                }
            }
            .setNegativeButton(activity.getString(R.string.update_later), null)
            .show()
    }

    private fun startDownload(ctx: Context, index: Int, fresh: Boolean) {
        val parts = loadParts(ctx)
        if (index !in parts.indices || !isHttps(parts[index])) return
        if (downloading) {
            toast(ctx, ctx.getString(R.string.update_already_downloading))
            return
        }
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (dir == null) {
            toast(ctx, ctx.getString(R.string.update_download_failed))
            return
        }
        dir.mkdirs()
        if (fresh) {
            File(dir, APK_FILE).delete()
            dir.listFiles()?.forEach { file ->
                if (file.name.startsWith("cantico-update.part") || file.name == PATCH_FILE) file.delete()
            }
            savePartSizes(ctx, emptyList())
        }
        downloading = true
        ensureChannel(ctx)
        // 交给前台服务：退出页面、息屏都能继续下载。
        if (!UpdateDownloadService.start(ctx)) {
            downloading = false
            toast(ctx, ctx.getString(R.string.update_download_failed))
        }
    }

    /** 前台服务调用：优先差分补丁，失败再走全量分段并做整包校验。 */
    internal fun runDownload(ctx: Context): Boolean {
        val parts = loadParts(ctx)
        if (parts.isEmpty() || parts.any { !isHttps(it) }) return false
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return false
        dir.mkdirs()
        // 差分：仅当本机安装版本 == 补丁的 from 版本；任何一步失败自动回退全量。
        if (tryPatch(ctx, dir)) return true
        val ok = downloadAll(ctx, parts, dir, loadTotalSize(ctx), loadSha256(ctx))
        if (!ok) return false
        val file = File(dir, APK_FILE)
        return verifyApk(ctx, file, loadVersionCode(ctx)) is VerifyResult.Ok
    }

    /**
     * 差分更新：下载几 MB 补丁 → 校验补丁与旧包 → 用旧 APK 还原新 APK →
     * 校验新包 sha256 / 版本 / 签名。任何一步失败返回 false，由调用方回退全量分段下载。
     */
    private fun tryPatch(ctx: Context, dir: File): Boolean {
        val patch = loadPatch(ctx) ?: return false
        if (patch.from != BuildConfig.VERSION_CODE) {
            Log.d("AppUpdate", "patch skip: from=${patch.from} installed=${BuildConfig.VERSION_CODE}")
            return false
        }
        val src = File(ctx.applicationInfo.sourceDir)
        if (!src.isFile || src.length() < 1_000_000L) return false
        if (patch.fromSha256.isNotEmpty() && !sha256(src).equals(patch.fromSha256, ignoreCase = true)) {
            Log.w("AppUpdate", "patch skip: source apk sha mismatch")
            return false
        }
        val patchFile = File(dir, PATCH_FILE)
        patchFile.delete()
        val ok = downloadOne(ctx, patch.url, patchFile, 0L, patch.size)
        if (!ok || patchFile.length() != patch.size ||
            !sha256(patchFile).equals(patch.sha256, ignoreCase = true)
        ) {
            Log.w("AppUpdate", "patch download/verify failed")
            patchFile.delete()
            return false
        }
        val out = File(dir, APK_FILE)
        out.delete()
        notifyMerging(ctx)
        return try {
            ApkPatch.apply(src, patchFile, out)
            patchFile.delete()
            val shaOk = loadSha256(ctx).isEmpty() || sha256(out).equals(loadSha256(ctx), ignoreCase = true)
            val verified = shaOk && verifyApk(ctx, out, loadVersionCode(ctx)) is VerifyResult.Ok
            if (!verified) {
                Log.e("AppUpdate", "patched apk verify failed (sha=$shaOk)")
                out.delete()
            } else {
                savePartSizes(ctx, emptyList())
                Log.d("AppUpdate", "patch applied, size=${out.length()}")
            }
            verified
        } catch (e: Exception) {
            Log.e("AppUpdate", "patch apply failed", e)
            out.delete()
            patchFile.delete()
            false
        }
    }

    /** 前台服务调用：下载结束后的安装或失败提示。 */
    internal fun finishAfterDownload(ctx: Context, ok: Boolean) {
        downloading = false
        if (!ok) {
            notifyFailed(ctx)
            return
        }
        val file = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), APK_FILE)
        when (val result = verifyApk(ctx, file, loadVersionCode(ctx))) {
            is VerifyResult.Ok -> {
                val activity = bound
                if (hostResumed && activity != null && isAlive(activity)) {
                    install(activity)
                } else {
                    // 退到后台/锁屏时系统禁止从后台拉起安装器（Android 10+ 直接拦截），
                    // 这里发一条可点的通知，并记下待安装标记：用户回到 App 会自动拉起安装器。
                    notifyReadyToInstall(ctx)
                }
            }
            is VerifyResult.NotNewer -> notifyFailed(ctx)
            is VerifyResult.VersionMismatch -> notifyFailed(ctx)
            is VerifyResult.SignatureMismatch -> notifySignatureMismatch(ctx)
            else -> notifyFailed(ctx)
        }
    }

    /** 前台服务的常驻通知：进前台前必须先有它，否则系统会抛异常。 */
    internal fun foregroundNotification(ctx: Context): Notification =
        NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(ctx.getString(R.string.update_notification_title))
            .setContentText(ctx.getString(R.string.update_notif_preparing))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .setContentIntent(openAppPendingIntent(ctx))
            .build()

    /** 后台下完的通知：点一下回到 App 就会拉起安装器。 */
    private fun notifyReadyToInstall(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_READY_INSTALL, true).apply()
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(ctx.getString(R.string.update_notification_title))
            .setContentText(ctx.getString(R.string.update_notif_ready))
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent(ctx))
        nm.notify(NOTIF_ID, builder.build())
    }

    private fun downloadAll(
        ctx: Context,
        parts: List<String>,
        dir: File,
        grandTotal: Long,
        expectedSha: String
    ): Boolean {
        // 每段下载成功后的实际字节数，用于下次整体重试时跳过已完整落盘的分段。
        val sizes = ArrayList(loadPartSizes(ctx))
        while (sizes.size < parts.size) sizes.add(-1L)

        // 已完整落盘分段的字节总和，作为全程进度的基数。
        var completedBytes = 0L

        for (i in parts.indices) {
            val target = if (parts.size == 1) File(dir, APK_FILE) else File(dir, partName(i))

            if (parts.size > 1) {
                val knownSize = sizes.getOrNull(i) ?: -1L
                if (knownSize > 0 && target.exists() && target.length() == knownSize) {
                    Log.d("AppUpdate", "part $i already complete (${target.length()} bytes), skip")
                    completedBytes += knownSize
                    postProgress(ctx, completedBytes, grandTotal, 0L)
                    continue
                }
            }

            var ok = false
            for (attempt in 1..MAX_ATTEMPTS) {
                if (downloadOne(ctx, parts[i], target, completedBytes, grandTotal)) {
                    ok = true
                    break
                }
                Log.d("AppUpdate", "part $i attempt $attempt/$MAX_ATTEMPTS failed")
                if (attempt < MAX_ATTEMPTS) {
                    val waitSec = backoffSeconds(attempt)
                    notifyRetry(ctx, attempt, waitSec)
                    Thread.sleep(waitSec * 1000L)
                }
            }
            if (!ok) return false

            if (parts.size > 1) {
                sizes[i] = target.length()
                savePartSizes(ctx, sizes)
            }
            completedBytes += target.length()
            postProgress(ctx, completedBytes, grandTotal, 0L)
        }
        if (parts.size > 1) {
            notifyMerging(ctx)
            if (!mergeParts(ctx, parts.size)) return false
        }
        val merged = File(dir, APK_FILE)
        if (grandTotal > 0 && merged.length() != grandTotal) {
            // 清单 apkSize 与合并结果不一致时先记录，最终仍由 verifyApk 校验版本与签名。
            Log.e("AppUpdate", "merged size ${merged.length()} != apkSize $grandTotal")
        }
        // 清单带 apkSha256 时做完整性校验；旧清单没有该字段则跳过，保持兼容。
        if (expectedSha.isNotEmpty()) {
            val actual = sha256(merged)
            if (!actual.equals(expectedSha, ignoreCase = true)) {
                Log.e("AppUpdate", "sha256 mismatch: $actual != $expectedSha")
                return false
            }
        }
        savePartSizes(ctx, emptyList())
        return isValidApk(merged)
    }

    /** 流式计算整包 SHA-256；383 MB 约 1–2 秒，只在 IO 线程调用。 */
    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun backoffSeconds(attempt: Int): Long = when (attempt) {
        1 -> 2L
        2 -> 4L
        3 -> 8L
        4 -> 15L
        else -> 30L
    }

    /** 下载单个分段；写 .tmp 完成后再改名，避免留下半截文件。 */
    private fun downloadOne(
        ctx: Context,
        url: String,
        target: File,
        baseBytes: Long,
        grandTotal: Long
    ): Boolean {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.delete()
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "ChoirSongbook/${BuildConfig.VERSION_CODE}")
                setRequestProperty("Accept", "application/vnd.android.package-archive,*/*")
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                Log.d("AppUpdate", "HTTP $code")
                return false
            }
            // Gitee 附件会 302 到 CDN；跟随重定向后必须复核最终协议，避免降级到明文 HTTP。
            if (conn.url.protocol != "https") {
                Log.e("AppUpdate", "redirected to insecure url: ${conn.url}")
                return false
            }
            val total = conn.contentLengthLong
            var done = 0L
            var lastTick = 0L
            var speedWindowBytes = 0L
            var speedWindowStart = System.currentTimeMillis()
            // 卡死检测独立于速度窗口：连续 STALL_LIMIT_MS 内新增字节不足 1KB 才判定停滞。
            var stallWindowStart = speedWindowStart
            var stallWindowBytes = 0L

            conn.inputStream.use { input ->
                java.io.FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (n > 0) {
                            speedWindowBytes += n
                            stallWindowBytes += n
                        }
                        // 旧实现先刷新 lastBytesAt 再比较，判断恒为 0，90 秒卡死检测实际从未生效。
                        if (now - stallWindowStart > STALL_LIMIT_MS) {
                            if (stallWindowBytes < 1024L) {
                                throw IOException("stalled ${STALL_LIMIT_MS}ms (${stallWindowBytes} bytes)")
                            }
                            stallWindowStart = now
                            stallWindowBytes = 0L
                        }
                        if (now - lastTick > 500 || (total > 0 && done >= total)) {
                            val elapsed = now - speedWindowStart
                            val speed = if (elapsed > 0) speedWindowBytes * 1000L / elapsed else 0L
                            lastTick = now
                            speedWindowBytes = 0L
                            speedWindowStart = now
                            postProgress(ctx, baseBytes + done, grandTotal, speed)
                        }
                    }
                }
            }
            if (total > 0 && tmp.length() != total) {
                Log.d("AppUpdate", "size mismatch: ${tmp.length()} / $total")
                return false
            }
            if (tmp.length() == 0L) return false
            if (!tmp.renameTo(target)) return false
            return true
        } catch (e: Exception) {
            Log.e("AppUpdate", "downloadOne failed", e)
            return false
        } finally {
            conn?.disconnect()
            tmp.delete()
        }
    }

    private fun postProgress(
        ctx: Context,
        done: Long,
        total: Long,
        speedBps: Long
    ) {
        val speedText = if (speedBps > 100_000L) " · ${mb(speedBps)}/s" else ""
        val text = if (total > 0) {
            val pct = (done * 100 / total).toInt().coerceIn(0, 100)
            "下载中 $pct% · ${mb(done)} / ${mb(total)} MB$speedText"
        } else {
            "下载中 ${mb(done)} MB$speedText"
        }
        notifyProgress(ctx, total, done, text)
    }

    private fun notifyRetry(ctx: Context, attempt: Int, waitSec: Long) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val text = ctx.getString(R.string.update_notif_retry, waitSec.toInt(), attempt)
        val builder = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(ctx.getString(R.string.update_notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .setContentIntent(openAppPendingIntent(ctx))
        nm.notify(NOTIF_ID, builder.build())
    }

    private fun notifyMerging(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(ctx.getString(R.string.update_notification_title))
            .setContentText(ctx.getString(R.string.update_notif_merging))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .setContentIntent(openAppPendingIntent(ctx))
        nm.notify(NOTIF_ID, builder.build())
    }

    private fun mergeParts(ctx: Context, count: Int): Boolean {
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return false
        val out = File(dir, APK_FILE)
        return try {
            java.io.FileOutputStream(out).use { output ->
                val buf = ByteArray(1024 * 1024)
                for (i in 0 until count) {
                    val part = File(dir, partName(i))
                    if (!part.exists()) return false
                    part.inputStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                        }
                    }
                }
            }
            out.length() > 0L
        } catch (_: Exception) {
            false
        }
    }

    private fun isValidApk(f: File): Boolean {
        if (!f.exists() || f.length() < 1_000_000L) return false
        return try {
            ZipFile(f).use { it.getEntry("AndroidManifest.xml") != null }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 下载完成后的安装包校验：版本号必须与清单一致、高于当前版本，签名必须与已安装应用一致。
     * 覆盖安装失败时系统只会弹“应用未安装”，版本不变，用户会陷入“升级多次仍提示更新”。
     */
    private sealed class VerifyResult {
        object Ok : VerifyResult()
        object Missing : VerifyResult()
        data class VersionMismatch(val expected: Int, val actual: Int) : VerifyResult()
        data class NotNewer(val actual: Int) : VerifyResult()
        object SignatureMismatch : VerifyResult()
        data class Error(val message: String) : VerifyResult()
    }

    @Suppress("DEPRECATION")
    private fun verifyApk(ctx: Context, file: File, expectedCode: Int): VerifyResult {
        if (!file.exists()) return VerifyResult.Missing
        return try {
            val pm = ctx.packageManager
            val flags = if (Build.VERSION.SDK_INT >= 28) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val archive = if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageArchiveInfo(file.absolutePath, flags)
            } ?: return VerifyResult.Missing
            val actual = if (Build.VERSION.SDK_INT >= 28) {
                archive.longVersionCode.toInt()
            } else {
                archive.versionCode
            }
            if (expectedCode > 0 && actual != expectedCode) {
                return VerifyResult.VersionMismatch(expectedCode, actual)
            }
            if (actual <= BuildConfig.VERSION_CODE) return VerifyResult.NotNewer(actual)
            val installed = if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageInfo(ctx.packageName, flags)
            }
            if (!sameSigner(installed, archive)) return VerifyResult.SignatureMismatch
            VerifyResult.Ok
        } catch (e: Exception) {
            Log.e("AppUpdate", "verifyApk failed", e)
            VerifyResult.Error(e.message ?: "verify failed")
        }
    }

    private fun sameSigner(installed: PackageInfo, archive: PackageInfo): Boolean {
        val a = signerDigests(installed)
        val b = signerDigests(archive)
        return a.isNotEmpty() && a == b
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            // 用当前 APK 的实际签名证书比对；历史证书链会在密钥轮换时产生误判。
            info.signingInfo?.apkContentsSigners ?: return emptySet()
        } else {
            info.signatures ?: return emptySet()
        }
        return signatures.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    /** 签名不一致时覆盖安装必然失败；明确告知要卸载旧版，而不是让系统安装器反复报错。 */
    private fun notifySignatureMismatch(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm?.notify(
            NOTIF_ID,
            NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(ctx.getString(R.string.update_signature_mismatch_title))
                .setContentText(ctx.getString(R.string.update_signature_mismatch))
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(ctx.getString(R.string.update_signature_mismatch))
                )
                .setOngoing(false)
                .setAutoCancel(true)
                .setContentIntent(openAppPendingIntent(ctx))
                .build()
        )
        val activity = bound ?: return
        if (!isAlive(activity)) return
        AlertDialog.Builder(activity)
            .setTitle(R.string.update_signature_mismatch_title)
            .setMessage(R.string.update_signature_mismatch)
            .setPositiveButton(R.string.update_signature_action_uninstall) { _, _ ->
                activity.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${activity.packageName}")
                    }
                )
            }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    /** 已下载且校验通过的整包；设置页用它显示「点此安装」。 */
    data class Ready(val versionCode: Int, val versionName: String, val sizeBytes: Long)

    /**
     * 磁盘上是否已有可用整包：版本号与已存任务一致、签名与已安装应用一致、高于当前版本。
     * 会读 APK，调用方应放到 IO 线程。
     */
    fun readyPackage(ctx: Context): Ready? {
        val code = loadVersionCode(ctx)
        if (code < 1) return null
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        val file = File(dir, APK_FILE)
        if (!file.exists() || file.length() < 1_000_000L) return null
        if (verifyApk(ctx, file, code) !is VerifyResult.Ok) return null
        return Ready(code, prefs(ctx).getString(KEY_VERSION, "").orEmpty(), file.length())
    }

    /** 设置页「点此安装」：复用已下好的包，不重新下载。 */
    fun installReady(activity: FragmentActivity): Boolean {
        if (readyPackage(activity) == null) {
            toast(activity, activity.getString(R.string.update_install_missing))
            return false
        }
        install(activity)
        return true
    }

    /** 删除已下载的包与分段（用户主动清理，或换版本重下前）。 */
    fun deleteReady(ctx: Context) {
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return
        File(dir, APK_FILE).delete()
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith("cantico-update.part") || file.name == PATCH_FILE) file.delete()
        }
        savePartSizes(ctx, emptyList())
    }

    private fun install(ctx: Context) {
        val file = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), APK_FILE)
        if (!file.exists()) {
            toast(ctx, ctx.getString(R.string.update_install_missing))
            return
        }
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        Log.d("AppUpdate", "install uri=$uri size=${file.length()}")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(intent)
            Log.d("AppUpdate", "install launched")
        } catch (e: Exception) {
            Log.e("AppUpdate", "install failed", e)
            toast(ctx, ctx.getString(R.string.update_download_failed))
        }
    }

    /** 已安装版本达到或超过清单版本时，删除下载目录里的 APK 与分段（最大可省 383 MB）。 */
    private fun cleanupIfInstalled(ctx: Context) {
        val target = loadVersionCode(ctx)
        if (target !in 1..BuildConfig.VERSION_CODE) return
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return
        var freed = 0L
        File(dir, APK_FILE).takeIf { it.exists() }?.let {
            freed += it.length()
            it.delete()
        }
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith("cantico-update.part") || file.name == PATCH_FILE) {
                freed += file.length()
                file.delete()
            }
        }
        if (freed > 0L) {
            savePartSizes(ctx, emptyList())
            prefs(ctx).edit().putBoolean(KEY_READY_INSTALL, false).apply()
            Log.d("AppUpdate", "cleaned $freed bytes for installed version $target")
        }
    }

    // ---------- 下载期间保活 ----------

    internal fun acquireWakeLock(ctx: Context) {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cantico:update-download").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (e: Exception) {
            Log.w("AppUpdate", "acquireWakeLock failed", e)
        }
    }

    internal fun releaseWakeLock() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    // ---------- 通知 ----------

    internal fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL,
                ctx.getString(R.string.update_notif_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = ctx.getString(R.string.update_notif_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun notifyProgress(ctx: Context, total: Long, done: Long, text: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(ctx.getString(R.string.update_notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppPendingIntent(ctx))
        if (total > 0) {
            // 以 MB 为单位，避免 APK 超过 2 GB 时 Long→Int 截断导致进度条错乱。
            val unit = 1024L * 1024L
            builder.setProgress((total / unit).toInt().coerceAtLeast(1), (done / unit).toInt(), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        nm.notify(NOTIF_ID, builder.build())
    }

    private fun notifyFailed(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(ctx.getString(R.string.update_notification_title))
            .setContentText(ctx.getString(R.string.update_notif_failed))
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent(ctx))
        nm.notify(NOTIF_ID, builder.build())
    }

    private fun openAppPendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            ctx, 0, intent,
            PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun requestNotificationPermission(activity: FragmentActivity) {
        if (Build.VERSION.SDK_INT < 33) return
        val granted = activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            activity.requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF
            )
        }
    }

    // ---------- 清单 ----------

    private suspend fun load(): Release? = withContext(Dispatchers.IO) {
        try {
            fetch()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun fetch(): Release? {
        val joiner = if (MANIFEST_URL.contains("?")) "&" else "?"
        val conn = (URL(MANIFEST_URL + joiner + "t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json,text/plain,*/*")
            setRequestProperty("User-Agent", "ChoirSongbook/${BuildConfig.VERSION_CODE}")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            if (conn.url.protocol != "https") return null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buf = CharArray(4096)
                val out = StringBuilder()
                while (out.length < 65536) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    out.append(buf, 0, n)
                }
                out.toString()
            }
            if (text.trimStart().startsWith("<")) return null
            val json = JSONObject(text)
            val code = json.optInt("versionCode", -1)
            if (code < 0) return null
            val parts = ArrayList<String>()
            val array = json.optJSONArray("apkParts")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val part = array.optString(i).trim()
                    if (part.isNotEmpty()) parts.add(part)
                }
            }
            if (parts.isEmpty()) {
                val apkUrl = json.optString("apkUrl", "").trim()
                if (apkUrl.isNotEmpty()) parts.add(apkUrl)
            }
            if (parts.any { !isHttps(it) }) return null
            val sha = json.optString("apkSha256", "").trim().lowercase()
            val validSha = if (sha.matches(Regex("^[0-9a-f]{64}$"))) sha else ""
            if (sha.isNotEmpty() && validSha.isEmpty()) {
                Log.w("AppUpdate", "ignore malformed apkSha256: $sha")
            }
            val patchObj = json.optJSONObject("patch")
            var patch: Patch? = null
            if (patchObj != null) {
                val from = patchObj.optInt("from", 0)
                val url = patchObj.optString("url", "").trim()
                val psha = patchObj.optString("sha256", "").trim().lowercase()
                val fsha = patchObj.optString("fromSha256", "").trim().lowercase()
                val psize = patchObj.optLong("size", 0L)
                if (from > 0 && url.isNotEmpty() && isHttps(url) && psize > 0 &&
                    psha.matches(Regex("^[0-9a-f]{64}$")) &&
                    (fsha.isEmpty() || fsha.matches(Regex("^[0-9a-f]{64}$")))
                ) {
                    patch = Patch(from, url, psize, psha, fsha)
                } else {
                    Log.w("AppUpdate", "ignore invalid patch field")
                }
            }
            return Release(
                versionCode = code,
                versionName = json.optString("versionName", code.toString()),
                notes = json.optString("notes", ""),
                parts = parts,
                force = json.optBoolean("force", false),
                totalSize = json.optLong("apkSize", 0L),
                sha256 = validSha,
                patch = patch
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun isConfigured(): Boolean = MANIFEST_URL.startsWith("https://")

    private fun isHttps(raw: String): Boolean {
        val uri = Uri.parse(raw)
        return uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null
    }

    private fun isOnline(activity: FragmentActivity): Boolean {
        val cm = activity.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun canInstall(activity: FragmentActivity): Boolean {
        if (Build.VERSION.SDK_INT < 26) return true
        return activity.packageManager.canRequestPackageInstalls()
    }

    private fun isAlive(activity: FragmentActivity) = !activity.isFinishing && !activity.isDestroyed

    private fun partName(index: Int) = "cantico-update.part${index + 1}"

    private fun mb(bytes: Long): String = String.format("%.1f", bytes / 1048576.0)

    private fun saveJob(
        activity: FragmentActivity,
        parts: List<String>,
        versionName: String,
        versionCode: Int,
        sha256: String,
        index: Int,
        totalSize: Long
    ) {
        prefs(activity).edit()
            .putString(KEY_PARTS, parts.joinToString("\n"))
            .putString(KEY_PART_SIZES, "")
            .putLong(KEY_TOTAL_SIZE, totalSize)
            .putString(KEY_VERSION, versionName)
            .putInt(KEY_VERSION_CODE, versionCode)
            .putString(KEY_SHA256, sha256)
            .putInt(KEY_PART_INDEX, index)
            .putBoolean(KEY_WAIT_INSTALL, false)
            .apply()
    }

    private fun savePatch(ctx: Context, patch: Patch?) {
        val e = prefs(ctx).edit()
        if (patch == null) {
            e.remove(KEY_PATCH_FROM).remove(KEY_PATCH_URL).remove(KEY_PATCH_SIZE)
                .remove(KEY_PATCH_SHA).remove(KEY_PATCH_FROM_SHA)
        } else {
            e.putInt(KEY_PATCH_FROM, patch.from)
                .putString(KEY_PATCH_URL, patch.url)
                .putLong(KEY_PATCH_SIZE, patch.size)
                .putString(KEY_PATCH_SHA, patch.sha256)
                .putString(KEY_PATCH_FROM_SHA, patch.fromSha256)
        }
        e.apply()
    }

    private fun loadPatch(ctx: Context): Patch? {
        val from = prefs(ctx).getInt(KEY_PATCH_FROM, 0)
        val url = prefs(ctx).getString(KEY_PATCH_URL, "").orEmpty()
        if (from <= 0 || url.isEmpty()) return null
        return Patch(
            from, url, prefs(ctx).getLong(KEY_PATCH_SIZE, 0L),
            prefs(ctx).getString(KEY_PATCH_SHA, "").orEmpty(),
            prefs(ctx).getString(KEY_PATCH_FROM_SHA, "").orEmpty()
        )
    }

    private fun loadVersionCode(ctx: Context): Int = prefs(ctx).getInt(KEY_VERSION_CODE, 0)

    private fun loadSha256(ctx: Context): String = prefs(ctx).getString(KEY_SHA256, "").orEmpty()

    private fun loadTotalSize(ctx: Context): Long =
        prefs(ctx).getLong(KEY_TOTAL_SIZE, 0L)

    private fun loadParts(ctx: Context): List<String> =
        prefs(ctx).getString(KEY_PARTS, "").orEmpty()
            .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    private fun savePartSizes(ctx: Context, sizes: List<Long>) {
        prefs(ctx).edit()
            .putString(KEY_PART_SIZES, sizes.joinToString("\n"))
            .apply()
    }

    private fun loadPartSizes(ctx: Context): List<Long> =
        prefs(ctx).getString(KEY_PART_SIZES, "").orEmpty()
            .lineSequence().map { it.trim().toLongOrNull() ?: -1L }.toList()

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun toast(ctx: Context, text: String) {
        Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
    }

    private fun toastLong(ctx: Context, text: String) {
        Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
    }

    private data class Patch(
        val from: Int,
        val url: String,
        val size: Long,
        val sha256: String,
        val fromSha256: String = ""
    )

    private data class Release(
        val versionCode: Int,
        val versionName: String,
        val notes: String,
        val parts: List<String>,
        val force: Boolean,
        val totalSize: Long,
        val sha256: String = "",
        val patch: Patch? = null
    )
}
