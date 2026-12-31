package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader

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
    /** The fade under it all: its colour, how solid it gets, and where (of the screen's height). */
    private val ground: Int, private val solid: FloatArray, private val at: FloatArray) {

    @JvmField val light: Boolean = shadow == 0

    /** LIVE's: the line's own colour in a design that has one (YouTube's red), else the accent. */
    fun live(): Int {
        val apart = maxOf(fill shr 16 and 0xFF, fill shr 8 and 0xFF, fill and 0xFF) - minOf(fill shr 16 and 0xFF, fill shr 8 and 0xFF, fill and 0xFF)
        return if (apart > 60) fill else LiveTheme.accent
    }

    /** The fade behind the words, `lift` px higher (larger text stands higher). */
    fun shade(h: Float, lift: Float): Shader = LinearGradient(0f, -lift, 0f, h - lift,
        IntArray(solid.size) { Ui.alpha(ground, solid[it]) }, at, Shader.TileMode.CLAMP)

    /** What the fade ends in. */
    fun under(): Int = ground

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
            if (LiveTheme.overLight) return PlayerLook(DARK, 0xFF3F474C.toInt(), 0, DARK, WHITE, 0x3D16181B, 0x7016181B, DARK,
                0xFCFFFFFF.toInt(), 0x29000000, 0x1A16181B, 0,
                0xFFF6F7F9.toInt(), floatArrayOf(0f, 0.86f, 0.94f, 1f, 1f), floatArrayOf(0.34f, 0.55f, 0.72f, 0.86f, 1f))
            val high = LiveTheme.highContrast
            val black = high || LiveTheme.glassio() && LiveTheme.look == LiveTheme.LOOK_BLACK
            // Glassio's own line is white; another design's is its own colour.
            val fill = if (LiveTheme.glassio()) WHITE else LiveTheme.text
            val soft = if (high) 0xFFFFFFFF.toInt() else 0xFFD3DADD.toInt()
            return PlayerLook(if (high) 0xFFFFFFFF.toInt() else WHITE, soft, 0xCC000000.toInt(), LiveTheme.tile, LiveTheme.ink,
                if (black) 0xFF4A4A4F.toInt() else 0x4DF5F5F7, 0x73F5F5F7, fill,
                (LiveTheme.sheet() and 0x00FFFFFF) or 0xF7000000.toInt(), if (black) 0xFF38383C.toInt() else LiveTheme.sheetRim(),
                if (black) 0xFF161618.toInt() else 0, if (high) 0xFFB3B3B8.toInt() else 0xFF38383C.toInt(),
                if (black) 0xFF000000.toInt() else LiveTheme.bg or 0xFF000000.toInt(),
                if (black) floatArrayOf(0f, 0.70f, 0.90f, 1f, 1f) else floatArrayOf(0f, 0.66f, 0.84f, 0.95f, 0.97f),
                floatArrayOf(0.34f, 0.56f, 0.74f, 0.91f, 1f))
        }
    }
}
