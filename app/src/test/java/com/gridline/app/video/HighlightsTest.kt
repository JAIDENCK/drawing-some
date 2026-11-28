package com.gridline.app.video

import com.gridline.app.score.Attempt
import com.gridline.app.score.Facts
import com.gridline.app.score.Guides
import com.gridline.app.score.Score
import com.gridline.app.score.TaskType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightsTest {
    private fun att(id: Long, t: TaskType) = Attempt(id, t, 1000, 800, Guides(), emptyList(), listOf(0), 0, id * 1000)
    private fun sc(v: Int) = Score(listOf("a", "b", "c"), listOf(v, v, v), Facts())

    @Test
    fun storyHasHookInterSectionsFinaleAndEnd() {
        val attempts = ArrayList<Attempt>()
        val scores = HashMap<Long, Score>()
        var id = 1L
        val lineScores = listOf(40, 60, 75, 90, 55, 80)
        for (v in lineScores) { val a = att(id++, TaskType.LINE); attempts.add(a); scores[a.id] = sc(v) }
        val circleScores = listOf(20, 50, 72, 91, 66)
        for (v in circleScores) { val a = att(id++, TaskType.CIRCLE); attempts.add(a); scores[a.id] = sc(v) }

        val plan = Highlights.pick(attempts, scores)
        val kinds = plan.clips.map { it.kind }
        assertEquals(ClipKind.HOOK, kinds.first())
        assertEquals(ClipKind.INTER, kinds[1])
        assertEquals(ClipKind.END, kinds.last())
        assertEquals(ClipKind.FINALE, kinds[kinds.size - 2])

        val hook = plan.clips.first()
        assertEquals(20, scores[hook.attemptId]!!.overall)
        assertEquals("draw a circle", hook.subtitle)
        val fin = plan.clips[kinds.size - 2]
        assertEquals(91, scores[fin.attemptId]!!.overall)

        val sections = plan.clips.filter { it.kind == ClipKind.ATTEMPT }
        val lines = sections.filter { it.section == "LINE" }
        assertTrue(lines.size in 3..4)
        assertEquals(1L, lines.first().attemptId) // the first attempt is always in
        // Chronological inside a section.
        assertEquals(lines.map { it.attemptId }.sortedBy { it }, lines.map { it.attemptId })
        // The finale clip isn't repeated in its section.
        assertTrue(sections.none { it.attemptId == fin.attemptId })
        assertEquals("straight lines", lines.first().title)
    }

    @Test
    fun timelineCutsLandOnBeats() {
        val plan = ShortPlan(
            mutableListOf(
                Clip(ClipKind.INTER, null, 4, "", "", null, "a"),
                Clip(ClipKind.END, null, 8, "", "", null, "b"),
            ),
        )
        val grid = BeatGrid.uniform(99.4, 3)
        val tl = Timeline(plan, grid)
        val beat = 60.0 / 99.4
        assertEquals(4 * beat, tl.clipStart(1), 1e-9)
        assertEquals(12 * beat, tl.duration, 1e-9)
        assertEquals(1, tl.clipAt(4 * beat + 0.01))
        assertEquals(7, grid.beatAt(7 * beat + 0.001))
    }
}
