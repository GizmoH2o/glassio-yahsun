package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View

/**
 * Over the credits: the next episode on the whole screen, its picture, name and story, while the credits go on in a small
 * picture at the top right (a hole in this, the video behind it: VodPlayer.small). The same page asks "Are you still
 * watching?", and offers a collection's next title. ◀ ▶ go between its buttons, OK presses one, Back is the last.
 */
internal class VodUpNext(private val view: View) {
    class About(@JvmField val headline: String, @JvmField val title: String, @JvmField val meta: String, @JvmField val story: String,
        /** The first plays; Back is the last. */ @JvmField val buttons: List<String>, /** Its logo in place of the title, once it's here. */ @JvmField val lettered: Boolean = false)

    private var about: About? = null
    private var left = -1
    private var acts: List<() -> Unit> = emptyList()
    /** Under the buttons: when it plays by itself, or that it doesn't. */
    private var foot = ""
    private var logo: Bitmap? = null
    private var logoDark = false
    private val white = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
    private var focus = 0
    private var pressed = false
    /** Behind it all: the next one's, else the series'. */
    var picture: Bitmap? = null
        set(b) {
            field = b
            pictureIn = 0f
            view.invalidate()
        }
    private var pictureIn = 0f
    private val appear = Spring.enter()

    private var k = 0f
    private val r = RectF()
    private val hole = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private lateinit var head: Paint
    private lateinit var title: TextPaint
    private lateinit var meta: Paint
    private lateinit var story: TextPaint
    private lateinit var button: Paint
    private lateinit var foots: Paint
    private lateinit var side: Shader
    private lateinit var under: Shader
    private var titleLines: StaticLayout? = null
    private var storyLines: StaticLayout? = null

    fun showing(): Boolean = about != null

    /** `left`: the seconds after its first line, -1 for none. */
    fun show(a: About, left: Int, acts: List<() -> Unit>) {
        about = a
        this.left = left
        this.acts = acts
        foot = ""
        logo = null
        focus = 0
        pressed = false
        picture = null
        titleLines = null
        storyLines = null
        appear.snap(0f)
        appear.target = 1f
        LiveSpeech.say(view, a.headline + (if (left < 0) "" else left) + ". " + a.title)
        view.invalidate()
    }

    fun left(seconds: Int) {
        if (about == null || seconds == left) return
        left = seconds
        view.invalidate()
    }

    fun foot(t: String) {
        if (about == null || t == foot) return
        foot = t
        view.invalidate()
    }

    fun logo(b: Bitmap, dark: Boolean) {
        logo = b
        logoDark = dark
        view.invalidate()
    }

    fun hide() {
        if (about == null) return
        about = null
        picture = null
        view.invalidate()
    }

    fun back() = act(acts.size - 1)

    /** (What's between the first and the last leaves the page up: something is chosen over it.) */
    private fun act(i: Int) {
        val run = acts.getOrNull(i) ?: return
        if (i == 0 || i == acts.size - 1) hide()
        run()
    }

    /** A key while it shows; false for the ones that aren't its own. A press that began on it ends on it. */
    fun key(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && pressed) {
            if (!down) pressed = false
            return true
        }
        val a = about ?: return false
        if (ok) {
            if (down && e.repeatCount == 0) {
                pressed = true
                act(focus)
            }
            return true
        }
        if (code !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) return false
        val to = (if (code == KeyEvent.KEYCODE_DPAD_LEFT) focus - 1 else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) focus + 1 else focus).coerceIn(a.buttons.indices)
        if (down && to != focus) {
            focus = to
            LiveSpeech.say(view, a.buttons[to])
            view.invalidate()
        }
        return true
    }

    private fun size(k: Float) {
        this.k = k
        head = Ui.text(Ui.semibold, 30 * k, WHITE)
        title = TextPaint(Ui.text(Ui.displaySemibold, 84 * k, WHITE))
        title.letterSpacing = -0.01f
        meta = Ui.text(Ui.medium, 30 * k, SOFT)
        story = TextPaint(Ui.text(Ui.regular, 30 * k, WHITE))
        button = Ui.text(Ui.semibold, 30 * k, WHITE)
        foots = Ui.text(Ui.medium, 28 * k, WHITE)
        side = LinearGradient(0f, 0f, 1500 * k, 0f, intArrayOf(0xF2000000.toInt(), 0xCC000000.toInt(), 0), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
        under = LinearGradient(0f, 600 * k, 0f, 1080 * k, 0, 0xA6000000.toInt(), Shader.TileMode.CLAMP)
        titleLines = null
        storyLines = null
    }

    private fun lines(t: String, p: TextPaint, most: Int, gap: Float): StaticLayout =
        StaticLayout.Builder.obtain(t, 0, t.length, p, Math.round(WORDS * k)).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, gap).setIncludePad(false).setMaxLines(most).setEllipsize(TextUtils.TruncateAt.END).build()

    /** True while something of it moves. `back`: the series' picture, until the episode's own has come. */
    fun draw(c: Canvas, k: Float, dt: Float, back: Bitmap?): Boolean {
        val a = about ?: return false
        if (k != this.k) size(k)
        val moving = appear.step(dt)
        val w = c.width.toFloat()
        val h = c.height.toFloat()
        val v = place()
        r.set(v[0] * k, v[1] * k, v[2] * k, v[3] * k)
        val round = LiveTheme.rowRound(k, 24f)
        hole.rewind()
        hole.addRoundRect(r, round, round, Path.Direction.CW)
        c.save()
        c.clipOutPath(hole)
        c.drawColor(0xFF000000.toInt())
        val own = picture
        if (own != null) pictureIn = if (Spring.still) 1f else minOf(1f, pictureIn + dt / 0.35f)
        val come = Ui.clamp(appear.value)
        if (back != null && (own == null || pictureIn < 1f)) cover(c, back, w, h, come)
        if (own != null) cover(c, own, w, h, come * pictureIn)
        fill.color = -1
        fill.shader = side
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = under
        c.drawRect(0f, 600 * k, w, h, fill)
        fill.shader = null
        c.restore()
        LiveTheme.rim(c, r, round, 1.5f * k)

        val save = if (come < 0.995f) c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * come)) else c.save()
        c.translate(0f, (1 - come) * 40 * k)
        val x = LiveTheme.edge() * k
        // From the buttons up.
        val bt = (1080 - (if (foot.isEmpty()) 96 else 128) - BUTTON) * k
        if (foot.isNotEmpty()) Marquee.line(c, foot, x, bt + (BUTTON + 54) * k, WORDS * k, foots, k, true, view)
        var bx = x
        for (i in a.buttons.indices) {
            val t = a.buttons[i]
            val lead = if (i == 0) 46 * k else 0f
            val bw = button.measureText(t) + 72 * k + lead
            r.set(bx, bt, bx + bw, bt + BUTTON * k)
            val br = LiveTheme.button(r.height(), LiveTheme.panelRound(16 * k))
            val on = i == focus
            if (on) SoftShadow.draw(c, r, br, 24 * k, 8 * k, 0x80000000.toInt())
            if (on) LiveFocus.plate(c, r, br, k)
            else {
                fill.color = 0xF04A4A4F.toInt()
                c.drawRoundRect(r, br, br, fill)
            }
            button.color = if (on) LiveTheme.ink else WHITE
            if (i == 0) Symbols.draw(view.context, c, "play", bx + 48 * k, r.centerY(), 32 * k, button.color)
            c.drawText(t, bx + 36 * k + lead, r.centerY() + Ui.halfCap(button), button)
            bx += bw + 16 * k
        }
        var y = bt - 40 * k
        if (a.story.isNotBlank()) {
            val l = storyLines ?: lines(a.story, story, 3, 1.2f).also { storyLines = it }
            y -= l.height
            at(c, l, x, y)
            y -= 24 * k
        }
        if (a.meta.isNotEmpty()) {
            Marquee.line(c, a.meta, x, y - 6 * k, WORDS * k, meta, k, true, view)
            y -= 56 * k
        }
        val b = logo
        if (a.lettered && b != null) {
            val z = minOf(620 * k / b.width, 150 * k / b.height)
            y -= 14 * k
            r.set(x, y - b.height * z, x + b.width * z, y)
            fill.color = -1
            fill.colorFilter = if (logoDark) white else null
            c.drawBitmap(b, null, r, fill)
            fill.colorFilter = null
            y = r.top - 14 * k
        } else {
            val l = titleLines ?: lines(a.title, title, 2, 1f).also { titleLines = it }
            y -= l.height
            at(c, l, x, y)
        }
        Marquee.line(c, a.headline + if (left < 0) "" else "$left s", x, y - 24 * k, WORDS * k, head, k, true, view)
        c.restoreToCount(save)
        return moving || own != null && pictureIn < 1f
    }

    private fun at(c: Canvas, l: StaticLayout, x: Float, y: Float) {
        c.save()
        c.translate(x, y)
        l.draw(c)
        c.restore()
    }

    private fun cover(c: Canvas, b: Bitmap, w: Float, h: Float, a: Float) {
        val z = maxOf(w / b.width, h / b.height)
        r.set((w - b.width * z) / 2, (h - b.height * z) / 2, (w + b.width * z) / 2, (h + b.height * z) / 2)
        fill.shader = null
        fill.color = Ui.alpha(-1, a)
        c.drawBitmap(b, null, r, fill)
        val v = place()
        r.set(v[0] * k, v[1] * k, v[2] * k, v[3] * k)
    }

    companion object {
        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xFFD2D2D7.toInt()
        private const val WORDS = 900f
        private const val BUTTON = 88f

        /** Where the credits go on, in a 1920 × 1080 space: left, top, right, bottom. */
        fun place(): FloatArray = floatArrayOf(LiveTheme.right() - 560, 64f, LiveTheme.right(), 379f)
    }
}
