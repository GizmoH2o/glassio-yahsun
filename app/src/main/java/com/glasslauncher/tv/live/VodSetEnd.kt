package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View

/**
 * After a collection's last title: that it's all of it, its posters with the ones watched ticked, and what now. ◀ ▶ go
 * between the buttons, OK presses one, Back is the first (Done). Nothing begins by itself from here.
 */
internal class VodSetEnd(private val view: View) {
    /** One poster: `watched`, or `missing` from the provider's library. */
    class Poster(@JvmField val name: String, @JvmField val url: String, @JvmField val watched: Boolean, @JvmField val missing: Boolean)
    class Choice(@JvmField val name: String, @JvmField val run: () -> Unit)

    private var title = ""
    private var line = ""
    private var posters: List<Poster> = emptyList()
    private var more = 0
    private var choices: List<Choice> = emptyList()
    private var focus = 0
    private var pressed = false
    private val appear = Spring.enter()

    private var k = 0f
    private val r = RectF()
    private val clip = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private lateinit var head: Paint
    private lateinit var sub: Paint
    private lateinit var label: Paint
    private lateinit var button: Paint

    fun showing(): Boolean = choices.isNotEmpty()

    fun show(title: String, line: String, posters: List<Poster>, choices: List<Choice>) {
        this.title = title
        this.line = line
        this.posters = if (posters.size > MOST) posters.take(MOST) else posters
        more = posters.size - this.posters.size
        this.choices = choices
        focus = 0
        appear.snap(0f)
        appear.target = 1f
        LiveSpeech.say(view, "$title. $line " + choices[0].name)
        view.invalidate()
    }

    fun hide() {
        if (!showing()) return
        choices = emptyList()
        view.invalidate()
    }

    fun back() = act(0)

    private fun act(i: Int) {
        val c = choices.getOrNull(i) ?: return
        hide()
        c.run()
    }

    fun key(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        val ok = e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER || e.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && pressed) {
            if (!down) pressed = false
            return true
        }
        if (!showing()) return false
        if (ok) {
            if (down && e.repeatCount == 0) {
                pressed = true
                act(focus)
            }
            return true
        }
        if (e.keyCode !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) return false
        val by = if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else if (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else 0
        val to = (focus + by).coerceIn(choices.indices)
        if (down && to != focus) {
            focus = to
            LiveSpeech.say(view, choices[to].name)
            view.invalidate()
        }
        return true
    }

    private fun size(k: Float) {
        this.k = k
        head = Ui.text(Ui.displaySemibold, 76 * k, WHITE)
        head.letterSpacing = -0.01f
        sub = Ui.text(Ui.medium, 32 * k, SOFT)
        label = Ui.text(Ui.semibold, 24 * k, WHITE)
        button = Ui.text(Ui.semibold, 30 * k, WHITE)
        for (p in arrayOf(head, sub, label)) p.textAlign = Paint.Align.CENTER
    }

    /** True while something of it moves. `back`: the last one's picture, behind it all. */
    fun draw(c: Canvas, k: Float, dt: Float, back: Bitmap?): Boolean {
        if (!showing()) return false
        if (k != this.k) size(k)
        val moving = appear.step(dt)
        val come = Ui.clamp(appear.value)
        val w = c.width.toFloat()
        val h = c.height.toFloat()
        c.drawColor(Ui.alpha(0xFF0B0B0D.toInt(), come))
        if (back != null) {
            val z = maxOf(w / back.width, h / back.height)
            r.set((w - back.width * z) / 2, (h - back.height * z) / 2, (w + back.width * z) / 2, (h + back.height * z) / 2)
            fill.color = Ui.alpha(-1, 0.16f * come)
            c.drawBitmap(back, null, r, fill)
        }
        val save = if (come < 0.995f) c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * come)) else c.save()
        c.translate(0f, (1 - come) * 40 * k)
        val room = (LiveTheme.right() - LiveTheme.edge()) * k
        Marquee.line(c, title, w / 2, 264 * k, room, head, k, true, view)
        Marquee.line(c, line, w / 2, 330 * k, room, sub, k, true, view)
        drawPosters(c, w)
        drawButtons(c, w)
        c.restoreToCount(save)
        return moving
    }

    private fun drawPosters(c: Canvas, w: Float) {
        val n = posters.size
        val wide = minOf(190f, (LiveTheme.right() - LiveTheme.edge() + GAP) / n - GAP)
        var x = 960 - (n * (wide + GAP) - GAP) / 2
        val round = LiveTheme.rowRound(k, 20f)
        for ((i, p) in posters.withIndex()) {
            r.set(x * k, TOP * k, (x + wide) * k, (TOP + wide * 1.5f) * k)
            c.save()
            clip.rewind()
            clip.addRoundRect(r, round, round, Path.Direction.CW)
            c.clipPath(clip)
            c.drawColor(0xFF26262A.toInt())
            val b = LiveLogos.get(view.context, p.url.ifEmpty { null }) { view.postInvalidate() }
            if (b == null) VodSetWords.lettering(c, p.name, r, label, SOFT, k)
            else {
                val z = maxOf(r.width() / b.width, r.height() / b.height)
                val cx = r.centerX()
                val cy = r.centerY()
                r.set(cx - b.width * z / 2, cy - b.height * z / 2, cx + b.width * z / 2, cy + b.height * z / 2)
                fill.color = -1
                c.drawBitmap(b, null, r, fill)
                r.set(x * k, TOP * k, (x + wide) * k, (TOP + wide * 1.5f) * k)
            }
            if (p.missing) c.drawColor(0xA60B0B0D.toInt())
            if (p.watched) {
                fill.color = 0xCC000000.toInt()
                c.drawCircle(r.right - 34 * k, r.top + 34 * k, 22 * k, fill)
                Symbols.draw(view.context, c, "check", r.right - 34 * k, r.top + 34 * k, 26 * k, -1)
            }
            c.restore()
            val said = if (i == n - 1 && more > 0) "+$more" else if (p.missing) Ui.tr("Fora do catálogo", "Not on demand") else if (p.watched) Ui.tr("Visto", "Watched") else ""
            label.color = if (p.missing) SOFT else WHITE
            Marquee.line(c, said, r.centerX(), r.bottom + 40 * k, (wide + GAP * 0.8f) * k, label, k, false)
            x += wide + GAP
        }
    }

    private fun drawButtons(c: Canvas, w: Float) {
        // (A long name in one of them is cut: the three stay on the screen.)
        val most = 700 * k
        val names = choices.map { t -> TextCut.fit(t.name, button, most) }
        val wides = names.map { button.measureText(it) + 80 * k }
        var x = (w - wides.sum() - 16 * k * (names.size - 1)) / 2
        for (i in names.indices) {
            r.set(x, 836 * k, x + wides[i], 924 * k)
            val br = LiveTheme.button(r.height(), LiveTheme.panelRound(16 * k))
            val on = i == focus
            if (on) SoftShadow.draw(c, r, br, 24 * k, 8 * k, 0x80000000.toInt())
            if (on) LiveFocus.plate(c, r, br, k)
            else {
                fill.color = 0xF04A4A4F.toInt()
                c.drawRoundRect(r, br, br, fill)
            }
            button.color = if (on) LiveTheme.ink else WHITE
            c.drawText(names[i], x + 40 * k, r.centerY() + Ui.halfCap(button), button)
            x += wides[i] + 16 * k
        }
    }

    private object TextCut {
        fun fit(s: String, p: Paint, room: Float): String = if (p.measureText(s) <= room) s else s.take(p.breakText(s, true, room - p.measureText("…"), null)).trimEnd() + "…"
    }

    companion object {
        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xFFD2D2D7.toInt()
        private const val TOP = 408f
        private const val GAP = 36f
        private const val MOST = 9
    }
}
