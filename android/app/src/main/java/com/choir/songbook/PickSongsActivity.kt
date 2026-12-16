package com.choir.songbook

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** 多选顺序即加入顺序。过滤或切换歌本时保留之前的勾选。 */
class PickSongsActivity : AppCompatActivity() {
    private val selected = linkedSetOf<String>()
    private var filter = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val plan = LiturgyStore.load(this, intent.getStringExtra("plan").orEmpty())
        if (plan == null) { finish(); return }
        setContentView(R.layout.activity_book)
        selected.addAll(savedInstanceState?.getStringArrayList("picks").orEmpty())
        filter = savedInstanceState?.getInt("filter") ?: 0
        val replace = intent.getIntExtra("replace", -1)
        findViewById<TextView>(R.id.book_title).text = if (replace < 0) "添加歌曲" else "替换歌曲"
        findViewById<TextView>(R.id.book_sub).text = plan.name
        fun leave() {
            if (selected.isEmpty()) Motion.pop(this)
            else MaterialAlertDialogBuilder(this).setTitle("放弃已选的 ${selected.size} 首歌曲？")
                .setNegativeButton("继续选择", null)
                .setPositiveButton("放弃") { _, _ -> Motion.pop(this) }.show()
        }
        onBackPressedDispatcher.addCallback(this) { leave() }
        findViewById<View>(R.id.back).setOnClickListener { leave() }
        val list = findViewById<RecyclerView>(R.id.song_recycler)
        val scope = findViewById<TextView>(R.id.song_count)
        val search = findViewById<EditText>(R.id.search)
        val clear = findViewById<View>(R.id.search_clear)
        val confirm = findViewById<TextView>(R.id.confirm_add)
        val empty = findViewById<TextView>(R.id.search_empty)
        val books = SongRepository.books
        val all = SongRepository.allSongs
        val favorites = AnnotationStore.loadFavs(this)
        val sources = listOf("全部歌本", "我的收藏") + books.map { it.ui.settingsLabel.ifBlank { it.title } }
        // 恢复的 filter 可能指向已删除的歌本，先钳制再使用。
        filter = filter.coerceIn(0, sources.lastIndex)
        val byNo = all.associateBy { it.no }
        list.layoutManager = LinearLayoutManager(this)
        search.configureSearch(list)
        search.setHint(R.string.search_hint_global)
        search.observeKeyboard { open -> findViewById<View>(R.id.book_header).isVisible = !open }
        clear.setOnClickListener { search.text.clear() }

        fun commit(tracks: List<Selection>) {
            if (LiturgyStore.save(this, plan.copy(tracks = tracks))) Motion.pop(this)
        }
        fun button() {
            confirm.isVisible = replace < 0
            confirm.isEnabled = selected.isNotEmpty()
            confirm.alpha = if (confirm.isEnabled) 1f else .55f
            confirm.text = if (selected.isEmpty()) "按礼仪顺序点选歌曲" else "添加 ${selected.size} 首到歌单"
        }
        val adapter = SongListAdapter(emptyList(), { song ->
            if (replace in plan.tracks.indices) {
                val rows = plan.tracks.toMutableList()
                rows[replace] = Selection(song).copy(part = rows[replace].part)
                commit(rows)
            } else {
                if (!selected.remove(song.no)) selected.add(song.no)
                button()
                list.adapter?.notifyDataSetChanged()
            }
        }).apply { this.selected = this@PickSongsActivity.selected }
        list.adapter = adapter
        confirm.setOnClickListener {
            val picks = selected.mapNotNull { no -> byNo[no]?.let { Selection(it) } }
            val missing = selected.size - picks.size
            if (missing > 0) message("有 $missing 首已不在本机曲库，已跳过")
            if (picks.isNotEmpty()) commit(plan.tracks + picks)
        }
        fun refresh() {
            val q = search.text.toString().trim()
            clear.isVisible = search.text.isNotEmpty()
            val source = when (filter) {
                0 -> all
                1 -> all.filter { it.no in favorites }
                else -> books[filter - 2].songs
            }
            val found = if (q.isBlank()) source else source.searchSongs(q)
            adapter.submit(found)
            scope.text = "${sources[filter]}  ▾     ·    ${found.size} 首"
            empty.isVisible = found.isEmpty()
            empty.text = if (filter == 1 && source.isEmpty()) "还没有收藏，点上方切换歌本" else getString(R.string.search_empty)
            list.scrollToPosition(0)
        }
        scope.setTextColor(getColor(R.color.primary))
        scope.setBackgroundResource(R.drawable.bg_glass_row)
        val pad = Motion.dp(scope, 10f)
        scope.setPadding(pad, pad, pad, pad)
        scope.setOnClickListener {
            MaterialAlertDialogBuilder(this).setTitle("选择歌本")
                .setSingleChoiceItems(sources.toTypedArray(), filter) { dialog, i ->
                    filter = i
                    dialog.dismiss()
                    refresh()
                }.show()
        }
        search.doAfterTextChanged { refresh() }
        button()
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("picks", ArrayList(selected))
        outState.putInt("filter", filter)
        super.onSaveInstanceState(outState)
    }
}
