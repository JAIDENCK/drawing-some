package com.gridline.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import java.util.Random

/** A short burst of falling paper bits. */
class Confetti(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val n = 70
    private val x = FloatArray(n); private val y = FloatArray(n)
    private val vx = FloatArray(n); private val vy = FloatArray(n)
    private val rot = FloatArray(n); private val vr = FloatArray(n)
    private val col = IntArray(n)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var start = 0L
    private var last = 0L
    private val colors = intArrayOf(Pal.GREEN, Pal.BLUE, Pal.ORANGE, Pal.PURPLE, Pal.RED, Pal.GOLD)

    fun burst() {
        val r = Random()
        for (i in 0 until n) {
            x[i] = width * (0.2f + 0.6f * r.nextFloat()); y[i] = height * 0.35f
            vx[i] = (r.nextFloat() - 0.5f) * 900 * dp / 3
            vy[i] = -(300 + r.nextFloat() * 500) * dp / 3
            rot[i] = r.nextFloat() * 360; vr[i] = (r.nextFloat() - 0.5f) * 720
            col[i] = colors[i % colors.size]
        }
        start = System.currentTimeMillis(); last = start
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (start == 0L) return
        val now = System.currentTimeMillis()
        val dt = (now - last) / 1000f
        last = now
        val age = (now - start) / 1000f
        if (age > 3f) return
        for (i in 0 until n) {
            vy[i] += 900 * dp / 3 * dt
            x[i] += vx[i] * dt; y[i] += vy[i] * dt; rot[i] += vr[i] * dt
            paint.color = col[i]
            paint.alpha = (255 * (1 - (age / 3f))).toInt().coerceIn(0, 255)
            c.save()
            c.rotate(rot[i], x[i], y[i])
            c.drawRect(x[i] - 4 * dp, y[i] - 2.5f * dp, x[i] + 4 * dp, y[i] + 2.5f * dp, paint)
            c.restore()
        }
        postInvalidateOnAnimation()
    }
}
