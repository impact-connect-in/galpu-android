package `in`.impactconnect.galpu

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View

/** Three bouncing dots shown while Galpu is thinking. */
class DotsView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var anim: ValueAnimator? = null

    init {
        val tv = TypedValue()
        c.theme.resolveAttribute(com.google.android.material.R.attr.colorPrimary, tv, true)
        paint.color = tv.data
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 3f).apply {
            duration = 900; repeatCount = ValueAnimator.INFINITE
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(cv: Canvas) {
        val r = height / 4f
        for (i in 0 until 3) {
            val d = ((phase - i + 3) % 3) / 3f
            val a = 0.35f + 0.65f * (1f - Math.abs(d - 0.15f).coerceAtMost(0.5f) * 2f).coerceIn(0f, 1f)
            paint.alpha = (a * 255).toInt()
            cv.drawCircle(width * (0.2f + 0.3f * i), height / 2f - (if (a > 0.8f) r * 0.4f else 0f), r, paint)
        }
    }
}
