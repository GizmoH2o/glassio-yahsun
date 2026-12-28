package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import org.json.JSONObject

/**
 * Leaving Glassio for Live TV or another app (ui/Handoff): the screen those open on, drawn before they're there, with
 * Live TV's own (OpeningLook), its words where LiveOpening has them. So going into Live TV is one picture all the way.
 */
internal class HandoffLook(context: Context) {
    init { Ui.init(context) }

    private val look = OpeningLook()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val white = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
    private val to = RectF()
    private var line = Paint()
    private var pill = Paint()
    private var strong = Paint()
    private var soft = Paint()
    private val tag = Paint(Paint.ANTI_ALIAS_FLAG)
    private var sized = 0f

    /** What it says over the lettering: a channel (its number and name, country, resolution), or an app (its icon). */
    class Head(@JvmField val text: String, @JvmField val tag: String = "", @JvmField val badge: String = "", @JvmField val pill: String = "", @JvmField val icon: Bitmap? = null)

    /** How full the lettering is, for the one that goes on with it. */
    fun full(): Float = look.full

    /** `ts`: the text's size (1: as it is); `inn`: how far the picture and the lettering are in; `accent`: the pill's colour. */
    fun draw(c: Canvas, w: Float, h: Float, ts: Float, dt: Float, reach: Float, ground: Int, back: Bitmap?, backIn: Float, faint: Bitmap?, logo: Bitmap?, dark: Boolean, logoIn: Float,
        coming: Boolean, name: String, head: Head, main: String, more: String, accent: Int) {
        val k = h / 1080f
        if (sized != k * ts) {
            sized = k * ts
            line = words(Ui.semibold, 28 * k, WHITE, k, ts)
            pill = words(Ui.semibold, 24 * k, WHITE, k, ts)
            strong = words(Ui.semibold, 32 * k, WHITE, k, ts)
            soft = words(Ui.medium, 32 * k, DIM, k, ts)
            LiveCountry.label(line, tag)
            look.restyle()
        }
        c.drawColor(ground)
        if (back != null) look.picture(c, back, ground, w, h, backIn)
        else if (faint != null && faint.width > 0 && faint.height > 0) {
            val z = minOf(1050 * k / faint.width, 520 * k / faint.height)
            to.set(w - 96 * k - faint.width * z, 110 * k, w - 96 * k, 110 * k + faint.height * z)
            image.colorFilter = if (LiveLogos.isDark(faint)) white else null
            image.alpha = 56
            c.drawBitmap(faint, null, to, image)
            image.colorFilter = null
        }
        val x = OpeningLook.X * k
        var y = h - OpeningLook.FOOT * k
        val high = 36 * k * ts
        if (main.isNotEmpty() || more.isNotEmpty()) {
            val base = y - high / 2 + Ui.halfCap(strong)
            var at = x
            if (main.isNotEmpty()) {
                val room = 1300 * k - soft.measureText(more)
                val t = if (strong.measureText(main) <= room) main else main.take(strong.breakText(main, true, room - strong.measureText("…"), null)).trimEnd() + "…"
                c.drawText(t, at, base, strong)
                at += strong.measureText(t) + 24 * k
            }
            c.drawText(more, at, base, soft)
            y -= high
        }
        y -= 28 * k
        look.fill(reach, false, dt)
        y = look.lettering(c, logo, dark, logoIn, name, coming, x, y, 1f, k)
        drawHead(c, head, x, y - 30 * k - 20 * k * ts, k, ts, accent)
    }

    /** Live TV's own size for it (Ui.step), so the words are the same ones there. */
    private fun words(face: android.graphics.Typeface?, size: Float, color: Int, k: Float, ts: Float): Paint {
        val p = Ui.text(face, size, color)
        p.textSize = Ui.stepOf(size, k) * ts
        return p
    }

    private fun drawHead(c: Canvas, h: Head, x0: Float, mid: Float, k: Float, ts: Float, accent: Int) {
        var x = x0
        val icon = h.icon
        if (icon != null) {
            val size = 44 * k * ts
            to.set(x, mid - size / 2, x + size, mid + size / 2)
            image.alpha = 255
            c.drawBitmap(icon, null, to, image)
            x += size + 16 * k
        }
        if (h.pill.isNotEmpty()) {
            val ph = 40 * k * ts
            val pw = pill.measureText(h.pill) + 28 * k
            fill.color = accent
            pill.color = if (LiveTheme.strong(accent)) WHITE else 0xFF1C1C1E.toInt()
            c.drawRoundRect(x, mid - ph / 2, x + pw, mid + ph / 2, 9 * k, 9 * k, fill)
            c.drawText(h.pill, x + 14 * k, mid + Ui.halfCap(pill), pill)
            x += pw + 18 * k
        }
        val base = mid + Ui.halfCap(line)
        c.drawText(h.text, x, base, line)
        x += line.measureText(h.text)
        if (h.tag.isNotEmpty()) x = LiveCountry.drawTag(c, h.tag, x + 12 * k, base, line, tag, k)
        if (h.badge.isNotEmpty()) LiveBadge.drawInline(c, h.badge, x + 12 * k, base, line, k)
    }

    /** What Live TV opens with, as this showed it (Live.EXTRA_SHOWN; LiveOpening.take). */
    class Shown(@JvmField val a: LiveHome.Airing, @JvmField val title: String, @JvmField val episode: String, @JvmField val back: String, @JvmField val logo: String) {
        fun text(ground: Int, full: Float): String = JSONObject().put("id", a.channel).put("num", a.number).put("name", a.channelName).put("tag", a.country).put("badge", a.badge).put("chLogo", a.logo)
            .put("t", title).put("e", episode).put("s", a.start).put("z", a.end).put("b", back).put("l", logo).put("v", a.live).put("c", ground).put("f", full.toDouble()).toString()
    }

    companion object {
        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val DIM = 0xFFC9CED1.toInt()

        /** The show on `a`, its picture and lettering as Live TV will have them; `found`: more is known of it. */
        fun shown(c: Context, a: LiveHome.Airing, found: Runnable?): Shown {
            val p = a.p
            val known = if (p != null) LiveTmdb.of(c, p, found) else if (a.title.isNotEmpty() && a.title != a.channelName) LiveTmdb.known(c, a.title) else null
            val ep = if (p != null) LiveEpisode.of(c, p, false, null) ?: LiveEpisode.of(LiveLibrary.episodeLine(p.about)) else null
            return Shown(a, a.title.ifEmpty { a.channelName }, if (ep == null) "" else LiveShowRules.episode(ep.season, ep.episode, ep.title),
                known?.backdrop?.ifEmpty { null } ?: a.art.ifEmpty { p?.icon ?: "" }, known?.logo ?: "")
        }
        fun pillOf(a: LiveHome.Airing): String = if (a.live) LiveTags.text(LiveTags.LIVE_TAG)!! else Ui.tr("AGORA", "ON NOW")
        fun left(ms: Long): String = LiveView.minutesLeft(maxOf(1L, Math.round(ms / 60_000.0)).toInt())
    }
}
