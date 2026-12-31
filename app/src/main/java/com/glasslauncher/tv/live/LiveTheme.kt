package com.glasslauncher.tv.live

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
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
    fun liveText(): Int = readable(live(), bg)

    /** LIVE and what's on now: the design's own red, the profile's accent in Glassio's designs. */
    @JvmStatic
    fun live(): Int = if (highContrast || !::colorsOf.isInitialized || colorsOf.live == 0) accent else colorsOf.live

    /** The words on it. */
    @JvmStatic
    fun liveInk(): Int = if (highContrast || !::colorsOf.isInitialized || colorsOf.live == 0) (if (luminance(live()) > 0.4f) 0xFF101214.toInt() else readable(0xFFFFFFFF.toInt(), live())) else colorsOf.liveInk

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

    fun luminance(c: Int): Float {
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
    fun ownDesign(): Boolean = part(COLORS) == CINEMA && cinema() && part(CORNERS) == CINEMA

    /**
     * The Apple TV look in the Glassio theme design: tiles and panels without their light edge at rest, what's selected
     * lifted with its shadow (never a ring). The other designs keep their own.
     */
    @JvmStatic
    fun apple(): Boolean {
        return pageApple && cinema()
    }

    /** Text on the page, the guide or a panel: the design's (near-black on a light one). */
    @JvmStatic
    fun fg(): Int {
        if (highContrast) return 0xFFF5F5F7.toInt()
        if (part(COLORS) == CINEMA) return if (lightPage()) 0xFF111114.toInt() else 0xFFF5F5F7.toInt()
        return if (over) 0xFFF5F5F7.toInt() else colorsOf.fg
    }

    /** Quieter text on the page. */
    @JvmStatic
    fun fg2(): Int {
        if (highContrast) return 0xFFB3B3B8.toInt()
        if (part(COLORS) == CINEMA) return if (lightPage()) 0xFF5A5A60.toInt() else 0xFFB3B3B8.toInt()
        return if (over) 0xFFB3B3B8.toInt() else colorsOf.fg2
    }

    /**
     * A white (or see-through white) drawn on the page, the guide or a panel, for the look on screen: on a light one
     * the same in near-black, so it reads on white; in a design with words of its own colour, that; otherwise as it is.
     * Colours that aren't white stay as they are.
     */
    @JvmStatic
    fun pg(c: Int): Int {
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        val white = r >= 0xE0 && g >= 0xE0 && b >= 0xE0
        val grey = !white && r >= 0xA0 && Math.abs(r - g) < 12 && Math.abs(r - b) < 12
        if (!white && !grey) return c
        val a = c and 0xFF000000.toInt()
        if (!lightPage()) {
            if (highContrast || over || part(COLORS) == CINEMA) return c
            val faint = (c ushr 24) in 0x70..0xD8      // a quieter word, by being see-through
            if (part(COLORS) == TELETEXT) return if (grey || faint) colorsOf.fg2 else a or (colorsOf.fg and 0x00FFFFFF)
            return a or ((if (white) colorsOf.fg else colorsOf.fg2) and 0x00FFFFFF)
        }
        if (white) return a or (fg() and 0x00FFFFFF)
        // A light grey (quieter text): the matching dark grey, as far from black as it was from white.
        if (part(COLORS) == NEWSPAPER) return a or (fg2() and 0x00FFFFFF)
        val v = Math.max(0x10, 0xFF - r + 0x10)
        return a or (v shl 16) or (v shl 8) or v
    }

    /** Text over the video or a picture: always white. */
    @JvmStatic
    fun fgOver(): Int {
        return 0xFFFFFFFF.toInt()
    }

    /** A light page is on screen: the Glassio theme design with Glassio's Black on white, or Newspaper. */
    @JvmStatic
    fun lightPage(): Boolean {
        if (highContrast || over) return false
        return part(COLORS) == NEWSPAPER || look == LOOK_LIGHT && part(COLORS) == CINEMA
    }

    /** Newspaper's own paper colour is under the words, not the light theme's grey. */
    fun paper(): Boolean = part(COLORS) == NEWSPAPER

    /** Inside [overVideo] with a light page on: everything but the player is dark there. */
    private var over = false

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

    /** Inside [overVideo] with the light look on: the live player is light there too ([PlayerLook]). */
    @JvmField var overLight = false

    fun darkOver(): IntArray? {
        if (!lightPage()) return null
        overLight = true
        over = true
        val keep = intArrayOf(look, bg, bgTop, surface, card, panel, tile, ink, text, rim, tile2)
        tile2 = 0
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
        overLight = false
        over = false
        look = k[0]; bg = k[1]; bgTop = k[2]; surface = k[3]; card = k[4]; panel = k[5]; tile = k[6]; ink = k[7]; text = k[8]; rim = k[9]; tile2 = k[10]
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
    const val GOOGLE = 15
    const val BROADCAST = 16
    const val SCOREBOARD = 17
    const val NEWSPAPER = 18
    const val TELETEXT = 19
    const val AURORA = 20
    const val CANDLE = 21
    const val CLEAR = 22
    const val EASY = 23
    const val CRAYON = 24
    const val STYLES = 25

    /** The styles in the order the lists show them: Custom last. */
    @JvmField val ORDER = intArrayOf(CINEMA, ZERO, APPLE, YOUTUBE, NETFLIX, PRIME, DISNEY, MAX, HULU, NOW, SKY, SLING, PLEX, PLUTO,
        GOOGLE, BROADCAST, SCOREBOARD, NEWSPAPER, TELETEXT, AURORA, CANDLE, CLEAR, EASY, CRAYON, CUSTOM)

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
    @JvmField val SOURCES = intArrayOf(ZERO, APPLE, YOUTUBE, NOW, SKY, SLING, HULU, NETFLIX, PRIME, DISNEY, MAX, PLEX, PLUTO,
        GOOGLE, BROADCAST, SCOREBOARD, NEWSPAPER, TELETEXT, AURORA, CANDLE, CLEAR, EASY, CRAYON)

    /** A part `p` can come from: for the guide, one design for each size of its rows; else [SOURCES]. */
    @JvmStatic
    fun sources(p: Int): IntArray = if (p == GUIDE) ROW_SOURCES else SOURCES

    /** Custom's rows: Graphite's (medium), Sling's (small), Easy to read's (large). */
    private val ROW_SOURCES = intArrayOf(ZERO, SLING, EASY)

    /** The guide's rows in the design on screen (LiveLook.SMALL…). */
    @JvmStatic
    fun rowSize(): Int = LiveLook.of(part(GUIDE)).rows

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

    /** The design part `p` comes from on screen now (Custom's: the one picked for it; any other: itself). */
    @JvmStatic
    fun part(p: Int): Int {
        val s = effective()
        return if (s == CUSTOM) mine()[p] else s
    }

    /** The made look on screen: this part of the day's own, else the day's ([custom]). */
    private fun mine(): IntArray = (if (preview >= 0 || test >= 0) null else own[whose(period)]) ?: custom

    /** The made looks of the other parts of the day (their parts and the focus colour, as [partsOf]); null: the day's. */
    private val own = arrayOfNulls<IntArray>(4)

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
        own.fill(null)
        custom.fill(ZERO)
        tick(c)
        use(WHITE)
        save(c)
    }

    /**
     * The design whose screens show now: Glassio 3's for every design, in the design's colors, focus, corners and
     * lettering; the player is one for all of them.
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
        return mix(ink, tileSolid(), 0.28f) or 0xFF000000.toInt()
    }

    /** The focus is much like the accent: what's in the accent on it (LIVE, a dot) takes the focus's text color. */
    @JvmStatic
    fun redFocus(): Boolean {
        return near(tileSolid(), live())
    }

    /** What's selected as it comes out on the page (a see-through one takes the page's colour). */
    @JvmStatic
    fun tileSolid(): Int = LiveLook.solid(tile, bg)

    /** Round a picture that's selected: the design's outline, else the colour of what's selected. */
    @JvmStatic
    fun edgeOn(): Int = if (ring != 0) ring or 0xFF000000.toInt() else if (underline != 0) underline else tile

    /** A heading as the design writes it: some in capitals. */
    @JvmStatic
    fun title(s: String): String = if (LiveLook.of(part(LETTERS)).caps) s.uppercase(Locale.getDefault()) else s

    /** The guide stands on the picture that's playing, with no page and no plates (Only the picture). */
    @JvmStatic
    fun clear(): Boolean = part(COLORS) == CLEAR && !highContrast

    /** The page's lights move (Aurora): draw it again now and then. */
    @JvmStatic
    fun moves(): Boolean = !highContrast && LiveLook.of(part(COLORS)).page?.moves == true && !Spring.still

    /** Two colors too alike for one to show on the other. Pure. */
    @JvmStatic
    fun near(a: Int, b: Int): Boolean {
        return Math.abs(((a shr 16) and 255) - ((b shr 16) and 255)) + Math.abs(((a shr 8) and 255) - ((b shr 8) and 255)) +
            Math.abs((a and 255) - (b and 255)) < 150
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
        val t = tileSolid()
        return ((t shr 16) and 255) * 3 + ((t shr 8) and 255) * 6 + (t and 255) > 1700
    }

    /** A channel's logo on the focus gets a dark plate: on a light one, and on a strong colour (a logo has its own). */
    @JvmStatic
    fun plateOnFocus(): Boolean = lightFocus() || strong(tileSolid())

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
    /** What's selected besides its colour (LiveFocus): a second colour, an outline, light or shadow, a bar, a line. */
    @JvmField var tile2 = 0
    @JvmField var tileDown = false
    @JvmField var ring = 0
    @JvmField var ringW = 0f
    @JvmField var glow = 0
    @JvmField var shadow = LiveLook.SOFT
    @JvmField var bar = 0
    @JvmField var barW = 0f
    @JvmField var underline = 0
    /** The design the colours come from. */
    lateinit var colorsOf: LiveLook
        private set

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
        return LiveLook.of(part(CORNERS)).corner >= 14f
    }

    private fun ownCorners(): Boolean = part(CORNERS) == CINEMA

    /** A button's or a chip's corner: half its height [h] in the design language, else the design's own [r]. */
    @JvmStatic
    fun button(h: Float, r: Float): Float {
        return if (pills()) h / 2f else r
    }

    /** A card's corners: the style's roundness, a little less at the extremes (big cards look odd fully round). */
    @JvmStatic
    fun panelRound(r: Float): Float {
        return r * Math.min(1.2f, round)
    }

    /** Glassio's own corners (ui/Design's R_SHEET and R_ROW, in 1920×1080), else the design's: a panel or a sheet. */
    @JvmStatic
    fun sheetRound(k: Float, own: Float): Float = if (ownCorners()) SHEET_PX * k else panelRound(own * k)

    /** Glassio's own numbers (ui/Design's Ds, HomePage's EDGE) in px of 1920: a test keeps the two the same. */
    const val SHEET_PX = 28f
    const val ROW_PX = 26f
    const val EDGE_PX = 80f

    /** A cell of the guide: rounder with the Apple TV look. */
    @JvmStatic
    fun cellRound(k: Float): Float = LiveLook.of(part(CORNERS)).corner * k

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
    fun rowRound(k: Float, own: Float): Float = if (ownCorners()) ROW_PX * k else panelRound(own * k)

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
    fun styleAt(p: Int): Int = when (whose(p)) {
        LATE -> late
        EVENING -> night
        MORNING -> morning
        else -> style
    }

    /** The part of the day whose look shows in part `p`: its own when it has one, late at night the night's, else the day's. */
    private fun whose(p: Int): Int = when {
        p == LATE && late >= 0 -> LATE
        (p == LATE || p == EVENING) && night >= 0 -> EVENING
        p == MORNING && morning >= 0 -> MORNING
        else -> DAY
    }

    // MARK: - A look by its name: a design's number, or a made one's eight digits

    /** The look chosen for part `p` of the day; null: none of its own. */
    @JvmStatic
    fun chosen(p: Int): String? {
        val s = when (p) { LATE -> late; EVENING -> night; MORNING -> morning; else -> style }
        return if (s < 0) null else if (s != CUSTOM) s.toString() else own[p]?.let { codeOf(it) } ?: code()
    }

    /** The look showing in part `p` of the day. */
    @JvmStatic
    fun shownAt(p: Int): String = chosen(whose(p))!!

    /** Look `look` from now on in part `p` of the day (null: none of its own), at once. False when it isn't one. */
    @JvmStatic
    fun choose(c: Context, p: Int, look: String?): Boolean {
        var s = -1
        if (look != null && look.length > 2) {
            val parts = partsOf(look) ?: return false
            s = CUSTOM
            if (p == DAY) {
                System.arraycopy(parts, 0, custom, 0, PARTS)
                current = parts[PARTS]
            } else own[p] = parts
        } else {
            if (look != null) s = look.toIntOrNull() ?: return false
            if (s >= STYLES || s < 0 && p == DAY) return false
            if (p != DAY) own[p] = null
        }
        when (p) { LATE -> late = s; EVENING -> night = s; MORNING -> morning = s; else -> style = s }
        tick(c)
        use(current)
        save(c)
        return true
    }

    /** Draws as look `look` would, then back to the one on screen. */
    @JvmStatic
    fun asLook(look: String, draw: Runnable) {
        val parts = if (look.length > 2) partsOf(look) else null
        if (parts == null) return asStyle(look.toIntOrNull() ?: ZERO, draw)
        val was = custom.clone()
        val color = current
        System.arraycopy(parts, 0, custom, 0, PARTS)
        current = parts[PARTS]
        try {
            asStyle(CUSTOM, draw)
        } finally {
            System.arraycopy(was, 0, custom, 0, PARTS)
            use(color)
        }
    }

    /** Look `look`'s parts (the designs they come from) and focus colour, to make another from; the Glassio theme's are Graphite's. */
    @JvmStatic
    fun partsIn(look: String): IntArray {
        if (look.length > 2) partsOf(look)?.let { return it }
        val d = source(look.toIntOrNull() ?: ZERO).let { if (it == CINEMA) ZERO else it }
        return IntArray(PARTS + 1) { if (it == PARTS) current else if (it == GUIDE) rowSource(d) else d }
    }

    /** The part of the day the look on screen is for. */
    @JvmStatic
    fun partNow(): Int = period

    /** All that was chosen here, to put back. */
    @JvmStatic
    fun kept(): String = text()

    @JvmStatic
    fun putBack(c: Context, kept: String) {
        try {
            Xtream.write(file(c), kept)
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the theme")
        }
        load(c)
    }

    /** The parts a code has, each one of its [sources], then the focus colour. */
    private val CODED = intArrayOf(COLORS, FOCUS, CORNERS, LETTERS, GUIDE)

    /** Codes start here; under it, those from before (six parts, thirteen designs), still read. */
    private const val CODE_FROM = 40_000_000L
    private const val OLD_SOURCES = 13
    private val OLD_CODES = Math.pow(OLD_SOURCES.toDouble(), PARTS.toDouble()).toLong() * COUNT

    /**
     * A design to share: eight digits, Custom's parts and the focus color ("44127355"); typed on another TV, it makes
     * the same Custom design there.
     */
    @JvmStatic
    fun code(): String = codeOf(custom + current)

    /** The digits of parts `parts` and the focus colour after them. Pure. */
    @JvmStatic
    fun codeOf(parts: IntArray): String {
        var n: Long = 0
        for (p in CODED.reversed()) n = n * sources(p).size + Math.max(0, sources(p).indexOf(if (p == GUIDE) rowSource(parts[p]) else parts[p]))
        return String.format(Locale.ROOT, "%08d", CODE_FROM + n * COUNT + parts[PARTS])
    }

    /** The one of [ROW_SOURCES] with design `d`'s size of rows. */
    private fun rowSource(d: Int): Int = ROW_SOURCES.first { LiveLook.of(it).rows == LiveLook.of(d).rows }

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
        val out = IntArray(PARTS + 1)
        if (n >= CODE_FROM) {
            n -= CODE_FROM
            out[PARTS] = (n % COUNT).toInt()
            n /= COUNT
            for (p in CODED) {
                val from = sources(p)
                out[p] = from[(n % from.size).toInt()]
                n /= from.size
            }
            return if (n == 0L) out else null
        }
        if (n >= OLD_CODES) return null
        out[PARTS] = (n % COUNT).toInt()
        n /= COUNT
        for (p in 0 until PARTS) {
            out[p] = SOURCES[(n % OLD_SOURCES).toInt()]
            n /= OLD_SOURCES
        }
        out[GUIDE] = rowSource(out[GUIDE])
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
            val parts = partsOf(code) ?: return false
            f = parts[PARTS]
            System.arraycopy(parts, 0, custom, 0, PARTS)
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

    /**
     * Whether another part of the day has begun (sunrise and sunset at 6:00 and 18:00: Glassio's weather has none) and
     * the look changed with it: the caller draws everything again. `show`: when what's playing began (0: nothing is);
     * the look changes between shows, never in the middle of one.
     */
    @JvmStatic
    @JvmOverloads
    fun tick(c: Context, show: Long = 0L): Boolean {
        val before = shownAt(period)
        if (night < 0 && morning < 0 && late < 0) {
            period = DAY
        } else {
            val now = System.currentTimeMillis()
            val t = timeOfDay(now)
            if (!mayChange(show, now - t % (6 * 60 * 60_000L))) return false
            period = periodAt(t)
        }
        if (shownAt(period) == before) return false
        use(current)
        return true
    }

    /** The part of the day at `t` (ms since midnight): midnight to six is late, to noon the morning, to six the day. Pure. */
    fun periodAt(t: Long): Int = when (t / (6 * 60 * 60_000L)) { 0L -> LATE; 1L -> MORNING; 2L -> DAY; else -> EVENING }

    /** Whether the look may change now: nothing on, or a show that began in this part of the day (from `since`). Pure. */
    fun mayChange(show: Long, since: Long): Boolean = show <= 0L || show >= since

    /** Time of day (ms since local midnight) of an instant. */
    private fun timeOfDay(at: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = at
        return ((c.get(Calendar.HOUR_OF_DAY) * 60L + c.get(Calendar.MINUTE)) * 60 + c.get(Calendar.SECOND)) * 1000L
    }

    /** The lettering of the design on screen (Live TV's process only: these are Ui's faces), its headings' own too. */
    @JvmStatic
    fun applyFonts(c: Context) {
        val l = LiveLook.of(part(LETTERS))
        Ui.restyle(c, l.family, l.bolder, l.head, l.headBolder)
    }

    /** Design `d`'s typeface family (null: Inter) and how much bolder than Inter's weights. */
    @JvmStatic
    fun family(d: Int): String? = LiveLook.of(d).family

    @JvmStatic
    fun bolder(d: Int): Int = LiveLook.of(d).bolder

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
            GOOGLE -> "Google TV"
            BROADCAST -> Ui.tr("Telejornal", "Broadcast")
            SCOREBOARD -> Ui.tr("Placar", "Scoreboard")
            NEWSPAPER -> Ui.tr("Jornal", "Newspaper")
            TELETEXT -> Ui.tr("Teletexto", "Teletext")
            AURORA -> "Aurora"
            CANDLE -> Ui.tr("Luz de velas", "Candlelight")
            CLEAR -> Ui.tr("Só a imagem", "Only the picture")
            EASY -> Ui.tr("Fácil de ler", "Easy to read")
            CRAYON -> Ui.tr("Giz de cera", "Crayon")
            -1 -> Ui.tr("Desligado", "Off")
            else -> Ui.tr("Grafite", "Graphite")
        }
    }

    /** What a design looks like, in a few words (the setting's line). */
    @JvmStatic
    fun styleAbout(i: Int): String {
        return when (i) {
            CINEMA -> Ui.tr("O vidro do seu Início, preto ou claro. Muda quando o Início muda.", "Your Home's own glass, black or light. It changes when Home does.")
            APPLE -> Ui.tr("Azul profundo atrás de placas foscas. A escolhida se ergue da página.", "Deep blue behind frosted plates. The selected one lifts off the page.")
            YOUTUBE -> Ui.tr("Quase preto e plano. Um contorno branco, e vermelho só no que é ao vivo.", "Flat near-black. A white outline, and red only for what's live.")
            NETFLIX -> Ui.tr("Preto, reto e discreto. Uma moldura branca se move; o vermelho marca onde você está.", "Black, square and quiet. A white frame moves; red marks how far you are.")
            PRIME -> Ui.tr("Cinza-azulado profundo com contorno branco e linhas azuis.", "Deep blue-grey with a white outline and blue lines.")
            DISNEY -> Ui.tr("Azul-meia-noite. O que está escolhido brilha.", "Midnight blue. What's selected glows.")
            MAX -> Ui.tr("Preto que vira azul-violeta, com um degradê no que está escolhido.", "Black into violet blue, a gradient on what's selected.")
            HULU -> Ui.tr("Luz verde sobre preto.", "Green light on black.")
            NOW -> Ui.tr("Preto e roxo com a escolha em verde-água.", "Black and purple with a teal selection.")
            SKY -> Ui.tr("Faixas azuis de ponta a ponta, como num aparelho da Sky.", "Bright blue bands, edge to edge, as on a Sky box.")
            SLING -> Ui.tr("Azul-marinho com marcador amarelo e letras estreitas. Cabem mais canais.", "Navy with a yellow marker and narrow letters. More rows fit.")
            PLEX -> Ui.tr("Cinza quente com uma borda âmbar.", "Warm grey with an amber edge.")
            PLUTO -> Ui.tr("Preto e amarelo, letras pesadas, cantos retos.", "Black and yellow, heavy letters, straight corners.")
            GOOGLE -> Ui.tr("Cinza-azulado suave com pílulas redondas.", "Soft blue-grey with round pills.")
            BROADCAST -> Ui.tr("Como a tarja de um telejornal: uma faixa sólida, tiras brancas, uma aba vermelha.", "A news channel's lower third: a solid band, white strips, a red tab.")
            SCOREBOARD -> Ui.tr("Verde de estádio e números acesos. Feito para um dia de jogos.", "Stadium green and lit numbers. Made for a day of matches.")
            NEWSPAPER -> Ui.tr("Tinta no papel: claro, com manchetes serifadas.", "Ink on paper: a light look with serif headlines.")
            TELETEXT -> Ui.tr("Página 100. Blocos, oito cores e um só tipo de letra.", "Page 100. Blocks, eight colors and one kind of letter.")
            AURORA -> Ui.tr("Luz verde e violeta se move devagar atrás do guia.", "Green and violet light drifts slowly behind the guide.")
            CANDLE -> Ui.tr("Para tarde da noite: quente, fraco, quase sem azul.", "Late at night: warm, dim, with hardly any blue in it.")
            CLEAR -> Ui.tr("O guia flutua sobre o que está passando. Sem placas, só palavras e uma linha.", "The guide floats over what's playing. No plates, just words and a line.")
            EASY -> Ui.tr("Preto e branco, extragrande, com uma grossa moldura amarela.", "Black and white, extra large, a thick yellow frame.")
            CRAYON -> Ui.tr("Redondo, vivo e simpático. Para o perfil das crianças.", "Round, bright and friendly. For the children's profile.")
            CUSTOM -> Ui.tr("O seu: cores, escolha, cantos, letras e linhas, cada um de onde você quiser.", "Yours: colors, selection, corners, letters and rows, each from where you like.")
            else -> Ui.tr("Cinza-escuro discreto. Você escolhe a cor do que está selecionado.", "Quiet dark grey. You choose the color of what's selected.")
        }
    }

    /** A part's name (Custom's rows). */
    @JvmStatic
    fun partName(p: Int): String {
        return when (p) {
            FOCUS -> Ui.tr("Seleção", "Selection")
            CORNERS -> Ui.tr("Cantos", "Corners")
            GUIDE, INFO -> Ui.tr("Tamanho das linhas", "Row size")
            LETTERS -> Ui.tr("Letras", "Letters")
            else -> Ui.tr("Cores", "Colors")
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
        val lit = if (highContrast) null else lights()
        if (lit != null) {
            groundPaint.alpha = Math.round(255 * Math.max(0f, Math.min(1f, alpha)))
            groundBox.set(0f, 0f, w.toFloat(), h.toFloat())
            if (moves()) {      // a little larger than the screen, drifting round it in forty seconds
                val t = (android.os.SystemClock.uptimeMillis() % 40_000L) / 40_000.0 * 2 * Math.PI
                groundBox.inset(-0.10f * w, -0.10f * h)
                groundBox.offset((0.09 * w * Math.sin(t)).toFloat(), (0.08 * h * Math.cos(t)).toFloat())
            }
            c.save()
            c.clipRect(0f, 0f, w.toFloat(), h.toFloat())
            c.drawBitmap(lit, null, groundBox, groundPaint)
            c.restore()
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

    /** The page's lights, painted once for the design the colours come from. */
    private fun lights(): android.graphics.Bitmap? {
        val d = part(COLORS)
        if (litFor != d) {
            litFor = d
            lit = LiveLook.picture(LiveLook.of(d))
        }
        return lit
    }

    private var lit: android.graphics.Bitmap? = null
    private var litFor = -1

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

    /** A program's or a row's colour at rest ([cellNow], [cellLater], [cellPast]): over the picture, light glass on it. */
    fun cell(plain: Int): Int = if (!hasGround()) plain else when (plain) {
        cellNow -> 0x33FFFFFF
        cellLater -> 0x1CFFFFFF
        cellPast -> 0x12FFFFFF
        else -> plain
    }

    /** That picture, for the glass of the cards over the pages (LiveGlass). */
    fun groundPicture(): android.graphics.Bitmap? = ground()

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
                    for (p in own.indices) own[p] = if (p > 0 && parts.size >= 8 + PARTS + p) partsOf(parts[7 + PARTS + p].jtrim()) else null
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
            own.fill(null)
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

    private fun text(): String {
        // Places 3 to 5 were Custom's background, corners and layout before designs: kept, read only from old files.
        val s = StringBuilder().append(current).append(',').append(style).append(',').append(night)
            .append(",0,1,0,").append(morning).append(',').append(late)
        for (p in 0 until PARTS) s.append(',').append(custom[p])
        for (p in 1 until own.size) s.append(',').append(own[p]?.let { codeOf(it) } ?: "-")
        return s.toString()
    }

    private fun save(c: Context) {
        try {
            Xtream.write(file(c), text())
            loadedAt = file(c).lastModified()     // this process's own change
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the theme")
        }
    }

    private fun use(i: Int) {
        current = if (i < 0 || i >= COUNT) 0 else i
        val color = if (effective() == CUSTOM) mine().getOrNull(PARTS) ?: current else current
        tile = TILES[color]
        text = TEXTS[color]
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
        tile2 = 0; ring = 0; glow = 0; bar = 0; underline = 0; shadow = LiveLook.SOFT
    }

    /** Design `d`'s colors: the background, the tiles at rest, the guide's programs, the glass edge. */
    private fun colors(d: Int) {
        val l = LiveLook.of(d)
        colorsOf = l
        bgTop = l.top
        bg = l.bg
        surface = l.surface
        cellNow = l.now
        cellLater = l.later
        cellPast = l.past
        rim = l.rim
        if (d != CINEMA || look == LOOK_GLASS) return
        // Glassio's theme: the glass looks near-black with a glass edge, Black black, Black on white light.
        if (look == LOOK_LIGHT) {
            bgTop = 0xFFF2F2F5.toInt(); bg = bgTop
            surface = 0x14000000
            cellNow = 0xFFFFFFFF.toInt()
            cellLater = 0xFFEAEAEE.toInt()
            cellPast = 0xFFDCDCE0.toInt()
            rim = 0x14000000
        } else {
            bgTop = 0xFF000000.toInt(); bg = bgTop
            rim = 0
        }
    }

    /** What's selected in design `d`, the text on it and its highlights (Graphite's: the colour picked). */
    private fun focus(d: Int) {
        val l = LiveLook.of(d)
        tile2 = l.tile2; tileDown = l.down
        ring = l.ring; ringW = l.ringW
        glow = l.glow; shadow = l.shadow
        bar = l.bar; barW = l.barW
        underline = l.under
        if (d == ZERO) {      // a light one (white) takes dark text on it
            val lum = ((tile shr 16) and 255) * 3 + ((tile shr 8) and 255) * 6 + (tile and 255)
            ink = if (lum > 1700) 0xFF1C1C1E.toInt() else 0xFFF5F5F7.toInt()
            return
        }
        tile = l.tile; ink = l.ink; text = l.text
        if (d == CINEMA && look == LOOK_LIGHT) { tile = 0xFF111114.toInt(); ink = 0xFFFFFFFF.toInt(); text = 0xFF3A3A40.toInt() }
        // Highlights that would vanish on another design's page (Newspaper's black ones on a dark one, and the reverse).
        if (part(COLORS) != d) text = readable(text, bg)
    }

    /** How round design `d`'s corners are (1.25: the size the pages are written for). */
    private fun corners(d: Int): Float = if (d == CINEMA) 1.5f else LiveLook.of(d).round()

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

            override fun show(): AlertDialog = if (LiveDialog.gone(c)) create() else super.show()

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
