package com.gridline.app.course

import android.content.Context
import java.time.LocalDate

/** Lesson completion, stars and XP, kept in SharedPreferences. */
class Progress(context: Context) {
    private val sp = context.getSharedPreferences("course", Context.MODE_PRIVATE)

    fun stars(lessonId: String) = sp.getInt("stars_$lessonId", 0)
    fun done(lessonId: String) = stars(lessonId) > 0

    /** Unlocked = first lesson, or the one before it is done. */
    fun unlocked(lessonId: String): Boolean {
        val all = Course.lessons
        val i = all.indexOfFirst { it.id == lessonId }
        return i <= 0 || done(all[i - 1].id)
    }

    /** First lesson not yet done, or null when the course is finished. */
    fun current(): String? = Course.lessons.firstOrNull { !done(it.id) }?.id

    fun complete(lessonId: String, stars: Int, xp: Int) {
        val today = LocalDate.now().toString()
        sp.edit()
            .putInt("stars_$lessonId", maxOf(stars, stars(lessonId)))
            .putInt("xp", totalXp + xp)
            .putInt("xp_$today", xpToday + xp)
            .apply()
    }

    val totalXp: Int get() = sp.getInt("xp", 0)
    val xpToday: Int get() = sp.getInt("xp_${LocalDate.now()}", 0)
    val dailyGoal: Int get() = sp.getInt("goal", 30)
    val lessonsDone: Int get() = Course.lessons.count { done(it.id) }
}
