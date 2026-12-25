package com.choir.songbook

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.ImageView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.view.isVisible
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.ConcatAdapter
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

        // 恢复持久化的收藏与笔记；笔记一次性取 Map，避免逐首查 JSON。
        val favs = AnnotationStore.loadFavs(this)
        val notes = AnnotationStore.loadNotes(this)
        SongRepository.allSongs.forEach {
            it.fav = favs.contains(it.no)
            it.note = notes[it.no].orEmpty()
        }

        val dock = findViewById<View>(R.id.tab_bar_wrap)
        val stage = findViewById<FrostStage>(R.id.stage)
        stage.dock = dock
        // The stage and dock are siblings. Re-record the blur mask when the IME moves the dock.
        dock.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> stage.invalidate() }
        if (android.os.Build.VERSION.SDK_INT < 31) dock.setBackgroundResource(R.drawable.bg_tab_fallback)
        var typing = false
        fun showNavigation() {
            val root = supportFragmentManager.backStackEntryCount == 0
            dock.isVisible = root && !typing
            stage.invalidate()
            findViewById<View>(R.id.nav_scrim).isVisible = root && !typing
            findViewById<View>(R.id.sky).apply {
                tag = if (root && !typing) "music" else null
                invalidate()
            }
        }
        supportFragmentManager.addOnBackStackChangedListener { showNavigation() }
        showNavigation()
        dock.observeKeyboard { open ->
            typing = open
            showNavigation()
            findViewById<View>(R.id.shelf_heading)?.isVisible = !open
            findViewById<View>(R.id.shelf_section)?.isVisible = !open
            findViewById<RecyclerView>(R.id.book_recycler)?.let { list ->
                list.setPadding(list.paddingLeft, Motion.dp(list, if (open) 8f else 2f),
                    list.paddingRight, Motion.dp(list, if (open) 8f else 94f))
            }
            findViewById<TextView>(R.id.search_empty)?.let {
                it.setPadding(it.paddingLeft, 0, it.paddingRight,
                    if (open) 0 else resources.getDimensionPixelSize(R.dimen.empty_bottom))
            }
        }
        if (savedInstanceState == null) switchTo(R.id.nav_shelf)
        handleIncomingPlanIntent(intent)

        nav = findViewById(R.id.bottom_nav)
        tabPill = findViewById(R.id.tab_pill)
        nav.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            movePill(indexOfItem(nav.selectedItemId), false)
        }
        nav.setOnItemReselectedListener { }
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
            movePill(index, animate = true)          // 选中胶囊平滑移动 200ms
            nav.findViewById<View>(item.itemId)?.let { bounceIcon(it) }
            currentFocus?.let { it.dismissKeyboard() }
            switchTo(item.itemId)
            true
        }
        AppUpdate.bind(this)
        AppUpdate.checkOnLaunch(this)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let {
            setIntent(it)
            handleIncomingPlanIntent(it)
        }
    }

    /** 处理「用其他应用打开 / 分享」带进来的 .cantico 歌单。 */
    private fun handleIncomingPlanIntent(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
            else -> null
        } ?: return
        lifecycleScope.launch { importPlanFromUri(uri) }
    }

    override fun onResume() {
        super.onResume()
        AppUpdate.onHostResume(this)
    }

    override fun onPause() {
        AppUpdate.onHostPause(this)
        super.onPause()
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

    /** 底部 Tab 的选中胶囊：根据实际菜单项位置与宽度对齐。 */
    private fun movePill(index: Int, animate: Boolean) {
        if (nav.width == 0) return
        if (index == pillIndex && animate) return
        pillIndex = index
        val menu = nav.getChildAt(0) as? ViewGroup ?: return
        val target = menu.getChildAt(index) ?: return
        val margin = Motion.dp(nav, 6f)
        if (target.width <= 2*margin) return
        val params = tabPill.layoutParams as FrameLayout.LayoutParams
        if (params.width != target.width - 2*margin) {
            params.width = target.width - 2*margin
            tabPill.layoutParams = params
        }
        val x = menu.x + target.left + margin
        tabPill.visibility = View.VISIBLE
        tabPill.animate().cancel()
        if (animate) tabPill.animate().x(x).setDuration(Motion.FADE).setInterpolator(Motion.EASE).start()
        else tabPill.x = x
    }

    // Keep each root's search query, scroll position and subtab while switching.
    private fun switchTo(id: Int) {
        val fm = supportFragmentManager
        if (fm.isStateSaved || fm.backStackEntryCount != 0) return
        val tag = "tab:$id"
        val next = fm.findFragmentByTag(tag) ?: when (id) {
            R.id.nav_fav -> FavoritesFragment()
            R.id.nav_settings -> SettingsFragment()
            else -> ShelfFragment()
        }
        val tx = fm.beginTransaction().setReorderingAllowed(true)
        fm.fragments.filter { it != next && it.isAdded && !it.isHidden }.forEach {
            tx.hide(it).setMaxLifecycle(it, Lifecycle.State.STARTED)
        }
        if (next.isAdded) tx.show(next) else tx.add(R.id.fragment_container, next, tag)
        tx.setMaxLifecycle(next, Lifecycle.State.RESUMED).commitNow()
    }
}

// A small device may have room for only two results while typing.
fun View.observeKeyboard(onChange: (Boolean) -> Unit) {
    val root = rootView
    var last = false
    root.viewTreeObserver.addOnGlobalLayoutListener {
        val visible = ViewCompat.getRootWindowInsets(root)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (visible != last) {
            last = visible
            onChange(visible)
        }
    }
}

private fun View.dismissKeyboard() {
    ViewCompat.getWindowInsetsController(this)?.hide(WindowInsetsCompat.Type.ime())
    clearFocus()
}

fun EditText.configureSearch(list: RecyclerView) {
    setOnEditorActionListener { _, action, _ ->
        if (action == EditorInfo.IME_ACTION_SEARCH) { dismissKeyboard(); true } else false
    }
    list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_DRAGGING && hasFocus()) dismissKeyboard()
        }
    })
}

/* ---------------- 书架 ---------------- */
class ShelfFragment : Fragment(R.layout.fragment_shelf) {

    private lateinit var adapter: BookListAdapter
    private lateinit var songAdapter: SongListAdapter
    /** 「发现新歌本」作为列表末尾的一项，随列表滚动，不再浮在书架上方。 */
    private lateinit var discoveryAdapter: DiscoveryAdapter
    private lateinit var shelfAdapter: ConcatAdapter
    private var discoveryEntries: Map<String, BookInstaller.Entry> = emptyMap()
    private var discoveryVisible = false
    private val progressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val progressPoller = object : Runnable {
        override fun run() {
            if (!discoveryVisible) return
            refreshDiscoveryProgress()
            progressHandler.postDelayed(this, 500L)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val recycler = view.findViewById<RecyclerView>(R.id.book_recycler)
        val empty = view.findViewById<TextView>(R.id.search_empty)
        val searchBox = view.findViewById<EditText>(R.id.search)
        val clear = view.findViewById<View>(R.id.search_clear)
        recycler.layoutManager = LinearLayoutManager(requireContext())

        searchBox.setHint(R.string.search_hint_global)
        searchBox.configureSearch(recycler)
        adapter = BookListAdapter(availableBooks()) { book ->
            val index = SongRepository.books.indexOf(book)
            Motion.push(requireActivity(), Intent(requireContext(), BookActivity::class.java).putExtra("book_index", index))
        }
        songAdapter = SongListAdapter(emptyList(), { song ->
            val index = SongRepository.allSongs.indexOf(song)
            Motion.push(requireActivity(), Intent(requireContext(), ReaderActivity::class.java).putExtra("song_index", index))
        })
        // 首次绑定时 host 还没创建，renderDiscovery 里的刷新会被跳过，
        // 所以绑定后必须再刷一次按钮文案与大小，否则刚进 App 看到的是空按钮。
        discoveryAdapter = DiscoveryAdapter(layoutInflater) { v ->
            fillDiscovery(v)
            v.post { refreshDiscoveryProgress() }
        }
        shelfAdapter = ConcatAdapter(adapter, discoveryAdapter)

        showBooks(recycler, empty)
        loadDiscoveryIndex()
        clear.setOnClickListener { searchBox.text.clear() }
        // 输入停顿 180ms 再搜，避免每敲一个字都全量过滤近六千首。
        val searchHandler = Handler(Looper.getMainLooper())
        var pending = ""
        val runSearch = Runnable {
            if (!isAdded || view == null) return@Runnable
            if (pending.isEmpty()) showBooks(recycler, empty) else showResults(recycler, empty, pending)
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                pending = s?.toString()?.trim().orEmpty()
                clear.isVisible = !s.isNullOrEmpty()
                searchHandler.removeCallbacks(runSearch)
                searchHandler.postDelayed(runSearch, 180L)
            }
        })
    }

    /** 书架只列内置与已安装的歌本；未安装的歌本到「歌本管理」里安装。 */
    /**
     * 书架只列内置与已安装的歌本；最近打开过的排在前面（常用优先），
     * 没打开过的按 books.json 原顺序跟在后面。
     */
    private fun availableBooks(): List<Book> {
        val prefs = requireContext().getSharedPreferences("reading", 0)
        val defaultOrder = SongRepository.books.withIndex().associate { it.value.id to it.index }
        return SongRepository.books
            .filter { book ->
                BookStore.isBuiltIn(requireContext(), book.id) ||
                    BookStore.installed(requireContext(), book.id) != null
            }
            .sortedWith(
                compareByDescending<Book> { prefs.getLong("last_${it.id}", 0L) }
                    .thenBy { defaultOrder[it.id] ?: Int.MAX_VALUE }
            )
    }

    private fun undiscoveredBooks(): List<Book> = SongRepository.books.filter { book ->
        !BookStore.isBuiltIn(requireContext(), book.id) &&
            BookStore.installed(requireContext(), book.id) == null &&
            discoveryEntries.containsKey(book.id)
    }

    private fun loadDiscoveryIndex() {
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(kotlinx.coroutines.Dispatchers.IO) {
                BooksIndex.load(requireContext())
            }
            discoveryEntries = loaded?.associateBy { it.id }.orEmpty()
            if (view != null) showBooks(
                requireView().findViewById(R.id.book_recycler),
                requireView().findViewById(R.id.search_empty)
            )
        }
    }

    /** 首页最多展示三本未下载书，避免新书增多后把书架推得过长。 */
    private fun renderDiscovery() {
        if (!::discoveryAdapter.isInitialized) return
        val root = view ?: return
        val searching = root.findViewById<EditText>(R.id.search).text.isNotBlank()
        val books = undiscoveredBooks()
        val show = !searching && books.isNotEmpty()
        discoveryVisible = show
        discoveryAdapter.shown = show
        discoveryAdapter.host?.let { fillDiscovery(it) }
        if (show) refreshDiscoveryProgress()
    }

    /** 把未下载歌本填进「发现新歌本」那一项（位于书架列表末尾）。 */
    private fun fillDiscovery(v: View) {
        val books = undiscoveredBooks()
        if (books.isEmpty()) return
        v.findViewById<TextView>(R.id.discovery_count).text =
            getString(R.string.shelf_discover_count, books.size)
        v.findViewById<View>(R.id.discovery_more).setOnClickListener {
            Motion.push(requireActivity(), Intent(requireContext(), BookManagerActivity::class.java))
        }
        val list = v.findViewById<android.widget.LinearLayout>(R.id.discovery_list)
        list.removeAllViews()
        for (book in books.take(3)) {
            val row = layoutInflater.inflate(R.layout.item_book_download, list, false)
            row.tag = book.id
            row.findViewById<TextView>(R.id.book_name).text = bookLabelWithParish(requireContext(), book)
            row.findViewById<View>(R.id.book_preview).setOnClickListener { showBookPreview(book) }
            list.addView(row)
        }
    }

    private fun refreshDiscoveryProgress() {
        if (!::discoveryAdapter.isInitialized) return
        val list = discoveryAdapter.host?.findViewById<android.widget.LinearLayout>(R.id.discovery_list) ?: return
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            val id = row.tag as? String ?: continue
            val book = SongRepository.books.firstOrNull { it.id == id } ?: continue
            val entry = discoveryEntries[id] ?: continue
            val task = BookDownloadService.current(id)
            val active = task?.active == true
            row.findViewById<android.widget.ProgressBar>(R.id.book_progress).apply {
                visibility = if (active) View.VISIBLE else View.GONE
                progress = if (task != null && task.active) percent(task.done, task.total) else 0
            }
            row.findViewById<TextView>(R.id.book_status).text = if (task != null && task.active) {
                getString(R.string.book_manager_downloading_background, percent(task.done, task.total), formatMb(task.total))
            } else {
                getString(R.string.book_manager_not_installed, formatMb(entry.bytes))
            }
            row.findViewById<TextView>(R.id.book_action).apply {
                text = getString(if (active) R.string.book_downloading_action else R.string.book_download_action)
                isEnabled = !active
                alpha = if (active) 0.5f else 1f
                setOnClickListener {
                    if (!active) confirmDiscoveryDownload(book, entry)
                }
            }
        }
        // 下载完成后移出发现区并加入书架，不需要重新进入 App。
        if (BookDownloadService.activeIds().isEmpty() && discoveryVisible) {
            val hasActiveRow = (0 until list.childCount).any {
                list.getChildAt(it).findViewById<android.widget.ProgressBar>(R.id.book_progress).visibility == View.VISIBLE
            }
            if (hasActiveRow) showBooks(
                requireView().findViewById(R.id.book_recycler), requireView().findViewById(R.id.search_empty)
            )
        }
    }

    private fun confirmDiscoveryDownload(book: Book, entry: BookInstaller.Entry) {
        androidx.appcompat.app.AlertDialog.Builder(requireContext())
            .setTitle(book.title)
            .setMessage(getString(R.string.book_manager_install_confirm, formatMb(entry.bytes)))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.book_download_action) { _, _ ->
                if (!BookDownloadService.start(requireContext(), entry.copy(name = book.title))) {
                    androidx.appcompat.app.AlertDialog.Builder(requireContext())
                        .setMessage(R.string.book_download_start_failed)
                        .setPositiveButton(R.string.book_download_retry) { _, _ ->
                            confirmDiscoveryDownload(book, entry)
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
                refreshDiscoveryProgress()
            }
            .show()
    }

    private fun showBookPreview(book: Book) {
        val entry = discoveryEntries[book.id] ?: return
        val content = layoutInflater.inflate(R.layout.dialog_book_preview, null)
        content.findViewById<TextView>(R.id.preview_title).text = book.title
        content.findViewById<TextView>(R.id.preview_meta).text =
            "${book.desc}\n${book.songs.size} 首 · ${book.pages} 页 · ${formatMb(entry.bytes)}"
        content.findViewById<TextView>(R.id.preview_songs).text = buildString {
            book.songs.take(8).forEach { append("${it.no}  ${it.title}\n") }
            if (book.songs.size > 8) append(getString(R.string.book_preview_more_songs, book.songs.size))
        }.trim()
        val task = BookDownloadService.current(book.id)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(requireContext())
            .setView(content)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(
                if (task?.active == true) R.string.book_downloading_action else R.string.book_download_action,
                null
            )
            .create()
        dialog.setOnShowListener {
            val button = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            button.isEnabled = task?.active != true
            button.setOnClickListener { confirmDiscoveryDownload(book, entry) }
        }
        dialog.show()
    }

    private fun percent(done: Long, total: Long): Int =
        if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0

    private fun formatMb(bytes: Long): String =
        String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0)

    private fun showBooks(recycler: RecyclerView, empty: TextView) {
        val books = availableBooks()
        adapter.submit(books)
        requireView().findViewById<TextView>(R.id.shelf_label).text = "我的书架"
        requireView().findViewById<TextView>(R.id.shelf_count).text =
            getString(R.string.settings_books_sub, books.size, books.sumOf { it.songs.size })
        if (recycler.adapter !== shelfAdapter) recycler.adapter = shelfAdapter
        recycler.visibility = View.VISIBLE
        empty.visibility = View.GONE
        renderDiscovery()
    }

    private fun showResults(recycler: RecyclerView, empty: TextView, q: String) {
        val list = availableBooks().flatMap { it.songs }.searchSongs(q)
        songAdapter.submit(list)
        requireView().findViewById<TextView>(R.id.shelf_label).text = "搜索结果"
        requireView().findViewById<TextView>(R.id.shelf_count).text = "${list.size} 首"
        if (recycler.adapter !== songAdapter) recycler.adapter = songAdapter
        recycler.scrollToPosition(0)
        val none = list.isEmpty()
        recycler.visibility = if (none) View.GONE else View.VISIBLE
        empty.visibility = if (none) View.VISIBLE else View.GONE
    }
    override fun onResume() {
        super.onResume()
        val recycler = view?.findViewById<RecyclerView>(R.id.book_recycler) ?: return
        if (recycler.adapter === songAdapter) {
            songAdapter.notifyDataSetChanged()
        } else {
            showBooks(recycler, requireView().findViewById(R.id.search_empty))
        }
        discoveryVisible = if (::discoveryAdapter.isInitialized) discoveryAdapter.shown else false
        progressHandler.removeCallbacks(progressPoller)
        progressHandler.post(progressPoller)
    }

    override fun onPause() {
        discoveryVisible = false
        progressHandler.removeCallbacks(progressPoller)
        super.onPause()
    }
}

class BookListAdapter(
    books: List<Book>,
    private val onClick: (Book) -> Unit
) : RecyclerView.Adapter<BookListAdapter.VH>() {

    private var items: List<Book> = books

    fun submit(list: List<Book>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val meta: TextView = v.findViewById(R.id.book_meta)
        val cover: HymnalCover = v.findViewById(R.id.cover)
        val name: TextView = v.findViewById(R.id.book_name)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_book, parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val book = items[position]
        // 封面文案与颜色全部来自 Book.ui，新增书无需改 Kotlin 代码。
        holder.cover.bind(book)
        holder.name.text = bookLabelWithParish(holder.itemView.context, book)
        holder.meta.text = "${book.songs.size} 首  ·  ${book.pages} 页"
        holder.itemView.setOnClickListener { onClick(book) }
    }

    override fun getItemCount() = items.size
}

/** 首页列表末尾的「发现新歌本」：只有一个 item，是否显示由 shown 控制。 */
class DiscoveryAdapter(
    private val inflater: LayoutInflater,
    private val onBind: (View) -> Unit
) : RecyclerView.Adapter<DiscoveryAdapter.VH>() {

    /** 当前挂载的视图，供外部填内容与刷新下载进度。 */
    var host: View? = null
        private set

    var shown: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    class VH(view: View) : RecyclerView.ViewHolder(view)

    override fun getItemCount() = if (shown) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = inflater.inflate(R.layout.shelf_discovery, parent, false)
        host = v
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = onBind(holder.itemView)
}

/* ---------------- 收藏与标注 ---------------- */
class FavoritesFragment : Fragment(R.layout.fragment_favorites) {

    private lateinit var adapter: SongListAdapter
    private var tab = 0
    private val plans = PlanListAdapter { requireActivity().openPlan(it) }
    private val pickPlan = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) importPlan(it)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val recycler = view.findViewById<RecyclerView>(R.id.fav_recycler)
        val empty = view.findViewById<TextView>(R.id.fav_empty)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        adapter = SongListAdapter(emptyList(), { openSong(it) }, onFavoriteChanged = {
            if (tab == 1) update(empty)
        })
        view.findViewById<View>(R.id.create_plan).setOnClickListener { requireActivity().createPlan() }
        view.findViewById<View>(R.id.import_plan).setOnClickListener {
            pickPlan.launch(arrayOf("*/*"))
        }
        val tabs = view.findViewById<TabLayout>(R.id.fav_tabs)
        tabs.addTab(tabs.newTab().setText("礼仪歌单"))
        tabs.addTab(tabs.newTab().setText("收藏"))
        tabs.addTab(tabs.newTab().setText("笔记"))
        tab = savedInstanceState?.getInt("category", tab) ?: tab
        tabs.getTabAt(tab)?.select()
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                Motion.haptic(tabs)
                tab = t.position
                update(empty)
                recycler.scrollToPosition(0)
            }
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        update(empty)
    }

    override fun onResume() {
        super.onResume()
        update(requireView().findViewById(R.id.fav_empty))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("category", tab)
    }

    private fun update(empty: TextView) {
        val root = requireView()
        val recycler = root.findViewById<RecyclerView>(R.id.fav_recycler)
        root.findViewById<View>(R.id.plan_actions).isVisible = tab == 0
        val tabs = root.findViewById<TabLayout>(R.id.fav_tabs)
        val favorites = SongRepository.allSongs.filter { it.fav }
        val notes = SongRepository.allSongs.filter { it.note.isNotBlank() }
        tabs.getTabAt(1)?.text = "收藏  ${favorites.size}"
        tabs.getTabAt(2)?.text = "笔记  ${notes.size}"
        if (tab == 0) {
            plans.plans = LiturgyStore.list(requireContext())
            if (recycler.adapter !== plans) recycler.adapter = plans
            empty.text = "为本次礼仪编排歌曲\n从不同歌本选曲，按顺序连续看谱"
            empty.setCompoundDrawablesRelativeWithIntrinsicBounds(0, R.drawable.ic_plan, 0, 0)
            empty.isVisible = plans.plans.isEmpty()
        } else {
            adapter.showNotes = tab == 2
            adapter.submit(if (tab == 1) favorites else notes)
            if (recycler.adapter !== adapter) recycler.adapter = adapter
            empty.text = getString(if (tab == 1) R.string.fav_empty else R.string.note_empty)
            empty.setCompoundDrawablesRelativeWithIntrinsicBounds(0, if (tab == 1) R.drawable.ic_fav else R.drawable.ic_note, 0, 0)
            empty.isVisible = adapter.itemCount == 0
        }
        empty.compoundDrawablePadding = Motion.dp(empty, 14f)
    }

    private fun openSong(song: Song) {
        val index = SongRepository.allSongs.indexOf(song)
        Motion.push(requireActivity(), Intent(requireContext(), ReaderActivity::class.java)
            .putExtra("song_index", index))
    }
}
