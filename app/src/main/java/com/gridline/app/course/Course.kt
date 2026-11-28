package com.gridline.app.course

import com.gridline.app.score.CircleG
import com.gridline.app.score.Dot
import com.gridline.app.score.EllipseG
import com.gridline.app.score.Guides
import com.gridline.app.score.Seg
import com.gridline.app.score.TaskType
import com.gridline.app.ui.Pal
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** How one exercise is set up. */
enum class Variant { HORIZONTAL, VERTICAL, ANY, LONG, BIG, SMALL, UPRIGHT, TILTED, ON_PAGE, OFF_PAGE, RAYS, STUBS }

data class ExerciseSpec(
    val task: TaskType,
    val variant: Variant = Variant.ANY,
    /** Training wheels: a faint line to trace (LINE) or construction rays (BOX). */
    val helper: Boolean = false,
    /** BOX only. */
    val onePoint: Boolean = false,
) {
    val multiStroke: Boolean get() = task == TaskType.RAYS || task == TaskType.BOX

    val prompt: String get() = when (task) {
        TaskType.LINE -> if (helper) "trace the line" else "connect the dots"
        TaskType.PARALLEL -> "copy the angle"
        TaskType.CIRCLE -> "trace the circle"
        TaskType.ELLIPSE -> "trace the ellipse"
        TaskType.RAYS -> "aim every line at the vanishing point"
        TaskType.BOX -> if (onePoint) "finish the box (1-point)" else "finish the box (2-point)"
    }

    val hint: String get() = when (task) {
        TaskType.LINE -> "one stroke. ghost it a couple of times, then commit."
        TaskType.PARALLEL -> "start at the dot, draw parallel to the grey line."
        TaskType.CIRCLE, TaskType.ELLIPSE -> "one stroke, all the way round. from the shoulder."
        TaskType.RAYS -> "one line from each dot, toward the VP. then check."
        TaskType.BOX -> when (variant) {
            Variant.STUBS -> "no rays this time. aim for the VPs yourself, then check."
            else -> "every edge goes to a VP or straight up. then check."
        }
    }
}

class Lesson(val id: String, val title: String, val exercises: List<ExerciseSpec>)

class CourseUnit(val number: Int, val title: String, val subtitle: String, val color: Int, val lessons: List<Lesson>)

object Course {
    private fun rep(n: Int, s: ExerciseSpec) = List(n) { s }
    private val line = ExerciseSpec(TaskType.LINE)

    val units: List<CourseUnit> = listOf(
        CourseUnit(
            1, "straight lines", "connect the dots without wobbling", Pal.GREEN,
            listOf(
                Lesson("u1l1", "first lines", rep(2, line.copy(variant = Variant.HORIZONTAL, helper = true)) +
                    rep(2, line.copy(variant = Variant.HORIZONTAL)) + line.copy(variant = Variant.VERTICAL)),
                Lesson("u1l2", "any angle", rep(5, line)),
                Lesson("u1l3", "long lines", rep(5, line.copy(variant = Variant.LONG))),
                Lesson("u1l4", "copy the angle", rep(5, ExerciseSpec(TaskType.PARALLEL))),
                Lesson("u1l5", "mixed", rep(2, line) + rep(2, ExerciseSpec(TaskType.PARALLEL)) + rep(2, line.copy(variant = Variant.LONG))),
            ),
        ),
        CourseUnit(
            2, "circles", "round, closed, the right size", Pal.BLUE,
            listOf(
                Lesson("u2l1", "big circles", rep(5, ExerciseSpec(TaskType.CIRCLE, Variant.BIG))),
                Lesson("u2l2", "small circles", rep(5, ExerciseSpec(TaskType.CIRCLE, Variant.SMALL))),
                Lesson("u2l3", "any size", rep(6, ExerciseSpec(TaskType.CIRCLE))),
            ),
        ),
        CourseUnit(
            3, "ellipses", "squashed circles at every angle", Pal.PURPLE,
            listOf(
                Lesson("u3l1", "flat ellipses", rep(5, ExerciseSpec(TaskType.ELLIPSE, Variant.UPRIGHT))),
                Lesson("u3l2", "tilted", rep(5, ExerciseSpec(TaskType.ELLIPSE, Variant.TILTED))),
            ),
        ),
        CourseUnit(
            4, "vanishing points", "make parallel lines meet", Pal.ORANGE,
            listOf(
                Lesson("u4l1", "one point", rep(4, ExerciseSpec(TaskType.RAYS, Variant.ON_PAGE))),
                Lesson("u4l2", "off the page", rep(4, ExerciseSpec(TaskType.RAYS, Variant.OFF_PAGE))),
            ),
        ),
        CourseUnit(
            5, "boxes", "put it all together", Pal.RED,
            listOf(
                Lesson("u5l1", "1-point boxes", rep(3, ExerciseSpec(TaskType.BOX, Variant.RAYS, helper = true, onePoint = true))),
                Lesson("u5l2", "2-point boxes", rep(3, ExerciseSpec(TaskType.BOX, Variant.RAYS, helper = true))),
                Lesson("u5l3", "no training wheels", rep(3, ExerciseSpec(TaskType.BOX, Variant.STUBS))),
            ),
        ),
    )

    val lessons: List<Lesson> get() = units.flatMap { it.lessons }

    fun lesson(id: String) = lessons.firstOrNull { it.id == id }
    fun unitOf(id: String) = units.firstOrNull { u -> u.lessons.any { it.id == id } }
}

/** Places the targets for an exercise on a canvas of the given size (px). */
object Exercises {
    fun make(spec: ExerciseSpec, w: Float, h: Float, dp: Float, rnd: Random): Guides {
        val r = Rng(rnd)
        return when (spec.task) {
            TaskType.LINE -> line(spec, w, h, dp, r)
            TaskType.PARALLEL -> parallel(w, h, dp, r)
            TaskType.CIRCLE -> circle(spec, w, h, r)
            TaskType.ELLIPSE -> ellipse(spec, w, h, r)
            TaskType.RAYS -> rays(spec, w, h, dp, r)
            TaskType.BOX -> if (spec.onePoint) box1(w, h, r) else box2(spec, w, h, r)
        }
    }

    private class Rng(val rnd: Random) {
        fun f(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
        fun bool() = rnd.nextBoolean()
    }

    private fun line(spec: ExerciseSpec, w: Float, h: Float, dp: Float, r: Rng): Guides {
        val m = min(w, h)
        val margin = m * 0.1f
        val dotR = 9 * dp
        repeat(200) {
            val ang = when (spec.variant) {
                Variant.HORIZONTAL -> r.f(-0.08f, 0.08f)
                Variant.VERTICAL -> (PI / 2).toFloat() + r.f(-0.08f, 0.08f)
                else -> r.f(0f, (2 * PI).toFloat())
            }
            val len = if (spec.variant == Variant.LONG) r.f(0.6f, 0.85f) * max(w, h) else r.f(0.3f, 0.55f) * m
            val ax = r.f(margin, w - margin)
            val ay = r.f(margin, h - margin)
            val bx = ax + cos(ang) * len
            val by = ay + sin(ang) * len
            if (bx in margin..(w - margin) && by in margin..(h - margin)) {
                return Guides(dots = listOf(Dot(ax, ay, dotR), Dot(bx, by, dotR)))
            }
        }
        return Guides(dots = listOf(Dot(w * 0.2f, h / 2, dotR), Dot(w * 0.8f, h / 2, dotR)))
    }

    private fun parallel(w: Float, h: Float, dp: Float, r: Rng): Guides {
        val m = min(w, h)
        val len = r.f(0.3f, 0.45f) * m
        repeat(200) {
            val ang = r.f(-1.2f, 1.2f) + if (r.bool()) 0f else PI.toFloat()
            val dx = cos(ang) * len
            val dy = sin(ang) * len
            val rx = r.f(0.1f * w, 0.9f * w)
            val ry = r.f(0.1f * h, 0.45f * h)
            val sx = r.f(0.1f * w, 0.9f * w)
            val sy = r.f(0.55f * h, 0.9f * h)
            val ok = listOf(rx + dx, sx + dx).all { it in 0.06f * w..0.94f * w } &&
                listOf(ry + dy, sy + dy).all { it in 0.06f * h..0.94f * h } &&
                hypot(sx - rx, sy - ry) > len * 0.6f
            if (ok) {
                return Guides(
                    dots = listOf(Dot(sx, sy, 9 * dp)),
                    ref = Seg(rx, ry, rx + dx, ry + dy),
                    solution = listOf(Seg(sx, sy, sx + dx, sy + dy)),
                )
            }
        }
        return Guides(dots = listOf(Dot(w * 0.2f, h * 0.7f, 9 * dp)), ref = Seg(w * 0.2f, h * 0.3f, w * 0.6f, h * 0.2f),
            solution = listOf(Seg(w * 0.2f, h * 0.7f, w * 0.6f, h * 0.6f)))
    }

    private fun circle(spec: ExerciseSpec, w: Float, h: Float, r: Rng): Guides {
        val m = min(w, h)
        val rad = when (spec.variant) {
            Variant.BIG -> r.f(0.3f, 0.38f) * m
            Variant.SMALL -> r.f(0.1f, 0.16f) * m
            else -> r.f(0.1f, 0.38f) * m
        }
        val margin = m * 0.06f
        val cx = r.f(rad + margin, max(rad + margin, w - rad - margin))
        val cy = r.f(rad + margin, max(rad + margin, h - rad - margin))
        return Guides(circle = CircleG(cx, cy, rad))
    }

    private fun ellipse(spec: ExerciseSpec, w: Float, h: Float, r: Rng): Guides {
        val m = min(w, h)
        val rx = r.f(0.22f, 0.36f) * m
        val ry = rx * r.f(0.3f, 0.65f)
        val ang = if (spec.variant == Variant.TILTED) r.f(0.3f, (PI - 0.3).toFloat()) else if (r.bool()) 0f else (PI / 2).toFloat()
        val ex = sqrt((rx * cos(ang)).let { it * it } + (ry * sin(ang)).let { it * it })
        val ey = sqrt((rx * sin(ang)).let { it * it } + (ry * cos(ang)).let { it * it })
        val margin = m * 0.06f
        val cx = r.f(ex + margin, max(ex + margin, w - ex - margin))
        val cy = r.f(ey + margin, max(ey + margin, h - ey - margin))
        return Guides(ellipse = EllipseG(cx, cy, rx, ry, ang))
    }

    private fun rays(spec: ExerciseSpec, w: Float, h: Float, dp: Float, r: Rng): Guides {
        val horizon = h * r.f(0.35f, 0.5f)
        val vp = if (spec.variant == Variant.OFF_PAGE) {
            Dot(if (r.bool()) -w * r.f(0.3f, 0.7f) else w * r.f(1.3f, 1.7f), horizon, 0f)
        } else Dot(w * r.f(0.35f, 0.65f), horizon, 0f)
        val dots = ArrayList<Dot>()
        var tries = 0
        while (dots.size < 4 && tries < 500) {
            tries++
            val x = r.f(0.08f * w, 0.92f * w)
            val y = r.f(0.08f * h, 0.92f * h)
            if (hypot(x - vp.x, y - vp.y) < 0.3f * min(w, h)) continue
            if (abs(y - horizon) < 0.08f * h) continue
            if (dots.any { hypot(it.x - x, it.y - y) < 0.18f * min(w, h) }) continue
            dots.add(Dot(x, y, 9 * dp))
        }
        val sol = dots.map { d ->
            val k = 0.5f
            Seg(d.x, d.y, d.x + (vp.x - d.x) * k, d.y + (vp.y - d.y) * k)
        }
        return Guides(dots = dots, vps = listOf(vp), horizonY = horizon, solution = sol)
    }

    private fun seg(a: FloatArray, b: FloatArray) = Seg(a[0], a[1], b[0], b[1])
    private fun toward(p: FloatArray, vp: Dot, k: Float) = floatArrayOf(p[0] + (vp.x - p[0]) * k, p[1] + (vp.y - p[1]) * k)

    /** Where the lines p1→v1 and p2→v2 cross. */
    private fun meet(p1: FloatArray, v1: Dot, p2: FloatArray, v2: Dot): FloatArray {
        val d1x = v1.x - p1[0]; val d1y = v1.y - p1[1]
        val d2x = v2.x - p2[0]; val d2y = v2.y - p2[1]
        val den = d1x * d2y - d1y * d2x
        if (abs(den) < 1e-6f) return p1
        val t = ((p2[0] - p1[0]) * d2y - (p2[1] - p1[1]) * d2x) / den
        return floatArrayOf(p1[0] + d1x * t, p1[1] + d1y * t)
    }

    private fun box2(spec: ExerciseSpec, w: Float, h: Float, r: Rng): Guides {
        val horizon = h * r.f(0.32f, 0.6f)
        val vpL = Dot(w * r.f(-0.5f, 0.05f), horizon, 0f)
        val vpR = Dot(w * r.f(0.95f, 1.5f), horizon, 0f)
        val fx = (vpL.x + (vpR.x - vpL.x) * r.f(0.4f, 0.6f)).coerceIn(w * 0.35f, w * 0.65f)
        val eh = h * r.f(0.16f, 0.24f)
        val below = r.bool()
        val top = (if (below) horizon + h * r.f(0.06f, 0.12f) else horizon - h * r.f(0.06f, 0.12f) - eh)
            .coerceIn(h * 0.08f, h * 0.92f - eh)
        val t = floatArrayOf(fx, top)
        val b = floatArrayOf(fx, top + eh)
        // Side lengths in pixels, so far-away VPs don't stretch the box into a wedge.
        val side = min(w, h)
        val kL = (side * r.f(0.2f, 0.3f) / hypot(vpL.x - fx, vpL.y - top)).coerceIn(0.05f, 0.6f)
        val kR = (side * r.f(0.2f, 0.3f) / hypot(vpR.x - fx, vpR.y - top)).coerceIn(0.05f, 0.6f)
        val tl = toward(t, vpL, kL); val bl = toward(b, vpL, kL)
        val tr = toward(t, vpR, kR); val br = toward(b, vpR, kR)
        val given = arrayListOf(seg(t, b))
        if (spec.variant == Variant.STUBS) {
            given.add(seg(t, toward(t, vpL, 0.06f)))
            given.add(seg(t, toward(t, vpR, 0.06f)))
        }
        val sol = arrayListOf(seg(t, tl), seg(b, bl), seg(tl, bl), seg(t, tr), seg(b, br), seg(tr, br))
        if (top > horizon) {
            val back = meet(tl, vpR, tr, vpL)
            sol.add(seg(tl, back)); sol.add(seg(tr, back))
        } else {
            val back = meet(bl, vpR, br, vpL)
            sol.add(seg(bl, back)); sol.add(seg(br, back))
        }
        return Guides(vps = listOf(vpL, vpR), horizonY = horizon, given = given, solution = sol)
    }

    private fun box1(w: Float, h: Float, r: Rng): Guides {
        val horizon = h * r.f(0.35f, 0.6f)
        val vp = Dot(w * r.f(0.4f, 0.6f), horizon, 0f)
        val s = min(w, h) * r.f(0.18f, 0.26f)
        val fw = s * r.f(0.9f, 1.3f)
        val sx = if (r.bool()) 1 else -1
        val sy = if (r.bool()) 1 else -1
        val cx = (vp.x + sx * w * r.f(0.2f, 0.3f)).coerceIn(fw / 2 + w * 0.05f, w - fw / 2 - w * 0.05f)
        val cy = (vp.y + sy * h * r.f(0.15f, 0.28f)).coerceIn(s / 2 + h * 0.05f, h - s / 2 - h * 0.05f)
        val tl = floatArrayOf(cx - fw / 2, cy - s / 2)
        val tr = floatArrayOf(cx + fw / 2, cy - s / 2)
        val br = floatArrayOf(cx + fw / 2, cy + s / 2)
        val bl = floatArrayOf(cx - fw / 2, cy + s / 2)
        val k = r.f(0.22f, 0.35f)
        val corners = listOf(tl, tr, br, bl)
        val back = corners.map { toward(it, vp, k) }
        val given = listOf(seg(tl, tr), seg(tr, br), seg(br, bl), seg(bl, tl))
        val sol = corners.indices.map { seg(corners[it], back[it]) } +
            listOf(seg(back[0], back[1]), seg(back[1], back[2]), seg(back[2], back[3]), seg(back[3], back[0]))
        return Guides(vps = listOf(vp), horizonY = horizon, given = given, solution = sol, onePoint = true)
    }
}
