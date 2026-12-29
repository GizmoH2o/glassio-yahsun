package com.glasslauncher.tv.live

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.compose.ui.graphics.toArgb
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.ui.GlassioTheme
import com.glasslauncher.tv.ui.ThemeLook
import com.glasslauncher.tv.ui.themeFor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The one alert card (1920 × 1080 space, at the top right): a picture, a line saying what it is and the title. Small, it
 * leaves the remote alone: Home opens it, Back closes it. Opened, the channels showing it and what can be done, for the
 * arrows and OK. Several that start together share it. Drawn in the look Glassio has.
 */
@SuppressLint("ViewConstructor")
internal class AlertCard(c: Context, private val alerts: List<LiveAlert>, /** In a window of its own, which has the remote. */ private val window: Boolean, private val gone: () -> Unit) : View(c) {
    private val app = GlassApp.of()!!
    private val a = alerts[0]
    private val group = alerts.size > 1
    private var opened = window && !a.changes
    private val th: GlassioTheme = app.settings.let { themeFor(it.theme, it.dockStyle, it.highContrast) }
    private val k = resources.displayMetrics.widthPixels / 1920f
    /** As round as Glassio's corners are set (18 out of the box), square with them at 0. */
    private val round = GlassRound.of(c)
    private val ink = th.ink.toArgb()
    private val dim = if (th.look == ThemeLook.GLASS && !app.settings.highContrast) 0xFFB4C0C6.toInt() else th.text2.toArgb()
    private val ground = when (th.look) { ThemeLook.LIGHT -> 0xFAFFFFFF.toInt(); ThemeLook.BLACK -> 0xFF000000.toInt(); ThemeLook.GLASS -> 0xF710171B.toInt() }
    /** Home's picture, for its glass (none in the other looks). */
    private val behind = if (th.glass && !app.settings.highContrast) runCatching { android.graphics.BitmapFactory.decodeFile(java.io.File(c.filesDir, com.glasslauncher.tv.ui.HomeGround.FILE).path) }.getOrNull() else null
    private val rim = when (th.look) { ThemeLook.LIGHT -> 0x14000000; ThemeLook.BLACK -> 0x40FFFFFF; ThemeLook.GLASS -> 0x24FFFFFF }
    private val plate = if (th.light) 0x12000000 else 0x1FFFFFFF
    private val amber = if (th.light) 0xFF9A5A00.toInt() else 0xFFFFB454.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val r = RectF()
    private val b = RectF()
    private val clip = Path()
    private val fit = Matrix()

    init {
        Ui.init(c)
    }

    private fun text(size: Float, bold: Int, color: Int): Paint =
        Ui.text(when (bold) { 0 -> Ui.medium; 1 -> Ui.semibold; else -> Ui.displaySemibold }, size * k, color)

    private val status = text(26f, 0, dim)
    private val title = text(36f, 2, ink)
    private val big = text(40f, 2, ink)
    private val note = text(26f, 0, ink)
    private val hint = text(24f, 0, dim)
    private val score = text(64f, 2, ink)
    private val team = text(28f, 1, ink)
    private val rowName = text(28f, 1, ink)
    private val rowNum = text(28f, 0, dim)
    private val button = text(26f, 1, ink)

    private val appear = Spring.enter()
    private var last = 0L
    private var leaving = false

    /** What's behind the opened card: the channels showing it, its next airing, its match. Read off this thread. */
    @Volatile private var plan: AlertActs.Plan? = null
    private var focus = 0
    private var picked = 0
    private var top = 0
    private val redraw = Runnable { postInvalidate() }
    /** (Over the init that starts it: under it, it's still null there, and the card stays for good.) */
    private val timeUp = Runnable {
        if (a.changes && !opened) {
            leave()
            AlertActs.watch(app, a, a.channel)
        } else leave()
    }

    init {
        appear.target = 1f
        Thread({
            val p = runCatching { AlertActs.plan(app, alerts) }.getOrNull() ?: return@Thread
            post {
                if (leaving) return@post
                val was = rows()
                val onButtons = focus >= was
                plan = p
                if (onButtons) focus = rows() + (focus - was)
                focus = focus.coerceIn(0, max(0, stops() - 1))
                requestLayout()
                invalidate()
            }
        }, "alert-plan").start()
        focus = 0
        val said = alerts.joinToString(". ") { AlertWords.line(it, System.currentTimeMillis()) + ", " + it.title + (if (it.note.isEmpty()) "" else ", " + it.note) }
        post { LiveSpeech.say(this, said) }
        rest()
    }

    // ---- What's on it

    /** The rows of the opened card: the alerts themselves (several), or the channels showing the one. */
    private fun rows(): Int = if (group) alerts.size else plan?.channels?.size?.takeIf { it > 1 } ?: 0
    private fun buttons(): List<AlertActs.Act> = if (group) emptyList() else AlertActs.acts(app, a, plan)
    private fun stops(): Int = rows() + buttons().size
    private fun shownRows(): Int = min(rows(), MOST_ROWS)
    private fun scored(): Boolean = a.homeScore >= 0 && a.home.isNotEmpty()
    /** Home goes straight there: the match with the goal, the channel it's about to change to. */
    private fun direct(): Boolean = !group && !opened && (a.changes || LiveAlertRules.scored(a.kind) && a.channel >= 0)

    // ---- The remote

    fun takesHome(): Boolean = !opened && !leaving && (group || a.changes || a.channel >= 0 || a.playlist.isNotEmpty() || buttons().any { it != AlertActs.Act.CLOSE })

    fun home() {
        if (!takesHome()) return
        if (direct()) {
            leave()
            AlertActs.watch(app, a, a.channel)
            return
        }
        opened = true
        focus = if (group) 0 else rows()
        requestLayout()
        invalidate()
        rest()
        say()
    }

    /** Whether this button is the card's now. */
    fun takes(code: Int): Boolean = !leaving && (code == KeyEvent.KEYCODE_BACK || (opened || window) && code in OWN)

    fun key(code: Int, down: Boolean, repeat: Int): Boolean {
        if (!takes(code) && down) return false
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down) {
                if (!group) AlertActs.stay(app, a)
                leave()
            }
            return true
        }
        if (ok) {
            if (!down) if (opened) press() else home()
            return true
        }
        if (!down || !opened) return true
        rest()
        val rows = rows()
        val was = focus
        focus = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> if (focus >= rows) (if (rows > 0) picked else focus) else max(0, focus - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (focus < rows) min(max(0, stops() - 1), focus + 1).let { if (it >= rows) min(rows, stops() - 1) else it } else focus
            KeyEvent.KEYCODE_DPAD_LEFT -> if (focus > rows) focus - 1 else focus
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (focus >= rows) min(stops() - 1, focus + 1) else focus
            else -> focus
        }.coerceIn(0, max(0, stops() - 1))
        if (focus < rows) {
            picked = focus
            top = top.coerceIn(focus - MOST_ROWS + 1, focus)
        }
        if (focus != was) {
            invalidate()
            say()
        }
        return true
    }

    private fun press() {
        if (leaving) return
        val rows = rows()
        if (focus < rows) {
            leave()
            if (group) AlertActs.open(app, alerts[focus]) else AlertActs.watch(app, a, plan!!.channels[focus].id)
            return
        }
        val act = buttons().getOrNull(focus - rows) ?: return leave()
        leave()
        AlertActs.run(app, a, act, plan, plan?.channels?.getOrNull(picked)?.id ?: a.channel)
    }

    private fun say() {
        val rows = rows()
        LiveSpeech.say(this, if (focus < rows) (if (group) alerts[focus].title else plan!!.channels[focus].let { LiveSpeech.join(if (it.num > 0) it.num.toString() else "", it.name) })
            else buttons().getOrNull(focus - rows)?.let { AlertActs.name(it, a, plan) }.orEmpty())
    }

    // ---- Coming and going

    /** It goes by itself after a while with nothing pressed; one that changes channel, as its show starts. */
    private fun rest() {
        removeCallbacks(timeUp)
        val stay = if (opened) 30_000L else if (a.changes) max(1000L, a.start - System.currentTimeMillis()) else alerts.maxOf { LiveAlertRules.stays(it) } + (if (group) 4_000L else 0L)
        postDelayed(timeUp, stay)
    }

    fun leave() {
        if (leaving) return
        leaving = true
        removeCallbacks(timeUp)
        appear.target = 0f
        invalidate()
        postDelayed(gone, 260)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(timeUp)
    }

    // ---- Its size

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(((W + EDGE + LEFT) * k).roundToInt(), ((TOP + tall() + UNDER) * k).roundToInt())
    }

    private var words: List<String> = emptyList()

    private fun headTall(): Float = when {
        group -> if (opened) 60f else 104f
        scored() -> 116f
        a.kind == LiveAlert.WORDS && picture() == null -> {
            words = wrap(a.note, note, (W - 2 * PAD) * k, 4)
            (if (a.title.isEmpty()) 0f else 48f) + words.size * 36f + 4
        }
        else -> PIC_H
    }

    private fun tall(): Float {
        var h = PAD + headTall()
        if (opened) {
            if (rows() > 0) h += (if (group) 12f else 64f) + shownRows() * (rowH() + GAP) - GAP
            if (buttons().isNotEmpty()) h += 28f + lines() * (BUTTON_H + 14f) - 14f
            return h + PAD
        }
        if (a.changes) h += 34f
        return h + 58f + 20f
    }

    private fun rowH(): Float = if (group) 88f else 74f

    /** The buttons' places: x, line and width of each. */
    private fun places(): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        var x = 0f
        var line = 0f
        for (act in buttons()) {
            val w = button.measureText(AlertActs.name(act, a, plan)) / k + 60f + (if (act == AlertActs.Act.WATCH || act == AlertActs.Act.PLAY) 34f else 0f)
            if (x > 0 && x + w > W - 2 * PAD) {
                x = 0f
                line++
            }
            out.add(floatArrayOf(x, line, min(w, W - 2 * PAD)))
            x += w + 14f
        }
        return out
    }

    private fun lines(): Int = (places().lastOrNull()?.get(1)?.toInt() ?: -1) + 1

    // ---- Drawn

    override fun onDraw(c: Canvas) {
        val up = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 1 / 60f else min(0.05f, (up - last) / 1000f)
        last = up
        val moving = appear.step(dt)
        val shown = Ui.clamp(appear.value)
        if (shown <= 0f) return
        val layer = if (shown < 1f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * shown).roundToInt()) else -1
        c.translate((LEFT + (1 - shown) * 60f) * k, TOP * k)
        val h = tall()
        r.set(0f, 0f, W * k, h * k)
        val rd = min(36f * round, 56f) * k
        SoftShadow.draw(c, r, rd, 44 * k, 16 * k, 0x80000000.toInt())
        fill.color = ground
        c.drawRoundRect(r, rd, rd, fill)
        behind?.let { LiveGlass.over(c, r, rd, it, th.style, fill.alpha) }
        stroke.strokeWidth = 1.5f * k
        stroke.color = rim
        c.drawRoundRect(r, rd, rd, stroke)
        val now = System.currentTimeMillis()
        if (group) drawGroupHead(c) else if (scored()) drawScore(c) else drawHead(c, now)
        var y = PAD + headTall()
        if (opened) {
            if (rows() > 0) y = drawRows(c, y)
            drawButtons(c, y + 28f)
        } else {
            if (a.changes) {
                val left = Ui.clamp((a.start - now).toFloat() / COUNTDOWN)
                b.set(PAD * k, (y + 22) * k, (W - PAD) * k, (y + 30) * k)
                fill.color = plate
                c.drawRoundRect(b, 4 * k, 4 * k, fill)
                b.right = b.left + b.width() * (1 - left)
                fill.color = ink
                if (b.width() > 4 * k) c.drawRoundRect(b, 4 * k, 4 * k, fill)
                y += 34f
            }
            drawHints(c, y + 20f + 29f)
        }
        if (layer >= 0) c.restoreToCount(layer)
        if (moving || leaving) postInvalidateOnAnimation()
        else if (a.changes && !opened) postInvalidateDelayed(50)
    }

    /** A picture at the left; what it is, the title and a line more beside it. */
    private fun drawHead(c: Canvas, now: Long) {
        val pic = picture()
        val bare = a.kind == LiveAlert.WORDS && pic == null
        if (!bare) drawPicture(c, a, PAD, PAD, PIC_W, PIC_H, 18f)
        val x = (if (bare) PAD else PAD + PIC_W + 28f) * k
        val room = (W - PAD) * k - x
        if (a.kind == LiveAlert.WORDS) {
            var y = if (bare) PAD else PAD + 12f
            if (a.title.isNotEmpty()) {
                Marquee.line(c, a.title, x, (y + 34) * k, room, title, k, true, this)
                y += 48f
            }
            for (l in if (bare) words else wrap(a.note, note, room, 2)) {
                c.drawText(l, x, (y + 28) * k, note)
                y += 36f
            }
            return
        }
        val line = AlertWords.line(a, now)
        val under = if (a.changes) AlertWords.changing(a, now) else a.note
        val head = if (opened) big else title
        val two = if (under.isEmpty()) wrap(a.title, head, room, 2) else emptyList()
        // In the middle of the picture's height, however many lines there are.
        val tall = 34f + (if (two.size > 1) 92f else 46f) + (if (under.isEmpty()) 0f else 38f)
        var y = PAD + (PIC_H - tall) / 2
        Marquee.line(c, line, x, (y + 26) * k, room, status, k, true, this)
        y += 34f
        if (two.size > 1) {
            c.drawText(two[0], x, (y + 36) * k, head)
            c.drawText(two[1], x, (y + 82) * k, head)
            y += 92f
        } else {
            Marquee.line(c, a.title, x, (y + 36) * k, room, head, k, true, this)
            y += 46f
        }
        if (under.isNotEmpty()) Marquee.line(c, under, x, (y + 28) * k, room, note, k, true, this)
    }

    /** A goal, a close game, half-time: the score between the two crests. */
    private fun drawScore(c: Canvas) {
        val left = PAD * k
        val right = (W - PAD) * k
        val clock = AlertWords.clock(a.clock)
        val cw = if (clock.isEmpty()) 0f else status.measureText(clock) + 20 * k
        status.color = if (a.kind == LiveAlert.GOAL) amber else dim
        Marquee.line(c, a.line, left, (PAD + 26) * k, right - left - cw, status, k, true, this)
        status.color = dim
        if (clock.isNotEmpty()) c.drawText(clock, right - cw + 20 * k, (PAD + 26) * k, status)
        val mid = (PAD + 80) * k
        val nums = a.homeScore.toString() + " – " + a.awayScore
        val nw = score.measureText(nums)
        val cx = W * k / 2
        c.drawText(nums, cx - nw / 2, mid + Ui.halfCap(score), score)
        val m = plan?.match
        val crest = 60 * k
        val h = m?.let { LiveMatchArt.crestOn(context, it.homeLogo, ground or 0xFF000000.toInt(), crest.roundToInt(), redraw) }
        val g = m?.let { LiveMatchArt.crestOn(context, it.awayLogo, ground or 0xFF000000.toInt(), crest.roundToInt(), redraw) }
        val lx = left + (if (h != null) crest + 14 * k else 0f)
        val rx = right - (if (g != null) crest + 14 * k else 0f)
        fill.color = 0xFFFFFFFF.toInt()
        if (h != null) c.drawBitmap(h, null, RectF(left, mid - crest / 2, left + crest, mid + crest / 2), fill)
        if (g != null) c.drawBitmap(g, null, RectF(right - crest, mid - crest / 2, right, mid + crest / 2), fill)
        Marquee.line(c, a.home, lx, mid + Ui.halfCap(team), cx - nw / 2 - 20 * k - lx, team, k, true, this)
        val from = cx + nw / 2 + 20 * k
        val tw = min(team.measureText(a.away), rx - from)
        Marquee.line(c, a.away, rx - tw, mid + Ui.halfCap(team), tw + 1, team, k, true, this)
    }

    private fun drawGroupHead(c: Canvas) {
        val room = (W - 2 * PAD) * k
        Marquee.line(c, AlertWords.several(alerts), PAD * k, (PAD + 38) * k, room, big, k, true, this)
        if (!opened) Marquee.line(c, alerts.joinToString("  ·  ") { it.title }, PAD * k, (PAD + 88) * k, room, status, k, true, this)
    }

    private fun drawRows(c: Canvas, from: Float): Float {
        var y = from + (if (group) 12f else 64f)
        if (!group) c.drawText(AlertWords.channels(rows()), PAD * k, (from + 46) * k, status)
        val rh = rowH()
        for (i in top until min(rows(), top + MOST_ROWS)) {
            val on = i == focus
            val inset = if (group) 16f else 0f
            b.set((PAD - inset) * k, y * k, (W - PAD + inset) * k, (y + rh) * k)
            val rd = 20 * k * min(round, 1.6f)
            if (on || !group && i == picked) {
                fill.color = if (on) th.sel.toArgb() else plate
                c.drawRoundRect(b, rd, rd, fill)
            }
            val main = if (on) th.selInk.toArgb() else ink
            val less = if (on) Ui.alpha(th.selInk.toArgb(), 0.72f) else dim
            if (group) {
                val o = alerts[i]
                drawPicture(c, o, PAD, y + 12, 112f, 64f, 10f)
                rowName.color = main
                status.color = less
                val x = (PAD + 136) * k
                val room = (W - PAD) * k - x
                Marquee.line(c, o.title, x, (y + 38) * k, room, rowName, k, on, this)
                Marquee.line(c, AlertWords.where(o), x, (y + 70) * k, room, status, k, on, this)
            } else {
                val ch = plan!!.channels[i]
                val mid = b.centerY()
                rowNum.color = less
                rowName.color = main
                val num = if (ch.num > 0) ch.num.toString() else ""
                c.drawText(num, b.left + 24 * k, mid + Ui.halfCap(rowNum), rowNum)
                val x = b.left + 24 * k + max(84 * k, rowNum.measureText(num) + 22 * k)
                var end = b.right - 26 * k
                if (i == picked) {
                    stroke.color = main
                    stroke.strokeWidth = 3 * k
                    clip.rewind()
                    clip.moveTo(end - 18 * k, mid)
                    clip.lineTo(end - 11 * k, mid + 7 * k)
                    clip.lineTo(end, mid - 7 * k)
                    c.drawPath(clip, stroke)
                }
                end -= 40 * k
                if (ch.country.isNotEmpty()) {
                    rowNum.color = less
                    end -= rowNum.measureText(ch.country)
                    c.drawText(ch.country, end, mid + Ui.halfCap(rowNum), rowNum)
                    end -= 18 * k
                }
                Marquee.line(c, ch.name, x, mid + Ui.halfCap(rowName), end - x, rowName, k, on, this)
            }
            y += rh + GAP
        }
        rowName.color = ink
        rowNum.color = dim
        status.color = dim
        // More above or below: how many the card doesn't show.
        val more = rows() - shownRows()
        if (more > 0 && !group) {
            val t = (top + 1).toString() + "–" + (top + shownRows()) + " / " + rows()
            c.drawText(t, (W - PAD) * k - status.measureText(t), (from + 46) * k, status)
        }
        return y - GAP
    }

    private fun drawButtons(c: Canvas, y: Float) {
        val all = buttons()
        val at = places()
        for (i in all.indices) {
            val on = focus == rows() + i
            val p = at[i]
            b.set((PAD + p[0]) * k, (y + p[1] * (BUTTON_H + 14)) * k, (PAD + p[0] + p[2]) * k, (y + p[1] * (BUTTON_H + 14) + BUTTON_H) * k)
            val rd = min(b.height() / 2, 34 * k * round)
            fill.color = if (on) th.sel.toArgb() else plate
            c.drawRoundRect(b, rd, rd, fill)
            button.color = if (on) th.selInk.toArgb() else ink
            var x = b.left + 30 * k
            if (all[i] == AlertActs.Act.WATCH || all[i] == AlertActs.Act.PLAY) {
                fill.color = button.color
                clip.rewind()
                clip.moveTo(x, b.centerY() - 10 * k)
                clip.lineTo(x + 17 * k, b.centerY())
                clip.lineTo(x, b.centerY() + 10 * k)
                clip.close()
                c.drawPath(clip, fill)
                x += 34 * k
            }
            Marquee.line(c, AlertActs.name(all[i], a, plan), x, b.centerY() + Ui.halfCap(button), b.right - 30 * k - x + 1, button, k, on, this)
        }
        button.color = ink
    }

    /** What Home and Back do with it. */
    private fun drawHints(c: Canvas, y: Float) {
        var x = PAD * k
        stroke.color = dim
        stroke.strokeWidth = 2.6f * k
        val base = y * k
        val mid = base - Ui.halfCap(hint)
        if (takesHome()) {
            val s = 11 * k
            clip.rewind()
            clip.moveTo(x + 2 * k, mid - 1 * k)
            clip.lineTo(x + s + 2 * k, mid - s)
            clip.lineTo(x + 2 * s + 2 * k, mid - 1 * k)
            clip.moveTo(x + 5 * k, mid - 3 * k)
            clip.lineTo(x + 5 * k, mid + s)
            clip.lineTo(x + 2 * s - 1 * k, mid + s)
            clip.lineTo(x + 2 * s - 1 * k, mid - 3 * k)
            c.drawPath(clip, stroke)
            x += 38 * k
            val t = if (window) Ui.tr("OK vai agora", "OK goes now") else AlertWords.homeDoes(a, group)
            c.drawText(t, x, base, hint)
            x += hint.measureText(t) + 40 * k
        }
        clip.rewind()
        clip.moveTo(x + 11 * k, mid - 10 * k)
        clip.lineTo(x + 2 * k, mid)
        clip.lineTo(x + 11 * k, mid + 10 * k)
        c.drawPath(clip, stroke)
        c.drawText(if (a.changes || a.kind == LiveAlert.REMINDER && a.playlist.isEmpty() && a.note.isNotEmpty()) Ui.tr("Voltar fica aqui", "Back stays here") else Ui.tr("Voltar fecha", "Back closes it"), x + 28 * k, base, hint)
    }

    private fun picture(): Bitmap? {
        plan?.bitmap?.let { return it }
        if (a.kind == LiveAlert.WORDS) return null
        val url = a.picture.ifEmpty { plan?.show?.let { LiveArt.of(context, it, redraw) } ?: "" }
        return if (url.isEmpty()) null else LiveLogos.get(context, url, redraw)
    }

    /** `o`'s picture in a box: its match's crests on their colours, the show's picture, its channel's logo, or a sign of what it is. */
    private fun drawPicture(c: Canvas, o: LiveAlert, x: Float, y: Float, w: Float, h: Float, corner: Float) {
        b.set(x * k, y * k, (x + w) * k, (y + h) * k)
        val rd = corner * k * min(round, 1.6f)
        val box = RectF(b)
        val p = plan
        val m = if (o === a) p?.match else p?.matches?.get(o)
        val save = c.save()
        clip.rewind()
        clip.addRoundRect(box, rd, rd, Path.Direction.CW)
        c.clipPath(clip)
        val art = if (o === a) picture() else null
        fill.shader = null
        if (m != null && m.homeLogo.isNotEmpty() && m.awayLogo.isNotEmpty()) {
            fill.color = dark(m.homeColor)
            c.drawRect(box.left, box.top, box.centerX(), box.bottom, fill)
            fill.color = dark(m.awayColor)
            c.drawRect(box.centerX(), box.top, box.right, box.bottom, fill)
            val s = min(h * 0.66f, w * 0.4f) * k
            for (i in 0..1) {
                val crest = LiveMatchArt.crestOn(context, if (i == 0) m.homeLogo else m.awayLogo, if (i == 0) m.homeColor else m.awayColor, s.roundToInt(), redraw) ?: continue
                val cx = box.left + box.width() * (if (i == 0) 0.25f else 0.75f)
                fill.color = 0xFFFFFFFF.toInt()
                c.drawBitmap(crest, null, RectF(cx - s / 2, box.centerY() - s / 2, cx + s / 2, box.centerY() + s / 2), fill)
            }
        } else if (art != null) {
            val s = max(box.width() / art.width, box.height() / art.height)
            fit.setScale(s, s)
            fit.postTranslate(box.centerX() - art.width * s / 2, box.centerY() - art.height * s / 2)
            fill.color = 0xFFFFFFFF.toInt()
            c.drawBitmap(art, fit, fill)
        } else {
            // Its plate is dark in every look: a logo, mostly light, is gone on a light one.
            fill.color = 0xFF27323A.toInt()
            c.drawRect(box, fill)
            val logo = if (o.logo.isEmpty()) null else LiveLogos.get(context, o.logo, redraw)
            if (logo != null) {
                val s = min(box.width() * 0.72f / logo.width, box.height() * 0.62f / logo.height)
                fill.color = 0xFFFFFFFF.toInt()
                c.drawBitmap(logo, null, RectF(box.centerX() - logo.width * s / 2, box.centerY() - logo.height * s / 2, box.centerX() + logo.width * s / 2, box.centerY() + logo.height * s / 2), fill)
            } else drawSign(c, o, box)
        }
        c.restoreToCount(save)
    }

    /** A team's colour, deep enough for its crest. */
    private fun dark(c: Int): Int {
        fun p(shift: Int) = (((c shr shift) and 255) * 0.45f).toInt()
        return 0xFF000000.toInt() or (p(16) shl 16) or (p(8) shl 8) or p(0)
    }

    private fun drawSign(c: Canvas, o: LiveAlert, box: RectF) {
        val u = box.height() / 132f
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = 5 * u
        when (o.kind) {
            LiveAlert.RECORDING -> {
                c.drawCircle(box.centerX(), box.centerY(), 23 * u, stroke)
                fill.color = 0xFFFFFFFF.toInt()
                c.drawCircle(box.centerX(), box.centerY(), 11 * u, fill)
            }
            LiveAlert.SUBSCRIPTION -> {
                c.drawCircle(box.centerX(), box.centerY() - 12 * u, 12 * u, stroke)
                c.drawArc(RectF(box.centerX() - 21 * u, box.centerY() + 8 * u, box.centerX() + 21 * u, box.centerY() + 48 * u), 180f, 180f, false, stroke)
            }
            else -> {
                val t = o.name.ifEmpty { o.title }.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.substring(0, 1).uppercase() }
                val p = text(40f * u / k, 2, 0xFFFFFFFF.toInt())
                c.drawText(t, box.centerX() - p.measureText(t) / 2, box.centerY() + Ui.halfCap(p), p)
            }
        }
    }

    /** `s` in at most `most` lines; the last ends in … when there's more. */
    private fun wrap(s: String, p: Paint, room: Float, most: Int): List<String> {
        val out = ArrayList<String>()
        var line = ""
        val all = s.split(Regex("\\s+")).filter { it.isNotEmpty() }
        for ((i, w) in all.withIndex()) {
            val t = if (line.isEmpty()) w else "$line $w"
            if (p.measureText(t) <= room || line.isEmpty()) {
                line = t
                continue
            }
            if (out.size == most - 1) {
                line = all.subList(i, all.size).joinToString(" ", "$line ")
                break
            }
            out.add(line)
            line = w
        }
        if (line.isNotEmpty()) out.add(line)
        if (out.isNotEmpty() && p.measureText(out.last()) > room)
            out[out.size - 1] = android.text.TextUtils.ellipsize(out.last(), android.text.TextPaint(p), room, android.text.TextUtils.TruncateAt.END).toString()
        return out
    }

    companion object {
        /** The card's width and what's round it (the shadow, the screen's edge), its inner margin. */
        private const val W = 800f
        private const val EDGE = 64f
        private const val TOP = 64f
        private const val LEFT = 70f
        private const val UNDER = 90f
        private const val PAD = 28f
        private const val PIC_W = 232f
        private const val PIC_H = 132f
        private const val GAP = 6f
        private const val BUTTON_H = 68f
        private const val MOST_ROWS = 4
        /** How long before the start a card that changes channel comes. */
        const val COUNTDOWN = 10_000L
        private val OWN = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
    }
}
