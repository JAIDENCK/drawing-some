package com.gridline.app.score

import com.gridline.app.geom.V
import com.gridline.app.geom.fitEllipse
import com.gridline.app.geom.lineAngleDeg
import com.gridline.app.geom.solve3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class Label(val text: String) { CLEAN("clean"), CLOSE("close"), NOT_QUITE("not quite") }

/**
 * Three 0..100 sub-scores and their average. [facts] keeps the raw
 * measurements the notes are written from.
 */
data class Score(
    val names: List<String>,
    val subs: List<Int>,
    val facts: Facts,
) {
    val overall: Int get() = (subs.sum() / 3.0).roundToInt()
    val label: Label get() = labelFor(overall)
    val passed: Boolean get() = overall >= 70
}

/** Raw numbers behind a score, in reference px (2200px-wide canvas). */
data class Facts(
    val noStroke: Boolean = false,
    /** LINE / PARALLEL: worst end gap and whether that end stopped short of the dot. */
    val endGap: Double = 0.0,
    val endShort: Boolean = false,
    /** CIRCLE / ELLIPSE */
    val coverage: Double = 0.0,
    val closeGap: Double = 0.0,
    val curledIn: Boolean = false,
)

fun labelFor(overall: Int) = when {
    overall >= 85 -> Label.CLEAN
    overall >= 70 -> Label.CLOSE
    else -> Label.NOT_QUITE
}

/** Every distance is normalised to this canvas width so scores travel between screens. */
const val REF_W = 2200f

private fun clamp(v: Double): Int = v.coerceIn(0.0, 100.0).roundToInt()

private fun zero(names: List<String>) = Score(names, listOf(0, 0, 0), Facts(noStroke = true))

val LINE_NAMES = listOf("straight", "angle", "ends")
val PARALLEL_NAMES = listOf("straight", "parallel", "start")
val CIRCLE_NAMES = listOf("round", "size", "closed")
val ELLIPSE_NAMES = listOf("smooth", "shape", "closed")
val RAYS_NAMES = listOf("straight", "aim", "start")
val BOX_NAMES = listOf("straight", "aim", "worst")

fun namesFor(t: TaskType) = when (t) {
    TaskType.LINE -> LINE_NAMES
    TaskType.PARALLEL -> PARALLEL_NAMES
    TaskType.CIRCLE -> CIRCLE_NAMES
    TaskType.ELLIPSE -> ELLIPSE_NAMES
    TaskType.RAYS -> RAYS_NAMES
    TaskType.BOX -> BOX_NAMES
}

/** Scores an attempt with the function for its task. App and video both call this. */
fun score(a: Attempt): Score {
    val s = REF_W / a.canvasW
    val strokes = a.strokes().map { st -> st.map { V(it.x * s.toDouble(), it.y * s.toDouble()) } }
    val g = a.guides
    return when (a.task) {
        TaskType.LINE -> scoreLine(strokes.flatten(), g.dots.map { it.scaled(s) })
        TaskType.PARALLEL -> scoreParallel(strokes.flatten(), g.ref!!.scaled(s), g.dots.first().scaled(s))
        TaskType.CIRCLE -> scoreCircle(strokes.flatten(), g.circle!!.let { CircleG(it.cx * s, it.cy * s, it.r * s) })
        TaskType.ELLIPSE -> scoreEllipse(strokes.flatten(), g.ellipse!!.let { EllipseG(it.cx * s, it.cy * s, it.rx * s, it.ry * s, it.angle) })
        TaskType.RAYS -> scoreRays(strokes, g.dots.map { it.scaled(s) }, g.vps.first().scaled(s))
        TaskType.BOX -> scoreBox(strokes, g.vps.map { it.scaled(s) }, g.onePoint)
    }
}

private fun Dot.scaled(s: Float) = Dot(x * s, y * s, r * s)
private fun Seg.scaled(s: Float) = Seg(x1 * s, y1 * s, x2 * s, y2 * s)
private fun Dot.v() = V(x.toDouble(), y.toDouble())

// ---- lines ------------------------------------------------------------------

/** 100 − 1000 × rms(perpendicular distance to the start–end line) / length. */
fun straightness(pts: List<V>): Double {
    if (pts.size < 2) return 0.0
    val a = pts.first()
    val b = pts.last()
    val ab = b - a
    val len = ab.len
    if (len < 1e-6) return 0.0
    val n = ab.unit().perp()
    var ss = 0.0
    for (p in pts) { val d = (p - a) dot n; ss += d * d }
    return 100 - 1000 * sqrt(ss / pts.size) / len
}

private fun undirectedDeg(a: V, b: V) = abs(lineAngleDeg(a, b))

private fun gap(end: V, dot: Dot) = max(0.0, (end - dot.v()).len - (dot.r + 4))

/** Is [end] short of [dot] (still on the near side, coming from [from])? */
private fun stoppedShort(end: V, dot: Dot, from: V): Boolean {
    val dir = (dot.v() - from).unit()
    val rel = end - dot.v()
    val along = rel dot dir
    val side = abs(rel cross dir)
    return along < 0 && -along >= side
}

fun scoreLine(pts: List<V>, dots: List<Dot>): Score {
    if (pts.size < 10 || dots.size < 2) return zero(LINE_NAMES)
    val a = pts.first()
    val b = pts.last()
    // Match the stroke's ends to the dots the cheaper way round.
    val (da, db) = if ((a - dots[0].v()).len + (b - dots[1].v()).len <=
        (a - dots[1].v()).len + (b - dots[0].v()).len
    ) dots[0] to dots[1] else dots[1] to dots[0]
    val straight = straightness(pts)
    val angle = 100 - 8 * undirectedDeg(b - a, db.v() - da.v())
    val ga = gap(a, da)
    val gb = gap(b, db)
    val worstIsA = ga >= gb
    val short = if (worstIsA) stoppedShort(a, da, db.v()) else stoppedShort(b, db, da.v())
    val ends = 100 - 1.6 * max(ga, gb)
    return Score(LINE_NAMES, listOf(clamp(straight), clamp(angle), clamp(ends)), Facts(endGap = max(ga, gb), endShort = short))
}

fun scoreParallel(pts: List<V>, ref: Seg, start: Dot): Score {
    if (pts.size < 10) return zero(PARALLEL_NAMES)
    val a = pts.first()
    val b = pts.last()
    val straight = straightness(pts)
    val refDir = V((ref.x2 - ref.x1).toDouble(), (ref.y2 - ref.y1).toDouble())
    val parallel = 100 - 8 * undirectedDeg(b - a, refDir)
    val near = if ((a - start.v()).len <= (b - start.v()).len) a else b
    val g = gap(near, start)
    val startScore = 100 - 1.6 * g
    return Score(PARALLEL_NAMES, listOf(clamp(straight), clamp(parallel), clamp(startScore)), Facts(endGap = g))
}

// ---- circles ------------------------------------------------------------------

/** Least-squares (Kåsa) circle: centre and radius. Null if degenerate. */
fun fitCircle(pts: List<V>): Triple<Double, Double, Double>? {
    if (pts.size < 3) return null
    var mx = 0.0; var my = 0.0
    for (p in pts) { mx += p.x; my += p.y }
    mx /= pts.size; my /= pts.size
    var sxx = 0.0; var sxy = 0.0; var syy = 0.0; var sx = 0.0; var sy = 0.0
    var sxz = 0.0; var syz = 0.0; var sz = 0.0
    for (p in pts) {
        val x = p.x - mx; val y = p.y - my; val z = x * x + y * y
        sxx += x * x; sxy += x * y; syy += y * y; sx += x; sy += y
        sxz += x * z; syz += y * z; sz += z
    }
    val n = pts.size.toDouble()
    // x² + y² + D x + E y + F = 0
    val sol = solve3(
        arrayOf(doubleArrayOf(sxx, sxy, sx), doubleArrayOf(sxy, syy, sy), doubleArrayOf(sx, sy, n)),
        doubleArrayOf(-sxz, -syz, -sz),
    ) ?: return null
    val cx = -sol[0] / 2
    val cy = -sol[1] / 2
    val r2 = cx * cx + cy * cy - sol[2]
    if (r2 <= 0) return null
    return Triple(cx + mx, cy + my, sqrt(r2))
}

/** Largest empty angle (degrees) between points around a centre. */
private fun largestAngularGap(angles: DoubleArray): Double {
    if (angles.isEmpty()) return 360.0
    angles.sort()
    var g = angles[0] + 360 - angles[angles.size - 1]
    for (i in 1 until angles.size) g = max(g, angles[i] - angles[i - 1])
    return g
}

private fun pathLengths(pts: List<V>): DoubleArray {
    val s = DoubleArray(pts.size)
    for (i in 1 until pts.size) s[i] = s[i - 1] + (pts[i] - pts[i - 1]).len
    return s
}

private fun segmentsCross(a: V, b: V, c: V, d: V): Boolean {
    val d1 = (b - a) cross (c - a)
    val d2 = (b - a) cross (d - a)
    val d3 = (d - c) cross (a - c)
    val d4 = (d - c) cross (b - c)
    return d1 * d2 < 0 && d3 * d4 < 0
}

/**
 * Gap between the stroke's ends and the rest of it. 0 when the stroke crosses
 * itself into a loop. Otherwise, for each end, the distance to the nearest point
 * more than a quarter of the path away; the smaller of the two.
 */
fun closureGap(pts: List<V>): Double {
    if (pts.size < 3) return Double.MAX_VALUE
    val s = pathLengths(pts)
    val total = s.last()
    val q = 0.25 * total
    for (i in 0 until pts.size - 1) {
        for (j in i + 2 until pts.size - 1) {
            if (s[j] - s[i + 1] <= q) continue
            if (segmentsCross(pts[i], pts[i + 1], pts[j], pts[j + 1])) return 0.0
        }
    }
    var gStart = Double.MAX_VALUE
    var gEnd = Double.MAX_VALUE
    for (i in pts.indices) {
        if (s[i] > q) gStart = min(gStart, (pts[i] - pts[0]).len)
        if (total - s[i] > q) gEnd = min(gEnd, (pts[i] - pts.last()).len)
    }
    return min(gStart, gEnd)
}

fun scoreCircle(pts: List<V>, target: CircleG): Score {
    if (pts.size < 10) return zero(CIRCLE_NAMES)
    val first = fitCircle(pts) ?: return zero(CIRCLE_NAMES)
    var onPath = pts.filter { abs(hypot(it.x - first.first, it.y - first.second) - first.third) < 0.2 * first.third }
    val fit = (if (onPath.size >= 10) fitCircle(onPath) else null) ?: first
    if (onPath.size < 3) onPath = pts
    val (cx, cy, r) = fit
    val angles = DoubleArray(onPath.size) { Math.toDegrees(atan2(onPath[it].y - cy, onPath[it].x - cx)) + 180 }
    val maxGap = largestAngularGap(angles)
    val coverage = 360 - maxGap
    val end = pts.last()
    if (coverage < 200) {
        val partial = coverage / 360 * 50
        val closed = 100 - 1.1 * maxGap
        return Score(CIRCLE_NAMES, listOf(clamp(partial), clamp(partial), clamp(closed)), Facts(coverage = coverage, closeGap = Double.NaN))
    }
    var mean = 0.0
    val radii = DoubleArray(onPath.size) { hypot(onPath[it].x - cx, onPath[it].y - cy) }
    for (d in radii) mean += d
    mean /= radii.size
    var v = 0.0
    for (d in radii) v += (d - mean) * (d - mean)
    val std = sqrt(v / radii.size)
    val round = 100 - 600 * std / r
    val centre = hypot(cx - target.cx, cy - target.cy)
    val size = 100 - 250 * (abs(r - target.r) / target.r + centre / target.r)
    val g = closureGap(pts)
    val closed = 100 - 800 * g / (2 * PI * r)
    val curled = closed < 70 && hypot(end.x - cx, end.y - cy) < 0.8 * r
    return Score(CIRCLE_NAMES, listOf(clamp(round), clamp(size), clamp(closed)), Facts(coverage = coverage, closeGap = g, curledIn = curled))
}

fun scoreEllipse(pts: List<V>, t: EllipseG): Score {
    if (pts.size < 10) return zero(ELLIPSE_NAMES)
    val xs = DoubleArray(pts.size) { pts[it].x }
    val ys = DoubleArray(pts.size) { pts[it].y }
    val first = fitEllipse(xs, ys)
    if (first == null) {
        return Score(ELLIPSE_NAMES, listOf(0, 0, 0), Facts(coverage = 0.0, closeGap = Double.NaN))
    }
    val rg0 = sqrt(first.rx * first.ry)
    val on = pts.filter { abs(first.radialError(it.x, it.y)) < 0.2 * rg0 }
    val fit = (if (on.size >= 10) fitEllipse(DoubleArray(on.size) { on[it].x }, DoubleArray(on.size) { on[it].y }) else null) ?: first
    val use = if (on.size >= 3) on else pts
    val rg = sqrt(fit.rx * fit.ry)
    val angles = DoubleArray(use.size) {
        val l = fit.local(use[it].x, use[it].y)
        Math.toDegrees(atan2(l.y / fit.ry, l.x / fit.rx)) + 180
    }
    val maxGap = largestAngularGap(angles)
    val coverage = 360 - maxGap
    if (coverage < 200) {
        val partial = coverage / 360 * 50
        return Score(ELLIPSE_NAMES, listOf(clamp(partial), clamp(partial), clamp(100 - 1.1 * maxGap)), Facts(coverage = coverage, closeGap = Double.NaN))
    }
    var ss = 0.0
    var m = 0.0
    val errs = DoubleArray(use.size) { fit.radialError(use[it].x, use[it].y) }
    for (e in errs) m += e
    m /= errs.size
    for (e in errs) ss += (e - m) * (e - m)
    val smooth = 100 - 600 * sqrt(ss / errs.size) / rg
    val tRg = sqrt(t.rx.toDouble() * t.ry)
    val tRatio = min(t.rx, t.ry).toDouble() / max(t.rx, t.ry)
    val tilt = if (tRatio < 0.85 && fit.ratio < 0.92) {
        val tAng = if (t.rx >= t.ry) t.angle.toDouble() else t.angle + PI / 2
        abs(com.gridline.app.geom.axisDiffDeg(fit.angle, tAng))
    } else 0.0
    val shape = 100 - 250 * (abs(fit.ratio - tRatio) + abs(rg - tRg) / tRg + hypot(fit.cx - t.cx, fit.cy - t.cy) / tRg) - 1.5 * tilt
    val g = closureGap(pts)
    val closed = 100 - 800 * g / (2 * PI * rg)
    val end = pts.last()
    val curled = closed < 70 && fit.radialError(end.x, end.y) < -0.2 * rg
    return Score(ELLIPSE_NAMES, listOf(clamp(smooth), clamp(shape), clamp(closed)), Facts(coverage = coverage, closeGap = g, curledIn = curled))
}

// ---- perspective --------------------------------------------------------------

private fun dirAndMid(st: List<V>): Pair<V, V> {
    val a = st.first(); val b = st.last()
    return (b - a) to ((a + b) * 0.5)
}

/** Lines from start dots toward one vanishing point. */
fun scoreRays(strokes: List<List<V>>, starts: List<Dot>, vp: Dot): Score {
    val usable = strokes.filter { it.size >= 5 && (it.last() - it.first()).len > 20 }
    if (usable.isEmpty()) return zero(RAYS_NAMES)
    val straight = usable.map { straightness(it) }.average()
    val aim = usable.map { st ->
        val (d, mid) = dirAndMid(st)
        undirectedDeg(d, vp.v() - mid)
    }.average()
    // Each start dot is judged by the nearest stroke end; a dot nobody started from counts as a big miss.
    val gaps = starts.map { dot ->
        usable.minOfOrNull { st -> min((st.first() - dot.v()).len, (st.last() - dot.v()).len) }
            ?.let { max(0.0, it - (dot.r + 4)) } ?: 100.0
    }
    val start = 100 - 1.6 * gaps.average()
    return Score(RAYS_NAMES, listOf(clamp(straight), clamp(100 - 8 * aim), clamp(start)), Facts(endGap = gaps.max()))
}

/** Each edge is matched to whichever direction suits it best: vertical, horizontal (1-point) or a VP. */
fun boxEdgeErrors(strokes: List<List<V>>, vps: List<Dot>, onePoint: Boolean): List<Double> =
    strokes.filter { it.size >= 2 && (it.last() - it.first()).len > 20 }.map { st ->
        val (d, mid) = dirAndMid(st)
        val targets = ArrayList<V>()
        targets.add(V(0.0, 1.0))
        if (onePoint) targets.add(V(1.0, 0.0))
        for (vp in vps) targets.add(vp.v() - mid)
        targets.minOf { undirectedDeg(d, it) }
    }

fun scoreBox(strokes: List<List<V>>, vps: List<Dot>, onePoint: Boolean): Score {
    val usable = strokes.filter { it.size >= 2 && (it.last() - it.first()).len > 20 }
    if (usable.isEmpty()) return zero(BOX_NAMES)
    val errs = boxEdgeErrors(usable, vps, onePoint)
    val straight = usable.map { if (it.size >= 5) straightness(it) else 100.0 }.average()
    val aim = 100 - 12 * errs.average()
    val worst = 100 - 6 * errs.max()
    return Score(BOX_NAMES, listOf(clamp(straight), clamp(aim), clamp(worst)), Facts())
}

/** Small helper for building synthetic strokes in tests and demos. */
fun circlePoints(cx: Double, cy: Double, r: Double, fromDeg: Double, toDeg: Double, n: Int): List<V> =
    List(n) { i ->
        val a = Math.toRadians(fromDeg + (toDeg - fromDeg) * i / (n - 1))
        V(cx + r * cos(a), cy + r * sin(a))
    }
