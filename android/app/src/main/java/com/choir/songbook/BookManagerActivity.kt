package com.choir.songbook

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 歌本管理：按本安装/卸载歌页资源包，主 APK 不再内置歌页。 */
class BookManagerActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private var entries: Map<String, BookInstaller.Entry> = emptyMap()

    /** 正在下载的歌本 id → 百分比；用于行内进度条，不弹窗、不挡操作。 */
    private val installing = mutableSetOf<String>()
    private val percentByBook = mutableMapOf<String, Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_book_manager)
        list = findViewById(R.id.book_list)
        status = findViewById(R.id.manager_status)
        findViewById<View>(R.id.back).setOnClickListener { Motion.pop(this) }
        loadIndex()
    }

    private fun loadIndex() {
        status.text = getString(R.string.book_manager_loading)
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { BooksIndex.load(this@BookManagerActivity) }
            entries = loaded?.associateBy { it.id }.orEmpty()
            status.text = when {
                loaded == null -> getString(R.string.book_manager_index_failed)
                loaded.isEmpty() -> getString(R.string.book_manager_index_empty)
                else -> getString(R.string.book_manager_index_ready, loaded.size)
            }
            render()
        }
    }

    private fun render() {
        list.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (book in SongRepository.books) {
            val row = inflater.inflate(R.layout.item_book_manager, list, false)
            val name = row.findViewById<TextView>(R.id.book_name)
            val info = row.findViewById<TextView>(R.id.book_status)
            val action = row.findViewById<TextView>(R.id.book_action)
            name.text = bookLabelWithParish(this, book)
            val builtIn = BookStore.isBuiltIn(this, book.id)
            val installed = BookStore.installed(this, book.id)
            val entry = entries[book.id]
            val busy = installing.contains(book.id)
            row.tag = book.id
            row.findViewById<ProgressBar>(R.id.book_progress).apply {
                visibility = if (busy) View.VISIBLE else View.GONE
                progress = percentByBook[book.id] ?: 0
            }
            when {
                busy -> {
                    info.text = getString(
                        R.string.book_manager_downloading,
                        percentByBook[book.id] ?: 0,
                        formatMb(entry?.bytes ?: 0)
                    )
                    action.text = getString(R.string.book_manager_installing)
                    action.isEnabled = false
                    action.alpha = 0.5f
                    action.setOnClickListener(null)
                }
                builtIn -> {
                    info.text = getString(R.string.book_manager_built_in)
                    action.text = getString(R.string.book_manager_built_in_tag)
                    action.isEnabled = false
                    action.alpha = 0.5f
                    action.setOnClickListener(null)
                }
                installed != null -> {
                    info.text = getString(
                        R.string.book_manager_installed,
                        installed.version,
                        formatMb(BookStore.sizeBytes(this, book.id))
                    )
                    action.text = getString(R.string.book_manager_uninstall)
                    action.setOnClickListener { confirmUninstall(book) }
                }
                entry != null -> {
                    info.text = getString(R.string.book_manager_not_installed, formatMb(entry.bytes))
                    action.text = getString(R.string.book_manager_install)
                    action.setOnClickListener { confirmInstall(book, entry) }
                }
                else -> {
                    info.text = getString(R.string.book_manager_no_entry)
                    action.text = getString(R.string.book_manager_install)
                    action.isEnabled = false
                    action.alpha = 0.4f
                }
            }
            list.addView(row)
        }
    }

    private fun confirmInstall(book: Book, entry: BookInstaller.Entry) {
        AlertDialog.Builder(this)
            .setTitle(book.title)
            .setMessage(getString(R.string.book_manager_install_confirm, formatMb(entry.bytes)))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.book_manager_install) { _, _ -> install(book, entry) }
            .show()
    }

    private fun install(book: Book, entry: BookInstaller.Entry) {
        if (!installing.add(book.id)) return
        percentByBook[book.id] = 0
        render()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                BookInstaller.install(this@BookManagerActivity, entry) { done, total ->
                    val value = percent(done, total)
                    runOnUiThread { updateProgress(book.id, value, total) }
                }
            }
            installing.remove(book.id)
            percentByBook.remove(book.id)
            message(
                if (ok) getString(R.string.book_manager_install_ok)
                else getString(R.string.book_manager_install_failed)
            )
            render()
        }
    }

    /** 只刷新这一行的进度条和状态文字，列表其余部分保持不动。 */
    private fun updateProgress(id: String, value: Int, total: Long) {
        percentByBook[id] = value
        val row = (0 until list.childCount)
            .map { list.getChildAt(it) }
            .firstOrNull { it.tag == id } ?: return
        row.findViewById<ProgressBar>(R.id.book_progress).progress = value
        row.findViewById<TextView>(R.id.book_status).text =
            getString(R.string.book_manager_downloading, value, formatMb(total))
    }

    private fun confirmUninstall(book: Book) {
        AlertDialog.Builder(this)
            .setTitle(book.title)
            .setMessage(R.string.book_manager_uninstall_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.book_manager_uninstall) { _, _ ->
                BookStore.uninstall(this, book.id)
                render()
            }
            .show()
    }

    private fun percent(done: Long, total: Long): Int =
        if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0

    private fun formatMb(bytes: Long): String =
        String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0)
}
