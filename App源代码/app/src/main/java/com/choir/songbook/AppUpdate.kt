package com.choir.songbook

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

/**
 * 冷启动自动检查一次，设置页可手动再查。
 * 仓库必须公开，手机才能读到 update.json。安装包放在 GitHub 发行版。
 * 歌页仍在本地；只有这一处会联网。
 *
 * 下载在应用内完成（不依赖系统下载管理器）：通知栏常驻进度条，
 * 单段最多重试 3 次，下完校验 APK 结构后自动拉起系统安装器。
 */
object AppUpdate {

    // 更新源由本团自己的仓库托管（发布权在团里，不依赖外部仓库的写权限）。
    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/Michael-Chee/cantico/main/update.json"

    private const val PREF = "app_update"
    private const val KEY_PARTS = "parts"
    private const val KEY_PART_INDEX = "part_index"
    private const val KEY_VERSION = "version_name"
    private const val KEY_WAIT_INSTALL = "wait_install"
    private const val APK_FILE = "cantico-update.apk"

    private const val NOTIF_ID = 1001
    private const val CHANNEL = "cantico_update"
    private const val REQ_NOTIF = 1002

    private var launchChecked = false
    private var offering = false
    private var bound: FragmentActivity? = null
    private val ui = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var downloading = false

    fun bind(activity: FragmentActivity) {
        bound = activity
    }

    fun unbind(activity: FragmentActivity) {
        if (bound === activity) bound = null
    }

    /** 每次进程冷启动检查一次。没有网或地址还没配置时安静跳过。 */
    fun checkOnLaunch(activity: FragmentActivity) {
        if (launchChecked || !isConfigured() || !isOnline(activity)) return
        launchChecked = true
        activity.lifecycleScope.launch {
            val remote = load() ?: return@launch
            if (!isAlive(activity)) return@launch
            if (remote.versionCode > BuildConfig.VERSION_CODE) showOffer(activity, remote)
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

    /** 从「允许安装未知应用」返回后继续下载。 */
    fun onHostResume(activity: FragmentActivity) {
        val prefs = prefs(activity)
        if (!prefs.getBoolean(KEY_WAIT_INSTALL, false) || !canInstall(activity)) return
        prefs.edit().putBoolean(KEY_WAIT_INSTALL, false).apply()
        startDownload(activity, 0, fresh = true)
    }

    private fun showOffer(activity: FragmentActivity, remote: Release) {
        if (offering || !isAlive(activity)) return
        offering = true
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
        saveJob(activity, remote.parts, remote.versionName, 0)
        requestNotificationPermission(activity)
        if (!canInstall(activity)) {
            prefs(activity).edit().putBoolean(KEY_WAIT_INSTALL, true).apply()
            toast(activity, activity.getString(R.string.update_need_permission))
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${activity.packageName}")
            })
            return
        }
        startDownload(activity, 0, fresh = true)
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
                if (file.name.startsWith("cantico-update.part")) file.delete()
            }
        }
        downloading = true
        ensureChannel(ctx)
        scope.launch {
            val ok = downloadAll(ctx, parts, dir)
            downloading = false
            ui.post {
                if (ok) {
                    install(ctx)
                } else {
                    notifyFailed(ctx)
                    toast(ctx, ctx.getString(R.string.update_download_failed))
                }
            }
        }
    }

    private fun downloadAll(ctx: Context, parts: List<String>, dir: File): Boolean {
        for (i in parts.indices) {
            val target = if (parts.size == 1) File(dir, APK_FILE) else File(dir, partName(i))
            var ok = false
            repeat(3) { attempt ->
                if (ok) return@repeat
                ok = downloadOne(ctx, parts[i], target, i, parts.size)
                if (!ok) {
                    Log.d("AppUpdate", "part $i attempt ${attempt + 1} failed, retry")
                    Thread.sleep(2000)
                }
            }
            if (!ok) return false
        }
        if (parts.size > 1 && !mergeParts(ctx, parts.size)) return false
        return isValidApk(File(dir, APK_FILE))
    }

    /** 下载单个分段；写 .tmp 完成后再改名，避免留下半截文件。 */
    private fun downloadOne(
        ctx: Context,
        url: String,
        target: File,
        index: Int,
        totalParts: Int
    ): Boolean {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.delete()
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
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
            val total = conn.contentLengthLong
            var done = 0L
            var lastTick = 0L
            var lastBytesAt = System.currentTimeMillis()

            conn.inputStream.use { input ->
                java.io.FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (n > 0) lastBytesAt = now
                        if (now - lastBytesAt > 20000) throw IOException("stalled 20s")
                        if (now - lastTick > 500 || (total > 0 && done >= total)) {
                            lastTick = now
                            postProgress(ctx, index, totalParts, done, total)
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

    private fun postProgress(ctx: Context, index: Int, totalParts: Int, done: Long, total: Long) {
        val text = when {
            totalParts > 1 -> {
                val pct = if (total > 0) (done * 100 / total).toInt() else -1
                "第 ${index + 1}/$totalParts 部分" + if (pct >= 0) " $pct%" else ""
            }
            total > 0 -> "下载中 ${(done * 100 / total).toInt()}% · ${mb(done)} / ${mb(total)} MB"
            else -> "下载中 ${mb(done)} MB"
        }
        notifyProgress(ctx, total, done, text)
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

    // ---------- 通知 ----------

    private fun ensureChannel(ctx: Context) {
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
        if (total > 0) builder.setProgress(total.toInt(), done.toInt(), false)
        else builder.setProgress(0, 0, true)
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
            return Release(
                versionCode = code,
                versionName = json.optString("versionName", code.toString()),
                notes = json.optString("notes", ""),
                parts = parts,
                force = json.optBoolean("force", false)
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun isConfigured(): Boolean =
        MANIFEST_URL.startsWith("https://raw.githubusercontent.com/")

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

    private fun saveJob(activity: FragmentActivity, parts: List<String>, versionName: String, index: Int) {
        prefs(activity).edit()
            .putString(KEY_PARTS, parts.joinToString("\n"))
            .putString(KEY_VERSION, versionName)
            .putInt(KEY_PART_INDEX, index)
            .putBoolean(KEY_WAIT_INSTALL, false)
            .apply()
    }

    private fun loadParts(ctx: Context): List<String> =
        prefs(ctx).getString(KEY_PARTS, "").orEmpty()
            .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun toast(ctx: Context, text: String) {
        Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
    }

    private data class Release(
        val versionCode: Int,
        val versionName: String,
        val notes: String,
        val parts: List<String>,
        val force: Boolean
    )
}
