package com.glasslauncher.tv.live

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import java.util.Locale
import java.util.function.Function
import java.util.function.ToIntFunction
import java.util.regex.Pattern

/**
 * A channel asked for by name: "Play TLC on Glassio Yahsun" (Google's voice), Google TV's search, "TLC USA", "TLC US",
 * "channel 2340". The words around the name go ("watch", "on Glassio Yahsun"), a country at either end is read as one
 * (its code, as the country tags show it), then the channel whose name fits best: the name itself, then the name with
 * only a picture tag after it (TLC HD), then one starting with it (TLC West). Without a country, the ones you watch win.
 * Turned off (Live TV › Settings › Channels and categories), Glassio isn't offered to the TV for this at all.
 */
internal object LiveVoice {
    /** What was said, read: the channel's name (folded), its country code ("" for none), or its number (-1: none). */
    class Query {
        @JvmField var name = ""
        @JvmField var country = ""
        /** Everything said but the lead and trail words, no country taken out ("usa network"). */
        @JvmField var whole = ""
        @JvmField var number = -1
    }

    /** Said before or after the name, never part of it. */
    private val LEAD = arrayOf("can you put on", "can you play", "i want to watch", "lets watch", "let s watch",
        "please play", "please put on", "switch over to", "switch to", "change to", "change the channel to", "turn on",
        "put on", "tune to", "tune in to", "go to", "show me", "open", "watch", "play", "start", "the channel", "channel")
    private val TRAIL = arrayOf("on glassio yahsun", "in glassio yahsun", "on glassio", "in glassio",
        "on live tv", "in live tv", "on yahsun", "live tv", "live", "channel", "now", "please", "tv channel")
    /** The quality tags a channel's name may end in, apart from its name. */
    private val PICTURE: Set<String> = HashSet(listOf("hd", "fhd", "uhd",
        "sd", "4k", "8k", "hevc", "h265", "h264", "1080p", "720p", "1080", "720", "raw", "hq", "backup", "plus"))

    /** Countries said by name, folded, to their codes (each country's English name, and the usual other ways). */
    private val SPOKEN: MutableMap<String, String> = HashMap()

    init {
        for (code in Locale.getISOCountries()) {
            @Suppress("DEPRECATION")
            val n = Xtream.fold(Locale("", code).getDisplayCountry(Locale.ENGLISH))
            val c = LiveCountry.code(code, false)
            if (!n.isEmpty() && c != null) SPOKEN[n] = c
        }
        val more = arrayOf(arrayOf("usa", "US"), arrayOf("us", "US"), arrayOf("u s", "US"), arrayOf("u s a", "US"), arrayOf("america", "US"),
            arrayOf("united states", "US"), arrayOf("united states of america", "US"), arrayOf("the us", "US"), arrayOf("the usa", "US"),
            arrayOf("uk", "UK"), arrayOf("u k", "UK"), arrayOf("britain", "UK"), arrayOf("great britain", "UK"), arrayOf("united kingdom", "UK"),
            arrayOf("england", "UK"), arrayOf("the uk", "UK"), arrayOf("gb", "UK"), arrayOf("canada", "CA"), arrayOf("canadian", "CA"),
            arrayOf("american", "US"), arrayOf("british", "UK"), arrayOf("jamaican", "JM"), arrayOf("australian", "AU"), arrayOf("irish", "IE"),
            arrayOf("mexican", "MX"), arrayOf("uae", "AE"), arrayOf("emirates", "AE"), arrayOf("arabic", LiveCountry.ARABIC), arrayOf("arab", LiveCountry.ARABIC), arrayOf("caribbean", LiveCountry.CARIBBEAN))
        for (m in more) SPOKEN[m[0]] = m[1]
    }

    /** The words that mean "put it on", in the languages Live TV speaks (then the channel's name or number). */
    private val WATCH_WORDS = arrayOf("watch", "play", "put on", "tune to", "switch to", "change to", "go to",
        "turn on", "assistir", "assista", "colocar", "coloca", "coloque", "mudar para", "muda para", "ver", "pon",
        "poner", "cambia a", "cambiar a", "sintoniza", "schau", "schaue", "zeige", "zeig", "schalte auf", "wechsle zu",
        "включи", "смотреть", "покажи", "переключи на")

    /** What was said after a word like "watch" (folded), or null when it doesn't start with one. */
    @JvmStatic
    fun afterWatch(said: String?): String? {
        val q = Xtream.fold(said ?: "")
        for (w in WATCH_WORDS) {
            val f = Xtream.fold(w)
            if (q.startsWith("$f ")) return q.substring(f.length + 1).jtrim()
        }
        return null
    }

    private val POLITE = arrayOf("please ", "can you ", "could you ", "i want to ", "i wanna ", "i d like to ", "let s ", "lets ")

    /** [afterWatch], also when it's asked politely ("can you put on TLC", "I want to watch BBC One please"). */
    @JvmStatic
    fun watched(said: String?): String? {
        var q = Xtream.fold(said ?: "")
        var again = true
        while (again) {
            again = false
            for (w in POLITE) if (q.startsWith(w)) { q = q.substring(w.length); again = true }
        }
        return afterWatch(q.removeSuffix(" please"))?.ifEmpty { null }
    }

    private val NUMBERS = mapOf("one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9", "ten" to "10")

    /** A name as it may be heard: "BBC 1" and "BBC One", "Sky Sport" and "Sky Sports" are the same. */
    private fun heard(name: String): String =
        name.split(' ').joinToString(" ") { w -> NUMBERS[w] ?: if (w.length > 3 && w.endsWith("s") && !w.endsWith("ss")) w.dropLast(1) else w }

    /** What was said, read (it never throws: an empty name when nothing's left). */
    @JvmStatic
    fun parse(said: String?): Query {
        val q = Query()
        var s = Xtream.fold(said)
        var changed = true
        while (changed) {       // "please watch the channel TLC on Glassio": every lead and trail word goes
            changed = false
            for (w in LEAD) if (s.startsWith("$w ")) { s = s.substring(w.length + 1); changed = true }
            for (w in TRAIL) if (s.endsWith(" $w")) { s = s.substring(0, s.length - w.length - 1); changed = true }
            if (s.startsWith("the ") && s.length > 4) { s = s.substring(4); changed = true }
        }
        q.whole = s.jtrim()
        // A number on its own: the channel number.
        if (s.matches(Regex("\\d{1,5}"))) {
            q.number = Integer.parseInt(s)
            return q
        }
        // A country at the end ("tlc usa", "tlc from the us", "tlc united states"), else at the start ("us tlc").
        val w = s.jsplit(" ")
        var n = Math.min(4, w.size - 1)
        while (n >= 1 && q.country.isEmpty()) {
            val tail = join(w, w.size - n, w.size)
            val code = SPOKEN[tail]
            if (code == null) { n--; continue }
            var rest = join(w, 0, w.size - n)
            if (rest.endsWith(" from")) rest = rest.substring(0, rest.length - 5)
            else if (rest.endsWith(" from the")) rest = rest.substring(0, rest.length - 9)
            if (rest.isEmpty()) { n--; continue }
            q.country = code
            s = rest
            n--
        }
        if (q.country.isEmpty()) {
            for (k in Math.min(4, w.size - 1) downTo 1) {
                val head = join(w, 0, k)
                val code = SPOKEN[head] ?: continue
                q.country = code
                s = join(w, k, w.size)
                break
            }
        }
        q.name = s.jtrim()
        return q
    }

    /** "Add TLC to favourites": the channel said (folded) and whether it goes in or out. */
    class Favorite(@JvmField val channel: String, @JvmField val add: Boolean)

    private const val FAVS = "(?:my |the )?(?:favorites|favourites|favorite|favourite|favs|favoritos|favoritas)"
    private val FAV_ADD = arrayOf(
        Pattern.compile("^(?:please )?(?:add|put|save) (.+) (?:to|in|into|on) $FAVS(?: please)?$"),
        Pattern.compile("^(?:please )?(?:favorite|favourite|like) (.+?)(?: please)?$"),
        Pattern.compile("^(?:adicionar|adiciona|adicione|colocar|coloca|coloque|por|poe) (.+) (?:aos|nos|em|a|na) $FAVS$"))
    private val FAV_REMOVE = arrayOf(
        Pattern.compile("^(?:please )?(?:remove|delete|take|drop) (.+?)(?: out)? (?:from|of) $FAVS(?: please)?$"),
        Pattern.compile("^(?:please )?(?:unfavorite|unfavourite|unlike) (.+?)(?: please)?$"),
        Pattern.compile("^(?:tirar|tira|tire|remover|remova|remove) (.+) (?:dos|das|de) $FAVS$"))

    /** What was said as a favorites command ("add TLC to my favourites", "remove 302 from favorites"), else null. */
    @JvmStatic
    fun parseFavorite(said: String?): Favorite? {
        val s = Xtream.fold(said)
        for (add in 0 until 2) {
            for (p in if (add == 0) FAV_ADD else FAV_REMOVE) {
                val m = p.matcher(s)
                if (!m.matches()) continue
                var ch = m.group(1)!!.jtrim()
                if (ch.startsWith("channel ")) ch = ch.substring(8)
                if (ch.startsWith("the ") && ch.length > 4) ch = ch.substring(4)
                if (!ch.isEmpty()) return Favorite(ch, add == 0)
            }
        }
        return null
    }

    private fun join(w: Array<String>, from: Int, to: Int): String {
        val b = StringBuilder()
        for (i in from until to) b.append(if (b.length == 0) "" else " ").append(w[i])
        return b.toString()
    }

    /**
     * How well channel `name` (as the provider writes it, its country tag already off) fits the name said: 100 the
     * same, 95 the same but a picture tag (TLC HD), 92 the same as it's heard (BBC 1 for BBC One), 60 a name that starts with it (TLC West), 40 one that has it in
     * whole words, 0 none.
     */
    @JvmStatic
    fun fit(name: String?, said: String): Int {
        val n = Xtream.fold(name)
        if (n.isEmpty() || said.isEmpty()) return 0
        if (n == said) return 100
        if (said.replace(" ", "") == n.replace(" ", "")) return 98     // "t l c", "e news"
        val words = ArrayList(n.jsplit(" ").asList())
        while (!words.isEmpty() && PICTURE.contains(words[words.size - 1])) words.removeAt(words.size - 1)
        val bare = words.joinToString(" ")
        if (bare == said) return 95
        if (n.startsWith("$said ")) return 60
        if (" $n ".contains(" $said ")) return 40
        // (Only for a name that begins alike: this runs for thousands of channels.)
        if (n[0] != said[0] && !n[0].isDigit() && !said[0].isDigit()) return 0
        val h = heard(bare)
        val asked = heard(said)
        if (h == asked) return 92
        if (h.startsWith("$asked ")) return 58
        return 0
    }

    /**
     * The channel for `q` among `channels` (the lineup's, every one once), or null. `country` gives each channel's
     * country; `liked` scores the ones watched (favorites, lately watched) when the country doesn't decide.
     */
    @JvmStatic
    fun best(channels: List<Xtream.Channel>, q: Query, country: Function<Xtream.Channel, String>,
             liked: ToIntFunction<Xtream.Channel>): Xtream.Channel? {
        if (q.number >= 0) {
            for (ch in channels) if (ch.num == q.number) return ch
            return null
        }
        if (q.name.isEmpty()) return null
        var best: Xtream.Channel? = null
        var bestScore = 0
        // The name's letters have to be in the channel's before its country is worked out: that's slow, and there are thousands.
        val plain = q.name.replace(" ", "")
        val alike = heard(q.name).replace(" ", "")
        for (ch in channels) {
            val n = Xtream.fold(ch.name)
            if (!n.replace(" ", "").contains(plain) && !heard(n).replace(" ", "").contains(alike)) continue
            val cc = country.apply(ch)
            // The whole of what was said as the channel's whole name ("USA Network": not USA's "Network").
            val whole = if (q.country.isEmpty()) 0 else fit(ch.name, q.whole)
            var score: Int
            if (whole >= 95) {
                score = whole * 10 + 300
            } else {
                val f = fit(LiveCountry.split(ch.name).name, q.name)
                if (f == 0) continue
                score = f * 10
                if (!q.country.isEmpty()) {
                    if (cc == q.country) score += 300
                    else if (!cc.isEmpty()) continue       // another country's
                    else score -= 100
                }
            }
            score += liked.applyAsInt(ch)
            if (best == null || score > bestScore || score == bestScore && ch.name!!.length < best.name!!.length) {
                best = ch
                bestScore = score
            }
        }
        return if (bestScore >= 400) best else null
    }

    /** The voice entry and Google TV's search on or off, as the setting is (any process; runs as Glassio starts too). */
    @JvmStatic
    fun apply(c: Context) {
        val on = LiveOptions.voiceChannels(c)
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val pm = c.packageManager
        for (k in arrayOf<Class<*>>(LiveVoiceActivity::class.java, LiveSearchProvider::class.java)) {
            val cn = ComponentName(c, k)
            try {
                if (pm.getComponentEnabledSetting(cn) != state) pm.setComponentEnabledSetting(cn, state, PackageManager.DONT_KILL_APP)
            } catch (e: RuntimeException) {
                AppLog.w("live: voice on/off: " + e.message)
            }
        }
    }

    // MARK: - Finding it in the saved list

    /** The saved list (a Kids profile: the children's channels only) and each channel's country; null when signed out. */
    class Catalog(l: Xtream.Lineup, lately: List<Xtream.Channel>) {
        @JvmField val channels: MutableList<Xtream.Channel> = ArrayList()
        @JvmField val categoryCountry: Map<String, String> = LiveCountry.categories(l)
        @JvmField val favorites: MutableSet<Int> = HashSet()
        @JvmField val recent: MutableMap<Int, Int> = HashMap()
        @JvmField val usualCountry: String

        init {
            val seen = HashSet<Int>()
            for (ch in l.all()) if (seen.add(ch.id)) channels.add(ch)
            if (!l.categories.isEmpty()) for (ch in l.categories[0].channels) favorites.add(ch.id)
            var i = 0
            while (i < lately.size && i < 20) {
                recent.putIfAbsent(lately[i].id, 20 - i)
                i++
            }
            val last = if (lately.isEmpty()) null else l.find(lately[0].id)
            usualCountry = if (last == null) "" else LiveCountry.of(last, categoryCountry)
        }

        fun find(q: Query): Xtream.Channel? {
            return best(channels, q, { ch -> LiveCountry.of(ch, categoryCountry) }, { ch ->
                var s = if (favorites.contains(ch.id)) 60 else 0
                val r = recent[ch.id]
                if (r != null) s += r * 3
                if (!usualCountry.isEmpty() && usualCountry == LiveCountry.of(ch, categoryCountry)) s += 40
                s
            })
        }

        /** The best few for Google TV's search (the best first), each fitting at least as "starts with". */
        fun some(q: Query, max: Int): List<Xtream.Channel> {
            val out = ArrayList<Xtream.Channel>()
            val first = find(q)
            if (first != null) out.add(first)
            if (q.name.isEmpty()) return out
            for (ch in channels) {
                if (out.size >= max) break
                if (ch === first) continue
                val cc = LiveCountry.of(ch, categoryCountry)
                if (!q.country.isEmpty() && !cc.isEmpty() && cc != q.country) continue
                if (fit(LiveCountry.split(ch.name).name, q.name) >= 60) out.add(ch)
            }
            return out
        }

        fun countryOf(ch: Xtream.Channel): String {
            return LiveCountry.of(ch, categoryCountry)
        }
    }

    private var cached: Catalog? = null
    private var cachedAt = 0L

    /** The catalog, read again only when the saved list changed. Blocking (the first time reads the whole list). */
    @JvmStatic
    fun catalog(c: Context): Catalog? {
        synchronized(this) {
            val at = LiveHide.stamp(c)
            if (cached == null || cachedAt != at) {
                var l = Xtream.saved(c) ?: return null
                if (LiveProfiles.kids(c)) l = LiveProfiles.kidsOnly(c, l)
                cached = Catalog(l, LiveHide.shown(c, Xtream.recent(c)))
                cachedAt = at
            }
            return cached
        }
    }
}
