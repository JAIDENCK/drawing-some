package com.gridline.app.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.gridline.app.score.Attempt
import com.gridline.app.score.Label
import com.gridline.app.score.REF_W
import com.gridline.app.score.Score
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Fonts and cached bitmaps shared by the preview and the exporter. */
class ShortAssets(context: Context) {
    val bold: Typeface = Typeface.createFromAsset(context.assets, "fonts/Gaegu-Bold.ttf")
    val regular: Typeface = Typeface.createFromAsset(context.assets, "fonts/Gaegu-Regular.ttf")
    val background: Bitmap by lazy { makePaper() }
    val shadow: Bitmap by lazy { makeShadow() }

    private fun makePaper(): Bitmap {
        val w = ShortRenderer.W
        val h = ShortRenderer.H
        val px = IntArray(w * h)
        val rnd = Random(11)
        val r0 = 0xEA; val g0 = 0xE4; val b0 = 0xDC
        for (i in px.indices) {
            val n = (rnd.nextGaussian() * 4.5).toInt()
            val r = (r0 + n).coerceIn(0, 255); val g = (g0 + n).coerceIn(0, 255); val b = (b0 + n).coerceIn(0, 255)
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun makeShadow(): Bitmap {
        val pad = ShortRenderer.SHADOW_PAD
        val bmp = Bitmap.createBitmap(1000 + pad * 2, 800 + pad * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ShortRenderer.withAlpha(ShortRenderer.INK, (0.36 * 255).toInt())
            maskFilter = BlurMaskFilter(20f, BlurMaskFilter.Blur.NORMAL)
        }
        c.drawRoundRect(RectF(pad.toFloat(), pad.toFloat(), pad + 1000f, pad + 800f), 34f, 34f, p)
        return bmp
    }
}

/**
 * Draws any frame of a Short at time t (seconds) on a 1080x1920 canvas.
 * Everything is prepared in the constructor; draw() does not allocate.
 */
class ShortRenderer(
    private val assets: ShortAssets,
    val plan: ShortPlan,
    private val attempts: Map<Long, Attempt>,
    private val scores: Map<Long, Score>,
    val grid: BeatGrid,
) {
    companion object {
        const val W = 1080
        const val H = 1920
        const val SHADOW_PAD = 60
        const val PAPER = 0xFFEAE4DC.toInt()
        const val INK = 0xFF1D1B1A.toInt()
        const val BROWN = 0xFF7B5E52.toInt()
        const val WHITE = 0xFFFAF8F4.toInt()
        const val GREEN = 0xFF56B22E.toInt()
        const val YELLOW = 0xFFE2B00C.toInt()
        const val RED = 0xFFDE4A4A.toInt()
        const val TAN = 0xFFA88C80.toInt()
        const val TRACK = 0xFFD6CCC2.toInt()
        const val GUIDE = 0xFFC4C0BB.toInt()

        const val CARD_L = 40f
        const val CARD_T = 535f
        const val CARD_W = 1000f
        const val CARD_H = 800f
        const val CARD_CX = 540f
        const val CARD_CY = 935f

        fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
        fun easeOutCubic(x: Double) = 1 - (1 - x.coerceIn(0.0, 1.0)).pow(3)
        fun backEase(x: Double): Double {
            val k = 1.7
            val v = x.coerceIn(0.0, 1.0) - 1
            return 1 + (k + 1) * v * v * v + k * v * v
        }
        fun colorFor(v: Int) = when {
            v >= 85 -> GREEN
            v >= 70 -> YELLOW
            else -> RED
        }
        fun labelColor(l: Label) = when (l) {
            Label.CLEAN -> GREEN
            Label.CLOSE -> YELLOW
            Label.NOT_QUITE -> RED
        }
    }

    val timeline = Timeline(plan, grid)

    // ---- per-clip geometry, prepared once ----------------------------------

    private class Geo(
        val segs: FloatArray,       // x0,y0,x1,y1 per segment, output px
        val segEnd: FloatArray,     // replay time (ms) at the end of each segment
        val segStart: FloatArray,
        val totalMs: Float,
        val grid: FloatArray,       // dot grid points
        val k: Float,               // ref px -> output px
        val ox: Float, val oy: Float, // output = o + ref * k
        val s: Float,               // canvas px -> ref px
        val attempt: Attempt?,
    )

    private val geos: Array<Geo> = Array(plan.clips.size) { i -> prepare(plan.clips[i]) }

    private fun prepare(c: Clip): Geo {
        val a = c.attemptId?.let { attempts[it] }
        val s = if (a != null) REF_W / a.canvasW else 1f
        // Crop in reference px: bounding box of stroke + guides, padded, 5:4, at least 900 wide.
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        fun inc(x: Float, y: Float) { minX = min(minX, x); minY = min(minY, y); maxX = max(maxX, x); maxY = max(maxY, y) }
        if (a != null) {
            val cw = a.canvasW * s; val ch = a.canvasH * s
            fun incC(x: Float, y: Float) = inc((x * s).coerceIn(0f, cw), (y * s).coerceIn(0f, ch))
            for (p in a.points) incC(p.x, p.y)
            val g = a.guides
            for (d in g.dots) { incC(d.x - d.r, d.y - d.r); incC(d.x + d.r, d.y + d.r) }
            g.ref?.let { incC(it.x1, it.y1); incC(it.x2, it.y2) }
            g.circle?.let { incC(it.cx - it.r, it.cy - it.r); incC(it.cx + it.r, it.cy + it.r) }
            g.ellipse?.let { val r = max(it.rx, it.ry); incC(it.cx - r, it.cy - r); incC(it.cx + r, it.cy + r) }
            for (sg in g.given) { incC(sg.x1, sg.y1); incC(sg.x2, sg.y2) }
        }
        if (minX > maxX) { minX = 0f; minY = 0f; maxX = 2200f; maxY = 1760f }
        minX -= 130f; minY -= 130f; maxX += 130f; maxY += 130f
        var cw = max(maxX - minX, 900f)
        var ch = maxY - minY
        if (cw / ch > 1.25f) ch = cw / 1.25f else cw = ch * 1.25f
        val cx = (minX + maxX) / 2; val cy = (minY + maxY) / 2
        val left = cx - cw / 2; val top = cy - ch / 2
        val k = CARD_W / cw
        val ox = CARD_L - left * k
        val oy = CARD_T - top * k

        // Dot grid every 60 ref px inside the crop.
        val gp = ArrayList<Float>()
        var gy = (top / 60f).toInt() * 60f
        while (gy < top + ch) {
            var gx = (left / 60f).toInt() * 60f
            while (gx < left + cw) { gp.add(ox + gx * k); gp.add(oy + gy * k); gx += 60f }
            gy += 60f
        }

        // Stroke segments with their real timestamps.
        val segs = ArrayList<Float>()
        val ends = ArrayList<Float>()
        val starts = ArrayList<Float>()
        var total = 0f
        if (a != null && a.points.isNotEmpty()) {
            val t0 = a.points.first().tMs
            for (st in a.strokes()) {
                for (j in 1 until st.size) {
                    val p0 = st[j - 1]; val p1 = st[j]
                    segs.add(ox + p0.x * s * k); segs.add(oy + p0.y * s * k)
                    segs.add(ox + p1.x * s * k); segs.add(oy + p1.y * s * k)
                    starts.add((p0.tMs - t0).toFloat()); ends.add((p1.tMs - t0).toFloat())
                }
            }
            total = max(1f, (a.points.last().tMs - t0).toFloat())
        }
        return Geo(segs.toFloatArray(), ends.toFloatArray(), starts.toFloatArray(), total, gp.toFloatArray(), k, ox, oy, s, a)
    }

    // ---- paints -----------------------------------------------------------

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4.6f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = INK
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 5f; color = 0xFFE4DED6.toInt() }
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f; color = GUIDE; strokeCap = Paint.Cap.ROUND
    }
    private val dashed = Paint(guide).apply { pathEffect = DashPathEffect(floatArrayOf(18f, 14f), 0f) }
    private val given = Paint(guide).apply { color = 0xFF5A524D.toInt(); strokeWidth = 4.6f }
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 92f; color = INK; typeface = assets.bold }
    private val subtitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 48f; color = BROWN; typeface = assets.regular }
    private val note = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 50f; color = BROWN; typeface = assets.regular }
    private val badgeNum = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 104f; color = WHITE; typeface = assets.bold }
    private val badgeLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 46f; color = WHITE; typeface = assets.regular }
    private val barLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = BROWN; typeface = assets.regular }
    private val barValue = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 46f; color = INK; typeface = assets.bold; textAlign = Paint.Align.RIGHT }
    private val dotted = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BROWN; strokeWidth = 6f; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val numbers = Array(101) { it.toString() }
    private val matrix = Matrix()
    private val fmNum = Paint.FontMetrics()
    private val fmLab = Paint.FontMetrics()

    // ---- decor ------------------------------------------------------------

    private class Decor(val bmp: Bitmap, val x: Float, val y: Float, val p1: Float, val p2: Float, val rot0: Float, val spin: Float)

    private val decor: List<Decor> = makeDecor()
    private val burst: List<Bitmap> = listOf(GREEN, YELLOW, WHITE, INK).map { starBitmap(it, 18f) }
    private val wavy: FloatArray = FloatArray(2 * 61) { i ->
        if (i % 2 == 0) 20f + (i / 2) * 17.3f else 1905f + 4f * sin((i / 2) * 0.55f)
    }

    private fun starPath(r: Float, cx: Float, cy: Float): Path {
        val p = Path()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * 0.45f
            val a = -PI / 2 + i * PI / 5
            val x = cx + (rr * cos(a)).toFloat(); val y = cy + (rr * sin(a)).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        return p
    }

    private fun starBitmap(color: Int, r: Float): Bitmap {
        val size = (r * 2 + 8).toInt()
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; pathEffect = CornerPathEffect(r * 0.22f) }
        c.drawPath(starPath(r, size / 2f, size / 2f), p)
        return b
    }

    private fun spiralBitmap(color: Int, r: Float): Bitmap {
        val size = (r * 2 + 10).toInt()
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeWidth = max(3f, r * 0.16f); strokeCap = Paint.Cap.ROUND
        }
        val path = Path()
        val turns = 2.4
        for (i in 0..80) {
            val t = i / 80.0
            val a = t * turns * 2 * PI
            val rr = r * 0.9 * t
            val x = size / 2f + (rr * cos(a)).toFloat(); val y = size / 2f + (rr * sin(a)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        c.drawPath(path, p)
        return b
    }

    private fun makeDecor(): List<Decor> {
        val rnd = Random(5)
        val colors = intArrayOf(INK, BROWN, TAN, WHITE)
        val out = ArrayList<Decor>()
        // Allowed zones: sides of the top band, sides beside the badge, and the strip under the bars.
        val zones = listOf(
            floatArrayOf(30f, 170f, 130f, 490f), floatArrayOf(910f, 1050f, 130f, 490f),
            floatArrayOf(30f, 190f, 1370f, 1510f), floatArrayOf(890f, 1050f, 1370f, 1510f),
            floatArrayOf(40f, 1040f, 1670f, 1870f),
        )
        val perZone = intArrayOf(4, 4, 2, 2, 6)
        for ((zi, z) in zones.withIndex()) {
            var placed = 0
            var tries = 0
            while (placed < perZone[zi] && tries < 400) {
                tries++
                val r = 13f + rnd.nextFloat() * 17f
                val x = z[0] + r + rnd.nextFloat() * (z[1] - z[0] - 2 * r)
                val y = z[2] + r + rnd.nextFloat() * (z[3] - z[2] - 2 * r)
                if (out.any { sqrt((it.x - x) * (it.x - x) + (it.y - y) * (it.y - y)) < 70f }) continue
                val col = colors[rnd.nextInt(colors.size)]
                val bmp = if (rnd.nextFloat() < 0.65f) starBitmap(col, r) else spiralBitmap(col, r)
                out.add(Decor(bmp, x, y, rnd.nextFloat() * 6.28f, rnd.nextFloat() * 6.28f, rnd.nextFloat() * 360f, (rnd.nextFloat() - 0.5f) * 30f))
                placed++
            }
        }
        return out
    }

    // ---- frame --------------------------------------------------------------

    fun draw(c: Canvas, t: Double) {
        c.drawBitmap(assets.background, 0f, 0f, null)
        val beat = grid.beatAt(t)
        val sinceBeat = t - grid.time(beat)
        val pulse = 1f + 0.04f * exp(-sinceBeat / 0.12).toFloat()
        drawDecor(c, t.toFloat(), pulse)
        c.drawPoints(wavy, dotted)

        val i = timeline.clipAt(t)
        val clip = plan.clips[i]
        val start = timeline.clipStart(i)
        val len = timeline.clipEnd(i) - start
        val u = t - start
        val freezeAt = len * 0.5

        // Titles animate only when the section changes.
        val sectionChanged = i == 0 || plan.clips[i - 1].section != clip.section
        val tp = if (sectionChanged) easeOutCubic(u / 0.3) else 1.0
        val rise = (26 * (1 - tp)).toFloat()
        title.alpha = (255 * tp).toInt(); subtitle.alpha = (255 * tp).toInt()
        c.drawText(clip.title, 540f, 245f + rise, title)
        c.drawText(clip.subtitle, 540f, 340f + rise, subtitle)

        // Card with punch-in.
        val punch = (1.035 - 0.035 * easeOutCubic(u / 0.25)).toFloat()
        c.save()
        c.scale(punch, punch, CARD_CX, CARD_CY)
        c.drawBitmap(assets.shadow, CARD_L - SHADOW_PAD, CARD_T - SHADOW_PAD + 18f, bmpPaint)
        fill.color = WHITE
        rect.set(CARD_L, CARD_T, CARD_L + CARD_W, CARD_T + CARD_H)
        c.drawRoundRect(rect, 34f, 34f, fill)
        c.save()
        c.clipRect(rect)
        val geo = geos[i]
        when (clip.kind) {
            ClipKind.INTER -> {
                gridPaint.alpha = 115
                c.drawPoints(geo.grid, gridPaint)
                gridPaint.alpha = 255
            }
            ClipKind.END -> drawDrawing(c, geo, 1.0)
            else -> drawDrawing(c, geo, min(1.0, u / freezeAt))
        }
        c.restore()
        c.restore()

        if (clip.kind == ClipKind.HOOK || clip.kind == ClipKind.ATTEMPT || clip.kind == ClipKind.FINALE) {
            val sc = clip.attemptId?.let { scores[it] } ?: return
            val f = u - freezeAt
            if (f >= 0) {
                drawBadge(c, sc, f, clip.kind == ClipKind.FINALE)
                drawBars(c, sc, f)
                if (clip.kind == ClipKind.FINALE) drawBurst(c, f)
                val n = clip.note
                if (!n.isNullOrEmpty() && f >= 0.5) {
                    note.alpha = (255 * min(1.0, (f - 0.5) / 0.3)).toInt()
                    c.drawText(n, 540f, 470f, note)
                }
            }
        }
    }

    private fun drawDecor(c: Canvas, t: Float, pulse: Float) {
        for (d in decor) {
            val x = d.x + 10f * sin(0.6f * t + d.p1)
            val y = d.y + 14f * sin(0.45f * t + d.p2)
            matrix.reset()
            matrix.postTranslate(-d.bmp.width / 2f, -d.bmp.height / 2f)
            matrix.postRotate(d.rot0 + d.spin * t)
            matrix.postScale(pulse, pulse)
            matrix.postTranslate(x, y)
            c.drawBitmap(d.bmp, matrix, bmpPaint)
        }
    }

    private fun drawDrawing(c: Canvas, g: Geo, progress: Double) {
        c.drawPoints(g.grid, gridPaint)
        val a = g.attempt ?: return
        val k = g.k * g.s
        fun x(v: Float) = g.ox + v * k
        fun y(v: Float) = g.oy + v * k
        val gd = a.guides
        gd.horizonY?.let { c.drawLine(CARD_L, y(it), CARD_L + CARD_W, y(it), guide) }
        gd.ref?.let { guide.strokeWidth = 7f; c.drawLine(x(it.x1), y(it.y1), x(it.x2), y(it.y2), guide); guide.strokeWidth = 4f }
        gd.circle?.let { c.drawCircle(x(it.cx), y(it.cy), it.r * k, dashed) }
        gd.ellipse?.let {
            c.save()
            c.rotate(Math.toDegrees(it.angle.toDouble()).toFloat(), x(it.cx), y(it.cy))
            c.drawOval(x(it.cx) - it.rx * k, y(it.cy) - it.ry * k, x(it.cx) + it.rx * k, y(it.cy) + it.ry * k, dashed)
            c.restore()
        }
        for (sg in gd.given) c.drawLine(x(sg.x1), y(sg.y1), x(sg.x2), y(sg.y2), given)
        fill.color = INK
        for (d in gd.dots) c.drawCircle(x(d.x), y(d.y), max(9f, d.r * k), fill)
        for (vp in gd.vps) {
            val vx = x(vp.x); val vy = y(vp.y)
            if (vx in CARD_L..CARD_L + CARD_W && vy in CARD_T..CARD_T + CARD_H) {
                c.drawLine(vx - 12, vy - 12, vx + 12, vy + 12, given)
                c.drawLine(vx - 12, vy + 12, vx + 12, vy - 12, given)
            }
        }
        // Stroke replay from real timestamps.
        val tau = (progress * g.totalMs).toFloat()
        val n = g.segEnd.size
        var lo = 0
        var hi = n
        while (lo < hi) { val mid = (lo + hi) / 2; if (g.segEnd[mid] <= tau) lo = mid + 1 else hi = mid }
        if (lo > 0) c.drawLines(g.segs, 0, lo * 4, ink)
        if (lo < n && g.segStart[lo] < tau) {
            val span = g.segEnd[lo] - g.segStart[lo]
            val f = if (span > 0) (tau - g.segStart[lo]) / span else 1f
            val b = lo * 4
            c.drawLine(g.segs[b], g.segs[b + 1], g.segs[b] + (g.segs[b + 2] - g.segs[b]) * f, g.segs[b + 1] + (g.segs[b + 3] - g.segs[b + 1]) * f, ink)
        }
    }

    private fun drawBadge(c: Canvas, sc: Score, f: Double, finale: Boolean) {
        val overall = sc.overall
        badgeNum.textSize = if (finale) 118f else 104f
        val numW = badgeNum.measureText(numbers[overall.coerceIn(0, 100)])
        val label = sc.label.text
        val labW = badgeLabel.measureText(label)
        val gap = 22f
        val padX = 50f
        val w = numW + gap + labW + padX * 2
        val h = if (finale) 156f else 140f
        val cy = 1440f
        val s = backEase(f / 0.4).toFloat()
        c.save()
        c.scale(s, s, 540f, cy)
        fill.color = labelColor(sc.label)
        rect.set(540f - w / 2, cy - h / 2, 540f + w / 2, cy + h / 2)
        c.drawRoundRect(rect, h / 2, h / 2, fill)
        val shown = (overall * easeOutCubic(f / 0.35)).toInt().coerceIn(0, 100)
        badgeNum.getFontMetrics(fmNum)
        val base = cy - (fmNum.ascent + fmNum.descent) / 2
        c.drawText(numbers[shown], 540f - w / 2 + padX, base, badgeNum)
        badgeLabel.getFontMetrics(fmLab)
        c.drawText(label, 540f - w / 2 + padX + numW + gap, cy - (fmLab.ascent + fmLab.descent) / 2, badgeLabel)
        c.restore()
    }

    private fun drawBars(c: Canvas, sc: Score, f: Double) {
        val centers = floatArrayOf(220f, 540f, 860f)
        for (k in 0 until 3) {
            val st = f - 0.25 - 0.12 * k
            if (st < 0) continue
            val a = easeOutCubic(st / 0.3)
            val rise = (20 * (1 - a)).toFloat()
            val fillP = easeOutCubic(st / 0.45)
            val v = sc.subs[k]
            val cx = centers[k]
            barLabel.alpha = (255 * a).toInt(); barValue.alpha = (255 * a).toInt()
            c.drawText(sc.names[k], cx - 150f, 1585f + rise, barLabel)
            c.drawText(numbers[(v * fillP).toInt().coerceIn(0, 100)], cx + 150f, 1585f + rise, barValue)
            val top = 1605f + rise
            fill.color = withAlpha(TRACK, (255 * a).toInt())
            rect.set(cx - 140f, top, cx + 140f, top + 24f)
            c.drawRoundRect(rect, 12f, 12f, fill)
            val fw = (280f * v / 100f * fillP).toFloat()
            if (fw > 0.5f) {
                fill.color = withAlpha(colorFor(v), (255 * a).toInt())
                rect.set(cx - 140f, top, cx - 140f + max(fw, 24f), top + 24f)
                c.drawRoundRect(rect, 12f, 12f, fill)
            }
        }
    }

    private fun drawBurst(c: Canvas, f: Double) {
        if (f > 0.9) return
        val p = f / 0.9
        val d = easeOutCubic(p)
        for (k in 0 until 14) {
            val ang = 2 * PI * k / 14 + 0.3 * sin(k * 1.7)
            val dist = (190 + 120 * ((k * 37) % 10) / 10.0) * d
            val x = 540f + (cos(ang) * dist * 1.25).toFloat()
            val y = 1440f + (sin(ang) * dist).toFloat()
            val b = burst[k % burst.size]
            bmpPaint.alpha = (255 * (1 - p)).toInt()
            matrix.reset()
            matrix.postTranslate(-b.width / 2f, -b.height / 2f)
            matrix.postRotate((k * 40 + 360 * p).toFloat())
            val sc = (0.6 + 0.4 * ((k * 13) % 7) / 7.0).toFloat()
            matrix.postScale(sc, sc)
            matrix.postTranslate(x, y)
            c.drawBitmap(b, matrix, bmpPaint)
        }
        bmpPaint.alpha = 255
    }

    /** Sound cues: (time, kind) for every scored clip. */
    fun cues(): List<Pair<Double, Sfx>> {
        val out = ArrayList<Pair<Double, Sfx>>()
        for (i in plan.clips.indices) {
            val c = plan.clips[i]
            if (c.kind != ClipKind.HOOK && c.kind != ClipKind.ATTEMPT && c.kind != ClipKind.FINALE) continue
            val sc = c.attemptId?.let { scores[it] } ?: continue
            val kind = when {
                c.kind == ClipKind.FINALE -> Sfx.ARPEGGIO
                sc.overall >= 85 -> Sfx.CHIME
                sc.overall >= 70 -> Sfx.BLIP
                else -> Sfx.THUD
            }
            out.add(timeline.freeze(i) to kind)
        }
        return out
    }
}

enum class Sfx { CHIME, BLIP, THUD, ARPEGGIO }
