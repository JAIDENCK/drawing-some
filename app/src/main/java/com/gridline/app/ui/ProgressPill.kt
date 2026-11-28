package com.gridline.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator

/** Lesson progress: a fat grey track with a green fill and a highlight streak. */
class ProgressPill(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var shown = 0f
    private var target = 0f
    private var animStart = 0L
    private var from = 0f
    private val interp = DecelerateInterpolator()

    fun setProgress(p: Float) {
        from = shown
        target = p.coerceIn(0f, 1f)
        animStart = System.currentTimeMillis()
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (16 * dp).toInt())
    }

    override fun onDraw(c: Canvas) {
        val t = ((System.currentTimeMillis() - animStart) / 400f).coerceIn(0f, 1f)
        shown = from + (target - from) * interp.getInterpolation(t)
        val h = height.toFloat()
        paint.color = Pal.GREY
        r.set(0f, 0f, width.toFloat(), h)
        c.drawRoundRect(r, h / 2, h / 2, paint)
        if (shown > 0.001f) {
            val w = (width * shown).coerceAtLeast(h)
            paint.color = Pal.GREEN
            r.set(0f, 0f, w, h)
            c.drawRoundRect(r, h / 2, h / 2, paint)
            paint.color = 0x55FFFFFF
            r.set(h / 2, h * 0.22f, w - h / 2, h * 0.42f)
            if (r.width() > 0) c.drawRoundRect(r, h * 0.1f, h * 0.1f, paint)
        }
        if (t < 1f) postInvalidateOnAnimation()
    }
}
