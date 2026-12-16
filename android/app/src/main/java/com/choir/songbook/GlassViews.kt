package com.choir.songbook

import android.content.Context
import android.graphics.*
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils

/** A diffuse sky, with a short staff confined to the header. */
class Daylight(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sky = arrayListOf<Shader>()
    private val staff = Path()
    private val dp = resources.displayMetrics.density

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        sky.clear()
        fun glow(x: Float, y: Float, r: Float, color: Int) {
            sky.add(RadialGradient(x, y, r, color, color and 0xFFFFFF, Shader.TileMode.CLAMP))
        }
        glow(w * .12f, 65*dp, 255*dp, 0xA997E6D2.toInt())
        glow(w * .95f, 80*dp, 197*dp, 0xADD0E3FF.toInt())
        glow(w * .96f, h * .53f, 211*dp, 0x6AFADDA4)
        glow(w * .12f, h * .9f, 250*dp, 0x79A2DAD7)
        sky.add(LinearGradient(0f,0f,0f,35*dp,0xffe4f3f0.toInt(),0x00E4F3F0,Shader.TileMode.CLAMP))
        staff.reset()
        staff.moveTo(-201f,24f)
        staff.cubicTo(-122f,87f,-70f,-16f,8f,13f)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xfff1f6f5.toInt())
        brush.style = Paint.Style.FILL
        brush.alpha = 255
        sky.forEach { brush.shader = it; canvas.drawPaint(brush) }
        brush.shader = null
        if (tag != "music") return
        canvas.save()
        canvas.translate(width.toFloat(),0f)
        canvas.scale(dp,dp)
        brush.style = Paint.Style.STROKE
        brush.strokeWidth = 1.1f
        brush.shader = LinearGradient(-180f,0f,0f,0f,0x0005685A,0x5005685A,Shader.TileMode.CLAMP)
        repeat(5) { canvas.drawPath(staff,brush); canvas.translate(0f,5f) }
        brush.shader = null
        brush.color = 0x88006857.toInt()
        brush.style = Paint.Style.FILL
        canvas.drawOval(-88f,11f,-78f,18f,brush)
        canvas.drawOval(-60f,1f,-50f,8f,brush)
        brush.strokeWidth = 1.8f
        canvas.drawLine(-79f,14f,-79f,-6f,brush)
        canvas.drawLine(-51f,4f,-51f,-16f,brush)
        brush.strokeWidth = 4f
        canvas.drawLine(-80f,-5f,-50f,-15f,brush)
        canvas.restore()
    }
}

/** Record the scrolling content once, then blur just the bounds behind the dock.
 * No bitmap reads, screenshots, or effects on labels or sheet music. */
class FrostStage(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    private var frost: FrostLayer? = null
    var dock: View? = null

    override fun dispatchDraw(canvas: Canvas) {
        val bar = dock
        if (Build.VERSION.SDK_INT < 31 || !canvas.isHardwareAccelerated ||
            bar == null || !bar.isShown || bar.width == 0 || width == 0 || height == 0) {
            super.dispatchDraw(canvas)
            return
        }
        val layer = frost ?: FrostLayer(resources.displayMetrics.density).also { frost = it }
        val content = layer.content
        content.setPosition(0,0,width,height)
        val recording = content.beginRecording()
        try { super.dispatchDraw(recording) } finally { content.endRecording() }
        canvas.drawRenderNode(content)
        layer.drawGlass(canvas, bar)
    }

    @RequiresApi(31)
    private class FrostLayer(dp: Float) {
        val content = RenderNode("page")
        private val mask = Path()
        private val blur = RenderNode("frost").apply {
            setRenderEffect(RenderEffect.createBlurEffect(14*dp,14*dp,Shader.TileMode.CLAMP))
        }
        fun drawGlass(canvas: Canvas, bar: View) {
            blur.setPosition(bar.left,bar.top,bar.right,bar.bottom)
            val c = blur.beginRecording()
            c.translate(-bar.left.toFloat(),-bar.top.toFloat())
            c.drawRenderNode(content)
            blur.endRecording()
            mask.reset()
            val r = bar.height / 2f
            mask.addRoundRect(bar.left.toFloat(),bar.top.toFloat(),bar.right.toFloat(),bar.bottom.toFloat(),r,r,Path.Direction.CW)
            canvas.save()
            canvas.clipPath(mask)
            canvas.drawRenderNode(blur)
            canvas.restore()
        }
    }
}

/** Cloth binding, gold foil details and spine, scaled to the available bounds. */
class HymnalCover(context: Context, attrs: AttributeSet) : androidx.appcompat.widget.AppCompatTextView(context, attrs) {
    private val paintCover = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spine = LinearGradient(0f,0f,9f,0f,intArrayOf(0x44000000,0x22FFFFFF,0x30000000,0x00FFFFFF),null,Shader.TileMode.CLAMP)
    private val landscape = Path()
    private var cloth: Shader? = null
    fun bind(book: Book) {
        val base = book.ui.coverColor
        text = book.ui.coverText
        cloth = LinearGradient(0f,0f,58f,76f,ColorUtils.blendARGB(base,Color.WHITE,.12f),
            ColorUtils.blendARGB(base,Color.BLACK,.20f),Shader.TileMode.CLAMP)
        landscape.reset()
        val lift = (book.id.hashCode() and 7).toFloat()
        repeat(4) { i ->
            val y = 63f + i*2.6f
            landscape.moveTo(2f,y)
            landscape.cubicTo(24f,y-17+lift,36f,y+5,56f,y-9+lift)
        }
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.scale(width/58f,height/76f)
        val p = paintCover
        p.style = Paint.Style.FILL
        p.alpha = 255
        p.shader = cloth
        canvas.drawRoundRect(0f,0f,58f,76f,6f,6f,p)
        p.shader = spine
        canvas.drawRoundRect(0f,0f,58f,76f,6f,6f,p)
        p.shader = null
        p.color = 0xFFFBE3A2.toInt()
        canvas.drawCircle(31f,11f,2.1f,p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = .65f
        p.color = 0x8FFFF1C4.toInt()
        canvas.drawLine(11f,11f,25f,11f,p)
        canvas.drawLine(37f,11f,51f,11f,p)
        canvas.drawPath(landscape,p)
        canvas.restore()
        super.onDraw(canvas)
    }
}

fun ImageView.showFavorite(song: Song) {
    setImageResource(if (song.fav) R.drawable.ic_starred else R.drawable.ic_fav)
    contentDescription = context.getString(if (song.fav) R.string.remove_favorite else R.string.add_favorite, song.title)
}
