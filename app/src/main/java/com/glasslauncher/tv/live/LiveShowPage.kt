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
import android.text.Layout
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
 * A show's own page (Apple TV's, Sky's): its picture across the screen, the name, year, genres, age rating and TMDB
 * score, the synopsis and cast, its buttons (watch, record, remind, every episode: what the guide offers for it),
 * then when it's on again on any channel. OK on another airing opens that one's choices; Back closes.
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
    /** Glassio 3's page: the airings split: on now on other channels, and still to come. */
    private val nowChannels: MutableList<Xtream.Channel> = ArrayList()
    private val nextChannels: MutableList<Xtream.Channel> = ArrayList()
    private val nowShows: MutableList<Xtream.Program> = ArrayList()
    private val nextShows: MutableList<Xtream.Program> = ArrayList()
    /** Which row has the focus (0 buttons, 1 On now, 2 Coming up, 3 Watch again) and where in each. */
    private var nowAt = 0
    private var airAt = 0
    private var pastAt = 0
    private val page: Page
    private val airChannels: MutableList<Xtream.Channel> = ArrayList()
    private val airShows: MutableList<Xtream.Program> = ArrayList()
    private var info: LiveTmdb.Info? = null
    /** A repeat: when it was first on. */
    private var firstOn = ""
    private var searched = false
    /** 0: the buttons; 1 on: the airings (1 is the first). */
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
    private fun findAirings(c: Context, lineup: Xtream.Lineup?) {
        val folded = Xtream.fold(LiveArt.name(show.title))
        val app = c.applicationContext
        if (folded.isEmpty() || lineup == null || !LiveOptions.fullGuide(app)) {
            searched = true
            return
        }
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
                LiveTags.apply(app, p, f.tags)
                if (f.start <= now) nowN++
                else nextN++
                chs.add(ch)
                ps.add(p)
            }
            page.post {
                airChannels.addAll(chs)
                airShows.addAll(ps)
                val at = System.currentTimeMillis()
                for (i in ps.indices) {
                    val on = ps[i].start <= at
                    (if (on) nowChannels else nextChannels).add(chs[i])
                    (if (on) nowShows else nextShows).add(ps[i])
                }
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
            LiveTags.apply(app, p, f.tags)
            out.add(arrayOf(ch, p, null))
        }
        Collections.sort(out) { a, b -> java.lang.Long.compare((b[1] as Xtream.Program).start, (a[1] as Xtream.Program).start) }
        return if (out.size > MAX_PAST) ArrayList(out.subList(0, MAX_PAST)) else out
    }

    private fun rowHas(r: Int): Boolean {
        return if (r == 0) !labels.isEmpty() else if (r == 1) !nowShows.isEmpty() else if (r == 2) !nextShows.isEmpty() else !pastShows.isEmpty()
    }

    /** Glassio 3's keys: ◀ ▶ along a row, ▲ ▼ between the rows that have something. */
    private fun glassio3Key(code: Int, e: KeyEvent) {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (row == 0) button = Math.max(0, button - 1)
                else if (row == 1) nowAt = Math.max(0, nowAt - 1)
                else if (row == 2) airAt = Math.max(0, airAt - 1)
                else pastAt = Math.max(0, pastAt - 1)
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (row == 0) button = Math.min(labels.size - 1, button + 1)
                else if (row == 1) nowAt = Math.min(nowShows.size - 1, nowAt + 1)
                else if (row == 2) airAt = Math.min(nextShows.size - 1, airAt + 1)
                else pastAt = Math.min(pastShows.size - 1, pastAt + 1)
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                for (r in row - 1 downTo 0) {
                    if (rowHas(r)) {
                        row = r
                        break
                    }
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                for (r in row + 1..3) {
                    if (rowHas(r)) {
                        row = r
                        break
                    }
                }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.repeatCount != 0) return
                if (row == 0) {
                    if (button < actions.size) {
                        dismiss()
                        actions[button].run()
                    }
                } else if (row == 1 && nowAt < nowShows.size) {
                    dismiss()
                    airing.open(nowChannels[nowAt], nowShows[nowAt])
                } else if (row == 2 && airAt < nextShows.size) {
                    dismiss()
                    airing.open(nextChannels[airAt], nextShows[airAt])
                } else if (row == 3 && pastAt < pastShows.size) {
                    dismiss()
                    if (pastRecs[pastAt] != null) recording.accept(pastRecs[pastAt]!!)
                    else airing.open(pastChannels[pastAt], pastShows[pastAt])
                }
                return
            }
            else -> return
        }
        if (row == 0 && !labels.isEmpty()) LiveSpeech.say(page, labels[button])
        else if (row == 1 && nowAt < nowShows.size) LiveSpeech.say(page, names.name(nowChannels[nowAt]) + ", " + nowShows[nowAt].title)
        else if (row == 2 && airAt < nextShows.size) LiveSpeech.say(page, nextShows[airAt].title + ", " + `when`(nextShows[airAt]))
        else if (row == 3 && pastAt < pastShows.size) LiveSpeech.say(page, pastShows[pastAt].title + ", " + day(pastShows[pastAt].start))
        page.invalidate()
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
        if (LiveTheme.cinema()) {
            glassio3Key(code, e)
            return true
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (row == 0) button = Math.max(0, button - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (row == 0) button = Math.min(labels.size - 1, button + 1)
            KeyEvent.KEYCODE_DPAD_UP -> row = Math.max(if (labels.isEmpty()) 1 else 0, row - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> row = Math.min(airShows.size, row + 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.repeatCount == 0) pick()
                return true
            }
            else -> return true
        }
        if (row == 0 && !labels.isEmpty()) LiveSpeech.say(page, labels[button])
        else if (row > 0) LiveSpeech.say(page, airingLine(row - 1))
        page.invalidate()
        return true
    }

    private fun pick() {
        if (row == 0) {
            if (button >= actions.size) return
            dismiss()
            actions[button].run()
        } else if (row - 1 < airShows.size) {
            dismiss()
            airing.open(airChannels[row - 1], airShows[row - 1])
        }
    }

    private fun airingLine(i: Int): String {
        val p = airShows[i]
        return `when`(p) + "  ·  " + names.name(airChannels[i])
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Page(c: Context) : View(c) {
        private val fit = TextPaint()
        private val appear = Spring.enter()
        private val at = Spring.select()
        private val src = Rect()
        private val box = RectF()
        private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var fill: Paint? = null
        private lateinit var image: Paint
        private lateinit var shadeLeft: Paint
        private lateinit var shadeBottom: Paint
        private lateinit var kicker: Paint
        private lateinit var title: Paint
        private lateinit var meta: Paint
        private lateinit var pill: Paint
        private lateinit var star: Paint
        private lateinit var body: Paint
        private lateinit var label: Paint
        private lateinit var labelOn: Paint
        private lateinit var head: Paint
        private lateinit var airTime: Paint
        private lateinit var airName: Paint
        private lateinit var episode: Paint
        private lateinit var aboutPaint: TextPaint
        private var about: StaticLayout? = null
        private var aboutText: String? = null
        private var k = 0f
        private var last: Long = 0

        init {
            appear.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            image = Paint(Paint.FILTER_BITMAP_FLAG)
            shadeLeft = Paint()
            // Over the picture's own edges (it fills the right 72% and the top 78%), so none of them shows.
            val left = w * 0.28f
            val pane = LiveTheme.pane      // the style's dark (Glassio's black, Apple TV's deep blue...)
            shadeLeft.shader = LinearGradient(left, 0f, left + w * 0.5f, 0f, intArrayOf(pane, (pane and 0x00FFFFFF) or 0xB3000000.toInt(), pane and 0x00FFFFFF),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            shadeBottom = Paint()
            shadeBottom.shader = LinearGradient(0f, h * 0.4f, 0f, h * 0.78f, pane and 0x00FFFFFF, pane, Shader.TileMode.CLAMP)
            kicker = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
            title = Ui.text(Ui.displaySemibold, 76 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            meta = Ui.text(Ui.medium, 28 * k, LiveTheme.pg(0xCCFFFFFF.toInt()))
            episode = Ui.text(Ui.medium, 30 * k, LiveTheme.pg(0xF2FFFFFF.toInt()))
            pill = Ui.text(Ui.semibold, 22 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            star = Ui.text(Ui.semibold, 28 * k, 0xFFF5C518.toInt())
            aboutPaint = TextPaint(Ui.text(Ui.regular, 28 * k, LiveTheme.pg(0xD9FFFFFF.toInt())))
            body = Ui.text(Ui.regular, 24 * k, LiveTheme.pg(0x99FFFFFF.toInt()))
            label = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            labelOn = Ui.text(Ui.semibold, 26 * k, LiveTheme.ink)
            head = Ui.text(Ui.semibold, 30 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            airTime = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            airName = Ui.text(Ui.regular, 26 * k, LiveTheme.pg(0x99FFFFFF.toInt()))
            about = null
            g3Shade = null
            g3RingPaint = null
        }

        // Glassio 3's page, in the 1920 space.
        private lateinit var g3Where: Paint
        private var g3Shade: Paint? = null
        private lateinit var g3Bottom: Paint
        private lateinit var g3Kicker: Paint
        private lateinit var g3Title: Paint
        private lateinit var g3Meta: Paint
        private lateinit var g3Button: Paint
        private lateinit var g3ButtonOn: Paint
        private lateinit var g3Head: Paint
        private lateinit var g3When: Paint
        private lateinit var g3Ep: Paint
        private lateinit var g3Ch: Paint
        private lateinit var g3EpOn: Paint
        private lateinit var g3WhenOn: Paint
        private lateinit var g3ChOn: Paint
        private lateinit var g3About: TextPaint
        private var g3AboutLayout: StaticLayout? = null
        private var g3AboutText: String? = null
        private val g3Buttons = Spring.select()
        private val g3Now = Spring.select()
        private val g3Air = Spring.select()
        private val g3Past = Spring.select()
        private val g3Page = Spring.select()
        private val g3Clip = Path()

        /** The picture's shades, into the page's colour [bg] (the design's, or the picture's tint). */
        private fun g3Shades(w: Float, bg: Int) {
            val ix = w - G3_IMG_W * k
            val shade = Paint()
            shade.shader = LinearGradient(ix, 0f, w, 0f, intArrayOf(bg, (bg and 0x00FFFFFF) or 0x8C000000.toInt(), bg and 0x00FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            g3Shade = shade
            g3Bottom = Paint()
            g3Bottom.shader = LinearGradient(0f, 450 * k, 0f, G3_IMG_H * k, bg and 0x00FFFFFF, bg, Shader.TileMode.CLAMP)
            g3ShadedFor = bg
        }

        /** The page's colour from its picture, as Glassio's title pages have it (0: none), fading in. */
        private var g3TintOf: Bitmap? = null
        private var g3Tint = 0
        private var g3ShadedFor = 0
        private var g3TintIn = 0f

        private fun g3Paints(w: Float) {
            g3Shades(w, LiveTheme.bg)
            g3Kicker = Ui.text(Ui.semibold, 18 * k, LiveTheme.liveText())
            g3Kicker.letterSpacing = 0.08f
            g3Where = Ui.text(Ui.semibold, 20 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            g3Title = Ui.text(Ui.displaySemibold, 66 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            g3Meta = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(0xFFD0D0D4.toInt()))
            g3About = TextPaint(Ui.text(Ui.regular, 22.5f * k, LiveTheme.pg(0xFFD0D0D4.toInt())))
            g3Button = Ui.text(Ui.medium, 24 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            g3ButtonOn = Ui.text(Ui.semibold, 24 * k, LiveTheme.ink)
            g3Head = Ui.text(Ui.semibold, 27 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            g3When = Ui.text(Ui.semibold, 18 * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            g3Ep = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            g3Ch = Ui.text(Ui.regular, 18 * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            g3WhenOn = Ui.text(Ui.semibold, 18 * k, LiveTheme.inkSoft())
            g3EpOn = Ui.text(Ui.medium, 21 * k, LiveTheme.ink)
            g3ChOn = Ui.text(Ui.regular, 18 * k, LiveTheme.inkSoft())
        }

        /** "S2 · E7  The Signal Box", or the show's name without an episode. */
        private fun episodeLine(p: Xtream.Program): String {
            val ep = LiveEpisode.of(context, p, false, Runnable { postInvalidate() }) ?: return if (p.title.isEmpty()) channel.name!! else p.title
            val n = (if (ep.season > 0) "S" + ep.season + " · " else "") + (if (ep.episode > 0) "E" + ep.episode else "")
            return if (ep.title.isEmpty()) n else n + "  " + ep.title
        }

        /** The picture filling `to` with round corners; none: the panel's colour. */
        private fun g3Picture(c: Canvas, b: Bitmap?, to: RectF, radius0: Float) {
            val fill = fill!!
            val radius = radius0 * LiveTheme.rounding()
            fill.shader = null
            fill.color = LiveTheme.cellLater
            c.drawRoundRect(to, radius, radius, fill)
            if (b == null) return
            val s = Math.max(to.width() / b.width, to.height() / b.height)
            val cw = to.width() / s
            val chh = to.height() / s
            src.set(((b.width - cw) / 2).toInt(), ((b.height - chh) / 2).toInt(), ((b.width + cw) / 2).toInt(), ((b.height + chh) / 2).toInt())
            c.save()
            g3Clip.reset()
            g3Clip.addRoundRect(to, radius, radius, Path.Direction.CW)
            c.clipPath(g3Clip)
            c.drawBitmap(b, src, to, image)
            c.restore()
        }

        /** The mockup's page: the picture at the top right, the words and buttons over it, Coming up, then Watch again. */
        private fun drawGlassio3(c: Canvas) {
            val fill = fill!!
            val up = SystemClock.uptimeMillis()
            val now = System.currentTimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (up - last) / 1000f)
            last = up
            val w = width.toFloat()
            val h = height.toFloat()
            if (g3Shade == null) g3Paints(w)
            var moving = appear.step(dt) or g3Page.step(dt)
            val a = Ui.clamp(appear.value)
            val info = info
            val url = if (!show.icon.isEmpty()) show.icon else if (info != null) info.backdrop else ""
            val hero = if (url.isEmpty()) null else LiveLogos.get(context, url, Runnable { postInvalidate() })
            // The page takes its picture's colour (dark), as Glassio's title pages do; fading in over 0.6 s.
            if (hero != null && hero !== g3TintOf) {
                g3TintOf = hero
                val t = com.glasslauncher.tv.ui.BackdropTint.of(hero)
                g3Tint = t ?: 0
                g3TintIn = 0f
            }
            if (g3Tint != 0 && g3TintIn < 1) { g3TintIn = Math.min(1f, g3TintIn + dt / 0.6f); moving = true }
            val te = 1 - (1 - g3TintIn) * (1 - g3TintIn)
            val pageBg = if (g3Tint == 0) LiveTheme.bg else blend(LiveTheme.bg, g3Tint, te)
            if (pageBg != g3ShadedFor) g3Shades(w, pageBg)
            // No picture of its own: Glassio's page ground, as the guide it opens over.
            if (hero == null) LiveTheme.background(c, width, height, 1f) else c.drawColor(pageBg)
            c.save()
            c.translate(0f, -g3Page.value)      // more rows than fit: the page moves up to the one in focus
            if (hero != null) {
                box.set(w - G3_IMG_W * k, 0f, w, G3_IMG_H * k)
                val s = Math.max(box.width() / hero.width, box.height() / hero.height)
                val cw = box.width() / s
                val chh = box.height() / s
                src.set(((hero.width - cw) / 2).toInt(), ((hero.height - chh) / 2).toInt(), ((hero.width + cw) / 2).toInt(), ((hero.height + chh) / 2).toInt())
                image.alpha = Math.round(255 * a)
                c.drawBitmap(hero, src, box, image)
                image.alpha = 255
                c.drawRect(box, g3Shade!!)
                c.drawRect(box, g3Bottom)
            }
            val x = G3_LEFT * k
            val tw = 960 * k
            val onNow = show.start <= now && show.end > now
            val past = show.end <= now
            val whenText = if (onNow) Ui.tr("AGORA", "ON NOW")
                else if (past) Ui.tr("Exibido", "Aired").uppercase(Ui.locale()) + "  ·  " + day(show.start).uppercase(Ui.locale()) + "  ·  " + Ui.time(show.start)
                else if (isToday(show.start)) Ui.tr("ÀS ", "ON AT ") + Ui.time(show.start)
                else day(show.start).uppercase(Ui.locale()) + "  ·  " + Ui.time(show.start)
            val where = (if (channel.num > 0) channel.num.toString() + " " else "") + names.name(channel)
            val tag = names.tag(channel)
            val badge = LiveBadge.of(context, channel)
            LiveCountry.label(g3Ch, tagPaint)      // its lettering grey, not the line's red
            val shownTag = if (past) 0 else LiveTags.tag(show, LiveOptions.guideTags(context))
            var kx: Float
            if (onNow) {
                // On now: a grey pill, the red LIVE one when it's a live broadcast; the channel after it in white.
                val px = drawPillG3(c, if (shownTag == LiveTags.LIVE_TAG) LiveTags.text(shownTag)!! else whenText, if (shownTag == LiveTags.LIVE_TAG) LiveTheme.accent else LiveTheme.pg(0x59FFFFFF), x, 72 * k, k) + 12 * k
                val line = ellipsize(where, g3Where, tw - (px - x) - LiveCountry.tagWidth(tag, g3Ch, tagPaint, k) - LiveBadge.width(badge, g3Ch, k))
                c.drawText(line, px, 72 * k, g3Where)
                kx = px + g3Where.measureText(line)
            } else {
                val kickerLine = ellipsize(whenText + "  ·  " + where.uppercase(Ui.locale()), g3Kicker,
                    tw - LiveCountry.tagWidth(tag, g3Ch, tagPaint, k) - LiveBadge.width(badge, g3Ch, k))
                c.drawText(kickerLine, x, 72 * k, g3Kicker)
                kx = x + g3Kicker.measureText(kickerLine)
            }
            if (!tag.isEmpty()) kx = LiveCountry.drawTag(c, tag, kx + 12 * k, 72 * k, g3Ch, tagPaint, k)
            LiveBadge.drawInline(c, badge, kx + 12 * k, 72 * k, g3Ch, k)
            if (shownTag != 0 && !(onNow && shownTag == LiveTags.LIVE_TAG)) {       // NEW, REPEAT, PREMIERE…
                val after = drawPillG3(c, LiveTags.text(shownTag)!!, if (shownTag == LiveTags.REPEAT_TAG) LiveTheme.pg(0x59FFFFFF) else if (shownTag >= LiveTags.PREMIERE_TAG) 0xFF9A6A00.toInt() else LiveTheme.accent,
                    kx + 12 * k + LiveBadge.width(badge, g3Ch, k) + (if (badge!!.isEmpty()) 0f else 12 * k), 72 * k, k)
                if (shownTag == LiveTags.REPEAT_TAG && !firstOn.isEmpty()) c.drawText(ellipsize(firstOn, g3Meta, 620 * k), after + 14 * k, 72 * k, g3Meta)
            }
            val name = if (show.title.isEmpty()) channel.name else show.title
            // The lines below the top one spaced by the text size (Live TV's, or Glassio's it follows), so none overlap.
            val ts = Math.max(1f, Ui.textScale / 100f)
            val titleBase = 72 * k + 75 * k * ts
            // Its title's logo, as Glassio's pages have it (the name until it has come, or when there's none).
            val logo = if (info == null || info.logo.isEmpty()) null else LiveLogos.get(context, info.logo, Runnable { postInvalidate() })
            if (logo != null && logo.width > 0 && logo.height > 0) {
                val maxW = 560 * k
                val maxH = 78 * k
                val sc = Math.min(maxW / logo.width, maxH / logo.height)
                val lw = logo.width * sc
                val lh = logo.height * sc
                val bottom = titleBase + 21 * k
                box.set(x, bottom - lh, x + lw, bottom)
                image.alpha = Math.round(255 * a)
                c.drawBitmap(logo, null, box, image)
            } else c.drawText(ellipsize(name!!, g3Title, 1500 * k), x, titleBase, g3Title)
            // Year, genres, the episode, how long, the age, the score.
            val ep = LiveEpisode.of(context, show, true, Runnable { postInvalidate() })
            val m = StringBuilder()
            if (info != null && !info.year.isEmpty()) m.append(info.year)
            if (info != null && !info.genres.isEmpty()) m.append(if (m.length > 0) "  ·  " else "").append(info.genres)
            if (ep != null && (ep.season > 0 || ep.episode > 0)) {
                m.append(if (m.length > 0) "  ·  " else "").append(if (ep.season > 0) "S" + ep.season + " · " else "").append(if (ep.episode > 0) "E" + ep.episode else "")
            }
            val mins = (show.end - show.start) / 60_000
            if (mins > 0) m.append(if (m.length > 0) "  ·  " else "").append(mins).append(" min")
            val age = LiveTmdb.age(context, show)
            if (age > 0) m.append("  ·  ").append(age).append("+")
            val imdb = info != null && !info.imdb.isEmpty()
            if (!imdb && info != null && info.votes >= 5 && info.score > 0) m.append("  ·  ★ ").append(String.format(Locale.ROOT, "%.1f", info.score))
            var y = titleBase + 50 * k * ts
            // IMDb's rating first, as Glassio's pages have it (its yellow badge, the figure after).
            val mx = if (imdb) drawImdb(c, info!!.imdb, x, y, g3Meta.textSize, k) + 16 * k else x
            if (m.length > 0) c.drawText(ellipsize(m.toString(), g3Meta, tw - (mx - x)), mx, y, g3Meta)
            y += 21 * k
            val own = LiveNames.about(context, show.title, if (ep == null) show.about else LiveEpisode.aboutWithout(show.about, show.sub))!!
            val text = if (!own.isEmpty()) own else if (info != null) info.overview else ""
            if (text != g3AboutText) {
                g3AboutText = text
                g3AboutLayout = if (text.isEmpty()) null else StaticLayout.Builder.obtain(text, 0, text.length, g3About, Math.round(tw))
                    .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(6 * k, 1f).build()
            }
            val aboutLayout = g3AboutLayout
            if (aboutLayout != null) {
                c.save()
                c.translate(x, y)
                aboutLayout.draw(c)
                c.restore()
                y += aboutLayout.height
            }
            // The buttons, the one in focus white; along the row when they don't fit.
            val by = y + 20 * k
            val bh = 68 * k * ts
            val gap = 15 * k
            var focusEnd = 0f
            var bx = 0f
            for (i in labels.indices) {
                val bw = g3Button.measureText(labels[i]) + 66 * k
                if (i == button) focusEnd = bx + bw
                bx += bw + gap
            }
            g3Buttons.target = Math.max(0f, focusEnd - (w - x - 72 * k))
            moving = moving or g3Buttons.step(dt)
            bx = x - g3Buttons.value
            for (i in labels.indices) {
                val l = labels[i]
                val bw = g3Button.measureText(l) + 66 * k
                val on = row == 0 && i == button
                box.set(bx, by, bx + bw, by + bh)
                fill.shader = null
                fill.color = if (on) LiveTheme.tile else LiveTheme.pg(0x2EFFFFFF)
                val br = LiveTheme.button(bh, 18 * k * LiveTheme.rounding())
                c.drawRoundRect(box, br, br, fill)
                c.drawText(l, bx + 33 * k, by + bh / 2 + Ui.halfCap(g3Button), if (on) g3ButtonOn else g3Button)
                bx += bw + gap
            }
            var sy = Math.max(450 * k, by + bh + 34 * k)
            var focusBottom = 0f
            // On now: the same show on other channels at this moment.
            if (!nowShows.isEmpty()) {
                c.drawText(Ui.tr("Passando agora", "On now"), x, sy + 22 * k, g3Head)
                g3Now.target = Math.max(0f, (nowAt + 1) * (438 * k) - (w - x - 72 * k))
                moving = moving or g3Now.step(dt)
                g3Cards(c, nowShows, nowChannels, if (row == 1) nowAt else -1, x - g3Now.value, sy + 45 * k, true)
                if (row == 1) focusBottom = sy + 163 * k
                sy += 198 * k
            }
            // Coming up.
            c.drawText(Ui.tr("Em breve", "Coming up"), x, sy + 22 * k, g3Head)
            if (nextShows.isEmpty()) {
                c.drawText(if (searched) Ui.tr("Não passa de novo nos próximos dias", "Not on again in the next few days")
                    else Ui.tr("Procurando…", "Looking…"), x, sy + 75 * k, g3Ch)
                sy += 112 * k
            } else {
                g3Air.target = Math.max(0f, (airAt + 1) * (438 * k) - (w - x - 72 * k))
                moving = moving or g3Air.step(dt)
                g3Cards(c, nextShows, nextChannels, if (row == 2) airAt else -1, x - g3Air.value, sy + 45 * k, false)
                if (row == 2) focusBottom = sy + 163 * k
                sy += 198 * k
            }
            // Watch again: what can still be seen, from the catch-up or a recording.
            if (!pastShows.isEmpty()) {
                c.drawText(Ui.tr("Assistir de novo", "Watch again"), x, sy + 22 * k, g3Head)
                val py = sy + 45 * k
                val pw = 384 * k
                val ph = 216 * k
                val pstep = pw + 24 * k
                if (row == 3) focusBottom = py + ph + 80 * k
                g3Past.target = Math.max(0f, (pastAt + 1) * pstep - (w - x - 72 * k))
                moving = moving or g3Past.step(dt)
                for (i in pastShows.indices) {
                    val px = x + i * pstep - g3Past.value
                    if (px > w || px + pw < 0) continue
                    val p = pastShows[i]
                    val on = row == 3 && i == pastAt
                    val art = if (!p.icon.isEmpty()) p.icon else if (info != null) info.backdrop else ""
                    box.set(px, py, px + pw, py + ph)
                    g3Picture(c, if (art.isEmpty()) null else LiveLogos.get(context, art, Runnable { postInvalidate() }), box, 18 * k)
                    if (on) {
                        val ring = g3Ring()
                        box.inset(2.25f * k, 2.25f * k)
                        c.drawRoundRect(box, 16 * k, 16 * k, ring)
                    }
                    c.drawText(ellipsize(episodeLine(p), g3Ep, pw), px, py + ph + 36 * k, g3Ep)
                    val how = if (pastRecs[i] != null) Ui.tr("Gravado", "Recorded") else Ui.tr("Reprise", "Catch-up")
                    c.drawText(ellipsize(day(p.start) + "  " + Ui.time(p.start) + "  ·  " + how, g3Ch, pw), px, py + ph + 63 * k, g3Ch)
                }
            }
            c.restore()
            g3Page.target = if (row == 0) 0f else Math.max(0f, focusBottom - h + 36 * k)
            if (moving || Math.abs(g3Page.target - g3Page.value) > 0.5f) postInvalidateOnAnimation() else last = 0
        }

        /** A row of airings' cards from x at y; `focus` the white one (-1: none). Airing now: their times, else their day and time. */
        private fun g3Cards(c: Canvas, shows: List<Xtream.Program>, chs: List<Xtream.Channel>, focus: Int, x: Float, y: Float, running: Boolean) {
            val fill = fill!!
            val cw3 = 420 * k
            val ch3 = 118 * k
            val step = cw3 + 18 * k
            val w = width.toFloat()
            for (i in shows.indices) {
                val cx = x + i * step
                if (cx > w || cx + cw3 < 0) continue
                val on = i == focus
                box.set(cx, y, cx + cw3, y + ch3)
                fill.shader = null
                fill.color = if (on) LiveTheme.tile else LiveTheme.cellLater
                c.drawRoundRect(box, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), fill)
                val p = shows[i]
                val ac = chs[i]
                val tx = cx + 21 * k
                val room = cw3 - 42 * k
                val top = if (running) Ui.time(p.start) + " – " + Ui.time(p.end) else whenLine(p)
                c.drawText(ellipsize(top, if (on) g3WhenOn else g3When, room), tx, y + 36 * k, if (on) g3WhenOn else g3When)
                c.drawText(ellipsize(episodeLine(p), if (on) g3EpOn else g3Ep, room), tx, y + 68 * k, if (on) g3EpOn else g3Ep)
                textAndTag(c, (if (ac.num > 0) ac.num.toString() + " " else "") + names.name(ac), names.tag(ac), LiveBadge.of(context, ac), tx, y + 97 * k, if (on) g3ChOn else g3Ch, room)
            }
        }

        private var g3RingPaint: Paint? = null

        private fun g3Ring(): Paint {
            if (g3RingPaint == null) {
                val ring = Paint(Paint.ANTI_ALIAS_FLAG)
                ring.style = Paint.Style.STROKE
                ring.color = LiveTheme.tile
                ring.strokeWidth = 4.5f * k
                g3RingPaint = ring
            }
            return g3RingPaint!!
        }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            if (LiveTheme.cinema()) {
                drawGlassio3(c)
                return
            }
            val up = SystemClock.uptimeMillis()
            val now = System.currentTimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (up - last) / 1000f)
            last = up
            at.target = row.toFloat()
            val moving = appear.step(dt) or at.step(dt)
            val a = Ui.clamp(appear.value)
            val w = width.toFloat()
            val h = height.toFloat()
            c.drawColor(LiveTheme.pane)
            val info = info

            // The picture: the guide's, else TMDB's, filling the right of the screen.
            val url = if (!show.icon.isEmpty()) show.icon else if (info != null) info.backdrop else ""
            val b = if (url.isEmpty()) null else LiveLogos.get(context, url, Runnable { postInvalidate() })
            if (b != null) {
                val iw = w * 0.72f
                val ih = h * 0.78f
                val s = Math.max(iw / b.width, ih / b.height)
                val cw = iw / s
                val chh = ih / s
                src.set(((b.width - cw) / 2).toInt(), ((b.height - chh) / 2).toInt(),
                    ((b.width + cw) / 2).toInt(), ((b.height + chh) / 2).toInt())
                box.set(w - iw, 0f, w, ih)
                image.alpha = Math.round(255 * a)
                c.drawBitmap(b, src, box, image)
                c.drawRect(box, shadeLeft)
                c.drawRect(box, shadeBottom)
            }

            c.save()
            c.translate(0f, (1 - a) * 40 * k)
            val x = PAGE_LEFT * k
            var y = 150 * k
            val onNow = show.start <= now && show.end > now
            val past = show.end <= now
            val whenText = (if (onNow) Ui.tr("Agora", "Now") else day(show.start)) + "  ·  " + Ui.time(show.start) + " – " + Ui.time(show.end)
            // The channel and its country tag, then when: the name cut short first, never the tag or the time.
            val rest = "  ·  $whenText"
            val lineEnd = textAndTag(c, (if (channel.num > 0) channel.num.toString() + "  " else "") + names.name(channel), names.tag(channel), LiveBadge.of(context, channel), x, y, kicker,
                PAGE_TEXT_W * k - kicker.measureText(rest))
            c.drawText(ellipsize(rest, kicker, x + PAGE_TEXT_W * k - lineEnd), lineEnd, y, kicker)
            y += 92 * k
            val name = if (show.title.isEmpty()) channel.name else show.title
            c.drawText(ellipsize(name!!, title, 1500 * k), x, y, title)

            // Pills and facts: LIVE / LATER / CATCH-UP, year, genres, rating, TMDB score.
            y += 62 * k
            var px = x
            px = drawPill(c, if (onNow) Ui.tr("AGORA", "ON NOW") else if (past) Ui.tr("REPRISE", "CATCH-UP") else Ui.tr("DEPOIS", "LATER"), px, y,
                if (onNow) LiveTheme.accent else if (past) 0xFF2F6FED.toInt() else LiveTheme.pg(0x40FFFFFF)) + 14 * k
            val age = LiveTmdb.age(context, show)
            if (age > 0) px = drawPill(c, "$age+", px, y, LiveTheme.chip()) + 14 * k
            val tag = if (past && show.live) 0 else LiveTags.tag(show, LiveOptions.guideTags(context))
            if (tag != 0) px = drawPill(c, LiveTags.text(tag)!!, px, y, if (tag == LiveTags.LIVE_TAG) LiveTheme.accent else if (tag >= LiveTags.PREMIERE_TAG) 0xFF9A6A00.toInt() else LiveTheme.chip()) + 14 * k
            val facts = StringBuilder()
            if (tag == LiveTags.REPEAT_TAG && !firstOn.isEmpty()) facts.append(firstOn)
            if (info != null && !info.year.isEmpty()) facts.append(if (facts.length > 0) "  ·  " else "").append(info.year)
            if (info != null && !info.genres.isEmpty()) facts.append(if (facts.length > 0) "  ·  " else "").append(info.genres)
            if (facts.length > 0) {
                val f = facts.toString()
                c.drawText(ellipsize(f, meta, 760 * k), px + 4 * k, y + 15 * k + Ui.halfCap(meta), meta)
                px += Math.min(760 * k, meta.measureText(f)) + 28 * k
            }
            if (info != null && !info.imdb.isEmpty()) {
                drawImdb(c, info.imdb, px, y + 15 * k + Ui.halfCap(star), star.textSize, k)
            } else if (info != null && info.votes >= 5 && info.score > 0) {
                val s = "★ " + String.format(Locale.ROOT, "%.1f", info.score)
                c.drawText(s, px, y + 15 * k + Ui.halfCap(star), star)
                px += star.measureText(s) + 10 * k
                c.drawText("TMDB", px, y + 15 * k + Ui.halfCap(body), body)
            }

            // The episode (its season and number on a chip, then its title), the synopsis (the guide's, else TMDB's) up
            // to five lines, the cast under it.
            y += 70 * k
            val ep = LiveEpisode.of(context, show, true, Runnable { postInvalidate() })
            if (ep != null) {
                LiveEpisode.draw(c, ep, x, y + episode.textSize * 0.8f, episode, PAGE_TEXT_W * k, k)
                y += episode.textSize * 1.9f
            }
            val own = LiveNames.about(context, show.title, if (ep == null) show.about else LiveEpisode.aboutWithout(show.about, show.sub))!!
            val text = if (!own.isEmpty()) own else if (info != null) info.overview else ""
            if (text != aboutText) {
                aboutText = text
                about = if (text.isEmpty()) null else StaticLayout.Builder.obtain(text, 0, text.length, aboutPaint, Math.round(PAGE_TEXT_W * k))
                    .setMaxLines(5).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(6 * k, 1f)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
            }
            val about = about
            if (about != null) {
                c.save()
                c.translate(x, y)
                about.draw(c)
                c.restore()
                y += about.height + 20 * k
            } else if (info == null && !searched) {
                y += 20 * k
            }
            if (info != null && !info.cast.isEmpty()) {
                y += 28 * k
                c.drawText(ellipsize(Ui.tr("Elenco: ", "Starring: ") + info.cast, body, PAGE_TEXT_W * k), x, y, body)
            }

            // The buttons.
            val by = Math.max(y + 56 * k, 640 * k)
            val bh = 76 * k
            var bx = x
            for (i in labels.indices) {
                val on = row == 0 && i == button
                val l = labels[i]
                val tw = label.measureText(l)
                val bw = tw + 108 * k
                box.set(bx, by, bx + bw, by + bh)
                fill.color = if (on) LiveTheme.tile else LiveTheme.surface or 0x0A000000
                c.drawRoundRect(box, bh / 2 * Math.min(1f, LiveTheme.round), bh / 2 * Math.min(1f, LiveTheme.round), fill)
                Symbols.draw(context, c, icons[i], bx + 46 * k, by + bh / 2, 30 * k, if (on) LiveTheme.ink else LiveTheme.pg(0xFFF5F5F7.toInt()))
                c.drawText(l, bx + 76 * k, by + bh / 2 + Ui.halfCap(label), if (on) labelOn else label)
                bx += bw + 18 * k
                if (bx > 1800 * k) break
            }

            // When it's on again.
            var ay = by + bh + 76 * k
            c.drawText(Ui.tr("Outras vezes na grade", "More airings"), x, ay, head)
            ay += 22 * k
            if (airShows.isEmpty()) {
                c.drawText(if (searched) Ui.tr("Não passa de novo nos próximos dias", "Not on again in the next few days")
                    else Ui.tr("Procurando…", "Looking…"), x, ay + 40 * k, body)
            }
            val rh = 58 * k
            val fits = Math.max(1, ((h - 30 * k - ay) / rh).toInt())
            val first = Math.max(0, row - fits)     // scrolled to the focus
            var i = first
            while (i < airShows.size && i < first + fits) {
                val ry = ay + (i - first) * rh
                val on = if (row == i + 1) 1f else 0f
                if (on > 0.01f) {
                    box.set(x - 20 * k, ry, x + PAGE_TEXT_W * k, ry + rh - 6 * k)
                    fill.color = Ui.alpha(LiveTheme.surface or 0x0A000000, on)
                    c.drawRoundRect(box, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
                }
                val p = airShows[i]
                val ty = ry + (rh - 6 * k) / 2 + Ui.halfCap(airTime)
                c.drawText(`when`(p), x, ty, airTime)
                val ch = airChannels[i]
                textAndTag(c, (if (ch.num > 0) ch.num.toString() + "  " else "") + names.name(ch), names.tag(ch), LiveBadge.of(context, ch), x + 360 * k, ty, airName, 560 * k)
                i++
            }
            c.restore()
            if (moving) postInvalidateOnAnimation() else last = 0
        }

        /** A small tag at x (its top at y); returns its right edge. */
        private fun drawPill(c: Canvas, text: String, x: Float, y: Float, color: Int): Float {
            val fill = fill!!
            val tw = pill.measureText(text)
            val pw = tw + 26 * k
            val ph = 34 * k
            fill.color = color
            c.drawRoundRect(x, y, x + pw, y + ph, 8 * k, 8 * k, fill)
            c.drawText(text, x + 13 * k, y + ph / 2 + Ui.halfCap(pill), pill)
            return x + pw
        }

        /**
         * `text` at `x`, then its country tag, then the channel's resolution badge ("" none); all within `room` (the text
         * cut short, never the tag or the badge). Returns where they end.
         */
        private fun textAndTag(c: Canvas, text: String, tag: String, badge: String?, x: Float, base: Float, p: Paint, room: Float): Float {
            LiveCountry.label(p, tagPaint)
            val tagW = LiveCountry.tagWidth(tag, p, tagPaint, k) + LiveBadge.width(badge, p, k)
            val t = ellipsize(text, p, Math.max(1f, room - tagW))
            c.drawText(t, x, base, p)
            var end = x + p.measureText(t)
            if (!tag.isEmpty()) end = LiveCountry.drawTag(c, tag, end + 12 * k, base, p, tagPaint, k)
            return if (badge!!.isEmpty()) end else LiveBadge.drawInline(c, badge, end + 12 * k, base, p, k)
        }

        private fun ellipsize(s: String, p: Paint, width: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s, fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
        }
    }

    companion object {
        private const val MAX_AIRINGS = 6
        private const val MAX_NOW = 8
        private const val MAX_PAST = 12

        // The page's layout, in 1920 × 1080 space.
        private const val PAGE_LEFT = 120f
        private const val PAGE_TEXT_W = 980f
        private const val G3_LEFT = 72f
        private const val G3_IMG_W = 1350f
        private const val G3_IMG_H = 690f

        /** An airing's day and time ("Tomorrow  12:10 AM"), or "On now" (OK watches it). */
        private fun `when`(p: Xtream.Program): String {
            val now = System.currentTimeMillis()
            return if (p.start <= now && p.end > now) Ui.tr("Passando agora", "On now") else day(p.start) + "  " + Ui.time(p.start)
        }

        /** Today, Tomorrow, else the weekday. */
        private fun day(at: Long): String {
            val now = System.currentTimeMillis()
            val f = SimpleDateFormat("yyyyMMdd", Locale.ROOT)
            val d = f.format(Date(at))
            if (d == f.format(Date(now))) return Ui.tr("Hoje", "Today")
            if (d == f.format(Date(now + 24 * 3600_000L))) return Ui.tr("Amanhã", "Tomorrow")
            return SimpleDateFormat("EEE d MMM", Ui.locale()).format(Date(at))
        }

        private fun isToday(at: Long): Boolean {
            val f = SimpleDateFormat("yyyyMMdd", Locale.ROOT)
            return f.format(Date(at)) == f.format(Date())
        }

        /** "Today  ·  20:45". */
        private fun whenLine(p: Xtream.Program): String {
            return day(p.start) + "  ·  " + Ui.time(p.start)
        }

        private fun blend(from: Int, to: Int, t: Float): Int {
            val r = Math.round(((from shr 16) and 0xFF) + (((to shr 16) and 0xFF) - ((from shr 16) and 0xFF)) * t)
            val g = Math.round(((from shr 8) and 0xFF) + (((to shr 8) and 0xFF) - ((from shr 8) and 0xFF)) * t)
            val b = Math.round((from and 0xFF) + ((to and 0xFF) - (from and 0xFF)) * t)
            return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
        }

        private val IMDB_BOX = Paint(Paint.ANTI_ALIAS_FLAG)
        private val IMDB_WORD = Paint(Paint.ANTI_ALIAS_FLAG)
        private val IMDB_SCORE = Paint(Paint.ANTI_ALIAS_FLAG)

        /**
         * IMDb's badge as Glassio draws it (a yellow "IMDb" box, the rating after it in white), its text on [baseline] at the
         * size of the line it sits in. Returns where it ends.
         */
        @JvmStatic
        fun drawImdb(c: Canvas, score: String, x: Float, baseline: Float, size: Float, k: Float): Float {
            IMDB_WORD.typeface = Ui.semibold; IMDB_WORD.isFakeBoldText = true
            IMDB_WORD.textSize = size * 0.68f
            IMDB_WORD.color = 0xFF000000.toInt()
            IMDB_BOX.color = 0xFFF5C518.toInt()
            IMDB_SCORE.typeface = Ui.semibold
            IMDB_SCORE.textSize = size
            IMDB_SCORE.color = LiveTheme.pg(0xFFFFFFFF.toInt())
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

        private val LIVE_FILL = Paint(Paint.ANTI_ALIAS_FLAG)
        private val LIVE_WORD = Paint(Paint.ANTI_ALIAS_FLAG)

        /** Glassio's LIVE pill (red, white lettering), its text on [baseline]. Returns where it ends. */
        @JvmStatic
        fun drawPillG3(c: Canvas, w: String, color: Int, x: Float, baseline: Float, k: Float): Float {
            LIVE_FILL.color = color
            LIVE_WORD.typeface = Ui.semibold
            LIVE_WORD.isFakeBoldText = true
            LIVE_WORD.textSize = 15 * k
            LIVE_WORD.letterSpacing = 0.06f
            LIVE_WORD.color = LiveTheme.pg(0xFFFFFFFF.toInt())
            val padX = 9 * k
            val h = 26 * k
            val cap = 15 * k * 0.72f
            val wd = LIVE_WORD.measureText(w) + padX * 2
            val top = baseline - cap - (h - cap) / 2
            c.drawRoundRect(x, top, x + wd, top + h, 6 * k, 6 * k, LIVE_FILL)
            c.drawText(w, x + padX, top + h / 2 + Ui.halfCap(LIVE_WORD), LIVE_WORD)
            return x + wd
        }
    }
}
