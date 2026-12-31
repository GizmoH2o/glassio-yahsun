package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader

/**
 * What's selected in Live TV, as the design draws it: its plate (one colour or two), an outline round it, light or a
 * shadow under it, a bar at its edge or a line at its foot. One place, so it is the same on every page.
 */
internal object LiveFocus {
    private val pen: Paint by lazy { Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG) }
    private val line: Paint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE } }
    private val box: RectF by lazy { RectF() }

    /** The plate behind the words on it (LiveTheme.ink), `a` of the way in. `k`: px for one of 1920; `shadow`: this place lifts it, in a design that does. */
    @JvmStatic
    @JvmOverloads
    fun plate(c: Canvas, r: RectF, round: Float, k: Float, a: Float = 1f, shadow: Boolean = false) {
        if (a <= 0f || r.isEmpty) return
        val t = LiveTheme
        when {
            t.glow != 0 -> SoftShadow.draw(c, r, round, 34 * k, 0f, Ui.alpha(t.glow, a))
            t.shadow == LiveLook.SOFT -> if (shadow) SoftShadow.draw(c, r, round, 26 * k, 10 * k, Ui.alpha(0x80000000.toInt(), a))
            t.shadow == LiveLook.HARD -> {
                pen.shader = null
                pen.color = Ui.alpha(0x73140A3C, a)
                c.drawRoundRect(r.left, r.top + 9 * k, r.right, r.bottom + 9 * k, round, round, pen)
            }
        }
        val from = Ui.alpha(t.tile, a)
        pen.color = from
        pen.shader = if (t.tile2 == 0) null
            else if (t.tileDown) LinearGradient(0f, r.top, 0f, r.bottom, from, Ui.alpha(t.tile2, a), Shader.TileMode.CLAMP)
            else LinearGradient(r.left, 0f, r.right, 0f, from, Ui.alpha(t.tile2, a), Shader.TileMode.CLAMP)
        if (t.tile2 != 0) pen.color = 0xFF000000.toInt()
        c.drawRoundRect(r, round, round, pen)
        pen.shader = null
        if (t.bar != 0 || t.underline != 0) {
            c.save()
            // Inside the plate, its corners too.
            if (round > 1f) { path.rewind(); path.addRoundRect(r, round, round, android.graphics.Path.Direction.CW); c.clipPath(path) }
            if (t.bar != 0) {
                pen.color = Ui.alpha(t.bar, a)
                c.drawRect(r.left, r.top, r.left + t.barW * k, r.bottom, pen)
            }
            if (t.underline != 0) {
                pen.color = Ui.alpha(t.underline, a)
                c.drawRect(r.left, r.bottom - 6 * k, r.right, r.bottom, pen)
            }
            c.restore()
        }
        if (t.ring != 0) outline(c, r, round, t.ringW * k, Ui.alpha(t.ring, a))
    }

    private val path: android.graphics.Path by lazy { android.graphics.Path() }

    /** The same on a round button. */
    @JvmStatic
    @JvmOverloads
    fun circle(c: Canvas, x: Float, y: Float, rad: Float, k: Float, a: Float = 1f, shadow: Boolean = false) {
        val own = RectF(x - rad, y - rad, x + rad, y + rad)
        plate(c, own, rad, k, a, shadow)
    }

    /** Round a picture, `w` thick: nothing over it, the design's outline or the colour of what's selected. */
    @JvmStatic
    @JvmOverloads
    fun frame(c: Canvas, r: RectF, round: Float, w: Float, a: Float = 1f) = outline(c, r, round, w, Ui.alpha(LiveTheme.edgeOn(), a))

    /** Straight outside `r`. */
    private fun outline(c: Canvas, r: RectF, round: Float, w: Float, color: Int) {
        line.color = color
        line.strokeWidth = w
        box.set(r)
        box.inset(-w / 2, -w / 2)
        val rr = if (round <= 0f) 0f else round + w / 2
        c.drawRoundRect(box, rr, rr, line)
    }
}
