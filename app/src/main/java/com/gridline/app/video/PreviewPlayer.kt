package com.gridline.app.video

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.Surface
import android.view.TextureView

/** A TextureView that keeps 9:16 inside whatever space it gets. */
class PreviewView(context: Context) : TextureView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        var pw = w
        var ph = w * 16 / 9
        if (ph > h) { ph = h; pw = h * 9 / 16 }
        setMeasuredDimension(pw, ph)
    }
}

/**
 * Plays the Short in the editor: the same renderer the exporter uses, drawn with a
 * hardware canvas onto the preview's surface, clocked by the AudioTrack.
 */
class PreviewPlayer(private val view: PreviewView) : TextureView.SurfaceTextureListener {
    @Volatile var renderer: ShortRenderer? = null
    @Volatile private var pcm: ShortArray? = null
    @Volatile private var running = true
    @Volatile private var surface: Surface? = null
    @Volatile var playing = false
        private set
    @Volatile private var pausedAt = 0.0
    private var track: AudioTrack? = null
    @Volatile private var trackStart = 0.0
    private var writer: Thread? = null
    var onTime: ((Double, Double) -> Unit)? = null

    private val loop = Thread {
        while (running) {
            val s = surface
            val r = renderer
            if (s != null && r != null) {
                val t = now(r)
                synchronized(this) {
                    if (surface === s) {
                        try {
                            val c = s.lockHardwareCanvas()
                            try {
                                val k = view.width / ShortRenderer.W.toFloat()
                                c.save(); c.scale(k, k)
                                r.draw(c, t)
                                c.restore()
                            } finally {
                                s.unlockCanvasAndPost(c)
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
                onTime?.invoke(t, r.timeline.duration)
                if (playing && t >= r.timeline.duration) { stopAudio(); pausedAt = 0.0; play() }
            }
            try { Thread.sleep(if (playing) 8 else 33) } catch (_: InterruptedException) { }
        }
    }.apply { name = "short-preview"; start() }

    init {
        view.surfaceTextureListener = this
    }

    private fun now(r: ShortRenderer): Double {
        if (!playing) return pausedAt
        val tr = track ?: return pausedAt
        val head = tr.playbackHeadPosition.toDouble() / AudioMix.SR
        return (trackStart + head).coerceAtMost(r.timeline.duration)
    }

    fun setAudio(p: ShortArray?) {
        val wasPlaying = playing
        if (wasPlaying) pause()
        pcm = p
        if (wasPlaying) play()
    }

    fun play() {
        val r = renderer ?: return
        if (pausedAt >= r.timeline.duration) pausedAt = 0.0
        playing = true
        trackStart = pausedAt
        val data = pcm ?: return
        val min = AudioTrack.getMinBufferSize(AudioMix.SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(AudioMix.SR).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(min * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        t.play()
        val from = ((pausedAt * AudioMix.SR).toInt() * 2).coerceIn(0, data.size)
        writer = Thread {
            var pos = from
            while (pos < data.size && track === t) {
                val n = minOf(4096, data.size - pos)
                val w = t.write(data, pos, n)
                if (w <= 0) break
                pos += w
            }
        }.apply { start() }
    }

    fun pause() {
        val r = renderer
        if (r != null) pausedAt = now(r)
        playing = false
        stopAudio()
    }

    fun seek(t: Double) {
        val wasPlaying = playing
        if (wasPlaying) pause()
        pausedAt = t
        if (wasPlaying) play()
    }

    private fun stopAudio() {
        val t = track ?: return
        track = null
        try { t.pause(); t.flush(); t.release() } catch (_: Exception) { }
    }

    fun release() {
        running = false
        stopAudio()
        loop.interrupt()
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { surface = Surface(st) }
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        // Let the render loop finish with the surface before it goes away.
        synchronized(this) {
            surface?.release()
            surface = null
        }
        return true
    }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
}
