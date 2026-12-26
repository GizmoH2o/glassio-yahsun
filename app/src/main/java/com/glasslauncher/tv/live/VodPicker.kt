package com.glasslauncher.tv.live

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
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
import com.glasslauncher.tv.data.VodSync
import java.text.DateFormat
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * A series' episodes as the provider has them, on one screen: its seasons down the left, the season's episodes beside
 * them, each with its picture, how long it is, what happens and how far it was watched. Moving along the seasons changes
 * the episodes at once; ▶ or OK goes to them, OK plays one, Back leaves.
 */
internal class VodPicker private constructor(
    private val a: Activity, private val play: VodPlay, private val episodes: List<VodEpisode>, private val seasons: List<Int>, season: Int,
    /** One of them is on behind this (else it's only where to begin). */
    private val playing: Boolean,
    private val cancelled: () -> Unit, private val picked: (VodEpisode) -> Unit,
) : LiveDialog(a) {
    private val page = Page(a)
    private var at = seasons.indexOf(season).coerceAtLeast(0)
    private var list: List<VodEpisode> = emptyList()
    private var focus = 0
    /** The seasons have the focus, rather than the episodes. */
    private var onSeasons = false
    private var places: Map<String, VodPlaces.Place> = VodPlaces.every(a, play)
    /** Season × 10000 + number, from the accounts. */
    private var watched: Set<Int> = emptySet()
    private val askFacts = Runnable { VodSeason.ask(a, play.tmdb, seasons[at]) { page.post { page.changed() } } }

    init {
        fill()
        page.settle()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(page)
        window?.run {
            setBackgroundDrawable(ColorDrawable(0))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        page.isFocusable = true
        page.requestFocus()
        setOnCancelListener { cancelled() }
        askFacts.run()
        if (play.imdb.isNotEmpty()) VodSync.watched(a, play.imdb) { watched = it; page.changed() }
        VodArt.load(a, play) { _, logo, dark -> if (logo != null) page.post { page.logo(logo, dark) } }
        LiveSpeech.say(page, play.name + ". " + name(seasons[at]) + ". " + spoken())
    }

    /** The season's episodes, on the one that's on, else the first that isn't over. */
    private fun fill() {
        list = episodes.filter { it.season == seasons[at] }.sortedBy { it.number }
        val on = list.indexOfFirst { it.season == play.season && it.number == play.episode }
        focus = if (on >= 0) on else list.indexOfFirst { !done(it) }.coerceAtLeast(0)
    }

    private fun place(e: VodEpisode): VodPlaces.Place? = places[play.with(e).key()]
    private fun done(e: VodEpisode): Boolean {
        val p = place(e) ?: return e.season * 10000 + e.number in watched
        return over(p) || p.percent <= 1 && e.season * 10000 + e.number in watched
    }
    private fun isOn(e: VodEpisode): Boolean = playing && e.season == play.season && e.number == play.episode

    private fun spoken(): String {
        val e = list.getOrNull(focus) ?: return ""
        return LiveSpeech.join(e.number.toString() + ". " + title(e), if (isOn(e)) Ui.tr("A reproduzir", "Playing") else if (done(e)) Ui.tr("Visto", "Watched") else null)
    }

    private fun fact(e: VodEpisode): VodSeason.Fact? = VodSeason.known(play.tmdb, e.season)?.get(e.number)
    private fun title(e: VodEpisode): String = VodPlay.title(e.title).ifEmpty { fact(e)?.name.orEmpty() }.ifEmpty { Ui.tr("Episódio ", "Episode ") + e.number }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) cancel()
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (e.action != KeyEvent.ACTION_DOWN || !isShowing) return true
        when (code) {
            // Held down it goes faster: some series have hundreds.
            KeyEvent.KEYCODE_DPAD_UP -> move(if (!onSeasons && e.repeatCount > 15) -3 else -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(if (!onSeasons && e.repeatCount > 15) 3 else 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (e.repeatCount == 0) side(true)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (e.repeatCount == 0) side(false)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (e.repeatCount == 0) {
                val on = list.getOrNull(focus)
                if (onSeasons) side(false)
                else if (on != null) {
                    dismiss()
                    picked(on)
                }
            }
        }
        return true
    }

    private fun side(seasonsNow: Boolean) {
        if (seasonsNow == onSeasons || seasonsNow && seasons.size < 2) return
        onSeasons = seasonsNow
        LiveSpeech.say(page, if (onSeasons) name(seasons[at]) else spoken())
        page.moved()
    }

    private fun move(by: Int) {
        if (onSeasons) {
            val to = (at + by).coerceIn(seasons.indices)
            if (to == at) return
            at = to
            fill()
            page.settle()
            page.removeCallbacks(askFacts)
            page.postDelayed(askFacts, 200)      // not for each one passed on the way
            LiveSpeech.say(page, name(seasons[at]))
        } else {
            val to = (focus + by).coerceIn(0, maxOf(0, list.size - 1))
            if (to == focus) return
            focus = to
            LiveSpeech.say(page, spoken())
        }
        page.moved()
    }

    // MARK: - The page (1920 × 1080, k = width / 1920)

    private inner class Page(c: Context) : View(c) {
        private var k = 0f
        private var last = 0L
        private val appear = Spring.enter().also { it.target = 1f }
        /** Where the episodes' plate and list are, in rows; the seasons' the same; which side has the focus, 1 the seasons. */
        private val plate = Spring.select()
        private val scroll = Spring.scroll()
        private val rail = Spring.select(at.toFloat())
        private val railScroll = Spring.scroll()
        private val seasonsOn = Spring.select()
        /** The season's episodes coming in, as it changes. */
        private val swap = Spring.enter(1f)

        private var logo: Bitmap? = null
        private var logoDark = false
        private val white = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
        private val r = RectF()
        private val clip = Path()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val edge = Paint().also { it.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        private lateinit var name: TextPaint
        private lateinit var season: Paint
        private lateinit var seasonOn: Paint
        private lateinit var count: Paint
        private lateinit var title: Paint
        private lateinit var meta: Paint
        private lateinit var number: Paint
        private lateinit var story: TextPaint
        private val stories = HashMap<String, StaticLayout>()
        private val came = HashMap<String, Long>()

        fun changed() {
            stories.clear()
            invalidate()
        }

        fun logo(b: Bitmap, dark: Boolean) {
            logo = b
            logoDark = dark
            invalidate()
        }

        /** Another season: its list as it is, not running there from the last one's. */
        fun settle() {
            plate.snap(focus.toFloat())
            scroll.snap(topOf(focus))
            swap.snap(0f)
            swap.target = 1f
            stories.clear()
            moved()
        }

        fun moved() {
            plate.target = focus.toFloat()
            scroll.target = topOf(focus)
            rail.target = at.toFloat()
            railScroll.target = (at - 4f).coerceIn(0f, maxOf(0f, seasons.size - RAIL_ROWS))
            seasonsOn.target = if (onSeasons) 1f else 0f
            invalidate()
        }

        /** The one in focus is kept second from the top, where the list allows it: what's before it and after it both show. */
        private fun topOf(i: Int): Float = (i - 1f).coerceIn(0f, maxOf(0f, list.size - (BOTTOM - TOP) / ROW))

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            name = TextPaint(Ui.text(Ui.displaySemibold, 52 * k, -1))
            season = Ui.text(Ui.medium, 30 * k, -1)
            seasonOn = Ui.text(Ui.semibold, 30 * k, -1)
            count = Ui.numbers(Ui.medium, 24 * k, -1)
            count.textAlign = Paint.Align.RIGHT
            title = Ui.text(Ui.semibold, 32 * k, -1)
            meta = Ui.text(Ui.medium, 24 * k, -1)
            number = Ui.numbers(Ui.semibold, 56 * k, -1)
            number.textAlign = Paint.Align.CENTER
            story = TextPaint(Ui.text(Ui.regular, 24 * k, -1))
            edge.shader = LinearGradient(0f, 0f, 0f, 1080 * k,
                intArrayOf(0, 0, -1, -1, 0), floatArrayOf(0f, 36f / 1080, TOP / 1080, BOTTOM / 1080, 1f), Shader.TileMode.CLAMP)
            changed()
        }

        override fun onDraw(c: Canvas) {
            if (k == 0f) return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L || now - last > 100) 1 / 60f else (now - last) / 1000f
            last = now
            var moving = appear.step(dt)
            for (s in arrayOf(plate, scroll, rail, railScroll, seasonsOn, swap)) moving = s.step(dt) || moving
            Marquee.moving = false
            LiveTheme.overVideo {
                val a = Ui.clamp(appear.value)
                c.drawColor(Ui.alpha(SCRIM, a))
                val whole = if (a < 1f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (a * 255).toInt()) else c.save()
                c.translate(0f, (1 - a) * 24 * k)
                drawHead(c)
                drawSeasons(c)
                moving = drawEpisodes(c, now) || moving
                c.restoreToCount(whole)
            }
            if (moving || Marquee.moving) postInvalidateOnAnimation()
        }

        private fun drawHead(c: Canvas) {
            val b = logo
            val x = LiveTheme.edge() * k
            if (b == null) {
                Marquee.line(c, play.name, x, 170 * k, RAIL * k, name, k, true)
                return
            }
            val s = minOf(LOGO_W * k / b.width, LOGO_H * k / b.height)
            fill.shader = null
            fill.color = -1
            fill.colorFilter = if (logoDark) white else null
            r.set(x, (HEAD - b.height * s / k) * k, x + b.width * s, HEAD * k)
            c.drawBitmap(b, null, r, fill)
            fill.colorFilter = null
        }

        private fun drawSeasons(c: Canvas) {
            val x = LiveTheme.edge() * k
            val h = SEASON * k
            val round = LiveTheme.button(h, LiveTheme.panelRound(14 * k))
            val on = Ui.clamp(seasonsOn.value)
            c.save()
            c.clipRect(0f, (RAIL_TOP - 8) * k, x + (RAIL + 20) * k, height.toFloat())
            val top = RAIL_TOP * k - railScroll.value * h
            // The season shown keeps a quiet plate while the focus is on its episodes.
            if (seasons.size > 1) {
                r.set(x, top + rail.value * h, x + RAIL * k, top + (rail.value + 1) * h)
                fill.color = blend(REST, LiveTheme.tile, on)
                c.drawRoundRect(r, round, round, fill)
            }
            val pad = if (seasons.size > 1) 28 * k else 0f
            for (i in seasons.indices) {
                val y = top + i * h
                if (y > height || y + h < 0) continue
                val near = Ui.clamp(1 - Math.abs(rail.value - i))
                val p = if (i == at) seasonOn else season
                val rest = if (i == at) -1 else QUIET
                p.color = if (near > 0.5f && seasons.size > 1) LiveTheme.onTile(rest, on) else rest
                val base = y + h / 2 + Ui.halfCap(p)
                c.drawText(name(seasons[i]), x + pad, base, p)
                val all = episodes.filter { it.season == seasons[i] }
                val seen = all.count { done(it) }
                val ink = if (near > 0.5f && seasons.size > 1) LiveTheme.onTile(QUIET, on) else QUIET
                if (seen == all.size) Symbols.draw(context, c, "check", x + (RAIL - 40) * k, y + h / 2, 24 * k, ink)
                else {
                    count.color = ink
                    c.drawText(if (seen > 0) "$seen/${all.size}" else all.size.toString(), x + (RAIL - 28) * k, y + h / 2 + Ui.halfCap(count), count)
                }
            }
            c.restore()
        }

        private fun drawEpisodes(c: Canvas, now: Long): Boolean {
            val left = LIST * k
            val right = LiveTheme.right() * k
            val h = ROW * k
            val gap = 8 * k
            val round = LiveTheme.rowRound(k, 24f)
            val on = 1 - Ui.clamp(seasonsOn.value)
            val top = TOP * k - scroll.value * h
            var moving = false
            val layer = c.saveLayer(left - 8 * k, 0f, right + 8 * k, height.toFloat(), null)
            val come = Ui.clamp(swap.value)
            c.translate((1 - come) * 36 * k, 0f)
            r.set(left, top + plate.value * h + gap / 2, right, top + (plate.value + 1) * h - gap / 2)
            fill.shader = null
            fill.color = blend(0, LiveTheme.tile, on)
            c.drawRoundRect(r, round, round, fill)
            val first = Math.floor((-top / h).toDouble()).toInt().coerceAtLeast(0)
            val end = Math.ceil(((height - top) / h).toDouble()).toInt().coerceAtMost(list.size)
            for (i in first until end) {
                val near = Ui.clamp(1 - Math.abs(plate.value - i)) * on
                moving = drawEpisode(c, list[i], left, top + i * h + gap / 2, right, h - gap, if (near > 0.5f) near else 0f, round, i == focus && !onSeasons, now) || moving
            }
            c.translate(-(1 - come) * 36 * k, 0f)
            if (come < 1f) {      // the new season's, over the old one's place
                fill.color = Ui.alpha(-1, come)
                fill.xfermode = edge.xfermode
                c.drawRect(left - 8 * k, 0f, right + 8 * k, height.toFloat(), fill)
                fill.xfermode = null
            }
            c.drawRect(left - 8 * k, 0f, right + 8 * k, height.toFloat(), edge)
            c.restoreToCount(layer)
            return moving
        }

        /** `f`: how much the focus is on it. */
        private fun drawEpisode(c: Canvas, e: VodEpisode, left: Float, y: Float, right: Float, h: Float, f: Float, rowRound: Float, reads: Boolean, now: Long): Boolean {
            val fact = fact(e)
            val seen = done(e)
            val p = place(e)
            val part = if (!seen && p != null && p.percent > 1) p.percent else 0
            var moving = false

            // Its picture; its number until there is one.
            val pad = 12 * k
            val ph = h - 2 * pad
            val pw = ph * 16 / 9
            val round = maxOf(4 * k, rowRound - pad)
            r.set(left + pad, y + pad, left + pad + pw, y + pad + ph)
            c.save()
            clip.rewind()
            clip.addRoundRect(r, round, round, Path.Direction.CW)
            c.clipPath(clip)
            c.drawColor(BLANK)
            val url = fact?.still?.ifEmpty { null } ?: e.picture
            val b = LiveLogos.get(context, url) { postInvalidate() }
            var shown = 0f
            if (b != null) {
                shown = if (Spring.still) 1f else Ui.clamp((now - came.getOrPut(url) { now }) / 220f)
                if (shown < 1f) moving = true
            }
            if (shown < 1f) {
                number.color = Ui.alpha(QUIET, 1 - shown)
                c.drawText(e.number.toString(), r.centerX(), r.centerY() + Ui.halfCap(number), number)
            }
            if (b != null) {
                val s = maxOf(pw / b.width, ph / b.height)
                fill.color = Ui.alpha(-1, shown)
                r.set(r.centerX() - b.width * s / 2, r.centerY() - b.height * s / 2, r.centerX() + b.width * s / 2, r.centerY() + b.height * s / 2)
                c.drawBitmap(b, null, r, fill)
                r.set(left + pad, y + pad, left + pad + pw, y + pad + ph)
            }
            if (seen) {
                fill.color = SEEN
                c.drawRect(r, fill)
                fill.color = 0xCC000000.toInt()
                c.drawCircle(r.right - 32 * k, r.top + 32 * k, 20 * k, fill)
                Symbols.draw(context, c, "check", r.right - 32 * k, r.top + 32 * k, 22 * k, -1)
            } else if (part > 0) {
                fill.color = 0x80000000.toInt()
                c.drawRect(r.left, r.bottom - 8 * k, r.right, r.bottom, fill)
                fill.color = LiveTheme.accent
                c.drawRect(r.left, r.bottom - 8 * k, r.left + pw * part / 100f, r.bottom, fill)
            }
            c.restore()

            // Its words, centred beside it.
            val x = r.right + 32 * k
            val room = right - 36 * k - x
            val soft = blend(QUIET, LiveTheme.inkSoft(), f)
            val text = story(e, fact, room.toInt())
            val line = meta(e, fact, p, part)
            val storyH = text?.let { it.height + 12 * k } ?: 0f
            val metaH = if (line.isEmpty() && !isOn(e)) 0f else 38 * k
            var base = y + (h - (Ui.cap(title) + metaH + storyH)) / 2 + Ui.cap(title)
            title.color = LiveTheme.onTile(if (seen) SOFT else -1, f)
            Marquee.line(c, e.number.toString() + ".  " + title(e), x, base, room, title, k, reads)
            if (metaH > 0) {
                base += metaH
                var mx = x
                if (isOn(e)) {
                    val now0 = Ui.tr("A reproduzir", "Playing")
                    meta.color = if (f > 0) LiveTheme.readable(LiveTheme.accent, LiveTheme.tile) else LiveTheme.readable(LiveTheme.accent, SCRIM or 0xFF000000.toInt())
                    c.drawText(now0, mx, base, meta)
                    mx += meta.measureText(now0)
                }
                meta.color = soft
                c.drawText(if (mx > x && line.isNotEmpty()) "  ·  $line" else line, mx, base, meta)
            }
            if (text != null) {
                story.color = soft
                c.save()
                c.translate(x, base + 14 * k)
                text.draw(c)
                c.restore()
            }
            return moving
        }

        private fun meta(e: VodEpisode, fact: VodSeason.Fact?, p: VodPlaces.Place?, part: Int): String {
            val mins = fact?.minutes?.takeIf { it > 0 } ?: e.minutes
            val length = if (p != null && p.length > 0) (p.length / 60_000).toInt() else mins
            val out = ArrayList<String>()
            if (part > 0) out += if (length > 0) maxOf(1, length * (100 - part) / 100).toString() + Ui.tr(" min restantes", " min left") else "$part%"
            else if (mins > 0) out += mins.toString() + Ui.min()
            val d = day(fact?.date?.ifEmpty { null } ?: e.date)
            if (d.isNotEmpty()) out += d
            return out.joinToString("  ·  ")
        }

        private fun story(e: VodEpisode, fact: VodSeason.Fact?, w: Int): StaticLayout? {
            val t = fact?.plot?.ifEmpty { null } ?: e.plot
            if (t.isBlank() || w <= 0) return null
            return stories.getOrPut(e.ref) {
                StaticLayout.Builder.obtain(t, 0, t.length, story, w).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, 1.12f).setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
            }
        }

        private fun blend(from: Int, to: Int, f: Float): Int {
            if (f <= 0f) return from
            if (f >= 1f) return to
            val g = if (from ushr 24 == 0) to and 0xFFFFFF else from      // (from nothing: the same colour, fading in)
            var out = 0
            for (s in intArrayOf(24, 16, 8, 0)) out = out or (Math.round(((g ushr s) and 255) + (((to ushr s) and 255) - ((g ushr s) and 255)) * f) shl s)
            return out
        }
    }

    companion object {
        private const val SCRIM = 0xEB0B0B0D.toInt()
        private const val REST = 0x1FFFFFFF
        private const val BLANK = 0xFF26262A.toInt()
        private const val SEEN = 0x73000000
        private const val QUIET = 0xFFB3B3B8.toInt()
        private const val SOFT = 0xFFD2D2D7.toInt()
        /** In px of 1920: the left side's width, where the list starts, a row, and the list's first and last lines. */
        private const val RAIL = 400f
        private const val LIST = 560f
        private const val ROW = 188f
        private const val TOP = 72f
        private const val BOTTOM = 1016f
        private const val HEAD = 224f
        private const val LOGO_W = 380f
        private const val LOGO_H = 150f
        private const val RAIL_TOP = 280f
        private const val SEASON = 72f
        private const val RAIL_ROWS = 10f

        fun show(a: Activity, play: VodPlay, episodes: List<VodEpisode>, season: Int, playing: Boolean, cancel: () -> Unit = {}, picked: (VodEpisode) -> Unit) {
            val seasons = episodes.map { it.season }.distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }      // the specials last
            if (seasons.isNotEmpty()) VodPicker(a, play, episodes, seasons, season, playing, cancel, picked).show()
        }

        fun over(p: VodPlaces.Place): Boolean = p.done || p.percent >= VodPlay.FINISHED

        fun name(season: Int): String = if (season == 0) Ui.tr("Especiais", "Specials") else Ui.tr("Temporada ", "Season ") + season

        /** "2008-01-20" in the TV's words; "" for none. */
        fun day(iso: String): String = try {
            if (iso.length < 10) "" else DateFormat.getDateInstance(DateFormat.MEDIUM, Ui.locale()).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso.take(10))!!)
        } catch (e: ParseException) {
            ""
        }
    }
}
