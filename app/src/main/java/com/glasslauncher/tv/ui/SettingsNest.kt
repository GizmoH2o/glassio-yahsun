package com.glasslauncher.tv.ui

import com.glasslauncher.tv.live.LiveRows

/**
 * Settings that only do something with another one on: they stand under it, one step in, and only while it's on. What a
 * group ([SettingsPages.Group]) shows goes through [arrange]; a setting keeps its own place in the search.
 */
internal object SettingsNest {
    /** [kids] under [of], in this order; [hides]: gone while it's off (else they also count without it). */
    private class Under(val of: String, val kids: List<String>, val hides: Boolean = true)
    private fun live(id: Int) = "live:$id"
    private fun under(of: Int, vararg kids: Int, hides: Boolean = true) = Under(live(of), kids.map(::live), hides)

    /** By the group they're in. (Rows that are only written while theirs is on are here too, for where they stand.) */
    private val UNDER: Map<String, List<Under>> = mapOf(
        "Rows on Home" to listOf(Under("Today page", listOf("Open Today in the morning"))),
        "Big picture" to listOf(Under("Auto-play", listOf("Title time"))),
        "Posters and cards" to listOf(
            Under("Posters open up when selected", listOf("Open card", "Card opens after", "Card opening", "Keep the row open", "Card style", "Trailer in the open card")),
            Under("Trailer in the open card", listOf("Trailer sound in the card")),
            Under("Rich title pages", listOf("Tell me when it's on")),
        ),
        "Trailers" to listOf(Under("Trailers", listOf("Trailer mode"))),
        "Continue Watching" to listOf(Under("Continue watching on Home", listOf("OK on Continue watching", "Keep", "New episodes first", "Up next", "Episode pictures"))),
        "At a glance" to listOf(Under("At a glance row", listOf("Weather forecast", "Prayer times", "Guest Wi-Fi", "Calendars", "Home Assistant readings"))),
        "Clock and weather" to listOf(Under("Show clock", listOf("Show date", "Clock position"))),
        "Apps and icons" to listOf(Under("Colour on focus", listOf("Selected icon plate"))),
        "Sport page and tabs" to listOf(Under("Sport page", listOf("Sport tab"))),
        "On demand" to listOf(
            Under("On demand from your provider", listOf("Save progress to Stremio and Nuvio", "Play the next episode", "Play collections", "Preload the next one", "OK to confirm a seek", "Pause screen", "Preview pictures", "Stream badges",
                "Skip intros", "Skip recaps", "Skip outros", "Skip end credits", "Anime skip times")),
            Under("Play the next episode", listOf("Are you still watching?")),
            Under("Play collections", listOf("Play the next one", "Pass over what I've watched")),
        ),
        "Screensaver" to listOf(Under("Type", listOf("Photos from", "Each photo stays", "Slow zoom", "Poster motion", "Your titles first"), hides = false)),
        "Home Assistant" to listOf(Under("Tell Home Assistant what's on", listOf("Events to Home Assistant"))),
        SettingsPages.HOME_BUTTON to listOf(Under("Home button opens Glassio", listOf("Back from standby: Glassio"))),
        SettingsPages.PHONE to listOf(Under("Phone remote", listOf("Live TV on the phone page", "Calendar on the phone page"), hides = false)),
        SettingsPages.BACKUP to listOf(Under("Sync with other TVs", listOf("Pair a TV", "Paired TVs"))),
        "Music" to listOf(Under("Music", listOf("Music in Control Center", "Music in the dock", "Lyrics", "Island on the screensaver", "Island on the home screen"))),
        "Connection" to listOf(under(LiveRows.RESERVE_ROW, LiveRows.GROW_ROW), under(LiveRows.MERGE_ROW, LiveRows.HD_TWINS_ROW, LiveRows.SEPARATE_ROW)),
        "Sound and captions" to listOf(under(LiveRows.CC_ON_ROW, LiveRows.CC_SIZE_ROW, LiveRows.CC_STYLE_ROW, LiveRows.CC_COLOR_ROW, hides = false)),
        "Guide" to listOf(
            under(LiveRows.TAGS_ROW, LiveRows.REPEATS_ROW, LiveRows.CORRECT_ROW, LiveRows.DATES_ROW, LiveRows.KICKS_ROW, LiveRows.FIRSTS_ROW, hides = false),
            under(LiveRows.FULL_GUIDE_ROW, LiveRows.FAST_GUIDE_ROW, LiveRows.KEEP_PAST_ROW),
            under(LiveRows.SMART_ROW, LiveRows.SMART_FOLLOW_ROW, LiveRows.SMART_NEW_ROW, LiveRows.SMART_ADD_ROW),
        ),
        "Channels" to listOf(under(LiveRows.BY_COUNTRY_ROW, LiveRows.FOLD_ROW), under(LiveRows.FOLD_ROW, LiveRows.GROUP_SORT_ROW), under(LiveRows.HIDDEN_ROW, LiveRows.HIDE_ALL_ROW, hides = false)),
        "Recordings" to listOf(under(LiveRows.BREAKS_ROW, LiveRows.BREAKS_AUTO_ROW)),
        "Live TV design" to listOf(under(LiveRows.COMMUNITY_ON_ROW, LiveRows.COMMUNITY_ROW)),
        "Alerts and scores" to listOf(Under("Quiet hours", listOf("Quiet from", "Quiet until")), under(LiveRows.SCORES_ROW, LiveRows.GOALS_ROW, LiveRows.CLOSE_GAMES_ROW, LiveRows.MATCH_NEWS_ROW, LiveRows.RED_CARD_ROW,
            LiveRows.MATCH_CENTRE_ROW, LiveRows.MOMENTS_TIMING_ROW, LiveRows.MOMENT_LENGTH_ROW)),
        "Locked channels and shows" to listOf(under(LiveRows.AGE_ROW, LiveRows.UNRATED_ROW, hides = false)),
    )

    /** For the tests: every group with some, and what they name. */
    internal fun places(): Set<String> = UNDER.keys
    internal fun named(place: String): List<Pair<String, String>> = UNDER[place].orEmpty().flatMap { u -> u.kids.map { u.of to it } }

    /** A setting's name without the mark of one under another's. */
    fun plain(name: String): String = name.trimStart(' ', '·')
    fun marked(name: String?): Boolean = name?.startsWith("  · ") == true

    private fun key(r: SRow): String = r.key.ifEmpty { plain(nameOf(r).orEmpty()) }

    /** Whether what stands under [r] counts now. */
    fun isOn(r: SRow): Boolean = when (r) {
        is Toggle -> r.get()
        is Adjust -> r.value().let { v -> v != "Off" && (r.key.isEmpty() || v != r.options?.invoke()?.firstOrNull()) }     // (one of Live TV's is in its language: off is its first choice)
        else -> true
    }

    /**
     * [rows] of the group [place] as they're shown: each with how far in it stands ([SRow.depth]), one that's off with the
     * names of what it would bring ([SRow.brings]). A row marked as under another ("  · Size") stays under the one it follows.
     */
    fun arrange(place: String, rows: List<SRow>): List<SRow> {
        val table = UNDER[place].orEmpty()
        val at = HashMap<String, Int>()
        rows.forEachIndexed { i, r -> key(r).let { if (it.isNotEmpty() && it !in at) at[it] = i } }
        val over = HashMap<Int, Int>()      // a row's own place → the one it stands under
        for (u in table) { val p = at[u.of] ?: continue; for (kid in u.kids) at[kid]?.let { if (it != p) over[it] = p } }
        var last = -1
        rows.forEachIndexed { i, r -> if (i !in over && marked(nameOf(r)) && last >= 0) over[i] = last else if (!marked(nameOf(r))) last = i }
        val out = ArrayList<SRow>()
        fun put(i: Int, depth: Int) {
            val r = rows[i]
            r.depth = depth
            out += r
            val own = rows.indices.filter { over[it] == i }
            val named = table.filter { at[it.of] == i }
            // (In the table's order, after the ones that only follow it.)
            val listed = named.flatMap { u -> u.kids.mapNotNull { at[it] } }.filter { over[it] == i }
            for (k in own) if (k !in listed) put(k, depth + 1)
            val off = !isOn(r)
            r.brings = if (off) named.filter { it.hides }.flatMap { u -> u.kids.mapNotNull { at[it] } }.map { plain(nameOf(rows[it]).orEmpty()) } else emptyList()
            for (u in named) if (!u.hides || !off) for (k in u.kids.mapNotNull { at[it] }) if (over[k] == i) put(k, depth + 1)
        }
        for (i in rows.indices) if (i !in over) put(i, 0)
        return out
    }

    /** The setting [r] of [place] only counts with, when that's off now ([rows]: that group's); null: it counts. */
    fun needs(place: String, r: SRow, rows: List<SRow>): String? {
        val k = key(r)
        for (u in UNDER[place].orEmpty()) if (u.hides && k in u.kids) {
            val p = rows.firstOrNull { key(it) == u.of } ?: return null
            return if (isOn(p)) needs(place, p, rows) else plain(nameOf(p).orEmpty())
        }
        return null
    }
}
