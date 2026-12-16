package com.choir.songbook

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 歌本索引：从仓库根 books-index.json 读取每本的版本、大小、SHA-256 与下载地址。 */
object BooksIndex {
    const val MANIFEST_URL =
        "https://gitee.com/michael-chee-battista/choir-songbook/raw/master/books-index.json"
    private const val TAG = "BooksIndex"

    fun load(context: Context): List<BookInstaller.Entry>? {
        return try {
            val joiner = if (MANIFEST_URL.contains("?")) "&" else "?"
            val conn = (URL(MANIFEST_URL + joiner + "t=" + System.currentTimeMillis())
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json,text/plain,*/*")
                setRequestProperty("User-Agent", "ChoirSongbook/${BuildConfig.VERSION_CODE}")
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
                if (conn.url.protocol != "https") return null
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(text)
                val array = json.optJSONArray("books") ?: return emptyList()
                val out = ArrayList<BookInstaller.Entry>()
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val url = o.optString("url").trim()
                    if (id.isEmpty() || url.isEmpty()) continue
                    out.add(
                        BookInstaller.Entry(
                            id = id,
                            name = o.optString("name", id),
                            version = o.optInt("version", 1),
                            bytes = o.optLong("bytes", 0L),
                            sha256 = o.optString("sha256", "").trim(),
                            url = url
                        )
                    )
                }
                out
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.e(TAG, "load index failed", e)
            null
        }
    }
}
