package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent

/**
 * The player's Channels tab: what's on now across the bottom as cards, over the video, with its filters above and the
 * focused channel's later shows below. ◀ ▶ go along the cards, ▲ ▼ change the filter, OK tunes. Its colors, focus and
 * corners are the design's. Measurements in a 1920×1080 space.
 */
internal class LiveRail(private val view: LiveView, private val live: Live) {
    private val names: MutableList<String> = ArrayList()
    private val lists: MutableList<List<Xtream.Channel>> = ArrayList()
    private var filter = 0
    private var focus = 0
    private var first = 0
    private var opened = false
    /** Prime Video's motion (Settings › Home › Motion): the focused card at the first place, the row sliding under it. */
    private var prime = false
    /** Prime Video's: the first place's card (fractional while sliding), from where, to where, since when. */
    private var pos = 0f
    private var from = 0f
    private var to = 0f
    private var slideAt = 0L
    private val slide = Spring.select()
    /** Apple TV's motion (Settings › Home › Motion): the row glides, the focused card grows as the last one shrinks. */
    private var apple = false
    private val along = Spring.scroll()
    private val grow = Spring.select()
    private var before = -1
    private var glass: android.graphics.LinearGradient? = null
    private var k = 1f
    private lateinit var name: Paint
    private lateinit var show: Paint
    private lateinit var note: Paint
    private lateinit var chip: Paint
    private lateinit var fill: Paint
    private val fit = TextPaint()
    private val r = RectF()
    private val logo = RectF()

    fun size(scale: Float) {
        k = scale
        name = Ui.text(Ui.medium, 24 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        show = Ui.text(Ui.semibold, 30 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        note = Ui.text(Ui.medium, 25 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        chip = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        fill = Paint(Paint.ANTI_ALIAS_FLAG)
        glass = null
    }

    fun open(): Boolean {
        return opened
    }

    fun close() {
        opened = false
        slide.target = 0f
    }

    fun step(dt: Float): Boolean {
        var moving = slide.step(dt)
        if (apple) moving = along.step(dt) or grow.step(dt) or moving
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

    /**
     * The Apple TV look: always under the player's progress line, the keys coming to it from there. Its lists for what's
     * playing, without taking the keys.
     */
    fun ready() {
        if (!opened) fillIn(false)
    }

    /** The first group: ▲ leaves the row, for the player above it. */
    fun top(): Boolean = filter == 0

    /** The row under the player, as far along as [a] (0..1); its cards white only while the keys are here. */
    fun drawUnder(c: Canvas, a: Float) {
        if (lists.isEmpty()) return
        c.save()
        c.translate(0f, (1 - a) * 120 * k)
        c.save()
        c.translate(0f, (UNDER_CHIP_Y - CHIP_Y) * k)
        drawChips(c)
        c.restore()
        c.translate(0f, (UNDER_CARD_Y - CARD_Y) * k)
        val list = lists[filter]
        val at = along.value
        val lo = Math.max(0, Math.floor(at.toDouble()).toInt() - 1)
        val hi = Math.min(list.size, Math.ceil(at.toDouble()).toInt() + VISIBLE + 1)
        for (i in lo until hi) if (i != focus) glassCard(c, list[i], i - at, if (opened && i == before) 1 - Ui.clamp(grow.value) else 0f, false)
        if (focus in lo until hi) glassCard(c, list[focus], focus - at, if (opened) grow.value else 0f, opened)
        c.restore()
    }

    /** Opens on Recent (Favorites when `favorites`, or nothing's recent), the playing channel in focus when it's there. */
    fun show(favorites: Boolean) {
        if (!fillIn(favorites)) return
        opened = true
        slide.snap(0f)
        slide.target = 1f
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
        apple = LiveTheme.appleGlass()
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

    /** ◀ ▶ ▲ ▼ and OK; false for the rest. */
    fun key(code: Int): Boolean {
        val list = lists[filter]
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val to = Math.max(0, Math.min(list.size - 1, focus + (if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)))
                if (to != focus) {
                    before = focus
                    grow.snap(0f)
                    grow.target = 1f
                    focus = to
                    first = window(focus, list.size, VISIBLE, first)
                    along.target = first.toFloat()
                    if (prime) slideTo(false)
                    if (prime || apple) view.invalidate()
                    val ch = list[focus]
                    LiveSpeech.say(view, view.spoken(ch))
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val to = Math.max(0, Math.min(lists.size - 1, filter + (if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)))
                if (to != filter) {
                    filter = to
                    focusPlaying()
                    LiveSpeech.say(view, names[filter])
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                close()
                view.tuneFromPlayer(list[focus])
                return true
            }
            else -> return false
        }
    }

    fun draw(c: Canvas) {
        val a = Ui.clamp(slide.value)
        c.save()
        c.translate(0f, (1 - a) * 50 * k)
        drawChips(c)
        val list = lists[filter]
        if (prime) {
            // Prime Video's: every card at its place along the row, the first place's at X; the one before it peeks,
            // dimmed by how much of it is past the place; the focused one gets the outline, and doesn't grow.
            val lo = Math.max(0, Math.floor(pos.toDouble()).toInt() - 1)
            val hi = Math.min(list.size, Math.floor(pos.toDouble()).toInt() + VISIBLE + 1)
            for (i in lo until hi) {
                val slot = i - pos
                val alpha = peek(-slot)
                card(c, list[i], slot, i == focus, alpha)
            }
        } else if (apple) {
            // Apple TV's: the cards either side show at the screen's edges; the focused one last, over its neighbours.
            val at = along.value
            val lo = Math.max(0, Math.floor(at.toDouble()).toInt() - 1)
            val hi = Math.min(list.size, Math.ceil(at.toDouble()).toInt() + VISIBLE + 1)
            for (i in lo until hi) if (i != focus) glassCard(c, list[i], i - at, if (i == before) 1 - Ui.clamp(grow.value) else 0f, false)
            if (focus in lo until hi) glassCard(c, list[focus], focus - at, grow.value, true)
        } else {
            val last = Math.min(list.size, first + VISIBLE)
            // The focused one last: it's bigger, over its neighbours.
            for (i in first until last) if (i != focus) card(c, list[i], (i - first).toFloat(), false, 1f)
            if (focus >= first && focus < last) card(c, list[focus], (focus - first).toFloat(), true, 1f)
        }
        later(c, list[focus])
        c.restore()
    }

    private fun edge(): Float = if (apple) AX else X

    private fun drawChips(c: Canvas) {
        var x = edge() * k
        for (i in names.indices) {
            val t = ellipsize(names[i], chip, 340 * k)
            val tw = chip.measureText(t)
            r.set(x, (CHIP_Y - 24) * k, x + tw + 44 * k, (CHIP_Y + 24) * k)
            // Under the player with the keys above: the see-through pill of where you are, not of what's selected.
            val here = i == filter
            val on = here && (opened || !LiveTheme.appleGlass())
            fill.color = if (on) LiveTheme.tile else if (here) 0x52FFFFFF else LiveTheme.chip()
            c.drawRoundRect(r, LiveTheme.button(r.height(), 24 * k * Math.min(1f, LiveTheme.round)), LiveTheme.button(r.height(), 24 * k * Math.min(1f, LiveTheme.round)), fill)
            chip.color = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
            c.drawText(t, x + 22 * k, CHIP_Y * k + Ui.halfCap(chip), chip)
            x = r.right + 12 * k
        }
    }

    /** The focused card's shadow, blurred once at half size (blurred again for every frame of a move, it cost 1 ms). */
    private var shadowPic: android.graphics.Bitmap? = null
    private val soft = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    private fun shadow(): android.graphics.Bitmap = shadowPic ?: run {
        val pad = SHADOW_PAD / 2
        val b = android.graphics.Bitmap.createBitmap((A_W / 2 + 2 * pad).toInt(), (CARD_H / 2 + 2 * pad).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        p.color = 0x80000000.toInt()
        p.maskFilter = android.graphics.BlurMaskFilter(pad / 2, android.graphics.BlurMaskFilter.Blur.NORMAL)
        Canvas(b).drawRoundRect(pad, pad, pad + A_W / 2, pad + CARD_H / 2, 13f, 13f, p)
        b.also { shadowPic = it }
    }

    /**
     * A card of Apple TV's motion: see-through dark glass with light on its top edge (drawn, not blurred: no app can
     * read the video behind); in focus white, grown by [g] (0..1), with a shadow.
     */
    private fun glassCard(c: Canvas, ch: Xtream.Channel, slot: Float, g: Float, on: Boolean) {
        val left = (AX + slot * (A_W + A_GAP)) * k
        val top = CARD_Y * k
        val wd = A_W * k
        val ht = CARD_H * k
        if (left + wd < 0 || left > 1920 * k) return
        c.save()
        val z = if (Spring.still) 1f else 1 + A_GROW * g
        c.scale(z, z, left + wd / 2, top + ht / 2)
        r.set(left, top, left + wd, top + ht)
        val rr = 26 * k
        val solid = LiveTheme.highContrast
        if (on) {
            val pad = SHADOW_PAD * k
            r.set(left - pad, top - pad + 14 * k, left + wd + pad, top + ht + pad + 14 * k)
            c.drawBitmap(shadow(), null, r, soft)
            r.set(left, top, left + wd, top + ht)
            fill.color = LiveTheme.tile
            c.drawRoundRect(r, rr, rr, fill)
        } else {
            fill.color = if (solid) 0xFF1C1C20.toInt() else 0x9E16161A.toInt()
            c.drawRoundRect(r, rr, rr, fill)
            if (glass == null) glass = android.graphics.LinearGradient(0f, top, 0f, top + ht, 0x66FFFFFF, 0x14FFFFFF, android.graphics.Shader.TileMode.CLAMP)
            fill.shader = glass
            fill.color = 0xFFFFFFFF.toInt()
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = 1.5f * k
            r.inset(0.75f * k, 0.75f * k)
            c.drawRoundRect(r, rr, rr, fill)
            fill.style = Paint.Style.FILL
            fill.shader = null
        }
        words(c, ch, left, top, wd, on)
        c.restore()
    }

    private fun card(c: Canvas, ch: Xtream.Channel, slot: Float, on: Boolean, alpha: Float) {
        val left = (X + slot * (CARD_W + CARD_GAP)) * k
        val top = CARD_Y * k
        val wd = CARD_W * k
        val ht = CARD_H * k
        if (left + wd < 0 || left > 1920 * k) return
        c.save()
        // Dimmed (Prime Video's card past the place): one small layer, this card only.
        if (alpha < 0.999f) c.saveLayerAlpha(left - 4 * k, top - 4 * k, left + wd + 4 * k, top + ht + 4 * k, Math.round(alpha * 255))
        if (on && !prime) {
            c.translate(0f, -8 * k)
            c.scale(LiveTheme.LIFT, LiveTheme.LIFT, left + wd / 2, top + ht / 2)
        }
        r.set(left, top, left + wd, top + ht)
        val rr = LiveTheme.rowRound(k, 20f)
        if (on && !prime) fill.setShadowLayer(24 * k, 0f, 10 * k, 0x99000000.toInt())
        fill.color = if (on) LiveTheme.tile else (LiveTheme.card and 0x00FFFFFF) or 0xE6000000.toInt()
        c.drawRoundRect(r, rr, rr, fill)
        fill.clearShadowLayer()
        if (!on) LiveTheme.rim(c, r, rr, 1.5f * k)
        words(c, ch, left, top, wd, on)
        // Prime Video's outline: white, 3 thick, 2 outside the card.
        if (on && prime) {
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = 3 * k
            fill.color = 0xFFFFFFFF.toInt()
            val g = 2 * k + 1.5f * k
            r.set(left - g, top - g, left + wd + g, top + ht + g)
            c.drawRoundRect(r, rr + g, rr + g, fill)
            fill.style = Paint.Style.FILL
        }
        c.restore()
    }

    /** What a card says: its logo, number and badge, what's on, the minutes left and how far it is. */
    private fun words(c: Canvas, ch: Xtream.Channel, left: Float, top: Float, wd: Float, on: Boolean) {
        val ink = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
        val pad = 20 * k
        val inner = wd - 2 * pad
        logo.set(left + pad, top + pad, left + pad + 112 * k, top + pad + 56 * k)
        view.drawLogoBare(c, ch, logo, 1f, on && LiveTheme.plateOnFocus(), true)
        var badgeTop = top + pad
        if (ch.num > 0) {
            note.color = ink
            note.alpha = 235
            note.textAlign = Paint.Align.RIGHT
            c.drawText(ch.num.toString(), left + wd - pad, top + 52 * k, note)
            note.textAlign = Paint.Align.LEFT
            badgeTop = top + 62 * k
        }
        // Its resolution badge under the number, at the card's right.
        LiveBadge.drawTopRight(c, view.badgeOf(ch), left + wd - pad, badgeTop, note, k)
        val now = System.currentTimeMillis()
        val p = onNow(ch, now)
        show.color = ink
        c.drawText(ellipsize(if (p == null) ch.name else p.title, show, inner), left + pad, top + 122 * k, show)
        if (p != null) {
            note.color = ink
            note.alpha = 240
            val here = live.playing() != null && live.playing()!!.id == ch.id
            val left2 = LiveView.minutesLeft(Math.max(1L, Math.round((p.end - now) / 60_000.0)).toInt())
            c.drawText(ellipsize(if (here) Ui.tr("Assistindo", "Watching") + "  ·  " + left2 else left2, note, inner), left + pad, top + 158 * k, note)
            val y = top + 182 * k
            val end = left + pad + inner * Ui.clamp((now - p.start) / Math.max(1L, p.end - p.start).toFloat())
            fill.color = if (on) (LiveTheme.ink and 0x00FFFFFF) or 0x33000000 else LiveTheme.pg(0x40FFFFFF)
            c.drawRoundRect(left + pad, y, left + pad + inner, y + 6 * k, 3 * k, 3 * k, fill)
            fill.color = if (on) LiveTheme.ink else LiveTheme.text
            c.drawRoundRect(left + pad, y, Math.max(left + pad + 6 * k, end), y + 6 * k, 3 * k, 3 * k, fill)
        }
    }

    private fun onNow(ch: Xtream.Channel, now: Long): Xtream.Program? {
        val list = view.guideShows.programsOf(ch)
        if (list != null) for (p in list) if (p.start <= now && p.end > now) return p
        return null
    }

    private fun later(c: Canvas, ch: Xtream.Channel) {
        val now = System.currentTimeMillis()
        var x = edge() * k
        val base = LATER_Y * k + Ui.halfCap(chip)
        chip.color = LiveTheme.pg(0xFFFFFFFF.toInt())
        var head = Ui.tr("Depois em ", "Later on ") + view.nameWithCountry(ch)
        head = ellipsize(head, chip, 460 * k)
        c.drawText(head, x, base, chip)
        x += chip.measureText(head) + 24 * k
        val list = view.guideShows.programsOf(ch)
        var shown = 0
        val room = (1920 - X - 300) * k
        var i = 0
        while (list != null && i < list.size && shown < 3) {
            val p = list[i++]
            if (p.start <= now) continue
            val t = ellipsize(Ui.time(p.start) + "  " + p.title, note, 330 * k)
            val tw = note.measureText(t)
            if (x + tw + 40 * k > room) break
            r.set(x, (LATER_Y - 26) * k, x + tw + 40 * k, (LATER_Y + 26) * k)
            fill.color = LiveTheme.chip()
            val rr = LiveTheme.panelRound(14 * k)
            c.drawRoundRect(r, rr, rr, fill)
            note.color = LiveTheme.pg(0xFFFFFFFF.toInt())
            c.drawText(t, x + 20 * k, LATER_Y * k + Ui.halfCap(note), note)
            x = r.right + 14 * k
            shown++
        }
        note.color = LiveTheme.pg(0xFFFFFFFF.toInt())
        note.textAlign = Paint.Align.RIGHT
        c.drawText(Ui.tr("OK para assistir  ·  Voltar fecha", "OK tunes  ·  Back closes"), (1920 - edge()) * k, base, note)
        note.textAlign = Paint.Align.LEFT
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        private const val VISIBLE = 5
        private val X: Float get() = LiveTheme.edge()
        private const val CARD_W = 326f
        private const val CARD_H = 214f
        private const val CARD_GAP = 24f
        /** Apple TV's: 80 from the edges, five cards 320 wide, 40 apart; the focused one 7% bigger. */
        private const val AX = 80f
        private const val A_W = 320f
        private const val A_GAP = 40f
        private const val A_GROW = 0.07f
        private const val SHADOW_PAD = 48f
        /** Under the player's progress line (the Apple TV look). */
        private const val UNDER_CHIP_Y = 784f
        private const val UNDER_CARD_Y = 822f
        private const val CHIP_Y = 640f
        private const val CARD_Y = 686f
        private const val LATER_Y = 966f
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
