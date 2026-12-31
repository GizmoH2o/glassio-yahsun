package com.glasslauncher.tv.live

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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

/**
 * A collection over what's playing: its titles' posters in order, each with where it stands (watched, playing, next, not
 * in the provider's library), and below what the one in focus is. ◀ ▶ go along, ▲ to whether the next one plays by itself,
 * OK plays one (one the provider hasn't: its page, with where else to watch it), Back leaves.
 */
internal class VodSetPicker private constructor(
    private val a: Activity, private val run: VodRun, private val now: Int, private val playing: VodPlay, private val coming: VodComing?,
    private var goesOn: Boolean, private val over: Boolean, private val turned: (Boolean) -> Unit, private val cancelled: () -> Unit, private val picked: (Int) -> Unit,
) : LiveDialog(a) {
    private val page = Page(a)
    private var focus = (coming?.at ?: now).coerceIn(0, run.size - 1)
    private var onSwitch = false
    private val places = VodPlaces.all(a)
    /** The series' episodes watched last, by their place in it. */
    private var last: Map<Int, Pair<IntArray, Boolean>> = emptyMap()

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
        page.settle()
        setOnCancelListener { cancelled() }
        LiveSpeech.say(page, run.name + ". " + spoken())
        val app = a.applicationContext
        VodSets.io.execute {
            val l = HashMap<Int, Pair<IntArray, Boolean>>()
            for (i in 0 until run.size) if (run.titles[i].tv && run.has(i)) VodPlaces.last(app, run.play(i))?.let { l[i] = it }
            page.post { last = l; page.invalidate() }
            // (A title of the person's own has no story here: TMDB's.)
            for (i in 0 until run.size) if (isShowing) {
                run.titles[i] = VodSets.filled(app, run.titles[i])
                page.post { page.changed() }
            }
        }
    }

    private fun title(i: Int): VodTitle = run.titles[i]

    /** "Watched", "Playing", "Next"… or its year: what's under its poster, after its number. */
    private fun state(i: Int): String {
        val t = title(i)
        val p = run.place(i, places)
        return when {
            i == now && over && !t.tv -> Ui.tr("Visto", "Watched")
            i == now -> Ui.tr("Reproduzindo", "Playing") + if (t.tv && playing.episode > 0) " S" + playing.season + " E" + playing.episode else ""
            !run.has(i) -> Ui.tr("Fora do catálogo", "Not on demand")
            i == coming?.at -> Ui.tr("A seguir", "Next")
            run.over(i, places) -> Ui.tr("Visto", "Watched")
            t.tv -> Ui.tr("Série", "Series") + (last[i]?.takeIf { !it.second }?.first?.let { ", S" + it[0] + " E" + it[1] } ?: "")
            p != null && p.percent > 1 -> p.percent.toString() + Ui.tr("% visto", "% seen")
            t.year > 0 -> t.year.toString()
            else -> ""
        }
    }

    private fun under(i: Int): String = state(i).let { s -> (i + 1).toString() + if (s.isEmpty()) "" else " · $s" }
    private fun spoken(): String = LiveSpeech.join(title(focus).name, under(focus))
    private fun switch(): String = Ui.tr("Reproduzir o próximo", "Play the next one")
    private fun turn(): String = if (goesOn) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")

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
            KeyEvent.KEYCODE_DPAD_LEFT -> move(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> move(1)
            KeyEvent.KEYCODE_DPAD_UP -> if (e.repeatCount == 0) side(true)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (e.repeatCount == 0) side(false)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (e.repeatCount == 0) {
                if (onSwitch) {
                    goesOn = !goesOn
                    turned(goesOn)
                    LiveSpeech.say(page, switch() + ", " + turn())
                    page.invalidate()
                } else if (!run.has(focus) && title(focus).tmdb <= 0) {      // no page to show for it
                } else {
                    dismiss()
                    picked(focus)
                }
            }
        }
        return true
    }

    private fun side(up: Boolean) {
        if (up == onSwitch) return
        onSwitch = up
        LiveSpeech.say(page, if (up) switch() + ", " + turn() else spoken())
        page.moved()
    }

    private fun move(by: Int) {
        val to = (focus + by).coerceIn(0, run.size - 1)
        if (onSwitch || to == focus) return
        focus = to
        LiveSpeech.say(page, spoken())
        page.moved()
    }

    // MARK: - The page (1920 × 1080, k = width / 1920)

    private inner class Page(c: Context) : View(c) {
        private var k = 0f
        private var frame = 0L
        private val appear = Spring.enter().also { it.target = 1f }
        private val plate = Spring.select()
        private val scroll = Spring.scroll()
        private val top = Spring.select()
        private val r = RectF()
        private val clip = Path()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }
        private var shade: Shader? = null
        private lateinit var head: Paint
        private lateinit var count: Paint
        private lateinit var pill: Paint
        private lateinit var pillOn: Paint
        private lateinit var label: Paint
        private lateinit var name: Paint
        private lateinit var meta: Paint
        private lateinit var clock: Paint
        private lateinit var story: TextPaint
        private val stories = HashMap<String, StaticLayout>()
        private val came = HashMap<String, Long>()

        fun changed() {
            stories.clear()
            invalidate()
        }

        fun settle() {
            plate.snap(focus.toFloat())
            scroll.snap(offOf(focus))
            moved()
        }

        fun moved() {
            plate.target = focus.toFloat()
            scroll.target = offOf(focus)
            top.target = if (onSwitch) 1f else 0f
            invalidate()
        }

        private fun offOf(i: Int): Float = ((i - 3) * (CARD + GAP)).coerceIn(0f, maxOf(0f, run.size * (CARD + GAP) - GAP - (LiveTheme.right() - LiveTheme.edge())))

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            head = Ui.text(Ui.displaySemibold, 48 * k, -1)
            count = Ui.text(Ui.medium, 28 * k, QUIET)
            pill = Ui.text(Ui.semibold, 28 * k, -1)
            pillOn = Ui.text(Ui.medium, 28 * k, -1)
            label = Ui.text(Ui.semibold, 26 * k, -1)
            name = Ui.text(Ui.semibold, 34 * k, -1)
            meta = Ui.text(Ui.medium, 32 * k, QUIET)
            clock = Ui.numbers(Ui.displaySemibold, 36 * k, -1)
            clock.textAlign = Paint.Align.RIGHT
            story = TextPaint(Ui.text(Ui.regular, 28 * k, -1))
            shade = LinearGradient(0f, 0.04f * h, 0f, 0.7f * h, 0x000B0B0D, 0xF70B0B0D.toInt(), Shader.TileMode.CLAMP)
            changed()
        }

        override fun onDraw(c: Canvas) {
            if (k == 0f) return
            val up = SystemClock.uptimeMillis()
            val dt = if (frame == 0L || up - frame > 100) 1 / 60f else (up - frame) / 1000f
            frame = up
            var moving = appear.step(dt)
            for (s in arrayOf(plate, scroll, top)) moving = s.step(dt) || moving
            Marquee.moving = false
            Spring.aimed = false
            LiveTheme.overVideo {
                val a = Ui.clamp(appear.value)
                c.drawColor(Ui.alpha(SCRIM, a * if (over) 0.975f else 0.4f))
                fill.color = Ui.alpha(-1, a)
                fill.shader = shade
                c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
                fill.shader = null
                val whole = if (a < 1f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (a * 255).toInt()) else c.save()
                clock.setShadowLayer(8 * k, 0f, 2 * k, 0xB3000000.toInt())
                c.drawText(Ui.time(System.currentTimeMillis()), LiveTheme.right() * k, 92 * k, clock)
                c.translate(0f, (1 - a) * 40 * k)
                drawHead(c)
                // The one in focus last: it's bigger than its place.
                for (i in 0 until run.size) if (i != focus) moving = drawPoster(c, i, up) || moving
                moving = drawPoster(c, focus, up) || moving
                drawStory(c)
                c.restoreToCount(whole)
            }
            if (moving || Marquee.moving || Spring.aimed) postInvalidateOnAnimation()
        }

        private fun drawHead(c: Canvas) {
            val x = LiveTheme.edge() * k
            val y = HEAD * k
            val right = LiveTheme.right() * k
            // Whether the next one plays by itself, at the right.
            val a = switch()
            val b = turn()
            val w = pill.measureText(a) + pillOn.measureText(b) + (2 * 28 + 16) * k
            val on = Ui.clamp(top.value)
            r.set(right - w, y - 34 * k, right, y + 34 * k)
            val round = LiveTheme.button(r.height(), LiveTheme.panelRound(14 * k))
            if (on > 0.01f) SoftShadow.draw(c, r, round, 24 * k * on, 8 * k * on, Ui.alpha(0xFF000000.toInt(), 0.5f * on))
            if (on > 0.5f) LiveFocus.plate(c, r, round, k)
            else {
                fill.color = REST
                c.drawRoundRect(r, round, round, fill)
            }
            pill.color = if (on > 0.5f) LiveTheme.ink else -1
            pillOn.color = pill.color
            c.drawText(a, r.left + 28 * k, y + Ui.halfCap(pill), pill)
            c.drawText(b, r.left + 44 * k + pill.measureText(a), y + Ui.halfCap(pillOn), pillOn)
            val said = VodSetWords.count(run, places, if (over && !playing.tv) now else -1)
            val tail = count.measureText(said)
            val room = right - w - 40 * k - x - tail - 28 * k
            val nw = Marquee.line(c, run.name, x, y + Ui.halfCap(head), room, head, k, true, this)
            c.drawText(said, x + nw + 28 * k, y + Ui.halfCap(head), count)
        }

        private fun drawPoster(c: Canvas, i: Int, up: Long): Boolean {
            val t = title(i)
            val near = Ui.clamp(1 - Math.abs(plate.value - i))
            val z = 1 + 0.12f * near
            val cx = LiveTheme.edge() - scroll.value + i * (CARD + GAP) + CARD / 2
            val w = CARD * z * k
            val h = w * 1.5f
            if (cx * k + w < 0 || cx * k - w > width) return false
            var moving = false
            val foot = (TOP + CARD * 1.5f) * k
            val round = LiveTheme.rowRound(k, 20f)
            r.set(cx * k - w / 2, foot - h, cx * k + w / 2, foot)
            val here = run.has(i)
            if (near > 0.01f) SoftShadow.draw(c, r, round, 40 * k * near, 16 * k * near, Ui.alpha(0xFF000000.toInt(), 0.5f * near))
            c.save()
            clip.rewind()
            clip.addRoundRect(r, round, round, Path.Direction.CW)
            c.clipPath(clip)
            c.drawColor(BLANK)
            val b = LiveLogos.get(context, t.poster.ifEmpty { null }) { postInvalidate() }
            var shown = 0f
            if (b != null) {
                shown = if (Spring.still) 1f else Ui.clamp((up - came.getOrPut(t.poster) { up }) / 220f)
                if (shown < 1f) moving = true
            }
            if (shown < 1f) VodSetWords.lettering(c, t.name, r, label, Ui.alpha(QUIET, 1 - shown), k)
            if (b != null) {
                val s = maxOf(r.width() / b.width, h / b.height)
                fill.color = Ui.alpha(-1, shown)
                val px = r.centerX()
                val py = r.centerY()
                r.set(px - b.width * s / 2, py - b.height * s / 2, px + b.width * s / 2, py + b.height * s / 2)
                c.drawBitmap(b, null, r, fill)
                r.set(cx * k - w / 2, foot - h, cx * k + w / 2, foot)
            }
            if (!here) c.drawColor(0xA60B0B0D.toInt())
            val p = run.place(i, places)
            if (here && (i != now && run.over(i, places) || i == now && over && !t.tv)) {
                fill.color = 0xCC000000.toInt()
                c.drawCircle(r.right - 34 * k, r.top + 34 * k, 22 * k, fill)
                Symbols.draw(context, c, "check", r.right - 34 * k, r.top + 34 * k, 26 * k, -1)
            } else if (here && p != null && p.percent > 1) {
                fill.color = 0x66000000
                c.drawRect(r.left, r.bottom - 40 * k, r.right, r.bottom, fill)
                fill.color = 0x59F5F5F7
                c.drawRoundRect(r.left + 16 * k, r.bottom - 22 * k, r.right - 16 * k, r.bottom - 14 * k, 4 * k, 4 * k, fill)
                fill.color = -1
                c.drawRoundRect(r.left + 16 * k, r.bottom - 22 * k, r.left + 16 * k + maxOf(8 * k, (r.width() - 32 * k) * p.percent / 100f), r.bottom - 14 * k, 4 * k, 4 * k, fill)
            }
            c.restore()
            val f = near * (1 - Ui.clamp(top.value))
            if (f > 0.01f) {
                ring.strokeWidth = 6 * k
                ring.color = Ui.alpha(LiveTheme.edgeOn(), f)
                r.inset(-3 * k, -3 * k)
                c.drawRoundRect(r, round + 3 * k, round + 3 * k, ring)
            }
            label.textAlign = Paint.Align.LEFT
            label.color = if (here || near > 0.5f) -1 else QUIET
            Marquee.line(c, under(i), cx * k - w / 2, foot + 42 * k, w + (if (i == focus) 0f else GAP * 0.6f * k), label, k, i == focus && !onSwitch, this)
            return moving
        }

        private fun drawStory(c: Canvas) {
            val t = title(focus)
            val x = LiveTheme.edge() * k
            val room = LiveTheme.right() * k - x
            val more = VodSetWords.join(if (t.year > 0) t.year.toString() else "", VodSetWords.length(t.minutes))
            val nw = Marquee.line(c, t.name, x, STORY * k, room * 0.6f, name, k, true, this)
            if (more.isNotEmpty()) c.drawText(more, x + nw + 18 * k, STORY * k, meta)
            val text = if (run.has(focus)) t.plot
                else if (t.tmdb > 0) Ui.tr("Não está na biblioteca do seu provedor, por isso é pulado. OK mostra onde mais assistir.", "Not in your provider's library, so it's passed over. OK shows where else to watch it.")
                else Ui.tr("Não está na biblioteca do seu provedor, por isso é pulado.", "Not in your provider's library, so it's passed over.")
            if (text.isBlank()) return
            val l = stories.getOrPut(text) {
                StaticLayout.Builder.obtain(text, 0, text.length, story, Math.round(1500 * k)).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, 1.18f).setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
            }
            c.save()
            c.translate(x, STORY * k + 24 * k)
            l.draw(c)
            c.restore()
        }
    }

    companion object {
        private const val SCRIM = 0xFF0B0B0D.toInt()
        private const val REST = 0x3DF5F5F7
        private const val BLANK = 0xFF26262A.toInt()
        private const val QUIET = 0xFFD2D2D7.toInt()
        /** In px of 1920: the heading's middle, the posters' top, one's width, the space between, the name's line. */
        private const val HEAD = 382f
        private const val TOP = 484f
        private const val CARD = 222f
        private const val GAP = 44f
        private const val STORY = 942f

        /** `picked`: its place in the collection; one the provider hasn't too (its page, then). */
        fun show(a: Activity, run: VodRun, now: Int, playing: VodPlay, coming: VodComing?, goesOn: Boolean, over: Boolean, turned: (Boolean) -> Unit, cancelled: () -> Unit = {}, picked: (Int) -> Unit) =
            VodSetPicker(a, run, now, playing, coming, goesOn, over, turned, cancelled, picked).show()
    }
}

/** What's said of a collection, on its several pages. */
internal object VodSetWords {
    fun join(vararg s: String): String = s.filter { it.isNotEmpty() }.joinToString("  ·  ")

    /** "1 h 58 min"; "" when it isn't known. */
    fun length(minutes: Int): String = if (minutes <= 0) "" else if (minutes < 60) minutes.toString() + Ui.min()
        else (minutes / 60).toString() + Ui.hr() + if (minutes % 60 > 0) " " + minutes % 60 + Ui.min() else ""

    fun films(n: Int): String = n.toString() + if (n == 1) Ui.tr(" filme", " film") else Ui.tr(" filmes", " films")

    /** "5 films · 3 left to watch"; the person's own: "Your collection · 2 films, 3 series". */
    fun count(run: VodRun, places: Map<String, VodPlaces.Place>, ended: Int = -1): String {
        val films = run.titles.count { !it.tv }
        val series = run.size - films
        val all = if (series == 0) films(films) else (if (films > 0) films(films) + ", " else "") + series + Ui.tr(" séries", " series")
        if (run.mine) return join(Ui.tr("Sua coleção", "Your collection"), all)
        if (series > 0) return all
        val left = (0 until run.size).count { run.has(it) && it != ended && !run.over(it, places) }
        return join(all, if (left == 0) Ui.tr("tudo visto", "all watched") else left.toString() + Ui.tr(" para ver", " left to watch"))
    }

    /** "Film 2 of 5"; with series among them "2 of 5". */
    fun place(run: VodRun, i: Int): String = (if (run.films) Ui.tr("Filme ", "Film ") else "") + (i + 1) + Ui.tr(" de ", " of ") + run.size

    /** A title's name on a poster that isn't here, in the middle of `r`. */
    fun lettering(c: Canvas, name: String, r: RectF, p: Paint, color: Int, k: Float) {
        val was = p.color
        p.color = color
        val w = Math.round(r.width() - 28 * k)
        if (w > 0) {
            val l = StaticLayout.Builder.obtain(name, 0, name.length, TextPaint(p), w).setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false).setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).build()
            c.save()
            c.translate(r.left + 14 * k, r.centerY() - l.height / 2f)
            l.draw(c)
            c.restore()
        }
        p.color = was
    }
}
