package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.KeyEvent

/**
 * The player's channels, at its foot in place of what's on: each a picture of what it shows, the channel's logo on it and
 * how far it is along its lower edge, its name and the minutes left under it. ◀ ▶ go along, OK tunes, ▼ the next group
 * and ▲ up to the groups' names (◀ ▶ change them there; ▲ again leaves). Its colors, focus and corners are the design's.
 * Measurements in a 1920×1080 space.
 */
internal class LiveRail(private val view: LiveView, private val live: Live) {
    private val names: MutableList<String> = ArrayList()
    private val lists: MutableList<List<Xtream.Channel>> = ArrayList()
    private var filter = 0
    private var focus = 0
    private var first = 0
    private var opened = false
    /** On the groups' names, over the cards. */
    private var onNames = false
    /** Prime Video's motion (Settings › Home › Motion): the focused card at the first place, the row sliding under it. */
    private var prime = false
    /** Prime Video's: the first place's card (fractional while sliding), from where, to where, since when. */
    private var pos = 0f
    private var from = 0f
    private var to = 0f
    private var slideAt = 0L
    /** The row glides, the focused card grows as the last one shrinks. */
    private val along = Spring.scroll()
    private val grow = Spring.select()
    private var before = -1
    private var k = 1f
    private lateinit var look: PlayerLook
    private lateinit var show: Paint
    private lateinit var note: Paint
    private lateinit var badge: Paint
    private lateinit var chip: Paint
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val under = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val r = RectF()
    private val logo = RectF()

    fun size(scale: Float, look: PlayerLook) {
        k = scale
        this.look = look
        show = look.over(Ui.text(Ui.semibold, 28 * k, look.ink), 7 * k)
        note = look.over(Ui.text(Ui.medium, 25 * k, look.soft), 7 * k)
        badge = Ui.text(Ui.medium, 24 * k, 0xFFFFFFFF.toInt())
        chip = Ui.text(Ui.semibold, 32 * k, look.ink)
        // Dark at the foot for the logo, a little at the top for the badge.
        under.shader = LinearGradient(0f, 0f, 0f, CARD_H * k, intArrayOf(0x8C040809.toInt(), 0x00000000, 0x00000000, 0xC7040809.toInt()), floatArrayOf(0f, 0.3f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }

    fun open(): Boolean {
        return opened
    }

    fun close() {
        opened = false
    }

    fun step(dt: Float): Boolean {
        var moving = along.step(dt) or grow.step(dt)
        if (prime && pos != to) {
            val t = if (Spring.still) 1f else (SystemClock.uptimeMillis() - slideAt) / PRIME_MS.toFloat()
            pos = if (t >= 1) to else from + (to - from) * primeEase(t)
            moving = true
        }
        return moving
    }

    /** Prime Video's: slides so [focus] is at the first place (at once with [now]). */
    private fun slideTo(now: Boolean) {
        to = focus.toFloat()
        if (now || Spring.still) {
            from = to
            pos = from
            return
        }
        from = pos
        slideAt = SystemClock.uptimeMillis()
    }

    /** There, as far along as [a] (0..1). */
    fun draw(c: Canvas, a: Float) {
        if (lists.isEmpty() || a <= 0.01f) return
        if (a < 0.99f) c.saveLayerAlpha(0f, 0f, c.width.toFloat(), c.height.toFloat(), Math.round(255 * a)) else c.save()
        c.translate(0f, ((1 - a) * 90 - 60 * (Ui.grown() - 1)) * k)
        drawNames(c)
        val list = lists[filter]
        val at = if (prime) pos else along.value
        val lo = Math.max(0, Math.floor(at.toDouble()).toInt() - 1)
        val hi = Math.min(list.size, Math.ceil(at.toDouble()).toInt() + VISIBLE + 2)
        for (i in lo until hi) if (i != focus) card(c, list[i], i - at, if (i == before) 1 - Ui.clamp(grow.value) else 0f, false)
        if (focus in lo until hi) card(c, list[focus], focus - at, if (onNames) 0f else grow.value, !onNames)
        c.restore()
    }

    /** Opens on Recent (Favorites when `favorites`, or nothing's recent), the playing channel in focus when it's there. */
    fun show(favorites: Boolean) {
        if (!fillIn(favorites)) return
        opened = true
        onNames = false
        lists[filter].getOrNull(focus)?.let { LiveSpeech.say(view, LiveSpeech.join(names[filter], view.spoken(it))) }
        view.invalidate()
    }

    private fun fillIn(favorites: Boolean): Boolean {
        val lineup = view.lineup() ?: return false
        names.clear()
        lists.clear()
        add(Ui.tr("Recentes", "Recent"), view.historyChannels())
        val recent = lists.size
        if (lineup.categories.size > 0) add(Ui.tr("Favoritos", "Favorites"), lineup.categories[0].channels)
        val group = view.playingCategory()
        val own = group != null && lineup.categories.indexOf(group) > 1
        if (own) add(group!!.name!!, group.channels)
        if (lineup.categories.size > 1) add(Ui.tr("Todos", "All"), lineup.categories[1].channels)
        if (lists.isEmpty()) return false
        filter = if (favorites && recent < lists.size) recent else 0
        prime = Prefs.primeMotion()
        focusPlaying()
        return true
    }

    private fun add(title: String, list: List<Xtream.Channel>?) {
        if (list == null || list.isEmpty()) return
        names.add(title)
        lists.add(list)
    }

    private fun focusPlaying() {
        focus = 0
        val on = live.playing()
        val list = lists[filter]
        var i = 0
        while (on != null && i < list.size) {
            if (list[i].id == on.id) focus = i
            i++
        }
        first = window(focus, list.size, VISIBLE, 0)
        slideTo(true)
        before = -1
        along.snap(first.toFloat())
        grow.snap(1f)
    }

    /** ◀ ▶ ▲ ▼ and OK; false for the rest, and for ▲ over the groups' names. */
    fun key(code: Int): Boolean {
        val list = lists[filter]
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val dir = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (onNames) {
                    group(filter + dir)
                    return true
                }
                val to = Math.max(0, Math.min(list.size - 1, focus + dir))
                if (to != focus) {
                    before = focus
                    grow.snap(0f)
                    grow.target = 1f
                    focus = to
                    first = window(focus, list.size, VISIBLE, first)
                    along.target = first.toFloat()
                    if (prime) slideTo(false)
                    view.invalidate()
                    LiveSpeech.say(view, view.spoken(list[focus]))
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (onNames) return false
                onNames = true
                LiveSpeech.say(view, names[filter])
                view.invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (onNames) {
                    onNames = false
                    LiveSpeech.say(view, view.spoken(list[focus]))
                    view.invalidate()
                } else group(filter + 1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (onNames) {
                    onNames = false
                    view.invalidate()
                    return true
                }
                close()
                view.tuneFromPlayer(list[focus])
                return true
            }
            else -> return false
        }
    }

    private fun group(to: Int) {
        if (to !in lists.indices || to == filter) return
        filter = to
        focusPlaying()
        LiveSpeech.say(view, names[filter])
        view.invalidate()
    }

    /** The groups' names in a line, the one shown underlined; the keys on them, it's what's selected. */
    private fun drawNames(c: Canvas) {
        var x = LiveTheme.edge() * k
        val mid = NAMES_Y * k
        for (i in names.indices) {
            val tw = Math.min(420 * k, chip.measureText(names[i]))
            val here = i == filter
            val on = here && onNames
            if (on) {
                r.set(x - 24 * k, mid - 30 * k, x + tw + 24 * k, mid + 30 * k)
                val round = LiveTheme.button(r.height(), LiveTheme.panelRound(14 * k))
                fill.color = look.focus
                c.drawRoundRect(r, round, round, fill)
            } else if (here) {
                fill.color = look.ink
                c.drawRoundRect(x, mid + 27 * k, x + tw, mid + 31 * k, 2 * k, 2 * k, fill)
            }
            chip.color = if (on) look.focusInk else if (here) look.ink else look.soft
            Marquee.line(c, names[i], x, mid + Ui.halfCap(chip), tw, chip, k, on)
            x += tw + 44 * k
        }
    }

    /** What a channel shows, as a picture; in focus grown by [g] (0..1) with a ring and a shadow. */
    private fun card(c: Canvas, ch: Xtream.Channel, slot: Float, g: Float, on: Boolean) {
        val left = (LiveTheme.edge() + slot * (CARD_W + CARD_GAP)) * k
        val top = CARD_Y * k
        val wd = CARD_W * k
        val ht = CARD_H * k
        if (left + wd < 0 || left > 1920 * k) return
        // Prime Video's motion: the card past the first place dims.
        if (prime && slot < 0) c.saveLayerAlpha(left, top, left + wd, c.height.toFloat(), Math.round(255 * peek(-slot))) else c.save()
        val now = System.currentTimeMillis()
        val p = onNow(ch, now)
        val rr = LiveTheme.rowRound(k, 20f)
        c.save()
        val z = if (prime || Spring.still) 1f else 1 + GROW * g
        c.scale(z, z, left + wd / 2, top + ht / 2)
        r.set(left, top, left + wd, top + ht)
        if (g > 0.01f) SoftShadow.draw(c, r, rr, 34 * k, 16 * k, Ui.alpha(0xFF000000.toInt(), 0.55f * Ui.clamp(g)))
        val art = if (p == null || !LiveOptions.infoPicture(view.context)) null else view.artOf(p)
        if (art == null) {      // no picture of it: the channel's logo, in the middle
            look.plate(c, r, rr, k, fill)
            logo.set(left + 100 * k, top + 60 * k, left + wd - 100 * k, top + ht - 60 * k)
            view.drawLogoBare(c, ch, logo, 1f, look.light, false)
        } else {
            view.drawCropped(c, art, r, rr)
            c.save()
            c.translate(left, top)
            c.drawRoundRect(0f, 0f, wd, ht, rr, rr, under)
            c.restore()
            logo.set(left + 18 * k, top + ht - 74 * k, left + 138 * k, top + ht - 26 * k)
            view.drawLogoBare(c, ch, logo, 1f, false, true)
        }
        badge.color = if (art == null) look.ink else 0xFFFFFFFF.toInt()
        LiveBadge.drawTopRight(c, view.badgeOf(ch), left + wd - 16 * k, top + 16 * k, badge, k)
        if (p != null) {      // how far it is, along its foot
            c.save()
            clip.rewind()
            clip.addRoundRect(r, rr, rr, Path.Direction.CW)
            c.clipPath(clip)
            val y = top + ht - 8 * k
            fill.color = if (art == null) look.track else 0x4DF5F5F7
            c.drawRect(left, y, left + wd, top + ht, fill)
            fill.color = LiveTheme.accent
            c.drawRect(left, y, left + wd * Ui.clamp((now - p.start) / Math.max(1L, p.end - p.start).toFloat()), top + ht, fill)
            c.restore()
        }
        if (on && prime) Prefs.primeOutline(c, r, rr, k)
        else if (g > 0.01f && !prime) {
            r.inset(-2.5f * k, -2.5f * k)
            look.outline(c, r, rr + 2.5f * k, Ui.alpha(look.focus, Ui.clamp(g)), 5 * k)
        }
        c.restore()
        val lower = 14 * (Ui.grown() - 1) * k
        val number = if (ch.num > 0) ch.num.toString() + "  " else ""
        val name = number + (view.nameWithCountry(ch) ?: "")
        Marquee.line(c, if (p == null) view.nameOf(ch) else p.title, left, top + ht + 54 * k + lower, wd, show, k, on)
        val here = live.playing() != null && live.playing()!!.id == ch.id
        val rest = if (p == null) "" else LiveView.minutesLeft(Math.max(1L, Math.round((p.end - now) / 60_000.0)).toInt())
        Marquee.line(c, LiveMenus.words(if (here) Ui.tr("Assistindo", "Watching") else "", name, rest), left, top + ht + 92 * k + 2.4f * lower, wd, note, k, on)
        c.restore()
    }

    private fun onNow(ch: Xtream.Channel, now: Long): Xtream.Program? {
        val list = view.guideShows.programsOf(ch)
        if (list != null) for (p in list) if (p.start <= now && p.end > now) return p
        return null
    }

    companion object {
        private const val VISIBLE = 4
        private const val CARD_W = 400f
        private const val CARD_H = 225f
        private const val CARD_GAP = 32f
        private const val CARD_Y = 712f
        private const val GROW = 0.06f
        /** The middle of the groups' names. */
        private const val NAMES_Y = 632f
        private const val UP_NEXT_MS = 120_000L

        /** Whether a show ending at `end` is in its last two minutes. Pure. */
        @JvmStatic
        fun upNextDue(now: Long, end: Long): Boolean {
            val left = end - now
            return left > 0 && left <= UP_NEXT_MS
        }

        /** The first card in view: `first` moved as little as it takes to show `focus`. Pure. */
        @JvmStatic
        fun window(focus: Int, size: Int, visible: Int, first: Int): Int {
            var f = first
            if (size <= visible) return 0
            if (focus < f) f = focus
            else if (focus >= f + visible) f = focus - visible + 1
            return Math.max(0, Math.min(f, size - visible))
        }

        /** Prime Video's row slide (as Glassio's rows, PrimeMotion.kt): 370 ms on cubic-bezier(0.35, 0, 0.1, 1). */
        const val PRIME_MS = 370L

        /** Prime Video's curve at [t] (0..1). Pure. */
        @JvmStatic
        fun primeEase(t: Float): Float {
            if (t <= 0) return 0f
            if (t >= 1) return 1f
            // Bezier x(u) solved for u by bisection, then y(u).
            var lo = 0f
            var hi = 1f
            var u = t
            for (i in 0 until 24) {
                u = (lo + hi) / 2
                val x = 3 * (1 - u) * (1 - u) * u * 0.35f + 3 * (1 - u) * u * u * 0.1f + u * u * u
                if (x < t) lo = u else hi = u
            }
            return 3 * (1 - u) * u * u * 1f + u * u * u
        }

        /** How opaque a card is with [past] (0..1) of it past the place, as Prime Video's: 40% all past. Pure. */
        @JvmStatic
        fun peek(past: Float): Float {
            return 1 - 0.6f * Math.max(0f, Math.min(1f, past))
        }
    }
}
