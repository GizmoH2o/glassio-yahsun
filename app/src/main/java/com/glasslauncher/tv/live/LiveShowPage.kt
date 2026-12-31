package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.function.Consumer

/**
 * A show's own page: its picture over the whole screen, its lettering, what's on of it now, the story and its buttons
 * (what the guide offers for it), then rows of cards: its other airings, from the ones on now, and what can be
 * watched again. Going down to them, the show draws in to a line at the top. OK on another airing opens that one's choices;
 * Back closes. A show without a picture stands beside its channel's logo.
 */
internal class LiveShowPage(
    c: Context, lineup: Xtream.Lineup?, private val channel: Xtream.Channel, private val show: Xtream.Program,
    private val labels: List<String>, private val icons: List<String>, private val actions: List<Runnable>,
    private val names: Names, private val airing: Airing, private val recording: Consumer<LiveRecordings.Rec>
) : LiveDialog(c) {
    /** Another airing picked: the guide's choices for it (watch it on now, else remind or record). */
    fun interface Airing {
        fun open(channel: Xtream.Channel, p: Xtream.Program)
    }

    /** A channel as Live TV shows it: its name without the country, and that country's tag ("" for none, or tags off). */
    interface Names {
        fun name(ch: Xtream.Channel): String
        fun tag(ch: Xtream.Channel): String
    }

    /** Watch again: what's over and can still be seen, newest first; a recording's Rec (else null: the catch-up). */
    private val pastChannels: MutableList<Xtream.Channel> = ArrayList()
    private val pastShows: MutableList<Xtream.Program> = ArrayList()
    private val pastRecs: MutableList<LiveRecordings.Rec?> = ArrayList()
    /** The airings: on now on other channels, and still to come. */
    private val nextChannels: MutableList<Xtream.Channel> = ArrayList()
    private val nextShows: MutableList<Xtream.Program> = ArrayList()
    /** Which row has the focus (0 buttons, 1 On now, 2 Coming up, 3 Watch again) and where in each. */
    private var airAt = 0
    private var pastAt = 0
    private val page: Page
    /** What's reminded or recorded, by LiveSchedule's keys. */
    private var marks: Set<String> = emptySet()
    private var info: LiveTmdb.Info? = null
    /** A repeat: when it was first on. */
    private var firstOn = ""
    private var searched = false
    private var row = 0
    private var button = 0

    init {
        page = Page(c)
        info = LiveTmdb.of(c, show, Runnable {
            page.post {
                info = LiveTmdb.known(context, show.title)
                page.invalidate()
            }
        })
        findAirings(c, lineup)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(page)
        val w = window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(0))
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        page.isFocusable = true
        page.requestFocus()
        LiveSpeech.say(page, show.title)
    }

    /** When it's on again (the full guide, the next week), on the channels of the list. */
    private fun findAirings(c: Context, shown: Xtream.Lineup?) {
        val folded = Xtream.fold(LiveArt.name(show.title))
        val app = c.applicationContext
        if (folded.isEmpty() || shown == null || !LiveOptions.fullGuide(app)) {
            searched = true
            return
        }
        val lineup = shown.still()
        Thread({
            val first = if (show.repeat) LiveTags.firstOn(app, channel.epg, show) else null
            if (first != null && (first[0] as Long) < show.start) {
                var by = ""
                for (ch in lineup.all()) {
                    if (!(first[1] as String).equals(ch.epg, ignoreCase = true)) continue
                    by = ", " + names.name(ch)
                    break
                }
                val line = Ui.tr("Passou ", "Earlier: ") + SimpleDateFormat("EEE d MMM", Ui.locale()).format(Date(first[0] as Long)) +
                    ", " + Ui.time(first[0] as Long) + by
                page.post {
                    firstOn = line
                    page.invalidate()
                }
            }
            val now = System.currentTimeMillis()
            val found = XmltvStore.findAll(app, folded.jsplit(" "), now, now + 7 * 24 * 3600_000L, 200)
            val byEpg: MutableMap<String, Xtream.Channel> = HashMap()
            // This channel first: another one with the same guide (the same feed, in another category) would list this
            // very airing as another, under the other's number.
            if (channel.epg != null && !channel.epg!!.isEmpty()) byEpg[channel.epg!!.lowercase(Locale.ROOT)] = channel
            val hide = LiveHide.away(app, lineup, false)
            for (ch in lineup.all()) {
                if (ch.epg == null || ch.epg!!.isEmpty() || hide.contains(ch.id)) continue
                val id = ch.epg!!.lowercase(Locale.ROOT)
                if (!byEpg.containsKey(id)) byEpg[id] = ch
            }
            val chs: MutableList<Xtream.Channel> = ArrayList()
            val ps: MutableList<Xtream.Program> = ArrayList()
            val over = pastOf(app, folded, byEpg, now)
            var nowN = 0
            var nextN = 0
            for (f in found) {
                if (nextN >= MAX_AIRINGS) break
                if (f.start <= now && nowN >= MAX_NOW) continue
                val ch = if (f.epg == null) null else byEpg[f.epg!!.lowercase(Locale.ROOT)]
                if (ch == null || Xtream.fold(LiveArt.name(f.title)) != folded) continue
                if (ch.id == channel.id && f.start == show.start) continue        // this one
                if (f.end <= now) continue                                         // over already
                val p = Xtream.Program()
                p.title = f.title!!
                p.start = f.start
                p.end = f.end
                p.icon = f.icon ?: ""
                p.sub = f.sub
                p.about = f.about
                Xtream.mark(p)
                LiveTags.apply(app, p, f.tags, f.epg)
                if (f.start <= now) nowN++
                else nextN++
                chs.add(ch)
                ps.add(p)
            }
            page.post {
                nextChannels.addAll(chs)       // on now on other channels first: they come by their start
                nextShows.addAll(ps)
                for (o in over) {
                    pastChannels.add(o[0] as Xtream.Channel)
                    pastShows.add(o[1] as Xtream.Program)
                    pastRecs.add(o[2] as LiveRecordings.Rec?)
                }
                searched = true
                page.invalidate()
            }
        }, "airings").start()
    }

    /** This show's past airings still on the provider's catch-up, and its recordings: newest first, each {channel, show, recording or null}. */
    private fun pastOf(app: Context, folded: String, byEpg: Map<String, Xtream.Channel>, now: Long): MutableList<Array<Any?>> {
        val out: MutableList<Array<Any?>> = ArrayList()
        val seen: MutableSet<Long> = HashSet()
        for (r in LiveRecordings.all(app)) {
            if (LiveRecordings.DONE != r.state || r.ch == null || Xtream.fold(LiveArt.name(r.title)) != folded) continue
            val p = Xtream.Program()
            p.title = r.title
            p.about = r.about
            p.start = r.start
            p.end = r.end
            seen.add(r.start)
            out.add(arrayOf(r.ch, p, r))
        }
        for (f in XmltvStore.findAll(app, folded.jsplit(" "), now - 14 * 24 * 3600_000L, now, 200)) {
            val ch = if (f.epg == null) null else byEpg[f.epg!!.lowercase(Locale.ROOT)]
            if (ch == null || ch.archive <= 0 || f.end > now || f.start < now - ch.archive * 24 * 3600_000L) continue
            if (Xtream.fold(LiveArt.name(f.title)) != folded || !seen.add(f.start)) continue
            val p = Xtream.Program()
            p.title = f.title!!
            p.start = f.start
            p.end = f.end
            p.icon = f.icon ?: ""
            p.sub = f.sub
            p.about = f.about
            Xtream.mark(p)
            LiveTags.apply(app, p, f.tags, f.epg)
            out.add(arrayOf(ch, p, null))
        }
        Collections.sort(out) { a, b -> java.lang.Long.compare((b[1] as Xtream.Program).start, (a[1] as Xtream.Program).start) }
        return if (out.size > MAX_PAST) ArrayList(out.subList(0, MAX_PAST)) else out
    }

    /** The rows under the buttons: its other airings, from the ones on now; watch again. */
    private fun showsOf(r: Int): List<Xtream.Program> = if (r == NEXT_ROW) nextShows else pastShows
    private fun channelsOf(r: Int): List<Xtream.Channel> = if (r == NEXT_ROW) nextChannels else pastChannels
    private fun placeOf(r: Int): Int = if (r == NEXT_ROW) airAt else pastAt
    private fun rowHas(r: Int): Boolean = if (r == 0) labels.isNotEmpty() else showsOf(r).isNotEmpty()

    /** ◀ ▶ along the buttons or a row. */
    private fun move(by: Int) {
        when (row) {
            0 -> button = (button + by).coerceIn(0, Math.max(0, labels.size - 1))
            NEXT_ROW -> airAt = (airAt + by).coerceIn(0, nextShows.size - 1)
            else -> pastAt = (pastAt + by).coerceIn(0, pastShows.size - 1)
        }
    }

    private fun pick() {
        val r = row
        val at = placeOf(r)
        if (r == 0) {
            if (button >= actions.size) return
            dismiss()
            actions[button].run()
            return
        }
        val p = showsOf(r).getOrNull(at) ?: return
        dismiss()
        val rec = if (r == PAST_ROW) pastRecs[at] else null
        if (rec != null) recording.accept(rec) else airing.open(channelsOf(r)[at], p)
    }

    private fun say() {
        if (row == 0) {
            if (labels.isNotEmpty()) LiveSpeech.say(page, labels[button])
            return
        }
        val p = showsOf(row)[placeOf(row)]
        val ep = LiveEpisode.of(context, p, false, null)
        LiveSpeech.say(page, LiveSpeech.join(if (ep == null) p.title else LiveShowRules.episode(ep.season, ep.episode, ep.title), names.name(channelsOf(row)[placeOf(row)]), whenRange(p)))
    }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down && !e.isCanceled) dismiss()
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (!down) return true
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> move(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> move(1)
            KeyEvent.KEYCODE_DPAD_UP -> row = (row - 1 downTo 0).firstOrNull { rowHas(it) } ?: row
            KeyEvent.KEYCODE_DPAD_DOWN -> row = (row + 1..ROWS).firstOrNull { rowHas(it) } ?: row
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.repeatCount == 0) pick()
                return true
            }
            else -> return true
        }
        say()
        page.invalidate()
        return true
    }

    /** Shown, or shown again after a menu it opened: what's reminded or recorded may have changed. */
    override fun onStart() {
        super.onStart()
        marks = LiveSchedule.all(context).mapTo(HashSet()) { it.key() }
        page.invalidate()
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Page(c: Context) : View(c) {
        private val appear = Spring.enter()
        /** 0: the show, its rows' first looking up from under it; 1: the rows, the show a line at the top. */
        private val below = Spring.scroll()
        private val scroll = Spring.scroll()
        private val along = Array(ROWS) { Spring.scroll() }
        private val buttons = Spring.scroll()
        /** How open each round button is (its name shows on focus). */
        private val open = Array(labels.size) { Spring.select() }
        private val src = Rect()
        private val box = RectF()
        private val clip = Path()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shadeLeft = Paint()
        private val shadeBottom = Paint()
        private lateinit var line: Paint
        private lateinit var title: Paint
        private lateinit var small: Paint
        private lateinit var meta: Paint
        private lateinit var quiet: Paint
        private lateinit var episode: Paint
        private lateinit var pill: Paint
        private lateinit var label: Paint
        private lateinit var labelOn: Paint
        private lateinit var head: Paint
        private lateinit var name: Paint
        private lateinit var sub: Paint
        private lateinit var chip: Paint
        private lateinit var clock: Paint
        private lateinit var clockOver: Paint
        private lateinit var aboutPaint: TextPaint
        private var about: StaticLayout? = null
        private var aboutKey = ""
        private var k = 0f
        private var last = 0L
        /** The show's picture, sharp enough for the whole screen, and whose it is. */
        private var hero: Bitmap? = null
        private var heroOf = ""
        private var heroIn = 0f
        /** The page's dark ground, from the picture's own colour (0: the look's). */
        private var tint = 0
        private var shadedFor = 0
        private val asked = HashSet<Int>()

        init {
            appear.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            val white = LiveTheme.pg(0xFFF5F5F7.toInt())
            val soft = LiveTheme.pg(0xFFD0D0D4.toInt())
            line = Ui.text(Ui.semibold, 28 * k, white)
            title = Ui.text(Ui.displaySemibold, 92 * k, white)
            small = Ui.text(Ui.displaySemibold, 48 * k, white)
            meta = Ui.text(Ui.medium, 26 * k, white)
            quiet = Ui.text(Ui.medium, 26 * k, soft)
            episode = Ui.text(Ui.semibold, 30 * k, white)
            pill = Ui.text(Ui.semibold, 23 * k, 0xFFFFFFFF.toInt())
            label = Ui.text(Ui.semibold, 28 * k, white)
            labelOn = Ui.text(Ui.semibold, 28 * k, LiveTheme.ink)
            head = Ui.text(Ui.semibold, 32 * k, white)
            name = Ui.text(Ui.semibold, 28 * k, white)
            sub = Ui.text(Ui.medium, 24 * k, soft)
            chip = Ui.text(Ui.semibold, 24 * k, 0xFFF5F5F7.toInt())
            clock = Ui.text(Ui.semibold, 32 * k, white)
            clockOver = Ui.text(Ui.semibold, 32 * k, LiveTheme.fgOver())
            clockOver.setShadowLayer(10 * k, 0f, 2 * k, 0x99000000.toInt())
            aboutPaint = TextPaint(Ui.text(Ui.regular, 28 * k, soft))
            ring.style = Paint.Style.STROKE
            ring.strokeWidth = 6 * k
            ring.color = LiveTheme.edgeOn()
            about = null
            aboutKey = ""
            shadedFor = 0
        }

        /** The show's picture: TMDB's, wide and sharp; else the guide's, when it's big enough to fill the screen. */
        private fun findHero() {
            val info = info
            val url = if (info != null && info.backdrop.isNotEmpty()) info.backdrop else if (info == null && LiveTmdb.asking(show.title)) "" else show.icon
            if (url.isEmpty() || url == heroOf) return
            heroOf = url
            VodArt.still(context, url) { b ->
                if (b.width < 600 || b.width < b.height * 1.2f) return@still      // a small one or a poster: the channel's logo instead
                val t = if (LiveTheme.lightPage()) null else com.glasslauncher.tv.ui.BackdropTint.of(b)
                post {
                    if (url != heroOf) return@post
                    hero = b
                    heroIn = 0f
                    tint = t ?: 0
                    invalidate()
                }
            }
        }

        private fun ground(): Int = if (LiveTheme.cinema()) LiveTheme.bg else LiveTheme.pane

        /** The shades that carry the words over the picture, into the page's own colour. */
        private fun shades(w: Float, h: Float, bg: Int) {
            if (bg == shadedFor) return
            shadedFor = bg
            val rgb = bg and 0x00FFFFFF
            fun a(v: Float) = (Math.round(255 * v) shl 24) or rgb
            shadeLeft.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(a(0.96f), a(0.88f), a(0f)), if (LiveTheme.lightPage()) floatArrayOf(0f, 0.56f, 0.86f) else floatArrayOf(0f, 0.34f, 0.7f), Shader.TileMode.CLAMP)
            shadeBottom.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(a(0f), a(0f), a(0.94f), a(1f)), floatArrayOf(0f, 0.38f, 0.72f, 1f), Shader.TileMode.CLAMP)
        }

        /** `b` filling `to`, its middle kept, with round corners (0: none). */
        private fun picture(c: Canvas, b: Bitmap, to: RectF, radius: Float) {
            val s = Math.max(to.width() / b.width, to.height() / b.height)
            val cw = to.width() / s
            val ch = to.height() / s
            src.set(((b.width - cw) / 2).toInt(), ((b.height - ch) / 2).toInt(), ((b.width + cw) / 2).toInt(), ((b.height + ch) / 2).toInt())
            if (radius <= 0) {
                c.drawBitmap(b, src, to, image)
                return
            }
            c.save()
            clip.reset()
            clip.addRoundRect(to, radius, radius, Path.Direction.CW)
            c.clipPath(clip)
            c.drawBitmap(b, src, to, image)
            c.restore()
        }

        override fun onDraw(c: Canvas) {
            if (k == 0f) return
            val up = SystemClock.uptimeMillis()
            val now = System.currentTimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (up - last) / 1000f)
            last = up
            Spring.aimed = false
            val w = width.toFloat()
            val h = height.toFloat()
            findHero()
            below.target = if (row == 0) 0f else 1f
            var moving = appear.step(dt) or below.step(dt) or buttons.step(dt)
            val a = Ui.clamp(appear.value)
            val d = Ui.clamp(below.value)

            val picture = hero
            if (picture == null) LiveTheme.background(c, width, height, 1f)
            else {
                if (heroIn < 1f) { heroIn = if (Spring.still) 1f else Math.min(1f, heroIn + dt / 0.5f); moving = true }
                val bg = if (tint == 0) ground() else tint
                shades(w, h, bg)
                if (heroIn < 1f) LiveTheme.background(c, width, height, 1f)
                val over = Math.round(255 * heroIn)
                c.drawColor((bg and 0x00FFFFFF) or (over shl 24))
                box.set(0f, 0f, w, h)
                image.alpha = over
                picture(c, picture, box, 0f)
                image.alpha = 255
                shadeLeft.alpha = over
                shadeBottom.alpha = over
                c.drawRect(box, shadeLeft)
                c.drawRect(box, shadeBottom)
                if (d > 0f) c.drawColor((bg and 0x00FFFFFF) or (Math.round(over * 0.8f * d) shl 24))
            }

            val x = LiveTheme.edge() * k
            val right = LiveTheme.right() * k
            c.save()
            c.translate(0f, (1 - a) * 40 * k)
            val time = Ui.time(now)
            val clockX = right - clock.measureText(time)
            val clockY = 76 * k + Ui.halfCap(clock)
            // On the light look, over the picture itself (nothing lightens it there): white, until the page goes over it.
            val over = if (picture != null && LiveTheme.lightPage()) heroIn * (1 - d) else 0f
            if (over < 1f) { clock.alpha = Math.round(255 * (1 - over)); c.drawText(time, clockX, clockY, clock); clock.alpha = 255 }
            if (over > 0f) { clockOver.alpha = Math.round(255 * over); c.drawText(time, clockX, clockY, clockOver) }

            val end = heroHeight(now)      // (measured whether or not it shows: the first row stands under it)
            val heroTop = Math.max(56 * k, 660 * k - end)
            val heroA = Ui.clamp(1 - d * 2.2f)
            if (heroA > 0f) {
                val layer = if (heroA < 1f) c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * heroA)) else c.save()
                c.translate(0f, -70 * k * d)
                moving = drawHero(c, x, heroTop, right, now, dt, picture == null) or moving
                c.restoreToCount(layer)
            }
            val lineA = Ui.clamp((d - 0.45f) * 2f)
            if (lineA > 0f) {
                val layer = if (lineA < 1f) c.saveLayerAlpha(0f, 0f, w, 200 * k, Math.round(255 * lineA)) else c.save()
                drawLine(c, x, right - clock.measureText(time) - 40 * k, now)
                c.restoreToCount(layer)
            }

            // The rows: the first under the show, or all of them from under the line.
            val tops = FloatArray(ROWS)
            val sizes = FloatArray(ROWS)
            var y = 0f
            for (r in 0 until ROWS) {
                tops[r] = y
                sizes[r] = rowHeight(r)
                if (sizes[r] > 0) y += sizes[r] + 46 * k
            }
            scroll.target = if (row == 0) 0f else LiveShowRules.scroll(tops, sizes, row - 1, h - 20 * k - ROWS_TOP * k)
            moving = scroll.step(dt) or moving
            val rest = Math.max(694 * k, heroTop + end + 34 * k)
            val from = rest + (ROWS_TOP * k - rest) * d - scroll.value
            c.save()
            if (d > 0.5f) c.clipRect(0f, (ROWS_TOP - 26) * k, w, h)
            for (r in 0 until ROWS) {
                val ry = from + tops[r]
                if (sizes[r] <= 0 || ry > h || ry + sizes[r] < 0) continue
                moving = drawRow(c, r, x, ry, right, now, dt) or moving
            }
            c.restore()
            c.restore()
            if (moving || Spring.aimed) postInvalidateOnAnimation() else {
                last = 0
                // The minutes left and the clock go on.
                removeCallbacks(tick)
                postDelayed(tick, 60_000 - now % 60_000 + 50)
            }
        }

        private val tick = Runnable { invalidate() }

        override fun onDetachedFromWindow() {
            removeCallbacks(tick)
            super.onDetachedFromWindow()
        }

        // MARK: the show

        private fun logo(): Bitmap? {
            val info = info
            val b = if (info == null || info.logo.isEmpty()) null else LiveLogos.get(context, info.logo, Runnable { postInvalidate() })
            return if (b != null && b.width > 0 && b.height > 0) b else null
        }

        private fun logoScale(b: Bitmap): Float = Math.min(600 * k / b.width, Math.min(170f, 190f / Ui.grown()) * k / b.height)

        /** "S1 E6 · Halden"; "" without an episode. */
        private fun episodeOf(p: Xtream.Program, ask: Boolean): String {
            val ep = LiveEpisode.of(context, p, ask, Runnable { postInvalidate() }) ?: return ""
            return LiveShowRules.episode(ep.season, ep.episode, ep.title)
        }

        private fun facts(): String {
            val info = info
            val out = ArrayList<String>()
            if (info != null && info.imdb.isEmpty() && info.votes >= 5 && info.score > 0) out.add("★ " + String.format(Locale.ROOT, "%.1f", info.score))
            if (info != null && info.year.isNotEmpty()) out.add(info.year)
            if (info != null && info.genres.isNotEmpty()) out.add(info.genres)
            val mins = (show.end - show.start) / 60_000
            if (mins > 0) out.add(mins.toString() + Ui.min())
            return out.joinToString("  ·  ")
        }

        /** The story: the guide's, else TMDB's; three lines, fewer when the page has no room for them. */
        private fun story(lines: Int): StaticLayout? {
            val ep = LiveEpisode.of(context, show, false, null)
            val own = LiveNames.about(context, show.title, if (ep == null) show.about else LiveEpisode.aboutWithout(show.about, show.sub))!!
            val text = own.ifEmpty { info?.overview ?: "" }
            val key = "$lines\n$text"
            if (key != aboutKey) {
                aboutKey = key
                about = if (text.isEmpty()) null else StaticLayout.Builder.obtain(text, 0, text.length, aboutPaint, Math.round(900 * k))
                    .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(6 * k, 1f).build()
            }
            return about
        }

        private fun heroHeight(now: Long): Float {
            var out = heroParts(story(3), now)
            if (out > 604 * k) out = heroParts(story(2), now)
            if (out > 604 * k) out = heroParts(story(1), now)
            return out
        }

        private fun heroParts(story: StaticLayout?, now: Long): Float {
            val ts = Ui.grown()
            val b = logo()
            var y = 40 * k * ts + 22 * k
            y += (if (b != null) b.height * logoScale(b) else 100 * k * ts) + 22 * k
            y += 34 * k * ts + 20 * k
            if (episodeOf(show, true).isNotEmpty()) y += 36 * k * ts + 8 * k
            if (story != null) y += story.height + 20 * k
            return y + 30 * k * ts + 26 * k + BUTTON * k * ts
        }

        /** What the show is right now: on, soon, later or over; and in which colour. */
        private fun state(now: Long): Pair<String, Int> {
            if (show.start <= now && show.end > now) return (if (LiveTags.tag(show, LiveOptions.guideTags(context)) == LiveTags.LIVE_TAG) LiveTags.text(LiveTags.LIVE_TAG)!!
                else Ui.tr("AGORA", "ON NOW")) to LiveTheme.live()
            if (show.end <= now) return Ui.tr("Exibido", "Aired") to 0
            val m = LiveShowRules.minutesTo(show.start, now)
            return (if (m < 0) day(show.start) else Ui.tr("Em ", "In ") + (if (m >= 60) (m / 60).toString() + (if (Ui.ru) " ч " else "h ") else "") +
                (if (m < 60 || m % 60 > 0) (m % 60).toString() + Ui.min() else "").trim()).trim() to 0
        }

        /** A filled label at x, its middle at `mid`; without a colour, the page's own reversed. Returns where it ends. */
        private fun label(c: Canvas, words: String, color: Int, x: Float, mid: Float): Float {
            val ph = 40 * k * Ui.grown()
            val pw = pill.measureText(words) + 28 * k
            fill.color = if (color == 0) LiveTheme.pg(0xFFF5F5F7.toInt()) else color
            pill.color = if (color != 0) 0xFFFFFFFF.toInt() else if (LiveTheme.lightPage()) 0xFFFFFFFF.toInt() else 0xFF1C1C1E.toInt()
            c.drawRoundRect(x, mid - ph / 2, x + pw, mid + ph / 2, 9 * k, 9 * k, fill)
            c.drawText(words, x + 14 * k, mid + Ui.halfCap(pill), pill)
            return x + pw
        }

        private fun drawHero(c: Canvas, x: Float, top: Float, right: Float, now: Long, dt: Float, plain: Boolean): Boolean {
            val ts = Ui.grown()
            val focused = row == 0
            val onNow = show.start <= now && show.end > now
            // Without a picture, the channel's logo stands at the right.
            if (plain && (info != null || !LiveTmdb.asking(show.title))) {
                val r = RectF(right - 520 * k, 200 * k, right, 560 * k)
                fill.color = LiveTheme.pg(0x1FFFFFFF)
                val round = 40 * k * Math.min(1f, LiveTheme.rounding())
                c.drawRoundRect(r, round, round, fill)
                r.inset(90 * k, 70 * k)
                LiveBoxPicker.logo(context, c, channel, r, k, false, Runnable { postInvalidate() })
            }
            val room = (if (plain) right - 580 * k else right) - x
            // What it is now, the channel, and the guide's own tag.
            var mid = top + 20 * k * ts
            val (words, color) = state(now)
            var px = label(c, words, color, x, mid) + 18 * k
            val past = show.end <= now
            if (!past) LiveFacts.want(context, show, Runnable { postInvalidate() })
            px = textAndTag(c, (if (channel.num > 0) channel.num.toString() + "  " else "") + names.name(channel), names.tag(channel), LiveBadge.of(context, channel),
                px, mid + Ui.halfCap(line), line, Math.min(760 * k, room - (px - x)), focused)
            val tag = if (past) 0 else LiveTags.tag(show, LiveOptions.guideTags(context))
            if (tag != 0 && !(onNow && tag == LiveTags.LIVE_TAG)) {
                val h = 32 * k * ts
                px = LiveBadge.one(c, LiveTags.text(tag)!!, px + 12 * k, mid, h, line.color, k)
                if (tag == LiveTags.REPEAT_TAG && firstOn.isNotEmpty() && x + room - px > 260 * k)
                    Marquee.line(c, firstOn, px + 16 * k, mid + Ui.halfCap(quiet), x + room - px - 16 * k, quiet, k, focused, this)
            }
            var y = top + 40 * k * ts + 22 * k
            // Its own lettering, else its name.
            val b = logo()
            if (b != null) {
                val s = logoScale(b)
                box.set(x, y, x + b.width * s, y + b.height * s)
                logoInk(b)
                c.drawBitmap(b, null, box, image)
                image.colorFilter = null
                y += b.height * s
            } else {
                Marquee.line(c, if (show.title.isEmpty()) names.name(channel) else show.title, x, y + 50 * k * ts + Ui.halfCap(title), Math.min(room, 1500 * k), title, k, focused, this)
                y += 100 * k * ts
            }
            y += 22 * k
            mid = y + 17 * k * ts
            var mx = x
            val info = info
            if (info != null && info.imdb.isNotEmpty()) mx = drawImdb(c, info.imdb, mx, mid + Ui.halfCap(meta), meta.textSize, k) + 18 * k
            mx += Marquee.line(c, facts(), mx, mid + Ui.halfCap(meta), Math.min(room, 1000 * k), meta, k, focused, this)
            val age = LiveTmdb.age(context, show)
            if (age > 0) LiveBadge.one(c, "$age+", mx + 16 * k, mid, 32 * k * ts, meta.color, k)
            y += 34 * k * ts + 20 * k
            val ep = episodeOf(show, true)
            if (ep.isNotEmpty()) {
                Marquee.line(c, ep, x, y + 18 * k * ts + Ui.halfCap(episode), 900 * k, episode, k, focused, this)
                y += 36 * k * ts + 8 * k
            }
            about?.let {
                c.save()
                c.translate(x, y)
                it.draw(c)
                c.restore()
                y += it.height + 20 * k
            }
            // How far it is, or when.
            mid = y + 15 * k * ts
            val base = mid + Ui.halfCap(meta)
            if (onNow) {
                val start = Ui.time(show.start)
                c.drawText(start, x, base, meta)
                val bx = x + meta.measureText(start) + 20 * k
                val bw = 400 * k
                fill.color = LiveTheme.pg(0x47FFFFFF)
                c.drawRoundRect(bx, mid - 4 * k, bx + bw, mid + 4 * k, 4 * k, 4 * k, fill)
                fill.color = LiveTheme.pg(0xFFF5F5F7.toInt())
                val done = Ui.clamp((now - show.start) / (show.end - show.start).toFloat())
                c.drawRoundRect(bx, mid - 4 * k, bx + Math.max(8 * k, bw * done), mid + 4 * k, 4 * k, 4 * k, fill)
                val stop = Ui.time(show.end)
                c.drawText(stop, bx + bw + 20 * k, base, meta)
                c.drawText(LiveHome.left(show.end - now), bx + bw + 40 * k + meta.measureText(stop), base, quiet)
            } else c.drawText(whenRange(show), x, base, meta)
            y += 30 * k * ts + 26 * k
            return drawButtons(c, x, y, right, dt, focused)
        }

        /** A dark lettering on the dark page is drawn white (a light one on the light page, near-black). */
        private fun logoInk(b: Bitmap) {
            val dark = LiveLogos.isDark(b)
            val flip = if (LiveTheme.lightPage()) !dark else dark
            image.colorFilter = if (flip) android.graphics.PorterDuffColorFilter(LiveTheme.pg(0xFFF5F5F7.toInt()), android.graphics.PorterDuff.Mode.SRC_IN) else null
        }

        private fun buttonWidth(i: Int, bh: Float): Float {
            val whole = 34 * k + 30 * k + 14 * k + label.measureText(labels[i]) + 36 * k
            return if (LiveShowRules.round(icons[i])) bh + (whole - bh) * Ui.clamp(open[i].value) else whole
        }

        private fun drawButtons(c: Canvas, x: Float, y: Float, right: Float, dt: Float, focused: Boolean): Boolean {
            val bh = BUTTON * k * Ui.grown()
            val gap = 14 * k
            var moving = false
            var at = 0f
            var focusStart = 0f
            var focusEnd = 0f
            for (i in labels.indices) {
                open[i].target = if (focused && i == button) 1f else 0f
                moving = open[i].step(dt) or moving
                val bw = buttonWidth(i, bh)
                if (i == button) { focusStart = at; focusEnd = at + bw }
                at += bw + gap
            }
            buttons.target = if (at - gap <= right - x) 0f else Math.max(0f, Math.min(focusStart, focusEnd - (right - x)))
            var bx = x - buttons.value
            for (i in labels.indices) {
                val bw = buttonWidth(i, bh)
                val on = focused && i == button
                box.set(bx, y, bx + bw, y + bh)
                val r = LiveTheme.button(bh, 18 * k * LiveTheme.rounding())
                if (on) LiveFocus.plate(c, box, r, k)
                else {
                    fill.color = LiveTheme.pg(0x29FFFFFF)
                    c.drawRoundRect(box, r, r, fill)
                }
                val round = LiveShowRules.round(icons[i])
                val ink = if (on) LiveTheme.ink else label.color
                val shown = if (round) Ui.clamp(open[i].value) else 1f
                val ix = bx + bh / 2 + (49 * k - bh / 2) * shown
                Symbols.draw(context, c, icons[i], ix, y + bh / 2, 30 * k, if (icons[i] == "record") (if (on && LiveTheme.strong(LiveTheme.tileSolid()).not() || LiveTheme.lightPage() && !on) 0xFFC9252D.toInt() else 0xFFFF6961.toInt()) else ink)
                if (shown > 0.05f) {
                    val p = if (on) labelOn else label
                    c.save()
                    c.clipRect(box)
                    val was = p.alpha
                    p.alpha = Math.round(was * shown)
                    c.drawText(labels[i], bx + 78 * k, y + bh / 2 + Ui.halfCap(p), p)
                    p.alpha = was
                    c.restore()
                }
                bx += bw + gap
            }
            return moving
        }

        /** The show in a line at the top, while its rows are gone through. */
        private fun drawLine(c: Canvas, x: Float, right: Float, now: Long) {
            val ts = Ui.grown()
            val b = logo()
            var tx = x
            if (b != null) {
                val s = Math.min(320 * k / b.width, 104 * k / b.height)
                box.set(x, 106 * k - b.height * s / 2, x + b.width * s, 106 * k + b.height * s / 2)
                logoInk(b)
                c.drawBitmap(b, null, box, image)
                image.colorFilter = null
                tx = box.right + 36 * k
            } else {
                tx += Marquee.line(c, if (show.title.isEmpty()) names.name(channel) else show.title, x, 106 * k + Ui.halfCap(small), 760 * k, small, k, false, this) + 36 * k
            }
            val (words, color) = state(now)
            val first = 106 * k - 22 * k * ts
            val px = label(c, words, color, tx, first) + 16 * k
            val ep = episodeOf(show, false)
            if (ep.isNotEmpty()) Marquee.line(c, ep, px, first + Ui.halfCap(line), right - px, line, k, false, this)
            val on = show.start <= now && show.end > now
            Marquee.line(c, (if (channel.num > 0) channel.num.toString() + " " else "") + names.name(channel) + "  ·  " + (if (on) LiveHome.left(show.end - now) else whenRange(show)),
                tx, 106 * k + 26 * k * ts + Ui.halfCap(quiet), right - tx, quiet, k, false, this)
        }

        // MARK: the rows

        /** A row's height: its heading and cards, what OK does under Coming up; a line when there's none to come; 0: not there. */
        private fun rowHeight(r: Int): Float {
            val ts = Ui.grown()
            val shows = showsOf(r + 1)
            if (shows.isEmpty()) return if (r + 1 == NEXT_ROW) 100 * k * ts else 0f
            return 40 * k * ts + 20 * k + CARD_H * k + 14 * k + 70 * k * ts + (if (r + 1 == NEXT_ROW) 52 * k * ts else 0f)
        }

        /** An airing's picture: its episode's still, else the guide's, else the show's. */
        private fun artOf(p: Xtream.Program): String {
            val info = info
            if (info != null && info.tv && info.id > 0) {
                val ep = LiveEpisode.of(context, p, false, null)
                if (ep != null && ep.season >= 0 && ep.episode > 0) {
                    val facts = VodSeason.known(info.id, ep.season)
                    if (facts == null) {
                        if (asked.add(ep.season)) VodSeason.ask(context, info.id, ep.season) { postInvalidate() }
                    } else facts[ep.episode]?.still?.let { if (it.isNotEmpty()) return it }
                }
            }
            return if (p.icon.isNotEmpty()) p.icon else info?.backdrop ?: ""
        }

        private fun drawRow(c: Canvas, r: Int, x: Float, y: Float, right: Float, now: Long, dt: Float): Boolean {
            val ts = Ui.grown()
            val shows = showsOf(r + 1)
            val chs = channelsOf(r + 1)
            val also = r + 1 == NEXT_ROW && (show.start > now || shows.firstOrNull()?.let { it.start <= now } == true)
            c.drawText(if (also) Ui.tr("Passando também em", "Also on") else if (r + 1 == NEXT_ROW) Ui.tr("Em breve", "Coming up")
                else Ui.tr("Assistir de novo", "Watch again"), x, y + 20 * k * ts + Ui.halfCap(head), head)
            val top = y + 40 * k * ts + 20 * k
            if (shows.isEmpty()) {
                c.drawText(if (searched) Ui.tr("Não passa de novo nos próximos dias", "Not on again in the next few days") else Ui.tr("Procurando…", "Looking…"),
                    x, top + 14 * k * ts + Ui.halfCap(quiet), quiet)
                return false
            }
            val step = (CARD_W + 28) * k
            val at = placeOf(r + 1)
            along[r].target = Math.max(0f, (at + 1) * step - 28 * k - (right - x))
            val moving = along[r].step(dt)
            for (i in shows.indices) {
                val cx = x + i * step - along[r].value
                if (cx > width || cx + CARD_W * k < 0) continue
                drawCard(c, r + 1, i, shows[i], chs[i], cx, top, now, row == r + 1 && i == at)
            }
            if (r + 1 == NEXT_ROW && row == NEXT_ROW) {
                val p = shows[at]
                Marquee.line(c, whenRange(p) + "  ·  " + (if (p.start <= now) Ui.tr("Aperte OK para assistir", "Press OK to watch")
                    else Ui.tr("Aperte OK para lembrar ou gravar", "Press OK to be reminded or to record it")),
                    x, top + CARD_H * k + 14 * k + 100 * k * ts + Ui.halfCap(meta), right - x, meta, k, true, this)
            }
            return moving
        }

        private fun drawCard(c: Canvas, r: Int, i: Int, p: Xtream.Program, ch: Xtream.Channel, x: Float, y: Float, now: Long, on: Boolean) {
            val ts = Ui.grown()
            val round = 22 * k * Math.min(1f, LiveTheme.rounding())
            box.set(x, y, x + CARD_W * k, y + CARD_H * k)
            val url = artOf(p)
            val b = if (url.isEmpty()) null else LiveLogos.get(context, url, Runnable { postInvalidate() })
            if (b != null) picture(c, b, box, round)
            else {
                fill.color = LiveTheme.cell(LiveTheme.cellLater)
                c.drawRoundRect(box, round, round, fill)
                box.inset(110 * k, 62 * k)
                LiveBoxPicker.logo(context, c, ch, box, k, false, Runnable { postInvalidate() })
                box.inset(-110 * k, -62 * k)
            }
            if (on) {
                ring.color = LiveTheme.edgeOn()
                box.inset(-5 * k, -5 * k)
                c.drawRoundRect(box, round + 5 * k, round + 5 * k, ring)
                box.inset(5 * k, 5 * k)
            }
            // When, on the picture; what's set for it, at its other corner.
            val rec = if (r == PAST_ROW) pastRecs[i] else null
            val whenIs = if (r == NEXT_ROW && p.start <= now) LiveHome.left(p.end - now)
                else if (r == NEXT_ROW) (if (isToday(p.start)) Ui.time(p.start) else day(p.start) + ", " + Ui.time(p.start))
                else (if (rec != null) Ui.tr("Gravado", "Recorded") + ", " else "") + day(p.start)
            val icon = if (r == NEXT_ROW) (if (marks.contains(LiveSchedule.RECORD + ":" + ch.id + ":" + p.start)) "record" else if (marks.contains(LiveSchedule.REMIND + ":" + ch.id + ":" + p.start)) "bell" else "")
                else if (r == PAST_ROW) (if (rec != null) "check" else "start_over") else ""
            fill.color = ON_PICTURE
            val th = 42 * k * ts
            val tw = Math.min(chip.measureText(whenIs), (CARD_W - 28 - 28 - (if (icon.isEmpty()) 0 else 56)) * k)
            c.drawRoundRect(x + 14 * k, y + 14 * k, x + 42 * k + tw, y + 14 * k + th, 10 * k, 10 * k, fill)
            Marquee.line(c, whenIs, x + 28 * k, y + 14 * k + th / 2 + Ui.halfCap(chip), tw + 1, chip, k, on, this)
            if (icon.isNotEmpty()) {
                val cx = x + (CARD_W - 36) * k
                c.drawCircle(cx, y + 36 * k, 22 * k, fill)
                Symbols.draw(context, c, icon, cx, y + 36 * k, 24 * k, if (icon == "record") 0xFFFF6961.toInt() else 0xFFF5F5F7.toInt())
            }
            val ty = y + CARD_H * k + 14 * k
            val words = episodeOf(p, false).ifEmpty { p.title.ifEmpty { names.name(ch) } }
            Marquee.line(c, words, x, ty + 17 * k * ts + Ui.halfCap(name), CARD_W * k, name, k, on, this)
            textAndTag(c, (if (ch.num > 0) ch.num.toString() + " " else "") + names.name(ch), names.tag(ch), LiveBadge.of(context, ch),
                x, ty + 54 * k * ts + Ui.halfCap(sub), sub, CARD_W * k, on)
        }

        /**
         * `text` at `x`, then its country tag, then the channel's resolution badge ("" none); all within `room` (the text
         * cut short, never the tag or the badge). Returns where they end.
         */
        private fun textAndTag(c: Canvas, text: String, tag: String, badge: String?, x: Float, base: Float, p: Paint, room: Float, on: Boolean = true): Float {
            LiveCountry.label(p, tagPaint)
            val tagW = LiveCountry.tagWidth(tag, p, tagPaint, k) + LiveBadge.width(badge, p, k)
            var end = x + Marquee.line(c, text, x, base, Math.max(1f, room - tagW), p, k, on, this)
            if (!tag.isEmpty()) end = LiveCountry.drawTag(c, tag, end + 12 * k, base, p, tagPaint, k)
            return if (badge!!.isEmpty()) end else LiveBadge.drawInline(c, badge, end + 12 * k, base, p, k)
        }
    }

    companion object {
        private const val MAX_AIRINGS = 12
        private const val MAX_NOW = 8
        private const val MAX_PAST = 12

        private const val NEXT_ROW = 1
        private const val PAST_ROW = 2
        private const val ROWS = 2

        // The page's layout, in 1920 × 1080 space.
        private const val ROWS_TOP = 222f
        private const val CARD_W = 392f
        private const val CARD_H = 220f
        private const val BUTTON = 76f
        /** Behind words on a card's picture, which can be any colour. */
        private const val ON_PICTURE = 0xD9081013.toInt()

        /** Today, Tomorrow, else the weekday. */
        private fun day(at: Long): String {
            return LiveCatchup.comingDay(at, System.currentTimeMillis())
        }

        private fun isToday(at: Long): Boolean {
            val f = SimpleDateFormat("yyyyMMdd", Locale.ROOT)
            return f.format(Date(at)) == f.format(Date())
        }

        /** "Today, 9:00 PM – 10:00 PM". */
        private fun whenRange(p: Xtream.Program): String = day(p.start) + ", " + Ui.time(p.start) + " – " + Ui.time(p.end)

        private val IMDB_BOX = Paint(Paint.ANTI_ALIAS_FLAG)
        private val IMDB_WORD = Paint(Paint.ANTI_ALIAS_FLAG)
        private val IMDB_SCORE = Paint(Paint.ANTI_ALIAS_FLAG)

        /**
         * IMDb's badge as Glassio draws it (a yellow "IMDb" box, the rating after it in white), its text on [baseline] at the
         * size of the line it sits in. Returns where it ends.
         */
        @JvmStatic
        fun drawImdb(c: Canvas, score: String, x: Float, baseline: Float, size: Float, k: Float, ink: Int = LiveTheme.pg(0xFFFFFFFF.toInt())): Float {
            IMDB_WORD.typeface = Ui.semibold; IMDB_WORD.isFakeBoldText = true
            IMDB_WORD.textSize = size * 0.68f
            IMDB_WORD.color = 0xFF000000.toInt()
            IMDB_BOX.color = 0xFFF5C518.toInt()
            IMDB_SCORE.typeface = Ui.semibold
            IMDB_SCORE.textSize = size
            IMDB_SCORE.color = ink
            val padX = 6 * k
            val w = IMDB_WORD.measureText("IMDb") + padX * 2
            val cap = size * 0.72f
            val h = cap + 8 * k
            val top = baseline - cap - (h - cap) / 2
            c.drawRoundRect(x, top, x + w, top + h, 5 * k, 5 * k, IMDB_BOX)
            c.drawText("IMDb", x + padX, top + h / 2 + Ui.halfCap(IMDB_WORD), IMDB_WORD)
            val sx = x + w + 8 * k
            c.drawText(score, sx, baseline, IMDB_SCORE)
            return sx + IMDB_SCORE.measureText(score)
        }
    }
}
