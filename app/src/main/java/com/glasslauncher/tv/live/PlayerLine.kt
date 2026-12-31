package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock

/**
 * The live player's line: the channel's schedule. The show on now, from when it began to when it ends, LIVE where now is,
 * and after it the next show. What can be gone back to is solid, what can't fainter; behind live, a dot where the picture
 * is and red from there to LIVE. A show that's over and a recording have the whole line, the time gone and left under it.
 *
 * ◀ ▶ go along it, faster when held, with the time there over the dot: OK plays from there, Back stays where it is
 * (Settings › Live TV › OK confirms going back; without that it goes by itself once they stop).
 */
internal class PlayerLine(private val view: LiveView, private val live: Live, private val went: () -> Unit) {
    /** Where the picture is, and what the line is of. */
    class Place {
        @JvmField var past: Xtream.Program? = null
        @JvmField var onNow: Xtream.Program? = null
        @JvmField var next: Xtream.Program? = null
        /** By the clock (what's on, also played late); else from its own beginning: a show that's over, a recording. */
        @JvmField var clock = true
        /** Later than live: paused, the TV's buffer, or the show on now from its catch-up. */
        @JvmField var behind = false
        @JvmField var start = 0L
        @JvmField var end = 1L
        @JvmField var at = 0L
        @JvmField var now = 0L
        /** As far back as it goes (0: it doesn't), and as far as the TV's own buffer does (0: none). */
        @JvmField var low = 0L
        @JvmField var kept = 0L
        /** Where ◀ ▶ (or the remote's ⏪ ⏩) have got to, -1 for nowhere. */
        @JvmField var to = -1L
        /** The line is the show's, with the next one after it. */
        @JvmField var whole = true
        @JvmField var ofShow = false

        fun shown(): Xtream.Program? = past ?: watched ?: onNow
        /** Played late, into the show before: that one. */
        @JvmField var watched: Xtream.Program? = null
        fun late(): Long = if (behind) Math.max(0L, now - at) else 0L
    }

    private var aim = -1L
    private var run = 0
    private var lastAt = 0L
    private var lastDir = 0
    private var presses = 0
    private val browse = Spring.enter()

    private var k = 1f
    private lateinit var look: PlayerLook
    private lateinit var small: Paint
    private lateinit var name: Paint
    private lateinit var there: Paint
    private lateinit var hint: Paint
    private lateinit var strong: Paint
    private lateinit var lit: Paint
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    fun size(scale: Float, look: PlayerLook) {
        k = scale
        this.look = look
        small = look.over(Ui.numbers(Ui.medium, 26 * k, look.soft), 7 * k)
        name = look.over(Ui.text(Ui.semibold, 26 * k, look.ink), 7 * k)
        there = look.over(Ui.numbers(Ui.displaySemibold, 44 * k, look.ink), 9 * k)
        there.textAlign = Paint.Align.CENTER
        hint = look.over(Ui.text(Ui.medium, 28 * k, look.ink), 7 * k)
        strong = look.over(Ui.text(Ui.semibold, 28 * k, look.ink), 7 * k)
        lit = Ui.badge(Ui.semibold, 22 * k, 0xFFFFFFFF.toInt())
        lit.textAlign = Paint.Align.CENTER
        lit.letterSpacing = 0.05f
    }

    fun step(dt: Float): Boolean {
        browse.target = if (aim >= 0) 1f else 0f
        return browse.step(dt)
    }

    /** Going along it. */
    fun aiming(): Boolean = aim >= 0
    /** How much of what's for that is there, in place of the name and the buttons. */
    fun share(): Float = Ui.clamp(browse.value)

    fun read(now: Long): Place {
        val p = Place()
        p.now = now
        val ch = live.playing() ?: return p
        val list = view.guideShows.programsOf(ch)
        if (list != null) for (i in list.indices) if (list[i].start <= now && list[i].end > now) {
            p.onNow = list[i]
            p.next = list.getOrNull(i + 1)
        }
        val past = live.catchup()
        p.past = past
        val airing = past != null && past.end > now && (!live.recorded() || live.growing() != null)
        val shifted = live.shifted()
        p.clock = past == null || airing
        p.behind = shifted || airing
        // (The remote's skips on their way: position() is already where they go.)
        val skips = live.skipTarget()
        val own = if (skips >= 0) live.skipStart() else live.position()
        if (!p.clock) {
            p.end = Math.max(1L, live.length())
            p.at = own
            p.to = if (aim >= 0) aim else skips
            return p
        }
        p.kept = if (live.rolling()) view.bufferFrom(now) else if (shifted) now - live.length() else 0L
        p.at = if (airing) past!!.start + own else if (shifted) now - live.behind() else now
        if (shifted) p.watched = showAt(list, p.at)
        p.low = if (airing) past!!.start else if (shifted && !live.rolling()) p.kept else {
            val reach = if (live.rolling() && !LiveOptions.rewindInto(live)) 0L else view.catchupReach(ch, now)
            if (p.kept > 0 && reach > 0) Math.min(p.kept, reach) else Math.max(p.kept, reach)
        }
        val show = if (airing) past else p.onNow
        p.ofShow = show != null && p.at >= show.start
        if (p.ofShow) {
            p.start = show!!.start
            p.end = show.end
        } else {
            p.start = if (p.kept > 0) Math.min(p.kept, p.at) else if (p.low > 0) p.low else now - 60_000
            p.end = now
        }
        p.whole = !p.ofShow || p.next == null || !LiveOptions.timelineNext(live)
        p.to = if (aim >= 0) aim else if (skips < 0) -1L else if (airing) past!!.start + skips else p.kept + skips
        return p
    }

    // MARK: - Going along it

    /** ◀ ▶ on it. */
    fun along(dir: Int) {
        val now = System.currentTimeMillis()
        val p = read(now)
        // By the minute where the provider's address takes it there; not live yet, that's how it would go back.
        val minutes = live.minuteSkips() || p.clock && !p.behind && p.kept <= 0
        val one = LiveCatchup.skipStep(minutes, dir < 0)
        if (p.clock && aim < 0 && (p.low <= 0 || dir > 0 && !p.behind)) {      // nowhere to go: it says why
            view.seek(one)
            return
        }
        val up = SystemClock.uptimeMillis()
        run = if (up - lastAt < 700 && dir == lastDir) run + 1 else 0
        lastAt = up
        lastDir = dir
        if (aim < 0) presses = 0
        presses++
        val from = if (aim >= 0) aim else p.at
        aim = next(from, one, run, if (p.clock) p.low else 0L, if (p.clock) now else Math.max(0L, p.end - 1000))
        view.removeCallbacks(go)
        view.removeCallbacks(giveUp)
        if (LiveOptions.seekOk(live)) view.postDelayed(giveUp, WAIT_MS)
        else view.postDelayed(go, if (presses < 2) SOON_MS else if (Math.abs(aim - p.at) <= 60_000) NEAR_MS else LOOK_MS)
        LiveSpeech.say(view, if (p.clock) Ui.time(aim) + ", " + late(now - aim) else LiveView.clock(aim))
        view.invalidate()
    }

    /** OK: there, and playing. */
    fun there() {
        val to = aim
        cancel()
        if (to < 0) return
        val now = System.currentTimeMillis()
        val p = read(now)
        val past = p.past
        if (!p.clock) live.goTo(to)
        else if (past != null) live.goTo(to - past.start)
        else if (to >= now - 1500) {
            if (p.behind) live.backToLive()
        } else if (p.kept > 0 && to >= p.kept) live.goTo(to - (now - live.length()))
        else view.goBackTo(to)
        went()
    }

    /** Back: it stays where it is. */
    fun cancel() {
        aim = -1
        presses = 0
        view.removeCallbacks(go)
        view.removeCallbacks(giveUp)
        view.invalidate()
    }

    private val go = Runnable { there() }

    /** No OK came: as Back. Paused, it waits on. */
    private val giveUp: Runnable = object : Runnable {
        override fun run() {
            if (aim < 0) return
            if (live.paused()) view.postDelayed(this, WAIT_MS) else cancel()
        }
    }

    // MARK: - Drawing

    /** `focused`: the keys are on it. `match`: its goals and cards on the line, null for none. */
    fun draw(c: Canvas, p: Place, focused: Boolean, match: LiveMoments.Match?, bell: Boolean) {
        val left = LiveTheme.edge() * k
        val right = LiveTheme.right() * k
        val y = Y * k
        val half = 6 * k
        val nextX = right - NEXT_W * k
        val end = if (p.whole) right else nextX - NEXT_GAP * k
        fun px(t: Long): Float = left + (end - left) * Ui.clamp((t - p.start) / Math.max(1L, p.end - p.start).toFloat())
        fun bar(a: Float, z: Float, color: Int) {
            if (z <= a) return
            fill.color = color
            c.drawRoundRect(a, y - half, Math.max(z, a + 2 * half), y + half, half, half, fill)
        }
        bar(left, end, look.track)
        if (!p.whole) bar(nextX, right, look.track)
        val rad = (if (focused || p.to >= 0) 22 else 17) * k
        val dot: Float
        if (p.clock) {
            val pw = Math.max(86 * k, lit.measureText(Ui.tr("AO VIVO", "LIVE")) + 30 * k)
            val moved = p.behind || p.to >= 0
            val two = places(px(if (p.to >= 0) p.to else p.at), px(p.now), left, end, pw / 2, if (moved) rad else 0f, 6 * k)
            dot = two[0]
            val pill = two[1]
            val upTo = if (moved) dot else pill
            val reach = if (p.low > 0) Math.min(px(p.low), upTo) else left
            if (reach > left + 2 * half) bar(left, upTo, look.faint)
            bar(if (reach > left + 2 * half) reach else left, upTo, look.fill)
            if (moved) {
                fill.color = Ui.alpha(look.live(), 0.75f)
                c.drawRect(dot, y - half, pill, y + half, fill)
            }
            marks(c, p, match, ::px, y)
            val on = focused && !moved
            val grow = if (on) 1.12f else 1f
            val ph = 38 * k * Math.max(1f, Ui.grown() * 0.95f)
            r.set(pill - pw / 2 * grow, y - ph / 2 * grow, pill + pw / 2 * grow, y + ph / 2 * grow)
            if (on) {
                r.inset(-5 * k, -5 * k)
                SoftShadow.draw(c, r, r.height() / 2, 18 * k, 6 * k, 0x66000000)
                fill.color = look.fill
                c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill)
                r.inset(5 * k, 5 * k)
            }
            fill.color = look.live()
            c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill)
            lit.color = if (LiveTheme.luminance(look.live()) > 0.4f) 0xFF101214.toInt() else LiveTheme.readable(0xFFFFFFFF.toInt(), look.live())
            c.drawText(Ui.tr("AO VIVO", "LIVE"), pill, y + Ui.halfCap(lit), lit)
            if (moved) thumb(c, dot, y, rad, focused || p.to >= 0)
        } else {
            val here = px(p.at)
            dot = if (p.to >= 0) px(p.to) else here
            bar(left, Math.max(here, dot), Ui.alpha(look.fill, 0.55f))
            bar(left, Math.min(here, dot), look.fill)
            marks(c, p, match, ::px, y)
            thumb(c, dot, y, rad, focused || p.to >= 0)
        }
        labels(c, p, left, right, nextX, bell)
        if (share() > 0.004f || p.to >= 0) over(c, p, dot, left, right)
    }

    private fun thumb(c: Canvas, x: Float, y: Float, rad: Float, on: Boolean) {
        if (on) {
            fill.color = Ui.alpha(look.fill, 0.3f)
            c.drawCircle(x, y, rad + 9 * k, fill)
        }
        r.set(x - rad, y - rad, x + rad, y + rad)
        SoftShadow.draw(c, r, rad, 14 * k, 5 * k, 0x80000000.toInt())
        fill.color = look.fill
        c.drawCircle(x, y, rad, fill)
    }

    /** The goals and red cards, a crest at each; played late, only those that have come. */
    private fun marks(c: Canvas, p: Place, m: LiveMoments.Match?, px: (Long) -> Float, y: Float) {
        if (m == null || p.clock && !p.ofShow) return
        val base = if (p.clock) p.start else 0L
        val red = Runnable { view.postInvalidate() }
        for (mo in if (p.behind) LiveMoments.seen(m, p.at - base) else m.moments) {
            if (base + mo.at > p.end) continue
            val x = px(base + mo.at)
            val url = if (mo.home) m.homeLogo else m.awayLogo
            LiveCrest.draw(c, view.context, url, if (mo.home) m.home else m.away, if (mo.home) m.homeColor else m.awayColor, x, y, 42 * k, 0xFF20262A.toInt(), red)
            if (mo.kind == LiveMoments.RED) {
                fill.color = 0xFFE5322D.toInt()
                c.drawRoundRect(x + 10 * k, y - 26 * k, x + 24 * k, y - 6 * k, 3 * k, 3 * k, fill)
            }
        }
    }

    /** Under it: when the show began, and when the next one does; or the time gone and left. */
    private fun labels(c: Canvas, p: Place, left: Float, right: Float, nextX: Float, bell: Boolean) {
        val base = (Y + 52) * k + (small.textSize - 26 * k) * 0.8f
        if (!p.clock) {
            c.drawText(LiveView.clock(if (p.to >= 0) p.to else p.at), left, base, small)
            small.textAlign = Paint.Align.RIGHT
            c.drawText("−" + LiveView.clock(Math.max(0L, p.end - (if (p.to >= 0) p.to else p.at))), right, base, small)
            small.textAlign = Paint.Align.LEFT
            return
        }
        if (p.ofShow || p.behind) c.drawText(Ui.time(p.start), left, base, small)
        if (p.whole) {
            if (!p.ofShow) return
            small.textAlign = Paint.Align.RIGHT
            c.drawText(Ui.time(p.end), right, base, small)
            small.textAlign = Paint.Align.LEFT
            return
        }
        val at = Ui.time(p.next!!.start)
        c.drawText(at, nextX, base, small)
        var x = nextX + small.measureText(at) + 14 * k
        if (bell) {
            Symbols.draw(view.context, c, "bell", x + 11 * k, base - Ui.halfCap(small), 24 * k, look.ink)
            x += 32 * k
        }
        Marquee.line(c, p.next!!.title, x, base, right - x, name, k, true)
    }

    /** The time there over the dot, and what the buttons do. */
    private fun over(c: Canvas, p: Place, dot: Float, left: Float, right: Float) {
        val a = if (p.to >= 0 && aim < 0) 1f else share()
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, (Y - 260) * k, 1920 * k, 1080 * k, Math.round(255 * a)) else c.save()
        val to = if (p.to >= 0) p.to else p.at
        val line = if (p.clock) late(p.now - to) else LiveCatchup.skipLabel(to, p.at)
        val time = if (p.clock) Ui.time(to) else LiveView.clock(to)
        hint.textAlign = Paint.Align.CENTER
        val w = Math.max(there.measureText(time), hint.measureText(line)) / 2
        val x = Math.max(left + w, Math.min(right - w, dot))
        val foot = (Y - 50) * k
        c.drawText(line, x, foot, hint)
        c.drawText(time, x, foot - hint.textSize * 1.35f, there)
        hint.textAlign = Paint.Align.LEFT
        if (aim >= 0 || p.to < 0) {
            val y = HINTS_Y * k + Ui.halfCap(hint)
            var at = left
            val ok = Ui.tr("OK reproduz daqui", "OK plays from here")
            c.drawText(ok, at, y, strong)
            at += strong.measureText(ok) + 48 * k
            val held = Ui.tr("Segure ◀ ▶ para ir mais rápido", "Hold ◀ ▶ to go faster")
            c.drawText(held, at, y, hint)
            at += hint.measureText(held) + 48 * k
            c.drawText(if (p.clock && !p.behind) Ui.tr("Voltar continua ao vivo", "Back keeps you live") else Ui.tr("Voltar cancela", "Back cancels"), at, y, hint)
        }
        c.restoreToCount(save)
    }

    companion object {
        /** The show on at `at`; null when the guide has none then. Pure. */
        fun showAt(list: List<Xtream.Program>?, at: Long): Xtream.Program? = list?.firstOrNull { it.start <= at && it.end > at }

        /** The line's middle; the middle of the buttons, where the hints go. */
        const val Y = 868f
        private const val HINTS_Y = 1000f
        private const val NEXT_W = 376f
        private const val NEXT_GAP = 8f
        /** As on demand (VodOverlay): one press goes there soon, a few a little later; further along there's time to look. */
        private const val SOON_MS = 700L
        private const val NEAR_MS = 1600L
        private const val LOOK_MS = 3500L
        private const val WAIT_MS = 12_000L

        /** "8 min behind live", under a minute "40 s behind live", "Live" at it. */
        @JvmStatic
        fun late(ms: Long): String =
            if (ms < 1500) Ui.tr("Ao vivo", "Live")
            else (if (ms < 60_000) (ms / 1000).toString() + " s" else Math.round(ms / 60_000.0).toString() + Ui.min()) + Ui.tr(" atrás do ao vivo", " behind live")

        /** One step of `one` from `from`, held it grows (`run`: the presses in a row), between `low` and `high`. Pure. */
        @JvmStatic
        fun next(from: Long, one: Long, run: Int, low: Long, high: Long): Long =
            Math.max(low, Math.min(high, from + one * (if (run >= 12) 6 else if (run >= 5) 3 else 1)))

        /**
         * Where the dot and the middle of LIVE go for `at` and `live` on a line from `left` to `end`: LIVE all on the
         * line, the dot clear of it. `rad` 0: no dot. Pure.
         */
        @JvmStatic
        fun places(at: Float, live: Float, left: Float, end: Float, half: Float, rad: Float, gap: Float): FloatArray {
            var pill = Math.max(left + half, Math.min(end - half, live))
            if (rad <= 0) return floatArrayOf(pill, pill)
            val dot = Math.max(left, Math.min(at, pill - half - rad - gap))
            pill = Math.max(pill, dot + rad + gap + half)
            return floatArrayOf(dot, pill)
        }
    }
}
