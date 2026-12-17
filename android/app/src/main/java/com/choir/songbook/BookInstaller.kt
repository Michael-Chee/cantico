package com.choir.songbook

import android.content.Context
import android.os.StatFs
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 歌本资源包下载与安装：HTTPS 下载 → 大小/SHA-256 校验 → 解压到 filesDir/books。 */
object BookInstaller {
    private const val TAG = "BookInstaller"
    private const val TIMEOUT = 30_000
    private const val MAX_ATTEMPTS = 3

    data class Entry(
        val id: String,
        val name: String,
        val version: Int,
        val bytes: Long,
        val sha256: String,
        val url: String
    )

    fun install(
        context: Context,
        entry: Entry,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Boolean {
        if (!entry.url.startsWith("https://")) return false
        val root = BookStore.root(context)
        val zip = File(root, "${entry.id}.zip")
        val tmp = File(root, "${entry.id}.zip.tmp")
        zip.delete()
        tmp.delete()

        if (entry.bytes > 0) {
            val available = StatFs(context.filesDir.path).availableBytes
            if (available < entry.bytes * 2) {
                Log.e(TAG, "not enough space for ${entry.id}: $available < ${entry.bytes * 2}")
                return false
            }
        }

        for (attempt in 1..MAX_ATTEMPTS) {
            if (downloadTo(entry, tmp, onProgress)) {
                if (!entry.sha256.isBlank() &&
                    !sha256(tmp).equals(entry.sha256, ignoreCase = true)
                ) {
                    Log.e(TAG, "sha256 mismatch for ${entry.id}")
                    tmp.delete()
                    return false
                }
                if (!tmp.renameTo(zip)) {
                    tmp.delete()
                    return false
                }
                return BookStore.install(context, entry.id, zip)
            }
            tmp.delete()
            if (attempt < MAX_ATTEMPTS) {
                Thread.sleep(attempt * 2000L)
            }
        }
        return false
    }

    private fun downloadTo(entry: Entry, target: File, onProgress: (Long, Long) -> Unit): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(entry.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT
                readTimeout = TIMEOUT
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "ChoirSongbook/${BuildConfig.VERSION_CODE}")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return false
            if (conn.url.protocol != "https") return false
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        onProgress(done, if (total > 0) total else entry.bytes)
                    }
                }
            }
            if (entry.bytes > 0 && target.length() != entry.bytes) {
                Log.e(TAG, "size mismatch for ${entry.id}: ${target.length()} != ${entry.bytes}")
                return false
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "download ${entry.id} failed", e)
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
