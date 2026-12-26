package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A match's picture (Settings › Home › Match cards), wherever a listing is a match: Live TV's cards, the Sport page, the
 * guide, catch-up, search and recordings. Split on a slant in its teams' colours with each crest on its half, the
 * league's logo and name at the top left, and a pill at the bottom: LIVE and the score while it's on, the result after,
 * when it starts before (none for a team kept spoiler-free). Drawn once per state, kept a while.
 */
object LiveMatchArt {
    const val W = 640
    const val H = 360

    private val MEMORY: MutableMap<String, Bitmap> = object : LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean =
            size > 16     // about 0.9 MB each: kept small, in each of the two processes
    }

    /**
     * The match drawn for a listing (`onNow`: the listing is on now), or null while its crests load (`loaded` runs, on a
     * background thread, when one comes in).
     */
    @JvmStatic
    fun of(c: Context, m: LiveMatchCards.Match?, onNow: Boolean, loaded: Runnable?): Bitmap? {
        if (m == null || !m.drawable()) return null
        val home = LiveLogos.get(c, m.homeLogo, loaded)
        val away = LiveLogos.get(c, m.awayLogo, loaded)
        if (home == null || away == null) return null
        val league = if (m.leagueLogo.isEmpty()) null else LiveLogos.get(c, m.leagueLogo, loaded)
        val pill = pill(m, onNow)
        val key = m.homeLogo + "|" + m.awayLogo + "|" + m.homeColor + "|" + m.awayColor + "|" + pill + "|" + m.league + "|" + (league != null)
        synchronized(MEMORY) {
            val b = MEMORY[key]
            if (b != null) return b
        }
        val b = draw(m, home, away, league, pill)
        synchronized(MEMORY) {
            MEMORY[key] = b
        }
        return b
    }

    /**
     * The pill's words: LIVE · 2–1 · 63' while it's on, FT 2–1 after, Starts 7:30 PM before; "" for none. A score only
     * on a listing that is on now: a replay still to come, or a catch-up of a finished game, never gives the result away.
     */
    @JvmStatic
    fun pill(m: LiveMatchCards.Match, onNow: Boolean): String {
        if (!m.state.equals("pre") && !onNow) return ""
        val p = m.pill()
        if (p.isEmpty()) return ""
        return if (m.state.equals("in")) Ui.tr("AO VIVO", "LIVE") + "  ·  " + p else p
    }

    /** Whether a crest (its colour) is too close to its half's to stand out: it gets a light glow, not a dark shadow. */
    @JvmStatic
    fun needsGlow(crest: Int, half: Int): Boolean = abs(luma(crest) - luma(half)) < 0.3f

    private fun luma(c: Int): Float = (0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)) / 255f

    /** A crest's colour: the average of what's drawn (its see-through parts left out), sampled on a grid. */
    private fun colourOf(b: Bitmap): Int {
        val w = b.width
        val h = b.height
        var n = 0
        var r = 0L
        var g = 0L
        var bl = 0L
        for (gy in 0 until 20) {
            for (gx in 0 until 20) {
                val px = b.getPixel(min(w - 1, gx * w / 20 + w / 40), min(h - 1, gy * h / 20 + h / 40))
                if ((px ushr 24) < 128) continue
                r += ((px shr 16) and 255).toLong(); g += ((px shr 8) and 255).toLong(); bl += (px and 255).toLong(); n++
            }
        }
        return if (n == 0) 0xFFFFFFFF.toInt()
        else 0xFF000000.toInt() or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (bl / n).toInt()
    }

    private fun draw(m: LiveMatchCards.Match, home: Bitmap, away: Bitmap, league: Bitmap?, pill: String): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // The two halves, the seam on a slant (as the mock-up: 57% across at the top, 43% at the bottom).
        c.drawColor(m.homeColor or 0xFF000000.toInt())
        val awayHalf = Path()
        awayHalf.moveTo(W * 0.57f, 0f)
        awayHalf.lineTo(W.toFloat(), 0f)
        awayHalf.lineTo(W.toFloat(), H.toFloat())
        awayHalf.lineTo(W * 0.43f, H.toFloat())
        awayHalf.close()
        p.color = m.awayColor or 0xFF000000.toInt()
        c.drawPath(awayHalf, p)
        c.drawColor(0x26000000)      // a touch darker, so the crests, the league and the pill stay clear
        // The crests, each on its half, a little below the middle.
        // Round each a soft dark shadow; a crest too close to its half's colour (Washington's navy on navy, Liverpool's red
        // on red) a soft light glow instead, so it still stands out.
        val crest = H * 0.40f
        crest(c, home, m.homeColor, W * 0.25f, crest, p)
        crest(c, away, m.awayColor, W * 0.75f, crest, p)
        // The league at the top left: its logo on a small white disc, then its name.
        var x = W * 0.05f
        val top = H * 0.07f
        val disc = H * 0.12f
        if (league != null) {
            p.color = Color.WHITE
            c.drawCircle(x + disc / 2, top + disc / 2, disc / 2, p)
            fit(c, league, x + disc / 2, top + disc / 2, disc * 0.70f, p)
            x += disc + H * 0.025f
        }
        if (!m.league.isEmpty()) {
            p.color = Color.WHITE
            p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            p.textSize = H * 0.062f
            p.setShadowLayer(H * 0.012f, 0f, 0f, 0x80000000.toInt())
            val name = ellipsize(m.league, p, W * 0.80f - x)
            c.drawText(name, x, top + disc / 2 - (p.ascent() + p.descent()) / 2, p)
            p.clearShadowLayer()
        }
        // The pill at the bottom, in the middle.
        if (!pill.isEmpty()) {
            p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            p.textSize = H * 0.058f
            val tw = p.measureText(pill)
            val ph = H * 0.105f
            val pw = tw + ph * 0.9f
            val r = RectF(W / 2f - pw / 2, H * 0.92f - ph, W / 2f + pw / 2, H * 0.92f)
            p.color = if (m.state.equals("in")) 0xFFA32D2D.toInt() else 0x99000000.toInt()
            c.drawRoundRect(r, ph / 2, ph / 2, p)
            p.color = Color.WHITE
            c.drawText(pill, r.centerX() - tw / 2, r.centerY() - (p.ascent() + p.descent()) / 2, p)
        }
        return out
    }

    private fun crest(c: Canvas, b: Bitmap, half: Int, cx: Float, size: Float, p: Paint) = crest(c, b, half, cx, H * 0.55f, size, H.toFloat(), p)

    /** A crest alone, `px` square, with its glow or shadow for the colour it goes on (Matchday); null while it loads or without one. */
    @JvmStatic
    fun crestOn(c: Context, url: String, on: Int, px: Int, loaded: Runnable?): Bitmap? {
        if (url.isEmpty() || px <= 0) return null
        val b = LiveLogos.get(c, url, loaded) ?: return null
        val key = "$url|$on|$px"
        synchronized(CRESTS) { CRESTS[key]?.let { return it } }
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        crest(Canvas(out), b, on, px / 2f, px / 2f, px * 0.84f, px * 1.6f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        synchronized(CRESTS) { CRESTS[key] = out }
        return out
    }

    private val CRESTS: MutableMap<String, Bitmap> = object : LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 32
    }

    /** `unit`: the picture's height its glow is measured by. */
    private fun crest(c: Canvas, b: Bitmap, half: Int, cx: Float, cy: Float, size: Float, unit: Float, p: Paint) {
        // A halo under it: the crest's own shape blurred, in white (a crest in its half's colour) or black. Drawn by hand:
        // a paint's shadow layer isn't drawn for a picture, so neither showed (Buffalo's blue bull on blue was lost).
        val glow = needsGlow(colourOf(b), half)
        val k = min(size / b.width, size / b.height)
        val radius = unit * (if (glow) 0.045f else 0.03f) / k      // in the crest's own pixels
        val blur = Paint()
        blur.maskFilter = BlurMaskFilter(max(1f, radius), BlurMaskFilter.Blur.NORMAL)
        val off = IntArray(2)
        val halo = b.extractAlpha(blur, off)
        val w = b.width * k
        val h = b.height * k
        val left = cx - w / 2 + off[0] * k
        val top = cy - h / 2 + off[1] * k + (if (glow) 0f else unit * 0.008f)
        val dst = RectF(left, top, left + halo.width * k, top + halo.height * k)
        val hp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        hp.color = if (glow) 0xF0FFFFFF.toInt() else 0xB0000000.toInt()
        c.drawBitmap(halo, null, dst, hp)
        if (glow) c.drawBitmap(halo, null, dst, hp)      // twice: strong enough round a crest in its half's colour
        halo.recycle()
        fit(c, b, cx, cy, size, p)
    }

    /** `b` fitted into a `size` square centred on (cx, cy), keeping its shape. */
    private fun fit(c: Canvas, b: Bitmap, cx: Float, cy: Float, size: Float, p: Paint) {
        val k = min(size / b.width, size / b.height)
        val w = b.width * k
        val h = b.height * k
        p.color = Color.WHITE
        c.drawBitmap(b, null, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), p)
    }

    private fun ellipsize(s: String, p: Paint, room: Float): String {
        if (p.measureText(s) <= room) return s
        val e = "…"
        var n = s.length
        while (n > 1 && p.measureText(s, 0, n) + p.measureText(e) > room) n--
        return s.substring(0, n).jtrim() + e
    }

    // MARK: - Kept up to date

    @Volatile private var askedAt = 0L
    @Volatile private var reading = false

    /**
     * The boards read again when it's time, on a background thread (any page that shows listings asks; at most once a
     * minute); `read` runs when they were, so the pictures redraw.
     */
    @JvmStatic
    fun keepFresh(c: Context, read: Runnable?) {
        val now = System.currentTimeMillis()
        if (reading || now - askedAt < 60_000L) return
        askedAt = now
        reading = true
        val app = c.applicationContext
        Thread({
            try {
                if (LiveMatchCards.refresh(app) && read != null) read.run()
            } catch (e: RuntimeException) {
                AppLog.w("match art: " + e.message)
            } finally {
                reading = false
            }
        }, "match-art").start()
    }

    /** Match pictures on (Settings › Home › Match cards: Team colours), read in either process. */
    @JvmStatic
    fun on(c: Context): Boolean = c.getSharedPreferences("glass", Context.MODE_PRIVATE).getBoolean("matchCards", true)
}
