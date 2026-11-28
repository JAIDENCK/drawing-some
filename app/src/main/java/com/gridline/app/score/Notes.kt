package com.gridline.app.score

import kotlin.math.roundToInt

/**
 * Writes the little lowercase caption for an attempt from its real measurements.
 * Returns null when nothing about the attempt stands out.
 */
object Notes {
    fun note(task: TaskType, s: Score, bestCircleOfSession: Boolean): String? {
        if (s.facts.noStroke) return "what was that"
        val round = task == TaskType.CIRCLE || task == TaskType.ELLIPSE
        // A circle that never closed says more than "bro." does.
        if (round && s.facts.coverage < 200) return "it didn't even close"
        if (s.overall < 10) return "bro."
        return when (task) {
            TaskType.LINE, TaskType.PARALLEL -> lineNote(task, s)
            TaskType.CIRCLE, TaskType.ELLIPSE -> roundNote(s, bestCircleOfSession && task == TaskType.CIRCLE)
            TaskType.RAYS, TaskType.BOX -> null
        }
    }

    private fun lineNote(task: TaskType, s: Score): String? {
        val straight = s.subs[0]
        val aim = s.subs[1]
        val ends = s.subs[2]
        val px = s.facts.endGap.roundToInt()
        return when {
            straight >= 88 && ends < 70 ->
                if (s.facts.endShort) "so straight. ${px}px short tho" else "so straight. missed by ${px}px tho"
            ends < 70 && task == TaskType.LINE ->
                if (s.facts.endShort) "${px}px short of the dot" else "missed the end by ${px}px"
            ends < 70 -> "started ${px}px off the dot"
            straight < 70 && aim >= 85 && ends >= 85 -> "wobbly but on target"
            else -> null
        }
    }

    private fun roundNote(s: Score, best: Boolean): String? = when {
        s.facts.coverage < 200 -> "it didn't even close"
        best -> "best one yet"
        s.facts.curledIn -> "it curled in"
        s.subs[2] >= 85 && s.overall < 70 -> "closed it at least"
        else -> null
    }
}
