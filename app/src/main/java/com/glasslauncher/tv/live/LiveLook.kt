package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * One design of Live TV, all of it: what [LiveTheme] reads for its parts (colours, what's selected, corners, letters,
 * the guide's rows). A colour's alpha is part of it. The Glassio theme's colours come from Home's theme and Graphite's
 * selection from the colour picked: theirs here are only where those start.
 */
internal class LiveLook(
    // Colours: the page (from `top` down to `bg`, or lights over `bg`), the guide's shows, what stands on it.
    @JvmField val top: Int, @JvmField val bg: Int,
    @JvmField val now: Int, @JvmField val later: Int, @JvmField val past: Int,
    @JvmField val surface: Int,
    @JvmField val rim: Int = 0,
    @JvmField val fg: Int = 0xFFF5F5F7.toInt(), @JvmField val fg2: Int = 0xFFB3B3B8.toInt(),
    /** LIVE and what's on now, and the words on it (0: the profile's accent). */
    @JvmField val live: Int = 0, @JvmField val liveInk: Int = WHITE,
    @JvmField val page: Page? = null,
    @JvmField val foot: Foot? = null,
    /** The player's line, what's left of it (0: a faint white). */
    @JvmField val track: Int = 0,
    // What's selected: its colour (towards `tile2` across, or down), the words on it, the highlights' colour.
    @JvmField val tile: Int = WHITE, @JvmField val tile2: Int = 0, @JvmField val down: Boolean = false,
    @JvmField val ink: Int = 0xFF14181B.toInt(), @JvmField val text: Int = WHITE,
    /** An outline round it, `ringW` thick. */
    @JvmField val ring: Int = 0, @JvmField val ringW: Float = 0f,
    /** Light around it (0: none); else its shadow. */
    @JvmField val glow: Int = 0, @JvmField val shadow: Int = NONE,
    /** A bar at its left edge, or a line under it. */
    @JvmField val bar: Int = 0, @JvmField val barW: Float = 0f, @JvmField val under: Int = 0,
    /** Corners: a show's in the guide, in 1920. */
    @JvmField val corner: Float = 18f,
    // Letters: the family (null: Inter) and how much bolder; the headings' own; headings in capitals.
    @JvmField val family: String? = null, @JvmField val bolder: Int = 0,
    @JvmField val head: String? = family, @JvmField val headBolder: Int = bolder,
    @JvmField val caps: Boolean = false,
    /** The guide's rows. */
    @JvmField val rows: Int = MEDIUM) {

    /** Lights over the page's colour: each at (x, y) of the screen, reaching (rx, ry) of it; and a line across it. */
    class Page(@JvmField val lights: Array<FloatArray>, @JvmField val colors: IntArray, @JvmField val moves: Boolean = false)

    /** What the player's words stand on: colours down the screen. */
    class Foot(@JvmField val colors: IntArray, @JvmField val at: FloatArray)

    /** The corners against the size the pages are written for (1.25). */
    fun round(): Float = corner / 14f

    companion object {
        const val NONE = 0
        const val SOFT = 1
        /** A flat one, straight under it. */
        const val HARD = 2

        const val SMALL = 0
        const val MEDIUM = 1
        const val LARGE = 2

        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val PAPER = 0xFFF5F5F7.toInt()
        private const val NARROW = "sans-serif-condensed"
        private const val ROBOTO = "sans-serif"

        private fun hex(rgb: Int, a: Double = 1.0): Int = (Math.round(a * 255).toInt() shl 24) or rgb

        private fun fade(rgb: Int, a: Double, b: Double) =
            Foot(intArrayOf(hex(rgb, 0.0), hex(rgb, a), hex(rgb, b), hex(rgb)), floatArrayOf(0.34f, 0.57f, 0.78f, 0.94f))

        private fun light(x: Double, y: Double, rx: Double, ry: Double) = floatArrayOf(x.toFloat(), y.toFloat(), rx.toFloat(), ry.toFloat())

        private val TABLE: Array<LiveLook> by lazy { arrayOf(
            // Graphite: solid plates; the colour of what's selected is the one picked.
            LiveLook(hex(0x26272C), hex(0x101114), hex(0x3A3B43), hex(0x2C2D33), hex(0x1C1D21), 0x1FFFFFFF, fg2 = hex(0xBFC0C8), corner = 14f),
            // Apple TV
            LiveLook(hex(0x1C2946), hex(0x0A0D18), hex(0xFFFFFF, .19), hex(0xFFFFFF, .1), hex(0xFFFFFF, .05), 0x24FFFFFF, 0x2EFFFFFF, fg2 = hex(0xC9D2E4),
                live = hex(0xE5232E), page = Page(arrayOf(light(.5, 0.0, .77, .7)), intArrayOf(hex(0x2A3F70))),
                tile = PAPER, ink = hex(0x16181D), text = hex(0x64D2FF), shadow = SOFT, corner = 24f),
            // YouTube TV
            LiveLook(hex(0x0F0F0F), hex(0x0F0F0F), hex(0x2E2E2E), hex(0x212121), hex(0x171717), 0x1AFFFFFF, fg = hex(0xF1F1F1), fg2 = hex(0xB8B8B8),
                live = hex(0xE60000), tile = hex(0x3F3F3F), ink = WHITE, text = hex(0xFF4E45), ring = WHITE, ringW = 5f, corner = 16f, family = ROBOTO),
            // NOW
            LiveLook(hex(0x241043), hex(0x0B0614), hex(0xBE96FF, .24), hex(0xBE96FF, .13), hex(0xBE96FF, .06), hex(0xBE96FF, .13), fg = WHITE, fg2 = hex(0xCDC1E2),
                live = hex(0xE5232E), page = Page(arrayOf(light(0.0, 0.0, .95, 1.15)), intArrayOf(hex(0x37146B))),
                tile = hex(0x22D3BB), ink = hex(0x04211D), text = hex(0x22D3BB), corner = 22f, bolder = 100),
            // Sky
            LiveLook(hex(0x0C3F97), hex(0x03112E), hex(0x82B4FF, .26), hex(0x82B4FF, .14), hex(0x82B4FF, .06), hex(0x82B4FF, .14), fg = WHITE, fg2 = hex(0xD8E5FA),
                live = hex(0xD3242F), foot = Foot(intArrayOf(hex(0x031438, 0.0), hex(0x052054, .93), hex(0x03112E, .98)), floatArrayOf(.47f, .51f, 1f)),
                tile = WHITE, tile2 = hex(0xD5E5FF), down = true, ink = hex(0x06245C), text = hex(0x5FB0FF), corner = 0f, bolder = 100, rows = SMALL),
            // Sling
            LiveLook(hex(0x0A1530), hex(0x0A1530), hex(0x213463), hex(0x16244A), hex(0x0E1A38), 0x1F9FB8E0, fg = WHITE, fg2 = hex(0xB7C4E2),
                live = hex(0xE5232E), tile = hex(0xFFC21A), ink = hex(0x10182C), text = hex(0xFFC21A), corner = 10f, family = NARROW, headBolder = 100, rows = SMALL),
            // Hulu
            LiveLook(hex(0x0D1D18), hex(0x0A0C0E), hex(0x272D31), hex(0x1B1F22), hex(0x121517), 0x1AFFFFFF, fg = WHITE, fg2 = hex(0xB8C2C0),
                live = hex(0xE5232E), page = Page(arrayOf(light(0.0, 0.0, .61, .5)), intArrayOf(hex(0x0F3A2A))),
                tile = hex(0x1CE783), ink = hex(0x062015), text = hex(0x1CE783), corner = 18f, bolder = 100),
            // Custom: each part from another; never read.
            LiveLook(hex(0x26272C), hex(0x101114), hex(0x3A3B43), hex(0x2C2D33), hex(0x1C1D21), 0x1FFFFFFF),
            // Netflix
            LiveLook(hex(0x0B0B0B), hex(0x0B0B0B), hex(0x2B2B2B), hex(0x1F1F1F), hex(0x151515), 0x1AFFFFFF, fg = WHITE, fg2 = hex(0xB9B9B9),
                live = hex(0xD8111B), tile = hex(0x3A3A3A), ink = WHITE, text = hex(0xF6121D), ring = WHITE, ringW = 6f, corner = 6f,
                family = ROBOTO, head = NARROW, headBolder = 100, caps = true),
            // Prime Video
            LiveLook(hex(0x1B2B3B), hex(0x0A1118), hex(0x2A3C4E), hex(0x1C2A38), hex(0x131D27), 0x1F9EC4E6, fg = hex(0xF3F7FA), fg2 = hex(0xB4C3CF),
                live = hex(0xD3242F), tile = hex(0x35495C), ink = WHITE, text = hex(0x35A7FF), ring = WHITE, ringW = 5f, corner = 12f),
            // Disney+
            LiveLook(hex(0x10255E), hex(0x050A1C), hex(0x96B4FF, .22), hex(0x96B4FF, .12), hex(0x96B4FF, .06), hex(0x96B4FF, .16), 0x33FFFFFF, fg = hex(0xF7F9FF), fg2 = hex(0xDBE3F8),
                live = hex(0xE5232E), page = Page(arrayOf(light(.3, 0.0, .85, .72)), intArrayOf(hex(0x1C3F94))),
                tile = hex(0xF7F9FF), ink = hex(0x0A1433), text = hex(0x8FD0FF), ring = hex(0x8FD0FF), ringW = 4f, glow = hex(0x5AAAFF, .75), corner = 14f),
            // Max
            LiveLook(hex(0x110C42), hex(0x05040F), hex(0xA096FF, .22), hex(0xA096FF, .12), hex(0xA096FF, .06), hex(0xA096FF, .14), fg = WHITE, fg2 = hex(0xC3C0E6),
                live = hex(0xE5232E), page = Page(arrayOf(light(.15, -.05, .9, .85)), intArrayOf(hex(0x1A1266))),
                tile = hex(0x3A2BDC), tile2 = hex(0x8A2FD6), ink = WHITE, text = hex(0xA99BFF), ring = hex(0xFFFFFF, .65), ringW = 3f, corner = 10f, bolder = 100),
            // Plex
            LiveLook(hex(0x33302B), hex(0x17150F), hex(0x423E36), hex(0x33302A), hex(0x24211B), 0x1AFFF4E0, fg = hex(0xFBF7EF), fg2 = hex(0xCBC2B2),
                live = hex(0xD3242F), tile = hex(0x4B4538), ink = WHITE, text = hex(0xF0B12C), ring = hex(0xF0B12C), ringW = 3f,
                bar = hex(0xF0B12C), barW = 10f, corner = 8f, family = ROBOTO),
            // Pluto TV
            LiveLook(hex(0x000000), hex(0x000000), hex(0x2A2A2A), hex(0x1B1B1B), hex(0x101010), 0x1AFFFFFF, fg = WHITE, fg2 = hex(0xBDBDBD),
                live = hex(0xE5232E), tile = hex(0xFFF200), ink = hex(0x111100), text = hex(0xFFF200), corner = 2f,
                family = NARROW, bolder = 100, headBolder = 200, caps = true),
            // Glassio's theme: LiveTheme.colors has its colours, from Home's theme.
            LiveLook(hex(0x0B0B0D), hex(0x0B0B0D), hex(0x2A2A2F), hex(0x1C1C1F), hex(0x141416), 0x1FFFFFFF, 0x1AFFFFFF,
                tile = WHITE, ink = hex(0x0B0B0D), text = hex(0xD0D0D4), shadow = SOFT, corner = 22f),
            // Google TV
            LiveLook(hex(0x101418), hex(0x101418), hex(0x2C353E), hex(0x1F262D), hex(0x161B20), hex(0xD3E3FD, .1), fg = hex(0xEEF3F8), fg2 = hex(0xB6C2CD),
                live = hex(0xE5232E), tile = hex(0xD3E3FD), ink = hex(0x0B1F3A), text = hex(0xA8C7FA), corner = 34f, family = ROBOTO),
            // Broadcast
            LiveLook(hex(0x14234A), hex(0x0A1228), hex(0x2A3D72), hex(0x1D2D58), hex(0x131F40), hex(0xA0B8FF, .14), fg = WHITE, fg2 = hex(0xC2CDE6),
                live = hex(0xD5202B), foot = Foot(intArrayOf(hex(0x0C183A, 0.0), hex(0x0C183A, 0.0), hex(0xD5202B), hex(0xD5202B), hex(0x14234A), hex(0x0E1A3A)),
                    floatArrayOf(0f, .529f, .53f, .537f, .538f, 1f)),
                tile = WHITE, ink = hex(0x0F1C3F), text = WHITE, bar = hex(0xD5202B), barW = 12f, corner = 0f, head = NARROW, headBolder = 100),
            // Scoreboard
            LiveLook(hex(0x08261A), hex(0x06150D), hex(0xAAFFC8, .19), hex(0xAAFFC8, .1), hex(0xAAFFC8, .05), hex(0xAAFFC8, .12), fg = hex(0xF3FFF7), fg2 = hex(0xD2E8DB),
                live = hex(0xE5232E), page = Page(arrayOf(light(.5, 1.0, .75, .62)), intArrayOf(hex(0x0B4025))), foot = fade(0x04140C, .68, .9),
                tile = hex(0xD8FF3E), ink = hex(0x142000), text = hex(0xD8FF3E), corner = 8f, family = NARROW, headBolder = 100, caps = true, rows = SMALL),
            // Newspaper
            LiveLook(hex(0xF3EEE3), hex(0xF3EEE3), hex(0xDDD4C1), hex(0xE9E2D3), hex(0xEFE9DC), hex(0x1C1A16, .1), fg = hex(0x1C1A16), fg2 = hex(0x524C41),
                live = hex(0xA8121C), foot = fade(0xF3EEE3, .9, .97), track = hex(0x1C1A16, .25),
                tile = hex(0x1C1A16), ink = hex(0xF7F2E8), text = hex(0x1C1A16), corner = 2f, head = "serif", headBolder = 200),
            // Teletext
            LiveLook(hex(0x000000), hex(0x000000), hex(0x0000C8), hex(0x000000), hex(0x000000), hex(0x2020D0, .4), hex(0x3A3A3A), fg = WHITE, fg2 = hex(0x00FFFF),
                live = hex(0xC80000), foot = Foot(intArrayOf(0, 0, hex(0), hex(0)), floatArrayOf(0f, .52f, .521f, 1f)), track = hex(0x4A4A4A),
                tile = hex(0xFFFF00), ink = hex(0x000000), text = hex(0x00FF00), corner = 0f, family = "monospace", rows = SMALL),
            // Aurora
            LiveLook(hex(0x0B1A24), hex(0x070B16), hex(0xFFFFFF, .18), hex(0xFFFFFF, .1), hex(0xFFFFFF, .05), hex(0xFFFFFF, .12), fg = hex(0xF7FBFF), fg2 = hex(0xD5E2EA),
                live = hex(0xE5232E), page = Page(arrayOf(light(.15, .1, .5, .56), light(.9, .2, .5, .63)), intArrayOf(hex(0x0A5447), hex(0x42207C)), true),
                tile = hex(0xB9FFE6), tile2 = hex(0xDCCBFF), ink = hex(0x101A26), text = hex(0x9CF5DA), glow = hex(0x78DCDC, .35), corner = 26f),
            // Candlelight
            LiveLook(hex(0x0D0704), hex(0x0D0704), hex(0x2D1C10), hex(0x1F130B), hex(0x150C06), hex(0xFFB070, .12), fg = hex(0xFFCF9E), fg2 = hex(0xC99A6C),
                live = hex(0x9C3412), liveInk = hex(0xFFE3C8), foot = fade(0x0A0502, .74, .93), track = hex(0xFFBE78, .25),
                tile = hex(0x5A3413), ink = hex(0xFFDCB5), text = hex(0xE39A52), ring = hex(0xD98C43), ringW = 3f, corner = 18f),
            // Only the picture
            LiveLook(hex(0x0A0E11), hex(0x0A0E11), 0, 0, 0, 0x1FFFFFFF, fg = WHITE, fg2 = hex(0xD6DEE2),
                live = hex(0xE5232E), tile = hex(0xFFFFFF, .16), ink = WHITE, text = WHITE, under = WHITE, corner = 0f, headBolder = 0),
            // Easy to read
            LiveLook(hex(0x000000), hex(0x000000), hex(0x1C1C1C), hex(0x000000), hex(0x000000), 0x26FFFFFF, hex(0x8C8C8C), fg = WHITE, fg2 = WHITE,
                live = hex(0xE5232E), foot = Foot(intArrayOf(0, hex(0, .86), hex(0), hex(0)), floatArrayOf(.34f, .52f, .66f, 1f)),
                tile = WHITE, ink = hex(0x000000), text = hex(0xFFD400), ring = hex(0xFFD400), ringW = 9f, corner = 10f, bolder = 100, rows = LARGE),
            // Crayon
            LiveLook(hex(0x3F3FBC), hex(0x5B30AC), hex(0x141046, .62), hex(0x141046, .42), hex(0x141046, .28), hex(0x141046, .5), fg = WHITE, fg2 = hex(0xE8E6FF),
                live = hex(0xD3222F), foot = fade(0x2C1E78, .8, .95),
                tile = hex(0xFFD84D), ink = hex(0x3A2200), text = hex(0xFFD84D), shadow = HARD, corner = 34f, bolder = 200, headBolder = 300),
        ) }

        /** Design `d`'s (Graphite's when there's none). Pure. */
        fun of(d: Int): LiveLook = TABLE[if (d in TABLE.indices) d else 0]

        val count: Int get() = TABLE.size

        /** The page with its lights, small: they have no detail to lose. */
        fun picture(d: LiveLook): Bitmap? {
            val page = d.page ?: return null
            val b = Bitmap.createBitmap(PIC_W, PIC_H, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.drawColor(d.bg)
            val p = Paint(Paint.DITHER_FLAG)
            for (i in page.lights.indices) {
                val l = page.lights[i]
                val g = RadialGradient(0f, 0f, 1f, page.colors[i], page.colors[i] and 0x00FFFFFF, Shader.TileMode.CLAMP)
                g.setLocalMatrix(Matrix().also { it.setScale(l[2] * PIC_W, l[3] * PIC_H); it.postTranslate(l[0] * PIC_W, l[1] * PIC_H) })
                p.shader = g
                c.drawRect(0f, 0f, PIC_W.toFloat(), PIC_H.toFloat(), p)
            }
            return b
        }

        private const val PIC_W = 640
        private const val PIC_H = 360

        /** `over` on an opaque `on`, opaque. Pure. */
        fun solid(over: Int, on: Int): Int {
            val a = over ushr 24
            fun part(s: Int) = (((on shr s) and 255) * (255 - a) + ((over shr s) and 255) * a) / 255
            return 0xFF000000.toInt() or (part(16) shl 16) or (part(8) shl 8) or part(0)
        }
    }
}
