package com.choir.songbook

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/** 已安装歌本包的元信息。 */
data class InstalledBook(
    val id: String,
    val version: Int,
    val bytes: Long,
    val installedAt: Long
)

/**
 * 歌本资源包存储：filesDir/books/<bookId>/，内含 scores/<bookId>/ 下的 WebP 页图与 manifest.json。
 * 主 APK 不再依赖 assets；assets 只作为旧版回退。
 */
object BookStore {
    private const val TAG = "BookStore"
    private const val ROOT = "books"
    private const val MANIFEST = "manifest.json"

    fun root(context: Context): File = File(context.filesDir, ROOT).apply { mkdirs() }

    fun dir(context: Context, bookId: String): File = File(root(context), bookId)

    fun pageFile(context: Context, bookId: String, page: Int): File =
        File(dir(context, bookId), String.format(java.util.Locale.ROOT, "%s_%04d.webp", bookId, page))

    fun isInstalled(context: Context, bookId: String): Boolean =
        File(dir(context, bookId), MANIFEST).isFile

    /** 内置歌本：assets/scores/<id>/ 里有 webp，随 APK 安装，不允许卸载。 */
    fun isBuiltIn(context: Context, bookId: String): Boolean {
        return try {
            context.assets.list("scores/$bookId")?.any { it.endsWith(".webp") } == true
        } catch (e: Exception) {
            false
        }
    }

    fun installed(context: Context, bookId: String): InstalledBook? {
        val manifest = File(dir(context, bookId), MANIFEST)
        if (!manifest.isFile) return null
        return try {
            val json = JSONObject(manifest.readText(Charsets.UTF_8))
            InstalledBook(
                id = json.optString("id", bookId),
                version = json.optInt("version", 0),
                bytes = json.optLong("bytes", 0L),
                installedAt = json.optLong("installedAt", 0L)
            )
        } catch (e: Exception) {
            Log.e(TAG, "read manifest failed: $bookId", e)
            null
        }
    }

    fun sizeBytes(context: Context, bookId: String): Long {
        val dir = dir(context, bookId)
        if (!dir.isDirectory) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** 把已校验的 zip 解压到 books/<id>.tmp，校验 manifest 后原子替换 books/<id>。 */
    fun install(context: Context, bookId: String, zip: File): Boolean {
        val target = dir(context, bookId)
        val temp = File(root(context), "$bookId.tmp")
        temp.deleteRecursively()
        temp.mkdirs()
        return try {
            unzip(zip, temp)
            val manifest = File(temp, MANIFEST)
            if (!manifest.isFile) throw IllegalStateException("manifest missing")
            val json = JSONObject(manifest.readText(Charsets.UTF_8))
            if (json.optString("id") != bookId) throw IllegalStateException("book id mismatch")
            json.put("installedAt", System.currentTimeMillis())
            manifest.writeText(json.toString(), Charsets.UTF_8)
            target.deleteRecursively()
            if (!temp.renameTo(target)) throw IllegalStateException("rename failed")
            zip.delete()
            true
        } catch (e: Exception) {
            Log.e(TAG, "install $bookId failed", e)
            temp.deleteRecursively()
            false
        }
    }

    fun uninstall(context: Context, bookId: String): Boolean {
        val ok = dir(context, bookId).deleteRecursively()
        File(root(context), "$bookId.tmp").deleteRecursively()
        File(root(context), "$bookId.zip").delete()
        return ok
    }

    private fun unzip(zip: File, dest: File) {
        val destPath = dest.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                val name = entry.name
                if (name.startsWith("/") || name.contains("..")) {
                    throw IllegalStateException("bad entry: $name")
                }
                val out = File(dest, name)
                if (!out.canonicalPath.startsWith(destPath)) {
                    throw IllegalStateException("bad entry: $name")
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
                input.closeEntry()
            }
        }
    }
}
