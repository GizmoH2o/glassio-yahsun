package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils

/**
 * Pictures of Live TV in a look, for choosing one: a whole guide or a whole player with the channels and shows there
 * are now, and a small one of the page, its rows and what's selected. Each is recorded once in a 1920×1080 space (the
 * small one in [SMALL_W]×[SMALL_H]) and played back at any size, so going through the looks costs nothing.
 */
internal class LiveLookArt(private val view: LiveView, private val live: Live) {
    private class Row(val ch: Xtream.Channel, val shows: List<Xtream.Program>)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val r = RectF()
    private val hole = Path()

    private var rows: List<Row> = emptyList()
    /** The row what's selected is on. */
    private var at = 0
    private var show: Xtream.Program? = null
    private var ch: Xtream.Channel? = null
    /** The picture behind a player that isn't over the video. */
    private var scene: Bitmap? = null
    private var seen = 0L

    private val kept = HashMap<String, Picture>()

    /** Everything drawn again (the lettering's size, a setting, the language). */
    fun forget() = kept.clear()

    /** What there is to show: the channels round the one playing, those with a guide first. Whether it changed. */
    fun read(): Boolean {
        val now = System.currentTimeMillis()
        val playing = live.playing()
        val l = view.lineup()
        val cats = l?.categories.orEmpty()
        val list = cats.firstOrNull { c -> playing != null && c.channels.any { it.id == playing.id } && c.channels.size >= ROWS }?.channels
            ?: cats.firstOrNull { it.channels.size >= ROWS }?.channels ?: cats.firstOrNull { it.channels.isNotEmpty() }?.channels ?: emptyList()
        val from = (list.indexOfFirst { it.id == playing?.id } - 3).coerceIn(0, Math.max(0, list.size - ROWS))
        val found = list.subList(from, Math.min(list.size, from + ROWS)).map { Row(it, view.guideShows.programs(it).orEmpty()) }
        val shown = view.playingShow()
        val art = view.artOf(shown)
        var sum = now / 60_000
        for (x in found) sum = sum * 31 + x.ch.id * 7L + x.shows.size + (if (view.logo(x.ch.logo) != null) 1 else 0)
        sum = sum * 31 + (playing?.id ?: 0) * 5L + (shown?.start ?: 0L) + System.identityHashCode(art)
        if (sum == seen) return false
        seen = sum
        rows = found
        at = Math.max(0, found.indexOfFirst { it.ch.id == playing?.id })
        ch = playing ?: found.firstOrNull()?.ch
        show = shown ?: found.getOrNull(at)?.shows?.firstOrNull { it.start <= now && it.end > now }
        scene = art
        kept.clear()
        return true
    }

    /** Look `look`'s guide or player filling `box`; `video`: with the picture that's playing left open, to be seen through it. */
    fun draw(c: Canvas, look: String, player: Boolean, video: Boolean, box: RectF, a: Float = 1f) {
        val key = look + (if (player) "p" else "g") + (if (video) "v" else "")
        play(c, kept.getOrPut(key) { record(look, W, H) { if (player) player(it, video) else guide(it, video) } }, box, W, a)
    }

    /** Any other look (one being made), drawn with [LiveTheme] as it is inside `with`. */
    fun drawOwn(c: Canvas, look: String, player: Boolean, box: RectF) {
        play(c, kept.getOrPut("$look own" + (if (player) "p" else "g")) {
            val size = LiveGuideLayout.size
            LiveGuideLayout.size = LiveOptions.ROWS_LOOK        // the rows are part of what's being made
            try { record(look, W, H) { if (player) player(it, false) else guide(it, false) } } finally { LiveGuideLayout.size = size; LiveGuideLayout.applyLayout() }
        }, box, W, 1f)
    }

    /** The small one. */
    fun drawSmall(c: Canvas, look: String, box: RectF) = play(c, kept.getOrPut(look + "s") { record(look, SMALL_W, SMALL_H) { small(it) } }, box, SMALL_W, 1f)

    private fun record(look: String, w: Int, h: Int, draw: (Canvas) -> Unit): Picture {
        val p = Picture()
        LiveTheme.asLook(look, Runnable {
            letters = LiveLook.of(LiveTheme.part(LiveTheme.LETTERS))
            draw(p.beginRecording(w, h))
            p.endRecording()
        })
        return p
    }

    private val round = Path()

    private fun play(c: Canvas, p: Picture, box: RectF, w: Int, a: Float) {
        if (a <= 0f) return
        val s = box.width() / w
        val save = if (a < 0.995f) c.saveLayerAlpha(box.left, box.top, box.right, box.bottom, Math.round(255 * a)) else c.save()
        c.clipRect(box)
        c.translate(box.left, box.top)
        c.scale(s, s)
        c.drawPicture(p)
        c.restoreToCount(save)
    }

    /** The same with round corners, `rr` px. */
    fun rounded(c: Canvas, box: RectF, rr: Float, draw: () -> Unit) {
        c.save()
        round.rewind()
        round.addRoundRect(box, rr, rr, Path.Direction.CW)
        c.clipPath(round)
        draw()
        c.restore()
    }

    // MARK: - Drawing, inside LiveTheme.asLook, in 1920×1080

    private var letters = LiveLook.of(0)

    private fun text(size: Float, weight: Int, color: Int, head: Boolean = false): TextPaint {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        p.typeface = Ui.sample(view.context, if (head) letters.head else letters.family, weight + (if (head) letters.headBolder else letters.bolder))
        p.textSize = size
        p.color = color
        return p
    }

    private fun cut(c: Canvas, s: String, x: Float, y: Float, room: Float, p: TextPaint): Float {
        if (room <= 0f) return 0f
        val t = TextUtils.ellipsize(s, p, room, TextUtils.TruncateAt.END).toString()
        c.drawText(t, x, y, p)
        return p.measureText(t)
    }

    /** The picture that's playing, where it can't be the video itself: the show's own, else a soft light in the dark. */
    private fun scene(c: Canvas) {
        r.set(0f, 0f, W.toFloat(), H.toFloat())
        val b = scene
        if (b != null) {
            val s = Math.max(r.width() / b.width, r.height() / b.height)
            r.set(r.centerX() - b.width * s / 2, r.centerY() - b.height * s / 2, r.centerX() + b.width * s / 2, r.centerY() + b.height * s / 2)
            fill.color = Color.WHITE
            fill.isFilterBitmap = true
            c.drawBitmap(b, null, r, fill)
            return
        }
        fill.shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), intArrayOf(0xFF3E5C6B.toInt(), 0xFFB08C62.toInt(), 0xFF1B2229.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(r, fill)
        fill.shader = null
    }

    private fun guide(c: Canvas, video: Boolean) {
        val g = LiveGuideLayout
        val now = System.currentTimeMillis()
        val clear = LiveTheme.clear()
        val window = RectF(g.P_X, g.P_Y, g.P_X + g.P_W, g.P_Y + g.P_H)
        c.save()
        hole.rewind()
        val wr = 18 * LiveTheme.rounding()
        hole.addRoundRect(window, wr, wr, Path.Direction.CW)
        if (clear) {
            if (!video) scene(c)
            fill.shader = LinearGradient(0f, 0f, 0f, H.toFloat(), intArrayOf(0xB8060A0D.toInt(), 0xDB060A0D.toInt(), 0xF0060A0D.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            fill.color = Color.BLACK
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill)
            fill.shader = null
        } else {
            c.clipOutPath(hole)
            LiveTheme.background(c, W, H, 1f)
        }
        c.restore()
        if (!clear && !video) {
            c.save()
            c.clipPath(hole)
            c.translate(window.left, window.top)
            c.scale(window.width() / W, window.width() / W)
            scene(c)
            c.restore()
        }
        val fg = LiveTheme.pg(WHITE)
        val fg2 = LiveTheme.fg2()
        val room = g.G_INFO_R - g.G_INFO_X
        val p = show
        val left = if (p == null) 0L else Math.max(1L, (p.end - now + 59_999) / 60_000)
        if (p != null) cut(c, Ui.tr("AGORA", "NOW") + "  ·  " + left + Ui.min().uppercase(Ui.locale()), g.G_INFO_X, 63f, room, text(20f, 600, LiveTheme.liveText()))
        cut(c, LiveTheme.title(name()), g.G_INFO_X, 126f, room, text(56f, 600, fg, true))
        cut(c, (if (p == null) "" else Ui.time(p.start) + " – " + Ui.time(p.end) + "  ·  ") + channel(), g.G_INFO_X, 172f, room, text(23f, 500, fg2))
        if (p != null) cut(c, LiveEpisode.aboutWithout(p.about, p.sub).replace('\n', ' '), g.G_INFO_X, 216f, room, text(23f, 400, fg2))

        val from = now - now % HALF
        val px = (g.G_GRID_R - g.G_GRID_X) / (g.G_MINUTES * 60_000f)
        fun x(t: Long) = g.G_GRID_X + (t - from) * px
        val hour = text(21f, 500, fg2)
        val big = if (g.compact) 0.92f else if (g.large) 1.4f else 1f
        val lineX = x(now)
        val tag = text(21f, 600, LiveTheme.liveInk())
        val tw = tag.measureText(Ui.time(now)) + 28f
        val tx = Math.max(g.G_GRID_X, lineX - tw / 2)
        var t = from
        while (x(t) < g.G_GRID_R) {
            val hx = x(t) + 4
            if (hx > tx + tw + 10 || hx + hour.measureText(Ui.time(t)) < tx - 10) c.drawText(Ui.time(t), hx, g.G_TIMES_BASE, hour)
            t += HALF
        }
        fill.color = LiveTheme.live()
        r.set(tx, g.G_TIMES_BASE - 28, tx + tw, g.G_TIMES_BASE + 10)
        val tr = Math.min(r.height() / 2, LiveTheme.cellRound(1f))
        c.drawRoundRect(r, tr, tr, fill)
        c.drawText(Ui.time(now), tx + 14, r.centerY() + Ui.halfCap(tag), tag)

        val rr = LiveTheme.cellRound(1f)
        val word = text(24f * big, 500, fg)
        val when2 = text(20f * big, 400, fg2)
        val num = text(20f * big, 500, fg2)
        val chan = text(22f * big, 600, fg)
        var focus: Xtream.Program? = null
        var focusTop = 0f
        for (i in 0 until ROWS) {
            val top = g.G_TOP + i * g.G_ROW_STEP
            if (top > H) break
            val row = rows.getOrNull(i)
            val mid = top + g.G_ROW_H / 2
            if (row != null) {
                r.set(g.G_LOGO_X + 8, mid - Math.min(36f, g.G_ROW_H / 2 - 5), g.G_LOGO_X + 128, mid + Math.min(36f, g.G_ROW_H / 2 - 5))
                fill.color = 0xFF28282D.toInt()
                c.drawRoundRect(r, 11 * LiveTheme.rounding(), 11 * LiveTheme.rounding(), fill)
                r.inset(7f, 7f)
                view.drawLogoBare(c, row.ch, RectF(r), 1f, false, false)
                val nx = g.G_LOGO_X + 140
                val numbered = row.ch.num > 0
                cut(c, view.nameOf(row.ch), nx, mid + (if (numbered) -3f else Ui.halfCap(chan)), g.G_COL_R - nx - 10, chan)
                if (numbered) c.drawText(row.ch.num.toString(), nx, mid + 24 * big, num)
            }
            val shows = row?.shows?.filter { it.end > from && x(it.start) < g.G_GRID_R }.orEmpty()
            if (shows.isEmpty()) {
                r.set(g.G_GRID_X, top, g.G_GRID_R, top + g.G_ROW_H)
                cell(c, rr, LiveTheme.cellLater)
                cut(c, Ui.tr("Sem guia para este canal", "No guide for this channel"), g.G_GRID_X + 21, mid + Ui.halfCap(word), 700f, text(24f * big, 500, fg2))
            }
            for (s in shows) {
                val on = s.start <= now && s.end > now
                r.set(Math.max(g.G_GRID_X, x(s.start)), top, Math.min(g.G_GRID_R, x(s.end) - 6), top + g.G_ROW_H)
                if (r.width() < 8) continue
                if (on && i == at) { focus = s; focusTop = top; continue }
                cell(c, rr, if (on) LiveTheme.cellNow else if (s.end <= now) LiveTheme.cellPast else LiveTheme.cellLater)
                words(c, s, word, when2, big)
            }
            if (focus == null && i == at && shows.isEmpty()) { focusTop = top; focus = Xtream.Program().also { it.start = from; it.end = from + 2 * HALF; it.title = channel() } }
        }
        fill.color = LiveTheme.live()
        c.drawRect(lineX - 1.5f, g.G_TIMES_BASE + 10, lineX + 1.5f, H.toFloat(), fill)
        val f = focus
        if (f != null) {
            r.set(Math.max(g.G_GRID_X, x(f.start)), focusTop, Math.min(g.G_GRID_R, x(f.end) - 6), focusTop + g.G_ROW_H)
            LiveFocus.plate(c, r, rr, 1f, shadow = true)
            words(c, f, text(24f * big, 600, LiveTheme.ink), text(20f * big, 400, LiveTheme.inkSoft()), big)
        }
    }

    private fun cell(c: Canvas, rr: Float, color: Int) {
        fill.color = LiveTheme.cell(color)
        c.drawRoundRect(r, rr, rr, fill)
        if (LiveTheme.part(LiveTheme.COLORS) != LiveTheme.CINEMA) LiveTheme.rim(c, r, rr, 1.5f)
    }

    private fun words(c: Canvas, s: Xtream.Program, title: TextPaint, small: TextPaint, big: Float) {
        val x = r.left + 21
        cut(c, s.title, x, r.centerY() - 5 * big, r.right - 15 - x, title)
        cut(c, Ui.time(s.start) + " – " + Ui.time(s.end), x, r.centerY() + 24 * big, r.right - 15 - x, small)
    }

    private fun name(): String = show?.title?.takeIf { it.isNotEmpty() } ?: channel()

    private fun channel(): String {
        val x = ch ?: return Ui.tr("TV ao vivo", "Live TV")
        return (if (x.num > 0) x.num.toString() + "  " else "") + view.nameOf(x)
    }

    private fun player(c: Canvas, video: Boolean) {
        if (!video) scene(c)
        LiveTheme.overVideo {
            val look = PlayerLook.now()
            fill.shader = look.shade(H.toFloat(), 0f)
            fill.color = Color.BLACK
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill)
            fill.shader = null
            val x = LiveTheme.edge()
            val right = LiveTheme.right()
            fun over(p: TextPaint, blur: Float) = p.also { look.over(it, blur) }
            val chan = over(text(28f, 600, look.ink), 7f)
            var cx = x
            val logo = ch
            if (logo != null && view.logo(logo.logo) != null) {
                r.set(x, 598f, x + 104, 654f)
                fill.color = 0xFF28282D.toInt()
                c.drawRoundRect(r, 10 * LiveTheme.rounding(), 10 * LiveTheme.rounding(), fill)
                r.inset(6f, 6f)
                view.drawLogoBare(c, logo, RectF(r), 1f, false, false)
                cx += 122
            }
            cut(c, channel(), cx, 626 + Ui.halfCap(chan), 900f, chan)
            cut(c, LiveTheme.title(name()), x, 736f, right - x, over(text(76f, 600, look.ink, true), 12f))
            val now = System.currentTimeMillis()
            val p = show
            if (p != null) cut(c, Ui.time(p.start) + " – " + Ui.time(p.end), x, 808f, right - x, over(text(30f, 500, look.ink), 7f))
            // The line, LIVE on it, and the show after.
            val next = right - 376
            val end = next - 8
            val y = 868f
            val f = if (p == null) 0.45f else Ui.clamp((now - p.start) / Math.max(1L, p.end - p.start).toFloat())
            val pill = Math.max(x + 45, x + (end - x) * f)
            fun bar(a: Float, b: Float, color: Int) { fill.color = color; if (b > a) c.drawRoundRect(a, y - 6, b, y + 6, 6f, 6f, fill) }
            bar(x, end, look.track)
            bar(next, right, look.track)
            bar(x, pill, look.fill)
            val lit = text(22f, 600, LiveTheme.liveInk()).also { it.textAlign = Paint.Align.CENTER }
            r.set(pill - 45, y - 19, pill + 45, y + 19)
            fill.color = look.live()
            c.drawRoundRect(r, 19f, 19f, fill)
            c.drawText(Ui.tr("AO VIVO", "LIVE"), pill, y + Ui.halfCap(lit), lit)
            if (p != null) {
                val at = over(text(26f, 500, look.soft), 7f)
                c.drawText(Ui.time(p.start), x, 922f, at)
                val nw = at.measureText(Ui.time(p.end))
                c.drawText(Ui.time(p.end), next, 922f, at)
                val after = rows.getOrNull(this.at)?.shows?.firstOrNull { it.start >= p.end }
                if (after != null) cut(c, after.title, next + nw + 14, 922f, right - next - nw - 14, over(text(26f, 600, look.ink), 7f))
            }
            // The buttons, the first one selected.
            val label = text(28f, 600, look.ink)
            var bx = x
            val round = LiveTheme.button(76f, LiveTheme.panelRound(16f))
            for ((i, b) in BUTTONS.withIndex()) {
                val name = LiveOverlay.barName(b.first)
                r.set(bx, 962f, bx + 32 + 50 + label.measureText(name) + 32, 1038f)
                if (i == 0) look.focusPlate(c, r, round, 1f, shadow = true) else look.plate(c, r, round, 1f, fill)
                val ink = if (i == 0) look.focusInk else look.ink
                val ix = bx + 49
                if (b.second.isEmpty()) {
                    fill.color = ink
                    for (d in -1..1) c.drawCircle(ix + d * 11, r.centerY(), 4f, fill)
                } else Symbols.draw(view.context, c, b.second, ix, r.centerY(), 34f, ink)
                label.color = ink
                c.drawText(name, bx + 82, r.centerY() + Ui.halfCap(label), label)
                bx = r.right + 16
            }
        }
    }

    /** The page, three rows of the guide and what's selected; bars stand for the words. */
    private fun small(c: Canvas) {
        if (LiveTheme.clear()) {
            c.save()
            c.scale(SMALL_W / W.toFloat(), SMALL_W / W.toFloat())
            scene(c)
            c.restore()
            c.drawColor(0xB3060A0D.toInt())
        } else LiveTheme.background(c, SMALL_W, SMALL_H, 1f)
        for ((i, b) in CELLS.withIndex()) {
            val top = 20f + i / 2 * 42
            r.set(16f + b[0], top, 16f + b[0] + b[1], top + 34)
            val rr = Math.min(17f, LiveTheme.cellRound(1f) * 0.6f)
            val on = b[2] == 3f
            if (on) LiveFocus.plate(c, r, rr, 0.6f, shadow = true)
            else {
                cell(c, rr, if (b[2] == 0f) LiveTheme.cellNow else if (b[2] == 1f) LiveTheme.cellLater else LiveTheme.cellPast)
            }
            fill.color = if (on) LiveTheme.ink else Ui.alpha(LiveTheme.pg(WHITE), if (b[2] == 0f) 0.85f else 0.5f)
            c.drawRoundRect(r.left + 14, r.centerY() - 4, r.left + 14 + (r.width() - 28) * 0.62f, r.centerY() + 4, 4f, 4f, fill)
        }
    }

    companion object {
        const val W = 1920
        const val H = 1080
        const val SMALL_W = 286
        const val SMALL_H = 161
        private const val ROWS = 8
        private const val HALF = 30 * 60_000L
        private const val WHITE = 0xFFF5F5F7.toInt()
        /** x, width, and which: on now, later, over, selected. */
        private val CELLS = arrayOf(floatArrayOf(0f, 150f, 0f), floatArrayOf(158f, 96f, 1f), floatArrayOf(0f, 96f, 0f), floatArrayOf(104f, 150f, 3f), floatArrayOf(0f, 190f, 2f), floatArrayOf(198f, 56f, 1f))
        private val BUTTONS = arrayOf(LiveOverlay.START_OVER to "start_over", LiveOverlay.RECORD to "record", LiveOverlay.AUDIO to "captions", LiveOverlay.MORE to "")
    }
}
