package com.gridline.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.widget.TextView

/** A thick rounded button with a darker lip underneath that it presses into. */
class ChunkyButton(context: Context, attrs: AttributeSet? = null) : TextView(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val lipH = 4 * dp
    private val radius = 16 * dp
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var down = false

    var face = Pal.GREEN
        set(v) { field = v; invalidate() }
    var lip = Pal.GREEN_LIP
        set(v) { field = v; invalidate() }
    /** Outline for white buttons. */
    var outline = false
        set(v) { field = v; invalidate() }
    private var normalText = Pal.WHITE

    init {
        gravity = Gravity.CENTER
        typeface = Pal.heavy
        textSize = 17f
        isAllCaps = true
        letterSpacing = 0.05f
        setTextColor(Pal.WHITE)
        minHeight = (52 * dp).toInt()
        setPadding((20 * dp).toInt(), 0, (20 * dp).toInt(), lipH.toInt())
        isClickable = true
        isFocusable = true
        background = null
    }

    fun style(face: Int, textColor: Int = Pal.WHITE) {
        this.face = face
        this.lip = Pal.lip(face)
        outline = face == Pal.WHITE
        normalText = textColor
        setTextColor(if (isEnabled) textColor else Pal.MUTED)
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        setTextColor(if (enabled) normalText else Pal.MUTED)
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = true; invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { down = false; invalidate() }
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(c: Canvas) {
        val f = if (isEnabled) face else Pal.GREY
        val l = if (isEnabled) lip else Pal.GREY_LIP
        val press = if (down) lipH else 0f
        rect.set(0f, lipH, width.toFloat(), height.toFloat())
        paint.style = Paint.Style.FILL
        paint.color = l
        c.drawRoundRect(rect, radius, radius, paint)
        rect.set(0f, press, width.toFloat(), height - lipH + press)
        paint.color = f
        c.drawRoundRect(rect, radius, radius, paint)
        if (outline) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * dp
            paint.color = Pal.BORDER
            rect.inset(dp, dp)
            c.drawRoundRect(rect, radius, radius, paint)
        }
        c.save()
        c.translate(0f, press)
        super.onDraw(c)
        c.restore()
    }
}
