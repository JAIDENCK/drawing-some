package com.gridline.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AudioMixTest {
    private fun sine(f: Double, amp: Double, secs: Double): Pair<FloatArray, FloatArray> {
        val n = (secs * AudioMix.SR).toInt()
        val a = FloatArray(n) { (amp * sin(2 * PI * f * it / AudioMix.SR)).toFloat() }
        return a to a.copyOf()
    }

    @Test
    fun fullScaleSineMeasuresAboutMinus3Lufs() {
        // BS.1770 reference: a 1 kHz sine at 0 dBFS in both channels reads about -0.7 LUFS per channel sum,
        // i.e. ~ -3 LUFS for one channel. With both channels it's ~ 0 LUFS.
        val (l, r) = sine(1000.0, 1.0, 5.0)
        assertEquals(0.0, AudioMix.lufs(l, r), 0.6)
    }

    @Test
    fun mixLandsNearTargetLoudnessAndUnderCeiling() {
        val music = sine(220.0, 0.2, 10.0)
        val cues = listOf(1.0 to Sfx.CHIME, 3.0 to Sfx.THUD, 5.0 to Sfx.ARPEGGIO, 7.0 to Sfx.BLIP)
        val pcm = AudioMix.mix(10.0, music, cues)
        val l = FloatArray(pcm.size / 2) { pcm[2 * it] / 32767f }
        val r = FloatArray(pcm.size / 2) { pcm[2 * it + 1] / 32767f }
        val loud = AudioMix.lufs(l, r)
        assertEquals(-14.0, loud, 1.5)
        val ceiling = Math.pow(10.0, -1.5 / 20)
        assertTrue(pcm.all { abs(it / 32767.0) <= ceiling + 1e-3 })
    }

    @Test
    fun silenceStaysSilent() {
        val pcm = AudioMix.mix(2.0, null, emptyList())
        assertTrue(pcm.all { it.toInt() == 0 })
    }
}
