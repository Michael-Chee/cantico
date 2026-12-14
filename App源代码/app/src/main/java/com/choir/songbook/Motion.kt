package com.choir.songbook

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 「轻玻璃」交互动态的唯一入口。
 * 时长三档：按压 100ms / 浮现隐藏 200ms / 页面转场 250ms（翻页 180ms），曲线统一 ease-out。
 */
object Motion {
    const val PRESS = 100L
    const val FADE = 200L
    const val PAGE = 250L
    const val TURN = 180L
    val EASE = DecelerateInterpolator(1.5f)

    fun dp(v: View, d: Float): Int = (d * v.resources.displayMetrics.density + 0.5f).toInt()

    /** 触觉：收藏、切 Tab、翻页统一轻震。 */
    fun haptic(v: View) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
                       else HapticFeedbackConstants.VIRTUAL_KEY
        v.performHapticFeedback(constant)
    }

    /**
     * 按压缩放，松手回弹（100ms）后再执行 [onTap]，避免缩放与页面转场叠加。
     * 按下/抬起均由本监听消费，不再触发 View 自身的点击；仍保留 setOnClickListener 供无障碍使用。
     * 手指移动超过系统触摸阈值（如滑动列表）时取消，松手不触发点击。
     */
    fun pressBind(v: View, scale: Float = 0.98f, onTap: (() -> Unit)? = null) {
        val slop = ViewConfiguration.get(v.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var cancelled = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; cancelled = false
                    v.animate().scaleX(scale).scaleY(scale).setDuration(PRESS).setInterpolator(EASE).start()
                }
                MotionEvent.ACTION_MOVE -> if (!cancelled && hypot(e.x - downX, e.y - downY) > slop) {
                    cancelled = true
                    v.animate().scaleX(1f).scaleY(1f).setDuration(PRESS).setInterpolator(EASE).start()
                }
                MotionEvent.ACTION_UP -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(PRESS).setInterpolator(EASE)
                        .withEndAction { if (!cancelled) onTap?.invoke() }.start()
                    return@setOnTouchListener true
                }
                MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f)
                    .setDuration(PRESS).setInterpolator(EASE).start()
            }
            true
        }
    }

    /** 逐项淡入并上移 [riseDp]：仅前 [maxCount] 项做动画，每项间隔 [step] ms。 */
    fun staggerIn(v: View, index: Int, step: Long, duration: Long, riseDp: Float, maxCount: Int = Int.MAX_VALUE) {
        if (index >= maxCount) return
        v.animate().cancel()
        v.alpha = 0f
        v.translationY = dp(v, riseDp).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(duration).setStartDelay(index * step)
            .setInterpolator(EASE).start()
    }

    /** 整体淡入（设置卡片、歌夹空状态）。 */
    fun fadeIn(v: View, duration: Long = FADE, delay: Long = 0L) {
        v.animate().cancel()
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(duration).setStartDelay(delay).setInterpolator(EASE).start()
    }

    /** 收藏星：0.7 → 1.18 → 1.0 弹跳 250ms；取消收藏反向缩小淡出。调用前已切换文字与颜色。 */
    fun starBounce(star: View, fav: Boolean) {
        star.animate().cancel()
        val keys = if (fav) floatArrayOf(0.7f, 1.18f, 1f) else floatArrayOf(1f, 1.18f, 0.7f)
        val sx = ObjectAnimator.ofFloat(star, View.SCALE_X, *keys)
        val sy = ObjectAnimator.ofFloat(star, View.SCALE_Y, *keys)
        val set = android.animation.AnimatorSet().apply {
            duration = 250
            interpolator = LinearInterpolator()
            playTogether(sx, sy)
        }
        if (!fav) {
            val alphaOut = ObjectAnimator.ofFloat(star, View.ALPHA, 1f, 0.35f).setDuration(250)
            set.playTogether(alphaOut)
            set.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    star.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(PRESS).setInterpolator(EASE).start()
                }
            })
        }
        set.start()
    }

    /** 从星中心扩散一圈淡金光晕 400ms。 */
    fun halo(anchor: View) {
        val drawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(anchor.context, R.color.gold_glow))
        }
        val overlay = anchor.overlay
        val cx = anchor.width / 2f
        val cy = anchor.height / 2f
        val maxR = dp(anchor, 30f)
        overlay.add(drawable)
        ValueAnimator.ofFloat(0.15f, 1f).apply {
            duration = 400
            interpolator = EASE
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                val r = maxR * t
                drawable.setBounds((cx - r).roundToInt(), (cy - r).roundToInt(), (cx + r).roundToInt(), (cy + r).roundToInt())
                drawable.alpha = ((1f - t) * 255).roundToInt()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { overlay.remove(drawable) }
            })
            start()
        }
    }

    /** 页码胶囊翻页时闪一次淡金（300ms 渐隐）。 */
    fun goldFlash(pill: TextView) {
        val fg = ContextCompat.getDrawable(pill.context, R.drawable.bg_page_pill_gold) ?: return
        pill.foreground = fg
        fg.alpha = 170
        ValueAnimator.ofInt(170, 0).apply {
            duration = 300
            interpolator = EASE
            addUpdateListener { fg.alpha = it.animatedValue as Int }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { pill.foreground = null }
            })
            start()
        }
    }

    /** 页面推入：新页从右 250ms，旧页原地不动。 */
    fun push(a: Activity, intent: Intent) {
        a.startActivity(intent)
        a.overridePendingTransition(R.anim.slide_in_right, R.anim.slide_hold)
    }

    /** 页面返回：当前页向右退出 250ms。 */
    fun pop(a: Activity) {
        a.finish()
        a.overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    /** View 快照，用于翻页时旧页缩小淡出。 */
    fun snapshot(v: View): Bitmap? = try {
        val b = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        b
    } catch (e: Throwable) {
        null
    }
}
