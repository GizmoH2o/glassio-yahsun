package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min

/**
 * The live player's colours over the picture, for the look and the design on: its words, what they stand on, its plates
 * and what's selected, the line. The light look is light here too (a light fade, dark words), where everything else over
 * a video is dark. Read as the player is sized, which is again whenever the look changes.
 */
internal class PlayerLook private constructor(
    /** Words, and quieter ones. */
    @JvmField val ink: Int, @JvmField val soft: Int,
    /** The words' own shadow (0: none). */
    @JvmField val shadow: Int,
    /** What's selected, and the words on it. */
    @JvmField val focus: Int, @JvmField val focusInk: Int,
    /** The line: all of it, what's behind but out of reach, what's been. */
    @JvmField val track: Int, @JvmField val faint: Int, @JvmField val fill: Int,
    /** A panel, and a button of its own colour with that edge (0: the glass the other players' buttons are). */
    @JvmField val sheet: Int, @JvmField val sheetEdge: Int,
    @JvmField val plate: Int, @JvmField val edge: Int,
    /** What's under it all: its colours down the screen, and where (of its height). */
    private val ground: IntArray, private val at: FloatArray) {

    @JvmField val light: Boolean = shadow == 0

    /** LIVE's. */
    fun live(): Int = LiveTheme.live()

    /** Round a picture that's selected. */
    @JvmField val focusEdge: Int = if (LiveTheme.overLight) focus else LiveTheme.edgeOn()

    /** What's selected: the design's, or the light player's dark plate. */
    fun focusPlate(c: Canvas, r: RectF, round: Float, k: Float, a: Float = 1f, shadow: Boolean = false) {
        if (!light) return LiveFocus.plate(c, r, round, k, a, shadow)
        pen.style = Paint.Style.FILL
        pen.color = Ui.alpha(focus, a)
        c.drawRoundRect(r, round, round, pen)
        pen.style = Paint.Style.STROKE
    }

    /** The fade behind the words, `lift` px higher (larger text stands higher). */
    fun shade(h: Float, lift: Float): Shader = LinearGradient(0f, -lift, 0f, h - lift,
        ground, at, Shader.TileMode.CLAMP)

    /** What the fade ends in. */
    fun under(): Int = ground.last() or 0xFF000000.toInt()

    /** A button, or a card without a picture, at rest. */
    fun plate(c: Canvas, r: RectF, round: Float, k: Float, p: Paint) {
        if (plate == 0) {      // as on demand's: solid enough to read over any picture
            p.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
            LiveGlass.card(c, r, round, p)
            p.color = 0x1FFFFFFF
            c.drawRoundRect(r, round, round, p)
            LiveTheme.rim(c, r, round, 1.5f * k)
            return
        }
        p.color = plate
        c.drawRoundRect(r, round, round, p)
        if (edge != 0) outline(c, r, round, edge, 2 * k)
    }

    fun outline(c: Canvas, r: RectF, round: Float, color: Int, width: Float) {
        pen.color = color
        pen.strokeWidth = width
        c.drawRoundRect(r, round, round, pen)
    }

    /** `p` for words straight over the fade. */
    fun over(p: Paint, blur: Float): Paint {
        if (shadow != 0) p.setShadowLayer(blur, 0f, blur / 3.5f, shadow)
        return p
    }

    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }

    companion object {
        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val DARK = 0xFF16181B.toInt()

        /** For the look on now; inside [LiveTheme.overVideo]. */
        fun now(): PlayerLook {
            val l = LiveTheme.colorsOf
            if (LiveTheme.overLight) {
                val foot = l.foot
                if (foot == null) return PlayerLook(DARK, 0xFF3F474C.toInt(), 0, DARK, WHITE, 0x3D16181B, 0x7016181B, DARK,
                    0xFCFFFFFF.toInt(), 0x29000000, 0x1A16181B, 0,
                    fade(0xFFF6F7F9.toInt(), floatArrayOf(0f, 0.86f, 0.94f, 1f, 1f)), floatArrayOf(0.34f, 0.55f, 0.72f, 0.86f, 1f))
                // Newspaper: ink on paper.
                return PlayerLook(l.fg, l.fg2, 0, l.tile, l.ink, l.track, Ui.alpha(l.fg, 0.45f), l.fg,
                    LiveLook.solid(l.surface, l.bg), Ui.alpha(l.fg, 0.2f), l.now, 0, foot.colors, foot.at)
            }
            val high = LiveTheme.highContrast
            val glassio = LiveTheme.glassio()
            val black = high || glassio && LiveTheme.look == LiveTheme.LOOK_BLACK
            val own = !high && !glassio
            // Glassio's own line is white; another design's is its own colour.
            val fill = if (glassio) WHITE else LiveTheme.text
            val soft = if (high) 0xFFFFFFFF.toInt() else if (own) l.fg2 else 0xFFD3DADD.toInt()
            val foot = if (own) l.foot else null
            val clear = LiveTheme.clear()
            return PlayerLook(if (high) 0xFFFFFFFF.toInt() else if (own) l.fg else WHITE, soft, 0xCC000000.toInt(), LiveTheme.tileSolid(), LiveTheme.ink,
                if (black) 0xFF4A4A4F.toInt() else if (own && l.track != 0) l.track else 0x4DF5F5F7, if (own) Ui.alpha(l.fg, 0.45f) else 0x73F5F5F7, fill,
                (LiveTheme.sheet() and 0x00FFFFFF) or 0xF7000000.toInt(), if (black) 0xFF38383C.toInt() else LiveTheme.sheetRim(),
                if (black) 0xFF161618.toInt() else if (clear) 0x6B000000 else if (own) (button(LiveLook.solid(l.now, l.top), foot?.colors?.last() ?: l.bg) and 0x00FFFFFF) or 0xF0000000.toInt() else 0,
                if (high) 0xFFB3B3B8.toInt() else if (own) l.rim else 0xFF38383C.toInt(),
                foot?.colors ?: fade(if (black) 0xFF000000.toInt() else l.bg or 0xFF000000.toInt(), if (black) floatArrayOf(0f, 0.70f, 0.90f, 1f, 1f) else floatArrayOf(0f, 0.66f, 0.84f, 0.95f, 0.97f)),
                foot?.at ?: floatArrayOf(0.34f, 0.56f, 0.74f, 0.91f, 1f))
        }

        /** A button's colour at rest: lighter where it would be lost on what's under it (Crayon's). Pure. */
        fun button(plate: Int, under: Int): Int {
            val a = LiveTheme.luminance(plate); val b = LiveTheme.luminance(under)
            return if ((max(a, b) + 0.05f) / (min(a, b) + 0.05f) < 1.2f) LiveLook.solid(0x2EFFFFFF, plate) else plate
        }

        private fun fade(c: Int, solid: FloatArray) = IntArray(solid.size) { Ui.alpha(c, solid[it]) }
    }
}
