package com.choir.songbook

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    private val progressHandler = Handler(Looper.getMainLooper())
    private var pageActive = false
    private var notificationRequested = false
    private val progressPoller = object : Runnable {
        override fun run() {
            if (!pageActive) return
            refreshProgressRows()
            progressHandler.postDelayed(this, 500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_book_manager)
        list = findViewById(R.id.book_list)
        status = findViewById(R.id.manager_status)
        findViewById<View>(R.id.back).setOnClickListener { Motion.pop(this) }
        loadIndex()
    }

    override fun onResume() {
        super.onResume()
        pageActive = true
        render()
        progressHandler.removeCallbacks(progressPoller)
        progressHandler.post(progressPoller)
    }

    override fun onPause() {
        pageActive = false
        progressHandler.removeCallbacks(progressPoller)
        super.onPause()
    }

    private fun loadIndex() {
        status.text = getString(R.string.book_manager_loading)
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { BooksIndex.load(this@BookManagerActivity) }
            entries = loaded?.associateBy { it.id }.orEmpty()
            if (entries.isEmpty()) status.setText(
                if (loaded == null) R.string.book_manager_index_failed else R.string.book_manager_index_empty
            )
            render()
        }
    }

    private fun render() {
        list.removeAllViews()
        val inflater = LayoutInflater.from(this)
        var available = 0
        var allInstalled = true
        for (book in SongRepository.books) {
            val row = inflater.inflate(R.layout.item_book_manager, list, false)
            val name = row.findViewById<TextView>(R.id.book_name)
            val info = row.findViewById<TextView>(R.id.book_status)
            val action = row.findViewById<TextView>(R.id.book_action)
            name.text = bookLabelWithParish(this, book)
            val builtIn = BookStore.isBuiltIn(this, book.id)
            val installed = BookStore.installed(this, book.id)
            val entry = entries[book.id]
            val task = BookDownloadService.current(book.id)
            val busy = task != null && task.active
            if (!builtIn && installed == null) allInstalled = false
            row.tag = book.id
            row.findViewById<ProgressBar>(R.id.book_progress).apply {
                visibility = if (busy) View.VISIBLE else View.GONE
                progress = percent(task?.done ?: 0L, task?.total ?: 0L)
            }
            when {
                task != null && task.active -> {
                    info.text = getString(
                        R.string.book_manager_downloading_background,
                        percent(task.done, task.total),
                        formatMb(task.total)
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
                    available++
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
        // 复用安装按钮的判断，加载中或失败时保留原有状态提示。
        if (entries.isNotEmpty()) {
            status.text = when {
                available > 0 -> getString(R.string.book_manager_index_ready, available)
                allInstalled -> getString(R.string.book_manager_all_installed)
                else -> getString(R.string.book_manager_index_empty)
            }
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
        requestNotificationPermissionIfNeeded()
        // 使用索引中的书名，避免服务不依赖 Books.kt 也能显示通知。
        if (BookDownloadService.start(this, entry.copy(name = book.title))) {
            render()
        } else {
            message(getString(R.string.book_manager_install_failed))
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (notificationRequested || Build.VERSION.SDK_INT < 33) return
        notificationRequested = true
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 301)
        }
    }

    /** 页面只观察服务进度；离开页面不会取消下载任务。 */
    private fun refreshProgressRows() {
        val active = BookDownloadService.activeIds()
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            val id = row.tag as? String ?: continue
            val task = BookDownloadService.current(id)
            if (task?.active == true) {
                row.findViewById<ProgressBar>(R.id.book_progress).progress = percent(task.done, task.total)
                row.findViewById<TextView>(R.id.book_status).text =
                    getString(
                        R.string.book_manager_downloading_background,
                        percent(task.done, task.total),
                        formatMb(task.total)
                    )
            }
        }
        // 全部完成后刷新安装状态和书架可见性；进行中不重建列表，避免卡顿。
        val hasBusyRow = (0 until list.childCount).any { index ->
            val row = list.getChildAt(index)
            row.findViewById<ProgressBar>(R.id.book_progress).visibility == View.VISIBLE
        }
        if (hasBusyRow && active.isEmpty()) render()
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
