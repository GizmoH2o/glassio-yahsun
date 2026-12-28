package com.glasslauncher.tv.live

/**
 * The categories as the channel list and the guide show them: what's yours and what's pinned first, then a line for each
 * country and kind, opened with OK. Few categories, or folding off: all of them in one list, each country's under its name.
 * Pure.
 */
internal object LiveFold {
    /** A category: its place in the lineup, its country ("" for none; null: Glassio's own, or a group of yours). */
    class Item(@JvmField val cat: Int, @JvmField val id: String, @JvmField val code: String?, @JvmField val name: String)

    /**
     * A line: a category (`cat`), Search, or a group to open; `heading` over it, "" for the ones of no country. `id`: what
     * it's moved by, "" when it can't be: a pinned one's id in the pins, a line under Browse its group's.
     */
    class Row(@JvmField val cat: Int, @JvmField val group: Group? = null, @JvmField val heading: String? = null, @JvmField val pinned: Boolean = false, @JvmField val id: String = "")

    /** `id`: `key`, after the group's it's in ("c:US", a tab, "w:Local"). `order`: on the whole of it, its groups' ids as they come. */
    class Group(@JvmField val key: String, @JvmField val rows: List<Row>, @JvmField val size: Int, @JvmField val id: String = key, @JvmField val order: List<String> = emptyList())

    const val SEARCH = -1
    const val GROUP = -2
    const val PINNED = "*pinned"
    const val BROWSE = "*browse"

    // Which group: a country's "c:US", a first word's "w:Local", or one of these.
    const val COUNTRIES = "countries"
    const val ALL_DAY = "24/7"
    const val LEAGUES = "leagues"
    const val SPORTS = "sports"
    const val STREAMING = "streaming"
    const val EVENTS = "events"
    const val REST = "rest"
    /** How the groups are sorted. */
    const val SMART = 0
    const val BY_NAME = 1
    const val BY_SIZE = 2
    const val YOURS = 3
    private const val PIN = "fold:"

    /** What a group is pinned as, among the categories' ids. */
    fun pinOf(g: Group): String = PIN + g.id
    fun isPin(id: String): Boolean = id.startsWith(PIN)

    private val KINDS = listOf(ALL_DAY, LEAGUES, SPORTS, STREAMING, EVENTS, REST)

    /** With no more than this, folding would only hide them. */
    const val FEW = 14
    /** The countries with a line of their own: yours, and the ones with at least so many categories, up to so many. */
    private const val BIG = 8
    private const val OWN_LINES = 4
    /** In a group, a first word that so many share is a line of its own. */
    private const val WORD = 4

    private val LEAGUE = Regex("\\b(NFL|NBA|WNBA|MLB|MiLB|MLS|NHL|AHL|CHL|NCAA|NCAAF|NCAAB|EPL|EFL|SPFL|UEFA|FIFA World Cup|Big Ten|SEC|ACC|Bundesliga|La ?Liga|Ligue 1|Serie A|Eredivisie|" +
        "Premier League|Champions League|Europa League|National League|Super ?League|Liga MX|F1|Formula 1|MotoGP|NASCAR|UFC|WWE|PDC|PGA|ATP|WTA|NRL|AFL|IPL)\\b", RegexOption.IGNORE_CASE)
    private val SERVICE = Regex("\\b(Netflix|Disney|Hulu|HBO|Max Original|Paramount|Peacock|Prime Video|Amazon Prime|Apple TV|iplayer|MoviStar|Sky Store|Now TV|Discovery\\+|Crunchyroll|Viaplay|Stremio)", RegexOption.IGNORE_CASE)
    private val EVENT = Regex("\\b(PPV|Pay ?Per ?View|Events?|Radio)\\b", RegexOption.IGNORE_CASE)
    private val SPORT = Regex("^(Sports?|Deportes?|Esportes?)\\b", RegexOption.IGNORE_CASE)

    fun isLeague(name: String): Boolean = LEAGUE.containsMatchIn(name)

    private fun prefix(name: String): String = if (name.contains(" | ")) name.substringBefore(" | ").trim() else ""

    /** What a category of no country is; `streams`: the prefixes (a provider's own word) that are over streaming services. */
    private fun kind(name: String, streams: Set<String>): String = when {
        name.startsWith("24/7") || name.startsWith("24-7") -> ALL_DAY
        SPORT.containsMatchIn(name) -> if (LEAGUE.containsMatchIn(name)) LEAGUES else SPORTS
        prefix(name).isNotEmpty() && streams.contains(prefix(name)) -> STREAMING
        LEAGUE.containsMatchIn(name) -> LEAGUES
        SERVICE.containsMatchIn(name) -> STREAMING
        EVENT.containsMatchIn(name) -> EVENTS
        else -> REST
    }

    /** `key`'s name for a category, without what the group already says. */
    fun label(name: String, key: String): String {
        var s = LiveCountry.splitCached(name, true).name.ifEmpty { name }
        if (s.contains(" | ")) s = LiveCountry.splitCached(LiveListRules.tail(s), true).name.ifEmpty { s }
        if (key == ALL_DAY) s = s.replaceFirst(Regex("^24[/-]7\\s*[:|-]?\\s*"), "").ifEmpty { s }
        if (key.startsWith("w:")) s = s.removePrefix(key.substring(2) + " ").ifEmpty { s }
        return s
    }

    /**
     * The whole of it, from the top. `pins`: the ids pinned, in their order. `items` come as the lineup has them:
     * Favorites, All channels, then the rest, each country's together. The groups go by `sort`: YOURS, in the `order` of
     * their ids (any new one after them); BY_NAME, by what `name` says of a key.
     */
    fun build(items: List<Item>, pins: List<String>, own: String, fold: Boolean, search: Boolean, sort: Int = SMART, order: List<String> = emptyList(), name: (String) -> String = { it }): Group {
        val byId = HashMap<String, Item>()
        for (it in items) byId[it.id] = it
        val rows = ArrayList<Row>()
        if (search) rows.add(Row(SEARCH))
        val theirs = items.filter { it.code != null }
        val all = items.getOrNull(1)?.takeIf { it.code == null }
        val groups = if (fold && theirs.size > FEW) sorted(groups(theirs, own, sort, name), sort, order, name) else emptyList()
        val folded = groups.size > 1
        for (it in items) if (it.code == null && !(folded && it === all)) rows.add(Row(it.cat))
        val top = rows.size
        fun heading(of: String) = if (rows.size == top) of else null
        for (id in pins.distinct()) {
            val it = byId[id]
            if (it?.code != null) rows.add(Row(it.cat, null, heading(PINNED), true, id))
            else if (folded && isPin(id)) within(groups, id)?.let { g -> rows.add(Row(GROUP, g, heading(PINNED), true, id)) }
        }
        val pinned = rows.size > top
        if (folded) {
            // (A group pinned is up there, not here too; one inside another stays in it as well, as a category does.)
            var first = true
            for (g in groups) {
                if (pins.contains(pinOf(g))) continue
                val one = g.rows.size == 1 && g.rows[0].group == null
                rows.add(Row(if (one) g.rows[0].cat else GROUP, if (one) null else g, if (first) BROWSE else null, false, g.id))
                first = false
            }
            if (all != null) rows.add(Row(all.cat, null, if (first) BROWSE else null))
        } else {
            val headings = LiveListRules.headings(theirs.map { it.code })
            for (i in theirs.indices) rows.add(Row(theirs[i].cat, null, headings[i] ?: if (i == 0 && pinned) BROWSE else null))
        }
        return Group("", rows, items.size, "", groups.map { it.id })
    }

    /** The group pinned as `pin`, wherever it is. */
    private fun within(groups: List<Group>, pin: String): Group? {
        for (g in groups) {
            if (pinOf(g) == pin) return g
            within(g.rows.mapNotNull { it.group }, pin)?.let { return it }
        }
        return null
    }

    private fun categories(g: Group): Int = g.rows.sumOf { if (it.group == null) 1 else categories(it.group) }

    private fun sorted(groups: List<Group>, sort: Int, order: List<String>, name: (String) -> String): List<Group> = when (sort) {
        BY_NAME -> groups.sortedWith(compareBy<Group> { if (it.key == COUNTRIES || it.key == REST) 1 else 0 }.thenBy(java.text.Collator.getInstance()) { name(it.key) })      // (what's left over, last)
        BY_SIZE -> groups.sortedByDescending { categories(it) }
        YOURS -> groups.sortedBy { g -> order.indexOf(g.id).let { if (it < 0) Int.MAX_VALUE else it } }
        else -> groups
    }

    private fun groups(theirs: List<Item>, own: String, sort: Int, name: (String) -> String): List<Group> {
        val out = ArrayList<Group>()
        val countries = LinkedHashMap<String, MutableList<Item>>()
        for (it in theirs) if (it.code!!.isNotEmpty()) countries.getOrPut(it.code) { ArrayList() }.add(it)
        val lines = countries.keys.filter { it != own && countries[it]!!.size >= BIG }.sortedByDescending { countries[it]!!.size }
            .take(OWN_LINES - (if (countries.containsKey(own)) 1 else 0)).toMutableSet()
        if (countries.containsKey(own)) lines.add(own)
        var others = countries.keys.filter { !lines.contains(it) }
        if (sort == BY_NAME) others = others.sortedWith(compareBy(java.text.Collator.getInstance()) { name("c:$it") })
        else if (sort == BY_SIZE) others = others.sortedByDescending { countries[it]!!.size }
        if (others.size == 1) lines.add(others[0])
        for (code in countries.keys) if (lines.contains(code)) out.add(group("c:$code", countries[code]!!))
        if (others.size > 1) {
            // Those with some of their own as lines, then the ones with one or two, under their names.
            val rows = ArrayList<Row>()
            for (code in others) if (countries[code]!!.size > 2) rows.add(Row(GROUP, group("c:$code", countries[code]!!)))
            for (code in others) if (countries[code]!!.size <= 2) for ((i, it) in countries[code]!!.withIndex()) rows.add(Row(it.cat, null, if (i == 0) code else null))
            out.add(Group(COUNTRIES, rows, others.size))
        }
        val none = theirs.filter { it.code!!.isEmpty() }
        val streams = none.groupBy { prefix(it.name) }.filter { (p, list) -> p.isNotEmpty() && !SPORT.containsMatchIn(p) && list.count { SERVICE.containsMatchIn(it.name) } * 3 >= list.size }.keys
        val kinds = none.groupByTo(LinkedHashMap()) { kind(it.name, streams) }
        // (A kind of one isn't a group.)
        for (k in KINDS) if (k != REST && kinds[k]?.size == 1) kinds.getOrPut(REST) { ArrayList() }.addAll(kinds.remove(k)!!)
        for (k in KINDS) kinds[k]?.let { list -> out.add(group(k, list.sortedBy { theirs.indexOf(it) })) }
        return out
    }

    private fun group(key: String, items: List<Item>): Group {
        val labels = items.map { label(it.name, key) }
        val words = labels.indices.groupBy { labels[it].substringBefore(' ') }.filter { (w, at) ->
            items.size > WORD * 2 && at.size >= WORD && w.length > 2 && at.all { labels[it].length > w.length + 1 && labels[it][w.length + 1].isLetterOrDigit() }
        }
        val rows = ArrayList<Row>()
        for (i in items.indices) {
            val word = labels[i].substringBefore(' ')
            val at = words[word]
            if (at == null) rows.add(Row(items[i].cat))
            else if (at[0] == i) rows.add(Row(GROUP, Group("w:$word", at.map { Row(items[it].cat) }, at.size, "$key\tw:$word")))
        }
        return Group(key, rows, items.size)
    }

    /** The way to category `cat`: the groups from the top to the one it's in, and its row there; null: it isn't in. */
    fun find(from: Group, cat: Int): Pair<List<Group>, Int>? {
        val at = from.rows.indexOfFirst { it.group == null && it.cat == cat }
        if (at >= 0) return Pair(listOf(from), at)
        for (r in from.rows) {
            val f = if (r.group == null) null else find(r.group, cat)
            if (f != null) return Pair(listOf(from) + f.first, f.second)
        }
        return null
    }
}
