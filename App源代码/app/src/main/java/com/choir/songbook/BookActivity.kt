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
import androidx.core.content.ContextCompat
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
        Motion.pressBind(findViewById(R.id.back), 0.9f) { Motion.pop(this) }

        val count = findViewById<TextView>(R.id.song_count)
        val recycler = findViewById<RecyclerView>(R.id.song_recycler)
        val empty = findViewById<TextView>(R.id.search_empty)
        val searchBox = findViewById<EditText>(R.id.search)
        val clear = findViewById<View>(R.id.search_clear)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = SongListAdapter(book.songs, { song ->
            val index = SongRepository.allSongs.indexOf(song)
            Motion.push(this, Intent(this, ReaderActivity::class.java).putExtra("song_index", index))
        }, book.ui)
        recycler.adapter = adapter
        count.text = getString(R.string.all_songs) + " · ${book.songs.size} 首"

        clear.setOnClickListener { searchBox.text.clear() }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
                val list = book.songs.filter {
                    Chinese.matches(it.title, q) || it.no.contains(q)
                }
                adapter.submit(list)
                val none = list.isEmpty()
                recycler.visibility = if (none) View.GONE else View.VISIBLE
                empty.visibility = if (none) View.VISIBLE else View.GONE
                count.text = "搜索结果 · ${list.size} 首"
            }
        })
    }
}

class SongListAdapter(
    private var items: List<Song>,
    private val onClick: (Song) -> Unit,
    /** 书内列表传 Book.ui 以数据驱动；全局搜索/收藏页不传，沿用旧 scan 分支。 */
    private val ui: BookUiMeta? = null
) : RecyclerView.Adapter<SongListAdapter.VH>() {

    /** 已做过入场动画的行，避免收藏/刷新时重播。 */
    private val animatedRows = HashSet<Int>()

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val no: TextView = v.findViewById(R.id.song_no)
        val name: TextView = v.findViewById(R.id.song_name)
        val info: TextView = v.findViewById(R.id.song_info)
        val star: TextView = v.findViewById(R.id.song_star)
    }

    fun submit(list: List<Song>) {
        items = list
        animatedRows.clear()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_song, parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val song = items[position]
        holder.no.text = badgeOf(song)

        // 模板来自 Book.ui；未指定 ui 时用旧文案，保证搜索/收藏页显示不变。
        val template: String = ui?.labelTemplate
            ?: if (song.scan) "圣教歌选 · 第 {page} 页" else "简谱 · 第 {no} 首"
        // 列表里显示书上印刷的页码（部分歌书的印刷页码与内置页图相差固定页数）。
        val shownPage: Int = ui?.songPrinted?.getOrNull(position)
            ?: ui?.printedPage(song.page) ?: song.page
        val label: String = template
            .replace("{no}", song.no)
            .replace("{page}", shownPage.toString())
        holder.info.text = label + if (song.note.isNotBlank()) " · 有笔记" else ""
        holder.name.text = song.title
        styleStar(holder.star, song.fav)
        holder.itemView.setOnClickListener { onClick(song) }
        // 前 10 行逐行淡入（每行 20ms），之后的行不再做动画；按行淡紫高亮由 ripple 提供。
        if (animatedRows.add(position)) {
            Motion.staggerIn(holder.itemView, position, step = 20, duration = Motion.FADE, riseDp = 0f, maxCount = 10)
        }
        holder.star.setOnClickListener {
            song.fav = !song.fav
            AnnotationStore.saveFav(holder.itemView.context, song.no, song.fav)
            styleStar(holder.star, song.fav)
            Motion.haptic(holder.star)                       // 收藏轻震
            Motion.starBounce(holder.star, song.fav)         // 0.7 → 1.18 → 1.0 / 反向缩小淡出
            if (song.fav) Motion.halo(holder.star)           // 淡金光晕 400ms
        }
    }

    /** 已收藏为暗金 #B8963E 填充，未收藏为浅灰星。 */
    private fun styleStar(star: TextView, fav: Boolean) {
        star.text = if (fav) "★" else "☆"
        star.setTextColor(ContextCompat.getColor(star.context, if (fav) R.color.gold_dark else R.color.star_idle))
    }

    /** badgeMode=no_last2 显示编号后两位；page 显示“页”；缺省保持旧 scan 逻辑。 */
    private fun badgeOf(song: Song): String = when (ui?.badgeMode) {
        "no_last2" -> badgeNumber(song.no)
        "page" -> "页"
        else -> if (song.scan) "页" else badgeNumber(song.no)
    }

    /** 编号超过 99 时后两位会重复（101 与 001 都成“01”），这时显示完整编号。 */
    private fun badgeNumber(no: String): String {
        val value = no.toIntOrNull() ?: return no
        return if (value > 99) value.toString() else no.takeLast(2)
    }

    override fun getItemCount() = items.size
}
