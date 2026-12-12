package com.glasslauncher.tv.live

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import org.json.JSONArray
import org.json.JSONException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A recording's ad breaks, found from its sound: ad spots are separated by short silences, so a run of them close
 * together is a break. Black frames didn't help (the shows cut through black all the time). Tried on a real 46-minute
 * recording of Blaze: all four breaks found, a few seconds out at most, and nothing in the show taken for one.
 * Pure but for [analyze], which reads a recording's sound.
 */
internal object LiveBreaks {
    /** Quieter than this (-45 dB of full scale) for this long is a silence. */
    @JvmField val QUIET: Double = Math.pow(10.0, -45 / 20.0) * 32768
    const val SILENCE_MS = 250L
    /** Silences no further apart than this, at least this many, over at least this long, are a break. */
    const val GAP_MS = 65_000L
    const val SPAN_MS = 60_000L
    const val COUNT = 4
    /** In a break's last seconds, skipping it saves nothing. */
    const val TAIL_MS = 5_000L

    /** The breaks {start, end} (ms) from silences {start, end} in time order. Pure. */
    @JvmStatic
    fun group(silences: List<LongArray>): MutableList<LongArray> {
        val out = ArrayList<LongArray>()
        val run = ArrayList<LongArray>()
        for (s in silences) {
            if (!run.isEmpty() && s[0] - run[run.size - 1][1] > GAP_MS) {
                close(run, out)
                run.clear()
            }
            run.add(s)
        }
        close(run, out)
        return out
    }

    private fun close(run: List<LongArray>, out: MutableList<LongArray>) {
        if (run.size < COUNT) return
        val start = run[0][0]
        val end = run[run.size - 1][1]
        if (end - start >= SPAN_MS) out.add(longArrayOf(start, end))
    }

    /** The break playback at `position` (ms) is in, worth skipping; null for none. Pure. */
    @JvmStatic
    fun at(breaks: List<LongArray>?, position: Long): LongArray? {
        if (breaks != null) for (b in breaks) if (position >= b[0] && position < b[1] - TAIL_MS) return b
        return null
    }

    /** Hears silences in 16-bit sound as it comes, timed from its first sample. */
    class Meter(private var rate: Int, channels: Int) {
        @JvmField val silences: MutableList<LongArray> = ArrayList()
        private var channels: Int = max(1, channels)
        private var frames = 0L
        private var quietFrom = -1L

        /** The sound's shape changed (a new stream in the recording). */
        fun format(rate: Int, channels: Int) {
            if (rate > 0) this.rate = rate
            if (channels > 0) this.channels = channels
        }

        /** `count` samples of `pcm`, its channels side by side. */
        fun feed(pcm: ShortArray, count: Int) {
            var i = 0
            while (i + channels <= count) {
                var quiet = true
                for (c in 0 until channels) if (abs(pcm[i + c].toInt()) >= QUIET) quiet = false
                if (quiet) {
                    if (quietFrom < 0) quietFrom = frames
                } else {
                    stop()
                }
                frames++
                i += channels
            }
        }

        private fun stop() {
            if (quietFrom < 0) return
            val from = quietFrom * 1000 / rate
            val to = frames * 1000 / rate
            if (to - from >= SILENCE_MS) silences.add(longArrayOf(from, to))
            quietFrom = -1
        }

        /** The sound's over. */
        fun end() {
            stop()
        }
    }

    // MARK: - Kept beside the recording

    @JvmStatic
    fun fileFor(recording: String?): File = File("$recording.breaks.json")

    @JvmStatic
    fun write(breaks: List<LongArray>): String {
        val a = JSONArray()
        for (b in breaks) a.put(JSONArray().put(b[0]).put(b[1]))
        return a.toString()
    }

    @JvmStatic
    fun parse(json: String?): MutableList<LongArray> {
        val out = ArrayList<LongArray>()
        try {
            val a = JSONArray(json)
            for (i in 0 until a.length()) out.add(longArrayOf(a.getJSONArray(i).getLong(0), a.getJSONArray(i).getLong(1)))
        } catch (ignored: JSONException) {
        }
        return out
    }

    /** The breaks found before for this recording, or null when it hasn't been looked at. */
    @JvmStatic
    fun saved(recording: String?): MutableList<LongArray>? {
        val f = fileFor(recording)
        if (!f.exists()) return null
        return try {
            FileInputStream(f).use { input ->
                val b = ByteArray(min(f.length(), (1 shl 16).toLong()).toInt())
                val n = input.read(b)
                parse(String(b, 0, max(0, n), StandardCharsets.UTF_8))
            }
        } catch (e: IOException) {
            null
        }
    }

    /** Listens through a recording and keeps what it found beside it. Blocking: a minute or so for an hour. */
    @JvmStatic
    @Throws(IOException::class)
    fun analyze(recording: String): MutableList<LongArray> {
        val began = System.currentTimeMillis()
        val ex = MediaExtractor()
        var dec: MediaCodec? = null
        try {
            ex.setDataSource(recording)
            var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    ex.selectTrack(i)
                    format = ex.getTrackFormat(i)
                    break
                }
            }
            if (format == null) throw IOException("no sound in it")
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            dec = codec
            codec.configure(format, null, null, 0)
            codec.start()
            val m = Meter(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            val info = MediaCodec.BufferInfo()
            var pcm = ShortArray(0)
            var inDone = false
            var outDone = false
            while (!outDone) {
                if (Thread.currentThread().isInterrupted) throw IOException("stopped")
                if (!inDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val b = codec.getInputBuffer(i)
                        val n = if (b == null) -1 else ex.readSampleData(b, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    m.format(f.getInteger(MediaFormat.KEY_SAMPLE_RATE), f.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                } else if (o >= 0) {
                    val out = codec.getOutputBuffer(o)
                    if (out != null && info.size > 0) {
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        val s = out.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val n = s.remaining()
                        if (pcm.size < n) pcm = ShortArray(n)
                        s.get(pcm, 0, n)
                        m.feed(pcm, n)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                }
            }
            m.end()
            val breaks = group(m.silences)
            FileOutputStream(fileFor(recording)).use { f -> f.write(write(breaks).toByteArray(StandardCharsets.UTF_8)) }
            AppLog.w("breaks: " + breaks.size + " found from " + m.silences.size + " silences in " + (System.currentTimeMillis() - began) / 1000 + " s")
            return breaks
        } finally {
            val d = dec
            if (d != null) {
                try {
                    d.stop()
                } catch (ignored: IllegalStateException) {
                }
                d.release()
            }
            ex.release()
        }
    }
}
