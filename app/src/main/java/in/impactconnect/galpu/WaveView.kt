package `in`.impactconnect.galpu

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View

/** Simple live waveform: bars follow the real microphone level while listening. */
class WaveView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    private val bars = FloatArray(32)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        val tv = TypedValue()
        c.theme.resolveAttribute(com.google.android.material.R.attr.colorPrimary, tv, true)
        paint.color = tv.data
    }

    /** level 0..1, pushed about 12 times a second. */
    fun push(level: Float) {
        System.arraycopy(bars, 1, bars, 0, bars.size - 1)
        bars[bars.size - 1] = level.coerceIn(0.04f, 1f)
        postInvalidateOnAnimation()
    }

    fun clear() { bars.fill(0f); invalidate() }

    override fun onDraw(cv: Canvas) {
        val n = bars.size
        val slot = width.toFloat() / n
        val bw = slot * 0.55f
        for (i in 0 until n) {
            val h = maxOf(bars[i] * height, if (bars[i] > 0f) 6f else 0f)
            val cx = slot * i + slot / 2
            rect.set(cx - bw / 2, (height - h) / 2, cx + bw / 2, (height + h) / 2)
            cv.drawRoundRect(rect, bw / 2, bw / 2, paint)
        }
    }
}
