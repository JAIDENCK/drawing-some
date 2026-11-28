package com.gridline.app.lesson

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.gridline.app.course.ExerciseSpec
import com.gridline.app.ink.Pen
import com.gridline.app.score.Guides
import com.gridline.app.score.Pt
import com.gridline.app.score.Seg
import com.gridline.app.score.TaskType
import com.gridline.app.ui.Pal
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The lesson drawing surface: white page, faint dot grid, guides, your raw
 * strokes, and a looping demo that shows how to draw the exercise until the
 * pen touches down.
 */
class LessonCanvas(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    interface Listener {
        fun onPenDown()
        fun onStrokeDone(strokeCount: Int)
        fun onReady(w: Int, h: Int)
    }

    var listener: Listener? = null
    var penOnly = true

    private val dp = resources.displayMetrics.density
    private var spec: ExerciseSpec? = null
    var guides = Guides()
        private set

    /** Every stroke back to back, with stroke start indices, as raw samples. */
    val points = ArrayList<Pt>()
    val breaks = ArrayList<Int>()
    private var pointer = -1
    private var drawing = false
    var locked = false
    /** After scoring: show the correct answer in green. */
    var reveal = false
        set(v) { field = v; invalidate() }

    // ---- paints ---------------------------------------------------------
    private fun stroke(c: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = w * dp; color = c
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE3E3E3.toInt() }
    private val guidePaint = stroke(0xFFC9C9C9.toInt(), 3f).apply { pathEffect = DashPathEffect(floatArrayOf(10 * dp, 8 * dp), 0f) }
    private val refPaint = stroke(0xFFBDBDBD.toInt(), 5f)
    private val rayPaint = stroke(0xFFE2E2E2.toInt(), 1.5f)
    private val horizonPaint = stroke(0xFFCFCFCF.toInt(), 2f)
    private val givenPaint = stroke(Pal.TEXT, 3.5f)
    private val inkPaint = stroke(Pal.INK, 3.5f)
    private val answerPaint = stroke(Pal.GREEN, 3.5f).apply { alpha = 200 }
    private val demoPaint = stroke(Pal.BLUE, 4.5f)
    private val ghostPaint = stroke(Pal.BLUE, 2f).apply { alpha = 120 }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.TEXT }
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.BLUE }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.BLUE; textSize = 14 * dp; typeface = Pal.heavy }
    private val vpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.ORANGE; textSize = 13 * dp; typeface = Pal.heavy }
    private val path = Path()

    // ---- demo -----------------------------------------------------------
    private val demo = Demo()
    var demoOn = false
        private set

    fun load(s: ExerciseSpec, g: Guides) {
        spec = s
        guides = g
        points.clear(); breaks.clear()
        reveal = false
        locked = false
        demo.build(s, g, dp)
        startDemo()
    }

    fun startDemo() {
        demoOn = true
        demo.start = SystemClock.uptimeMillis()
        invalidate()
    }

    fun stopDemo() {
        demoOn = false
        invalidate()
    }

    fun undoStroke(): Boolean {
        if (breaks.isEmpty() || locked) return false
        val from = breaks.removeAt(breaks.size - 1)
        while (points.size > from) points.removeAt(points.size - 1)
        invalidate()
        return true
    }

    val strokeCount: Int get() = breaks.size

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w > 0 && h > 0) listener?.onReady(w, h)
    }

    // ---- input ----------------------------------------------------------

    private fun accepts(tool: Int) = Pen.isStylus(tool) || tool == MotionEvent.TOOL_TYPE_MOUSE || !penOnly

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (locked) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                if (!drawing && accepts(e.getToolType(i))) {
                    if (spec?.multiStroke == false) { points.clear(); breaks.clear() }
                    pointer = e.getPointerId(i)
                    drawing = true
                    requestUnbufferedDispatch(e)
                    breaks.add(points.size)
                    add(e, i, -1)
                    if (demoOn) stopDemo()
                    listener?.onPenDown()
                    invalidate()
                }
            }
            MotionEvent.ACTION_MOVE -> if (drawing) {
                val i = e.findPointerIndex(pointer)
                if (i >= 0) {
                    for (hh in 0 until e.historySize) add(e, i, hh)
                    add(e, i, -1)
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val i = e.actionIndex
                if (drawing && e.getPointerId(i) == pointer) {
                    add(e, i, -1)
                    drawing = false
                    pointer = -1
                    if ((e.flags and MotionEvent.FLAG_CANCELED) != 0) {
                        undoStroke()
                    } else {
                        listener?.onStrokeDone(breaks.size)
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_CANCEL -> if (drawing) {
                drawing = false
                pointer = -1
                undoStroke()
            }
        }
        return true
    }

    private fun add(e: MotionEvent, i: Int, hh: Int) {
        val x = if (hh < 0) e.getX(i) else e.getHistoricalX(i, hh)
        val y = if (hh < 0) e.getY(i) else e.getHistoricalY(i, hh)
        val t = if (hh < 0) e.eventTime else e.getHistoricalEventTime(hh)
        val p = if (hh < 0) e.getPressure(i) else e.getHistoricalPressure(i, hh)
        val last = points.lastOrNull()
        if (last != null && points.size > (breaks.lastOrNull() ?: 0) && last.x == x && last.y == y) return
        points.add(Pt(x, y, t, p))
    }

    // ---- drawing ----------------------------------------------------------

    override fun onDraw(c: Canvas) {
        c.drawColor(Pal.WHITE)
        val step = 28 * dp
        var y = step / 2
        while (y < height) {
            var x = step / 2
            while (x < width) { c.drawCircle(x, y, 1.3f * dp, gridPaint); x += step }
            y += step
        }
        val s = spec ?: return
        drawGuides(c, s)
        if (reveal) drawAnswer(c, s)
        drawInk(c)
        if (demoOn) {
            if (demo.draw(c, SystemClock.uptimeMillis() - demo.start)) postInvalidateOnAnimation()
        }
    }

    private fun drawGuides(c: Canvas, s: ExerciseSpec) {
        val g = guides
        g.horizonY?.let { c.drawLine(-width.toFloat(), it, 2f * width, it, horizonPaint) }
        if (s.helper && s.task == TaskType.BOX) {
            val far = (width + height) * 3f
            val ends = g.given.flatMap { listOf(it.x1 to it.y1, it.x2 to it.y2) }.distinct()
            for (vp in g.vps) for ((x, y) in ends) {
                val d = hypot(x - vp.x, y - vp.y).coerceAtLeast(1f)
                c.drawLine(vp.x, vp.y, vp.x + (x - vp.x) / d * far, vp.y + (y - vp.y) / d * far, rayPaint)
            }
        }
        g.ref?.let { c.drawLine(it.x1, it.y1, it.x2, it.y2, refPaint) }
        g.circle?.let { c.drawCircle(it.cx, it.cy, it.r, guidePaint) }
        g.ellipse?.let {
            c.save()
            c.rotate(Math.toDegrees(it.angle.toDouble()).toFloat(), it.cx, it.cy)
            c.drawOval(it.cx - it.rx, it.cy - it.ry, it.cx + it.rx, it.cy + it.ry, guidePaint)
            c.restore()
        }
        if (s.task == TaskType.LINE && s.helper && g.dots.size == 2) {
            c.drawLine(g.dots[0].x, g.dots[0].y, g.dots[1].x, g.dots[1].y, guidePaint)
        }
        for (seg in g.given) c.drawLine(seg.x1, seg.y1, seg.x2, seg.y2, givenPaint)
        for (d in g.dots) c.drawCircle(d.x, d.y, d.r, dotPaint)
        for (vp in g.vps) drawVp(c, vp.x, vp.y)
    }

    private fun drawVp(c: Canvas, x: Float, y: Float) {
        val k = 7 * dp
        if (x in 0f..width.toFloat() && y in 0f..height.toFloat()) {
            vpPaint.style = Paint.Style.STROKE; vpPaint.strokeWidth = 3 * dp
            c.drawLine(x - k, y - k, x + k, y + k, vpPaint)
            c.drawLine(x - k, y + k, x + k, y - k, vpPaint)
            vpPaint.style = Paint.Style.FILL
            c.drawText("VP", x + k + 3 * dp, y - k, vpPaint)
        } else {
            vpPaint.style = Paint.Style.FILL
            val label = if (x < 0) "← VP" else "VP →"
            val tw = vpPaint.measureText(label)
            val lx = if (x < 0) 8 * dp else width - 8 * dp - tw
            c.drawText(label, lx, y - 6 * dp, vpPaint)
        }
    }

    private fun drawAnswer(c: Canvas, s: ExerciseSpec) {
        val g = guides
        when (s.task) {
            TaskType.LINE -> if (g.dots.size == 2) c.drawLine(g.dots[0].x, g.dots[0].y, g.dots[1].x, g.dots[1].y, answerPaint)
            TaskType.CIRCLE -> g.circle?.let { c.drawCircle(it.cx, it.cy, it.r, answerPaint) }
            TaskType.ELLIPSE -> g.ellipse?.let {
                c.save()
                c.rotate(Math.toDegrees(it.angle.toDouble()).toFloat(), it.cx, it.cy)
                c.drawOval(it.cx - it.rx, it.cy - it.ry, it.cx + it.rx, it.cy + it.ry, answerPaint)
                c.restore()
            }
            else -> for (seg in g.solution) c.drawLine(seg.x1, seg.y1, seg.x2, seg.y2, answerPaint)
        }
    }

    private fun drawInk(c: Canvas) {
        for (b in breaks.indices) {
            val from = breaks[b]
            val to = if (b + 1 < breaks.size) breaks[b + 1] else points.size
            if (to - from < 1) continue
            path.reset()
            path.moveTo(points[from].x, points[from].y)
            for (i in from + 1 until to) path.lineTo(points[i].x, points[i].y)
            if (to - from == 1) c.drawCircle(points[from].x, points[from].y, 1.8f * dp, dotPaint)
            else c.drawPath(path, inkPaint)
        }
    }

    // ---- the looping demo --------------------------------------------------

    /**
     * A demo is a list of polylines. Each is "ghosted" (a hollow pen tip sweeps
     * along it without ink) and then drawn. After the last one it holds, fades
     * and starts again.
     */
    private inner class Demo {
        var start = 0L
        private val strokes = ArrayList<FloatArray>() // x0,y0,x1,y1,...
        private val lengths = ArrayList<Float>()
        private val durs = ArrayList<Long>()
        private var ghostPasses = 0
        private var ghostMs = 0L
        private var total = 0L
        private val hold = 900L
        private val fade = 350L
        private val rest = 350L
        private val gap = 160L

        fun build(s: ExerciseSpec, g: Guides, dp: Float) {
            strokes.clear(); lengths.clear(); durs.clear()
            when (s.task) {
                TaskType.LINE -> if (g.dots.size == 2) add(seg(Seg(g.dots[0].x, g.dots[0].y, g.dots[1].x, g.dots[1].y)))
                TaskType.PARALLEL, TaskType.RAYS, TaskType.BOX -> g.solution.forEach { add(seg(it)) }
                TaskType.CIRCLE -> g.circle?.let { add(oval(it.cx, it.cy, it.r, it.r, 0f)) }
                TaskType.ELLIPSE -> g.ellipse?.let { add(oval(it.cx, it.cy, it.rx, it.ry, it.angle)) }
            }
            // Lines and circles get ghosted twice first; multi-edge drills go straight to drawing.
            ghostPasses = if (s.multiStroke) 0 else 2
            ghostMs = if (s.task == TaskType.CIRCLE || s.task == TaskType.ELLIPSE) 900L else 450L
            for (l in lengths) {
                val pxPerMs = 1.3f * dp // ~ fast, confident stroke
                durs.add((l / pxPerMs).toLong().coerceIn(280L, 1300L))
            }
            total = ghostPasses * ghostMs + durs.sum() + gap * durs.size + hold + fade + rest
        }

        private fun seg(s: Seg) = floatArrayOf(s.x1, s.y1, s.x2, s.y2)

        private fun oval(cx: Float, cy: Float, rx: Float, ry: Float, ang: Float): FloatArray {
            val n = 96
            val out = FloatArray((n + 1) * 2)
            for (i in 0..n) {
                val t = -PI / 2 + 2 * PI * i / n
                val x = rx * cos(t); val y = ry * sin(t)
                out[i * 2] = (cx + x * cos(ang) - y * sin(ang)).toFloat()
                out[i * 2 + 1] = (cy + x * sin(ang) + y * cos(ang)).toFloat()
            }
            return out
        }

        private fun add(pts: FloatArray) {
            strokes.add(pts)
            var l = 0f
            for (i in 2 until pts.size step 2) l += hypot(pts[i] - pts[i - 2], pts[i + 1] - pts[i - 1])
            lengths.add(l)
        }

        /** Draws the polyline up to fraction [f]; returns the tip position. */
        private fun partial(c: Canvas, k: Int, f: Float, paint: Paint?, tip: FloatArray) {
            val pts = strokes[k]
            val target = lengths[k] * f
            var acc = 0f
            path.reset()
            path.moveTo(pts[0], pts[1])
            tip[0] = pts[0]; tip[1] = pts[1]
            for (i in 2 until pts.size step 2) {
                val sl = hypot(pts[i] - pts[i - 2], pts[i + 1] - pts[i - 1])
                if (acc + sl >= target) {
                    val u = if (sl > 0) (target - acc) / sl else 0f
                    tip[0] = pts[i - 2] + (pts[i] - pts[i - 2]) * u
                    tip[1] = pts[i - 1] + (pts[i + 1] - pts[i - 1]) * u
                    path.lineTo(tip[0], tip[1])
                    break
                }
                acc += sl
                path.lineTo(pts[i], pts[i + 1])
                tip[0] = pts[i]; tip[1] = pts[i + 1]
            }
            if (paint != null) c.drawPath(path, paint)
        }

        private val tip = FloatArray(2)

        private fun ease(x: Float) = if (x < 0.5f) 2 * x * x else 1 - (-2 * x + 2).let { it * it } / 2

        /** Returns true while it should keep animating. */
        fun draw(c: Canvas, elapsedMs: Long): Boolean {
            if (strokes.isEmpty() || total <= 0) return false
            val t = elapsedMs % total
            var cursor = 0L
            val alpha = when {
                t > total - rest -> 0f
                t > total - rest - fade -> (total - rest - t).toFloat() / fade
                else -> 1f
            }
            demoPaint.alpha = (255 * alpha).toInt()
            tipPaint.alpha = (255 * alpha).toInt()
            labelPaint.alpha = (255 * alpha).toInt()
            // Ghost passes over the first stroke: back and forth, no ink.
            if (ghostPasses > 0) {
                val ghostEnd = ghostPasses * ghostMs
                if (t < ghostEnd) {
                    val pass = (t / ghostMs).toInt()
                    var f = ease((t % ghostMs).toFloat() / ghostMs)
                    if (pass % 2 == 1 && strokes[0].size == 4) f = 1 - f
                    partial(c, 0, f, null, tip)
                    c.drawCircle(tip[0], tip[1], 7 * dp, ghostPaint)
                    c.drawText("ghost it", 12 * dp, 22 * dp, labelPaint)
                    return true
                }
                cursor = ghostEnd
            }
            for (k in strokes.indices) {
                val d = durs[k]
                if (t < cursor + d) {
                    for (j in 0 until k) partial(c, j, 1f, demoPaint, tip)
                    partial(c, k, ease((t - cursor).toFloat() / d), demoPaint, tip)
                    c.drawCircle(tip[0], tip[1], 5 * dp, tipPaint)
                    c.drawText("now draw it", 12 * dp, 22 * dp, labelPaint)
                    return true
                }
                cursor += d + gap
            }
            for (j in strokes.indices) partial(c, j, 1f, demoPaint, tip)
            c.drawText("your turn", 12 * dp, 22 * dp, labelPaint)
            return true
        }
    }
}
