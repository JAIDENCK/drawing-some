package com.gridline.app.video

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** 48 kHz stereo float mixing, synthesised SFX, loudness normalisation and a peak limiter. Pure Kotlin. */
object AudioMix {
    const val SR = 48000

    /**
     * Builds the soundtrack: music (looped if needed) at 0.85 with fades, SFX on top,
     * normalised to about [targetLufs] with a [ceilingDb] peak limit. Returns interleaved 16-bit PCM.
     */
    fun mix(
        durationS: Double,
        music: Pair<FloatArray, FloatArray>?,
        cues: List<Pair<Double, Sfx>>,
        targetLufs: Double = -14.0,
        ceilingDb: Double = -1.5,
    ): ShortArray {
        val n = (durationS * SR).toInt().coerceAtLeast(1)
        val l = FloatArray(n)
        val r = FloatArray(n)
        if (music != null && music.first.isNotEmpty()) {
            val (ml, mr) = music
            val fadeIn = (0.4 * SR).toInt()
            val fadeOut = (1.6 * SR).toInt()
            for (i in 0 until n) {
                var g = 0.85f
                if (i < fadeIn) g *= i.toFloat() / fadeIn
                if (i > n - fadeOut) g *= (n - i).toFloat() / fadeOut
                val j = i % ml.size
                l[i] += ml[j] * g
                r[i] += mr[j] * g
            }
        }
        for ((t, kind) in cues) addSfx(l, r, (t * SR).toInt(), kind)
        // Limiting peaks costs a little loudness, so measure again and top up.
        val ceiling = 10.0.pow(ceilingDb / 20).toFloat()
        for (pass in 0 until 3) {
            if (!normalise(l, r, targetLufs)) break
            limit(l, r, ceiling)
        }
        val out = ShortArray(n * 2)
        for (i in 0 until n) {
            out[2 * i] = (l[i].coerceIn(-1f, 1f) * 32767).toInt().toShort()
            out[2 * i + 1] = (r[i].coerceIn(-1f, 1f) * 32767).toInt().toShort()
        }
        return out
    }

    // ---- SFX ------------------------------------------------------------------

    fun addSfx(l: FloatArray, r: FloatArray, at: Int, kind: Sfx) {
        when (kind) {
            Sfx.CHIME -> { tone(l, r, at, 659.0, 0.32); tone(l, r, at + ms(90), 988.0, 0.32) }
            Sfx.BLIP -> tone(l, r, at, 880.0, 0.26, decay = 0.11, len = 0.35)
            Sfx.THUD -> thud(l, r, at)
            Sfx.ARPEGGIO -> listOf(659.0, 831.0, 988.0, 1319.0).forEachIndexed { k, f -> tone(l, r, at + ms(80 * k), f, 0.28) }
        }
    }

    private fun ms(v: Int) = v * SR / 1000

    /** Decaying sine plus a quieter 2nd harmonic, with a 5 ms attack. */
    private fun tone(l: FloatArray, r: FloatArray, at: Int, f: Double, amp: Double, decay: Double = 0.25, len: Double = 0.9) {
        val n = (len * SR).toInt()
        for (i in 0 until n) {
            val idx = at + i
            if (idx < 0 || idx >= l.size) continue
            val t = i.toDouble() / SR
            val env = min(1.0, t / 0.005) * exp(-t / decay)
            val v = (amp * env * (sin(2 * PI * f * t) + 0.3 * sin(4 * PI * f * t))).toFloat()
            l[idx] += v; r[idx] += v
        }
    }

    /** Soft low thud: 150 Hz falling, about a quarter second. */
    private fun thud(l: FloatArray, r: FloatArray, at: Int) {
        val n = (0.25 * SR).toInt()
        var phase = 0.0
        for (i in 0 until n) {
            val idx = at + i
            if (idx < 0 || idx >= l.size) continue
            val t = i.toDouble() / SR
            val f = 150.0 - 80.0 * (t / 0.25)
            phase += 2 * PI * f / SR
            val env = min(1.0, t / 0.004) * exp(-t / 0.07)
            val v = (0.5 * env * sin(phase)).toFloat()
            l[idx] += v; r[idx] += v
        }
    }

    // ---- loudness (ITU-R BS.1770, 48 kHz) --------------------------------------

    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        fun run(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }

    private fun kFilter() = listOf(
        Biquad(1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585),
        Biquad(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621),
    )

    /** Integrated loudness in LUFS (gated). -inf for silence. */
    fun lufs(l: FloatArray, r: FloatArray): Double {
        val n = l.size
        val kl = kFilter(); val kr = kFilter()
        val sq = DoubleArray(n)
        for (i in 0 until n) {
            var a = l[i].toDouble(); var b = r[i].toDouble()
            for (f in kl) a = f.run(a)
            for (f in kr) b = f.run(b)
            sq[i] = a * a + b * b
        }
        val block = (0.4 * SR).toInt()
        val hop = block / 4
        if (n < block) return -70.0
        // Prefix sums for fast block means.
        val pre = DoubleArray(n + 1)
        for (i in 0 until n) pre[i + 1] = pre[i] + sq[i]
        val blocks = ArrayList<Double>()
        var s = 0
        while (s + block <= n) { blocks.add((pre[s + block] - pre[s]) / block); s += hop }
        fun loud(z: Double) = -0.691 + 10 * log10(max(z, 1e-12))
        val abs = blocks.filter { loud(it) > -70 }
        if (abs.isEmpty()) return Double.NEGATIVE_INFINITY
        val rel = loud(abs.average()) - 10
        val gated = abs.filter { loud(it) > rel }
        return loud(gated.average())
    }

    /** Gains toward [target]; false when already within 0.2 LU (or silent). */
    private fun normalise(l: FloatArray, r: FloatArray, target: Double): Boolean {
        val current = lufs(l, r)
        if (current.isInfinite() || current < -69 || kotlin.math.abs(target - current) < 0.2) return false
        val g = 10.0.pow((target - current) / 20).toFloat()
        for (i in l.indices) { l[i] *= g; r[i] *= g }
        return true
    }

    /** Lookahead limiter: gain dips before a peak and recovers over ~80 ms. */
    fun limit(l: FloatArray, r: FloatArray, ceiling: Float) {
        val n = l.size
        val la = (0.005 * SR).toInt()
        val req = FloatArray(n) { i ->
            val p = max(abs(l[i]), abs(r[i]))
            if (p > ceiling) ceiling / p else 1f
        }
        // Minimum over the next `la` samples (monotonic deque).
        val mn = FloatArray(n)
        val dq = IntArray(n)
        var head = 0; var tail = 0
        var j = 0
        for (i in 0 until n) {
            while (j < n && j <= i + la) {
                while (tail > head && req[dq[tail - 1]] >= req[j]) tail--
                dq[tail++] = j
                j++
            }
            while (dq[head] < i) head++
            mn[i] = req[dq[head]]
        }
        // Smooth the attack with a moving average over the lookahead, then a slow release.
        var acc = 0.0
        var g = 1f
        val release = 1f / (0.08f * SR)
        for (i in 0 until n) {
            acc += mn[i]
            if (i >= la) acc -= mn[i - la]
            val avg = (acc / min(i + 1, la)).toFloat()
            val target = min(avg, mn[i])
            g = if (target < g) target else min(target, g + release)
            l[i] = (l[i] * g).coerceIn(-ceiling, ceiling)
            r[i] = (r[i] * g).coerceIn(-ceiling, ceiling)
        }
    }
}
