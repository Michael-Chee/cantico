package com.choir.songbook

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/** 歌页手写标注层：按「歌曲编号_页码」分别保存，退出后再进来仍在。 */
class AnnotationView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class Stroke(val color: Int, val path: Path, val points: MutableList<Pair<Float, Float>>)

    private val strokes = mutableListOf<Stroke>()
    private var segments = listOf<AnnotationStore.Segment>()
    var pageKey: String = ""
    var songNo: String = ""
    var penColor: Int = Color.parseColor("#C0524B")
    var segmentMode = false
    var onSegmentAdded: ((Float, Float) -> Unit)? = null

    private val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2E7D5B")
    }
    private val segTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 28f
        textAlign = Paint.Align.CENTER
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    var onUndoAvailable: ((Boolean) -> Unit)? = null
    private var imageAspect = 1f
    private var inkScale = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    // 沿用原竖屏展开工具栏时的像素坐标，按 fitCenter 映射到当前谱图。
    fun alignToPage(aspect: Float) {
        imageAspect = aspect
        updateMapping()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        flush()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateMapping()
    }

    private fun updateMapping() {
        if (width == 0 || height == 0) return
        val root = rootView.findViewById<View>(R.id.reader_root) ?: return
        val density = resources.displayMetrics.density
        val inset = 24f * density
        val referenceWidth = minOf(root.width, root.height) - inset
        // 原标题栏 56dp、底栏 134dp、外侧上下边距共 24dp。
        val referenceHeight = maxOf(root.width, root.height) - (56 + 134 + 24) * density
        fun fittedWidth(w: Float, h: Float) =
            minOf(w - inset, (h - inset) * imageAspect).coerceAtLeast(1f)
        inkScale = fittedWidth(width.toFloat(), height.toFloat()) /
            fittedWidth(referenceWidth, referenceHeight)
        offsetX = (width - referenceWidth * inkScale) / 2f
        offsetY = (height - referenceHeight * inkScale) / 2f
    }

    private var current: Stroke? = null

    /** 切页时调用：载入该页已存笔迹 */
    fun bindPage(key: String, no: String) {
        flush()
        current = null
        pageKey = key
        songNo = no
        strokes.clear()
        AnnotationStore.loadStrokes(context, key).forEach { dto ->
            val path = Path()
            dto.points.forEachIndexed { i, (x, y) ->
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            strokes.add(Stroke(dto.color, path, dto.points.toMutableList()))
        }
        val page = key.substringAfterLast('_').toIntOrNull() ?: -1
        onUndoAvailable?.invoke(strokes.isNotEmpty())
        segments = AnnotationStore.loadSegments(context, no).filter { it.page == page && it.label.isNotEmpty() }
        invalidate()
    }

    private val persistHandler = Handler(Looper.getMainLooper())
    private val persistRunnable = Runnable { writeNow() }

    /** 抬笔后延迟合并写盘，避免连续书写时每次抬笔都同步写整个 JSON。 */
    fun persist() {
        onUndoAvailable?.invoke(strokes.isNotEmpty())
        persistHandler.removeCallbacks(persistRunnable)
        persistHandler.postDelayed(persistRunnable, 250)
    }

    /** 切页/离开前立即落盘，保证延迟窗口内的笔迹不丢。 */
    fun flush() {
        persistHandler.removeCallbacks(persistRunnable)
        writeNow()
    }

    private fun writeNow() {
        if (pageKey.isEmpty()) return
        val list = strokes.map { AnnotationStore.StrokeDto(it.color, it.points.toList()) }
        AnnotationStore.saveStrokes(context, pageKey, list)
    }

    fun undoStroke() {
        if (strokes.isEmpty()) return
        strokes.removeAt(strokes.lastIndex)
        persist()
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val x = (event.x - offsetX) / inkScale
        val y = (event.y - offsetY) / inkScale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (segmentMode) {
                    onSegmentAdded?.invoke(x, y)
                    return true
                }
                current = Stroke(penColor, Path().apply { moveTo(x, y) }, mutableListOf(x to y))
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val stroke = current ?: return true
                if (stroke.points.last() != (x to y)) {
                    stroke.path.lineTo(x, y)
                    stroke.points.add(x to y)
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    current = null
                    if (stroke.points.size > 1) {
                        strokes.add(stroke)
                        persist()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> current = null
        }
        invalidate()
        return true
    }

    private fun drawStroke(canvas: Canvas, stroke: Stroke) {
        paint.color = stroke.color
        canvas.drawPath(stroke.path, paint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(inkScale, inkScale)
        strokes.forEach { drawStroke(canvas, it) }
        current?.let { drawStroke(canvas, it) }
        segments.forEach { seg ->
            canvas.drawCircle(seg.x, seg.y, 32f, segPaint)
            canvas.drawText(seg.label.take(2), seg.x, seg.y + 10f, segTextPaint)
        }
        canvas.restore()
    }

    fun clearCurrentPage() {
        strokes.clear()
        invalidate()
        persist()
    }
}
