package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.DataInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import kotlin.math.pow

/**
 * One picture out of a film at the provider's, near a time: found by the film's own index, read in pieces, and decoded by
 * Android's software decoder, so the film that plays keeps the TV's. (MediaMetadataRetriever reads megabytes on the way
 * in: over ten seconds before the first.) No connection is held between two pictures. All of it on one thread.
 */
@OptIn(UnstableApi::class)
internal class VodPeekFile(private var url: String, private val still: () -> Boolean) {
    /** Nobody waits for it any more: not a failure. */
    class Dropped : IOException()

    private var extractor: Extractor? = null
    private var map: SeekMap? = null
    private val video = Video()
    private var codec: MediaCodec? = null
    private val holder = PositionHolder()
    private var at = 0L
    private var input: ExtractorInput? = null

    /** The key picture at or before `ms`. Throws when it can't be read, or decoded. */
    fun picture(ms: Long): Bitmap {
        open()
        val e = extractor!!
        val point = map!!.getSeekPoints(ms * 1000).first
        video.begin()
        e.seek(point.position, point.timeUs)
        go(point.position)
        val from = asked
        while (video.key == null) {
            if (read(e) == Extractor.RESULT_END_OF_INPUT) throw IOException("no picture there")
            if (asked - from > 40) throw IOException("no key picture near there")
        }
        return decode(video.format!!, video.key!!)
    }

    /** Its tracks and its index. */
    fun open() {
        if (map != null) return
        go(0)
        val e = DefaultExtractorsFactory().createExtractors(Uri.parse(url), emptyMap()).firstOrNull {
            try {
                it.sniff(input!!)
            } catch (end: java.io.EOFException) {
                false
            } finally {
                input!!.resetPeekPosition()
            }
        } ?: throw IOException("not a kind of file it knows")
        var found: SeekMap? = null
        e.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = if (type == C.TRACK_TYPE_VIDEO && !video.taken) video.also { it.taken = true } else Skipped()
            override fun endTracks() {}
            override fun seekMap(m: SeekMap) {
                found = m
            }
        })
        while (found == null || video.format == null) if (read(e) == Extractor.RESULT_END_OF_INPUT) throw IOException("no pictures in it")
        if (!found!!.isSeekable) throw IOException("it has no index")
        extractor = e
        map = found
    }

    private fun go(position: Long) {
        at = position
        input = DefaultExtractorInput(DataReader { b, o, n -> bytes(b, o, n) }, position, C.LENGTH_UNSET.toLong().let { if (length > 0) length else it })
    }

    private fun read(e: Extractor): Int {
        val r = e.read(input!!, holder)
        if (r == Extractor.RESULT_SEEK) go(holder.position)
        return r
    }

    fun rest() {
        val c = codec
        codec = null
        try {
            c?.release()
        } catch (ignored: RuntimeException) {
        }
    }

    // MARK: - The file, in pieces

    private val kept = object : LinkedHashMap<Long, ByteArray>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, ByteArray>): Boolean = size > PIECES
    }
    private var length = -1L
    private var asked = 0

    private fun bytes(to: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (length in 0..at) return C.RESULT_END_OF_INPUT
        val i = at / PIECE
        val b = kept[i] ?: load(i).also { kept[i] = it }
        val from = (at % PIECE).toInt()
        if (from >= b.size) return C.RESULT_END_OF_INPUT
        val n = minOf(size, b.size - from)
        System.arraycopy(b, from, to, offset, n)
        at += n
        return n
    }

    private fun load(i: Long): ByteArray {
        if (!still()) throw Dropped()
        asked++
        val h = URL(url).openConnection() as HttpURLConnection
        h.connectTimeout = 6000
        h.readTimeout = 6000
        h.setRequestProperty("User-Agent", Live.USER_AGENT)
        h.setRequestProperty("Accept-Encoding", "identity")
        h.setRequestProperty("Range", "bytes=" + i * PIECE + "-" + ((i + 1) * PIECE - 1))
        val code = h.responseCode
        if (code != 206) {
            h.disconnect()      // (the whole film would come)
            throw IOException("no pieces of it: " + code)
        }
        length = h.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: throw IOException("no length")
        url = h.url.toString()      // where it was sent on to: the next ones go there at once
        val out = ByteArray(minOf(PIECE, length - i * PIECE).toInt())
        h.inputStream.use { DataInputStream(it).readFully(out) }
        return out
    }

    // MARK: - Out of the file

    private class Skipped : TrackOutput {
        private val bin = ByteArray(8192)
        override fun format(f: Format) {}
        override fun sampleData(i: DataReader, n: Int, end: Boolean, part: Int): Int = i.read(bin, 0, minOf(n, bin.size))
        override fun sampleData(d: ParsableByteArray, n: Int, part: Int) = d.skipBytes(n)
        override fun sampleMetadata(t: Long, flags: Int, size: Int, offset: Int, c: TrackOutput.CryptoData?) {}
    }

    private class Video : TrackOutput {
        var taken = false
        var format: Format? = null
        /** The first whole key picture since `begin`. */
        var key: ByteArray? = null
        private var buf = ByteArray(1 shl 18)
        private var n = 0

        fun begin() {
            key = null
            n = 0
        }

        private fun room(more: Int) {
            if (n + more > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, n + more))
        }

        override fun format(f: Format) {
            format = f
        }

        override fun sampleData(i: DataReader, size: Int, end: Boolean, part: Int): Int {
            room(size)
            val r = i.read(buf, n, size)
            if (r > 0) n += r
            return r
        }

        override fun sampleData(d: ParsableByteArray, size: Int, part: Int) {
            room(size)
            d.readBytes(buf, n, size)
            n += size
        }

        override fun sampleMetadata(t: Long, flags: Int, size: Int, offset: Int, c: TrackOutput.CryptoData?) {
            val end = n - offset
            if (key == null && flags and C.BUFFER_FLAG_KEY_FRAME != 0 && end - size >= 0) key = buf.copyOfRange(end - size, end)
            System.arraycopy(buf, end, buf, 0, offset)
            n = offset
        }
    }

    // MARK: - Into a picture

    private fun decode(f: Format, data: ByteArray): Bitmap {
        val c = codec ?: decoder(f).also { codec = it }
        val info = MediaCodec.BufferInfo()
        val until = SystemClock.uptimeMillis() + 3000
        var step = 0      // 0: its data, 1: the end after it, 2: both are in
        try {
            while (SystemClock.uptimeMillis() < until) {
                if (step < 2) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        if (step == 0) {
                            c.getInputBuffer(i)!!.put(data)
                            c.queueInputBuffer(i, 0, data.size, 0, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                        } else c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        step++
                    }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                if (o < 0) continue
                try {
                    if (info.size > 0) return c.getOutputImage(o)?.use { bitmap(it, f) } ?: throw IOException("a picture it can't show")
                } finally {
                    c.releaseOutputBuffer(o, false)
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            throw IOException("it wasn't decoded")
        } finally {
            try {
                c.flush()
            } catch (e: IllegalStateException) {
                rest()
            }
        }
    }

    private fun decoder(f: Format): MediaCodec {
        var mime = f.sampleMimeType ?: throw IOException("no kind")
        if (mime == MimeTypes.VIDEO_DOLBY_VISION) {      // its base is an ordinary picture, but in profile 5
            val codecs = f.codecs.orEmpty()
            if (codecs.contains(".05")) throw IOException("Dolby Vision alone")
            mime = if (codecs.startsWith("dva")) MimeTypes.VIDEO_H264 else if (codecs.startsWith("dav1")) MimeTypes.VIDEO_AV1 else MimeTypes.VIDEO_H265
        }
        val format = MediaFormatUtil.createMediaFormatFromFormat(f.buildUpon().setSampleMimeType(mime).setCodecs(null).build())
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4 shl 20)
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { i ->
            !i.isEncoder && i.supportedTypes.any { it.equals(mime, true) } && i.name.startsWith("c2.android.") &&
                i.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(f.width, f.height) == true
        }?.name ?: throw IOException("no software decoder for " + mime)
        val c = MediaCodec.createByCodecName(name)
        try {
            c.configure(format, null, null, 0)
            c.start()
        } catch (e: RuntimeException) {
            c.release()
            throw e
        }
        return c
    }

    /** Small, and in the screen's colours: HDR's brought down to them. */
    private fun bitmap(i: Image, f: Format): Bitmap {
        val crop = i.cropRect
        val par = if (f.pixelWidthHeightRatio > 0) f.pixelWidthHeightRatio else 1f
        val aspect = crop.width() * par / crop.height()
        val w = if (aspect >= W / H.toFloat()) W else maxOf(2, Math.round(H * aspect))
        val h = if (aspect >= W / H.toFloat()) maxOf(2, Math.round(W / aspect)) else H
        val wide = if (i.format == ImageFormat.YCBCR_P010) 1 else 0      // two bytes each, the high one second
        val p = i.planes
        val y = Plane(p[0], wide); val u = Plane(p[1], wide); val v = Plane(p[2], wide)
        val colors = Colors.of(f)
        val out = IntArray(w * h)
        for (oy in 0 until h) {
            val y0 = crop.top + ((oy + 0.25f) * crop.height() / h).toInt()
            val y1 = crop.top + ((oy + 0.75f) * crop.height() / h).toInt()
            for (ox in 0 until w) {
                val x0 = crop.left + ((ox + 0.25f) * crop.width() / w).toInt()
                val x1 = crop.left + ((ox + 0.75f) * crop.width() / w).toInt()
                val l = (y.at(x0, y0) + y.at(x1, y0) + y.at(x0, y1) + y.at(x1, y1)) / 4f
                out[oy * w + ox] = colors.rgb(l, u.at(x0 / 2, y0 / 2) - 128f, v.at(x0 / 2, y0 / 2) - 128f)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private class Plane(p: Image.Plane, private val high: Int) {
        private val row = p.rowStride
        private val step = p.pixelStride
        private val b: ByteArray = p.buffer.let { s: ByteBuffer -> ByteArray(s.remaining()).also { s.get(it) } }
        fun at(x: Int, y: Int): Int = b[minOf(b.size - 1, y * row + x * step + high)].toInt() and 0xff
    }

    /** From a film's colours (its luma and chroma, limited range as films are, or full) to the screen's. */
    class Colors(kr: Float, kb: Float, private val full: Boolean, private val curve: Int) {
        private val rv = 2 * (1 - kr)
        private val bu = 2 * (1 - kb)
        private val kg = 1 - kr - kb
        private val gu = 2 * kb * (1 - kb) / kg
        private val gv = 2 * kr * (1 - kr) / kg

        fun rgb(y: Float, u: Float, v: Float): Int {
            val l = if (full) y / 255f else (y - 16) / 219f
            val s = if (full) 1 / 255f else 1 / 224f
            var r = (l + rv * v * s).coerceIn(0f, 1f)
            var g = (l - gu * u * s - gv * v * s).coerceIn(0f, 1f)
            var b = (l + bu * u * s).coerceIn(0f, 1f)
            if (curve != 0) {
                val lr = light(r); val lg = light(g); val lb = light(b)      // then BT.2020's colours to BT.709's
                r = shown(1.6605f * lr - 0.5876f * lg - 0.0728f * lb)
                g = shown(-0.1246f * lr + 1.1329f * lg - 0.0083f * lb)
                b = shown(-0.0182f * lr - 0.1006f * lg + 1.1187f * lb)
            }
            return 0xFF000000.toInt() or (Math.round(r * 255) shl 16) or (Math.round(g * 255) shl 8) or Math.round(b * 255)
        }

        /** 1: as bright as white is on an ordinary screen (203 nits). */
        private val lights = FloatArray(if (curve == 0) 0 else 1024) { i ->
            val e = i / 1023f
            if (curve == C.COLOR_TRANSFER_ST2084) {
                val p = e.toDouble().pow(1 / 78.84375)
                (10000 / 203.0 * (maxOf(0.0, p - 0.8359375) / (18.8515625 - 18.6875 * p)).pow(1 / 0.1593017578125)).toFloat()
            } else {
                val s = if (e <= 0.5f) e * e / 3 else ((Math.exp((e - 0.55991073) / 0.17883277) + 0.28466892) / 12).toFloat()
                1000 / 203f * s.pow(1.2f)
            }
        }

        private fun light(e: Float): Float = lights[Math.round(e * 1023)]

        /** The brightest (1000 nits) becomes white, the middle stays about where it was. */
        private fun shown(x: Float): Float = if (x <= 0) 0f else (x * (1 + x / 24.3f) / (1 + x)).coerceAtMost(1f).pow(1 / 2.2f)

        companion object {
            fun of(f: Format): Colors {
                val c = f.colorInfo
                val curve = c?.colorTransfer?.takeIf { it == C.COLOR_TRANSFER_ST2084 || it == C.COLOR_TRANSFER_HLG } ?: 0
                val full = c?.colorRange == C.COLOR_RANGE_FULL
                return if (curve != 0 || c?.colorSpace == C.COLOR_SPACE_BT2020) Colors(0.2627f, 0.0593f, full, curve)
                else if (c?.colorSpace == C.COLOR_SPACE_BT601 || f.height in 1..576) Colors(0.299f, 0.114f, full, 0)
                else Colors(0.2126f, 0.0722f, full, 0)
            }
        }
    }

    private companion object {
        const val W = 560
        const val H = 315
        const val PIECE = 256L * 1024
        const val PIECES = 24
    }
}
