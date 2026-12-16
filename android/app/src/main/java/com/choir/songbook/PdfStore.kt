package com.choir.songbook

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * 导入的 PDF 存放在应用私有目录，不进 APK。
 * 每本歌本一个文件：files/pdfs/<bookId>.pdf
 */
object PdfStore {

    private fun dir(context: Context): File =
        File(context.filesDir, "pdfs").apply { if (!exists()) mkdirs() }

    fun fileFor(context: Context, bookId: String): File = File(dir(context), "$bookId.pdf")

    fun has(context: Context, bookId: String): Boolean =
        fileFor(context, bookId).let { it.exists() && it.length() > 0L }

    fun sizeMb(context: Context, bookId: String): String =
        "%.1f MB".format(fileFor(context, bookId).length() / 1024f / 1024f)

    /** 从系统文件选择器选中的 Uri 复制到私有目录，返回字节数。 */
    fun import(context: Context, bookId: String, uri: Uri): Long {
        val dest = fileFor(context, bookId)
        val tmp = File(dir(context), "$bookId.pdf.tmp")
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "无法读取所选文件" }
            FileOutputStream(tmp).use { out -> input.copyTo(out, 64 * 1024) }
        }
        if (dest.exists()) dest.delete()
        require(tmp.renameTo(dest)) { "保存失败" }
        return dest.length()
    }

    fun remove(context: Context, bookId: String) {
        fileFor(context, bookId).delete()
    }
}
