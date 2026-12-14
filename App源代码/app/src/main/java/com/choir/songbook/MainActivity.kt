package com.choir.songbook

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.tabs.TabLayout

class MainActivity : AppCompatActivity() {

    private lateinit var nav: BottomNavigationView
    private lateinit var tabPill: View
    private var pillIndex = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // 恢复持久化的收藏状态
        val favs = AnnotationStore.loadFavs(this)
        SongRepository.allSongs.forEach { it.fav = favs.contains(it.no) }
        val notes = SongRepository.allSongs.filter { AnnotationStore.loadNote(this, it.no).isNotEmpty() }
        notes.forEach { it.note = AnnotationStore.loadNote(this, it.no) }

        if (savedInstanceState == null) switchTo(ShelfFragment())

        nav = findViewById(R.id.bottom_nav)
        tabPill = findViewById(R.id.tab_pill)
        // 布局完成后把淡紫胶囊放到当前项；三个图标按下缩放 0.9。
        nav.post {
            movePill(indexOfItem(nav.selectedItemId), animate = false)
            val menuView = nav.getChildAt(0) as? ViewGroup
            for (i in 0 until (menuView?.childCount ?: 0)) {
                menuView?.getChildAt(i)?.let { item ->
                    item.setOnTouchListener { v, e ->
                        when (e.actionMasked) {
                            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.9f).scaleY(0.9f)
                                .setDuration(Motion.PRESS).setInterpolator(Motion.EASE).start()
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f)
                                .setDuration(Motion.PRESS).setInterpolator(Motion.EASE).start()
                        }
                        false
                    }
                }
            }
        }
        nav.setOnItemSelectedListener { item ->
            Motion.haptic(nav)                       // 切 Tab：选择震
            val index = indexOfItem(item.itemId)
            movePill(index, animate = true)          // 淡紫胶囊平滑移动 200ms
            nav.findViewById<View>(item.itemId)?.let { bounceIcon(it) }
            when (item.itemId) {
                R.id.nav_shelf -> switchTo(ShelfFragment())
                R.id.nav_fav -> switchTo(FavoritesFragment())
                R.id.nav_settings -> switchTo(SettingsFragment())
            }
            true
        }
        AppUpdate.bind(this)
        AppUpdate.checkOnLaunch(this)
    }

    override fun onResume() {
        super.onResume()
        AppUpdate.onHostResume(this)
    }

    override fun onDestroy() {
        AppUpdate.unbind(this)
        super.onDestroy()
    }

    private fun indexOfItem(itemId: Int): Int =
        when (itemId) { R.id.nav_shelf -> 0; R.id.nav_fav -> 1; else -> 2 }

    /** 切换时图标上浮 2px 再落回。 */
    private fun bounceIcon(icon: View) {
        icon.animate().cancel()
        icon.translationY = -Motion.dp(icon, 2f).toFloat()
        icon.animate().translationY(0f).setDuration(Motion.FADE).setInterpolator(Motion.EASE).start()
    }

    /** 底部 Tab 的选中胶囊：宽度为三分之一减 8dp，x 随选中项移动。 */
    private fun movePill(index: Int, animate: Boolean) {
        if (nav.width == 0) return
        if (index == pillIndex && animate) return
        pillIndex = index
        val segment = nav.width / 3f
        val params = tabPill.layoutParams as FrameLayout.LayoutParams
        params.width = (segment - Motion.dp(nav, 8f)).toInt()
        tabPill.layoutParams = params
        val x = segment * index + Motion.dp(nav, 4f)
        tabPill.visibility = View.VISIBLE
        tabPill.animate().cancel()
        if (animate) tabPill.animate().x(x).setDuration(Motion.FADE).setInterpolator(Motion.EASE).start()
        else tabPill.x = x
    }

    /** 内容区淡入 150ms，不做左右推入。 */
    private fun switchTo(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.fade_in_150, R.anim.fade_out_150, R.anim.fade_in_150, R.anim.fade_out_150)
            .replace(R.id.fragment_container, fragment).commit()
    }
}

/* ---------------- 书架 ---------------- */
class ShelfFragment : Fragment(R.layout.fragment_shelf) {

    private lateinit var adapter: BookListAdapter
    private lateinit var songAdapter: SongListAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val recycler = view.findViewById<RecyclerView>(R.id.book_recycler)
        val empty = view.findViewById<TextView>(R.id.search_empty)
        val searchBox = view.findViewById<EditText>(R.id.search)
        val clear = view.findViewById<View>(R.id.search_clear)
        recycler.layoutManager = LinearLayoutManager(requireContext())

        adapter = BookListAdapter(SongRepository.books) { book ->
            val index = SongRepository.books.indexOf(book)
            Motion.push(requireActivity(), Intent(requireContext(), BookActivity::class.java).putExtra("book_index", index))
        }
        songAdapter = SongListAdapter(emptyList(), { song ->
            val index = SongRepository.allSongs.indexOf(song)
            Motion.push(requireActivity(), Intent(requireContext(), ReaderActivity::class.java).putExtra("song_index", index))
        })

        showBooks(recycler, empty)
        clear.setOnClickListener { searchBox.text.clear() }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
                if (q.isEmpty()) showBooks(recycler, empty)
                else showResults(recycler, empty, q)
            }
        })
    }

    private fun showBooks(recycler: RecyclerView, empty: TextView) {
        recycler.adapter = adapter
        recycler.visibility = View.VISIBLE
        empty.visibility = View.GONE
    }

    private fun showResults(recycler: RecyclerView, empty: TextView, q: String) {
        val list = SongRepository.allSongs.filter {
            Chinese.matches(it.title, q) || it.no.contains(q)
        }
        songAdapter.submit(list)
        recycler.adapter = songAdapter
        val none = list.isEmpty()
        recycler.visibility = if (none) View.GONE else View.VISIBLE
        empty.visibility = if (none) View.VISIBLE else View.GONE
    }
}

class BookListAdapter(
    private val books: List<Book>,
    private val onClick: (Book) -> Unit
) : RecyclerView.Adapter<BookListAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val cover: TextView = v.findViewById(R.id.cover)
        val name: TextView = v.findViewById(R.id.book_name)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_book, parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val book = books[position]
        // 封面文案与颜色全部来自 Book.ui，新增书无需改 Kotlin 代码。
        holder.cover.text = book.ui.coverText
        holder.cover.setBackgroundColor(book.ui.coverColor)
        holder.name.text = book.title
        // 书架卡片：自上而下逐张淡入并上移 8px，每张间隔 30ms；按下缩放 0.98，松手回弹后推入歌选页。
        Motion.staggerIn(holder.itemView, position, step = 30, duration = 300, riseDp = 8f)
        holder.itemView.setOnClickListener { onClick(book) }
        Motion.pressBind(holder.itemView, 0.98f) { onClick(book) }
    }

    override fun getItemCount() = books.size
}

/* ---------------- 收藏与标注 ---------------- */
class FavoritesFragment : Fragment(R.layout.fragment_favorites) {

    private lateinit var adapter: SongListAdapter
    private var tab = 0

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val recycler = view.findViewById<RecyclerView>(R.id.fav_recycler)
        val empty = view.findViewById<TextView>(R.id.fav_empty)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        adapter = SongListAdapter(emptyList(), { openSong(it) })
        recycler.adapter = adapter

        val tabs = view.findViewById<TabLayout>(R.id.fav_tabs)
        tabs.addTab(tabs.newTab().setText(getString(R.string.tab_fav_songs)))
        tabs.addTab(tabs.newTab().setText(getString(R.string.tab_fav_notes)))
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                Motion.haptic(tabs)                 // 分段切换：选择震
                tab = t.position; update(empty)
            }
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        update(empty)
    }

    override fun onResume() {
        super.onResume()
        view?.findViewById<TextView>(R.id.fav_empty)?.let { update(it) }
    }

    private fun update(empty: TextView) {
        val list = if (tab == 0) SongRepository.allSongs.filter { it.fav }
                   else SongRepository.allSongs.filter { it.note.isNotBlank() }
        adapter.submit(list)
        // 分段切换后内容淡入；空状态淡入显示提示文案
        view?.findViewById<View>(R.id.fav_recycler)?.let { Motion.fadeIn(it) }
        empty.text = getString(if (tab == 0) R.string.fav_empty else R.string.note_empty)
        empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        if (list.isEmpty()) Motion.fadeIn(empty)
    }

    private fun openSong(song: Song) {
        val index = SongRepository.allSongs.indexOf(song)
        Motion.push(requireActivity(), Intent(requireContext(), ReaderActivity::class.java)
            .putExtra("song_index", index))
    }
}

/* ---------------- 设置 ---------------- */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val books = SongRepository.books

        // 遍历书单动态生成状态行；书数变化不再有下标越界风险。
        val container = view.findViewById<LinearLayout>(R.id.set_import_container)
        books.forEachIndexed { index, book ->
            val row = layoutInflater.inflate(R.layout.item_setting_book, container, false)
            val label = book.ui.settingsLabel.ifBlank { book.title }
            val status = statusOf(book)
            row.findViewById<TextView>(R.id.setting_book_label).text = label
            row.findViewById<TextView>(R.id.setting_book_status).text = status
            row.setOnClickListener { toast("$label ${status}已内置，无需导入") }
            container.addView(row)
            if (index < books.lastIndex) {
                val divider = View(requireContext()).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1
                    ).apply {
                        marginStart = (16 * resources.displayMetrics.density).toInt()
                    }
                    setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.line))
                }
                container.addView(divider)
            }
        }

        view.findViewById<View>(R.id.set_books).setOnClickListener {
            val summary = books.joinToString("、") {
                "${it.ui.settingsLabel.ifBlank { it.title }} ${it.songs.size} 首"
            }
            toast("当前内置 ${books.size} 本：$summary")
        }
        view.findViewById<View>(R.id.set_offline).setOnClickListener {
            toast("歌页在手机本地，阅读不联网、不上传。只有检查更新会联网")
        }
        val version = try {
            requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName
        } catch (e: Exception) { "" }
        view.findViewById<View>(R.id.set_about).setOnClickListener {
            toast("同声 · Cantico v$version")
        }
        val updateStatus = view.findViewById<TextView>(R.id.set_update_status)
        updateStatus.text = getString(R.string.settings_update_sub, BuildConfig.VERSION_NAME)
        view.findViewById<View>(R.id.set_update).setOnClickListener {
            AppUpdate.checkManual(requireActivity()) { updateStatus.text = it }
        }
        // 设置页：卡片整体淡入 200ms（按行反馈用 ripple_dark 加深 4%）
        val column = view.findViewById<View>(R.id.set_books)?.parent as? ViewGroup
        if (column != null) {
            for (i in 0 until column.childCount) {
                val child = column.getChildAt(i)
                if (child is LinearLayout && child.background != null) Motion.fadeIn(child)
            }
        }
    }

    /** settingsStatus=pages 展示总页数，其余展示曲目数，与改造前显示一致。 */
    private fun statusOf(book: Book): String =
        if (book.ui.settingsStatus == "pages") "${book.pages} 页" else "${book.songs.size} 首"

    private fun toast(s: String) = Toast.makeText(requireContext(), s, Toast.LENGTH_SHORT).show()
}
