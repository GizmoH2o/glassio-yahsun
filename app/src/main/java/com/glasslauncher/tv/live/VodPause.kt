package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import com.glasslauncher.tv.data.TitlePeople

/**
 * Paused a few seconds, in place of the bar's name and buttons: the title's logo, what it is, its story and who's in it,
 * the line lower down. ▼ opens the cast, the one in focus with what else they were in. Left a while longer, it all goes
 * dark but for the time and what's left, somewhere else each minute (the picture under it is a still one).
 * VodOverlay says when, and draws the line and the clock. Measurements in a 1920×1080 space.
 */
internal class VodPause(private val view: VodOverlay, private val live: VodPlayer) {
    companion object {
        /** After the last key: this comes, and then the dark. */
        const val AFTER_MS = 4000L
        const val DARK_MS = 120_000L
        /** The dark's words stay this long in a place. */
        const val STAY_MS = 60_000L
        /** The line's middle, with this up. */
        const val LINE_Y = 988f
        /** Where the cast ends, over the line. */
        private const val FOOT = 916f
        private const val SPACE = 44f
        private const val WORDS = 900f
        private const val LOGO_W = 760f
        private const val LOGO_H = 230f
        private const val FACE = 104f
        private const val FACES = 4
        private const val CARD_W = 200f
        private const val CARD_H = 240f
        private const val OPEN_W = 220f
        private const val OPEN_H = 274f
        private const val PAD = 28f
        private const val GAP = 28f
        private const val ROW_H = OPEN_H + 2 * PAD
        private const val MIDDLE = 300f
        private const val POSTER_W = 132f
        private const val POSTER_H = 198f
        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xFFD2D2D7.toInt()
        private const val BLANK = 0xFF3A3A3F.toInt()
        /** Where the dark's words begin, each in turn. */
        private val PLACES = arrayOf(1010f to 300f, 150f to 520f, 1080f to 620f, 170f to 220f, 620f to 420f)

        fun place(turn: Long): Pair<Float, Float> = PLACES[(turn % PLACES.size).toInt()]
        /** Two letters for someone with no photo. Pure. */
        fun initials(name: String): String {
            val w = name.split(' ').filter { it.isNotBlank() }
            return if (w.isEmpty()) "" else (w.first().take(1) + if (w.size > 1) w.last().take(1) else "").uppercase()
        }
    }

    /** Up in place of the bar; its cast open; dark. */
    var up = false
        private set
    var cast = false
        private set
    var dark = false
        private set
    private var darkAt = 0L
    /** A key that only woke it ends here. */
    private var woke = 0
    private var focus = 0
    private val shown = Spring.enter()
    private val opened = Spring.enter()
    private val dim = Spring.enter()
    private val along = Spring.select()
    private var restAt = 0L
    /** How much of each one's other titles there's room made for. */
    private var wide = FloatArray(0)
    private var asked: String? = null
    private var about: VodAbout? = null

    private var k = 0f
    private val r = RectF()
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private lateinit var title: Paint
    private lateinit var meta: Paint
    private lateinit var story: TextPaint
    private lateinit var name: Paint
    private lateinit var part: Paint
    private lateinit var head: Paint
    private lateinit var big: Paint
    private lateinit var actor: Paint
    private lateinit var fact: TextPaint
    private lateinit var poster: TextPaint
    private lateinit var letters: Paint
    private lateinit var time: Paint
    private lateinit var side: Shader
    private lateinit var under: Shader
    private var storyLines: StaticLayout? = null
    private var storyOf = ""

    /** 0..1: how much of it there is in place of the bar's own; how dark it is. */
    fun share(): Float = Ui.clamp(shown.value)
    fun darkness(): Float = Ui.clamp(dim.value)

    private fun people(): List<TitlePeople.Person> = about?.cast.orEmpty()

    /** Paused: what's to say of it, fetched before it's wanted. */
    fun ready(p: VodPlay) {
        about = VodAbout.known(p)
        val key = p.key()
        if (asked == key) return
        asked = key
        cast = false
        focus = 0
        along.snap(0f)
        VodAbout.ask(live, p) { view.postInvalidate() }
    }

    fun enter() {
        if (up) return
        up = true
        cast = false
        view.invalidate()
    }

    /** The bar's own again, or none. */
    fun leave() {
        up = false
        cast = false
    }

    /** It plays: asked for again at the next pause if it didn't come. */
    fun over() {
        leave()
        wake()
        if (about == null) asked = null
    }

    fun darken(now: Long) {
        if (dark) return
        dark = true
        darkAt = now
        cast = false
        view.invalidate()
    }

    fun wake() {
        dark = false
        view.invalidate()
    }

    /** Any key lights it again: the arrows and Back do only that. True: it's spent. */
    fun lit(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (woke != 0 && code == woke) {
            if (!down) woke = 0
            return true
        }
        if (!dark || !down) return false
        wake()
        if (code != KeyEvent.KEYCODE_BACK && code !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) return false
        woke = code
        return true
    }

    /** ▼: the cast; false when there's none to open. */
    fun openCast(): Boolean {
        if (cast || people().isEmpty()) return false
        cast = true
        focus = focus.coerceIn(people().indices)
        along.snap(focus.toFloat())
        moved()
        return true
    }

    fun closeCast() {
        cast = false
        view.invalidate()
    }

    fun move(by: Int) {
        val to = (focus + by).coerceIn(people().indices)
        if (to == focus) return
        focus = to
        along.target = to.toFloat()
        moved()
    }

    private fun moved() {
        restAt = android.os.SystemClock.uptimeMillis()
        people().getOrNull(focus)?.let { LiveSpeech.say(view, LiveSpeech.join(it.role.ifEmpty { null }, it.name)) }
        view.invalidate()
    }

    /** Their other titles; none in a Kids profile, where they may not be for children. */
    private fun titles(i: Int): List<VodAbout.Title> =
        if (LiveProfiles.kids(live)) emptyList() else people().getOrNull(i)?.let { VodAbout.titles(it.id, live.play.tmdb) }.orEmpty()

    fun step(dt: Float, now: Long): Boolean {
        shown.target = if (up && !dark) 1f else 0f
        opened.target = if (cast) 1f else 0f
        dim.target = if (dark) 1f else 0f
        var moving = false
        for (s in arrayOf(shown, opened, dim, along)) moving = s.step(dt) || moving
        val n = people().size
        if (wide.size != n) wide = FloatArray(n)
        if (cast) {
            if (now - restAt > 200) {
                if (!LiveProfiles.kids(live)) people().getOrNull(focus)?.let { VodAbout.askTitles(live, it.id, live.play.tv, live.play.tmdb) { view.postInvalidate() } }
            } else moving = true
            for (i in 0 until n) {
                val to = titles(i).size.toFloat()
                if (wide[i] == to) continue
                wide[i] = if (Spring.still || Math.abs(to - wide[i]) < 0.01f) to else wide[i] + (to - wide[i]) * minOf(1f, dt * 12)
                moving = true
            }
        }
        return moving
    }

    private fun size(k: Float) {
        this.k = k
        title = Ui.text(Ui.displaySemibold, 104 * k, WHITE)
        title.letterSpacing = -0.01f
        meta = Ui.text(Ui.semibold, 32 * k, WHITE)
        story = TextPaint(Ui.text(Ui.medium, 30 * k, WHITE))
        name = Ui.text(Ui.semibold, 26 * k, WHITE)
        part = Ui.text(Ui.medium, 24 * k, SOFT)
        head = Ui.text(Ui.displaySemibold, 48 * k, WHITE)
        big = Ui.text(Ui.displaySemibold, 38 * k, WHITE)
        actor = Ui.text(Ui.medium, 28 * k, WHITE)
        fact = TextPaint(Ui.text(Ui.medium, 24 * k, WHITE))
        poster = TextPaint(Ui.text(Ui.medium, 21 * k, WHITE))
        letters = Ui.text(Ui.semibold, 34 * k, WHITE)
        letters.textAlign = Paint.Align.CENTER
        time = Ui.numbers(Ui.displaySemibold, 176 * k, SOFT)
        time.letterSpacing = -0.03f
        side = LinearGradient(0f, 0f, 1500 * k, 0f, intArrayOf(0xE6000000.toInt(), 0xB3000000.toInt(), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        under = LinearGradient(0f, 520 * k, 0f, 1080 * k, 0, 0xEB000000.toInt(), Shader.TileMode.CLAMP)
        storyLines = null
    }

    private fun lines(t: String, p: TextPaint, w: Float, most: Int, gap: Float): StaticLayout =
        StaticLayout.Builder.obtain(t, 0, t.length, p, Math.round(w)).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, gap).setIncludePad(false).setMaxLines(most).setEllipsize(TextUtils.TruncateAt.END).build()

    /** The provider's words when TMDB has none. */
    private fun story(): String {
        val p = live.play
        return about?.story?.ifEmpty { null } ?: if (!p.tv) "" else
            live.episodes.firstOrNull { it.season == p.season && it.number == p.episode }?.plot.orEmpty().trim()
    }

    private fun under(length: Long): String {
        val p = live.play
        if (p.tv) return VodPlay.label(p.season, p.episode, p.episodeTitle)
        val by = about?.by.orEmpty()
        return listOf(if (p.year > 0) p.year.toString() else "", if (length > 0) LiveHome.length(length) else "",
            if (by.isEmpty()) "" else Ui.tr("Realizado por ", "Directed by ") + by).filter { it.isNotEmpty() }.joinToString("  ·  ")
    }

    /** All of it but the clock and the line, `a` of it there. */
    fun draw(c: Canvas, k: Float, a: Float, logo: Bitmap?, tinted: android.graphics.ColorFilter?, length: Long) {
        if (a <= 0.004f) return
        if (k != this.k) size(k)
        val w = c.width.toFloat()
        val h = c.height.toFloat()
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * a)) else c.save()
        val o = Ui.clamp(opened.value)
        val story = story()
        val people = people()
        fill.color = -1
        if (story.isNotEmpty() || people.isNotEmpty()) {
            fill.shader = side
            c.drawRect(0f, 0f, w, h, fill)
        }
        fill.shader = under
        c.drawRect(0f, 520 * k, w, h, fill)
        fill.shader = null
        if (o > 0f) c.drawColor(Ui.alpha(0xFF000000.toInt(), 0.5f * o))
        if (o < 0.996f) {
            val own = c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * (1 - o)))
            c.translate(0f, -40 * k * o)
            drawAbout(c, story, people, logo, tinted, length)
            c.restoreToCount(own)
        }
        if (o > 0.004f) {
            val own = c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * o))
            c.translate(0f, 60 * k * (1 - o))
            drawCast(c, people)
            c.restoreToCount(own)
        }
        c.restoreToCount(save)
    }

    /** From the line up: the first of the cast, the story, what it is, the logo or the name. */
    private fun drawAbout(c: Canvas, story: String, people: List<TitlePeople.Person>, logo: Bitmap?, tinted: android.graphics.ColorFilter?, length: Long) {
        val x = LiveTheme.edge() * k
        var y = FOOT * k
        if (people.isNotEmpty()) {
            drawFaces(c, people, x, y)
            y -= (FACE + SPACE) * k
        }
        if (story.isNotEmpty()) {
            if (story != storyOf) storyLines = null
            storyOf = story
            val l = storyLines ?: lines(story, this.story, WORDS * k, 4, 1.18f).also { storyLines = it }
            y -= l.height
            at(c, l, x, y)
            y -= 24 * k
        }
        val under = under(length)
        if (under.isNotEmpty()) {
            Marquee.line(c, under, x, y - meta.descent(), 1200 * k, meta, k, true, view)
            y -= meta.descent() - meta.ascent() + 16 * k
        }
        if (logo != null) {
            val z = minOf(LOGO_W * k / logo.width, LOGO_H * k / logo.height)
            r.set(x, y - logo.height * z, x + logo.width * z, y)
            fill.color = -1
            fill.colorFilter = tinted
            c.drawBitmap(logo, null, r, fill)
            fill.colorFilter = null
        } else Marquee.line(c, live.play.name, x, y - title.descent(), 1500 * k, title, k, true, view)
    }

    private fun drawFaces(c: Canvas, people: List<TitlePeople.Person>, x0: Float, foot: Float) {
        var x = x0
        val cy = foot - FACE / 2 * k
        val most = 280 * k
        val right = LiveTheme.right() * k
        for (p in people.take(FACES)) {
            val lead = p.role.ifEmpty { p.name }
            val room = minOf(most, maxOf(name.measureText(lead), if (p.role.isEmpty()) 0f else part.measureText(p.name)))
            if (x + (FACE + 20) * k + room > right) break
            r.set(x, foot - FACE * k, x + FACE * k, foot)
            face(c, p, FACE / 2 * k)
            val tx = x + (FACE + 20) * k
            val gap = 18 * k * Ui.grown()
            if (p.role.isEmpty()) Marquee.line(c, lead, tx, cy + Ui.halfCap(name), room + 1, name, k, false)
            else {
                Marquee.line(c, lead, tx, cy - gap + Ui.halfCap(name), room + 1, name, k, false)
                part.color = SOFT
                Marquee.line(c, p.name, tx, cy + gap + Ui.halfCap(part), room + 1, part, k, false)
            }
            x = tx + room + 40 * k
        }
    }

    /** Someone's photo in [r] (their letters without one). */
    private fun face(c: Canvas, p: TitlePeople.Person, round: Float) {
        val b = if (p.photo.isEmpty()) null else LiveLogos.get(live, p.photo) { view.postInvalidate() }
        if (b != null) return image(c, b, round, 0.2f)
        fill.color = BLANK
        c.drawRoundRect(r, round, round, fill)
        c.drawText(initials(p.name), r.centerX(), r.centerY() + Ui.halfCap(letters), letters)
    }

    /** `b` filling [r]; `top`: how much of what doesn't fit goes from above (a face is high in its photo). */
    private fun image(c: Canvas, b: Bitmap, round: Float, top: Float) {
        c.save()
        path.rewind()
        path.addRoundRect(r, round, round, Path.Direction.CW)
        c.clipPath(path)
        val z = maxOf(r.width() / b.width, r.height() / b.height)
        val l = r.centerX() - b.width * z / 2
        val t = r.top - (b.height * z - r.height()) * top
        c.translate(l, t)
        c.scale(z, z)
        fill.color = -1
        c.drawBitmap(b, 0f, 0f, fill)
        c.restore()
    }

    private fun near(i: Int): Float = Ui.clamp(1 - Math.abs(i - along.value))

    /** How wide the open card is, with the titles there are. */
    private fun full(i: Int): Float = 2 * PAD + OPEN_W + 32 + MIDDLE + wide.getOrElse(i) { 0f }.let { if (it <= 0f) 0f else 12 + it * (POSTER_W + 20) }

    /** All of them along the screen, the one in focus an open card at the left. */
    private fun drawCast(c: Canvas, people: List<TitlePeople.Person>) {
        if (people.isEmpty()) return
        val left = LiveTheme.edge()
        val top = FOOT - ROW_H
        c.drawText(if (live.play.tv) Ui.tr("Neste episódio", "In this episode") else Ui.tr("Elenco", "Cast"), left * k, (top - 34) * k, head)
        val widths = FloatArray(people.size) { CARD_W + (full(it) - CARD_W) * near(it) }
        var gone = 0f
        val at = along.value.coerceIn(0f, people.size - 1f)
        for (i in people.indices) gone += (widths[i] + GAP) * Ui.clamp(at - i)
        // The end of the row stays at the right side, when it all fits before it.
        gone = minOf(gone, maxOf(0f, widths.sum() + GAP * (people.size - 1) - (LiveTheme.right() - left)))
        var x = left - gone
        for (i in people.indices) {
            if (x < 1920 && x + widths[i] > 0) drawPerson(c, people[i], i, x, top, widths[i])
            x += widths[i] + GAP
        }
    }

    private fun drawPerson(c: Canvas, p: TitlePeople.Person, i: Int, x: Float, top: Float, w: Float) {
        val f = near(i)
        val role = p.role.ifEmpty { p.name }
        val by = if (p.role.isEmpty()) "" else p.name
        if (f > 0f) {
            r.set(x * k, top * k, (x + w) * k, (top + ROW_H) * k)
            val round = LiveTheme.rowRound(k, 32f)
            SoftShadow.draw(c, r, round, 48 * k * f, 16 * k * f, Ui.alpha(0xFF000000.toInt(), 0.5f * f))
            fill.color = Ui.alpha(LiveTheme.tile, f)
            c.drawRoundRect(r, round, round, fill)
        }
        val px = x + PAD * f
        val py = top + PAD * f
        val pw = CARD_W + (OPEN_W - CARD_W) * f
        val ph = CARD_H + (OPEN_H - CARD_H) * f
        r.set(px * k, py * k, (px + pw) * k, (py + ph) * k)
        face(c, p, LiveTheme.rowRound(k, 24f))
        if (f < 1f) {
            name.color = Ui.alpha(WHITE, 1 - f)
            part.color = Ui.alpha(SOFT, 1 - f)
            val a = top * k + CARD_H * k + 14 * k - name.ascent()
            Marquee.line(c, role, x * k, a, CARD_W * k, name, k, false)
            if (by.isNotEmpty()) Marquee.line(c, by, x * k, a + name.descent() + 4 * k - part.ascent(), CARD_W * k, part, k, false)
            name.color = WHITE
        }
        val g = Ui.clamp((f - 0.5f) * 2)
        if (g <= 0f) return
        c.save()
        c.clipRect(x * k, top * k, (x + w - 8) * k, (top + ROW_H) * k)      // (it's still growing)
        val ink = Ui.alpha(LiveTheme.ink, g)
        val tx = (x + PAD + OPEN_W + 32) * k
        val ty = (top + PAD) * k
        val still = i == focus && f > 0.98f
        big.color = ink
        Marquee.line(c, role, tx, ty - big.ascent() * 0.86f, MIDDLE * k, big, k, still, view)
        if (by.isNotEmpty()) {
            actor.color = ink
            Marquee.line(c, by, tx, ty + (big.descent() - big.ascent()) + 4 * k - actor.ascent(), MIDDLE * k, actor, k, still, view)
        }
        often(p)?.let {
            fact.color = ink
            val l = lines(it, fact, MIDDLE * k, 3, 1.1f)
            at(c, l, tx, (top + PAD + OPEN_H) * k - l.height)
        }
        val m = wide.getOrElse(i) { 0f }
        titles(i).forEachIndexed { n, t ->
            val there = Ui.clamp(m - n)
            if (there <= 0f) return@forEachIndexed
            val l = tx + (MIDDLE + 32 + n * (POSTER_W + 20)) * k
            r.set(l, ty, l + POSTER_W * k, ty + POSTER_H * k)
            val round = LiveTheme.rowRound(k, 14f)
            fill.color = Ui.alpha(BLANK, 0.3f * g)
            c.drawRoundRect(r, round, round, fill)
            LiveLogos.get(live, t.poster) { view.postInvalidate() }?.let { b -> image(c, b, round, 0.5f) }
            poster.color = ink
            at(c, lines(t.name, poster, POSTER_W * k, 2, 1f), l, ty + (POSTER_H + 10) * k)
        }
        c.restore()
    }

    /** "In 4 of 6 episodes this season"; null for a film, or when it isn't known. */
    private fun often(p: TitlePeople.Person): String? {
        if (!live.play.tv) return null
        val n = about?.times?.get(p.id) ?: 0
        val all = VodSeason.known(live.play.tmdb, live.play.season)?.size ?: live.episodes.count { it.season == live.play.season }
        if (n <= 0 || n > all) return null
        return Ui.tr("Em {a} de {b} episódios desta temporada", "In {a} of {b} episodes this season").replace("{a}", n.toString()).replace("{b}", all.toString())
    }

    private fun at(c: Canvas, l: StaticLayout, x: Float, y: Float) {
        c.save()
        c.translate(x, y)
        l.draw(c)
        c.restore()
    }

    /** The picture nearly gone; the time, the title and what's left of it. */
    fun drawDark(c: Canvas, k: Float, now: Long, logo: Bitmap?, tinted: android.graphics.ColorFilter?) {
        val a = darkness()
        if (a <= 0.004f) return
        if (k != this.k) size(k)
        c.drawColor(Ui.alpha(0xFF000000.toInt(), 0.86f * a))
        val (px, py) = place((now - darkAt) / STAY_MS)
        val x = px * k
        var y = py * k
        val save = c.saveLayerAlpha(0f, 0f, c.width.toFloat(), c.height.toFloat(), Math.round(210 * a))
        c.drawText(Ui.clock(System.currentTimeMillis()), x - 6 * k, y + Ui.cap(time), time)
        y += Ui.cap(time) + 48 * k
        val p = live.play
        if (logo != null) {
            val z = minOf(420 * k / logo.width, 120 * k / logo.height)
            r.set(x, y, x + logo.width * z, y + logo.height * z)
            fill.color = -1
            fill.colorFilter = tinted
            c.drawBitmap(logo, null, r, fill)
            fill.colorFilter = null
            y = r.bottom + 28 * k
        } else {
            head.color = WHITE
            Marquee.line(c, p.name, x, y - head.ascent(), 700 * k, head, k, false)
            y += head.descent() - head.ascent() + 16 * k
        }
        val left = LiveHome.left(maxOf(0L, live.length() - live.position()))
        val own = if (p.tv) VodPlay.label(p.season, p.episode, p.episodeTitle) + "  ·  " else ""
        Marquee.line(c, if (live.length() > 0) own + left else own.removeSuffix("  ·  "), x, y - actor.also { it.color = WHITE }.ascent(), 700 * k, actor, k, false)
        c.restoreToCount(save)
    }
}
