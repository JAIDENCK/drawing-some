package com.gridline.app.score

import com.gridline.app.geom.V
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class ScoringTest {
    private val target = CircleG(1100f, 900f, 300f)

    @Test
    fun perfectCircleScoresAbout100() {
        val pts = circlePoints(1100.0, 900.0, 300.0, 0.0, 360.0, 400)
        val s = scoreCircle(pts, target)
        for (v in s.subs) assertTrue("${s.subs}", v >= 99)
        assertEquals(Label.CLEAN, s.label)
    }

    @Test
    fun arcOf300DegreesIsNotClosed() {
        val pts = circlePoints(1100.0, 900.0, 300.0, 0.0, 300.0, 400)
        val s = scoreCircle(pts, target)
        assertTrue("closed ${s.subs[2]}", s.subs[2] < 40)
        assertTrue(s.subs[0] >= 95)
    }

    @Test
    fun circleThatCurlsInwardIsNotClosed() {
        val ring = circlePoints(1100.0, 900.0, 300.0, 0.0, 330.0, 330)
        // Then spiral inward to 55% of the radius instead of meeting the start.
        val curl = List(60) { i ->
            val t = i / 59.0
            val a = Math.toRadians(330.0 + 25 * t)
            val r = 300.0 * (1 - 0.45 * t)
            V(1100 + r * cos(a), 900 + r * sin(a))
        }
        val s = scoreCircle(ring + curl, target)
        assertTrue("closed ${s.subs[2]}", s.subs[2] < 70)
        assertTrue(s.facts.curledIn)
        assertEquals("it curled in", Notes.note(TaskType.CIRCLE, s, false))
    }

    @Test
    fun gapAtTheTopIsNotPerfectlyClosed() {
        // Ends 30px apart.
        val gapDeg = Math.toDegrees(30.0 / 300.0)
        val pts = circlePoints(1100.0, 900.0, 300.0, -90.0 + gapDeg, 270.0, 400)
        val s = scoreCircle(pts, target)
        assertTrue("closed ${s.subs[2]}", s.subs[2] < 100)
    }

    @Test
    fun overlappingSecondLapCountsAsClosed() {
        val pts = circlePoints(1100.0, 900.0, 300.0, 0.0, 400.0, 450)
        val s = scoreCircle(pts, target)
        assertTrue("closed ${s.subs[2]}", s.subs[2] >= 95)
    }

    @Test
    fun scribbleBarelyThere() {
        val pts = circlePoints(1100.0, 900.0, 300.0, 0.0, 90.0, 60)
        val s = scoreCircle(pts, target)
        assertTrue(s.facts.coverage < 200)
        assertEquals("it didn't even close", Notes.note(TaskType.CIRCLE, s, false))
    }

    private val dots = listOf(Dot(400f, 900f, 14f), Dot(1800f, 900f, 14f))

    @Test
    fun lineEnding24pxShortGivesEndsAbout61() {
        val endX = 1800.0 - (14 + 4 + 24)
        val pts = List(100) { i -> V(400.0 + (endX - 400.0) * i / 99, 900.0) }
        val s = scoreLine(pts, dots)
        assertEquals(61.0, s.subs[2].toDouble(), 1.0)
        assertEquals(100, s.subs[0])
        assertTrue(s.facts.endShort)
        assertEquals("so straight. 24px short tho", Notes.note(TaskType.LINE, s, false))
    }

    @Test
    fun wavyLineIsLessStraight() {
        val clean = List(100) { i -> V(400.0 + 14.0 * i, 900.0) }
        val wavy = List(100) { i -> V(400.0 + 14.0 * i, 900.0 + 12 * sin(i / 99.0 * 6 * PI)) }
        val a = scoreLine(clean, dots)
        val b = scoreLine(wavy, dots)
        assertTrue("${a.subs[0]} vs ${b.subs[0]}", b.subs[0] < a.subs[0])
        assertEquals(100, a.overall)
    }

    @Test
    fun lineDrawnBackwardsStillMatchesDots() {
        val pts = List(100) { i -> V(1800.0 - 14.0 * i, 900.0) }
        assertEquals(100, scoreLine(pts, dots).overall)
    }

    @Test
    fun noStrokeIsZero() {
        val s = scoreLine(listOf(V(1.0, 1.0)), dots)
        assertEquals(listOf(0, 0, 0), s.subs)
        assertEquals("what was that", Notes.note(TaskType.LINE, s, false))
    }

    @Test
    fun parallelScoresAngleAgainstReference() {
        val ref = Seg(400f, 400f, 1400f, 600f)
        val start = Dot(400f, 1000f, 14f)
        val good = List(50) { i -> V(400.0 + 20.0 * i, 1000.0 + 4.0 * i) }
        val off = List(50) { i -> V(400.0 + 20.0 * i, 1000.0) }
        val sg = scoreParallel(good, ref, start)
        val so = scoreParallel(off, ref, start)
        assertEquals(100, sg.subs[1])
        assertTrue(so.subs[1] < 100 - 8 * 10)
        assertEquals(100, sg.subs[2])
    }

    @Test
    fun scoresAreNormalisedToReferenceWidth() {
        // The same drawing on a half-width canvas gets the same score.
        val pts = circlePoints(550.0, 450.0, 150.0, 0.0, 300.0, 300)
            .mapIndexed { i, v -> Pt(v.x.toFloat(), v.y.toFloat(), i * 4L, 0.5f) }
        val a = Attempt(1, TaskType.CIRCLE, 1100, 900, Guides(circle = CircleG(550f, 450f, 150f)), pts, listOf(0), 0, 0)
        val full = scoreCircle(circlePoints(1100.0, 900.0, 300.0, 0.0, 300.0, 300), CircleG(1100f, 900f, 300f))
        assertEquals(full.subs, score(a).subs)
    }

    @Test
    fun boxErrorsUseNearestDirection() {
        val vps = listOf(Dot(-1000f, 800f, 0f), Dot(3200f, 800f, 0f))
        val toVp = listOf(V(1000.0, 1000.0), V(1000.0 + 0.9 * (3200 - 1000), 1000.0 + 0.9 * (800 - 1000)))
        val vertical = listOf(V(1000.0, 1000.0), V(1000.0, 1300.0))
        val s = scoreBox(listOf(toVp, vertical), vps, false)
        assertEquals(100, s.subs[1])
        assertEquals(100, s.subs[2])
    }
}
