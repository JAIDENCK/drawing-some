package com.gridline.app.video

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Bundled music: decoded once, trimmed to the start point, kept as 48 kHz stereo floats. */
object Music {
    @Volatile private var cached: Pair<FloatArray, FloatArray>? = null

    private fun meta(context: Context) =
        JSONObject(context.assets.open("music/lofi_beats.json").bufferedReader().readText())

    /** Beat times relative to the point in the song where the video starts. */
    fun grid(context: Context): BeatGrid {
        val o = meta(context)
        val arr = o.getJSONArray("beats")
        return BeatGrid(DoubleArray(arr.length()) { arr.getDouble(it) }, o.getDouble("bpm"))
    }

    /** Where in the song the video starts (seconds): the downbeat where the groove drops in. */
    fun start(context: Context): Double = meta(context).optDouble("start", 0.0)

    fun decode(context: Context): Pair<FloatArray, FloatArray> {
        cached?.let { return it }
        val afd = context.assets.openFd("music/lofi.mp3")
        val ex = MediaExtractor()
        ex.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
        afd.close()
        val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val pcm = ShortArrayBuilder()
        val info = MediaCodec.BufferInfo()
        var inDone = false
        var outDone = false
        while (!outDone) {
            if (!inDone) {
                val ii = codec.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    val buf = codec.getInputBuffer(ii)!!
                    val size = ex.readSampleData(buf, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        codec.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
                        ex.advance()
                    }
                }
            }
            val oi = codec.dequeueOutputBuffer(info, 10_000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val of = codec.outputFormat
                rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else if (oi >= 0) {
                val buf = codec.getOutputBuffer(oi)!!
                buf.position(info.offset); buf.limit(info.offset + info.size)
                pcm.add(buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer())
                codec.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
            }
        }
        codec.stop(); codec.release(); ex.release()
        val s = pcm.build()
        val frames = s.size / channels
        var l = FloatArray(frames) { s[it * channels] / 32768f }
        var r = FloatArray(frames) { s[it * channels + if (channels > 1) 1 else 0] / 32768f }
        if (rate != AudioMix.SR) { l = resample(l, rate); r = resample(r, rate) }
        // Skip the intro so beat 0 of the grid is sample 0 of the video.
        val skip = (start(context) * AudioMix.SR).toInt().coerceIn(0, l.size - 1)
        l = l.copyOfRange(skip, l.size)
        r = r.copyOfRange(skip, r.size)
        return (l to r).also { cached = it }
    }

    private fun resample(x: FloatArray, from: Int): FloatArray {
        val n = (x.size.toLong() * AudioMix.SR / from).toInt()
        return FloatArray(n) { i ->
            val p = i.toDouble() * from / AudioMix.SR
            val a = p.toInt().coerceAtMost(x.size - 1)
            val b = (a + 1).coerceAtMost(x.size - 1)
            val f = (p - a).toFloat()
            x[a] * (1 - f) + x[b] * f
        }
    }

    private class ShortArrayBuilder {
        private var data = ShortArray(1 shl 20)
        private var size = 0
        fun add(b: java.nio.ShortBuffer) {
            val n = b.remaining()
            if (size + n > data.size) data = data.copyOf(maxOf(data.size * 2, size + n))
            b.get(data, size, n)
            size += n
        }
        fun build() = data.copyOf(size)
    }
}

/**
 * Renders a Short to MP4: H.264 1080x1920 @ 60 fps from a Canvas on the encoder's
 * input surface, AAC 48 kHz stereo audio, muxed with MediaMuxer, then copied to
 * Movies/Gridline. Framework only, no third-party code.
 */
class Exporter(private val context: Context, private val renderer: ShortRenderer, private val pcm: ShortArray) {
    val cancelled = AtomicBoolean(false)

    /** Returns the saved video's Uri, or null when cancelled. [progress] gets 0..1. */
    fun run(progress: (Float) -> Unit): Uri? {
        val tmp = File(context.cacheDir, "short_${System.currentTimeMillis()}.mp4")
        val muxer = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val audio = encodeAudio { progress(0.1f * it) }
            if (cancelled.get()) return null
            val ok = encodeVideo(muxer, audio) { progress(0.1f + 0.85f * it) }
            if (!ok) return null
            muxer.stop()
            val uri = save(tmp)
            progress(1f)
            return uri
        } finally {
            try { muxer.release() } catch (_: Exception) { }
            tmp.delete()
        }
    }

    private class Sample(val data: ByteArray, val pts: Long, val flags: Int)
    private class EncodedAudio(val format: MediaFormat, val samples: List<Sample>)

    private fun encodeAudio(progress: (Float) -> Unit): EncodedAudio {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AudioMix.SR, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info = MediaCodec.BufferInfo()
        val out = ArrayList<Sample>()
        var outFormat: MediaFormat? = null
        var pos = 0 // in shorts
        var inDone = false
        var outDone = false
        val bytes = ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN)
        while (!outDone) {
            if (!inDone) {
                val ii = codec.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    val buf = codec.getInputBuffer(ii)!!
                    buf.clear()
                    val frames = minOf(buf.capacity() / 4, 1024, (pcm.size - pos) / 2)
                    val pts = (pos / 2).toLong() * 1_000_000 / AudioMix.SR
                    if (frames <= 0) {
                        codec.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        bytes.clear()
                        bytes.asShortBuffer().put(pcm, pos, frames * 2)
                        buf.put(bytes.array(), 0, frames * 4)
                        codec.queueInputBuffer(ii, 0, frames * 4, pts, 0)
                        pos += frames * 2
                        progress(pos.toFloat() / pcm.size)
                    }
                }
            }
            val oi = codec.dequeueOutputBuffer(info, 10_000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                outFormat = codec.outputFormat
            } else if (oi >= 0) {
                val buf = codec.getOutputBuffer(oi)!!
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val d = ByteArray(info.size)
                    buf.position(info.offset); buf.get(d)
                    out.add(Sample(d, info.presentationTimeUs, info.flags))
                }
                codec.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
            }
        }
        codec.stop(); codec.release()
        return EncodedAudio(outFormat ?: error("audio encoder never reported a format"), out)
    }

    private fun encodeVideo(muxer: MediaMuxer, audio: EncodedAudio, progress: (Float) -> Unit): Boolean {
        val fps = 60
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, ShortRenderer.W, ShortRenderer.H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 12_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // We number frames ourselves, so output must come out in input order.
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = codec.createInputSurface()
        codec.start()
        val info = MediaCodec.BufferInfo()
        val total = (renderer.timeline.duration * fps).toInt()
        var written = 0
        var videoTrack = -1
        var started = false

        fun drain(end: Boolean) {
            while (true) {
                val oi = codec.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                if (oi == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!end) return else continue
                }
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    videoTrack = muxer.addTrack(codec.outputFormat)
                    val audioTrack = muxer.addTrack(audio.format)
                    muxer.start()
                    started = true
                    val ab = MediaCodec.BufferInfo()
                    for (s in audio.samples) {
                        ab.set(0, s.data.size, s.pts, s.flags)
                        muxer.writeSampleData(audioTrack, ByteBuffer.wrap(s.data), ab)
                    }
                    continue
                }
                if (oi < 0) continue
                val buf = codec.getOutputBuffer(oi)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && started) {
                    info.presentationTimeUs = written.toLong() * 1_000_000 / fps
                    written++
                    buf.position(info.offset); buf.limit(info.offset + info.size)
                    muxer.writeSampleData(videoTrack, buf, info)
                }
                codec.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }

        try {
            for (f in 0 until total) {
                if (cancelled.get()) return false
                val c = surface.lockHardwareCanvas()
                try {
                    renderer.draw(c, f.toDouble() / fps)
                } finally {
                    surface.unlockCanvasAndPost(c)
                }
                drain(false)
                if (f % 15 == 0) progress(f.toFloat() / total)
            }
            codec.signalEndOfInputStream()
            drain(true)
            return true
        } finally {
            codec.stop(); codec.release(); surface.release()
        }
    }

    private fun save(file: File): Uri {
        val name = "gridline_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Gridline")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val cr = context.contentResolver
        val uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("couldn't create the video file")
        cr.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        cr.update(uri, values, null, null)
        return uri
    }
}
