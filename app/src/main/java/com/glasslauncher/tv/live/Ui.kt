package com.glasslauncher.tv.live

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.function.Supplier
import kotlin.math.max
import kotlin.math.min

/**
 * Fonts and text for the home screen, the screensaver and the settings. Font: Inter (variable, assets/fonts, SIL OFL),
 * with the "display" optical size for large text and the "text" size for small text; without it, the system font at a
 * similar weight.
 */
internal object Ui {
    /** Android 9 to 11: older TVs and boxes, whose GPUs need the cheaper drawing paths (Shadows, rounded images). */
    @JvmField val LEGACY: Boolean = Build.VERSION.SDK_INT < 31
    @JvmField val RU: Locale = Locale("ru", "RU")
    @JvmField val PT: Locale = Locale("pt", "BR")
    /** English, Portuguese, Spanish, German, French, Italian or Russian, from the settings or, with "auto", the TV's own language. */
    @JvmField @Volatile var language: String = language()
    @JvmField @Volatile var en: Boolean = "en" == language
    @JvmField @Volatile var es: Boolean = "es" == language
    @JvmField @Volatile var de: Boolean = "de" == language
    @JvmField @Volatile var ru: Boolean = "ru" == language
    @JvmField @Volatile var fr: Boolean = "fr" == language
    @JvmField @Volatile var it: Boolean = "it" == language
    @JvmField var thin: Typeface? = null
    @JvmField var light: Typeface? = null
    @JvmField var displayMedium: Typeface? = null
    @JvmField var displaySemibold: Typeface? = null
    @JvmField var regular: Typeface? = null
    @JvmField var medium: Typeface? = null
    @JvmField var semibold: Typeface? = null
    private var loaded = false
    private val BOUNDS = Rect()
    private val OVAL = RectF()

    @JvmStatic
    fun init(c: Context) {
        synchronized(this) {
            if (loaded) return
            loaded = true
            val a = c.assets
            thin = font(a, 32, 200)
            light = font(a, 32, 300)
            displayMedium = font(a, 32, 500)
            displaySemibold = font(a, 32, 600)
            regular = font(a, 14, 400)
            medium = font(a, 14, 500)
            semibold = font(a, 14, 600)
        }
    }

    /**
     * The seven faces again in `family` (null: Inter; else a system family, "sans-serif" is Roboto) and `bolder`
     * weight (+100: a step bolder). Live TV's styles use it; its own process only.
     */
    @JvmStatic
    fun restyle(c: Context, family: String?, bolder: Int, head: String? = family, headBolder: Int = bolder) {
        synchronized(this) {
            val a = c.assets
            thin = face(a, family, 32, 200 + bolder)
            light = face(a, family, 32, 300 + bolder)
            displayMedium = face(a, head, 32, 500 + headBolder)
            displaySemibold = face(a, head, 32, 600 + headBolder)
            regular = face(a, family, 14, 400 + bolder)
            medium = face(a, family, 14, 500 + bolder)
            semibold = face(a, family, 14, 600 + bolder)
            loaded = true
        }
    }

    /** A design's face for a picture of it (`family` as in restyle, at `weight`), made once. */
    @JvmStatic
    fun sample(c: Context, family: String?, weight: Int): Typeface {
        synchronized(this) {
            val key = "$family/$weight"
            var t = SAMPLES[key]
            if (t == null) {
                t = face(c.assets, family, 32, weight)
                SAMPLES[key] = t
            }
            return t
        }
    }

    private val SAMPLES = HashMap<String, Typeface>()

    private fun face(a: AssetManager, family: String?, opticalSize: Int, weight0: Int): Typeface {
        val weight = max(100, min(900, weight0))
        if (family == null) return font(a, opticalSize, weight)
        return Typeface.create(Typeface.create(family, Typeface.NORMAL), weight, false)
    }

    /** Inter at an optical size (14 = text, 32 = display) and weight; the system font if the file is missing. */
    private fun font(a: AssetManager, opticalSize: Int, weight: Int): Typeface {
        if (has(a, FONT)) {
            try {
                val t: Typeface? = Typeface.Builder(a, FONT)
                    .setFontVariationSettings("'opsz' $opticalSize, 'wght' $weight").build()
                if (t != null) return t
            } catch (ignored: RuntimeException) {
            }
        }
        return Typeface.create(Typeface.DEFAULT, weight, false)
    }

    private const val FONT = "fonts/InterVariable.ttf"

    /** "pt", "es", "de", "ru" or "en": the one picked (TV settings or config.properties), or with "auto" the TV's own, else English. */
    private fun language(): String {
        var lang = Prefs.language()
        if (lang != "auto") return lang
        lang = Locale.getDefault().language
        return if ("pt" == lang || "es" == lang || "de" == lang || "ru" == lang || "fr" == lang || "it" == lang) lang else "en"
    }

    /** Minutes and hours after a number: "15 min", "1 h" (Russian has its own letters). */
    @JvmStatic
    fun min(): String = if (ru) " мин" else " min"

    @JvmStatic
    fun hr(): String = if (ru) " ч" else " h"

    /** A name as a label starts it: most languages write their languages' names small ("inglês"). */
    @JvmStatic
    fun capital(s: String): String = if (s.isEmpty()) s else s.substring(0, 1).uppercase(locale()) + s.substring(1)

    /** After the language changes in the settings (and once Prefs can read them). */
    @JvmStatic
    fun applyLanguage() {
        language = language()
        en = "en" == language
        es = "es" == language
        de = "de" == language
        ru = "ru" == language
        fr = "fr" == language
        it = "it" == language
    }

    private fun has(a: AssetManager, path: String): Boolean {
        return try {
            a.open(path).use { input -> input != null }
        } catch (e: IOException) {
            false
        }
    }

    /** Live TV's text size (Settings › Design › Text size), percent: every paint made after it's set. */
    @JvmField @Volatile var textScale: Int = 100

    /** How much larger text is than as designed (1: not), for the room between lines. */
    @JvmStatic
    fun grown(): Float = Math.max(1f, textScale / 100f)

    /** `size` at `pct` percent (0: as it is). Pure. */
    @JvmStatic
    fun scaled(size: Float, pct: Int): Float = if (pct <= 0) size else size * pct / 100f

    /** The sizes text comes in with Glassio's design (1920×1080): the home screen's (ui/Lang's TEXT_STEPS), in px. */
    @JvmField val STEPS = floatArrayOf(23f, 25f, 29f, 31f, 38f, 48f, 57f, 76f)

    /** Px of this screen to one of 1920 (LiveView sets it with its size). */
    @JvmField @Volatile var unit = 1f

    /** `size` (px here) as the nearest step; above the last (a big number) as it is. Pure. */
    @JvmStatic
    fun stepOf(size: Float, unit: Float): Float {
        val x = size / unit
        if (x > STEPS[STEPS.size - 1]) return size
        var best = STEPS[0]
        for (s in STEPS) if (Math.abs(s - x) < Math.abs(best - x)) best = s
        return best * unit
    }

    /** [stepOf] with Glassio's design; Live TV's other designs keep their own sizes. */
    @JvmStatic
    fun step(size: Float): Float = if (LiveTheme.ownSizes()) stepOf(size, unit) else size

    /** Lettering in a small badge (4K, FHD, REC): its own size, part of the drawing. */
    @JvmStatic
    fun badge(face: Typeface?, size: Float, color: Int): Paint {
        val p = text(face, size, color)
        p.textSize = scaled(size, textScale)
        return p
    }

    @JvmStatic
    fun text(face: Typeface?, size: Float, color: Int): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        p.typeface = face
        p.textSize = scaled(step(size), textScale)
        p.color = color
        return p
    }

    /** Fixed-width digits (the clock and the temperatures don't jitter when a digit changes). */
    @JvmStatic
    fun numbers(face: Typeface?, size: Float, color: Int): Paint {
        val p = text(face, size, color)
        p.fontFeatureSettings = "'tnum'"
        return p
    }

    /** Height of capital letters (and digits) above the baseline. */
    @JvmStatic
    fun cap(p: Paint): Float {
        synchronized(BOUNDS) {
            p.getTextBounds("H8", 0, 2, BOUNDS)
            return (-BOUNDS.top).toFloat()
        }
    }

    /** Half the cap height: added to the center line, it gives the baseline that centers the text. */
    @JvmStatic
    fun halfCap(p: Paint): Float = cap(p) / 2f

    @JvmStatic
    fun alpha(color: Int, a: Float): Int {
        val base = (color ushr 24) and 255
        return (Math.round(base * max(0f, min(1f, a))) shl 24) or (color and 0xFFFFFF)
    }

    @JvmStatic
    fun clamp(v: Float): Float = max(0f, min(1f, v))

    @JvmStatic
    fun tr(pt: String, english: String): String {
        return if (fr) French.text(english) else if (it) Italian.text(english) else if (de) German.text(english)
        else if (ru) Russian.text(english) else if (es) Spanish.text(english) else if (en) english else pt
    }

    /** German comes from German.java here too (keyed by the English, with patterns for text built at runtime). */
    @JvmStatic
    fun tr(pt: String, english: String, spanish: String): String {
        return if (fr) French.text(english) else if (it) Italian.text(english) else if (de) German.text(english)
        else if (ru) Russian.text(english) else if (es) spanish else if (en) english else pt
    }

    @JvmStatic
    fun locale(): Locale =
        if (fr) Locale.FRANCE else if (it) Locale.ITALY else if (ru) RU else if (es) spanish() else if (de) german() else if (en) Locale.US else PT

    /** The TV's own Spanish (es-MX, es-AR…) when it is in Spanish, Spain's otherwise. */
    private fun spanish(): Locale {
        val tv = Locale.getDefault()
        return if ("es" == tv.language) tv else Locale("es", "ES")
    }

    /** The TV's own German (de-AT, de-CH…) when it is in German, Germany's otherwise. */
    private fun german(): Locale {
        val tv = Locale.getDefault()
        return if ("de" == tv.language) tv else Locale.GERMANY
    }

    /** "21:47" (in English, "9:47", like the iPhone in the US). */
    @JvmStatic
    fun clock(now: Long): String =
        if (en) SimpleDateFormat("h:mm", Locale.US).format(Date(now)) else SimpleDateFormat("HH:mm", locale()).format(Date(now))

    /** "5:21" (sunrise and sunset; in English, "5:21 AM"). */
    @JvmStatic
    fun time(at: Long): String = once("time", at.toDouble(), Supplier { timeFormat().format(Date(at)) })

    /** The clock's format for the language, made once (only used under FORMATTED's lock: it isn't thread-safe). */
    private var timeFormat: SimpleDateFormat? = null
    private var timeFormatFor = ""

    private fun timeFormat(): SimpleDateFormat {
        val want = language + if (en) "|en" else ""
        var f = timeFormat
        if (f == null || want != timeFormatFor) {
            f = if (en) SimpleDateFormat("h:mm a", Locale.US) else SimpleDateFormat("H:mm", locale())
            timeFormat = f
            timeFormatFor = want
        }
        return f
    }

    /** Recently used first out last: the least used goes when it's full (it used to empty all at once, mid-scroll). */
    private val FORMATTED: LinkedHashMap<String, String> = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 2000
    }

    /**
     * A formatted value, made once per language: the bottom drawer is redrawn on every frame of its focus animation,
     * and SimpleDateFormat and String.format there cost ~10 ms a frame on a Mi Box 3.
     */
    @JvmStatic
    fun once(kind: String, value: Double, format: Supplier<String>): String {
        val key = kind + '|' + language + '|' + value
        synchronized(FORMATTED) {
            var s = FORMATTED[key]
            if (s == null) {
                s = format.get()
                FORMATTED[key] = s
            }
            return s
        }
    }

    /** "domingo, 18 de outubro" (lowercase, like the iPhone in Portuguese); "Sunday, October 18" in English; "Sonntag, 18. Oktober". */
    @JvmStatic
    fun date(now: Long): String {
        return if (ru) SimpleDateFormat("EEEE, d MMMM", locale()).format(Date(now))
        else if (en) SimpleDateFormat("EEEE, MMMM d", Locale.US).format(Date(now))
        else SimpleDateFormat(if (de) "EEEE, d. MMMM" else "EEEE, d 'de' MMMM", locale()).format(Date(now))
    }

    /** Spinning arc (work in progress). */
    @JvmStatic
    fun spinner(c: Canvas, cx: Float, cy: Float, r: Float, seconds: Float, stroke: Paint) {
        OVAL.set(cx - r, cy - r, cx + r, cy + r)
        c.drawArc(OVAL, (seconds * 360f) % 360f, 270f, false, stroke)
    }
}
