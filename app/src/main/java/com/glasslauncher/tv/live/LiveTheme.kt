package com.glasslauncher.tv.live

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Calendar
import java.util.Locale

/**
 * Live TV's design: Glassio's own, or one like Apple TV's, YouTube TV's, NOW's, Sky's, Sling's, Hulu's, Netflix's,
 * Prime Video's, Disney+'s, Max's, Plex's or Pluto TV's. All have Glassio 3's screens; each has its own colors (the
 * background, the tiles, the guide's programs), its focus and the text on it, how round things are, its player and info
 * bar, and its lettering. Custom takes each of
 * those parts from any design. In Glassio's colors of focus, the color picked. LIVE, the "now" line and recording
 * stay red whatever the design. (In the code a design is still a "style", the name it had first.)
 * In a file ("color,style,…"), not the preferences: Live TV sets it, the main process (the reminder card) reads it too.
 */
internal object LiveTheme {
    /** How much a selected card grows: Glassio's own (its cards and buttons, 6%), so a selection feels the same in both. */
    const val LIFT = 1.06f
    /** Glassio's accent, the profile's own colour: LIVE and what's on now (read as Live TV opens). */
    @JvmField @Volatile var accent = 0xFFE50914.toInt()
    /** A recording: red whatever the accent (Glassio's Sport and Live TV pages have the same). */
    const val REC = 0xFFE5322D.toInt()

    /** The accent for words on the page: lighter (darker on the light look) where it couldn't be read as it is. */
    @JvmStatic
    fun liveText(): Int = readable(accent, bg)

    /** `c`, moved towards white or black until it reads on `ground` (4.5 to 1). Pure. */
    @JvmStatic
    fun readable(c: Int, ground: Int): Int {
        val to = if (luminance(ground) < 0.4f) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        for (i in 0..10) {
            val m = mix(c, to, i / 10f)
            val a = luminance(m)
            val b = luminance(ground)
            if ((Math.max(a, b) + 0.05f) / (Math.min(a, b) + 0.05f) >= 4.5f) return m
        }
        return to
    }

    private fun luminance(c: Int): Float {
        fun part(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
        return (0.2126 * part((c shr 16) and 255) + 0.7152 * part((c shr 8) and 255) + 0.0722 * part(c and 255)).toFloat()
    }

    /**
     * Glassio's theme, which the Glassio theme design (CINEMA) follows: the main app writes it to a small file
     * ("glass,liquid", "black,amoled", "light,bow"); Live TV reads it as it opens and when it comes back.
     */
    const val LOOK_GLASS = 0
    const val LOOK_BLACK = 1
    const val LOOK_LIGHT = 2
    @JvmField @Volatile var look = LOOK_GLASS
    /** The glass theme's own style (liquid, clear, water_still, water). */
    @JvmField @Volatile var glassStyle = "water_still"

    /** The look in the theme file's text; the glass look for none or one not understood. Pure. */
    @JvmStatic
    fun lookOf(fileText: String?): Int {
        if (fileText == null) return LOOK_GLASS
        var l = fileText.jtrim()
        val comma = l.indexOf(',')
        if (comma >= 0) l = l.substring(0, comma)
        return when (l.jtrim()) {
            "light" -> LOOK_LIGHT
            "black" -> LOOK_BLACK
            else -> LOOK_GLASS
        }
    }

    /** The style in the theme file's text ("water_still" when there's none). Pure. */
    @JvmStatic
    fun styleOf(fileText: String?): String {
        if (fileText == null) return "water_still"
        val parts = fileText.jsplit(",")
        val st = if (parts.size < 2) "" else parts[1].jtrim()
        return if (st.isEmpty()) "water_still" else st
    }

    /** Glassio's Settings › Page look, third in the file ("glass,liquid,apple"): the Apple TV look unless it says classic. */
    @JvmStatic
    fun pageAppleOf(fileText: String?): Boolean {
        if (fileText == null) return true
        val parts = fileText.jsplit(",")
        return parts.size < 3 || "classic" != parts[2].jtrim()
    }

    /** Glassio's Page look is Apple TV's (read with the theme). */
    @JvmField var pageApple = true

    /** Settings › Home › Motion is Apple TV (read with the theme). */
    @JvmField var motionApple = false

    /**
     * The whole Apple TV look (Motion › Apple TV, and the Apple TV page look): panels of see-through glass with a light
     * edge, Settings as one list, the guide's taller rows, the player and the channels on one screen. It is the layout,
     * so every design has it: the design brings its colors, focus, corners and lettering, never the older screens.
     */
    @JvmStatic
    fun appleGlass(): Boolean = motionApple && pageApple && cinema()

    /** Glassio's own sizes and edges on the page: its design, and every design with the Apple TV look. */
    private fun ownPage(): Boolean = appleGlass() || ownDesign()

    /** The Glassio theme design itself. Others (Netflix…) keep their own sizes and edges without the Apple TV look. */
    @JvmStatic
    fun ownDesign(): Boolean = part(COLORS) == CINEMA && cinema() && pills()

    /**
     * The Apple TV look in the Glassio theme design: tiles and panels without their light edge at rest, what's selected
     * lifted with its shadow (never a ring). The other designs keep their own.
     */
    @JvmStatic
    fun apple(): Boolean {
        return pageApple && cinema()
    }

    /** Text on the page, the guide or a panel: near-black on the light look, else near-white. */
    @JvmStatic
    fun fg(): Int {
        return if (look == LOOK_LIGHT && !highContrast) 0xFF111114.toInt() else 0xFFF5F5F7.toInt()
    }

    /** Quieter text on the page. */
    @JvmStatic
    fun fg2(): Int {
        return if (look == LOOK_LIGHT && !highContrast) 0xFF5A5A60.toInt() else 0xFFB3B3B8.toInt()
    }

    /**
     * A white (or see-through white) drawn on the page, the guide or a panel, for the look on screen: on the light look
     * the same in near-black, so it reads on white; otherwise as it is. Colours that aren't white stay as they are.
     */
    @JvmStatic
    fun pg(c: Int): Int {
        if (!lightPage()) return c
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        if (r >= 0xE0 && g >= 0xE0 && b >= 0xE0) return (c and 0xFF000000.toInt()) or 0x111114
        // A light grey (quieter text): the matching dark grey, as far from black as it was from white.
        if (r >= 0xA0 && Math.abs(r - g) < 12 && Math.abs(r - b) < 12) {
            val v = Math.max(0x10, 0xFF - r + 0x10)
            return (c and 0xFF000000.toInt()) or (v shl 16) or (v shl 8) or v
        }
        return c
    }

    /** Text over the video or a picture: always white. */
    @JvmStatic
    fun fgOver(): Int {
        return 0xFFFFFFFF.toInt()
    }

    /** The light look is on screen: the Glassio theme design is shown, and Glassio's theme is Black on white. */
    @JvmStatic
    fun lightPage(): Boolean {
        return look == LOOK_LIGHT && part(COLORS) == CINEMA && !highContrast
    }

    /** How many times the look was read: a view made with an older one has its texts' old colours (LiveView.styledWith). */
    @JvmField @Volatile var loads = 0

    /**
     * What's over the video is dark in the light look too, as Home's big picture is: white words on a dark fade, white
     * what's selected. Its colours are put back after [draw]. On the screen's thread, as all drawing.
     */
    inline fun overVideo(draw: () -> Unit) {
        val keep = darkOver()
        try { draw() } finally { if (keep != null) putBack(keep) }
    }

    fun darkOver(): IntArray? {
        if (!lightPage()) return null
        val keep = intArrayOf(look, bg, bgTop, surface, card, panel, tile, ink, text, rim)
        look = LOOK_GLASS
        bg = 0xFF0B0B0D.toInt(); bgTop = bg
        surface = 0x1FFFFFFF
        card = 0xFF1C1C1F.toInt(); panel = card
        tile = 0xFFFFFFFF.toInt(); ink = 0xFF0B0B0D.toInt()
        text = 0xFFF5F5F7.toInt()
        rim = 0x1AFFFFFF
        return keep
    }

    fun putBack(k: IntArray) {
        look = k[0]; bg = k[1]; bgTop = k[2]; surface = k[3]; card = k[4]; panel = k[5]; tile = k[6]; ink = k[7]; text = k[8]; rim = k[9]
    }

    private fun themeFile(c: Context): File {
        return File(c.applicationContext.filesDir, "glassio_theme")
    }

    private var themeLoadedAt: Long = -1

    private fun readThemeFile(c: Context) {
        val f = themeFile(c)
        themeLoadedAt = f.lastModified()
        loads++
        var text: String? = null
        if (f.exists()) {
            try {
                FileInputStream(f).use { input -> text = Xtream.read(input) }
            } catch (ignored: IOException) {
            }
        }
        look = lookOf(text)
        glassStyle = styleOf(text)
        pageApple = pageAppleOf(text)
        motionApple = File(c.applicationContext.filesDir, "ui_apple").exists()
    }

    /** Each theme: the tile (dark enough for white text on it) and its text color (on the dark background). */
    private val TILES = intArrayOf(0xFF8C1D18.toInt(), 0xFF6B5314.toInt(), 0xFF1F4E9C.toInt(), 0xFF1E6B3A.toInt(), 0xFF5B2A86.toInt(), 0xFF4A4A4F.toInt(), 0xFFF2F2F7.toInt())
    private val TEXTS = intArrayOf(0xFFFF6B5E.toInt(), 0xFFF2C14E.toInt(), 0xFF6FA8FF.toInt(), 0xFF5FD38A.toInt(), 0xFFC08CFF.toInt(), 0xFFE5E5EA.toInt(), 0xFFFFFFFF.toInt())
    @JvmField val COUNT = TILES.size

    /** Glassio's focus: white, as on the home screen. */
    const val WHITE = 6

    @JvmField var tile = TILES[WHITE]
    @JvmField var text = TEXTS[WHITE]
    private var current = WHITE

    /**
     * The designs, each with its own colors, focus, corners, guide, info bar and lettering (Custom: each part from the
     * design picked for it). The number is what's saved, so a new design only ever goes at the end.
     */
    const val ZERO = 0
    const val APPLE = 1
    const val YOUTUBE = 2
    const val NOW = 3
    const val SKY = 4
    const val SLING = 5
    const val HULU = 6
    const val CUSTOM = 7
    const val NETFLIX = 8
    const val PRIME = 9
    const val DISNEY = 10
    const val MAX = 11
    const val PLEX = 12
    const val PLUTO = 13
    const val CINEMA = 14
    const val STYLES = 15

    /** The styles in the order the lists show them: Custom last. */
    private val ORDER = intArrayOf(CINEMA, ZERO, APPLE, YOUTUBE, NOW, SKY, SLING, HULU, NETFLIX, PRIME, DISNEY, MAX, PLEX, PLUTO, CUSTOM)

    /** The designs shown first; the others under More designs. */
    private val FRONT = intArrayOf(CINEMA, ZERO, APPLE, YOUTUBE, NETFLIX)

    /** The designs a list shows, in the lists' order: the first few and those in use (`used`), or every one. Pure. */
    @JvmStatic
    fun listed(all: Boolean, used: IntArray): IntArray = ORDER.filter { all || it in FRONT || it in used }.toIntArray()

    /** The designs set, for any time of the day. */
    @JvmStatic
    fun used(): IntArray = intArrayOf(style, night, morning, late)

    /**
     * The style before (-1) or after (1) `s` among those listed, round; with `orNone`, "the same" (-1) comes before the
     * first. Pure.
     */
    @JvmStatic
    fun step(s: Int, dir: Int, orNone: Boolean, list: IntArray): Int {
        val n = list.size + (if (orNone) 1 else 0)
        val at = list.indexOf(s) + (if (orNone) 1 else 0)
        val next = ((at + dir) % n + n) % n - (if (orNone) 1 else 0)
        return if (next < 0) -1 else list[next]
    }

    /**
     * A design's parts. Custom takes each from the design picked for it: the colors (background, tiles, the guide's
     * programs), the focus (its color and the text on it; Glassio's: the focus color picked), the corners, the guide
     * (where the video and the details are, the rows, the hours across; the channel list and search sized to go with
     * it), the info bar and the lettering.
     */
    const val COLORS = 0
    const val FOCUS = 1
    const val CORNERS = 2
    const val GUIDE = 3
    const val INFO = 4
    const val LETTERS = 5
    const val PARTS = 6

    /** The designs a part can come from: all but Custom, in the lists' order. */
    @JvmField val SOURCES = intArrayOf(ZERO, APPLE, YOUTUBE, NOW, SKY, SLING, HULU, NETFLIX, PRIME, DISNEY, MAX, PLEX, PLUTO)

    /** Custom's parts: the design each comes from. */
    private val custom = IntArray(PARTS)

    /** Where design `s` sits in SOURCES (0, Glassio's, when it isn't there). */
    @JvmStatic
    fun sourceIndex(s: Int): Int {
        for (i in SOURCES.indices) if (SOURCES[i] == s) return i
        return 0
    }

    /** A part's design as saved or typed: Glassio's when it isn't one a part can come from. */
    private fun source(s: Int): Int {
        return if (s < 0 || s >= STYLES || s == CUSTOM) ZERO else s
    }

    @JvmStatic
    fun customPart(part: Int): Int {
        return custom[part]
    }

    @JvmStatic
    fun setCustomPart(c: Context, part: Int, design: Int) {
        custom[part] = source(design)
        use(current)
        save(c)
    }

    /** The design part `p` comes from on screen now (Custom's: the one picked for it; any other: itself). */
    @JvmStatic
    fun part(p: Int): Int {
        val s = effective()
        return if (s == CUSTOM) custom[p] else s
    }

    /**
     * Before designs, Custom had a background of its own (graphite, midnight blue, deep purple, forest, burgundy,
     * black), three roundnesses and a borrowed layout: the closest designs to them.
     */
    private val OLD_BG = intArrayOf(YOUTUBE, MAX, NOW, HULU, NETFLIX, PLUTO)
    private val OLD_ROUND = intArrayOf(SKY, YOUTUBE, APPLE)

    private fun fromOld(bg: Int, round: Int, layout: Int) {
        custom[COLORS] = OLD_BG[Math.max(0, Math.min(OLD_BG.size - 1, bg))]
        custom[FOCUS] = ZERO       // the focus color picked, as it was
        custom[CORNERS] = OLD_ROUND[Math.max(0, Math.min(OLD_ROUND.size - 1, round))]
        val l = if (layout < 0 || layout >= CUSTOM) ZERO else layout
        custom[LETTERS] = l
        custom[INFO] = l
        custom[GUIDE] = l
    }

    /** For the focus color's pictures. */
    @JvmStatic
    fun tileOf(i: Int): Int {
        return TILES[Math.max(0, Math.min(COUNT - 1, i))]
    }

    /** Design as it first is: Glassio 3, white, the same all day, Custom all Glassio's. */
    @JvmStatic
    fun resetAll(c: Context) {
        style = CINEMA
        late = -1
        morning = late
        night = morning
        custom.fill(ZERO)
        tick(c)
        use(WHITE)
        save(c)
    }

    /**
     * The design whose screens show now: Glassio 3's for every design, in the design's colors, focus, corners and
     * lettering. Without the Apple TV look a design also keeps its own player and info bar (infoStyle).
     */
    @JvmStatic
    fun layoutStyle(): Int {
        return CINEMA
    }

    /** Corners by the design, against Glassio 3's: its sizes are written for its own roundness. */
    @JvmStatic
    fun rounding(): Float {
        return round / 1.25f
    }

    /** Quieter text on the focus. */
    @JvmStatic
    fun inkSoft(): Int {
        return mix(ink, tile, 0.28f) or 0xFF000000.toInt()
    }

    /** The focus is much like the accent: what's in the accent on it (LIVE, a dot) takes the focus's text color. */
    @JvmStatic
    fun redFocus(): Boolean {
        return near(tile, accent)
    }

    /** Two colors too alike for one to show on the other. Pure. */
    @JvmStatic
    fun near(a: Int, b: Int): Boolean {
        return Math.abs(((a shr 16) and 255) - ((b shr 16) and 255)) + Math.abs(((a shr 8) and 255) - ((b shr 8) and 255)) +
            Math.abs((a and 255) - (b and 255)) < 150
    }

    /** The design whose info bar shows now. */
    @JvmStatic
    fun infoStyle(): Int {
        if (appleGlass()) return CINEMA      // the player and the channels are one screen: no room for a card or a band
        return part(INFO)
    }

    /** Whether the colors are Glassio's own (its dark glass for menus and dialogs, its faint chips). */
    @JvmStatic
    fun glassio(): Boolean {
        return part(COLORS) == ZERO || part(COLORS) == CINEMA
    }

    /** Glassio 3's guide on screen: the video at the right, the details beside it, what's on as a red line over the title. */
    @JvmStatic
    fun cinema(): Boolean {
        return layoutStyle() == CINEMA
    }

    /** The focus is light: what's under it needs a dark plate (a white logo would vanish). */
    @JvmStatic
    fun lightFocus(): Boolean {
        return ((tile shr 16) and 255) * 3 + ((tile shr 8) and 255) * 6 + (tile and 255) > 1700
    }

    /** A channel's logo on the focus gets a dark plate: on a light one, and on a strong colour (a logo has its own). */
    @JvmStatic
    fun plateOnFocus(): Boolean = lightFocus() || strong(tile)

    /** Red, green, blue…, rather than a grey or a tint. Pure. */
    @JvmStatic
    fun strong(c: Int): Boolean {
        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
        return maxOf(r, g, b) - minOf(r, g, b) > 80
    }

    /** Whether the focus color picked applies (the focus is Glassio's; the others bring their own). */
    @JvmStatic
    fun ownColor(): Boolean {
        return part(FOCUS) == ZERO
    }

    /** The info bar's panels: only the fade, a floating glass card, a solid band (with a line on top), a side shade. */
    const val BAR_FADE = 0
    const val BAR_CARD = 1
    const val BAR_BAND_LINE = 2
    const val BAR_BAND = 3
    const val BAR_SIDE = 4

    /**
     * The info bar's panel now: Apple TV's and Disney+'s a floating card of glass, Sky Q's and Pluto TV's a solid band
     * with a line of the focus color on top, Plex's a solid band, Netflix's a shade from the left; the rest the fade.
     */
    @JvmStatic
    fun infoBar(): Int {
        return when (infoStyle()) {
            APPLE, DISNEY -> BAR_CARD
            SKY, PLUTO -> BAR_BAND_LINE
            PLEX -> BAR_BAND
            NETFLIX -> BAR_SIDE
            else -> BAR_FADE
        }
    }
    private var style = 0
    /**
     * Styles by the time of day (-1: the one before it): the morning's (sunrise to noon), the night's (sunset to
     * sunrise) and the late night's (midnight to sunrise, else the night's). `period` is the part of the day now.
     */
    private var night = -1
    private var morning = -1
    private var late = -1
    const val DAY = 0
    const val MORNING = 1
    const val EVENING = 2
    const val LATE = 3
    private var period = DAY
    /** The page's background (a gradient from bgTop down to bg; the same color: flat). */
    @JvmField var bg = 0xFF0B0B0D.toInt()
    @JvmField var bgTop = 0xFF0B0B0D.toInt()
    /** Tiles and cards at rest; the guide's programs on now, later and over; the focus' text and icons. */
    @JvmField var surface = 0x1FFFFFFF
    @JvmField var cellNow = 0xFF2E2E31.toInt()
    @JvmField var cellLater = 0xFF242427.toInt()
    @JvmField var cellPast = 0xFF161618.toInt()
    @JvmField var ink = 0xFFF5F5F7.toInt()
    /** A thin light edge on tiles (glass), 0: none. */
    @JvmField var rim = 0
    /** How round the corners are (1: Glassio's). */
    @JvmField var round = 1f

    /** A card's solid color (sheets, the PIN pad, dialogs): the style's surface over its background, opaque. */
    @JvmField var panel = 0xFF1C1C1F.toInt()
    /**
     * The guide's side panels: the rail of icons, the categories' column, a card (the show's), a dark pane (the
     * schedule, the digits). Glassio's greys; the other styles take them from their background.
     */
    @JvmField var railColor = 0xFF141416.toInt()
    @JvmField var column = 0xFA0E0E10.toInt()
    @JvmField var card = 0xFF1C1C1F.toInt()
    @JvmField var pane = 0xFF0B0B0D.toInt()

    /** An info tag's color (10+, 1080p, Dolby): Glassio's faint white, the other designs' accent, faint. */
    @JvmStatic
    fun chip(): Int {
        if (highContrast) return 0xFF2E2E2E.toInt()
        if (lightPage()) return 0x14000000
        return if (glassio()) 0x33FFFFFF else 0x47000000 or (text and 0x00FFFFFF)
    }

    /** A menu's or a dialog's card: Glassio's dark glass in its own colors (as its home screen's dialogs), else [panel]. */
    @JvmStatic
    fun sheet(): Int {
        if (highContrast) return panel
        if (lightPage()) return 0xF8FFFFFF.toInt()
        if (appleGlass() && !glassio()) return (panel and 0x00FFFFFF) or 0xEB000000.toInt()      // the same glass in the design's color
        if (appleGlass() && look != LOOK_BLACK) return 0xE61C1C20.toInt()
        if (glassio()) return if (look == LOOK_BLACK) 0xFF1C1C1F.toInt() else 0xF5232327.toInt()      // Glassio's own dialogs' (ui/Theme's sheet)
        return panel
    }

    /** A small card straight over the video: that glass, near solid (moving pictures behind words), else the style's card. */
    @JvmStatic
    fun cardOverVideo(): Int = (if (appleGlass()) sheet() else card) and 0x00FFFFFF or 0xF5000000.toInt()

    /** That card's light edge (0: none): Glassio's a little brighter than a tile's, as its dialogs have. */
    @JvmStatic
    fun sheetRim(): Int {
        if (highContrast) return rim
        if (appleGlass()) return 0x33FFFFFF      // (the sheet is dark in the light look too)
        if (apple()) return 0      // the Apple TV look: no light edge, the shadow and the lift say what's what
        if (lightPage()) return 0x14000000
        return if (glassio()) 0x38FFFFFF else rim
    }

    /**
     * The design language (the Glassio theme design): its buttons and chips are pills, as on the home screen and the
     * phone remote; rows and cards keep the design's own corners. The other designs keep their own shapes.
     */
    @JvmStatic
    fun pills(): Boolean {
        return part(CORNERS) == CINEMA
    }

    /** A button's or a chip's corner: half its height [h] in the design language, else the design's own [r]. */
    @JvmStatic
    fun button(h: Float, r: Float): Float {
        return if (pills()) h / 2f else r
    }

    /** A card's corners: the style's roundness, a little less at the extremes (big cards look odd fully round). */
    @JvmStatic
    fun panelRound(r: Float): Float {
        return r * Math.max(0.5f, Math.min(1.2f, round))
    }

    /** Glassio's own corners (ui/Design's R_SHEET and R_ROW, in 1920×1080), else the design's: a panel or a sheet. */
    @JvmStatic
    fun sheetRound(k: Float, own: Float): Float = if (pills()) SHEET_PX * k else panelRound(own * k)

    /** Glassio's own numbers (ui/Design's Ds, HomePage's EDGE) in px of 1920: a test keeps the two the same. */
    const val SHEET_PX = 28f
    const val ROW_PX = 26f
    const val EDGE_PX = 80f

    /** A cell of the guide: rounder with the Apple TV look. */
    @JvmStatic
    fun cellRound(k: Float): Float = if (appleGlass()) 22 * k * Math.min(1f, rounding()) else 15 * k * rounding()

    /** Where a page ends at the right. */
    @JvmStatic
    fun right(): Float = if (ownPage()) 1920f - edge() else 1824f

    /** Where a page starts from the sides, in 1920: 80 with Glassio's design or the Apple TV look, as its own pages (ui/HomePage's EDGE). */
    @JvmStatic
    fun edge(): Float = if (ownPage()) EDGE_PX else 96f

    /** Its text sizes too (Ui.step). */
    @JvmStatic
    fun ownSizes(): Boolean = ownPage()

    /** A row or a card on one. */
    @JvmStatic
    fun rowRound(k: Float, own: Float): Float = if (pills()) ROW_PX * k else panelRound(own * k)

    @JvmStatic
    fun style(): Int {
        return style
    }

    /** The style on screen now: the night one after sunset, else the chosen one (or, drawing a preview, that one). */
    @JvmStatic
    fun effective(): Int {
        if (preview >= 0) return preview
        if (test >= 0) return test
        return styleAt(period)
    }

    /** A style shown for a check from the computer (TestHook), -1: none; never saved. */
    private var test = -1

    @JvmStatic
    fun test(s: Int) {
        test = if (s < -1 || s >= STYLES) -1 else s
        use(current)
    }

    /** The style shown in part `p` of the day. */
    @JvmStatic
    fun styleAt(p: Int): Int {
        if (p == LATE && late >= 0) return late
        if ((p == LATE || p == EVENING) && night >= 0) return night
        if (p == MORNING && morning >= 0) return morning
        return style
    }

    @JvmStatic
    fun morningStyle(): Int {
        return morning
    }

    @JvmStatic
    fun lateStyle(): Int {
        return late
    }

    @JvmStatic
    fun setMorning(c: Context, s: Int) {
        morning = if (s < -1 || s >= STYLES) -1 else s
        tick(c)
        use(current)
        save(c)
    }

    @JvmStatic
    fun setLate(c: Context, s: Int) {
        late = if (s < -1 || s >= STYLES) -1 else s
        tick(c)
        use(current)
        save(c)
    }

    /** How many codes there are: each part one of SOURCES, then the focus color. */
    private val CODES = Math.pow(SOURCES.size.toDouble(), PARTS.toDouble()).toLong() * COUNT

    /**
     * A design to share: eight digits, Custom's parts and the focus color ("04127355"); typed on another TV, it makes
     * the same Custom design there.
     */
    @JvmStatic
    fun code(): String {
        var n: Long = 0
        for (p in PARTS - 1 downTo 0) n = n * SOURCES.size + sourceIndex(custom[p])
        return String.format(Locale.ROOT, "%08d", n * COUNT + current)
    }

    /** Whether `code` is a design (8 digits within the parts there are, or 4 from before designs). Pure. */
    @JvmStatic
    fun validCode(code: String?): Boolean {
        if (code == null) return false
        if (code.matches(Regex("\\d{4}"))) {
            val b = code[0] - '0'
            val r = code[1] - '0'
            val l = code[2] - '0'
            val f = code[3] - '0'
            return b < OLD_BG.size && r < OLD_ROUND.size && l < CUSTOM && f < COUNT
        }
        return partsOf(code) != null
    }

    /** An 8-digit code's parts (COLORS to LETTERS: the designs they come from), then its focus color; null for none. Pure. */
    @JvmStatic
    fun partsOf(code: String?): IntArray? {
        if (code == null || !code.matches(Regex("\\d{8}"))) return null
        var n = java.lang.Long.parseLong(code)
        if (n >= CODES) return null
        val out = IntArray(PARTS + 1)
        out[PARTS] = (n % COUNT).toInt()
        n /= COUNT
        for (p in 0 until PARTS) {
            out[p] = SOURCES[(n % SOURCES.size).toInt()]
            n /= SOURCES.size
        }
        return out
    }

    /**
     * A code's colors, for its page: the background, the panels, the guide's program on now, the focus, the text on it
     * and the highlights. What's on screen stays as it is.
     */
    @JvmStatic
    fun swatch(code: String?): IntArray {
        synchronized(this) {
            val keepCustom = custom.clone()
            val keepStyle = style
            val keepCurrent = current
            val keepContrast = highContrast
            try {
                highContrast = false
                if (!readCode(code)) return IntArray(0)
                return intArrayOf(bg, panel, cellNow, tile, ink, text)
            } finally {
                System.arraycopy(keepCustom, 0, custom, 0, custom.size)
                style = keepStyle
                highContrast = keepContrast
                use(keepCurrent)
            }
        }
    }

    /** Custom from a code (or a four-digit one from before designs), saved; false when it isn't one. */
    @JvmStatic
    fun useCode(c: Context, code: String?): Boolean {
        if (!readCode(code)) return false
        save(c)
        return true
    }

    /** Custom from a code on screen (its parts and focus color), not saved yet; false when it isn't one. */
    @JvmStatic
    fun readCode(code: String?): Boolean {
        if (code == null || !code.matches(Regex("\\d{4}|\\d{8}"))) return false
        val f: Int
        if (code.length == 4) {       // background, corners, layout, focus color
            val b = code[0] - '0'
            val r = code[1] - '0'
            val l = code[2] - '0'
            f = code[3] - '0'
            if (b >= OLD_BG.size || r >= OLD_ROUND.size || l >= CUSTOM || f >= COUNT) return false
            fromOld(b, r, l)
        } else {
            var n = java.lang.Long.parseLong(code)
            if (n >= CODES) return false
            f = (n % COUNT).toInt()
            n /= COUNT
            for (p in 0 until PARTS) {
                custom[p] = SOURCES[(n % SOURCES.size).toInt()]
                n /= SOURCES.size
            }
        }
        style = CUSTOM
        use(f)
        return true
    }

    private var preview = -1

    /** Draws as style `s` would (Settings' miniature of the style being changed), then back to the one on screen. */
    @JvmStatic
    fun asStyle(s: Int, draw: Runnable) {
        preview = s
        use(current)
        LiveGuideLayout.applyLayout()
        try {
            draw.run()
        } finally {
            preview = -1
            use(current)
            LiveGuideLayout.applyLayout()
        }
    }

    /** Draws as Custom would with part `p` from design `d` (the pictures of Custom's choices), then back. */
    @JvmStatic
    fun asCustomPart(p: Int, d: Int, draw: Runnable) {
        val was = custom[p]
        custom[p] = source(d)
        preview = CUSTOM
        use(current)
        LiveGuideLayout.applyLayout()
        try {
            draw.run()
        } finally {
            custom[p] = was
            preview = -1
            use(current)
            LiveGuideLayout.applyLayout()
        }
    }

    @JvmStatic
    fun nightStyle(): Int {
        return night
    }

    @JvmStatic
    fun setNight(c: Context, s: Int) {
        night = if (s < -1 || s >= STYLES) -1 else s
        tick(c)
        use(current)
        save(c)
    }

    /**
     * Whether it just turned night or day (sunset and sunrise at the city set, else 6:00 and 18:00) and the style
     * changed with it: the caller draws everything again.
     */
    @JvmStatic
    fun tick(c: Context): Boolean {
        val before = effective()
        if (night < 0 && morning < 0 && late < 0) {
            period = DAY
        } else {
            // Glassio's weather has no sunrise and sunset: 6:00 and 18:00.
            val now = System.currentTimeMillis()
            val t = timeOfDay(now)
            val rise = 6 * 60 * 60_000L
            val set = 18 * 60 * 60_000L
            period = if (t < rise) LATE else if (t >= set) EVENING else if (t < 12 * 60 * 60_000L) MORNING else DAY
        }
        if (effective() == before) return false
        use(current)
        return true
    }

    /** Time of day (ms since local midnight) of an instant. */
    private fun timeOfDay(at: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = at
        return ((c.get(Calendar.HOUR_OF_DAY) * 60L + c.get(Calendar.MINUTE)) * 60 + c.get(Calendar.SECOND)) * 1000L
    }

    /**
     * The lettering of the design on screen (Live TV's process only: these are Ui's faces): YouTube TV's, Prime
     * Video's and Plex's Roboto, Netflix's a bold Roboto, Sling's narrower Roboto, Pluto TV's narrower and bolder, NOW's,
     * Sky's, Hulu's and Max's Inter a weight bolder, Glassio's, Apple TV's and Disney+'s Inter as it is.
     */
    @JvmStatic
    fun applyFonts(c: Context) {
        val d = part(LETTERS)
        Ui.restyle(c, family(d), bolder(d))
    }

    /** Design `d`'s typeface family (null: Inter) and how much bolder than Inter's weights. */
    @JvmStatic
    fun family(d: Int): String? {
        return when (d) {
            YOUTUBE, PRIME, PLEX, NETFLIX -> "sans-serif"
            SLING, PLUTO -> "sans-serif-condensed"
            else -> null
        }
    }

    @JvmStatic
    fun bolder(d: Int): Int {
        return when (d) {
            NOW, SKY, HULU, MAX, NETFLIX, PLUTO -> 100
            else -> 0
        }
    }

    @JvmStatic
    fun styleName(i: Int): String {
        return when (i) {
            APPLE -> "Apple TV"
            YOUTUBE -> "YouTube TV"
            NOW -> "NOW"
            SKY -> "Sky"
            SLING -> "Sling"
            HULU -> "Hulu"
            CUSTOM -> Ui.tr("Personalizado", "Custom")
            NETFLIX -> "Netflix"
            PRIME -> "Prime Video"
            DISNEY -> "Disney+"
            MAX -> "Max"
            PLEX -> "Plex"
            PLUTO -> "Pluto TV"
            CINEMA -> Ui.tr("Tema do Glassio", "Glassio theme")
            -1 -> Ui.tr("Desligado", "Off")
            else -> "Glassio"
        }
    }

    /** What a design looks like, in a few words (the setting's line). */
    @JvmStatic
    fun styleAbout(i: Int): String {
        val all = styleWords(i)
        // With the Apple TV look every design has the same player: what is said of its info bar is left out.
        return if (appleGlass() && all.contains("; ")) all.substringBefore("; ") + "." else all
    }

    private fun styleWords(i: Int): String {
        return when (i) {
            CINEMA -> Ui.tr("Segue o tema do Glassio (vidro, preto ou claro): seleção branca, cantos redondos" + (if (appleGlass()) "." else ", botões com nome no player."),
                "Follows Glassio's theme (glass, black or light): a white selection, round corners" + (if (appleGlass()) "." else ", named buttons in the player."))
            APPLE -> Ui.tr("Vidro claro sobre azul profundo, foco branco, cantos bem redondos; a barra num cartão de vidro.",
                "Clear glass over deep blue, a white focus, very round corners; the info bar on a floating glass card.")
            YOUTUBE -> Ui.tr("Quase preto, foco branco, detalhes vermelhos, letras Roboto.",
                "Near black, a white focus, red details, Roboto lettering.")
            NOW -> Ui.tr("Preto e roxo, foco verde-água.",
                "Black and purple, a teal focus.")
            SKY -> Ui.tr("O azul do Sky Q, foco azul vivo, cantos retos; a barra numa faixa.",
                "Sky Q's blue, a bright blue focus, square corners; the info bar on a band.")
            SLING -> Ui.tr("Azul-marinho, foco amarelo, letras estreitas.",
                "Navy, a yellow focus, narrow lettering.")
            HULU -> Ui.tr("Preto, foco verde.",
                "Black, a green focus.")
            NETFLIX -> Ui.tr("Quase preto, foco vermelho, cantos quase retos, letras fortes; a barra com sombra à esquerda.",
                "Near black, a red focus, nearly square corners, bold lettering; the info bar shaded from the left.")
            PRIME -> Ui.tr("Azul-marinho profundo, foco azul vivo.",
                "Deep navy, a bright blue focus.")
            DISNEY -> Ui.tr("Azul-real que vira noite, vidro com borda clara, foco azul; a barra num cartão de vidro.",
                "Royal blue into night, glass with a light edge, a blue focus; the info bar on a glass card.")
            MAX -> Ui.tr("Preto que vira azul profundo, foco azul.",
                "Black into deep blue, a blue focus.")
            PLEX -> Ui.tr("Cinza-escuro, foco âmbar; a barra numa faixa.",
                "Dark grey, an amber focus; the info bar on a band.")
            PLUTO -> Ui.tr("Preto, foco amarelo, letras estreitas e fortes; a barra numa faixa.",
                "Black, a yellow focus, narrow bold lettering; the info bar on a band.")
            CUSTOM -> Ui.tr("O seu: cada parte de um design, em Mais opções.",
                "Yours: each part from any design, under More options.")
            else -> Ui.tr("O do Glassio: vidro claro sobre grafite, o foco na cor escolhida (branco).",
                "Glassio's own: clear glass over graphite, the focus in the color you pick (white).")
        }
    }

    /**
     * The info bar as the design on screen draws it, in miniature in `r`: a picture, the fade into the background,
     * the panel (infoBar), bars for the title and the details, the progress and the buttons with the focus on one.
     */
    @JvmStatic
    fun drawInfoSample(c: Canvas, r: RectF, p: Paint) {
        val s = r.width() / 1920f
        c.save()
        c.clipRect(r)
        c.translate(r.left, r.top)
        c.scale(s, s)
        p.color = 0xFF000000.toInt()        // a shader takes the paint's alpha: opaque, whatever the last picture left
        p.shader = LinearGradient(0f, 0f, 1920f, 1080f, 0xFF5A6E86.toInt(), 0xFF1A2230.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 1920f, 1080f, p)
        val base = bg and 0x00FFFFFF
        p.shader = LinearGradient(0f, 480f, 0f, 1080f, intArrayOf(base, 0xB3000000.toInt() or base, 0xF2000000.toInt() or base),
            floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 480f, 1920f, 1080f, p)
        p.shader = null
        val box = RectF()
        when (infoBar()) {
            BAR_CARD -> {
                val rr = if (infoStyle() == DISNEY) 28f else 44f
                box.set(56f, 596f, 1864f, 1044f)
                p.color = (bgTop and 0x00FFFFFF) or 0x8C000000.toInt()
                c.drawRoundRect(box, rr, rr, p)
                p.color = 0x1AFFFFFF
                c.drawRoundRect(box, rr, rr, p)
            }
            BAR_BAND_LINE, BAR_BAND -> {
                p.shader = LinearGradient(0f, 590f, 0f, 1080f, (bgTop and 0x00FFFFFF) or 0xF0000000.toInt(),
                    base or 0xFA000000.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 590f, 1920f, 1080f, p)
                p.shader = null
                if (infoBar() == BAR_BAND_LINE) {
                    p.color = tile
                    c.drawRect(0f, 590f, 1920f, 594f, p)
                }
            }
            BAR_SIDE -> {
                p.shader = ComposeShader(
                    LinearGradient(0f, 0f, 1190f, 0f, base or 0xE6000000.toInt(), base, Shader.TileMode.CLAMP),
                    LinearGradient(0f, 480f, 0f, 720f, 0, 0xFF000000.toInt(), Shader.TileMode.CLAMP),
                    PorterDuff.Mode.DST_IN)
                c.drawRect(0f, 480f, 1190f, 1080f, p)
                p.shader = null
            }
            else -> {}
        }
        // The title, the details, the bar and the tabs, the focus on the first, as the player has them.
        p.color = 0xF2FFFFFF.toInt()
        c.drawRoundRect(96f, 690f, 960f, 756f, 14f, 14f, p)
        p.color = 0x99FFFFFF.toInt()
        c.drawRoundRect(96f, 780f, 700f, 804f, 10f, 10f, p)
        p.color = 0x40FFFFFF
        c.drawRect(96f, 876f, 1824f, 884f, p)
        p.color = text
        c.drawRect(96f, 876f, 1120f, 884f, p)
        val br = panelRound(14f)
        for (i in 0 until 5) {
            val x = 96f + i * 204
            p.color = if (i == 0) tile else (card and 0x00FFFFFF) or 0xF0000000.toInt()
            c.drawRoundRect(x, 944f, x + 190, 1008f, br, br, p)
        }
        c.restore()
    }

    /** The channel list's panel: a dark slab, a floating card of glass, a solid band with a line, a shade. */
    const val LIST_SLAB = 0
    const val LIST_GLASS = 1
    const val LIST_BAND = 2
    const val LIST_SHADE = 3

    /**
     * The channel list's panel, with the guide's design (the list and search go with the guide): Apple TV's and
     * Disney+'s a floating card of glass, Sky's, Sling's, Plex's and Pluto TV's a solid band with a line of the focus
     * color at its edge, Netflix's, Max's and Hulu's a shade fading to the right; Glassio's, YouTube TV's, NOW's and
     * Prime Video's the dark slab.
     */
    @JvmStatic
    fun listPanel(): Int {
        return when (layoutStyle()) {
            APPLE, DISNEY -> LIST_GLASS
            SKY, SLING, PLEX, PLUTO -> LIST_BAND
            NETFLIX, MAX, HULU -> LIST_SHADE
            else -> LIST_SLAB
        }
    }

    /**
     * Whether the focus in the channel list and search is a ring of the focus color around a lit tile (Netflix's,
     * Max's and Plex's), not the tile filled with it.
     */
    @JvmStatic
    fun ringFocus(): Boolean {
        val d = layoutStyle()
        return d == NETFLIX || d == MAX || d == PLEX
    }

    /** A part's name (Custom's rows). */
    @JvmStatic
    fun partName(p: Int): String {
        return when (p) {
            FOCUS -> Ui.tr("Foco", "Focus")
            CORNERS -> Ui.tr("Cantos", "Corners")
            GUIDE -> Ui.tr("Guia", "Guide")
            INFO -> Ui.tr("Barra de informações", "Info bar")
            LETTERS -> Ui.tr("Letras", "Lettering")
            else -> Ui.tr("Cores", "Colors")
        }
    }

    /** What a part is (its row's line). */
    @JvmStatic
    fun partAbout(p: Int): String {
        return when (p) {
            FOCUS -> Ui.tr("De qual design vem o foco e o texto nele; o do Glassio tem a cor do foco escolhida (← → para trocar).",
                "Whose focus, and the text on it; Glassio's takes the focus color you pick (← → to change it).")
            CORNERS -> Ui.tr("De qual design vem o quanto os blocos e o foco são redondos (← → para trocar).",
                "Whose corners: how round the tiles and the focus are (← → to change it).")
            GUIDE -> Ui.tr("De qual design vem o guia: onde ficam o vídeo e os detalhes, as linhas, as horas (← → para trocar).",
                "Whose guide: where the video and the details are, the rows, the hours across (← → to change it).")
            INFO -> Ui.tr("De qual design vem a barra que aparece sobre o canal ao assistir (← → para trocar).",
                "Whose info bar, the one over the channel as you watch (← → to change it).")
            LETTERS -> Ui.tr("De qual design vêm as letras (← → para trocar).", "Whose lettering (← → to change it).")
            else -> Ui.tr("De qual design vêm o fundo, os blocos e as cores do guia (← → para trocar).",
                "Whose background, tiles and guide colors (← → to change it).")
        }
    }

    /** The page's background, at `alpha` (pages fading in). */
    @JvmStatic
    fun background(c: Canvas, w: Int, h: Int, alpha: Float) {
        val pic = ground()
        if (pic != null) {
            groundPaint.alpha = Math.round(255 * Math.max(0f, Math.min(1f, alpha)))
            groundBox.set(0f, 0f, w.toFloat(), h.toFloat())
            c.drawBitmap(pic, null, groundBox, groundPaint)
            return
        }
        if (bgTop == bg) {
            c.drawColor(Ui.alpha(bg, alpha))
            return
        }
        if (bgPaint == null || bgH != h || bgFor != effective()) {
            val paint = Paint()
            paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), bgTop, bg, Shader.TileMode.CLAMP)
            bgPaint = paint
            bgH = h
            bgFor = effective()
        }
        bgPaint!!.alpha = Math.round(255 * Math.max(0f, Math.min(1f, alpha)))
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint!!)
    }

    /** Settings › Home's picture behind pages (read as the theme is). */
    @JvmField var groundOn = true
    private var groundFile: File? = null
    private var groundPic: android.graphics.Bitmap? = null
    private var groundAt = 0L
    private var groundLooked = -10_000L
    private val groundPaint: Paint by lazy { Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG) }
    private val groundBox: RectF by lazy { RectF() }

    /** Whether the pages stand on Home's picture: the Glassio theme design in a glass theme. */
    @JvmStatic
    fun hasGround(): Boolean = ground() != null

    /**
     * The picture behind Glassio's pages, as the home screen left it (ui/HomeGround): the same one behind these. The home
     * screen writes it as it's left, a moment after Live TV opens: looked at again now and then.
     */
    private fun ground(): android.graphics.Bitmap? {
        if (!groundOn || look != LOOK_GLASS || highContrast || part(COLORS) != CINEMA) return null
        val f = groundFile ?: return null
        val now = android.os.SystemClock.uptimeMillis()
        if (now - groundLooked > 2000) {
            groundLooked = now
            val at = f.lastModified()
            if (at != groundAt) {
                groundAt = at
                groundPic = if (at == 0L) null else android.graphics.BitmapFactory.decodeFile(f.path)
            }
        }
        return groundPic
    }

    private var bgPaint: Paint? = null
    private var bgH = 0
    private var bgFor = -1

    /** The light edge's pen, made as it's first needed (the design's code is checked in tests, without Android). */
    private var rimPen: Paint? = null

    /** A tile at rest: its light edge, `width` thick, when the design has one (glass). */
    @JvmStatic
    fun rim(c: Canvas, r: RectF, radius: Float, width: Float) {
        if (rim == 0) return
        if (rimPen == null) {
            val pen = Paint(Paint.ANTI_ALIAS_FLAG)
            pen.style = Paint.Style.STROKE
            rimPen = pen
        }
        rimPen!!.strokeWidth = width
        drawRim(c, r, radius, rimPen!!)
    }

    /** A tile's light edge, when the style has one (glass). */
    @JvmStatic
    fun drawRim(c: Canvas, r: RectF, radius: Float, stroke: Paint) {
        if (rim == 0) return
        stroke.shader = null
        stroke.color = rim
        c.drawRoundRect(r, radius, radius, stroke)
    }

    /** The text on a tile: white at rest, the focus' ink as the focus covers it (`f`, 0 to 1). */
    @JvmStatic
    fun onTile(idle: Int, f: Float): Int {
        if (f <= 0) return idle
        if (f >= 1) return ink
        val a = idle
        val b = ink
        val aa = a ushr 24
        val ar = (a shr 16) and 255
        val ag = (a shr 8) and 255
        val ab = a and 255
        val ba = b ushr 24
        val br = (b shr 16) and 255
        val bg2 = (b shr 8) and 255
        val bb = b and 255
        return (Math.round(aa + (ba - aa) * f) shl 24) or (Math.round(ar + (br - ar) * f) shl 16) or
            (Math.round(ag + (bg2 - ag) * f) shl 8) or Math.round(ab + (bb - ab) * f)
    }

    @JvmStatic
    fun name(i: Int): String {
        return when (i) {
            1 -> Ui.tr("Dourado", "Gold")
            2 -> Ui.tr("Azul", "Blue")
            3 -> Ui.tr("Verde", "Green")
            4 -> Ui.tr("Roxo", "Purple")
            5 -> Ui.tr("Grafite", "Graphite")
            6 -> Ui.tr("Branco", "White")
            else -> Ui.tr("Vermelho", "Red")
        }
    }

    @JvmStatic
    fun current(): Int {
        return current
    }

    /** Reads the theme in use (each process, as it starts). */
    /** When the file was last read (its time then): another process may change it (a design from the phone page). */
    private var loadedAt: Long = -1

    /** Whether the design file changed since it was read here. */
    @JvmStatic
    fun changedElsewhere(c: Context): Boolean {
        return file(c).lastModified() != loadedAt || themeFile(c).lastModified() != themeLoadedAt ||
            motionApple != File(c.applicationContext.filesDir, "ui_apple").exists()
    }

    @JvmStatic
    fun load(c: Context) {
        var i = WHITE
        var s = CINEMA      // a new install; one with a file keeps what it chose
        val f = file(c)
        loadedAt = f.lastModified()
        readThemeFile(c)
        if (f.exists()) {
            s = ZERO
            try {
                FileInputStream(f).use { input ->
                    val parts = Xtream.read(input).jtrim().jsplit(",")
                    i = Integer.parseInt(parts[0].jtrim())
                    if (parts.size > 1) s = Integer.parseInt(parts[1].jtrim())
                    night = if (parts.size > 2) Integer.parseInt(parts[2].jtrim()) else -1
                    morning = if (parts.size > 7) Integer.parseInt(parts[6].jtrim()) else -1
                    late = if (parts.size > 7) Integer.parseInt(parts[7].jtrim()) else -1
                    if (parts.size >= 8 + PARTS) {        // Custom's parts
                        for (p in 0 until PARTS) custom[p] = source(Integer.parseInt(parts[8 + p].jtrim()))
                    } else if (parts.size > 5) {      // saved before designs: its background, corners and layout
                        fromOld(Integer.parseInt(parts[3].jtrim()), Integer.parseInt(parts[4].jtrim()), Integer.parseInt(parts[5].jtrim()))
                    }
                }
            } catch (ignored: IOException) {
            } catch (ignored: RuntimeException) {
            }
        }
        style = if (s < 0 || s >= STYLES) ZERO else s
        if (night < -1 || night >= STYLES) night = -1
        if (morning < -1 || morning >= STYLES) morning = -1
        if (late < -1 || late >= STYLES) late = -1
        tick(c)
        highContrast = LiveOptions.highContrast(c)
        Ui.textScale = LiveOptions.textScale(c)
        LiveBadge.inLook = LiveOptions.badgesInLook(c)
        groundOn = LiveOptions.homeGround(c)
        groundFile = File(c.applicationContext.filesDir, com.glasslauncher.tv.ui.HomeGround.FILE)
        accent = com.glasslauncher.tv.ui.accentArgb(c.applicationContext
            .getSharedPreferences("glass", Context.MODE_MULTI_PROCESS).getString("accent", "red"))
        use(i)
    }

    @JvmStatic
    fun set(c: Context, i: Int) {
        use(i)
        save(c)
    }

    /**
     * Settings › Look & motion › Live TV matches Glassio: Live TV in the home screen's own design (Glassio 3) at every
     * hour, the design it had kept to come back to; off, that one again. From either process (the file is shared).
     */
    @JvmStatic
    fun matchGlassio(c: Context, on: Boolean) {
        val before = File(c.applicationContext.filesDir, "live-theme-before.txt")
        load(c)
        if (on) {
            if (style == CINEMA && night == -1 && morning == -1 && late == -1) return
            if (file(c).exists()) {
                try {
                    FileInputStream(file(c)).use { input -> Xtream.write(before, Xtream.read(input)) }
                } catch (ignored: IOException) {
                }
            }
            style = CINEMA
            late = -1
            morning = late
            night = morning
            use(current)
            save(c)
        } else if (before.exists()) {
            try {
                FileInputStream(before).use { input -> Xtream.write(file(c), Xtream.read(input)) }
            } catch (ignored: IOException) {
            }
            before.delete()
            load(c)
        }
    }

    /** Whether Live TV is in the home screen's design at every hour. */
    @JvmStatic
    fun matchesGlassio(c: Context): Boolean {
        load(c)
        return style == CINEMA && night == -1 && morning == -1 && late == -1
    }

    @JvmStatic
    fun setStyle(c: Context, s: Int) {
        style = if (s < 0 || s >= STYLES) ZERO else s
        use(current)
        save(c)
    }

    private fun save(c: Context) {
        try {
            // Places 3 to 5 were Custom's background, corners and layout before designs: kept, read only from old files.
            val s = StringBuilder().append(current).append(',').append(style).append(',').append(night)
                .append(",0,1,0,").append(morning).append(',').append(late)
            for (p in 0 until PARTS) s.append(',').append(custom[p])
            Xtream.write(file(c), s.toString())
            loadedAt = file(c).lastModified()     // this process's own change
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the theme")
        }
    }

    private fun use(i: Int) {
        current = if (i < 0 || i >= COUNT) 0 else i
        tile = TILES[current]
        text = TEXTS[current]
        colors(part(COLORS))
        focus(part(FOCUS))
        round = corners(part(CORNERS))
        val sa = surface ushr 24
        val pr = (((bgTop shr 16) and 255) * (255 - sa) + ((surface shr 16) and 255) * sa) / 255
        val pg = (((bgTop shr 8) and 255) * (255 - sa) + ((surface shr 8) and 255) * sa) / 255
        val pb = ((bgTop and 255) * (255 - sa) + (surface and 255) * sa) / 255
        panel = 0xFF000000.toInt() or (pr shl 16) or (pg shl 8) or pb
        railColor = mix(bgTop, panel, 0.5f)
        column = 0xFF000000.toInt() or (bgTop and 0x00FFFFFF)
        card = panel
        pane = mix(bgTop, bg, 0.5f)
        if (highContrast) contrastColors()
    }

    /** High contrast (Settings › Design): over whichever design, black and solid, white edges, a yellow focus with black on it. */
    @JvmField @Volatile var highContrast = false

    /** High contrast on or off, the design's colors made again. */
    @JvmStatic
    fun contrast(on: Boolean) {
        highContrast = on
        use(current)
    }

    private fun contrastColors() {
        bgTop = 0xFF000000.toInt()
        bg = bgTop
        surface = 0x40FFFFFF
        cellNow = 0xFF2A2A2A.toInt()
        cellLater = 0xFF161616.toInt()
        cellPast = 0xFF000000.toInt()
        rim = 0xC0FFFFFF.toInt()
        tile = 0xFFFFD60A.toInt()
        ink = 0xFF000000.toInt()
        text = 0xFFFFD60A.toInt()
        panel = 0xFF0A0A0A.toInt()
        card = panel
        railColor = 0xFF000000.toInt()
        column = 0xFF000000.toInt()
        pane = 0xFF000000.toInt()
    }

    /** Design `d`'s colors: the background, the tiles at rest, the guide's programs, the glass edge. */
    private fun colors(d: Int) {
        rim = 0
        when (d) {
            CINEMA -> {    // Glassio's theme: the glass looks near-black with a glass edge, Black black, Black on white light
                if (look == LOOK_LIGHT) {
                    bgTop = 0xFFF2F2F5.toInt(); bg = bgTop
                    surface = 0x14000000
                    cellNow = 0xFFFFFFFF.toInt()
                    cellLater = 0xFFEAEAEE.toInt()
                    cellPast = 0xFFDCDCE0.toInt()
                    rim = 0x14000000
                } else if (look == LOOK_BLACK) {
                    bgTop = 0xFF000000.toInt(); bg = bgTop
                    surface = 0x1FFFFFFF
                    cellNow = 0xFF2A2A2F.toInt()
                    cellLater = 0xFF1C1C1F.toInt()
                    cellPast = 0xFF141416.toInt()
                } else {
                    bgTop = 0xFF0B0B0D.toInt(); bg = bgTop
                    surface = 0x1FFFFFFF
                    cellNow = 0xFF2A2A2F.toInt()
                    cellLater = 0xFF1C1C1F.toInt()
                    cellPast = 0xFF141416.toInt()
                    rim = 0x1AFFFFFF
                }
            }
            APPLE -> {     // Liquid Glass: light glass tiles with a bright edge over deep blue
                bgTop = 0xFF1C2742.toInt()
                bg = 0xFF06070B.toInt()
                surface = 0x24FFFFFF
                cellNow = 0x33FFFFFF
                cellLater = 0x1FFFFFFF
                cellPast = 0x0FFFFFFF
                rim = 0x2EFFFFFF
            }
            YOUTUBE -> {   // flat near-black
                bgTop = 0xFF0F0F0F.toInt(); bg = bgTop
                surface = 0x1AFFFFFF
                cellNow = 0xFF2A2A2A.toInt()
                cellLater = 0xFF212121.toInt()
                cellPast = 0xFF161616.toInt()
            }
            NOW -> {       // black into purple
                bgTop = 0xFF1E1236.toInt()
                bg = 0xFF050308.toInt()
                surface = 0x1FFFFFFF
                cellNow = 0xFF2B2245.toInt()
                cellLater = 0xFF1F1933.toInt()
                cellPast = 0xFF130F20.toInt()
            }
            SKY -> {       // Sky Q's blue
                bgTop = 0xFF0E3270.toInt()
                bg = 0xFF030B1F.toInt()
                surface = 0x1F8FB8FF
                cellNow = 0xFF1A3F7A.toInt()
                cellLater = 0xFF12305F.toInt()
                cellPast = 0xFF0A1C3C.toInt()
            }
            SLING -> {     // navy
                bgTop = 0xFF0A1322.toInt(); bg = bgTop
                surface = 0x1F9FB8E0
                cellNow = 0xFF22324F.toInt()
                cellLater = 0xFF19253D.toInt()
                cellPast = 0xFF101929.toInt()
            }
            HULU -> {      // black
                bgTop = 0xFF0B0C0F.toInt(); bg = bgTop
                surface = 0x1AFFFFFF
                cellNow = 0xFF262931.toInt()
                cellLater = 0xFF1C1E23.toInt()
                cellPast = 0xFF131418.toInt()
            }
            NETFLIX -> {   // near black
                bgTop = 0xFF141414.toInt(); bg = bgTop
                surface = 0x1AFFFFFF
                cellNow = 0xFF2B2B2B.toInt()
                cellLater = 0xFF222222.toInt()
                cellPast = 0xFF181818.toInt()
            }
            PRIME -> {     // deep navy
                bgTop = 0xFF1B2733.toInt()
                bg = 0xFF0B1118.toInt()
                surface = 0x1F9EC4E6
                cellNow = 0xFF233140.toInt()
                cellLater = 0xFF1A2632.toInt()
                cellPast = 0xFF111A23.toInt()
            }
            DISNEY -> {    // royal blue into night, glass with a light edge
                bgTop = 0xFF14307A.toInt()
                bg = 0xFF040714.toInt()
                surface = 0x24FFFFFF
                cellNow = 0x33FFFFFF
                cellLater = 0x1FFFFFFF
                cellPast = 0x0FFFFFFF
                rim = 0x33FFFFFF
            }
            MAX -> {       // black into deep blue
                bgTop = 0xFF0B1650.toInt()
                bg = 0xFF02040F.toInt()
                surface = 0x1F94A8FF
                cellNow = 0xFF1B2660.toInt()
                cellLater = 0xFF141D4A.toInt()
                cellPast = 0xFF0C1232.toInt()
            }
            PLEX -> {      // dark grey
                bgTop = 0xFF2A2A2A.toInt()
                bg = 0xFF141414.toInt()
                surface = 0x1AFFFFFF
                cellNow = 0xFF333333.toInt()
                cellLater = 0xFF2A2A2A.toInt()
                cellPast = 0xFF1E1E1E.toInt()
            }
            PLUTO -> {     // black
                bgTop = 0xFF101010.toInt()
                bg = 0xFF000000.toInt()
                surface = 0x1AFFFFFF
                cellNow = 0xFF262626.toInt()
                cellLater = 0xFF1C1C1C.toInt()
                cellPast = 0xFF121212.toInt()
            }
            else -> {        // Glassio: clear glass tiles with a light edge over graphite
                bgTop = 0xFF2B2B30.toInt()
                bg = 0xFF0E0E11.toInt()
                surface = 0x24FFFFFF
                cellNow = 0x33FFFFFF
                cellLater = 0x1FFFFFFF
                cellPast = 0x0FFFFFFF
                rim = 0x2EFFFFFF
            }
        }
    }

    /** Design `d`'s focus, the text on it and its highlights (Glassio's: the focus color picked). */
    private fun focus(d: Int) {
        when (d) {
            APPLE -> { tile = 0xF2F5F5F7.toInt(); ink = 0xFF1C1C1E.toInt(); text = 0xFF64D2FF.toInt() }     // white
            YOUTUBE -> { tile = 0xFFF1F1F1.toInt(); ink = 0xFF0F0F0F.toInt(); text = 0xFFFF4E45.toInt() }   // white, red
            NOW -> { tile = 0xFF16C7B0.toInt(); ink = 0xFF041210.toInt(); text = 0xFF3FE0CB.toInt() }       // teal
            SKY -> { tile = 0xFF1E7BF2.toInt(); ink = 0xFFF5F5F7.toInt(); text = 0xFF8EC0FF.toInt() }       // bright blue
            SLING -> { tile = 0xFFFFC21A.toInt(); ink = 0xFF0A1322.toInt(); text = 0xFFFFC21A.toInt() }     // yellow
            HULU -> { tile = 0xFF1CE783.toInt(); ink = 0xFF0B0C0F.toInt(); text = 0xFF1CE783.toInt() }      // green
            NETFLIX -> { tile = 0xFFE50914.toInt(); ink = 0xFFFFFFFF.toInt(); text = 0xFFFF3D47.toInt() }   // red
            PRIME -> { tile = 0xFF1A98FF.toInt(); ink = 0xFFFFFFFF.toInt(); text = 0xFF5AB4FF.toInt() }     // bright blue
            DISNEY -> { tile = 0xFF0072D2.toInt(); ink = 0xFFFFFFFF.toInt(); text = 0xFF6FC3FF.toInt() }    // Disney's blue
            MAX -> { tile = 0xFF002BE7.toInt(); ink = 0xFFFFFFFF.toInt(); text = 0xFF7D96FF.toInt() }       // Max's blue
            PLEX -> { tile = 0xFFE5A00D.toInt(); ink = 0xFF1F1F1F.toInt(); text = 0xFFF0B429.toInt() }      // amber
            PLUTO -> { tile = 0xFFFFF200.toInt(); ink = 0xFF000000.toInt(); text = 0xFFFFF200.toInt() }     // yellow
            CINEMA -> {    // white (near-black on the light look); red only for what's live
                if (look == LOOK_LIGHT) { tile = 0xFF111114.toInt(); ink = 0xFFFFFFFF.toInt(); text = 0xFF3A3A40.toInt() }
                else { tile = 0xFFFFFFFF.toInt(); ink = 0xFF0B0B0D.toInt(); text = 0xFFD0D0D4.toInt() }
            }
            else -> {      // the color picked; a light one (white) takes dark text on it
                val lum = ((tile shr 16) and 255) * 3 + ((tile shr 8) and 255) * 6 + (tile and 255)
                ink = if (lum > 1700) 0xFF1C1C1E.toInt() else 0xFFF5F5F7.toInt()
            }
        }
    }

    /** How round design `d`'s corners are (1: about Glassio's home screen's lists). */
    private fun corners(d: Int): Float {
        return when (d) {
            CINEMA -> 1.5f     // the design language: rounder, as the phone remote and the home screen
            APPLE -> 1.8f
            YOUTUBE -> 1.1f
            NOW, HULU -> 1.3f
            SKY -> 0.45f
            SLING -> 0.8f
            NETFLIX -> 0.55f
            PRIME, MAX -> 0.9f
            DISNEY -> 1.2f
            PLEX -> 0.7f
            PLUTO -> 0.6f
            else -> 1.5f       // Glassio: round like the home screen's
        }
    }

    /** Between two opaque colors (`f` 0 is `a`). */
    private fun mix(a: Int, b: Int, f: Float): Int {
        val r = Math.round(((a shr 16) and 255) + (((b shr 16) and 255) - ((a shr 16) and 255)) * f)
        val g = Math.round(((a shr 8) and 255) + (((b shr 8) and 255) - ((a shr 8) and 255)) * f)
        val bl = Math.round((a and 255) + ((b and 255) - (a and 255)) * f)
        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or bl
    }

    /** A dialog in the theme: its list's focus on the theme's tile instead of the system's grey. */
    /** Glassio's Dialog style (Settings › Look & motion) is Modern: from the main app's file, Modern when there's none. */
    @JvmStatic
    fun modernDialogs(c: Context): Boolean {
        val f = File(c.applicationContext.filesDir, "dialog_style")
        if (!f.exists()) return true
        try {
            FileInputStream(f).use { input -> return "classic" != Xtream.read(input).jtrim() }
        } catch (e: IOException) {
            return true
        }
    }

    @JvmStatic
    fun dialog(c: Context): AlertDialog.Builder {
        return object : AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert) {
            private var title: CharSequence? = null

            override fun setTitle(t: CharSequence?): AlertDialog.Builder {
                title = t
                return super.setTitle(t)
            }

            override fun create(): AlertDialog {
                val modern = modernDialogs(c)
                // Modern: the title centred in Glassio's lettering, as its own sheets have it.
                val title = title
                if (modern && title != null && title.length > 0) {
                    val dpx = c.resources.displayMetrics.density
                    val t = TextView(c)
                    t.text = title
                    t.setTextColor(0xFFF5F5F7.toInt())
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                    if (Ui.semibold != null) t.typeface = Ui.semibold
                    t.gravity = Gravity.CENTER
                    val p = Math.round(22 * dpx)
                    t.setPadding(p, Math.round(24 * dpx), p, Math.round(10 * dpx))
                    setCustomTitle(t)
                }
                val d = super.create()
                if (modern && d.window != null) d.window!!.setDimAmount(0.62f)
                val list = d.listView
                if (list != null) {
                    list.selector = selector(c)
                    list.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                        override fun onChildViewAdded(parent: View, child: View) {
                            if (child is TextView) child.setTextColor(onFocus())
                        }

                        override fun onChildViewRemoved(parent: View, child: View) {}
                    })
                }
                val dp = c.resources.displayMetrics.density
                val card = if (glassio()) GradientDrawable()
                    else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(panel, bg))
                if (glassio()) {      // Glassio: its dialogs' dark glass with the light edge
                    card.setColor(sheet())
                    card.setStroke(Math.max(1, Math.round(0.8f * dp)), sheetRim())
                }
                card.cornerRadius = if (modernDialogs(c)) 28 * dp else panelRound(24 * dp)
                if (d.window != null) d.window!!.setBackgroundDrawable(card)
                // Its buttons (made as it shows): the focused one on the theme's tile too, not the system's white.
                d.setOnShowListener {
                    for (which in intArrayOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) {
                        val b: Button = d.getButton(which) ?: continue
                        b.background = button(c)
                        b.setTextColor(onFocus())
                    }
                }
                return d
            }
        }
    }

    /** White text, the focus' ink when focused. */
    private fun onFocus(): ColorStateList {
        return ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_pressed),
            intArrayOf(android.R.attr.state_selected), intArrayOf()), intArrayOf(ink, ink, ink, 0xFFF5F5F7.toInt()))
    }

    private fun selector(c: Context): StateListDrawable {
        val dp = c.resources.displayMetrics.density
        val plate = GradientDrawable()
        plate.setColor(tile)
        plate.cornerRadius = Math.min(14f, 10 * round) * dp
        // Inset from the card's edges, as Glassio's own lists: a plate under the row, not a band across the card.
        val on: Drawable = InsetDrawable(plate,
            Math.round(12 * dp), Math.round(3 * dp), Math.round(12 * dp), Math.round(3 * dp))
        val s = StateListDrawable()
        s.addState(intArrayOf(android.R.attr.state_focused), on)
        s.addState(intArrayOf(android.R.attr.state_pressed), on)
        s.addState(intArrayOf(android.R.attr.state_selected), on)
        s.addState(IntArray(0), ColorDrawable(0))
        return s
    }

    /** A dialog button: a pill, the theme's tile when focused, a faint one otherwise. */
    private fun button(c: Context): StateListDrawable {
        val r = 28 * Math.min(1f, round) * c.resources.displayMetrics.density
        val on = GradientDrawable()
        val off = GradientDrawable()
        on.setColor(tile)
        on.cornerRadius = r
        off.setColor(surface or 0x0F000000)
        off.cornerRadius = r
        val s = StateListDrawable()
        s.addState(intArrayOf(android.R.attr.state_focused), on)
        s.addState(intArrayOf(android.R.attr.state_pressed), on)
        s.addState(IntArray(0), off)
        return s
    }

    private fun file(c: Context): File {
        return File(c.applicationContext.filesDir, "live-theme.txt")
    }
}
