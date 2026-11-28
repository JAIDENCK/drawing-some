package com.gridline.app.video

import android.graphics.Bitmap
import android.graphics.Canvas
import com.gridline.app.score.Attempt
import com.gridline.app.score.CircleG
import com.gridline.app.score.Dot
import com.gridline.app.score.Guides
import com.gridline.app.score.Pt
import com.gridline.app.score.Seg
import com.gridline.app.score.TaskType
import com.gridline.app.score.score
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Renders a sample Short from a synthetic session to PNG frames + a WAV, so the
 * look can be checked without a device. Skipped unless -Dgridline.render=<dir>.
 *
 *   ./gradlew testDebugUnitTest --tests '*ShortRenderTest*' -Dgridline.render=/tmp/out [-Dgridline.music=/tmp/music.f32]
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShortRenderTest {
    private val w = 1600
    private val h = 1100
    private val rnd = Random(3)
    private var clock = 1_700_000_000_000L

    private fun pts(xy: List<Pair<Double, Double>>, msPer: Long = 8): List<Pt> {
        val t0 = clock
        clock += xy.size * msPer + 4000
        return xy.mapIndexed { i, (x, y) -> Pt(x.toFloat(), y.toFloat(), t0 + i * msPer, 0.6f) }
    }

    /** A hand-drawn-ish line: bow, tremor, and ends that can stop short or overshoot. */
    private fun line(ax: Double, ay: Double, bx: Double, by: Double, bow: Double, shake: Double, endShort: Double): List<Pt> {
        val n = 70
        val len = hypot(bx - ax, by - ay)
        val ux = (bx - ax) / len; val uy = (by - ay) / len
        val ph = rnd.nextDouble() * 6
        return pts(List(n) { i ->
            val u = i / (n - 1.0)
            val along = u * (len - endShort)
            val side = bow * sin(PI * u) + shake * (sin(u * 23 + ph) + 0.6 * sin(u * 41 + 2 * ph)) + rnd.nextGaussian() * shake * 0.3
            (ax + ux * along - uy * side) to (ay + uy * along + ux * side)
        })
    }

    private fun circle(cx: Double, cy: Double, r: Double, sweep: Double, wobble: Double, curl: Boolean): List<Pt> {
        val n = 140
        val a0 = rnd.nextDouble() * 2 * PI
        val ph = rnd.nextDouble() * 6
        return pts(List(n) { i ->
            val u = i / (n - 1.0)
            val a = a0 + Math.toRadians(sweep) * u
            var rr = r * (1 + wobble * sin(2 * a + ph) + wobble * 0.5 * sin(5 * a)) + rnd.nextGaussian() * 1.2
            if (curl && u > 0.85) rr *= 1 - (u - 0.85) / 0.15 * 0.4
            (cx + rr * cos(a)) to (cy + rr * sin(a))
        }, 9)
    }

    private var nextId = 1L
    private fun att(task: TaskType, g: Guides, p: List<Pt>) =
        Attempt(nextId++, task, w, h, g, p, listOf(0), 0, p.first().tMs)

    private fun session(): List<Attempt> {
        val out = ArrayList<Attempt>()
        val r = 18f
        // Lines: getting better, with one that stops short.
        val lineSpecs = listOf(
            doubleArrayOf(9.0, 7.0, 0.0), doubleArrayOf(14.0, 4.0, 6.0), doubleArrayOf(3.0, 1.2, 40.0),
            doubleArrayOf(5.0, 2.5, 0.0), doubleArrayOf(1.5, 0.8, 4.0), doubleArrayOf(2.0, 0.6, 0.0),
        )
        for (s in lineSpecs) {
            val ax = 250.0 + rnd.nextInt(200); val ay = 250.0 + rnd.nextInt(500)
            val bx = 1150.0 + rnd.nextInt(250); val by = 300.0 + rnd.nextInt(500)
            val g = Guides(dots = listOf(Dot(ax.toFloat(), ay.toFloat(), r), Dot(bx.toFloat(), by.toFloat(), r)))
            out.add(att(TaskType.LINE, g, line(ax, ay, bx, by, s[0], s[1], s[2])))
        }
        // Parallels.
        for (k in 0 until 4) {
            val ang = 0.35 + rnd.nextDouble() * 0.4
            val len = 600.0
            val ref = Seg(300f, 250f, (300 + cos(ang) * len).toFloat(), (250 + sin(ang) * len).toFloat())
            val sx = 280.0; val sy = 620.0
            val off = Math.toRadians(listOf(9.0, 4.0, 1.5, 0.5)[k])
            val g = Guides(dots = listOf(Dot(sx.toFloat(), sy.toFloat(), r)), ref = ref,
                solution = listOf(Seg(sx.toFloat(), sy.toFloat(), (sx + cos(ang) * len).toFloat(), (sy + sin(ang) * len).toFloat())))
            out.add(att(TaskType.PARALLEL, g, line(sx, sy, sx + cos(ang + off) * len, sy + sin(ang + off) * len, listOf(6.0, 4.0, 2.0, 1.0)[k], 1.0, 0.0)))
        }
        // Circles: a scribble, a curl, wobbly ones, then a good one.
        val circleSpecs = listOf(
            Triple(120.0, 0.14, false), Triple(345.0, 0.06, true), Triple(330.0, 0.08, false),
            Triple(365.0, 0.05, false), Triple(372.0, 0.03, false), Triple(368.0, 0.012, false),
        )
        for (c in circleSpecs) {
            val g = Guides(circle = CircleG(800f, 550f, 330f))
            out.add(att(TaskType.CIRCLE, g, circle(800.0 + rnd.nextGaussian() * 10, 550.0 + rnd.nextGaussian() * 10, 330.0 * (0.95 + rnd.nextDouble() * 0.08), c.first, c.second, c.third)))
        }
        return out
    }

    @Test
    fun renderSample() {
        val outDir = System.getProperty("gridline.render")
        assumeTrue(!outDir.isNullOrEmpty())
        val dir = File(outDir!!).apply { mkdirs() }
        val ctx = RuntimeEnvironment.getApplication()
        val attempts = session()
        val scores = attempts.associate { it.id to score(it) }
        val plan = Highlights.pick(attempts, scores)
        val beats = BeatGrid.uniform(99.4, 200)
        val r = ShortRenderer(ShortAssets(ctx), plan, attempts.associateBy { it.id }, scores, beats)

        val summary = StringBuilder()
        plan.clips.forEachIndexed { i, c ->
            val s = c.attemptId?.let { scores[it] }
            summary.append("$i ${c.kind} ${c.title} / ${c.subtitle} | ${s?.overall} ${s?.subs} | ${c.note}\n")
        }
        File(dir, "plan.txt").writeText(summary.toString() + "duration ${r.timeline.duration}\n")

        val fps = (System.getProperty("gridline.fps") ?: "30").toInt()
        val bmp = Bitmap.createBitmap(ShortRenderer.W, ShortRenderer.H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val frames = (r.timeline.duration * fps).toInt()
        for (f in 0 until frames) {
            r.draw(canvas, f.toDouble() / fps)
            FileOutputStream(File(dir, "f%05d.png".format(f))).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        val musicPath = System.getProperty("gridline.music")
        val music = if (musicPath.isNullOrEmpty()) null else {
            val bytes = File(musicPath).readBytes()
            val fb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val n = fb.remaining() / 2
            val l = FloatArray(n); val rr = FloatArray(n)
            for (i in 0 until n) { l[i] = fb.get(); rr[i] = fb.get() }
            l to rr
        }
        val pcm = AudioMix.mix(r.timeline.duration, music, r.cues())
        writeWav(File(dir, "audio.wav"), pcm)
    }

    private fun writeWav(f: File, pcm: ShortArray) {
        DataOutputStream(FileOutputStream(f).buffered()).use { o ->
            fun i32(v: Int) = o.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
            fun i16(v: Int) = o.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array())
            o.writeBytes("RIFF"); i32(36 + pcm.size * 2); o.writeBytes("WAVE")
            o.writeBytes("fmt "); i32(16); i16(1); i16(2); i32(AudioMix.SR); i32(AudioMix.SR * 4); i16(4); i16(16)
            o.writeBytes("data"); i32(pcm.size * 2)
            val bb = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            bb.asShortBuffer().put(pcm)
            o.write(bb.array())
        }
    }
}
