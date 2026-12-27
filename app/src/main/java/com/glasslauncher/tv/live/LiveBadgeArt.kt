package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Locale
import kotlin.math.max

/**
 * The player's stream badges as pictures (Live TV › Settings › Channels › Stream badges): the badge set's pictures
 * for the resolution, the video codec, HDR, the sound and its channels, each on its tag (the set's colors), instead of
 * the words. The set is a JSON file (GizmoH2o/glassio-yahsun-badges: groups and "filters", each with an id, a picture
 * and its tag's colors), read again once a week, the last one kept. Its pictures come from where it says, as the
 * channels' logos do (LiveLogos); one that isn't here (yet) is said in words.
 */
internal object LiveBadgeArt {
    const val SET_URL = "https://raw.githubusercontent.com/GizmoH2o/glassio-yahsun-badges/refs/heads/main/mono_white_badges.json"
    private const val REFRESH = 7 * 24 * 3600_000L

    /** One of the set's badges: its picture and its tag. */
    class Art(@JvmField val url: String, @JvmField val tag: Int, @JvmField val border: Int, @JvmField val ink: Int, @JvmField val filled: Boolean)

    /** A fact about the stream: the set's badge for it ("" none) and the words for it. */
    class Tag(@JvmField val id: String?, @JvmField val words: String?)

    @Volatile private var set: Map<String, Art>? = null
    @Volatile private var loading = false

    /** The set's badges by id (pure): those with a picture, enabled. */
    @JvmStatic
    fun parse(json: String?): MutableMap<String, Art> {
        val out = HashMap<String, Art>()
        try {
            val filters = JSONObject(json).optJSONArray("filters") ?: return out
            for (i in 0 until filters.length()) {
                val f = filters.optJSONObject(i)
                if (f == null || !f.optBoolean("isEnabled", true)) continue
                val id = f.optString("id")
                val url = f.optString("imageURL")
                if (id.isEmpty() || !(url.startsWith("https://") || url.startsWith("http://"))) continue
                out[id] = Art(url, color(f.optString("tagColor"), 0xFFFFFFFF.toInt()), color(f.optString("borderColor"), 0xFFFFFFFF.toInt()),
                    color(f.optString("textColor"), 0xFF000000.toInt()), !"outline".equals(f.optString("tagStyle"), ignoreCase = true))
            }
        } catch (ignored: JSONException) {      // not the set: nothing from it, the words instead
        }
        return out
    }

    /** "#RRGGBB" or "#AARRGGBB" (pure: no Android); anything else, `fallback`. */
    @JvmStatic
    fun color(s: String?, fallback: Int): Int {
        if (s == null || !s.startsWith("#") || (s.length != 7 && s.length != 9)) return fallback
        return try {
            val v = java.lang.Long.parseLong(s.substring(1), 16)
            if (s.length == 7) (0xFF000000L or v).toInt() else v.toInt()
        } catch (e: NumberFormatException) {
            fallback
        }
    }

    /** The set's badge `id`, or null (not in the set, or the set not here yet: it's asked for, `loaded` runs after). */
    @JvmStatic
    fun art(c: Context, id: String?, loaded: Runnable?): Art? {
        val s = set
        if (s == null) {
            load(c, loaded)
            return null
        }
        return if (id == null || id.isEmpty()) null else s[id]
    }

    private fun load(c: Context, loaded: Runnable?) {
        if (loading) return
        loading = true
        val app = c.applicationContext
        Thread({
            val cache = File(app.filesDir, "live-badge-set.json")
            var json: String? = null
            if (!cache.exists() || System.currentTimeMillis() - cache.lastModified() > REFRESH) {
                try {
                    val got = fetch(SET_URL)
                    json = got
                    FileOutputStream(cache).use { out -> out.write(got.toByteArray(StandardCharsets.UTF_8)) }
                } catch (e: IOException) {
                    AppLog.w("live: the badge set couldn't be read: " + e.message)
                }
            }
            if (json == null && cache.exists()) {
                try {
                    json = String(Files.readAllBytes(cache.toPath()), StandardCharsets.UTF_8)
                } catch (ignored: IOException) {
                }
            }
            set = if (json == null) HashMap() else parse(json)
            loading = false
            loaded?.run()
        }, "live-badge-set").start()
    }

    @Throws(IOException::class)
    private fun fetch(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 10000
        conn.setRequestProperty("User-Agent", Live.USER_AGENT)
        try {
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16384)
                while (true) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > 2_000_000) throw IOException("badge set too big")
                }
                return out.toString("UTF-8")
            }
        } finally {
            conn.disconnect()
        }
    }

    // MARK: - The stream's facts, as the set's ids (pure)

    /** The resolution's badge for a picture `lines` tall (the shorter side). */
    @JvmStatic
    fun resolutionId(lines: Int): String {
        return if (lines >= 2000) "r-4k" else if (lines >= 1400) "r-1440p" else if (lines >= 1000) "r-1080" else if (lines >= 700) "r-720"
        else if (lines >= 560) "r-576p" else if (lines >= 460) "r-480p" else if (lines >= 340) "r-360p" else if (lines >= 230) "r-240p" else "r-144p"
    }

    /** The video codec's badge (its MIME type); "" for none in the set. */
    @JvmStatic
    fun videoId(mime: String?): String {
        if (mime == null) return ""
        return when (mime) {
            "video/hevc" -> "s-h265"
            "video/avc" -> "s-h264"
            "video/av01" -> "ge-av1"
            else -> ""
        }
    }

    /** The sound's badge (its MIME type); "" for none in the set. */
    @JvmStatic
    fun audioId(mime: String?): String {
        if (mime == null) return ""
        return when (mime) {
            "audio/eac3-joc" -> "a-atmos-ddplus"
            "audio/eac3" -> "a-dp"
            "audio/ac3" -> "a-dd"
            "audio/mp4a-latm" -> "a-aac"
            "audio/opus" -> "a-opus"
            "audio/flac" -> "a-flac"
            "audio/vnd.dts" -> "a-dts"
            "audio/vnd.dts.hd" -> "a-dtshd"
            "audio/true-hd" -> "a-th"
            else -> ""
        }
    }

    /** The channels' badge (how many); "" for none in the set (mono). */
    @JvmStatic
    fun channelsId(count: Int): String =
        if (count >= 8) "ch-71" else if (count >= 7) "ch-61" else if (count >= 6) "ch-51" else if (count == 2) "ch-20" else ""

    /** What a stream is, as tags: its video and sound as the player has them, the frame rate counted when it says none. */
    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    fun tags(v: Format?, a: Format?, measured: Float): MutableList<Tag> {
        val out: MutableList<Tag> = ArrayList()
        if (v != null && v.height > 0) {
            // (A film wider than 16:9 has its black bars cut off: 1920x800 is 1080p, 3840x1600 4K.)
            val short = Math.min(v.height, if (v.width > 0) v.width else v.height)
            val lines = Math.max(short, Math.max(v.height, v.width) * 9 / 16)
            out.add(Tag(resolutionId(lines),
                if (lines >= 2000) "4K" else if (lines >= 1400) "1440p" else if (lines >= 1000) "1080p" else if (lines >= 700) "720p" else "SD"))
            // The video's frame rate: the stream's own, else counted.
            val fps = if (v.frameRate > 0) v.frameRate else measured
            if (fps > 0) out.add(Tag("", (if (Math.abs(fps - Math.round(fps)) < 0.05f) Math.round(fps).toString()
            else String.format(Locale.ROOT, "%.2f", fps)) + " FPS"))
            if (MimeTypes.VIDEO_H265 == v.sampleMimeType) out.add(Tag(videoId(v.sampleMimeType), "HEVC"))
            else if (MimeTypes.VIDEO_H264 == v.sampleMimeType) out.add(Tag(videoId(v.sampleMimeType), "H.264"))
            else if (MimeTypes.VIDEO_AV1 == v.sampleMimeType) out.add(Tag(videoId(v.sampleMimeType), "AV1"))
            if (MimeTypes.VIDEO_DOLBY_VISION == v.sampleMimeType) out.add(Tag("a-dv", "Dolby Vision"))
            else if (v.colorInfo != null && v.colorInfo!!.colorTransfer == C.COLOR_TRANSFER_ST2084) out.add(Tag("v-hdr10", "HDR10"))
            else if (v.colorInfo != null && v.colorInfo!!.colorTransfer == C.COLOR_TRANSFER_HLG) out.add(Tag("v-hlg", "HLG"))
        }
        if (a != null) {
            val sound = audioId(a.sampleMimeType)
            if (MimeTypes.AUDIO_E_AC3_JOC == a.sampleMimeType) out.add(Tag(sound, "Atmos"))
            else if (MimeTypes.AUDIO_AC3 == a.sampleMimeType || MimeTypes.AUDIO_E_AC3 == a.sampleMimeType) out.add(Tag(sound, "Dolby"))
            else if (!sound.isEmpty()) out.add(Tag(sound, ""))       // AAC and the rest: a picture only (no words before)
            val ch = channelsId(a.channelCount)
            if (a.channelCount >= 8) out.add(Tag(ch, "7.1"))
            else if (a.channelCount >= 6) out.add(Tag(ch, "5.1"))
            else if (a.channelCount == 2) out.add(Tag(ch, "Stereo"))
        }
        return out
    }

    /** The tags in words, those that have any. */
    fun words(tags: List<Tag>): MutableList<String> = tags.mapNotNullTo(ArrayList()) { t -> t.words?.takeIf { it.isNotEmpty() } }

    // MARK: - Drawing

    /**
     * The tags along a line, `h` tall with their middle at `mid`, from x: those that fit before `right`, in order. One
     * with no picture (the frame rate), or not here yet, is its words on the same tag.
     */
    fun row(c: Context, canvas: Canvas, tags: List<Tag>, x: Float, mid: Float, right: Float, h: Float, k: Float, loaded: Runnable) {
        var bx = x
        for (t in tags) {
            var w = width(c, t, h, k, loaded)
            if (w < 0 && t.words.isNullOrEmpty()) continue
            if (w < 0) w = wordsWidth(t.words, h)
            if (bx + w > right) break
            if (draw(c, canvas, t, bx, mid, h, k, loaded) < 0) wordsTag(c, canvas, t.words, bx, mid, h, k)
            bx += w + 12 * k
        }
    }

    /** The drawing's paints, made the first time it draws (not when the set is read: that runs off Android too, in tests). */
    private object Pens {
        val FILL = Paint(Paint.ANTI_ALIAS_FLAG)
        val RIM = Paint(Paint.ANTI_ALIAS_FLAG)
        val PIC = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val BOX = RectF()
        val DST = RectF()
        val WORDS = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            RIM.style = Paint.Style.STROKE
            WORDS.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    /** The tag of words with no picture (the frame rate): the set's tag colors, its resolution badge's, else white on black. */
    private fun wordsLook(c: Context): Art {
        val a = art(c, "r-1080", null)
        return a ?: Art("", 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), true)
    }

    /** How wide `words` are on a tag `h` tall (wordsTag). */
    @JvmStatic
    fun wordsWidth(words: String?, h: Float): Float {
        val p = Pens.WORDS
        p.textSize = h * 0.5f
        return p.measureText(words) + 2 * h * 0.32f
    }

    /**
     * `words` on a tag like the set's (a white mono badge: its tag colors, bold lettering), `h` tall with its middle at
     * `mid`, from x: what the set has no picture for (the frame rate), or a picture not here yet. Returns its right edge.
     */
    /** `a`, or in the design's colors (LiveBadge.inLook): its focus filled, the ink on it. */
    @JvmStatic
    fun inLook(a: Art?): Art? {
        if (!LiveBadge.inLook || a == null) return a
        val tile = LiveTheme.tile or 0xFF000000.toInt()
        val had = looked
        if (had != null && had.url == a.url && had.tag == tile && had.ink == LiveTheme.ink) return had
        val made = Art(a.url, tile, tile, LiveTheme.ink, true)
        looked = made
        return made
    }

    @Volatile private var looked: Art? = null

    @JvmStatic
    fun wordsTag(c: Context, canvas: Canvas, words: String?, x: Float, mid: Float, h: Float, k: Float): Float {
        val a = inLook(wordsLook(c))!!
        val p = Pens.WORDS
        p.textSize = h * 0.5f
        val box = Pens.BOX
        box.set(x, mid - h / 2, x + wordsWidth(words, h), mid + h / 2)
        val rr = 6 * k
        if (a.filled) {
            Pens.FILL.color = a.tag
            canvas.drawRoundRect(box, rr, rr, Pens.FILL)
        }
        Pens.RIM.color = a.border
        Pens.RIM.strokeWidth = max(1f, 1.5f * k)
        canvas.drawRoundRect(box, rr, rr, Pens.RIM)
        p.color = a.ink
        canvas.drawText(words!!, x + h * 0.32f, mid + Ui.halfCap(p), p)
        return box.right
    }

    /** How wide tag `t` is as a picture `h` tall, or -1 when it can't be one (as draw). */
    @JvmStatic
    fun width(c: Context, t: Tag, h: Float, k: Float, loaded: Runnable?): Float {
        val a = art(c, t.id, loaded)
        val b = if (a == null) null else LiveLogos.get(c, a.url, loaded)
        if (b == null || b.height <= 0) return -1f
        return h * 0.62f * b.width / b.height + 2 * h * 0.32f
    }

    /**
     * Tag `t` as the set's picture on its tag, `h` tall with its middle at `mid`, from x; returns its right edge, or -1
     * when it can't be a picture (not in the set, or its picture not here yet: the caller says it in words). Main thread.
     */
    @JvmStatic
    fun draw(c: Context, canvas: Canvas, t: Tag, x: Float, mid: Float, h: Float, k: Float, loaded: Runnable?): Float {
        var a = art(c, t.id, loaded)
        val b = if (a == null) null else LiveLogos.get(c, a.url, loaded)
        if (b == null || b.height <= 0) return -1f
        a = inLook(a)!!
        val fill = Pens.FILL
        val rim = Pens.RIM
        val pic = Pens.PIC
        val box = Pens.BOX
        val dst = Pens.DST
        val glyphH = h * 0.62f
        val glyphW = glyphH * b.width / b.height
        val pad = h * 0.32f
        box.set(x, mid - h / 2, x + glyphW + 2 * pad, mid + h / 2)
        val rr = 6 * k
        if (a.filled) {
            fill.color = a.tag
            canvas.drawRoundRect(box, rr, rr, fill)
        }
        rim.color = a.border
        rim.strokeWidth = max(1f, 1.5f * k)
        canvas.drawRoundRect(box, rr, rr, rim)
        dst.set(x + pad, mid - glyphH / 2, x + pad + glyphW, mid + glyphH / 2)
        pic.colorFilter = PorterDuffColorFilter(a.ink, PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(b, null, dst, pic)
        return box.right
    }
}
