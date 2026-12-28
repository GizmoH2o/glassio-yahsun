package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.style.ReplacementSpan
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Locale
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * The country a channel is for, from how providers write it: in its name ("US: TLC", "TLC (US)", "[UK] Sky News",
 * "TLC USA", a flag) or else its category's ("US | Entertainment"). Shown as a small glass tag beside the name (Live
 * TV › Settings › Channels and categories › Country tags), the name without it; voice search reads it too ("TLC USA").
 * The codes are ISO-3166's, the way people say them: US, UK, CA, JM.
 */
internal object LiveCountry {
    /** A name read: its country code ("" when none) and the name without it. */
    class Split(@JvmField val code: String, @JvmField val name: String)

    private val ISO: MutableSet<String> = HashSet()
    /** Other ways providers write a country, to its code. */
    private val ALIAS: MutableMap<String, String> = HashMap()
    /** Codes that may stand in a name with nothing around them ("TLC USA"): only ones that aren't common words. */
    private val PLAIN: Set<String> = HashSet(listOf("US", "USA", "UK", "CA", "CAN", "AU",
        "AUS", "NZ", "IRL", "JAM", "UAE", "KSA", "MX", "MEX", "BR", "DE", "FR", "ES", "PT", "NL", "JM", "PH", "ZA", "NG"))
    /** A picture's tags and the like, never a country (SD is also Sudan, TV Tuvalu, AM Armenia). */
    private val NOT: Set<String> = HashSet(listOf("SD", "HD", "FHD", "UHD", "HQ", "LQ", "TV",
        "VIP", "PPV", "RAW", "HDR", "EPG", "VOD", "FM", "AM", "PM"))

    init {
        for (c in Locale.getISOCountries()) ISO.add(c)
        val alias = arrayOf(arrayOf("USA", "US"), arrayOf("UK", "UK"), arrayOf("GB", "UK"), arrayOf("CAN", "CA"), arrayOf("AUS", "AU"), arrayOf("UAE", "AE"),
            arrayOf("KSA", "SA"), arrayOf("NZL", "NZ"), arrayOf("IRL", "IE"), arrayOf("JAM", "JM"), arrayOf("MEX", "MX"), arrayOf("BRA", "BR"), arrayOf("GER", "DE"),
            arrayOf("DEU", "DE"), arrayOf("FRA", "FR"), arrayOf("ESP", "ES"), arrayOf("ITA", "IT"), arrayOf("POR", "PT"), arrayOf("PRT", "PT"), arrayOf("NED", "NL"),
            arrayOf("NLD", "NL"), arrayOf("IND", "IN"), arrayOf("PHI", "PH"), arrayOf("PHL", "PH"), arrayOf("RSA", "ZA"), arrayOf("ZAF", "ZA"), arrayOf("NGA", "NG"),
            arrayOf("ARG", "AR"), arrayOf("TUR", "TR"), arrayOf("POL", "PL"), arrayOf("SWE", "SE"), arrayOf("NOR", "NO"), arrayOf("DEN", "DK"), arrayOf("DNK", "DK"),
            arrayOf("FIN", "FI"), arrayOf("BEL", "BE"), arrayOf("SUI", "CH"), arrayOf("CHE", "CH"), arrayOf("AUT", "AT"), arrayOf("GRE", "GR"), arrayOf("GRC", "GR"),
            arrayOf("TTO", "TT"), arrayOf("BRB", "BB"), arrayOf("BAH", "BS"),
            arrayOf("USL", "US"))       // USL: US Latino ("USL: CINE LATINO")
        for (a in alias) ALIAS[a[0]] = a[1]
    }

    private const val SEP = "[:|\\-–—•»/]"
    private val BRACKET_PREFIX = Pattern.compile("^\\s*[\\[(|]\\s*([A-Za-z]{2,6})\\s*[\\])|]\\s*$SEP?\\s*(.+)$")
    private val PUNCT_PREFIX = Pattern.compile("^\\s*([A-Za-z]{2,6})\\s*$SEP\\s*(.+)$")
    private val PLAIN_PREFIX = Pattern.compile("^\\s*([A-Z]{2,3})\\s+(.+)$")
    private val BRACKET_SUFFIX = Pattern.compile("^(.+?)\\s*[\\[(|]\\s*([A-Za-z]{2,6})\\s*[\\])|]?\\s*$")
    private val PUNCT_SUFFIX = Pattern.compile("^(.+?)\\s*$SEP\\s*([A-Za-z]{2,6})\\s*$")
    private val PLAIN_SUFFIX = Pattern.compile("^(.+?)\\s+([A-Z]{2,3})$")
    /** "AU (STAN 52) | Hong Kong China v USA": the code, then the feed's own bracket. */
    private val CODE_BRACKET = Pattern.compile("^\\s*([A-Za-z]{2,3})\\s*(\\([^)]*\\)\\s*[|:].+)$")
    /** "DAZN UK 01: …", "Kayo AU 02: …": a service, its country, then the feed's number. */
    private val FEED = Pattern.compile("^(.*\\p{L}.*?)\\s+([A-Z]{2,3})\\s+(\\d{1,3}\\s*:.*)$")
    /** "LBW: Cartoon Network": the low-bandwidth copy, said after the name instead. */
    private val LOW_BW = Pattern.compile("^\\s*LBW\\s*[:|\\-]\\s*(.+)$")

    /** `raw` as a country code, null when it isn't one ("USA" → "US", "GB" → "UK"). */
    @JvmStatic
    fun code(raw: String?, plain: Boolean): String? {
        if (raw == null) return null
        val u = raw.uppercase(Locale.ROOT)
        if (NOT.contains(u)) return null
        if (plain && !PLAIN.contains(u)) return null
        val a = ALIAS[u]
        if (a != null) return a
        return if (u.length == 2 && ISO.contains(u)) u else null
    }

    /**
     * A name read for its country: from a flag, the start ("US: TLC", "[UK] Sky"), or the end ("TLC (US)", "TLC USA").
     * A bare code at the start counts only for a category ("USA Entertainment"): a channel's could be its name (USA
     * Network).
     */
    @JvmStatic
    fun split(name: String?): Split {
        return split(name, false)
    }

    @JvmStatic
    fun split(name: String?, category: Boolean): Split {
        val s = read(name, category)
        // Providers write AR (Argentina's code) for their Arabic channels: Arabic, unless the name says Argentina.
        if ("AR" == s.code && (name == null || !name.lowercase(Locale.ROOT).contains("argentin"))) return Split(ARABIC, s.name)
        return s
    }

    /** Not a country: the tag of the channels in Arabic (written AR, ARB, ARAB or ARABIC by providers). */
    const val ARABIC = "ARABIC"
    private val ARABIC_WORDS: Set<String> = HashSet(listOf("ARB", "ARAB", "ARABIC"))

    /** `raw` as a tag in a name: a country's code, or ARABIC; null when it's neither. */
    private fun tag(raw: String?, plain: Boolean): String? {
        if (raw != null && !plain && ARABIC_WORDS.contains(raw.uppercase(Locale.ROOT))) return ARABIC
        return code(raw, plain)
    }

    /** Not a country either: the Caribbean's channels together, as providers have them. The islands' own (JM, TT, BB…) keep theirs. */
    const val CARIBBEAN = "CAR"
    private const val CARIB = "CAR|CRB|CRBN|CARI|(?i:CARIB|CARIBE|CARIBBEAN|CARRIBEAN|CARIBEAN|CARRIBBEAN|CARA[IÏ]BES?|KARIBIK|WEST INDIES)"
    /** "CAR: USA", "[CARIB] TVJ", "Caribbean | News"; a category also "CARIBBEAN SPORTS", or no more than the word. */
    private val CARIB_PREFIX = Pattern.compile("^\\s*(?:[\\[(|]\\s*(?:$CARIB)\\s*[\\])|]\\s*$SEP?|(?:$CARIB)\\s*$SEP)\\s*(.+)$")
    private val CARIB_SUFFIX = Pattern.compile("^(.+?)\\s*(?:[\\[(|]\\s*(?:$CARIB)\\s*[\\])|]?|$SEP\\s*(?:$CARIB))\\s*$")
    private val CARIB_CATEGORY = Pattern.compile("^\\s*(?:$CARIB)(?:\\s+(.+))?$")
    /** The channel USA behind a country ("US USA") or a provider's prefix ("LAT: USA", "4K: USA"); "TLC USA" is TLC's. */
    private val USA_ITSELF = Pattern.compile("^\\s*([A-Z0-9]{2,4})\\s*([:|]\\s*|\\s)USA$")

    private fun caribbean(s: String, category: Boolean): Split? {
        for (p in arrayOf(CARIB_PREFIX, CARIB_SUFFIX)) {
            val m = p.matcher(s)
            if (m.matches()) return Split(CARIBBEAN, tidy(m.group(1)!!))
        }
        if (!category) return null
        val m = CARIB_CATEGORY.matcher(s)
        return if (m.matches()) Split(CARIBBEAN, tidy(m.group(1) ?: s)) else null
    }

    private fun read(name: String?, category: Boolean): Split {
        if (name == null) return Split("", "")
        val s = name.jtrim()
        val low = LOW_BW.matcher(s)
        if (low.matches()) {
            val rest = read(low.group(1), category)
            return Split(rest.code, rest.name + " (Low BW)")
        }
        val flag = flag(s)
        if (flag != null) return Split(flag, stripFlag(s))
        caribbean(s, category)?.let { return it }
        var m: Matcher
        m = USA_ITSELF.matcher(s)
        if (!category && m.matches()) {
            val before = tag(m.group(1), false)
            if (before != null) return Split(before, "USA")
            if (m.group(2)!!.startsWith(":")) return Split("", s)
        }
        m = BRACKET_PREFIX.matcher(s)
        if (m.matches() && tag(m.group(1), false) != null) return Split(tag(m.group(1), false)!!, tidy(m.group(2)!!))
        m = PUNCT_PREFIX.matcher(s)
        if (m.matches() && tag(m.group(1), false) != null) return Split(tag(m.group(1), false)!!, tidy(m.group(2)!!))
        m = BRACKET_SUFFIX.matcher(s)
        if (m.matches() && tag(m.group(2), false) != null) return Split(tag(m.group(2), false)!!, tidy(m.group(1)!!))
        m = PUNCT_SUFFIX.matcher(s)
        if (m.matches() && tag(m.group(2), false) != null) return Split(tag(m.group(2), false)!!, tidy(m.group(1)!!))
        m = CODE_BRACKET.matcher(s)
        if (m.matches() && tag(m.group(1), false) != null) return Split(tag(m.group(1), false)!!, tidy(m.group(2)!!))
        m = FEED.matcher(s)
        if (m.matches() && code(m.group(2), true) != null) return Split(code(m.group(2), true)!!, tidy(m.group(1)!!) + " " + m.group(3)!!.jtrim())
        // "5 USA" is the channel 5USA: a word has to be left for the name, or the country word is part of it.
        m = PLAIN_SUFFIX.matcher(s)
        if (m.matches() && m.group(1)!!.matches(Regex(".*\\p{L}.*")) && code(m.group(2), true) != null) return Split(code(m.group(2), true)!!, tidy(m.group(1)!!))
        if (category) {
            m = PLAIN_PREFIX.matcher(s)
            if (m.matches() && code(m.group(1), true) != null) return Split(code(m.group(1), true)!!, tidy(m.group(2)!!))
        }
        return Split("", s)
    }

    /** split(), kept for the names drawn every frame (a few hundred at most). */
    @JvmStatic
    fun splitCached(name: String?, category: Boolean): Split {
        if (name == null) return Split("", "")
        val cache = if (category) CATEGORY_CACHE else NAME_CACHE
        synchronized(cache) {
            var s = cache[name]
            if (s == null) {
                if (cache.size > 2000) cache.clear()
                s = split(name, category)
                cache[name] = s
            }
            return s
        }
    }

    private val NAME_CACHE: MutableMap<String, Split> = HashMap()
    private val CATEGORY_CACHE: MutableMap<String, Split> = HashMap()

    /** A channel's country: its name's, else its category's ("" when neither says). */
    @JvmStatic
    fun of(ch: Xtream.Channel?, categoryCountry: Map<String, String>?): String {
        if (ch == null) return ""
        if (startsWithUsState(ch, categoryCountry)) return "US"
        val c = splitCached(ch.name, false).code
        if (!c.isEmpty() || categoryCountry == null || ch.category == null) return c
        val cat = categoryCountry[ch.category]
        return cat ?: ""
    }

    /**
     * A name with its country in words, for plain text where no tag can be drawn ("Next on Sky Sports News UK"); the
     * name as it is for no code.
     */
    @JvmStatic
    fun withCode(name: String?, code: String?): String? {
        if (code == null || code.isEmpty()) return name
        return "$name $code"
    }

    /**
     * `ch`'s name with its country, for the home screen's process (and anything without Live TV's categories): the
     * provider's name as it is with the tags off (Live TV › Settings › Country tags).
     */
    @JvmStatic
    fun named(c: Context, ch: Xtream.Channel?): String {
        if (ch == null || ch.name == null) return ""
        if (!LiveOptions.countryTags(c)) return ch.name!!
        val cats = savedCategories(c)
        return withCode(shownName(ch, cats), of(ch, cats))!!
    }

    /** `ch`'s name as shown beside its tag: without its country, but a US state stays ("AL | Birmingham | WIAT"). */
    @JvmStatic
    fun shownName(ch: Xtream.Channel?, categoryCountry: Map<String, String>?): String {
        if (ch == null || ch.name == null) return ""
        if (startsWithUsState(ch, categoryCountry)) return ch.name!!
        val n = splitCached(ch.name, false).name
        return if (n.isEmpty()) ch.name!! else n
    }

    /** US local channels start with their state, and many states' codes are countries' too: AL Albania, CA Canada, AR Arabic. */
    private val US_STATES: Set<String> = HashSet(listOf("AL", "AK", "AZ", "AR", "CA", "CO", "CT",
        "DE", "DC", "FL", "GA", "HI", "ID", "IL", "IN", "IA", "KS", "KY", "LA", "ME", "MD", "MA", "MI", "MN", "MS", "MO", "MT",
        "NE", "NV", "NH", "NJ", "NM", "NY", "NC", "ND", "OH", "OK", "OR", "PA", "RI", "SC", "SD", "TN", "TX", "UT", "VT", "VA",
        "WA", "WV", "WI", "WY"))

    /** In a US category, "AL | Birmingham" is Alabama. Elsewhere the code keeps its usual meaning. */
    private fun startsWithUsState(ch: Xtream.Channel, categoryCountry: Map<String, String>?): Boolean {
        if (ch.name == null || ch.category == null || categoryCountry == null || "US" != categoryCountry[ch.category]) return false
        val m = PUNCT_PREFIX.matcher(ch.name!!.jtrim())
        return m.matches() && US_STATES.contains(m.group(1))
    }

    /** Categories A to Z by the name they show, then the same name by its country tag: Sports, Sports UK, Sports US. Pure. */
    @JvmStatic
    fun compareCategories(a: String?, b: String?): Int {
        return categorySortKey(a).compareTo(categorySortKey(b))
    }

    /**
     * What a category sorts by, worked out once: its name without the country (folded), then the country. The same
     * order as comparing the two in turn ("\u0000" sorts before every letter, so a name that's the start of another
     * still comes first). Sorting thousands of categories with the regexes run on every comparison held Live TV's
     * main thread past Android's 10 seconds (an ANR on a TV). Pure.
     */
    @JvmStatic
    fun categorySortKey(name: String?): String {
        val s = split(name, true)
        return Xtream.fold(s.name) + '\u0000' + s.code
    }

    /** Countries in words, as categories have them, to their codes. */
    private val NAMED: Map<String, String> by lazy {
        val out = HashMap<String, String>()
        for (c in Locale.getISOCountries()) out[Locale("", c).getDisplayCountry(Locale.ENGLISH).lowercase(Locale.ROOT)] = ALIAS[c] ?: c
        out
    }

    /** Streaming services sold in one country only, as their categories name them (spaces gone, lower case). */
    private val SERVICE: MutableMap<String, String> = HashMap()

    init {
        val service = arrayOf(arrayOf("kayo", "AU"), arrayOf("kayoevents", "AU"), arrayOf("stan", "AU"), arrayOf("tsn+", "CA"), arrayOf("sportsnet+", "CA"),
            arrayOf("nowhk", "HK"), arrayOf("starhub", "SG"), arrayOf("astrosports", "MY"), arrayOf("coupangplay", "KR"), arrayOf("monomax", "TH"))
        for (a in service) SERVICE[a[0]] = a[1]
    }

    /**
     * A category's country: from its name ("US | Entertainment"), else from any later part of it ("Sports | DAZN UK (2)",
     * "Sports | DE Sports"), else the one country its service is sold in ("Sports | Kayo"). "" for none. Pure.
     */
    @JvmStatic
    fun categoryCode(name: String?): String {
        if (name == null) return ""
        var c = split(name, true).code
        if (!c.isEmpty()) return c
        val parts = name.jsplit("\\|")
        if (parts.size > 1) NAMED[parts[0].jtrim().lowercase(Locale.ROOT)]?.let { return it }       // "India | TV"
        for (i in 1 until parts.size) {
            val part = parts[i].jtrim().replace(Regex("\\s*\\(\\d+\\)$"), "")
            c = split(part, true).code
            if (!c.isEmpty()) return c
            val s = SERVICE[part.replace(" ", "").lowercase(Locale.ROOT)]
            if (s != null) return s
        }
        return ""
    }

    /** Each category's country (the ones whose names have one), by category id. */
    @JvmStatic
    fun categories(l: Xtream.Lineup?): MutableMap<String, String> {
        val out = HashMap<String, String>()
        if (l == null) return out
        for (cg in l.categories) {
            if (cg.id == null) continue
            val c = categoryCode(cg.name)
            if (!c.isEmpty()) out[cg.id!!] = c
        }
        return out
    }

    /** A flag (two regional indicator letters) at the start or the end, as its code. */
    private fun flag(s: String): String? {
        var f = flagAt(s, 0)
        if (f == null && s.length >= 4) f = flagAt(s, s.length - 4)
        return f
    }

    private fun flagAt(s: String, i: Int): String? {
        if (i < 0 || s.length < i + 4) return null
        val a = s.codePointAt(i)
        val b = s.codePointAt(i + 2)
        if (a < 0x1F1E6 || a > 0x1F1FF || b < 0x1F1E6 || b > 0x1F1FF) return null
        val letters = "" + ('A'.code + a - 0x1F1E6).toChar() + ('A'.code + b - 0x1F1E6).toChar()
        return code(letters, false)
    }

    private fun stripFlag(s: String): String {
        if (flagAt(s, 0) != null) return tidy(s.substring(4))
        return tidy(s.substring(0, s.length - 4))
    }

    /** Separators left at either end go ("TLC -" → "TLC"). */
    private fun tidy(s: String): String {
        return s.replace(Regex("^[\\s:|\\-–—•»/]+|[\\s:|\\-–—•»/]+$"), "")
    }

    // MARK: - For the home screen's process

    private const val CATEGORIES_FILE = "live-category-countries.json"
    private var savedCategories: Map<String, String>? = null
    private var savedAt = 0L

    /** Live TV's side, as the list loads: each category's country, for the home screen's cards. Background thread. */
    @JvmStatic
    fun saveCategories(c: Context, categories: Map<String, String>?) {
        try {
            Xtream.write(File(c.filesDir, CATEGORIES_FILE), JSONObject(categories).toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't keep the categories' countries")
        }
    }

    /** The home screen's side: what Live TV kept (read again only when it changes). */
    @JvmStatic
    fun savedCategories(c: Context): Map<String, String> {
        synchronized(this) {
            val f = File(c.filesDir, CATEGORIES_FILE)
            val at = f.lastModified()
            if (savedCategories == null || at != savedAt) {
                val out = HashMap<String, String>()
                if (f.exists()) {
                    try {
                        FileInputStream(f).use { input ->
                            val o = JSONObject(Xtream.read(input))
                            val keys = o.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                out[key] = o.optString(key)
                            }
                        }
                    } catch (e: IOException) {
                        AppLog.w("live: the categories' countries are unreadable")
                    } catch (e: JSONException) {
                        AppLog.w("live: the categories' countries are unreadable")
                    }
                }
                savedCategories = out
                savedAt = at
            }
            return savedCategories!!
        }
    }

    // MARK: - Showing it

    /** What drawing a tag needs, made the first time one's drawn (and never where there's nothing to draw on). */
    private object Pen {
        val R = RectF()
    }

    /**
     * The tag: the code in small capitals in a thin outline, as the badges beside it (LiveBadge), its middle on the
     * text's (`baseline`, `text` the name's paint). Returns where it ends; nothing drawn (and `x`) for no code.
     */
    @JvmStatic
    fun drawTag(c: Canvas, code: String?, x: Float, baseline: Float, text: Paint, label: Paint, k: Float): Float {
        if (code == null || code.isEmpty()) return x
        val ph = height(text, k)
        val tw = label.measureText(code)
        val pw = tw + ph * 0.7f
        val mid = baseline - Ui.halfCap(text)
        Pen.R.set(x, mid - ph / 2, x + pw, mid + ph / 2)
        LiveBadge.outline(c, Pen.R, text.color, k)
        c.drawText(code, x + (pw - tw) / 2, mid + Ui.halfCap(label), label)
        return Pen.R.right
    }

    /** The tag's lettering for a name drawn in `text`: smaller, semibold, spaced, the name's color a little softer. */
    @JvmStatic
    fun label(text: Paint, out: Paint?): Paint {
        val o = out ?: Paint(Paint.ANTI_ALIAS_FLAG)
        o.typeface = Ui.semibold
        o.textSize = text.textSize * 0.64f
        o.letterSpacing = 0.08f
        o.color = (text.color and 0x00FFFFFF) or 0xE6000000.toInt()
        return o
    }

    /**
     * The tag inside a line of text (a menu's message: "12:00 AM – 12:30 AM · Cartoon Network West US"), drawn as
     * [drawTag] beside the name before it; `k` the screen's scale.
     */
    class Span(private val code: String?, private val k: Float) : ReplacementSpan() {
        private val label = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun getSize(p: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            return Math.round(tagWidth(code, p, LiveCountry.label(p, label), k))
        }

        override fun draw(c: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) {
            drawTag(c, code, x + 12 * k, y.toFloat(), p, LiveCountry.label(p, label), k)
        }
    }

    /** Where a tag on the line at `baseline` starts at the top. */
    @JvmStatic
    fun tagTop(text: Paint, baseline: Float, k: Float): Float {
        return baseline - Ui.halfCap(text) - height(text, k) / 2
    }

    private fun height(text: Paint, k: Float): Float {
        return Math.max(text.textSize * 0.9f, 20 * k)
    }

    private fun luma(color: Int): Int {
        return (((color shr 16) and 255) * 3 + ((color shr 8) and 255) * 6 + (color and 255)) / 10
    }

    /** How wide the tag is for `code` (0: none), with the gap before it. */
    @JvmStatic
    fun tagWidth(code: String?, text: Paint, label: Paint, k: Float): Float {
        if (code == null || code.isEmpty()) return 0f
        return label.measureText(code) + height(text, k) * 0.7f + 12 * k
    }

    /** Whether tags show (Live TV's setting), read once per process and kept in step as it changes. */
    @JvmStatic
    fun on(c: Context): Boolean {
        if (shown == null) shown = LiveOptions.countryTags(c)
        return shown!!
    }

    @JvmStatic
    fun changed(on: Boolean) {
        shown = on
    }

    private var shown: Boolean? = null
}
