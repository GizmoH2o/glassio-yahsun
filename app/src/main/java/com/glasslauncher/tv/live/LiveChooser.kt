package com.glasslauncher.tv.live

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
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager

/**
 * A setting's choices all at once, as tiles with a picture each (a theme picker's): the arrows move between them, OK
 * picks one, Back leaves it as it was. The one in use has a check; the focused one is raised in a white ring.
 */
internal class LiveChooser private constructor(
    c: Context,
    private val title: String?,
    private val labels: Array<String?>,
    private val current: Int,
    private val perRow: Int,
    private val aspect: Float,
    private val picture: Picture?,
    private val picked: Picked,
) : LiveDialog(c) {
    /** Draws choice `i`'s picture in `r` (screen pixels). */
    fun interface Picture {
        fun draw(c: Canvas, r: RectF, i: Int)
    }

    fun interface Picked {
        fun picked(i: Int)
    }

    /** A line under each choice saying what it does (null: none). */
    private var details: Array<String?>? = null
    /** The colors: Live TV's style, or the home screen settings' (white glass focus on smoked black). */
    /** In Live TV's own style: its page ground, not the two colours below. */
    private var own = true
    private var bgTop = LiveTheme.bgTop
    private var bgBottom = LiveTheme.bg
    private var tile = LiveTheme.tile
    private var ink = LiveTheme.ink
    private var surface = LiveTheme.surface
    private var round = LiveTheme.round
    private var rim = LiveTheme.rim != 0
    private var focus = Math.max(0, Math.min(labels.size - 1, current))
    private val page: Page = Page(c)

    /** The home screen settings' look: smoked black, a white focus with dark text. */
    private fun glass() {
        own = false
        bgTop = 0xFF1A1E27.toInt()
        bgBottom = 0xFF06070A.toInt()
        tile = 0xFFF5F5F7.toInt()
        ink = 0xFF1C1C1E.toInt()
        surface = 0x1FFFFFFF
        round = 1f
        rim = false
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
        LiveSpeech.say(page, title + ", " + labels[focus])
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down && !e.isCanceled) dismiss()
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (!down) return true
        val n = labels.size
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (focus % perRow > 0) focus--
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (focus % perRow < perRow - 1 && focus + 1 < n) focus++
            KeyEvent.KEYCODE_DPAD_UP -> if (focus - perRow >= 0) focus -= perRow
            KeyEvent.KEYCODE_DPAD_DOWN -> focus = Math.min(n - 1, focus + perRow)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.repeatCount == 0) {
                    dismiss()
                    picked.picked(focus)
                }
                return true
            }
            else -> return true
        }
        LiveSpeech.say(page, labels[focus])
        page.invalidate()
        return true
    }

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Page(c: Context) : View(c) {
        private val appear = Spring.enter()
        private val at = Spring.select()
        private val scroll = Spring.scroll()
        private val r = RectF()
        private val clip = Path()
        private val fit = TextPaint()
        private var fill: Paint? = null
        private lateinit var ring: Paint
        private lateinit var heading: Paint
        private lateinit var label: Paint
        private lateinit var labelOn: Paint
        private lateinit var word: Paint
        private lateinit var detail: Paint
        private var bgPaint: Paint? = null
        private var bgH = 0
        private var k = 0f
        private var last = 0L

        init {
            appear.target = 1f
            at.snap(focus.toFloat())
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            ring = Paint(Paint.ANTI_ALIAS_FLAG)
            ring.style = Paint.Style.STROKE
            heading = Ui.text(Ui.displaySemibold, 46 * k, 0xFFF5F5F7.toInt())
            label = Ui.text(Ui.medium, 26 * k, 0xB3FFFFFF.toInt())
            label.textAlign = Paint.Align.CENTER
            labelOn = Ui.text(Ui.semibold, 26 * k, 0xFFF5F5F7.toInt())
            labelOn.textAlign = Paint.Align.CENTER
            word = Ui.text(Ui.semibold, 32 * k, 0xF2FFFFFF.toInt())
            word.textAlign = Paint.Align.CENTER
            detail = Ui.text(Ui.regular, 22 * k, 0x99FFFFFF.toInt())
            detail.textAlign = Paint.Align.CENTER
        }

        /** `text` centered at cx from y, wrapped at a space to two lines in `width`. */
        private fun drawDetail(c: Canvas, text: String, cx: Float, y: Float, width: Float) {
            fit.set(detail)
            if (detail.measureText(text) <= width) {
                c.drawText(text, cx, y + Ui.halfCap(detail), detail)
                return
            }
            val cut = detail.breakText(text, true, width, null)
            var space = text.lastIndexOf(' ', cut)
            if (space <= 0) space = cut
            c.drawText(text.substring(0, space).jtrim(), cx, y + Ui.halfCap(detail), detail)
            val rest = TextUtils.ellipsize(text.substring(space).jtrim(), fit, width, TextUtils.TruncateAt.END).toString()
            c.drawText(rest, cx, y + 30 * k + Ui.halfCap(detail), detail)
        }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            val up = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (up - last) / 1000f)
            last = up
            // The tiles as big as fit: across the width, and two rows on the screen at most (more scroll; then the grid in
            // the middle).
            val row = focus / perRow
            val rows = (labels.size + perRow - 1) / perRow
            val room = 1080 - TOP - 40
            var tw = (1920 - 2 * PAGE_X - (perRow - 1) * GAP) / perRow
            val labelRoom = if (picture == null) 0f else LABEL + (if (details != null) 64 else 0)
            tw = Math.min(tw, (room / Math.min(rows, 2) - labelRoom - GAP) * aspect)
            val th = tw / aspect
            val step = th + labelRoom + GAP
            val x0 = (1920 - perRow * tw - (perRow - 1) * GAP) / 2
            scroll.target = Math.max(0f, Math.min(row * step - (room - step) / 2, rows * step - room))
            val moving = appear.step(dt) or at.step(dt) or scroll.step(dt)
            at.target = focus.toFloat()
            val a = Ui.clamp(appear.value)
            var bg = bgPaint
            if (bg == null || bgH != height) {
                bg = Paint()
                bg.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), bgTop, bgBottom, Shader.TileMode.CLAMP)
                bgPaint = bg
                bgH = height
            }
            bg.alpha = Math.round(255 * a)
            if (own && LiveTheme.hasGround()) LiveTheme.background(c, width, height, a)
            else c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
            c.save()
            c.translate(0f, (1 - a) * 40 * k)
            c.drawText(title!!, x0 * k, 150 * k, heading)
            c.save()
            c.clipRect(0f, (TOP - 30) * k, width.toFloat(), height.toFloat())
            val details = details
            for (i in labels.indices) {
                val x = x0 + (i % perRow) * (tw + GAP)
                val y = TOP + (i / perRow) * step - scroll.value
                if (y > 1080 || y + step < TOP - 40) continue
                val on = i == focus
                val grow = if (on) 8f else 0f
                r.set((x - grow) * k, (y - grow) * k, (x + tw + grow) * k, (y + th + grow) * k)
                c.save()
                fill.color = if (picture == null) (if (on) tile else surface or 0x14000000) else 0xFF1C1C1E.toInt()
                c.drawRoundRect(r, 16 * k * round, 16 * k * round, fill)
                clip.reset()       // the picture inside the tile's rounded corners
                clip.addRoundRect(r, 16 * k * round, 16 * k * round, Path.Direction.CW)
                c.clipPath(clip)
                if (picture != null) {
                    picture.draw(c, r, i)
                } else {        // words: the name in the tile, in the focus' ink on it
                    word.color = if (on) ink else 0xF2FFFFFF.toInt()
                    fit.set(word)
                    val w = TextUtils.ellipsize(labels[i], fit, r.width() - 24 * k, TextUtils.TruncateAt.END).toString()
                    val said = details != null && i < details.size && details[i] != null && !details[i]!!.isEmpty()
                    c.drawText(w, r.centerX(), r.centerY() + Ui.halfCap(word) - (if (said) 22 * k else 0f), word)
                    if (said) {     // what it does, under its name (two lines at most)
                        detail.color = if (on) Ui.alpha(ink, 0.75f) else 0x99FFFFFF.toInt()
                        drawDetail(c, details!![i]!!, r.centerX(), r.centerY() + 26 * k, r.width() - 36 * k)
                    }
                }
                c.restore()
                if (!on && rim) {       // glass: the light edge
                    ring.strokeWidth = 1.5f * k
                    LiveTheme.drawRim(c, r, 16 * k * round, ring)
                }
                if (on && picture != null) {
                    ring.color = tile        // the focus around the picture, in the style's color
                    ring.strokeWidth = 5 * k
                    c.drawRoundRect(r, (16 * round + 2) * k, (16 * round + 2) * k, ring)
                }
                if (i == current) {     // the one in use: a check at the corner
                    val cx = r.right - 26 * k
                    val cy = r.top + 26 * k
                    val onLight = on && picture == null      // on the focus: the check in its ink, to show on a white one
                    fill.color = if (onLight) ink else 0xFFF5F5F7.toInt()
                    c.drawCircle(cx, cy, 18 * k, fill)
                    Symbols.draw(context, c, "check", cx, cy, 22 * k, if (onLight) tile else 0xFF1C1C1E.toInt())
                }
                if (picture == null) continue      // the name is in the tile
                val p = if (on) labelOn else label
                fit.set(p)
                val text = TextUtils.ellipsize(labels[i], fit, tw * k, TextUtils.TruncateAt.END).toString()
                c.drawText(text, (x + tw / 2) * k, (y + th + 42) * k, p)
                if (details != null && i < details.size && details[i] != null) {     // two lines at most
                    detail.color = 0x99FFFFFF.toInt()
                    drawDetail(c, details[i]!!, (x + tw / 2) * k, (y + th + 70) * k, tw * k)
                }
            }
            c.restore()
            c.restore()
            if (moving) postInvalidateOnAnimation() else last = 0
        }
    }

    companion object {
        private const val PAGE_X = 120f
        private const val TOP = 230f
        private const val GAP = 32f
        private const val LABEL = 58f

        /** Choices that are words (no picture): each tile holds its name, five or fewer across. */
        @JvmStatic
        fun showWords(c: Context, title: String?, labels: Array<String?>, current: Int, picked: Picked) {
            showWords(c, title, labels, null, current, false, picked)
        }

        /** Words with a line each saying what it does; `glass`: the home screen settings' look. */
        @JvmStatic
        fun showWords(c: Context, title: String?, labels: Array<String?>, details: Array<String?>?, current: Int, glass: Boolean, picked: Picked) {
            val across = Math.min(if (details != null) 4 else 5, Math.max(2, if (labels.size <= 4) labels.size else (labels.size + 1) / 2))
            val ch = LiveChooser(c, title, labels, current, across, if (details != null) 2.1f else 3.2f, null, picked)
            ch.details = details
            if (glass) ch.glass()
            ch.show()
        }

        /** Pictures with a line each, in the home screen settings' look. */
        @JvmStatic
        fun showGlass(c: Context, title: String?, labels: Array<String?>, details: Array<String?>?, current: Int, perRow: Int, aspect: Float,
                      picture: Picture?, picked: Picked) {
            val ch = LiveChooser(c, title, labels, current, perRow, aspect, picture, picked)
            ch.details = details
            ch.glass()
            ch.show()
        }

        /** Pictures with a line each saying what they are. */
        @JvmStatic
        fun show(c: Context, title: String?, labels: Array<String?>, details: Array<String?>?, current: Int, perRow: Int, aspect: Float, picture: Picture?, picked: Picked) {
            val ch = LiveChooser(c, title, labels, current, perRow, aspect, picture, picked)
            ch.details = details
            ch.show()
        }

        /** Shows the choices; `aspect` is each picture's width over its height. */
        @JvmStatic
        fun show(c: Context, title: String?, labels: Array<String?>, current: Int, perRow: Int, aspect: Float, picture: Picture?, picked: Picked) {
            LiveChooser(c, title, labels, current, perRow, aspect, picture, picked).show()
        }
    }
}
