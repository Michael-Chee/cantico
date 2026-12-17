package com.choir.songbook

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import android.widget.ImageView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class BookActivity : AppCompatActivity() {

    private lateinit var adapter: SongListAdapter
    private lateinit var book: Book

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_book)

        book = SongRepository.books.getOrElse(intent.getIntExtra("book_index", 0)) { SongRepository.books[0] }
        findViewById<TextView>(R.id.book_title).text = book.title
        findViewById<TextView>(R.id.book_sub).text = "${book.songs.size} 首 · ${book.pages} 页 · 离线可用"
        findViewById<View>(R.id.back).setOnClickListener { Motion.pop(this) }

        // 未安装的歌本不该能直接读：提示去歌本管理安装，避免看到空白页。
        if (!BookStore.isBuiltIn(this, book.id) && BookStore.installed(this, book.id) == null) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(book.title)
                .setMessage(R.string.book_not_installed_hint)
                .setNegativeButton(R.string.book_not_installed_later, null)
                .setPositiveButton(R.string.book_not_installed_go) { _, _ ->
                    startActivity(Intent(this, BookManagerActivity::class.java))
                }
                .setOnDismissListener { finish() }
                .show()
        }

        val count = findViewById<TextView>(R.id.song_count)
        val recycler = findViewById<RecyclerView>(R.id.song_recycler)
        val empty = findViewById<TextView>(R.id.search_empty)
        val searchBox = findViewById<EditText>(R.id.search)
        val clear = findViewById<View>(R.id.search_clear)
        recycler.layoutManager = LinearLayoutManager(this)
        searchBox.configureSearch(recycler)
        searchBox.observeKeyboard { open ->
            findViewById<View>(R.id.book_header).visibility = if (open) View.GONE else View.VISIBLE
            count.visibility = if (open) View.GONE else View.VISIBLE
            recycler.setPadding(recycler.paddingLeft, Motion.dp(recycler, if (open) 8f else 2f),
                recycler.paddingRight, recycler.paddingBottom)
        }
        adapter = SongListAdapter(book.songs, { song ->
            val index = SongRepository.allSongs.indexOf(song)
            Motion.push(this, Intent(this, ReaderActivity::class.java).putExtra("song_index", index))
        }, book)
        recycler.adapter = adapter
        count.text = getString(R.string.all_songs) + " · ${book.songs.size} 首"

        clear.setOnClickListener { searchBox.text.clear() }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                val list = if (q.isEmpty()) book.songs else book.songs.searchSongs(q)
                adapter.submit(list)
                val none = list.isEmpty()
                recycler.visibility = if (none) View.GONE else View.VISIBLE
                empty.visibility = if (none) View.VISIBLE else View.GONE
                count.text = (if (q.isEmpty()) getString(R.string.all_songs) else "搜索结果") + " · ${list.size} 首"
                recycler.scrollToPosition(0)
            }
        })
    }
    override fun onResume() {
        super.onResume()
        adapter.notifyDataSetChanged()
    }
}

class SongListAdapter(
    private var items: List<Song>,
    private val onClick: (Song) -> Unit,
    private val book: Book? = null,
    private val onFavoriteChanged: (() -> Unit)? = null
) : RecyclerView.Adapter<SongListAdapter.VH>() {

    var showNotes = false
    var selected: Set<String>? = null

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val no: TextView = v.findViewById(R.id.song_no)
        val name: TextView = v.findViewById(R.id.song_name)
        val preview: TextView = v.findViewById(R.id.note_preview)
        val info: TextView = v.findViewById(R.id.song_info)
        val star: ImageView = v.findViewById(R.id.song_star)
    }

    fun submit(list: List<Song>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_song, parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val song = items[position]
        val source = book ?: SongRepository.bookOf(song) ?: return
        val ui = source.ui
        // 过滤后的 position 不能用来查原目录的跨页印刷页码。
        val printed = song.printedNumber()
        val numbered = ui.badgeMode == "no_last2"
        holder.no.text = if (numbered) song.no else printed.toString()
        holder.info.text = if (book != null && numbered) ui.labelTemplate.replace("{no}", song.no)
            else song.sourceLabel()
        holder.preview.visibility = if (song.note.isNotBlank()) View.VISIBLE else View.GONE
        holder.preview.text = if (showNotes) song.note.trim() else "有笔记"
        holder.name.text = song.title
        holder.itemView.setOnClickListener { onClick(song) }
        selected?.let {
            val picked = song.no in it
            holder.star.setImageResource(if (picked) R.drawable.ic_check else R.drawable.ic_plus)
            holder.star.contentDescription = if (picked) "取消选择${song.title}" else "添加${song.title}"
            holder.star.setOnClickListener { onClick(song) }
            holder.itemView.setBackgroundResource(if (picked) R.drawable.bg_tag_page else R.drawable.bg_glass_row)
            return
        }
        holder.itemView.setOnLongClickListener {
            (it.context as? android.app.Activity)?.addToPlan(song)
            true
        }
        holder.star.showFavorite(song)
        holder.star.setOnClickListener {
            song.fav = !song.fav
            AnnotationStore.saveFav(holder.itemView.context, song.no, song.fav)
            holder.star.showFavorite(song)
            Motion.haptic(holder.star)                       // 收藏轻震
            Motion.starBounce(holder.star, song.fav)         // 0.7 → 1.18 → 1.0 / 反向缩小淡出
            if (song.fav) Motion.halo(holder.star)           // 淡金光晕 400ms
            onFavoriteChanged?.invoke()
        }
    }

    override fun getItemCount() = items.size
}
