package com.gridline.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.gridline.app.course.Course
import com.gridline.app.course.Lesson
import com.gridline.app.course.Progress
import com.gridline.app.score.TaskType
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** The learning path: unit banners and a zigzag of round lesson buttons. */
class CourseMapView(context: Context) : View(context) {
    var onLesson: ((Lesson) -> Unit)? = null
    var onLocked: (() -> Unit)? = null

    private val dp = resources.displayMetrics.density
    private var progress = Progress(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Pal.heavy }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()

    private class Node(val lesson: Lesson, val unitColor: Int, var x: Float = 0f, var y: Float = 0f)
    private class Banner(val number: Int, val title: String, val sub: String, val color: Int, var top: Float = 0f)

    private val nodes = ArrayList<Node>()
    private val banners = ArrayList<Banner>()
    private val bannerH get() = 104 * dp
    private val nodeGap get() = 118 * dp
    private val radius get() = 38 * dp
    private val lipH get() = 7 * dp
    private var pressed: Node? = null
    private var currentY = 0f

    init {
        for (u in Course.units) {
            banners.add(Banner(u.number, u.title, u.subtitle, u.color))
            for (l in u.lessons) nodes.add(Node(l, u.color))
        }
    }

    fun refresh() {
        progress = Progress(context)
        requestLayout()
        invalidate()
    }

    /** Y of the lesson to continue, so the screen can scroll to it. */
    fun currentNodeY(): Float = currentY

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        var y = 24 * dp
        val cx = w / 2f
        val offsets = floatArrayOf(0f, -0.55f, -0.9f, -0.55f, 0f, 0.55f, 0.9f, 0.55f)
        var i = 0
        val cur = progress.current()
        for (b in banners) {
            b.top = y
            y += bannerH + 56 * dp
            val unitNodes = nodes.filter { n -> Course.units[b.number - 1].lessons.contains(n.lesson) }
            for ((k, n) in unitNodes.withIndex()) {
                // Room above the current lesson for its START bubble.
                if (n.lesson.id == cur && k > 0) y += 70 * dp
                n.x = cx + offsets[i % offsets.size] * min(100 * dp, w * 0.2f)
                n.y = y
                if (n.lesson.id == cur) currentY = y
                y += nodeGap
                i++
            }
            y += 16 * dp
        }
        y += 60 * dp
        setMeasuredDimension(w, y.toInt())
    }

    override fun onDraw(c: Canvas) {
        val side = 20 * dp
        val w = width.toFloat()
        val maxW = min(w - 2 * side, 640 * dp)
        val left = (w - maxW) / 2
        for (b in banners) {
            rect.set(left, b.top + 5 * dp, left + maxW, b.top + bannerH + 5 * dp)
            paint.color = Pal.lip(b.color)
            c.drawRoundRect(rect, 18 * dp, 18 * dp, paint)
            rect.offset(0f, -5 * dp)
            paint.color = b.color
            c.drawRoundRect(rect, 18 * dp, 18 * dp, paint)
            text.color = 0xCCFFFFFF.toInt(); text.textSize = 14 * dp
            c.drawText("UNIT ${b.number}", left + 22 * dp, b.top + 32 * dp, text)
            text.color = Pal.WHITE; text.textSize = 24 * dp
            c.drawText(b.title, left + 22 * dp, b.top + 62 * dp, text)
            text.textSize = 15 * dp; text.typeface = Pal.bold
            c.drawText(b.sub, left + 22 * dp, b.top + 86 * dp, text)
            text.typeface = Pal.heavy
        }
        val cur = progress.current()
        val t = System.currentTimeMillis()
        for (n in nodes) {
            val done = progress.done(n.lesson.id)
            val isCur = n.lesson.id == cur
            val face = when {
                done -> Pal.GOLD
                isCur -> n.unitColor
                else -> Pal.GREY
            }
            val down = pressed === n
            val r = radius
            paint.color = Pal.lip(face)
            rect.set(n.x - r, n.y - r + lipH, n.x + r, n.y + r + lipH)
            c.drawOval(rect, paint)
            val press = if (down) lipH else 0f
            paint.color = face
            rect.set(n.x - r, n.y - r + press, n.x + r, n.y + r + press)
            c.drawOval(rect, paint)
            // A soft highlight on the top-left.
            paint.color = 0x33FFFFFF
            rect.set(n.x - r * 0.62f, n.y - r * 0.72f + press, n.x - r * 0.05f, n.y - r * 0.38f + press)
            c.drawOval(rect, paint)
            drawIcon(c, n, n.x, n.y + press, if (done || isCur) Pal.WHITE else 0xFFAFAFAF.toInt())

            text.textSize = 15 * dp
            text.color = if (done || isCur) Pal.TEXT else Pal.MUTED
            val tw = text.measureText(n.lesson.title)
            c.drawText(n.lesson.title, n.x - tw / 2, n.y + r + lipH + 22 * dp, text)
            if (done) {
                val stars = progress.stars(n.lesson.id)
                val s = "★".repeat(stars) + "☆".repeat(3 - stars)
                text.color = Pal.GOLD; text.textSize = 14 * dp
                val sw = text.measureText(s)
                c.drawText(s, n.x - sw / 2, n.y + r + lipH + 40 * dp, text)
            }
            if (isCur) drawStartBubble(c, n, t)
        }
        if (cur != null) postInvalidateDelayed(16)
    }

    private fun drawStartBubble(c: Canvas, n: Node, t: Long) {
        val bob = (sin(t / 260.0) * 4 * dp).toFloat()
        val label = "START"
        text.textSize = 16 * dp
        val tw = text.measureText(label)
        val bw = tw + 32 * dp
        val bh = 40 * dp
        val bx = n.x - bw / 2
        val by = n.y - radius - bh - 18 * dp + bob
        rect.set(bx, by, bx + bw, by + bh)
        paint.color = Pal.BORDER
        rect.inset(-2 * dp, -2 * dp)
        c.drawRoundRect(rect, 12 * dp, 12 * dp, paint)
        rect.inset(2 * dp, 2 * dp)
        paint.color = Pal.WHITE
        c.drawRoundRect(rect, 12 * dp, 12 * dp, paint)
        path.reset()
        path.moveTo(n.x - 9 * dp, by + bh - 1)
        path.lineTo(n.x, by + bh + 10 * dp)
        path.lineTo(n.x + 9 * dp, by + bh - 1)
        path.close()
        c.drawPath(path, paint)
        text.color = n.unitColor
        c.drawText(label, n.x - tw / 2, by + bh / 2 + 6 * dp, text)
    }

    private fun drawIcon(c: Canvas, n: Node, x: Float, y: Float, color: Int) {
        icon.color = color
        icon.strokeWidth = 4.5f * dp
        val s = 14 * dp
        if (!progress.unlocked(n.lesson.id)) {
            // Padlock.
            paint.color = color
            rect.set(x - s * 0.75f, y - s * 0.1f, x + s * 0.75f, y + s * 0.95f)
            c.drawRoundRect(rect, 4 * dp, 4 * dp, paint)
            rect.set(x - s * 0.48f, y - s * 0.85f, x + s * 0.48f, y + s * 0.3f)
            c.drawArc(rect, 180f, 180f, false, icon)
            return
        }
        when (n.lesson.exercises.first().task) {
            TaskType.LINE -> c.drawLine(x - s, y + s * 0.7f, x + s, y - s * 0.7f, icon)
            TaskType.PARALLEL -> {
                c.drawLine(x - s, y + s * 0.1f, x + s * 0.4f, y - s * 0.9f, icon)
                c.drawLine(x - s * 0.4f, y + s * 0.9f, x + s, y - s * 0.1f, icon)
            }
            TaskType.CIRCLE -> c.drawCircle(x, y, s, icon)
            TaskType.ELLIPSE -> {
                c.save(); c.rotate(-25f, x, y)
                c.drawOval(x - s * 1.1f, y - s * 0.6f, x + s * 1.1f, y + s * 0.6f, icon)
                c.restore()
            }
            TaskType.RAYS -> {
                c.drawLine(x - s, y - s, x + s * 0.8f, y, icon)
                c.drawLine(x - s, y + s, x + s * 0.8f, y, icon)
                c.drawLine(x - s, y, x + s * 0.8f, y, icon)
            }
            TaskType.BOX -> {
                icon.strokeWidth = 3.5f * dp
                c.drawLine(x, y - s * 0.2f, x, y + s, icon)
                c.drawLine(x, y - s * 0.2f, x - s, y - s * 0.6f, icon)
                c.drawLine(x, y - s * 0.2f, x + s, y - s * 0.6f, icon)
                c.drawLine(x - s, y - s * 0.6f, x - s, y + s * 0.6f, icon)
                c.drawLine(x + s, y - s * 0.6f, x + s, y + s * 0.6f, icon)
                c.drawLine(x, y + s, x - s, y + s * 0.6f, icon)
                c.drawLine(x, y + s, x + s, y + s * 0.6f, icon)
                c.drawLine(x - s, y - s * 0.6f, x, y - s, icon)
                c.drawLine(x + s, y - s * 0.6f, x, y - s, icon)
            }
        }
    }

    private fun hit(x: Float, y: Float) = nodes.firstOrNull { hypot(it.x - x, it.y - y) < radius + 10 * dp }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = hit(e.x, e.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressed != null && hit(e.x, e.y) !== pressed) { pressed = null; invalidate() }
            }
            MotionEvent.ACTION_UP -> {
                val n = pressed
                pressed = null
                invalidate()
                if (n != null && hit(e.x, e.y) === n) {
                    if (progress.unlocked(n.lesson.id)) onLesson?.invoke(n.lesson) else onLocked?.invoke()
                }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
        }
        return true
    }
}
