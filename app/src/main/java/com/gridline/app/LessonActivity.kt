package com.gridline.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.TextView
import com.gridline.app.course.Course
import com.gridline.app.course.ExerciseSpec
import com.gridline.app.course.Exercises
import com.gridline.app.course.Lesson
import com.gridline.app.course.Progress
import com.gridline.app.lesson.LessonCanvas
import com.gridline.app.score.Attempt
import com.gridline.app.score.Label
import com.gridline.app.score.Notes
import com.gridline.app.score.Session
import com.gridline.app.score.Sessions
import com.gridline.app.score.TaskType
import com.gridline.app.score.score
import com.gridline.app.ui.ChunkyButton
import com.gridline.app.ui.Confetti
import com.gridline.app.ui.History
import com.gridline.app.ui.Pal
import com.gridline.app.ui.Prefs
import com.gridline.app.ui.ProgressPill
import com.gridline.app.ui.SessionRecord
import java.util.Random
import kotlin.concurrent.thread

/** One lesson: a queue of exercises, five hearts, missed ones come back at the end. */
class LessonActivity : Activity(), LessonCanvas.Listener {
    private lateinit var lesson: Lesson
    private lateinit var canvas: LessonCanvas
    private lateinit var progress: ProgressPill
    private lateinit var heartsView: TextView
    private lateinit var prompt: TextView
    private lateinit var hint: TextView
    private lateinit var watchBtn: ChunkyButton
    private lateinit var undoBtn: ChunkyButton
    private lateinit var checkBtn: ChunkyButton
    private lateinit var sheet: LinearLayout

    private val queue = ArrayDeque<ExerciseSpec>()
    private var current: ExerciseSpec? = null
    private var initialCount = 0
    private var passed = 0
    private var clean = 0
    private var mistakes = 0
    private var hearts = MAX_HEARTS
    private var exerciseStart = 0L
    private val lessonStart = SystemClock.elapsedRealtime()
    private val rnd = Random()
    private lateinit var session: Session
    private var started = false
    private var finished = false
    private var lastSize = 0 to 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lesson = Course.lesson(intent.getStringExtra(EXTRA_LESSON) ?: "") ?: Course.lessons.first()
        setContentView(R.layout.activity_lesson)
        canvas = findViewById(R.id.canvas)
        progress = findViewById(R.id.progress)
        heartsView = findViewById(R.id.hearts)
        prompt = findViewById(R.id.prompt)
        hint = findViewById(R.id.hint)
        watchBtn = findViewById(R.id.watch)
        undoBtn = findViewById(R.id.undo)
        checkBtn = findViewById(R.id.check)
        sheet = findViewById(R.id.sheet)

        prompt.typeface = Pal.heavy
        heartsView.typeface = Pal.heavy
        watchBtn.style(Pal.WHITE, Pal.BLUE)
        undoBtn.style(Pal.WHITE, Pal.MUTED)
        checkBtn.style(Pal.GREEN)

        val card = findViewById<View>(R.id.card)
        card.background = GradientDrawable().apply {
            setColor(Pal.WHITE); cornerRadius = Pal.dp(this@LessonActivity, 20f)
            setStroke(Pal.dp(this@LessonActivity, 2f).toInt(), Pal.BORDER)
        }
        card.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, Pal.dp(this@LessonActivity, 20f))
        }
        card.clipToOutline = true
        val pad = Pal.dp(this, 2f).toInt()
        card.setPadding(pad, pad, pad, pad)

        canvas.penOnly = Prefs(this).penOnly
        canvas.listener = this

        queue.addAll(lesson.exercises)
        initialCount = queue.size
        val now = System.currentTimeMillis()
        session = Session(now, lesson.id, now)

        findViewById<View>(R.id.close).setOnClickListener { confirmQuit() }
        watchBtn.setOnClickListener { canvas.startDemo() }
        undoBtn.setOnClickListener { canvas.undoStroke(); refreshButtons() }
        checkBtn.setOnClickListener { evaluate() }
        findViewById<ChunkyButton>(R.id.continueBtn).setOnClickListener { afterSheet() }
        updateHearts()
    }

    // ---- flow -------------------------------------------------------------

    override fun onReady(w: Int, h: Int) {
        if (!started) {
            started = true
            lastSize = w to h
            canvas.post { next() }
        } else if (lastSize != (w to h) && sheet.visibility != View.VISIBLE && !finished) {
            // Rotated: lay the same exercise out again for the new size.
            lastSize = w to h
            current?.let { s -> canvas.post { show(s) } }
        }
    }

    private fun next() {
        val s = queue.removeFirstOrNull() ?: return complete()
        show(s)
    }

    private fun show(s: ExerciseSpec) {
        current = s
        val g = Exercises.make(s, canvas.width.toFloat(), canvas.height.toFloat(), resources.displayMetrics.density, rnd)
        canvas.load(s, g)
        prompt.text = s.prompt
        hint.text = s.hint
        exerciseStart = System.currentTimeMillis()
        refreshButtons()
    }

    private fun refreshButtons() {
        val multi = current?.multiStroke == true
        undoBtn.visibility = if (multi) View.VISIBLE else View.GONE
        checkBtn.visibility = if (multi) View.VISIBLE else View.INVISIBLE
        checkBtn.isEnabled = canvas.strokeCount > 0
        undoBtn.isEnabled = canvas.strokeCount > 0
    }

    override fun onPenDown() {}

    override fun onStrokeDone(strokeCount: Int) {
        if (current?.multiStroke == true) refreshButtons() else evaluate()
    }

    private fun evaluate() {
        val s = current ?: return
        if (canvas.locked) return
        val raw = Attempt(
            System.currentTimeMillis(), s.task, canvas.width, canvas.height, canvas.guides,
            canvas.points.toList(), canvas.breaks.toList(), 0, exerciseStart, lesson.id,
        )
        val sc = score(raw)
        val attempt = raw.copy(appScore = sc.overall)
        val earlierBest = session.attempts.filter { it.task == s.task }.maxOfOrNull { it.appScore }
        session.attempts.add(attempt)
        saveSession()

        canvas.locked = true
        canvas.reveal = true
        canvas.stopDemo()
        checkBtn.isEnabled = false
        undoBtn.isEnabled = false

        val best = s.task == TaskType.CIRCLE && earlierBest != null && sc.overall > earlierBest && sc.passed
        val note = Notes.note(s.task, sc, best)
        if (sc.passed) {
            passed++
            if (sc.label == Label.CLEAN) clean++
            buzz(true)
        } else {
            mistakes++
            hearts--
            queue.addLast(s)
            updateHearts()
            buzz(false)
        }
        progress.setProgress(passed.toFloat() / initialCount)
        showSheet(sc.label, sc.overall, sc.names.zip(sc.subs), note)
    }

    private fun showSheet(label: Label, overall: Int, subs: List<Pair<String, Int>>, note: String?) {
        val (bg, fg, btn) = when (label) {
            Label.CLEAN -> Triple(Pal.GREEN_BG, Pal.GREEN_LIP, Pal.GREEN)
            Label.CLOSE -> Triple(Pal.YELLOW_BG, Pal.YELLOW_TEXT, Pal.GOLD)
            Label.NOT_QUITE -> Triple(Pal.RED_BG, Pal.RED_LIP, Pal.RED)
        }
        sheet.setBackgroundColor(bg)
        findViewById<TextView>(R.id.sheetTitle).apply {
            text = when (label) {
                Label.CLEAN -> "clean!"
                Label.CLOSE -> "close. that counts."
                Label.NOT_QUITE -> "not quite"
            }
            setTextColor(fg); typeface = Pal.heavy
        }
        findViewById<TextView>(R.id.sheetScores).apply {
            text = "$overall   ·   " + subs.joinToString("   ·   ") { "${it.first} ${it.second}" }
            setTextColor(fg); typeface = Pal.bold
        }
        findViewById<TextView>(R.id.sheetNote).apply {
            text = note ?: if (label == Label.NOT_QUITE) "it'll come back at the end. green is what it should've been." else ""
            visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
            setTextColor(fg)
        }
        findViewById<ChunkyButton>(R.id.continueBtn).style(btn)
        sheet.visibility = View.VISIBLE
        sheet.translationY = Pal.dp(this, 260f)
        sheet.animate().translationY(0f).setDuration(220).start()
    }

    private fun afterSheet() {
        sheet.animate().translationY(sheet.height.toFloat()).setDuration(160).withEndAction {
            sheet.visibility = View.GONE
        }.start()
        when {
            hearts <= 0 -> outOfHearts()
            queue.isEmpty() -> complete()
            else -> next()
        }
    }

    private fun updateHearts() {
        heartsView.text = "♥ $hearts"
    }

    private fun buzz(ok: Boolean) {
        val c = if (Build.VERSION.SDK_INT >= 30) {
            if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT
        } else HapticFeedbackConstants.VIRTUAL_KEY
        canvas.performHapticFeedback(c)
    }

    private fun saveSession() {
        val copy = Session(session.id, session.lessonId, session.startedAt, ArrayList(session.attempts))
        val store = Sessions(this)
        thread { store.save(copy) }
    }

    // ---- end screens --------------------------------------------------------

    private fun complete() {
        if (finished) return
        finished = true
        val attempts = session.attempts.size
        val accuracy = if (attempts == 0) 0 else passed * 100 / attempts
        val xp = 10 + clean + if (mistakes == 0) 5 else 0
        val stars = when {
            accuracy >= 90 -> 3
            accuracy >= 70 -> 2
            else -> 1
        }
        val secs = ((SystemClock.elapsedRealtime() - lessonStart) / 1000).toInt()
        Progress(this).complete(lesson.id, stars, xp)
        History(this).add(
            SessionRecord(System.currentTimeMillis(), "lesson", attempts, secs, mapOf("xp" to xp.toDouble(), "accuracy" to accuracy.toDouble())),
        )
        showDone(
            badge = "★".repeat(stars) + "☆".repeat(3 - stars),
            title = "lesson complete!",
            sub = if (mistakes == 0) "no mistakes. go off." else "${lesson.title} · done",
            tiles = listOf(
                Triple("total xp", "⚡ $xp", Pal.GOLD),
                Triple("accuracy", "◎ $accuracy%", Pal.GREEN),
                Triple("time", "◷ ${secs / 60}:${"%02d".format(secs % 60)}", Pal.BLUE),
            ),
            primary = "continue" to { finish() },
        )
        findViewById<Confetti>(R.id.confetti).post { findViewById<Confetti>(R.id.confetti).burst() }
    }

    private fun outOfHearts() {
        if (finished) return
        finished = true
        showDone(
            badge = "♡",
            title = "out of hearts",
            sub = "every miss is still practice. they're saved for your short.",
            tiles = emptyList(),
            primary = "try again" to { startActivity(intent(this, lesson.id)); finish() },
        )
        findViewById<TextView>(R.id.doneTitle).setTextColor(Pal.RED)
    }

    private fun showDone(badge: String, title: String, sub: String, tiles: List<Triple<String, String, Int>>, primary: Pair<String, () -> Unit>) {
        findViewById<View>(R.id.lessonPane).visibility = View.GONE
        sheet.visibility = View.GONE
        findViewById<View>(R.id.donePane).visibility = View.VISIBLE
        findViewById<TextView>(R.id.doneBadge).apply { text = badge; setTextColor(Pal.GOLD) }
        findViewById<TextView>(R.id.doneTitle).apply { text = title; typeface = Pal.heavy }
        findViewById<TextView>(R.id.doneSub).text = sub
        val row = findViewById<LinearLayout>(R.id.tiles)
        row.removeAllViews()
        for ((label, value, color) in tiles) row.addView(tile(label, value, color))
        findViewById<ChunkyButton>(R.id.doneContinue).apply {
            text = primary.first
            style(Pal.GREEN)
            setOnClickListener { primary.second() }
        }
        findViewById<ChunkyButton>(R.id.doneShort).apply {
            style(Pal.WHITE, Pal.BLUE)
            visibility = if (session.attempts.isEmpty()) View.GONE else View.VISIBLE
            setOnClickListener {
                startActivity(ShortEditorActivity.intent(this@LessonActivity, session.day.toString()))
                finish()
            }
        }
    }

    private fun tile(label: String, value: String, color: Int): View {
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(color); cornerRadius = 16 * d }
            setPadding((3 * d).toInt(), 0, (3 * d).toInt(), (3 * d).toInt())
            layoutParams = LinearLayout.LayoutParams((140 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            }
        }
        box.addView(TextView(this).apply {
            text = label; isAllCaps = true; textSize = 13f; typeface = Pal.heavy; setTextColor(Pal.WHITE)
            gravity = Gravity.CENTER; setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt())
        })
        box.addView(TextView(this).apply {
            text = value; textSize = 20f; typeface = Pal.heavy; setTextColor(color); gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(Pal.WHITE); cornerRadius = 13 * d }
            setPadding(0, (14 * d).toInt(), 0, (14 * d).toInt())
        })
        return box
    }

    private fun confirmQuit() {
        if (finished || session.attempts.isEmpty()) { finish(); return }
        AlertDialog.Builder(this)
            .setTitle("quit this lesson?")
            .setMessage("you'll lose lesson progress. your attempts stay saved for shorts.")
            .setPositiveButton("quit") { _, _ -> finish() }
            .setNegativeButton("keep going", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (finished) super.onBackPressed() else confirmQuit()
    }

    companion object {
        const val MAX_HEARTS = 5
        private const val EXTRA_LESSON = "lesson"
        fun intent(c: Context, lessonId: String): Intent =
            Intent(c, LessonActivity::class.java).putExtra(EXTRA_LESSON, lessonId)
    }
}
