package com.choir.songbook

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 冷启动自动检查一次，设置页可手动再查。
 * 仓库必须公开，手机才能读到 update.json。安装包放在 GitHub 发行版。
 * 歌页仍在本地；只有这一处会联网。
 */
object AppUpdate {

    // 更新源由本团自己的仓库托管（发布权在团里，不依赖外部仓库的写权限）。
    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/Michael-Chee/cantico/main/update.json"

    private const val PREF = "app_update"
    private const val KEY_ID = "download_id"
    private const val KEY_PARTS = "parts"
    private const val KEY_PART_INDEX = "part_index"
    private const val KEY_VERSION = "version_name"
    private const val KEY_WAIT_INSTALL = "wait_install"
    private const val APK_FILE = "cantico-update.apk"

    private var launchChecked = false
    private var offering = false
    private var receiver: BroadcastReceiver? = null
    private var bound: FragmentActivity? = null
    private val ui = Handler(Looper.getMainLooper())
    private var polling = false
    private var lastLen = -1L
    private var stallTicks = 0

    fun bind(activity: FragmentActivity) {
        if (bound === activity && receiver != null) return
        bound?.let { unbind(it) }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                pollDownload(activity)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            // DownloadManager 的完成广播由系统下载器（另一个进程）发出，
            // 必须用 RECEIVER_EXPORTED 才能收到；用 NOT_EXPORTED 会静默失效，下载完不弹安装。
            activity.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
        } else {
            activity.registerReceiver(r, filter)
        }
        receiver = r
        bound = activity
    }

    fun unbind(activity: FragmentActivity) {
        val r = receiver ?: return
        if (bound !== activity) return
        try {
            activity.unregisterReceiver(r)
        } catch (_: Exception) {
        }
        receiver = null
        bound = null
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

    /** 从「允许安装未知应用」返回后继续下载，并接上已经下完的分段。 */
    fun onHostResume(activity: FragmentActivity) {
        pollDownload(activity)
        val prefs = prefs(activity)
        if (!prefs.getBoolean(KEY_WAIT_INSTALL, false) || !canInstall(activity)) return
        prefs.edit().putBoolean(KEY_WAIT_INSTALL, false).apply()
        startDownload(activity, prefs.getInt(KEY_PART_INDEX, 0), fresh = true)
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

    private fun startDownload(activity: FragmentActivity, index: Int, fresh: Boolean) {
        val parts = loadParts(activity)
        if (index !in parts.indices || !isHttps(parts[index])) return
        if (downloadBusy(activity)) {
            toast(activity, activity.getString(R.string.update_already_downloading))
            return
        }
        val dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (dir == null) {
            toast(activity, activity.getString(R.string.update_download_failed))
            return
        }
        dir.mkdirs()
        if (fresh) {
            File(dir, APK_FILE).delete()
            dir.listFiles()?.forEach { file ->
                if (file.name.startsWith("cantico-update.part")) file.delete()
            }
        }
        val fileName = if (parts.size == 1) APK_FILE else partName(index)
        File(dir, fileName).delete()
        val versionName = prefs(activity).getString(KEY_VERSION, "").orEmpty()
        val description = if (parts.size == 1) versionName else "${index + 1}/${parts.size} $versionName"
        try {
            val request = DownloadManager.Request(Uri.parse(parts[index]))
                .setTitle(activity.getString(R.string.update_notification_title))
                .setDescription(description)
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_DOWNLOADS, fileName)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
            val id = activity.getSystemService(DownloadManager::class.java).enqueue(request)
            prefs(activity).edit().putLong(KEY_ID, id).putInt(KEY_PART_INDEX, index).apply()
            if (index == 0) toast(activity, activity.getString(R.string.update_downloading))
            Log.d("AppUpdate", "enqueued id=$id index=$index")
            startPolling(activity)
        } catch (_: Exception) {
            toast(activity, activity.getString(R.string.update_download_failed))
        }
    }

    /**
     * 下载期间每 1.5 秒查一次进度。不依赖系统广播是否送达，
     * 所以下载完一定会走到 install()，不会出现「下完了但没弹安装」。
     */
    private fun startPolling(activity: FragmentActivity) {
        if (polling) return
        polling = true
        val tick = object : Runnable {
            override fun run() {
                val state = pollDownload(activity)
                Log.d("AppUpdate", "tick state=$state")
                val pending = prefs(activity).getLong(KEY_ID, -1L) >= 0L
                if (pending && isAlive(activity)) {
                    ui.postDelayed(this, 1500)
                } else {
                    polling = false
                    Log.d("AppUpdate", "poll end pending=$pending alive=${isAlive(activity)}")
                }
            }
        }
        ui.postDelayed(tick, 1500)
    }

    private fun pollDownload(activity: FragmentActivity): Int {
        val id = synchronized(this) {
            val current = prefs(activity).getLong(KEY_ID, -1L)
            if (current < 0L) return -2
            current
        }
        val dm = activity.getSystemService(DownloadManager::class.java) ?: return -3
        val cursor = dm.query(DownloadManager.Query().setFilterById(id)) ?: return -4
        val status = cursor.use {
            if (!it.moveToFirst()) -1
            else it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
        }
        val finished = status < 0 ||
            status == DownloadManager.STATUS_SUCCESSFUL ||
            status == DownloadManager.STATUS_FAILED
        if (finished) {
            synchronized(this) {
                if (prefs(activity).getLong(KEY_ID, -1L) != id) return status
                prefs(activity).edit().remove(KEY_ID).apply()
            }
        }
        when (status) {
            DownloadManager.STATUS_SUCCESSFUL -> onPartFinished(activity)
            DownloadManager.STATUS_FAILED -> toast(activity, activity.getString(R.string.update_download_failed))
        }
        return status
    }

    private fun onPartFinished(activity: FragmentActivity) {
        val parts = loadParts(activity)
        val index = prefs(activity).getInt(KEY_PART_INDEX, 0)
        val next = index + 1
        if (parts.size > 1 && next < parts.size) {
            prefs(activity).edit().putInt(KEY_PART_INDEX, next).apply()
            startDownload(activity, next, fresh = false)
            return
        }
        if (parts.size <= 1) {
            install(activity)
            return
        }
        Thread {
            val ok = mergeParts(activity, parts.size)
            activity.runOnUiThread {
                if (!isAlive(activity)) return@runOnUiThread
                if (ok) install(activity) else toast(activity, activity.getString(R.string.update_download_failed))
            }
        }.start()
    }

    private fun mergeParts(activity: FragmentActivity, count: Int): Boolean {
        val dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return false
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

    private fun downloadBusy(activity: FragmentActivity): Boolean {
        val id = prefs(activity).getLong(KEY_ID, -1L)
        if (id < 0L) return false
        val dm = activity.getSystemService(DownloadManager::class.java) ?: return false
        val cursor = dm.query(DownloadManager.Query().setFilterById(id)) ?: return false
        return cursor.use {
            if (!it.moveToFirst()) return false
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            status == DownloadManager.STATUS_PENDING ||
                status == DownloadManager.STATUS_RUNNING ||
                status == DownloadManager.STATUS_PAUSED
        }
    }

    private fun install(activity: FragmentActivity) {
        if (!isAlive(activity)) return
        val file = File(activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), APK_FILE)
        if (!file.exists()) {
            toast(activity, activity.getString(R.string.update_install_missing))
            return
        }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
        Log.d("AppUpdate", "install uri=$uri size=${file.length()}")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            activity.startActivity(intent)
            Log.d("AppUpdate", "install launched")
        } catch (e: Exception) {
            Log.e("AppUpdate", "install failed", e)
            toast(activity, activity.getString(R.string.update_download_failed))
        }
    }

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

    private fun saveJob(activity: FragmentActivity, parts: List<String>, versionName: String, index: Int) {
        prefs(activity).edit()
            .putString(KEY_PARTS, parts.joinToString("\n"))
            .putString(KEY_VERSION, versionName)
            .putInt(KEY_PART_INDEX, index)
            .putBoolean(KEY_WAIT_INSTALL, false)
            .apply()
    }

    private fun loadParts(activity: FragmentActivity): List<String> =
        prefs(activity).getString(KEY_PARTS, "").orEmpty().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    private fun prefs(activity: FragmentActivity) =
        activity.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun toast(activity: FragmentActivity, text: String) {
        if (!isAlive(activity)) return
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    }

    private data class Release(
        val versionCode: Int,
        val versionName: String,
        val notes: String,
        val parts: List<String>,
        val force: Boolean
    )
}
