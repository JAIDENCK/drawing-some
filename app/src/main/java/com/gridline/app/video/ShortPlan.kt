package com.gridline.app.video

import com.gridline.app.score.Attempt
import com.gridline.app.score.Notes
import com.gridline.app.score.Score
import com.gridline.app.score.TaskType
import kotlin.math.floor

enum class ClipKind { HOOK, INTER, ATTEMPT, FINALE, END }

/**
 * One slot on the timeline. [section] groups clips that share a title; titles
 * animate in only where the section changes.
 */
data class Clip(
    val kind: ClipKind,
    var attemptId: Long?,
    val beats: Int,
    var title: String,
    var subtitle: String,
    var note: String?,
    var section: String,
)

class ShortPlan(val clips: MutableList<Clip>, var music: Boolean = true) {
    val totalBeats: Int get() = clips.sumOf { it.beats }

    /** Changes the title of every clip in a section. */
    fun retitle(section: String, title: String, subtitle: String) {
        for (c in clips) if (c.section == section) { c.title = title; c.subtitle = subtitle }
    }
}

object Sections {
    fun title(t: TaskType) = when (t) {
        TaskType.LINE -> "straight lines" to "connect the dots"
        TaskType.PARALLEL -> "parallel lines" to "copy the angle"
        TaskType.CIRCLE -> "circles" to "the hard part"
        TaskType.ELLIPSE -> "ellipses" to "squashed circles"
        TaskType.RAYS -> "vanishing points" to "make them meet"
        TaskType.BOX -> "boxes" to "the whole thing"
    }

    fun hookLine(t: TaskType) = when (t) {
        TaskType.LINE -> "draw a straight line"
        TaskType.PARALLEL -> "copy an angle"
        TaskType.CIRCLE -> "draw a circle"
        TaskType.ELLIPSE -> "draw an ellipse"
        TaskType.RAYS -> "aim at a vanishing point"
        TaskType.BOX -> "draw a box"
    }
}

/** Picks the story: hook, interstitial, a few attempts per exercise, finale, end card. */
object Highlights {
    const val ATTEMPT_BEATS = 4
    const val INTER_BEATS = 4
    const val FINALE_BEATS = 6
    const val END_BEATS = 8

    fun pick(attempts: List<Attempt>, scores: Map<Long, Score>): ShortPlan {
        val all = attempts.sortedBy { it.startedAt }
        if (all.isEmpty()) return ShortPlan(ArrayList())
        fun ov(a: Attempt) = scores[a.id]?.overall ?: 0
        val star = if (all.any { it.task == TaskType.CIRCLE }) TaskType.CIRCLE else all.minBy { ov(it) }.task
        val pool = all.filter { it.task == star }
        val hook = pool.minWith(compareBy<Attempt> { ov(it) }.thenBy { it.startedAt })
        val finale = pool.maxWith(compareBy<Attempt> { ov(it) }.thenBy { it.startedAt })
        val bestCircleId = all.filter { it.task == TaskType.CIRCLE }.maxByOrNull { ov(it) }?.id

        fun note(a: Attempt) = scores[a.id]?.let { Notes.note(a.task, it, a.id == bestCircleId) }

        val clips = ArrayList<Clip>()
        clips.add(Clip(ClipKind.HOOK, hook.id, ATTEMPT_BEATS, "me trying to", Sections.hookLine(star), note(hook), "hook"))
        clips.add(Clip(ClipKind.INTER, null, INTER_BEATS, "so i started", "practising", null, "inter"))

        val order = all.map { it.task }.distinct()
        for (task in order) {
            val (t, s) = Sections.title(task)
            for (a in pickSection(all.filter { it.task == task }, hook, finale, ::ov)) {
                clips.add(Clip(ClipKind.ATTEMPT, a.id, ATTEMPT_BEATS, t, s, note(a), task.name))
            }
        }
        val (ft, fs) = Sections.title(star)
        clips.add(Clip(ClipKind.FINALE, finale.id, FINALE_BEATS, ft, fs, note(finale), "finale"))
        clips.add(Clip(ClipKind.END, finale.id, END_BEATS, "still learning", "what should i practise next?", null, "end"))
        return ShortPlan(clips)
    }

    /** First, a bad one, a good one and the best, in the order they happened. */
    fun pickSection(list: List<Attempt>, hook: Attempt, finale: Attempt, ov: (Attempt) -> Int): List<Attempt> {
        // The finale gets its own slot; the hook only repeats if there's nothing else.
        var src = list.filter { it.id != finale.id }
        if (src.size > 3) src = src.filter { it.id != hook.id }
        if (src.isEmpty()) return emptyList()
        val picked = LinkedHashSet<Attempt>()
        picked.add(src.first())
        val rest = src.drop(1)
        rest.minByOrNull(ov)?.let { picked.add(it) }
        rest.filter { it !in picked && ov(it) in 70..89 }.maxByOrNull(ov)?.let { picked.add(it) }
        rest.filter { it !in picked }.maxByOrNull(ov)?.let { picked.add(it) }
        return picked.sortedBy { it.startedAt }.take(4)
    }
}

/** Beat times in seconds. Past the end of the track it keeps counting at the same tempo. */
class BeatGrid(private val beats: DoubleArray, val bpm: Double) {
    private val period = 60.0 / bpm

    fun time(beat: Int): Double =
        if (beat < beats.size) beats[beat] else beats.last() + (beat - beats.size + 1) * period

    /** Index of the last beat at or before [t]. */
    fun beatAt(t: Double): Int {
        if (t >= beats.last()) return beats.size - 1 + floor((t - beats.last()) / period).toInt()
        var lo = 0
        var hi = beats.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (beats[mid] <= t) lo = mid else hi = mid - 1
        }
        return lo
    }

    companion object {
        fun uniform(bpm: Double, count: Int) = BeatGrid(DoubleArray(count) { it * 60.0 / bpm }, bpm)
    }
}

/** Where each clip sits in time. */
class Timeline(val plan: ShortPlan, val grid: BeatGrid) {
    val starts = IntArray(plan.clips.size)
    val duration: Double

    init {
        var b = 0
        for (i in plan.clips.indices) { starts[i] = b; b += plan.clips[i].beats }
        duration = grid.time(b)
    }

    fun clipStart(i: Int) = grid.time(starts[i])
    fun clipEnd(i: Int) = grid.time(starts[i] + plan.clips[i].beats)

    /** The clip playing at [t], clamped to the last one. */
    fun clipAt(t: Double): Int {
        for (i in plan.clips.indices) if (t < clipEnd(i)) return i
        return plan.clips.size - 1
    }

    /** When the stroke finishes replaying and the result lands (half-way through). */
    fun freeze(i: Int) = clipStart(i) + (clipEnd(i) - clipStart(i)) * 0.5
}
