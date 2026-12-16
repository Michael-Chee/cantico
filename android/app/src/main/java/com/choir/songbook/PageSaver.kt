package com.choir.songbook

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 保存原始整张谱图，缩放、工具栏及个人笔记都不参与输出。 */
class PageSaver(private val host: AppCompatActivity) {
    private var busy = false
    private var pending: Bitmap? = null
    private val create = host.registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val bitmap = pending ?: currentBitmap?.invoke()
        pending = null
        if (uri != null && bitmap != null) save(bitmap, "", uri)
        else if (uri != null) host.message("歌页无法读取")
    }
    // 在旧设备的文件选择器中进程被回收时，阅读器会恢复到原来的位置。
    var currentBitmap: (() -> Bitmap?)? = null

    fun request(song: Song, book: Book, page: Int) {
        if (busy) return
        val image = PageFragment.pageBitmap(host, book.pdfKey, page)
        if (image == null) { host.message("歌页无法读取"); return }
        val name = "${song.title.asFileStem()}-${book.id}-$page.png"
        if (Build.VERSION.SDK_INT >= 29) save(image, name, null)
        else {
            pending = image
            create.launch(name)
        }
    }

    private fun save(bitmap: Bitmap, name: String, target: Uri?) {
        val context = host.applicationContext
        busy = true
        host.lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        if (target != null) write(context, target, bitmap)
                        else if (Build.VERSION.SDK_INT >= 29) album(context, name, bitmap)
                        else error("需要选择文件")
                    }
                }
                when {
                    result.isFailure -> context.message("歌页保存失败，请检查可用空间或保存位置")
                    target != null -> context.message("已保存歌页原图")
                    else -> context.message("已保存原谱到相册「同声」")
                }
            } finally { busy = false }
        }
    }

    private fun write(context: Context, uri: Uri, bitmap: Bitmap) {
        requireNotNull(context.contentResolver.openOutputStream(uri, "w")).use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @RequiresApi(29)
    private fun album(context: Context, name: String, bitmap: Bitmap) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/同声")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            write(context, uri, bitmap)
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) > 0)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}
