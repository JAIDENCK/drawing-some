package com.gridline.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.gridline.app.score.Attempt
import com.gridline.app.score.Notes
import com.gridline.app.score.Score
import com.gridline.app.score.Sessions
import com.gridline.app.score.TaskType
import com.gridline.app.score.score
import com.gridline.app.ui.ChunkyButton
import com.gridline.app.ui.Pal
import com.gridline.app.ui.ReorderList
import com.gridline.app.video.AudioMix
import com.gridline.app.video.BeatGrid
import com.gridline.app.video.ClipKind
import com.gridline.app.video.Exporter
import com.gridline.app.video.Highlights
import com.gridline.app.video.Music
import com.gridline.app.video.PreviewPlayer
import com.gridline.app.video.PreviewView
import com.gridline.app.video.Sections
import com.gridline.app.video.ShortAssets
import com.gridline.app.video.ShortPlan
import com.gridline.app.video.ShortRenderer
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Timeline editor for a Short: preview, reorder/swap/remove clips, edit titles and notes, export. */
class ShortEditorActivity : Activity() {
    private val dp get() = resources.displayMetrics.density
    private lateinit var assets: ShortAssets
    private lateinit var grid: BeatGrid
    private var attempts: List<Attempt> = emptyList()
    private var byId: Map<Long, Attempt> = emptyMap()
    private var scores: Map<Long, Score> = emptyMap()
    private var plan = ShortPlan(ArrayList())
    private var day: LocalDate = LocalDate.now()

    private lateinit var preview: PreviewView
    private lateinit var player: PreviewPlayer
    private lateinit var playBtn: ChunkyButton
    private lateinit var timeText: TextView
    private lateinit var list: ReorderList
    private lateinit var titlesBox: LinearLayout
    private lateinit var dayText: TextView
    private lateinit var exportBtn: ChunkyButton
    private val ui = Handler(Looper.getMainLooper())
    private var mixGeneration = 0
    private var pcm: ShortArray? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        assets = ShortAssets(this)
        grid = Music.grid(this)
        day = intent.getStringExtra(EXTRA_DAY)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        buildUi()
        player = PreviewPlayer(preview)
        player.onTime = { t, d -> ui.post { timeText.text = "${fmt(t)} / ${fmt(d)}" } }
        load(day)
    }

    override fun onPause() {
        super.onPause()
        player.pause()
        playBtn.text = "play"
    }

    override fun onDestroy() {
        super.onDestroy()
        player.release()
    }

    // ---- data -------------------------------------------------------------

    private fun load(d: LocalDate) {
        day = d
        dayText.text = "attempts from ${if (d == LocalDate.now()) "today" else d.toString()} · tap to change"
        thread {
            val sessions = Sessions(this).forDay(d)
            val all = sessions.flatMap { it.attempts }.sortedBy { it.startedAt }
            val sc = all.associate { it.id to score(it) }
            ui.post {
                attempts = all
                byId = all.associateBy { it.id }
                scores = sc
                plan = Highlights.pick(all, sc)
                if (all.isEmpty()) {
                    Toast.makeText(this, "no attempts that day. finish a lesson first.", Toast.LENGTH_LONG).show()
                }
                exportBtn.isEnabled = plan.clips.isNotEmpty()
                rebuild(titles = true)
            }
        }
    }

    private fun pickDay() {
        thread {
            val days = Sessions(this).all().map { it.day }.distinct().sortedDescending()
            ui.post {
                if (days.isEmpty()) {
                    Toast.makeText(this, "nothing recorded yet", Toast.LENGTH_SHORT).show()
                    return@post
                }
                AlertDialog.Builder(this)
                    .setTitle("which day?")
                    .setItems(days.map { if (it == LocalDate.now()) "today" else it.toString() }.toTypedArray()) { _, i -> load(days[i]) }
                    .show()
            }
        }
    }

    /** Rebuilds the renderer, the clip list and (in the background) the preview audio. */
    private fun rebuild(titles: Boolean = false) {
        val r = ShortRenderer(assets, plan, byId, scores, grid)
        player.renderer = r
        renderClips()
        if (titles) renderTitles()
        remix(r)
    }

    private fun remix(r: ShortRenderer) {
        val gen = ++mixGeneration
        val music = plan.music
        thread {
            val m = if (music) Music.decode(this) else null
            val p = AudioMix.mix(r.timeline.duration, m, r.cues())
            ui.post {
                if (gen == mixGeneration) {
                    pcm = p
                    player.setAudio(p)
                }
            }
        }
    }

    // ---- layout ------------------------------------------------------------

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.WHITE)
            fitsSystemWindows = true
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
        }
        bar.addView(TextView(this).apply {
            text = "✕"; textSize = 24f; setTextColor(0xFFAFAFAF.toInt())
            setPadding((10 * dp).toInt(), 0, (16 * dp).toInt(), 0)
            setOnClickListener { finish() }
        })
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(this).apply { text = "make a short"; textSize = 22f; typeface = Pal.heavy; setTextColor(Pal.TEXT) })
        dayText = TextView(this).apply { textSize = 13f; setTextColor(Pal.BLUE); setOnClickListener { pickDay() } }
        titleCol.addView(dayText)
        bar.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        exportBtn = ChunkyButton(this).apply { text = "export"; style(Pal.GREEN); setOnClickListener { export() } }
        bar.addView(exportBtn, LinearLayout.LayoutParams((160 * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bar)
        root.addView(View(this).apply { setBackgroundColor(Pal.BORDER) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (2 * dp).toInt()))

        val landscape = resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels
        val body = LinearLayout(this).apply { orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Preview side.
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
        }
        val holder = FrameLayout(this)
        preview = PreviewView(this)
        holder.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        left.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        playBtn = ChunkyButton(this).apply {
            text = "play"; style(Pal.BLUE)
            setOnClickListener {
                if (player.playing) { player.pause(); text = "play" } else { player.play(); text = "pause" }
            }
        }
        controls.addView(playBtn, LinearLayout.LayoutParams((130 * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT))
        controls.addView(ChunkyButton(this).apply {
            text = "restart"; style(Pal.WHITE, Pal.BLUE)
            setOnClickListener { player.seek(0.0) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = (10 * dp).toInt() })
        timeText = TextView(this).apply { textSize = 14f; setTextColor(Pal.MUTED); setPadding((14 * dp).toInt(), 0, 0, 0) }
        controls.addView(timeText)
        left.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (10 * dp).toInt() })

        // Timeline side.
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (40 * dp).toInt())
        }
        scroll.addView(col)
        col.addView(Switch(this).apply {
            text = "music"; textSize = 17f; typeface = Pal.heavy; setTextColor(Pal.TEXT); isChecked = true
            setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
            setOnCheckedChangeListener { _, on -> plan.music = on; player.renderer?.let { remix(it) } }
        })
        col.addView(header("titles"))
        titlesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(titlesBox)
        col.addView(header("clips · drag ≡ to reorder, tap to edit"))
        list = ReorderList(this)
        list.onMove = { from, to ->
            val c = plan.clips.removeAt(from)
            plan.clips.add(to, c)
        }
        list.onDrop = { rebuild() }
        col.addView(list)

        if (landscape) {
            body.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.42f))
            body.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.58f))
        } else {
            body.addView(left, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.5f))
            body.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.5f))
        }
        setContentView(root)
    }

    private fun header(s: String) = TextView(this).apply {
        text = s; textSize = 14f; typeface = Pal.heavy; isAllCaps = true; setTextColor(Pal.MUTED)
        setPadding(0, (18 * dp).toInt(), 0, (8 * dp).toInt())
    }

    private fun renderTitles() {
        titlesBox.removeAllViews()
        val seen = LinkedHashMap<String, Pair<String, String>>()
        for (c in plan.clips) if (c.section !in seen) seen[c.section] = c.title to c.subtitle
        for ((section, pair) in seen) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val t = field(pair.first)
            val s = field(pair.second)
            val watcher = object : TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    plan.retitle(section, t.text.toString().lowercase(), s.text.toString().lowercase())
                    // The renderer reads titles live from the plan; no rebuild needed.
                }
            }
            t.addTextChangedListener(watcher)
            s.addTextChangedListener(watcher)
            row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(s, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { leftMargin = (8 * dp).toInt() })
            titlesBox.addView(row)
        }
    }

    private fun field(v: String) = EditText(this).apply {
        setText(v); textSize = 15f; setTextColor(Pal.TEXT); setSingleLine()
        background = GradientDrawable().apply { setColor(0xFFF7F7F7.toInt()); cornerRadius = 10 * dp; setStroke((2 * dp).toInt(), Pal.BORDER) }
        setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun renderClips() {
        list.removeAllViews()
        plan.clips.forEachIndexed { index, c ->
            val sc = c.attemptId?.let { scores[it] }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply { setColor(Pal.WHITE); cornerRadius = 14 * dp; setStroke((2 * dp).toInt(), Pal.BORDER) }
                setPadding((6 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (8 * dp).toInt()
                }
            }
            val handle = TextView(this).apply {
                text = "≡"; textSize = 26f; setTextColor(0xFFAFAFAF.toInt()); gravity = Gravity.CENTER
                setPadding((10 * dp).toInt(), 0, (10 * dp).toInt(), 0)
            }
            handle.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) list.startDrag(row, e.rawY)
                true
            }
            row.addView(handle)
            val badge = TextView(this).apply {
                text = sc?.overall?.toString() ?: "–"
                textSize = 16f; typeface = Pal.heavy; setTextColor(Pal.WHITE); gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(sc?.let { ShortRenderer.labelColor(it.label) } ?: 0xFFBDBDBD.toInt())
                }
            }
            row.addView(badge, LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt()).apply { rightMargin = (12 * dp).toInt() })
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val kind = when (c.kind) {
                ClipKind.HOOK -> "hook · ${c.subtitle}"
                ClipKind.INTER -> "${c.title} ${c.subtitle}"
                ClipKind.ATTEMPT -> c.title
                ClipKind.FINALE -> "finale · best one"
                ClipKind.END -> "end card · ${c.title}"
            }
            texts.addView(TextView(this).apply { text = "${index + 1}. $kind"; textSize = 16f; typeface = Pal.heavy; setTextColor(Pal.TEXT) })
            texts.addView(TextView(this).apply {
                text = c.note?.let { "“$it”" } ?: "no note"
                textSize = 14f; setTextColor(if (c.note == null) 0xFFBDBDBD.toInt() else Pal.MUTED)
            })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply { text = "${c.beats} beats"; textSize = 13f; setTextColor(0xFFBDBDBD.toInt()) })
            row.setOnClickListener { editClip(plan.clips.indexOf(c)) }
            list.addView(row)
        }
    }

    // ---- editing -------------------------------------------------------------

    private fun editClip(i: Int) {
        if (i < 0) return
        val c = plan.clips[i]
        val actions = ArrayList<Pair<String, () -> Unit>>()
        if (c.attemptId != null && c.kind != ClipKind.END) {
            actions.add("edit note" to { editNote(i) })
            actions.add("swap for another attempt" to { swap(i) })
        }
        if (c.kind == ClipKind.INTER || c.kind == ClipKind.END || c.kind == ClipKind.HOOK) {
            actions.add("edit title" to { editTitle(i) })
        }
        if (plan.clips.size > 1) actions.add("remove" to { plan.clips.removeAt(i); rebuild(titles = true) })
        actions.add("preview from here" to { player.seek(player.renderer?.timeline?.clipStart(i) ?: 0.0) })
        AlertDialog.Builder(this)
            .setItems(actions.map { it.first }.toTypedArray()) { _, k -> actions[k].second() }
            .show()
    }

    private fun editNote(i: Int) {
        val c = plan.clips[i]
        val input = field(c.note ?: "")
        AlertDialog.Builder(this)
            .setTitle("note")
            .setView(pad(input))
            .setPositiveButton("save") { _, _ ->
                c.note = input.text.toString().trim().lowercase().ifEmpty { null }
                rebuild()
            }
            .setNegativeButton("cancel", null)
            .show()
    }

    private fun editTitle(i: Int) {
        val c = plan.clips[i]
        val t = field(c.title)
        val s = field(c.subtitle)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(t); addView(s.apply { (layoutParams as LinearLayout.LayoutParams).topMargin = (8 * dp).toInt() }) }
        AlertDialog.Builder(this)
            .setTitle("title")
            .setView(pad(box))
            .setPositiveButton("save") { _, _ ->
                plan.retitle(c.section, t.text.toString().lowercase(), s.text.toString().lowercase())
                rebuild(titles = true)
            }
            .setNegativeButton("cancel", null)
            .show()
    }

    private fun swap(i: Int) {
        val c = plan.clips[i]
        val cur = c.attemptId?.let { byId[it] } ?: return
        val options = attempts.filter { it.task == cur.task }
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        val labels = options.map { a ->
            val s = scores[a.id]
            "${s?.overall ?: 0} · ${s?.label?.text ?: ""} · ${timeFmt.format(Date(a.startedAt))}" + if (a.id == cur.id) "  (current)" else ""
        }
        AlertDialog.Builder(this)
            .setTitle("swap with")
            .setItems(labels.toTypedArray()) { _, k ->
                val a = options[k]
                c.attemptId = a.id
                val best = attempts.filter { it.task == TaskType.CIRCLE }.maxByOrNull { scores[it.id]?.overall ?: 0 }?.id
                c.note = scores[a.id]?.let { Notes.note(a.task, it, a.id == best) }
                if (c.kind == ClipKind.HOOK) c.subtitle = Sections.hookLine(a.task)
                // The end card freezes on the finale drawing.
                if (c.kind == ClipKind.FINALE) plan.clips.filter { it.kind == ClipKind.END }.forEach { it.attemptId = a.id }
                rebuild()
            }
            .show()
    }

    private fun pad(v: View) = FrameLayout(this).apply {
        setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), 0)
        addView(v)
    }

    // ---- export ----------------------------------------------------------------

    private fun export() {
        val r = ShortRenderer(assets, plan, byId, scores, grid)
        player.pause(); playBtn.text = "play"
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        val pct = TextView(this).apply { textSize = 15f; setTextColor(Pal.MUTED); text = "mixing audio…" }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(bar); addView(pct) }
        val exporter = java.util.concurrent.atomic.AtomicReference<Exporter?>(null)
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val dialog = AlertDialog.Builder(this)
            .setTitle("making your short")
            .setView(pad(box))
            .setCancelable(false)
            .setNegativeButton("cancel") { _, _ -> cancelled.set(true); exporter.get()?.cancelled?.set(true) }
            .show()
        val music = plan.music
        thread {
            val result = runCatching {
                val m = if (music) Music.decode(this) else null
                val audio = AudioMix.mix(r.timeline.duration, m, r.cues())
                if (cancelled.get()) return@runCatching null
                val ex = Exporter(this, r, audio)
                exporter.set(ex)
                if (cancelled.get()) ex.cancelled.set(true)
                ex.run { p ->
                    ui.post {
                        bar.progress = (p * 1000).toInt()
                        pct.text = "${(p * 100).toInt()}%"
                    }
                }
            }
            ui.post {
                dialog.dismiss()
                result.onSuccess { uri -> if (uri != null) share(uri) }
                result.onFailure { e -> Toast.makeText(this, "export failed: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun share(uri: Uri) {
        Toast.makeText(this, "saved to Movies/Gridline", Toast.LENGTH_SHORT).show()
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "share your short"))
    }

    private fun fmt(t: Double): String {
        val s = t.toInt()
        return "${s / 60}:${"%02d".format(s % 60)}"
    }

    companion object {
        private const val EXTRA_DAY = "day"
        fun intent(c: Context, day: String): Intent = Intent(c, ShortEditorActivity::class.java).putExtra(EXTRA_DAY, day)
    }
}
