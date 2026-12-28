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
 * A series' episodes as the provider has them, in a row over what's playing (or its picture, when it's only where to
 * begin): its seasons above, each episode with its picture, how long it is and how far it was watched, and below what
 * happens in the one in focus. ◀ ▶ go along, ▲ to the seasons, OK plays one, Back leaves.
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
        if (play.imdb.isNotEmpty()) VodSync.watched(a, play.imdb) { watched = it; page.marked() }
        if (!playing) VodArt.load(a, play) { _, logo, dark -> if (logo != null) page.post { page.logo(logo, dark) } }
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
            KeyEvent.KEYCODE_DPAD_LEFT -> move(if (!onSeasons && e.repeatCount > 15) -3 else -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> move(if (!onSeasons && e.repeatCount > 15) 3 else 1)
            KeyEvent.KEYCODE_DPAD_UP -> if (e.repeatCount == 0) side(true)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (e.repeatCount == 0) side(false)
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
        /** Which episode has the focus, and how far the row has gone along (px of 1920); the seasons' plate and row the same; which has the focus, 1 the seasons. */
        private val plate = Spring.select()
        private val scroll = Spring.scroll()
        private val pillL = Spring.select()
        private val pillR = Spring.select()
        private val pillScroll = Spring.scroll()
        private val seasonsOn = Spring.select()
        /** The season's episodes coming in, as it changes. */
        private val swap = Spring.enter(1f)

        private var logo: Bitmap? = null
        private var logoDark = false
        private val white = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
        private val r = RectF()
        private val clip = Path()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }
        private var shade: Shader? = null
        private lateinit var head: Paint
        private lateinit var season: Paint
        private lateinit var title: Paint
        private lateinit var meta: Paint
        private lateinit var number: Paint
        private lateinit var clock: Paint
        private lateinit var story: TextPaint
        private val stories = HashMap<String, StaticLayout>()
        private val came = HashMap<String, Long>()

        fun changed() {
            stories.clear()
            invalidate()
        }

        /** What was watched is known: the seasons over have a tick now, which moves those after them, and the plate with them. */
        fun marked() {
            over = null
            if (k > 0f) pill(true)
            changed()
        }

        fun logo(b: Bitmap, dark: Boolean) {
            logo = b
            logoDark = dark
            if (k > 0f) pill(true)      // (the heading is shorter with it)
            invalidate()
        }

        /** Another season: its episodes as they are, not running there from the last one's. */
        fun settle() {
            plate.snap(focus.toFloat())
            scroll.snap(offOf(focus))
            swap.snap(0f)
            swap.target = 1f
            stories.clear()
            moved()
        }

        fun moved() {
            plate.target = focus.toFloat()
            scroll.target = offOf(focus)
            seasonsOn.target = if (onSeasons) 1f else 0f
            if (k > 0f) pill(false)
            invalidate()
        }

        /** The one in focus is kept third, where the row allows it: what's before it and after it both show. */
        private fun offOf(i: Int): Float = ((i - 2) * (CARD + GAP)).coerceIn(0f, maxOf(0f, list.size * (CARD + GAP) - GAP + BIG - CARD - (LiveTheme.right() - LiveTheme.edge())))

        private fun wide(i: Int): Float = season.measureText(name(seasons[i])) / k + 2 * PILL_PAD + if (seen(i)) 38 else 0

        /** The seasons that are over; worked out again when what was watched is known. */
        private var over: List<Boolean>? = null
        private fun seen(i: Int): Boolean = (over ?: seasons.map { s -> episodes.all { it.season != s || done(it) } }.also { over = it })[i]

        private fun pill(snap: Boolean) {
            var x = 0f
            for (i in 0 until at) x += wide(i)
            pillL.target = x
            pillR.target = x + wide(at)
            var all = x
            for (i in at until seasons.size) all += wide(i)
            val room = LiveTheme.right() - pills()
            pillScroll.target = (x + wide(at) / 2 - room / 2).coerceIn(0f, maxOf(0f, all - room))
            if (snap) for (s in arrayOf(pillL, pillR, pillScroll)) s.snap(s.target)
        }

        /** Where the seasons begin: after the heading. */
        private fun pills(): Float = LiveTheme.edge() + head.measureText(heading()) / k + 40

        private fun heading(): String = if (playing || logo != null) Ui.tr("Episódios", "Episodes") else play.name.let { if (it.length > 40) it.take(39) + "…" else it }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            head = Ui.text(Ui.displaySemibold, 48 * k, -1)
            season = Ui.text(Ui.semibold, 26 * k, -1)
            title = Ui.text(Ui.semibold, 28 * k, -1)
            meta = Ui.text(Ui.medium, 24 * k, QUIET)
            number = Ui.numbers(Ui.semibold, 56 * k, -1)
            number.textAlign = Paint.Align.CENTER
            clock = Ui.numbers(Ui.displaySemibold, 36 * k, -1)
            clock.textAlign = Paint.Align.RIGHT
            story = TextPaint(Ui.text(Ui.regular, 28 * k, -1))
            shade = LinearGradient(0f, 0.12f * h, 0f, 0.8f * h, 0x000B0B0D, 0xF70B0B0D.toInt(), Shader.TileMode.CLAMP)
            pill(true)
            changed()
        }

        override fun onDraw(c: Canvas) {
            if (k == 0f) return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L || now - last > 100) 1 / 60f else (now - last) / 1000f
            last = now
            var moving = appear.step(dt)
            for (s in arrayOf(plate, scroll, pillL, pillR, pillScroll, seasonsOn, swap)) moving = s.step(dt) || moving
            Marquee.moving = false
            Spring.aimed = false
            LiveTheme.overVideo {
                val a = Ui.clamp(appear.value)
                c.drawColor(Ui.alpha(SCRIM, a * 0.35f))
                fill.color = Ui.alpha(-1, a)
                fill.shader = shade
                c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
                fill.shader = null
                val whole = if (a < 1f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (a * 255).toInt()) else c.save()
                clock.setShadowLayer(8 * k, 0f, 2 * k, 0xB3000000.toInt())
                c.drawText(Ui.time(System.currentTimeMillis()), LiveTheme.right() * k, 92 * k, clock)
                c.translate(0f, (1 - a) * 40 * k)
                drawHead(c)
                drawSeasons(c)
                moving = drawEpisodes(c, now) || moving
                drawStory(c)
                c.restoreToCount(whole)
            }
            if (moving || Marquee.moving || Spring.aimed) postInvalidateOnAnimation()
        }

        private fun drawHead(c: Canvas) {
            val x = LiveTheme.edge() * k
            c.drawText(heading(), x, HEAD * k + Ui.halfCap(head), head)
            val b = logo ?: return
            val s = minOf(LOGO_W * k / b.width, LOGO_H * k / b.height)
            fill.color = -1
            fill.colorFilter = if (logoDark) white else null
            r.set(x, (HEAD - 64) * k - b.height * s, x + b.width * s, (HEAD - 64) * k)
            c.drawBitmap(b, null, r, fill)
            fill.colorFilter = null
        }

        private fun drawSeasons(c: Canvas) {
            val x0 = pills() * k
            val h = PILL * k
            val top = HEAD * k - h / 2
            val on = Ui.clamp(seasonsOn.value)
            c.save()
            c.clipRect(x0 - 2 * k, top - 8 * k, width.toFloat(), top + h + 8 * k)
            val from = x0 - pillScroll.value * k
            r.set(from + pillL.value * k, top, from + pillR.value * k, top + h)
            val round = LiveTheme.button(h, LiveTheme.panelRound(14 * k))
            fill.color = blend(REST, LiveTheme.tile, on)
            c.drawRoundRect(r, round, round, fill)
            // The names around the plate, and in its own colour the part that's on it: gliding, it changes them as it passes.
            clip.rewind()
            clip.addRoundRect(r, round, round, Path.Direction.CW)
            val around = c.save()
            c.clipOutPath(clip)
            drawNames(c, from, top + h / 2, QUIET)
            c.restoreToCount(around)
            c.clipPath(clip)
            drawNames(c, from, top + h / 2, LiveTheme.onTile(-1, on))
            c.restore()
        }

        private fun drawNames(c: Canvas, from: Float, y: Float, color: Int) {
            season.color = color
            var x = from
            for (i in seasons.indices) {
                val w = wide(i) * k
                if (x + w > 0 && x < width) {
                    c.drawText(name(seasons[i]), x + PILL_PAD * k, y + Ui.halfCap(season), season)
                    if (seen(i)) Symbols.draw(context, c, "check", x + w - (PILL_PAD + 10) * k, y, 24 * k, color)
                }
                x += w
            }
        }

        private fun drawEpisodes(c: Canvas, now: Long): Boolean {
            val come = Ui.clamp(swap.value)
            val on = 1 - Ui.clamp(seasonsOn.value)
            val save = if (come < 1f) c.saveLayerAlpha(0f, TOP * k - 60 * k, width.toFloat(), height.toFloat(), Math.round(255 * come)) else c.save()
            c.translate((1 - come) * 60 * k, 0f)
            var moving = false
            // Those before the one in focus are at their own places; it's wider, so what follows makes room.
            for (i in list.indices) {
                val near = Ui.clamp(1 - Math.abs(plate.value - i))
                val before = Ui.clamp(i - plate.value)      // how much of the wider one's share lies to its left
                val x = (LiveTheme.edge() - scroll.value + i * (CARD + GAP) + before * (BIG - CARD)) * k
                val w = (CARD + (BIG - CARD) * near) * k
                if (x > width || x + w < -20 * k) continue
                moving = drawEpisode(c, list[i], x, w, near, on, i == focus, now) || moving
            }
            c.restoreToCount(save)
            return moving
        }

        /** `near`: how much it's the one in focus; `on`: how much the focus is down here at all. */
        private fun drawEpisode(c: Canvas, e: VodEpisode, x: Float, w: Float, near: Float, on: Float, reads: Boolean, now: Long): Boolean {
            val fact = fact(e)
            val seen = done(e)
            val p = place(e)
            val part = if (!seen && p != null && p.percent > 1) p.percent else 0
            var moving = false
            val h = w * 9 / 16
            val round = LiveTheme.rowRound(k, 20f)
            r.set(x, TOP * k, x + w, TOP * k + h)
            if (near > 0.01f) SoftShadow.draw(c, r, round, 40 * k * near, 16 * k * near, Ui.alpha(0xFF000000.toInt(), 0.5f * near))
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
            val cx = r.centerX()
            val cy = r.centerY()
            if (shown < 1f) {
                number.color = Ui.alpha(QUIET, 1 - shown)
                c.drawText(e.number.toString(), cx, cy + Ui.halfCap(number), number)
            }
            if (b != null) {
                val s = maxOf(w / b.width, h / b.height)
                fill.color = Ui.alpha(-1, shown)
                r.set(cx - b.width * s / 2, cy - b.height * s / 2, cx + b.width * s / 2, cy + b.height * s / 2)
                c.drawBitmap(b, null, r, fill)
                r.set(x, TOP * k, x + w, TOP * k + h)
            }
            if (seen) {
                fill.color = 0xCC000000.toInt()
                c.drawCircle(r.right - 36 * k, r.bottom - 36 * k, 22 * k, fill)
                Symbols.draw(context, c, "check", r.right - 36 * k, r.bottom - 36 * k, 26 * k, -1)
            } else if (part > 0) {
                fill.color = 0x66000000
                c.drawRect(r.left, r.bottom - 44 * k, r.right, r.bottom, fill)
                fill.color = 0x59F5F5F7
                c.drawRoundRect(r.left + 20 * k, r.bottom - 26 * k, r.right - 20 * k, r.bottom - 18 * k, 4 * k, 4 * k, fill)
                fill.color = -1
                c.drawRoundRect(r.left + 20 * k, r.bottom - 26 * k, r.left + 20 * k + maxOf(8 * k, (w - 40 * k) * part / 100f), r.bottom - 18 * k, 4 * k, 4 * k, fill)
            }
            c.restore()
            val f = near * on
            if (f > 0.01f) {
                ring.strokeWidth = 6 * k
                ring.color = Ui.alpha(LiveTheme.tile, f)
                r.inset(-3 * k, -3 * k)
                c.drawRoundRect(r, round + 3 * k, round + 3 * k, ring)
            }

            var y = TOP * k + h + 48 * k
            title.textSize = (28 + 4 * near) * k
            title.color = -1
            Marquee.line(c, e.number.toString() + ". " + title(e), x, y, w, title, k, reads && !onSeasons)
            y += 38 * k
            val line = meta(e, fact, p, part)
            val state = if (isOn(e)) Ui.tr("A reproduzir", "Playing") else if (seen) Ui.tr("Visto", "Watched") else ""
            Marquee.line(c, if (state.isEmpty()) line else if (line.isEmpty()) state else "$state  ·  $line", x, y, w, meta, k, reads && !onSeasons)
            return moving
        }

        /** What happens in the one in focus, under them all. */
        private fun drawStory(c: Canvas) {
            val e = list.getOrNull(focus) ?: return
            val l = story(e, fact(e), Math.round(1500 * k)) ?: return
            c.save()
            c.translate(LiveTheme.edge() * k, STORY * k)
            l.draw(c)
            c.restore()
        }

        private fun meta(e: VodEpisode, fact: VodSeason.Fact?, p: VodPlaces.Place?, part: Int): String {
            val mins = fact?.minutes?.takeIf { it > 0 } ?: e.minutes
            val length = if (p != null && p.length > 0) (p.length / 60_000).toInt() else mins
            val out = ArrayList<String>()
            if (part > 0) out += if (length > 0) maxOf(1, length * (100 - part) / 100).toString() + Ui.tr(" min restantes", " min left") else "$part%"
            else if (mins > 0) out += mins.toString() + Ui.min()
            val d = day(fact?.date?.ifEmpty { null } ?: e.date)
            if (d.isNotEmpty() && part == 0 && !isOn(e) && !done(e)) out += d      // (after what's said of it there's no room)
            return out.joinToString("  ·  ")
        }

        private fun story(e: VodEpisode, fact: VodSeason.Fact?, w: Int): StaticLayout? {
            val t = fact?.plot?.ifEmpty { null } ?: e.plot
            if (t.isBlank() || w <= 0) return null
            return stories.getOrPut(e.ref) {
                StaticLayout.Builder.obtain(t, 0, t.length, story, w).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, 1.18f).setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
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
        private const val SCRIM = 0xFF0B0B0D.toInt()
        private const val REST = 0x3DF5F5F7
        private const val BLANK = 0xFF26262A.toInt()
        private const val QUIET = 0xFFD2D2D7.toInt()
        /** In px of 1920: the heading's middle, the pictures' top, a card and the one in focus, the space between, the story's top. */
        private const val HEAD = 474f
        private const val TOP = 544f
        private const val CARD = 340f
        private const val BIG = 460f
        private const val GAP = 28f
        private const val STORY = 936f
        private const val PILL = 64f
        private const val PILL_PAD = 28f
        private const val LOGO_W = 520f
        private const val LOGO_H = 170f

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
