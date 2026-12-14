package com.choir.songbook

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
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
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2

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
        private const val MAX_SCALE = 3f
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
    /** 统一作用于 pager 与 annotation 的缩放倍数（1f~3f）。 */
    private var scale = MIN_SCALE
    /** 统一作用于 pager 与 annotation 的平移量，pivot 固定为 (0,0)。 */
    private var panX = 0f
    private var panY = 0f
    private var annotating = false
    /** 从目录点进（或旋转恢复）时精确指定的歌曲与其起始页；仅用于"进入时的那一页"。 */
    private var entrySong: Song? = null
    private var entryPos = -1

    private var toolsVisible = false
    private lateinit var topBar: View
    private lateinit var bottomBar: View

    /** 竖屏下轻点谱面中部后，上下栏滑出隐藏；再点恢复。 */
    private var chromeHidden = false
    private val dotDrawable = GradientDrawable().apply { shape = GradientDrawable.OVAL }
    private var dotShown = false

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

    /** pager 的 position 直接对应整本书的物理页（position 0 = 第 1 页）。 */
    private fun physicalPageOf(position: Int) = position + 1
    private fun positionOf(physicalPage: Int) = physicalPage - 1

    /** 页码显示书上印刷的页码（跨页歌本按页码表，其余按固定差值）。 */
    private fun pageCountText(): String {
        val last = book.ui.leftPages.lastOrNull { it > 0 }?.plus(1)
            ?: (book.pages + (book.ui.printedOffset ?: 0))
        return "${book.ui.printedPage(currentPage)} / $last 页"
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

        songIndex = savedInstanceState?.getInt(KEY_SONG_INDEX)
            ?: intent.getIntExtra("song_index", 0)
        song = SongRepository.allSongs.getOrElse(songIndex) { SongRepository.allSongs[0] }
        songIndex = SongRepository.allSongs.indexOf(song).coerceAtLeast(0)
        book = SongRepository.bookOf(song) ?: SongRepository.books[0]

        // 横竖屏切换会重建 Activity，恢复缩放与平移状态。
        scale = savedInstanceState?.getFloat(KEY_SCALE, MIN_SCALE) ?: MIN_SCALE
        panX = savedInstanceState?.getFloat(KEY_PAN_X, 0f) ?: 0f
        panY = savedInstanceState?.getFloat(KEY_PAN_Y, 0f) ?: 0f

        // 从本地恢复笔记和收藏
        val savedNote = AnnotationStore.loadNote(this, song.no)
        if (savedNote.isNotEmpty()) song.note = savedNote

        findViewById<TextView>(R.id.reader_title).text = song.title
        findViewById<TextView>(R.id.reader_book).text = book.title
        findViewById<TextView>(R.id.star).text = if (song.fav) "★" else "☆"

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

        // 整本书连续页：pager 每页 = 一个物理页，可在书内跨歌自由翻页。
        pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount() = book.pages
            override fun createFragment(position: Int): Fragment =
                PageFragment(book.pdfKey, physicalPageOf(position))
        }
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                annotation.segmentMode = false
                annotation.isEnabled = annotating
                currentPage = physicalPageOf(position)
                alignAnnotations()
                // 进入时的那一页用目录点选的精确歌名；翻进别的新页才按物理页反推。
                currentSong = if (entrySong?.let { currentPage in it.page until (it.page + it.pages) } == true)
                    entrySong!! else songAtPage(currentPage)
                pageCount.text = pageCountText()
                findViewById<TextView>(R.id.reader_title).text = currentSong.title
                updateStar(currentSong)
                annotation.bindPage("${currentSong.no}_${currentPage}", currentSong.no)
                // 翻页：新页从 1.03 缩到 1 淡入 180ms；页码胶囊闪一次淡金。
                val pos = position
                pager.post { animatePageIn(pos) }
                Motion.goldFlash(pageCount)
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
                        kotlin.math.abs(dx) > threshold && kotlin.math.abs(dx) > kotlin.math.abs(lastSwipeDy)) {
                        requestTurn(if (dx < 0) 1 else -1)
                    }
                    dragStartPage = -1
                }
            }
        })
        // 初始定位到被点开的歌的起始页；旋转重建时优先恢复上次的物理页位置与歌号。
        val restoredNo = savedInstanceState?.getString(KEY_CURRENT_SONG_NO)
        val restoredPos = savedInstanceState?.getInt(KEY_PAGE)
            ?: positionOf(song.page)
        val safePos = restoredPos.coerceIn(0, book.pages - 1)
        currentPage = physicalPageOf(safePos)
        alignAnnotations()
        // 从目录点进：song 就是 intent 指定的那一首，名字与目录完全一致；
        // 旋转恢复：优先用保存的当前歌号，保证标题不跳变。
        val exact = if (restoredNo != null)
            book.songs.firstOrNull { it.no == restoredNo } ?: song
        else song
        entrySong = exact
        entryPos = safePos
        currentSong = exact
        pageCount.text = pageCountText()
        findViewById<TextView>(R.id.reader_title).text = currentSong.title
        updateStar(currentSong)
        annotation.bindPage("${currentSong.no}_${currentPage}", currentSong.no)
        pager.setCurrentItem(safePos, false)

        findViewById<View>(R.id.back).setOnClickListener { Motion.pop(this) }
        Motion.pressBind(findViewById(R.id.back), 0.9f) { Motion.pop(this) }
        val prevBtn = findViewById<View>(R.id.prev)
        val nextBtn = findViewById<View>(R.id.next)
        Motion.pressBind(prevBtn, 0.97f) { requestTurn(-1) }
        Motion.pressBind(nextBtn, 0.97f) { requestTurn(1) }
        findViewById<View>(R.id.zoom_in).setOnClickListener { zoomByStep(ZOOM_STEP) }
        findViewById<View>(R.id.zoom_out).setOnClickListener { zoomByStep(-ZOOM_STEP) }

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
        val starBtn = findViewById<TextView>(R.id.star)
        starBtn.setOnClickListener {
            currentSong.fav = !currentSong.fav
            AnnotationStore.saveFav(this, currentSong.no, currentSong.fav)
            updateStar(currentSong)
            Motion.haptic(starBtn)                 // 收藏轻震
            Motion.starBounce(starBtn, currentSong.fav)
            if (currentSong.fav) Motion.halo(starBtn)
        }
        findViewById<View>(R.id.note).setOnClickListener { showNoteDialog() }

        // 横竖屏重建后视口尺寸可能变化，布局完成后按新尺寸重新钳制并施加变换。
        holder.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyTransform() }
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
        toolsVisible = annotating || annotation.segmentMode
        applyChrome()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SONG_INDEX, songIndex)
        outState.putInt(KEY_PAGE, if (::pager.isInitialized) pager.currentItem else 0)
        if (::currentSong.isInitialized) outState.putString(KEY_CURRENT_SONG_NO, currentSong.no)
        outState.putFloat(KEY_SCALE, scale)
        outState.putFloat(KEY_PAN_X, panX)
        outState.putFloat(KEY_PAN_Y, panY)
    }

    private fun alignAnnotations() {
        val image = PageFragment.pageBitmap(this, book.pdfKey, currentPage) ?: return
        annotation.alignToPage(image.width.toFloat() / image.height)
    }

    private fun updateStar(s: Song) {
        val star = findViewById<TextView>(R.id.star)
        star.text = if (s.fav) "★" else "☆"
        star.setTextColor(ContextCompat.getColor(this, if (s.fav) R.color.gold_dark else R.color.star_idle))
    }

    /** 返回时向右退出 250ms。 */
    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    /* ---------------- 轻点谱面：隐藏 / 恢复上下栏 ---------------- */

    private fun toggleChrome() {
        if (isLandscape()) {                      // 横屏沿用原有逻辑：隐藏工具行即收起上下栏
            toolsVisible = !toolsVisible
            applyChrome()
            return
        }
        if (chromeHidden) {                       // 再点：恢复上下栏与工具行
            chromeHidden = false
            toolsVisible = true
            applyChrome()
        } else if (!toolsVisible && !annotating) {
            toolsVisible = true                   // 首次轻点：先显示工具行
            applyChrome()
        } else {
            chromeHidden = true                   // 再点：上下栏 200ms 滑出，底部留 6px 淡灰圆点
            applyChrome()
        }
    }

    private fun animatePageIn(position: Int) {
        val rv = pager.getChildAt(0) as? RecyclerView ?: return
        val pageView = rv.findViewHolderForAdapterPosition(position)?.itemView ?: return
        pageView.animate().cancel()
        pageView.scaleX = 1.03f
        pageView.scaleY = 1.03f
        pageView.alpha = 0f
        pageView.animate().scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(Motion.TURN).setInterpolator(Motion.EASE).start()
    }

    /** 翻页按钮：轻震 + 累积目标，120ms 内连点只翻一次。 */
    private fun requestTurn(delta: Int) {
        val from = if (pendingTarget >= 0) pendingTarget else pager.currentItem
        pendingTarget = (from + delta).coerceIn(0, book.pages - 1)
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

    /** 竖屏上下栏：隐藏时 200ms 滑出并留 6px 淡灰圆点，恢复时滑回。 */
    private fun applySlideChrome() {
        val hidden = chromeHidden
        val topShift = if (hidden) -topBar.height.toFloat() else 0f
        val bottomShift = if (hidden) bottomBar.height.toFloat() else 0f
        topBar.animate().translationY(topShift).alpha(if (hidden) 0f else 1f)
            .setDuration(Motion.FADE).setInterpolator(Motion.EASE).start()
        bottomBar.animate().translationY(bottomShift).alpha(if (hidden) 0f else 1f)
            .setDuration(Motion.FADE).setInterpolator(Motion.EASE).start()
        setDot(hidden)
    }

    private fun setDot(show: Boolean) {
        val root = findViewById<View>(R.id.reader_root)
        val r = Motion.dp(root, 3f)
        if (show && !dotShown) {
            dotDrawable.setColor(ContextCompat.getColor(this, R.color.dot_grey))
            val cx = root.width / 2f
            val cy = root.height - Motion.dp(root, 10f) - r
            dotDrawable.setBounds((cx - r).toInt(), cy.toInt(), (cx + r).toInt(), (cy + r).toInt())
            dotDrawable.alpha = 0
            root.overlay.add(dotDrawable)
            dotShown = true
            android.animation.ValueAnimator.ofInt(0, 255).apply {
                duration = Motion.FADE
                addUpdateListener { dotDrawable.alpha = it.animatedValue as Int }
                start()
            }
        } else if (!show && dotShown) {
            dotShown = false
            android.animation.ValueAnimator.ofInt(dotDrawable.alpha, 0).apply {
                duration = Motion.FADE
                addUpdateListener { dotDrawable.alpha = it.animatedValue as Int }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) { root.overlay.remove(dotDrawable) }
                })
                start()
            }
        }
    }

    private fun applyChrome() {
        val landscape = isLandscape()
        val barsVisible = !landscape || toolsVisible
        topBar.visibility = if (barsVisible) View.VISIBLE else View.GONE
        bottomBar.visibility = topBar.visibility
        if (!landscape && ::topBar.isInitialized && topBar.height > 0) {
            applySlideChrome()
        } else if (landscape) {
            // 横屏沿用上下栏显隐；清掉竖屏滑出时留下的位移与圆点。
            chromeHidden = false
            topBar.animate().cancel(); bottomBar.animate().cancel()
            topBar.translationY = 0f; bottomBar.translationY = 0f
            topBar.alpha = 1f; bottomBar.alpha = 1f
            setDot(false)
        }
        val bar = bottomBar as LinearLayout
        val tools = findViewById<View>(R.id.tools_row)
        val paging = findViewById<View>(R.id.paging_row)
        tools.visibility = if (toolsVisible) View.VISIBLE else View.GONE
        findViewById<View>(R.id.undo).visibility = if (annotating) View.VISIBLE else View.GONE
        findViewById<View>(R.id.segment).visibility = if (annotating) View.GONE else View.VISIBLE

        // 横屏把两行合并，给谱面留出更多高度。
        val singleRow = landscape && resources.configuration.screenWidthDp >= 600
        bar.orientation = if (singleRow) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val gap = (8 * resources.displayMetrics.density).toInt()
        for (row in listOf(tools, paging)) {
            val params = row.layoutParams as LinearLayout.LayoutParams
            params.width = if (singleRow) 0 else LinearLayout.LayoutParams.MATCH_PARENT
            params.weight = if (singleRow) 1f else 0f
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
        val names = segs.mapIndexed { i, s -> "${i + 1}. ${s.label}（第 ${s.page} 页）" }.toMutableList()
        names.add("＋ 新增段落（点谱面选位置）")

        val items: Array<CharSequence> = names.map { it as CharSequence }.toTypedArray()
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
                                if (target in 0 until book.pages) pager.currentItem = target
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
                    annotation.onSegmentAdded = { x, y ->
                        annotation.segmentMode = false
                        annotation.isEnabled = annotating
                        promptSegmentName(x, y, page, owner.no, annotation)
                    }
                    Toast.makeText(this, "点谱面上的位置放段落标记", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("清除本曲段落") { _, _ ->
                AnnotationStore.clearSegments(this, owner.no)
                annotation.bindPage("${owner.no}_${physicalPageOf(pager.currentItem)}", owner.no)
                Toast.makeText(this, "已清除本曲全部段落", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun promptSegmentName(x: Float, y: Float, page: Int, songNo: String, annotation: AnnotationView) {
        val input = EditText(this).apply {
            hint = "段落名，如：副歌 / 第二段"
            setTextColor(ContextCompat.getColor(context, R.color.ink))
            setPadding(48, 32, 48, 32)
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

    private fun showNoteDialog() {
        val owner = currentSong
        val input = EditText(this).apply {
            hint = getString(R.string.note_hint)
            setText(owner.note)
            setTextColor(ContextCompat.getColor(context, R.color.ink))
            setPadding(48, 32, 48, 32)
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
 * 进程级 LRU 缓存，最多保留 12 张（约 150MB 上限），翻页不重复解码。
 */
class PageFragment(private val pdfKey: String, private val pageNo: Int) : Fragment(R.layout.item_page) {

    companion object {
        // 单张长边 1600px 的 ARGB 位图约 9MB，缓存 12 张约 108MB
        private const val CACHE_ENTRIES = 12
        private val cache = object : LruCache<String, Bitmap>(CACHE_ENTRIES) {
            override fun sizeOf(key: String, value: Bitmap): Int = 1
        }

        fun pageBitmap(context: Context, pdfKey: String, pageNo: Int): Bitmap? {
            val key = "%s_%04d".format(java.util.Locale.ROOT, pdfKey, pageNo)
            cache.get(key)?.let { return it }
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
