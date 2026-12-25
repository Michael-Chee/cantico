package com.choir.songbook

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import java.io.File

/**
 * 阅读页容器：在 [dispatchTouchEvent] 中把触摸先交给宿主（Activity）的手势检测器观察，
 * 再由 [onInterceptTouchEvent] 决定是否由容器自己消费。
 *
 * 这样既能在缩放状态下完整接管平移/捏合，又能在 1 倍时把单指横滑让给 ViewPager2 翻页；
 * 标注模式下单指书写，双指由容器接管。
 */
class TransformFrameLayout @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    /** 宿主回调：观察事件与决定是否拦截。 */
    interface GestureHost {
        fun onHostTouchEvent(event: MotionEvent)
        fun shouldHostIntercept(event: MotionEvent): Boolean
    }

    var host: GestureHost? = null
    private var interceptCurrent = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val gestureHost = host
        if (gestureHost != null) {
            // 先让检测器看到完整事件流（包括未拦截的 DOWN），双击与捏合才能正确识别。
            gestureHost.onHostTouchEvent(ev)
            interceptCurrent = gestureHost.shouldHostIntercept(ev)
        } else {
            interceptCurrent = false
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        return interceptCurrent || super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // 事件已在 dispatchTouchEvent 中喂给检测器，此处只需保证容器独占消费。
        if (host != null) return true
        return super.onTouchEvent(event)
    }
}

class ReaderActivity : AppCompatActivity() {

    companion object {
        private const val KEY_SONG_INDEX = "song_index"
        private const val KEY_PAGE = "page_index"
        private const val KEY_CURRENT_SONG_NO = "current_song_no"
        private const val KEY_SCALE = "zoom_scale"
        private const val KEY_PAN_X = "pan_x"
        private const val KEY_PAN_Y = "pan_y"

        private const val MIN_SCALE = 1f
        private const val MAX_SCALE = 6f
        private const val ZOOM_STEP = 0.15f
    }

    private lateinit var song: Song            // 进入阅读器时选中的歌，仅用于定位初始页
    private lateinit var book: Book
    private lateinit var currentSong: Song     // 当前物理页所属的歌，随翻页变化；标注/收藏/笔记都写到它
    private var currentPage = 1                // 当前物理页（1..book.pages）
    private lateinit var holder: TransformFrameLayout
    private lateinit var pager: ViewPager2
    private lateinit var annotation: AnnotationView

    private var songIndex = 0
    /** 统一作用于 pager 与 annotation 的缩放倍数（1f~6f）。 */
    private var scale = MIN_SCALE
    /** 统一作用于 pager 与 annotation 的平移量，pivot 固定为 (0,0)。 */
    private var panX = 0f
    private var panY = 0f
    /** 从偏好恢复放大倍数后，等首次布局完成再把画面居中，否则会锚在左上、右边被切掉。 */
    private var centerPanOnLayout = false
    private var annotating = false
    /** 从目录点进（或旋转恢复）时精确指定的歌曲与其起始页；仅用于"进入时的那一页"。 */
    private var entrySong: Song? = null
    private var order: ReadingOrder? = null
    private val saver = PageSaver(this)

    private var toolsVisible = false
    private var dualPane = false
    /** 用户手动选过单栏/双栏后记住；null 表示跟随屏幕方向（横屏默认双栏）。 */
    private var dualChoice: Boolean? = null
    private val readingPrefs by lazy { getSharedPreferences("reading", 0) }
    private lateinit var topBar: View
    private lateinit var bottomBar: View

    /** 竖屏下轻点谱面中部后，上下栏滑出隐藏；再点恢复。 */
    private var chromeHidden = false

    /** 翻页：连点只响应最后一次（120ms 内累积目标，再统一翻页）。 */
    private val handler = Handler(Looper.getMainLooper())
    private var pendingTarget = -1
    private val turnRunnable = Runnable { turnTo(pendingTarget) }

    /** 横滑翻页阈值：位移 > 40dp 时即使 ViewPager2 回弹也强制翻页。 */
    private var downX = 0f
    private var downY = 0f
    private var lastSwipeDx = 0f
    private var lastSwipeDy = 0f
    private var dragStartPage = -1

    private lateinit var scaleDetector: ScaleGestureDetector
    private lateinit var gestureDetector: GestureDetector

    /** 只有浏览时才响应单击与双击。 */
    private fun gesturesEnabled(): Boolean =
        ::annotation.isInitialized && !annotating && !annotation.segmentMode

    /**
     * 整本书连续翻页：翻进某一物理页时，取该页在目录里**靠前的第一首**歌。
     * 规则：起始页 == 该物理页的歌曲里取第一首（与目录顺序一致，避免"一页多曲"
     * 时被判成同页最后一首）；若该页没有歌曲起始（跨页歌的续页），回退到
     * 起始页 <= 该页的最后一首。
     * 注意：从目录点进某一首歌时不走这里，直接用 intent 指定的 song（见 onCreate）。
     */
    private fun songAtPage(physicalPage: Int): Song {
        book.songs.firstOrNull { it.page == physicalPage }?.let { return it }
        var best = book.songs.firstOrNull() ?: song
        for (s in book.songs) {
            if (s.page > physicalPage) break
            best = s
        }
        return best
    }

    // 普通看谱按整本书翻页，歌单则严格按所选歌曲的页范围连续阅读。
    private val sheetCount get() = order?.sheets?.size ?: book.pages
    private fun physicalPageOf(pos: Int) = order?.sheets?.get(pos)?.page ?: (pos + 1)
    private fun positionOf(page: Int): Int {
        val queue = order ?: return page - 1
        val index = queue.sheets[pager.currentItem].index
        return queue.sheets.indexOfFirst { it.index == index && it.page == page }
    }

    private fun bindSheet(position: Int) {
        val queue = order
        val sheet = queue?.sheets?.get(position)
        currentPage = physicalPageOf(position)
        if (sheet != null) book = sheet.source
        currentSong = sheet?.song ?: entrySong?.takeIf { currentPage in it.page until (it.page + it.pages) }
            ?: songAtPage(currentPage)
        val prev = findViewById<TextView>(R.id.prev)
        val next = findViewById<TextView>(R.id.next)
        val count = findViewById<TextView>(R.id.page_count)
        val source = findViewById<TextView>(R.id.reader_book)
        prev.isEnabled = position > 0
        next.isEnabled = position < sheetCount - 1
        prev.alpha = if (prev.isEnabled) 1f else .55f
        next.alpha = if (next.isEnabled) 1f else .55f
        if (queue != null && sheet != null) {
            val part = queue.plan.tracks[sheet.index].part
            source.text = listOf(part, book.ui.settingsLabel.ifBlank { book.title })
                .filter { it.isNotBlank() }.joinToString(" · ")
            prev.text = if (currentPage == currentSong.page) "上一首" else "上一页"
            next.text = if (currentPage == currentSong.page + currentSong.pages - 1) "下一首" else "下一页"
            count.text = "${sheet.index + 1} / ${queue.plan.tracks.size} 首 ▾"
            count.contentDescription = "打开礼仪歌单，第 ${sheet.index + 1} 首"
            count.setOnClickListener {
                val choices = queue.labels()
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle(queue.plan.name)
                    .setSingleChoiceItems(choices, queue.starts.indexOf(queue.first(sheet.index))) { dialog, i ->
                        dialog.dismiss()
                        handler.removeCallbacks(turnRunnable)
                        turnTo(queue.starts[i])
                    }.show()
            }
        } else {
            count.text = pageCountText()
            // 顶部第二行给页码：书名在本书内重复且容易被截断，读者更关心翻到第几页。
            source.text = "第 " + pageCountText()
        }
        val suffix = if (sheet != null && currentSong.pages > 1)
            "  ${currentPage - currentSong.page + 1}/${currentSong.pages}" else ""
        findViewById<TextView>(R.id.reader_title).text = currentSong.title + suffix
        alignAnnotations()
        updateStar(currentSong)
        annotation.segmentMode = false
        annotation.onSegmentAdded = null
        annotation.isEnabled = annotating
        pager.isUserInputEnabled = scale <= MIN_SCALE
        annotation.bindPage("${currentSong.no}_${currentPage}", currentSong.no)
        if (dualPane) updateDualPane()
    }

    /** 某个物理页对应的印刷页码：优先按当前曲目的目录页码顺延，否则用书内页码表。 */
    private fun printedOf(page: Int): Int {
        return if (::currentSong.isInitialized &&
            page in currentSong.page until (currentSong.page + currentSong.pages)
        ) {
            currentSong.printedNumber() + (page - currentSong.page)
        } else {
            book.ui.printedPage(page)
        }
    }

    /** 页码显示书上印刷的页码（跨页歌本按页码表，其余按固定差值）。 */
    private fun pageCountText(): String {
        val last = book.ui.leftPages.lastOrNull { it > 0 }?.plus(1)
            ?: (book.pages + (book.ui.printedOffset ?: 0))
        val first = printedOf(currentPage)
        // 双栏一屏两页，页码也要报两页，否则排练时报页会错。
        if (dualPane && isLandscape()) {
            val second = printedOf((currentPage + 1).coerceAtMost(book.pages))
            val shown = if (second > first) "$first–$second" else "$first"
            return "$shown / $last 页"
        }
        return if (first <= 0) "书前 · $currentPage" else "$first / $last 页"
    }

    private val scaleListener = object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            // focusX/focusY 已是减去 page_holder padding 后的子 View 本地坐标系。
            setScaleAround(scale * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    }

    private val gestureListener = object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (!gesturesEnabled()) return false
            scale = MIN_SCALE
            panX = 0f
            panY = 0f
            applyTransform()
            Toast.makeText(this@ReaderActivity, R.string.zoom_reset, Toast.LENGTH_SHORT).show()
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (!gesturesEnabled() || isFinishing || isDestroyed) return false
            toggleChrome()
            return true
        }

        override fun onScroll(
            e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float
        ): Boolean {
            // 1 倍时横滑交给 ViewPager2 翻页；捏合过程中不同时平移，避免焦点漂移。
            if (annotating && e2.pointerCount < 2) return false
            if (scale <= MIN_SCALE || scaleDetector.isInProgress) return false
            panX -= distanceX
            panY -= distanceY
            applyTransform()
            return true
        }
    }

    private val gestureHost = object : TransformFrameLayout.GestureHost {
        override fun onHostTouchEvent(event: MotionEvent) {
            // 记录横滑位移，用于「> 40dp 即翻页」的判定（见 onPageScrollStateChanged）。
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y }
                MotionEvent.ACTION_UP -> { lastSwipeDx = event.x - downX; lastSwipeDy = event.y - downY }
            }
            if (annotation.segmentMode) return
            // MotionEvent 坐标相对 page_holder（含 12dp padding），子 View 原点在 padding 内，
            // 偏移后才能与 pivot=(0,0) 的变换公式保持一致。
            val shifted = MotionEvent.obtain(event)
            shifted.offsetLocation(-holder.paddingLeft.toFloat(), -holder.paddingTop.toFloat())
            scaleDetector.onTouchEvent(shifted)
            gestureDetector.onTouchEvent(shifted)
            shifted.recycle()
        }

        override fun shouldHostIntercept(event: MotionEvent): Boolean {
            if (annotation.segmentMode) return false
            if (annotating) return event.pointerCount >= 2
            // 双栏时禁用横滑翻页，只保留缩放/拖动。
            if (dualPane && isLandscape()) return event.pointerCount >= 2 || scale > MIN_SCALE
            // 已放大：完全接管，避免 ViewPager2 抢横向滑动。
            if (scale > MIN_SCALE) return true
            // 捏合进行中（第二指落下后）也接管；1 倍单指仍由 ViewPager2 翻页。
            if (scaleDetector.isInProgress) return true
            return event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount >= 2
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reader)

        intent.getStringExtra("plan")?.let { id ->
            val plan = LiturgyStore.load(this, id)
            if (plan == null) { message("歌单无法读取"); finish(); return }
            val queue = ReadingOrder(plan)
            if (queue.sheets.isEmpty()) { message("本机缺少歌单中的曲目"); finish(); return }
            order = queue
        }
        val initial = order?.first(intent.getIntExtra("track", 0))
        songIndex = savedInstanceState?.getInt(KEY_SONG_INDEX) ?: intent.getIntExtra("song_index", 0)
        song = order?.sheets?.get(initial ?: 0)?.song
            ?: SongRepository.allSongs.getOrElse(songIndex) { SongRepository.allSongs[0] }
        songIndex = SongRepository.allSongs.indexOf(song).coerceAtLeast(0)
        book = requireNotNull(SongRepository.bookOf(song))
        val favs = AnnotationStore.loadFavs(this)
        val notes = AnnotationStore.loadNotes(this)
        SongRepository.allSongs.forEach {
            it.fav = it.no in favs
            it.note = notes[it.no].orEmpty()
        }
        findViewById<View>(R.id.reader_root).keepScreenOn =
            getSharedPreferences("reading", 0).getBoolean("keep_on", true)
        saver.currentBitmap = { PageFragment.pageBitmap(this, book.pdfKey, currentPage) }
        findViewById<View>(R.id.save_page).setOnClickListener {
            saver.request(currentSong, book, currentPage)
        }
        findViewById<View>(R.id.join_plan).setOnClickListener { addToPlan(currentSong) }
        findViewById<View>(R.id.reader_heading).setOnClickListener {
            val sheet = order?.sheets?.get(pager.currentItem)
            val info = buildString {
                append(currentSong.sourceLabel())
                if (sheet != null) {
                    val plan = requireNotNull(order).plan
                    val part = plan.tracks[sheet.index].part
                    append("\n\n${plan.name} · 第 ${sheet.index + 1} 首")
                    if (part.isNotBlank()) append("\n$part")
                    append("\n本曲第 ${currentPage - currentSong.page + 1} / ${currentSong.pages} 页")
                }
            }
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(currentSong.title).setMessage(info)
                .setPositiveButton("加入歌单") { _, _ -> addToPlan(currentSong) }
                .setNegativeButton("关闭", null).show()
        }
        chromeHidden = savedInstanceState?.getBoolean("hidden") ?: isLandscape()
        // 单栏/双栏：用户手动选过就沿用，否则横屏默认双栏。
        dualChoice = if (readingPrefs.contains("dual_pane")) readingPrefs.getBoolean("dual_pane", false) else null
        dualPane = dualChoice ?: isLandscape()
        toolsVisible = savedInstanceState?.getBoolean("tools") ?: false

        // 进程重建时恢复缩放与平移状态。
        // 缩放比例按书记住，下次打开这本歌本沿用（进程重建时以 Bundle 为准）。
        scale = savedInstanceState?.getFloat(KEY_SCALE, MIN_SCALE)
            ?: readingPrefs.getFloat("zoom_${book.pdfKey}", MIN_SCALE).coerceIn(MIN_SCALE, MAX_SCALE)
        panX = savedInstanceState?.getFloat(KEY_PAN_X, 0f) ?: 0f
        panY = savedInstanceState?.getFloat(KEY_PAN_Y, 0f) ?: 0f
        // 首次进入且带着上次的放大倍数：布局完成后居中显示。
        centerPanOnLayout = savedInstanceState == null && scale > MIN_SCALE

        holder = findViewById(R.id.page_holder)
        pager = findViewById(R.id.page_pager)
        annotation = findViewById(R.id.annotation)
        topBar = findViewById(R.id.top_bar)
        bottomBar = findViewById(R.id.bottom_bar)
        val undo = findViewById<View>(R.id.undo)
        annotation.onUndoAvailable = { available ->
            undo.isEnabled = available
            undo.alpha = if (available) 1f else 0.4f
        }
        undo.setOnClickListener { annotation.undoStroke() }
        applyChrome()
        val pageCount = findViewById<TextView>(R.id.page_count)
        val annotateBtn = findViewById<TextView>(R.id.annotate)

        scaleDetector = ScaleGestureDetector(this, scaleListener).apply { isQuickScaleEnabled = false }
        gestureDetector = GestureDetector(this, gestureListener)
        holder.host = gestureHost
        applyTransform()

        annotation.visibility = View.VISIBLE
        annotation.isEnabled = false  // 常显笔迹/段落，默认不响应手写

        pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount() = sheetCount
            override fun createFragment(position: Int): Fragment {
                val source = order?.sheets?.get(position)?.source ?: book
                return PageFragment.create(source.pdfKey, physicalPageOf(position))
            }
        }
        var lastAnimatedPage = -1
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                bindSheet(position)
                // 只在页码真的变化时播翻页动画，避免单击/重绑定时误缩放。
                if (position != lastAnimatedPage) {
                    lastAnimatedPage = position
                    pager.post { animatePageIn(position) }
                    Motion.goldFlash(pageCount)
                }
            }
        })
        // 横滑超过 40dp 但系统回弹时，按滑动方向强制翻页。
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrollStateChanged(state: Int) {
                if (state == ViewPager2.SCROLL_STATE_DRAGGING) {
                    dragStartPage = pager.currentItem
                } else if (state == ViewPager2.SCROLL_STATE_IDLE && dragStartPage >= 0) {
                    val threshold = Motion.dp(pager, 40f)
                    val dx = lastSwipeDx
                    if (pager.currentItem == dragStartPage && scale <= MIN_SCALE && !annotating &&
                        !(dualPane && isLandscape()) &&
                        kotlin.math.abs(dx) > threshold && kotlin.math.abs(dx) > kotlin.math.abs(lastSwipeDy)) {
                        requestTurn(if (dx < 0) 1 else -1)
                    }
                    dragStartPage = -1
                }
            }
        })
        // 初始定位到被点开的歌的起始页；旋转重建时优先恢复上次的物理页位置与歌号。
        val restoredNo = savedInstanceState?.getString(KEY_CURRENT_SONG_NO)
        // 初始定位：上次的位置（Bundle）> 指定歌单页 > 从目录继续阅读的页码 > 歌的起始页。
        val resumePage = intent.getIntExtra("page", 0).takeIf { it > 0 }
        val safePos = (savedInstanceState?.getInt(KEY_PAGE)
            ?: initial
            ?: resumePage?.let { positionOf(it) }
            ?: positionOf(song.page)).coerceIn(0, sheetCount - 1)
        entrySong = book.songs.firstOrNull { it.no == restoredNo } ?: song
        bindSheet(safePos)
        pager.setCurrentItem(safePos, false)

        findViewById<View>(R.id.back).setOnClickListener { Motion.pop(this) }
        findViewById<View>(R.id.reader_catalog).setOnClickListener {
            CatalogSheet.show(this, book) { target ->
                val pos = positionOf(target.page)
                if (pos in 0 until sheetCount) {
                    pager.setCurrentItem(pos, false)
                } else {
                    // 歌单模式下这本书不在当前队列里，另开一个阅读页定位到该曲
                    startActivity(
                        Intent(this, ReaderActivity::class.java)
                            .putExtra("song_index", SongRepository.allSongs.indexOf(target))
                    )
                }
            }
        }
        val prevBtn = findViewById<View>(R.id.prev)
        val nextBtn = findViewById<View>(R.id.next)
        prevBtn.setOnClickListener { requestTurn(-1) }
        nextBtn.setOnClickListener { requestTurn(1) }
        findViewById<View>(R.id.tool_toggle).setOnClickListener {
            toolsVisible = !toolsVisible
            applyChrome()
        }
        findViewById<View>(R.id.zoom_in).setOnClickListener { zoomByStep(ZOOM_STEP) }
        findViewById<View>(R.id.zoom_out).setOnClickListener { zoomByStep(-ZOOM_STEP) }

        // 横屏双页切换：单页 ↔ 当前页+下一页并排。
        val dualBtn = findViewById<TextView>(R.id.dual_pane_toggle)
        dualBtn.setOnClickListener {
            dualPane = !dualPane
            dualChoice = dualPane
            readingPrefs.edit().putBoolean("dual_pane", dualPane).apply()
            updateDualPane()
        }
        // 双页合成图也要支持捏合缩放、拖动、双击复原。
        val dualView = findViewById<ImageView>(R.id.page_dual)
        dualView.setOnTouchListener { _, event ->
            if (annotation.segmentMode) return@setOnTouchListener false
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
            true
        }
        updateDualPane()

        // 横屏切换：动态设置方向，不改 AndroidManifest；文案随当前方向显示"要切换到的目标"。
        val orientationBtn = findViewById<TextView>(R.id.orientation_toggle)
        updateOrientationButton(orientationBtn)
        orientationBtn.setOnClickListener {
            requestedOrientation = if (isLandscape())
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }

        annotateBtn.setOnClickListener {
            annotating = !annotating
            annotation.segmentMode = false
            annotation.isEnabled = annotating
            annotateBtn.text = getString(if (annotating) R.string.annotate_on else R.string.annotate)
            styleChip(annotateBtn, annotating)
            toolsVisible = true
            applyChrome()
        }
        findViewById<View>(R.id.segment).setOnClickListener { showSegmentsDialog(pager, annotation) }
        val starBtn = findViewById<ImageView>(R.id.star)
        starBtn.setOnClickListener {
            currentSong.fav = !currentSong.fav
            AnnotationStore.saveFav(this, currentSong.no, currentSong.fav)
            updateStar(currentSong)
            Motion.haptic(starBtn)                 // 收藏轻震
            Motion.starBounce(starBtn, currentSong.fav)
            if (currentSong.fav) Motion.halo(starBtn)
        }
        findViewById<View>(R.id.note).setOnClickListener { showNoteDialog() }
        findViewById<View>(R.id.search_page).setOnClickListener { showSearchDialog() }

        // 横竖屏重建后视口尺寸可能变化，布局完成后按新尺寸重新钳制并施加变换。
        holder.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (centerPanOnLayout) {
                centerPanOnLayout = false
                // pivot 固定在 (0,0)：放大后把画面中心对回视口中心，避免只看到左上角。
                panX = -(scale - MIN_SCALE) * holder.width / 2f
                panY = -(scale - MIN_SCALE) * holder.height / 2f
            }
            applyTransform()
        }

        // 横屏内容延伸到摄像头挖孔区，左右补安全边距。
        applyCutoutInsets()
        maybeShowLandscapeHint()
    }

    /** 横屏时让内容进入挖孔区，再用左右安全边距避开摄像头（否则左侧留一条黑边）。 */
    private fun applyCutoutInsets() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val root = findViewById<View>(R.id.reader_root) ?: return
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val cut = insets.displayCutout
            val left = cut?.safeInsetLeft ?: 0
            val right = cut?.safeInsetRight ?: 0
            if (v.paddingLeft != left || v.paddingRight != right) v.setPadding(left, 0, right, 0)
            insets
        }
        root.requestApplyInsets()
    }

    /** 第一次横屏时提示一次：已经切到双栏，点屏幕可唤出工具栏。 */
    private fun maybeShowLandscapeHint() {
        if (!isLandscape()) return
        if (readingPrefs.getBoolean("hint_landscape", false)) return
        readingPrefs.edit().putBoolean("hint_landscape", true).apply()
        Toast.makeText(this, "已切到双栏 · 点屏幕可唤出工具栏", Toast.LENGTH_LONG).show()
    }

    /**
     * 旋转时 Activity 不重建（Manifest 用 configChanges 接管），因此歌曲/页/缩放/平移
     * 全部原样保留；只需按新视口尺寸重新钳制平移、应用变换并刷新横屏按钮文案。
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::holder.isInitialized) return
        val btn = findViewById<TextView>(R.id.orientation_toggle)
        if (btn != null) updateOrientationButton(btn)
        // 转屏时跟随方向：用户手动选过就沿用，否则横屏双栏、竖屏单栏。
        dualPane = dualChoice ?: isLandscape()
        updateDualPane()
        toolsVisible = annotating || annotation.segmentMode
        chromeHidden = isLandscape() && !toolsVisible
        applyChrome()
        maybeShowLandscapeHint()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("hidden", chromeHidden)
        outState.putBoolean("tools", toolsVisible)
        outState.putInt(KEY_SONG_INDEX, songIndex)
        outState.putInt(KEY_PAGE, if (::pager.isInitialized) pager.currentItem else 0)
        if (::currentSong.isInitialized) outState.putString(KEY_CURRENT_SONG_NO, currentSong.no)
        outState.putFloat(KEY_SCALE, scale)
        outState.putFloat(KEY_PAN_X, panX)
        outState.putFloat(KEY_PAN_Y, panY)
    }

    /** 退出时按书记住缩放与页码，下次打开这本歌本接着看。 */
    override fun onPause() {
        super.onPause()
        if (!::pager.isInitialized) return
        readingPrefs.edit()
            .putFloat("zoom_${book.pdfKey}", scale)
            .putInt("page_${book.pdfKey}", currentPage)
            .apply()
    }

    private fun alignAnnotations() {
        val image = PageFragment.pageBitmap(this, book.pdfKey, currentPage) ?: return
        annotation.alignToPage(image.width.toFloat() / image.height)
    }

    private fun updateStar(s: Song) {
        findViewById<ImageView>(R.id.star).showFavorite(s)
    }

    /** 返回时向右退出 250ms。 */
    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    /* ---------------- 轻点谱面：隐藏 / 恢复上下栏 ---------------- */

    private fun toggleChrome() {
        chromeHidden = !chromeHidden
        applyChrome()
    }

    override fun onDestroy() {
        handler.removeCallbacks(turnRunnable)
        super.onDestroy()
    }

    private fun animatePageIn(position: Int) {
        // 不播翻页动画：缩放/翻页都即时响应，避免视觉抖动。
    }

    /** 翻页按钮：轻震 + 累积目标，120ms 内连点只翻一次。双栏时一次翻两页。 */
    private fun requestTurn(delta: Int) {
        val step = if (dualPane && isLandscape()) 2 else 1
        val from = if (pendingTarget >= 0) pendingTarget else pager.currentItem
        pendingTarget = (from + delta * step).coerceIn(0, sheetCount - 1)
        Motion.haptic(if (delta > 0) findViewById(R.id.next) else findViewById(R.id.prev))
        handler.removeCallbacks(turnRunnable)
        handler.postDelayed(turnRunnable, 120)
    }

    private fun turnTo(target: Int) {
        pendingTarget = -1
        if (target == pager.currentItem) return
        fadeOutOldPage()
        pager.setCurrentItem(target, false)
    }

    /** 旧页缩小到 0.96 淡出 180ms（快照覆盖在 pager 上，不干扰缩放/平移变换）。 */
    private fun fadeOutOldPage() {
        val rv = pager.getChildAt(0) as? RecyclerView ?: return
        val old = rv.findViewHolderForAdapterPosition(pager.currentItem)?.itemView ?: return
        val bmp = Motion.snapshot(old) ?: return
        val snapshot = ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.FIT_XY
            pivotX = 0f
            pivotY = 0f
            scaleX = scale
            scaleY = scale
            translationX = panX
            translationY = panY
        }
        holder.addView(snapshot, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        snapshot.animate().alpha(0f).scaleX(scale * 0.96f).scaleY(scale * 0.96f)
            .setDuration(Motion.TURN).setInterpolator(Motion.EASE)
            .withEndAction { holder.removeView(snapshot) }.start()
    }

    private fun applyChrome() {
        val landscape = isLandscape()
        topBar.visibility = if (chromeHidden) View.GONE else View.VISIBLE
        bottomBar.visibility = topBar.visibility
        val bar = bottomBar as LinearLayout
        val tools = findViewById<View>(R.id.tools_row)
        val paging = findViewById<View>(R.id.paging_row)
        findViewById<ImageView>(R.id.tool_toggle).apply {
            visibility = if (annotating) View.GONE else View.VISIBLE
            contentDescription = getString(if (toolsVisible) R.string.hide_tools else R.string.show_tools)
            setBackgroundResource(if (toolsVisible) R.drawable.bg_tag_page else android.R.color.transparent)
        }
        tools.visibility = if (toolsVisible) View.VISIBLE else View.GONE
        findViewById<View>(R.id.join_plan).visibility = if (annotating) View.GONE else View.VISIBLE
        findViewById<View>(R.id.undo).visibility = if (annotating) View.VISIBLE else View.GONE
        findViewById<View>(R.id.segment).visibility = if (annotating) View.GONE else View.VISIBLE

        // 横屏把两行合并，给谱面留出更多高度。
        val screen = resources.configuration
        val compact = screen.screenWidthDp < 360 || (!landscape && screen.fontScale > 1.15f)
        for (id in listOf(R.id.back, R.id.search_page, R.id.star, R.id.note, R.id.save_page, R.id.tool_toggle)) {
            val button = findViewById<View>(id)
            val pad = Motion.dp(button, if (compact) 9f else 12f)
            button.layoutParams = button.layoutParams.apply { width = Motion.dp(button, 24f) + 2 * pad }
            button.setPadding(pad, 0, pad, 0)
        }
        val singleRow = landscape && screen.screenWidthDp >= 540
        val narrow = singleRow && toolsVisible && screen.screenWidthDp < 680
        for (id in listOf(R.id.prev, R.id.next)) {
            findViewById<TextView>(id).textSize = if (narrow) 13f else 15f
        }
        bar.orientation = if (singleRow) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val gap = (8 * resources.displayMetrics.density).toInt()
        for (row in listOf(tools, paging)) {
            val params = row.layoutParams as LinearLayout.LayoutParams
            params.width = if (singleRow) 0 else LinearLayout.LayoutParams.MATCH_PARENT
            params.weight = if (!singleRow) 0f else if (row === tools) 1.2f else 1f
            params.bottomMargin = if (row === tools && !singleRow) gap else 0
            params.marginEnd = if (row === tools && singleRow) gap else 0
            row.layoutParams = params
        }
    }

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun updateOrientationButton(button: TextView) {
        button.text = getString(
            if (isLandscape()) R.string.orientation_portrait else R.string.orientation_landscape
        )
    }

    /** 横屏双页：把当前页和下一页拼成一张图整体显示，缩放/大小天然一致。 */
    private fun updateDualPane() {
        val dual = findViewById<ImageView>(R.id.page_dual)
        val btn = findViewById<TextView>(R.id.dual_pane_toggle)
        val show = dualPane && isLandscape()
        btn.visibility = if (isLandscape()) View.VISIBLE else View.GONE
        btn.text = getString(if (dualPane) R.string.dual_pane_dual else R.string.dual_pane_single)
        dual.visibility = if (show) View.VISIBLE else View.GONE
        pager.visibility = if (show) View.GONE else View.VISIBLE
        // 双栏时隐藏 page_holder，page_dual 覆盖整个阅读区，不受工具栏影响。
        holder.visibility = if (show) View.GONE else View.VISIBLE
        // 双栏时工具栏悬浮在合成图上方，不挤压它；chromeHidden 只控制工具栏显隐，不影响合成图大小。
        if (show) {
            bottomBar.visibility = if (chromeHidden) View.GONE else View.VISIBLE
            topBar.visibility = if (chromeHidden) View.GONE else View.VISIBLE
        }
        if (show) {
            val pos = pager.currentItem
            val leftSource = order?.sheets?.get(pos)?.source ?: book
            val left = PageFragment.pageBitmap(this, leftSource.pdfKey, physicalPageOf(pos))
            val nextPos = pos + 1
            val right = if (nextPos < sheetCount) {
                val rightSource = order?.sheets?.get(nextPos)?.source ?: book
                PageFragment.pageBitmap(this, rightSource.pdfKey, physicalPageOf(nextPos))
            } else null
            dual.setImageBitmap(combinePages(left, right))
            dual.contentDescription = getString(R.string.score_page_description, physicalPageOf(pos))
        }
        // 单/双栏切换后页码跟着变：双栏要报两页，否则排练时报页会错。
        if (order == null) {
            findViewById<TextView>(R.id.page_count).text = pageCountText()
            findViewById<TextView>(R.id.reader_book).text = "第 " + pageCountText()
        }
    }

    /** 把两页横向拼成一张等高图：按各自高度等比缩放到同一高度，再并排。 */
    private fun combinePages(left: Bitmap?, right: Bitmap?): Bitmap? {
        if (left == null && right == null) return null
        val height = maxOf(left?.height ?: 0, right?.height ?: 0).coerceAtLeast(1)
        fun scaled(b: Bitmap?): Bitmap? = b?.let {
            val w = (it.width.toFloat() * height / it.height).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(it, w, height, true)
        }
        val l = scaled(left)
        val r = scaled(right)
        val totalW = (l?.width ?: 0) + (r?.width ?: 0)
        val out = Bitmap.createBitmap(totalW.coerceAtLeast(1), height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        l?.let { canvas.drawBitmap(it, 0f, 0f, paint) }
        r?.let { canvas.drawBitmap(it, (l?.width ?: 0).toFloat(), 0f, paint) }
        return out
    }

    /**
     * pager 与 annotation 施加完全相同的 View 级变换。
     * 系统会把触摸坐标按逆矩阵还原到 View 本地坐标系，因此 AnnotationView 收到的
     * event.x/y 仍是原始像素，旧笔迹（如 key 2001_24）无需迁移即可继续命中。
     */
    private fun applyTransform() {
        if (!::pager.isInitialized || !::annotation.isInitialized || !::holder.isInitialized) return
        clampPan()
        listOf<View>(pager, annotation).forEach { view ->
            view.pivotX = 0f
            view.pivotY = 0f
            view.scaleX = scale
            view.scaleY = scale
            view.translationX = panX
            view.translationY = panY
        }
        // 放大后彻底关闭 ViewPager2 自身横向滑动，全部拖动由 gestureHost 接管；
        // 1 倍时恢复原生横滑翻页。
        pager.isUserInputEnabled = scale <= MIN_SCALE
        // 双页合成图也跟随同一缩放/平移，保证整体一致；不带动画，即时响应。
        val dual = findViewById<ImageView>(R.id.page_dual)
        if (dual.visibility == View.VISIBLE) {
            dual.animate().cancel()
            dual.pivotX = 0f
            dual.pivotY = 0f
            // 直接设置属性并关闭动画，避免系统默认的缩放过渡。
            dual.setScaleX(scale)
            dual.setScaleY(scale)
            dual.translationX = panX
            dual.translationY = panY
            dual.animate().setDuration(0)
        }
    }

    /**
     * 把平移量限制在 [viewportW * (1 - scale), 0] 内：
     * 放大后的内容始终完整覆盖可视区（不会拖出空白），同时放大区域的每个角落都可达。
     * pivot=(0,0) 下内容占据 [panX, panX + viewportW * scale]，故该区间正是"无空隙"条件。
     */
    private fun clampPan() {
        // 布局完成前尺寸为 0，此时跳过，避免把恢复出来的 pan 误清零。
        if (holder.width <= 0 || holder.height <= 0) return
        val viewW = (holder.width - holder.paddingLeft - holder.paddingRight).coerceAtLeast(1)
        val viewH = (holder.height - holder.paddingTop - holder.paddingBottom).coerceAtLeast(1)
        panX = panX.coerceIn(viewW * (1f - scale), 0f)
        panY = panY.coerceIn(viewH * (1f - scale), 0f)
    }

    /**
     * 以 (focusX, focusY) 为不动点缩放：变换前后该点对应的内容坐标保持一致。
     * parentX = panX + localX * scale（pivot=0），故
     * panNew = focus - (focus - panOld) * (scaleNew / scaleOld)。
     */
    private fun setScaleAround(target: Float, focusX: Float, focusY: Float) {
        val next = target.coerceIn(MIN_SCALE, MAX_SCALE)
        if (next == scale) return
        val ratio = next / scale
        panX = focusX - (focusX - panX) * ratio
        panY = focusY - (focusY - panY) * ratio
        scale = next
        applyTransform()
    }

    /** 按钮缩放：以页面可视区中心为焦点，步长与旧版一致。 */
    private fun zoomByStep(delta: Float) {
        val centerX = holder.width / 2f - holder.paddingLeft
        val centerY = holder.height / 2f - holder.paddingTop
        setScaleAround(scale + delta, centerX, centerY)
    }

    /** 段落标签：列出已有段落（点一条可跳转或删除）；新增则点谱面位置并命名 */
    private fun showSegmentsDialog(pager: ViewPager2, annotation: AnnotationView) {
        val owner = currentSong
        val segs = AnnotationStore.loadSegments(this, owner.no).filter { it.label.isNotEmpty() }
        val names = segs.mapIndexed { i, s -> "${i + 1}. ${s.label}（第 ${book.ui.printedPage(s.page)} 页）" }.toMutableList()
        names.add("＋ 新增段落（点谱面选位置）")

        val items = names.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("段落标记 · ${owner.title}")
            .setItems(items) { _, which ->
                if (which < segs.size) {
                    // 段落页是物理页，直接换算成整本书 pager 的 position。
                    val target = positionOf(segs[which].page)
                    AlertDialog.Builder(this)
                        .setTitle(segs[which].label)
                        .setItems(arrayOf("跳到这一页", "删除这个段落")) { _, action ->
                            if (action == 0) {
                                if (target in 0 until sheetCount) pager.setCurrentItem(target, false)
                                else Toast.makeText(this, "该段落页超出范围", Toast.LENGTH_SHORT).show()
                            } else {
                                AnnotationStore.deleteSegment(this, owner.no, which)
                                annotation.bindPage("${owner.no}_${physicalPageOf(pager.currentItem)}", owner.no)
                                Toast.makeText(this, "已删除段落：${segs[which].label}", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                } else {
                    val page = physicalPageOf(pager.currentItem)
                    annotation.bindPage("${owner.no}_$page", owner.no)
                    annotation.visibility = View.VISIBLE
                    annotation.isEnabled = true
                    annotation.segmentMode = true
                    pager.isUserInputEnabled = false
                    annotation.onSegmentAdded = { x, y ->
                        annotation.segmentMode = false
                        annotation.isEnabled = annotating
                        pager.isUserInputEnabled = scale <= MIN_SCALE
                        promptSegmentName(x, y, page, owner.no, annotation)
                    }
                    Toast.makeText(this, "点谱面上的位置放段落标记", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("清除本曲段落") { _, _ ->
                if (segs.isNotEmpty()) {
                    AlertDialog.Builder(this).setTitle("清除本曲的全部段落标记？")
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton("清除") { _, _ ->
                            AnnotationStore.clearSegments(this, owner.no)
                            annotation.bindPage("${owner.no}_${physicalPageOf(pager.currentItem)}", owner.no)
                            message("已清除本曲段落")
                        }.show()
                } else message("本曲暂无段落标记")
            }
            .show()
    }

    private fun promptSegmentName(x: Float, y: Float, page: Int, songNo: String, annotation: AnnotationView) {
        val input = EditText(this).apply {
            hint = "段落名，如：副歌 / 第二段"
            setTextColor(ContextCompat.getColor(context, R.color.ink))
            val side = Motion.dp(this, 20f)
            val vertical = Motion.dp(this, 12f)
            setPadding(side, vertical, side, vertical)
        }
        AlertDialog.Builder(this)
            .setTitle("标记段落")
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val label = input.text.toString().trim()
                if (label.isNotEmpty()) {
                    AnnotationStore.saveSegment(this, songNo,
                        AnnotationStore.Segment(label, x, y, page))
                    annotation.bindPage("${songNo}_${page}", songNo)
                    Toast.makeText(this, "已保存段落：$label", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    /** 工具 chip 的激活/常态样式：背景 + 文字色同时切换，兼顾状态可见与对比度 */
    private fun styleChip(btn: TextView, active: Boolean) {
        btn.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip)
        btn.setTextColor(ContextCompat.getColor(this,
            if (active) R.color.on_primary else R.color.chip_text))
    }

    /** 阅读页统一入口：输入纯数字按页码跳转，输入文字按歌名搜索。 */
    private fun showSearchDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.reader_search_hint)
            setSingleLine()
            setTextColor(ContextCompat.getColor(context, R.color.ink))
            val side = Motion.dp(this, 20f)
            val vertical = Motion.dp(this, 12f)
            setPadding(side, vertical, side, vertical)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.reader_search_title)
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.search, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val query = input.text.toString().trim()
                if (query.isEmpty()) {
                    input.error = getString(R.string.reader_search_empty)
                    return@setOnClickListener
                }
                dialog.dismiss()
                performSearch(query)
            }
        }
        dialog.show()
        input.requestFocus()
        dialog.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        )
    }

    private fun performSearch(query: String) {
        val page = query.toIntOrNull()
        if (page != null && page > 0) {
            jumpToPage(page)
            return
        }
        val queue = order
        if (queue != null) {
            val matches = queue.plan.tracks.withIndex()
                .filter { (_, track) ->
                    track.title.contains(query, ignoreCase = true) || track.no.contains(query)
                }
                .take(30)
                .toList()
            if (matches.isEmpty()) {
                message(getString(R.string.reader_search_no_result))
                return
            }
            val labels = matches.map { (index, track) -> "${index + 1}. ${track.title}" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.reader_search_result, matches.size))
                .setItems(labels) { _, which ->
                    turnTo(queue.first(matches[which].index))
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        val matches = book.songs.searchSongs(query).take(30)
        if (matches.isEmpty()) {
            message(getString(R.string.reader_search_no_result))
            return
        }
        val labels = matches.map { "${it.printedNumber()} · ${it.title}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.reader_search_result, matches.size))
            .setItems(labels) { _, which ->
                val target = positionOf(matches[which].page)
                if (target >= 0) turnTo(target)
                else message(getString(R.string.reader_search_out_of_plan))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun jumpToPage(printed: Int) {
        val queue = order
        if (queue != null) {
            val trackIndex = queue.sheets[pager.currentItem].index
            val target = queue.sheets.indexOfFirst {
                it.index == trackIndex && book.ui.printedPage(it.page) == printed
            }
            if (target >= 0) turnTo(target)
            else message(getString(R.string.reader_page_out_of_plan))
            return
        }
        val physical = physicalPageForPrinted(printed)
        if (physical != null) {
            turnTo(positionOf(physical))
            return
        }
        if (printed in 1..book.pages) {
            turnTo(positionOf(printed))
            return
        }
        message(getString(R.string.reader_page_out_of_range, book.pages))
    }

    /** 书上印刷页码 → 物理页；跨页/分卷歌本可能有多页对应同一印刷页，取第一页。 */
    private fun physicalPageForPrinted(printed: Int): Int? {
        for (page in 1..book.pages) {
            if (book.ui.printedPage(page) == printed) return page
        }
        return null
    }

    private fun showNoteDialog() {
        val owner = currentSong
        val input = EditText(this).apply {
            hint = getString(R.string.note_hint)
            setText(owner.note)
            setTextColor(ContextCompat.getColor(context, R.color.ink))
            val side = Motion.dp(this, 20f)
            val vertical = Motion.dp(this, 12f)
            setPadding(side, vertical, side, vertical)
        }
        AlertDialog.Builder(this)
            .setTitle("排练笔记 · ${owner.title}")
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                owner.note = input.text.toString()
                AnnotationStore.saveNote(this, owner.no, owner.note)
                Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
            }
            .show()
    }
}

/**
 * 从 assets 读取内置的 WebP 页图。
 * 依据设备堆内存限制缓存的总字节数。
 */
class PageFragment : Fragment(R.layout.item_page) {

    companion object {
        fun create(pdfKey: String, page: Int) = PageFragment().apply {
            arguments = Bundle().apply { putString("book", pdfKey); putInt("page", page) }
        }
        private val budget = minOf(Runtime.getRuntime().maxMemory() / 5, 72L * 1024 * 1024).toInt()
        private val cache = object : LruCache<String, Bitmap>(budget) {
            override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
        }

        fun pageBitmap(context: Context, pdfKey: String, pageNo: Int): Bitmap? {
            val key = "%s_%04d".format(java.util.Locale.ROOT, pdfKey, pageNo)
            cache.get(key)?.let { return it }
            // 优先读取已安装的歌本包（filesDir/books/<bookId>/），缺失或解码失败时回退内置 assets。
            val installed = File(context.filesDir, "books/$pdfKey/$key.webp")
            if (installed.isFile) {
                BitmapFactory.decodeFile(installed.absolutePath)?.let {
                    cache.put(key, it)
                    return it
                }
            }
            return try {
                context.assets.open("scores/$pdfKey/$key.webp").use { input ->
                    BitmapFactory.decodeStream(input)?.also { cache.put(key, it) }
                }
            } catch (e: java.io.IOException) {
                null
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val pdfKey = requireNotNull(requireArguments().getString("book"))
        val pageNo = requireArguments().getInt("page")
        val image = view.findViewById<ImageView>(R.id.page_image)
        val bmp = pageBitmap(requireContext(), pdfKey, pageNo)
        if (bmp != null) {
            image.setImageBitmap(bmp)
            image.contentDescription = getString(R.string.score_page_description, pageNo)
        } else {
            image.visibility = View.GONE
            view.findViewById<TextView>(R.id.page_error).apply {
                text = getString(R.string.score_page_missing, pageNo)
                visibility = View.VISIBLE
            }
        }
    }
}
