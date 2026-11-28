package com.gridline.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.gridline.app.course.Course
import com.gridline.app.course.Progress
import com.gridline.app.drill.Drills
import com.gridline.app.ui.CourseMapView
import com.gridline.app.ui.History
import com.gridline.app.ui.Pal
import com.gridline.app.ui.Prefs
import com.gridline.app.ui.Ui
import java.time.LocalDate

/** Home: stats bar on top, Learn / Practice / Profile tabs, nav at the bottom. */
class MainActivity : Activity() {
    private lateinit var map: CourseMapView
    private lateinit var learn: ScrollView
    private lateinit var practice: ScrollView
    private lateinit var profile: ScrollView
    private lateinit var stats: LinearLayout
    private lateinit var nav: LinearLayout
    private var tab = 0
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.WHITE)
            fitsSystemWindows = true
        }
        stats = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, (12 * dp).toInt(), 0, (12 * dp).toInt())
        }
        root.addView(stats)
        root.addView(line())

        val body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        map = CourseMapView(this).apply {
            onLesson = { startActivity(LessonActivity.intent(this@MainActivity, it.id)) }
            onLocked = { Toast.makeText(this@MainActivity, "finish the one before it first", Toast.LENGTH_SHORT).show() }
        }
        learn = ScrollView(this).apply { addView(map) }
        practice = ScrollView(this)
        profile = ScrollView(this)
        body.addView(learn); body.addView(practice); body.addView(profile)

        root.addView(line())
        nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
        }
        root.addView(nav)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        map.refresh()
        renderStats()
        renderPractice()
        renderProfile()
        select(tab)
        if (tab == 0) learn.post { learn.smoothScrollTo(0, (map.currentNodeY() - learn.height / 2).toInt().coerceAtLeast(0)) }
    }

    private fun line() = View(this).apply {
        setBackgroundColor(Pal.BORDER)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (2 * dp).toInt())
    }

    private fun renderStats() {
        val p = Progress(this)
        val streak = History.streak(History(this).load())
        stats.removeAllViews()
        fun chip(s: String, color: Int) = TextView(this).apply {
            text = s; textSize = 19f; typeface = Pal.heavy; setTextColor(color)
            setPadding((22 * dp).toInt(), 0, (22 * dp).toInt(), 0)
        }
        stats.addView(chip("🔥 $streak", if (streak > 0) Pal.ORANGE else Pal.MUTED))
        stats.addView(chip("⚡ ${p.totalXp}", Pal.GOLD))
        stats.addView(chip("🎯 ${p.xpToday}/${p.dailyGoal} xp", if (p.xpToday >= p.dailyGoal) Pal.GREEN else Pal.BLUE))
    }

    private fun select(i: Int) {
        tab = i
        learn.visibility = if (i == 0) View.VISIBLE else View.GONE
        practice.visibility = if (i == 1) View.VISIBLE else View.GONE
        profile.visibility = if (i == 2) View.VISIBLE else View.GONE
        nav.removeAllViews()
        listOf("✏️  learn", "🎯  practice", "👤  profile").forEachIndexed { k, label ->
            nav.addView(TextView(this).apply {
                text = label; textSize = 15f; typeface = Pal.heavy; gravity = Gravity.CENTER
                isAllCaps = true
                setTextColor(if (k == i) Pal.BLUE else Pal.MUTED)
                setPadding(0, (12 * dp).toInt(), 0, (12 * dp).toInt())
                background = if (k == i) GradientDrawable().apply {
                    setColor(0xFFDDF4FF.toInt()); cornerRadius = 12 * dp
                    setStroke((2 * dp).toInt(), 0xFF84D8FF.toInt())
                } else null
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins((6 * dp).toInt(), 0, (6 * dp).toInt(), 0)
                }
                setOnClickListener { select(k) }
            })
        }
    }

    private fun column(scroll: ScrollView): LinearLayout {
        scroll.removeAllViews()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (8 * dp).toInt(), 0, (32 * dp).toInt())
        }
        scroll.addView(col)
        Ui.centerColumn(this, col)
        return col
    }

    private fun heading(col: LinearLayout, s: String) {
        col.addView(TextView(this).apply {
            text = s; textSize = 26f; typeface = Pal.heavy; setTextColor(Pal.TEXT)
            setPadding(0, (16 * dp).toInt(), 0, (6 * dp).toInt())
        })
    }

    private fun renderPractice() {
        val col = column(practice)
        val len = Prefs(this).sessionLength
        heading(col, "practice")
        Ui.row(this, col, "make a short", "turn today's attempts into a vertical video") {
            startActivity(ShortEditorActivity.intent(this, LocalDate.now().toString()))
        }
        Ui.row(this, col, "daily warm-up", "lines → ellipses → boxes, with mm-level numbers") {
            startActivity(DrillActivity.intent(this, Drills.warmupPlan(len)))
        }
        for (t in Drills.types) {
            Ui.row(this, col, Drills.title(t).lowercase(), Drills.blurb(t)) {
                startActivity(DrillActivity.intent(this, "$t:${Drills.reps(t, len)}"))
            }
        }
        Ui.row(this, col, "sketch", "free canvas: pressure pen, eraser, zoom, perspective guides") {
            startActivity(Intent(this, SketchActivity::class.java))
        }
    }

    private fun renderProfile() {
        val col = column(profile)
        val p = Progress(this)
        val recs = History(this).load()
        heading(col, "profile")
        val grid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(grid)
        fun stat(value: String, label: String, color: Int) {
            grid.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(Pal.WHITE); cornerRadius = 14 * dp; setStroke((2 * dp).toInt(), Pal.BORDER)
                }
                setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (12 * dp).toInt())
                }
                addView(TextView(this@MainActivity).apply { text = value; textSize = 22f; typeface = Pal.heavy; setTextColor(color) })
                addView(TextView(this@MainActivity).apply { text = label; textSize = 13f; setTextColor(Pal.MUTED) })
            })
        }
        stat("🔥 ${History.streak(recs)}", "day streak", Pal.ORANGE)
        stat("⚡ ${p.totalXp}", "total xp", Pal.GOLD)
        stat("${p.lessonsDone}/${Course.lessons.size}", "lessons", Pal.GREEN)
        Ui.row(this, col, "history", if (recs.isEmpty()) "nothing logged yet" else "${recs.size} sessions logged") {
            startActivity(Intent(this, HistoryActivity::class.java))
        }
        Ui.row(this, col, "session length: ${Drills.lengthNames[Prefs(this).sessionLength].lowercase()}", "reps per practice drill") { pickLength() }
        Ui.row(this, col, "settings", "pen only, hover cursor, ink prediction, pen buttons") { showSettings() }
        Ui.row(this, col, "pen & tips", "side buttons, and what the numbers mean") { showTips() }
    }

    private fun pickLength() {
        val p = Prefs(this)
        AlertDialog.Builder(this)
            .setTitle("Session length")
            .setSingleChoiceItems(Drills.lengthNames, p.sessionLength) { d, which ->
                p.sessionLength = which
                d.dismiss()
                renderProfile()
            }
            .show()
    }

    private fun showSettings() {
        val p = Prefs(this)
        val items = arrayOf(
            "Pen only (fingers pan and zoom, never draw)",
            "Hover cursor",
            "Ink prediction (hides some lag, Android 14+)",
            "Swap pen side buttons",
        )
        val checked = booleanArrayOf(p.penOnly, p.hover, p.predict, p.swapButtons)
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setMultiChoiceItems(items, checked) { _, which, on ->
                when (which) {
                    0 -> p.penOnly = on
                    1 -> p.hover = on
                    2 -> p.predict = on
                    3 -> p.swapButtons = on
                }
            }
            .setPositiveButton("Done", null)
            .show()
    }

    private fun showTips() {
        val msg = """
            LESSONS
            Each exercise starts with a short demo on loop: ghost passes, then the stroke. It stops the moment your pen touches the screen. "Watch again" brings it back.
            Every attempt gets three scores out of 100 and their average. 85+ is clean, 70+ counts, below that costs a heart and the exercise comes back at the end.

            PEN BUTTONS (practice and sketch)
            First side button: undo (drills), hold to erase (sketch). Second: Check / Next box (drills), undo (sketch). Swap them in Settings. If a button opens a Wacom or system menu, set it back to default in the tablet's pen settings.

            HOW TO PRACTISE
            Ghost the motion two or three times above the screen, then draw it in one go.
            Long lines come from the shoulder. Keep the wrist quiet.
            Don't fix a bad line by stroking over it. Draw a new one.
        """.trimIndent()
        AlertDialog.Builder(this).setTitle("Pen & tips").setMessage(msg).setPositiveButton("OK", null).show()
    }
}
