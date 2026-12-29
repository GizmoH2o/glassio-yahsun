package com.glasslauncher.tv.data

/**
 * Top Shelf (Settings › Home), as on Apple TV: an app selected in Home's dock fills the screen with what you were watching in
 * it. Apps can't hand their titles to a launcher other than Google TV's here, so they come from what Glassio knows: what you're watching
 * in that app (Continue watching's Nuvio and Stremio cards), then what's on that streaming service (a title's
 * platform), from Continue watching, your lists and the catalogs.
 */
object TopShelf {
    /** The most titles an app's shelf shows. */
    const val MAX = 5

    private val NUVIO = setOf("space.nuvio.nativelegacy", "com.nuvio.tv", "com.nuvio.app", "com.nuvio.tv.test", "com.nuvioreshaped.tv", "app.onetube.tv", "com.nuvio.livetv")
    private val STREMIO = setOf("com.stremio.one")

    /** A Continue watching card from [source] ("Nuvio", "Nuvio Legacy", "Stremio") was watched in the app [pkg]. */
    fun watchedIn(source: String, pkg: String): Boolean = when (source) {
        "Nuvio", "Nuvio Legacy" -> pkg in NUVIO
        "Stremio" -> pkg in STREMIO
        else -> false
    }

    /** The titles for [pkg]'s shelf: [watching] in it or on its service first, then [more] on its service; each once. */
    fun picks(pkg: String, watching: List<HeroItem>, more: List<HeroItem>, label: String = ""): List<HeroItem> {
        fun onIt(h: HeroItem) = NuvioLaunch.platformPkg(h.platform) == pkg
        // (An app that tells the TV what you're watching in it: its cards carry its name.)
        fun its(h: HeroItem) = label.isNotBlank() && h.source == label
        val seen = HashSet<String>()
        // (Its own first: the Nuvio apps share an account, so each knows the others' titles too.)
        return (watching.filter { watchedIn(it.source, pkg) || its(it) || onIt(it) }.sortedByDescending { its(it) } + more.filter { onIt(it) })
            .filter { seen.add(it.key) }.take(MAX)
    }

    // What the big picture says while a tile of the dock is selected: a title with its one line (in HeroItem.sub).
    private const val DOCK = "dock:"
    fun isDock(h: HeroItem) = h.key.startsWith(DOCK)
    fun onDock(h: HeroItem, line: String) = h.copy(key = DOCK + h.key, sub = line, overview = "")
    /** An app with no title to show: its name, and [line]. */
    fun plain(key: String, name: String, line: String) =
        HeroItem(DOCK + key, "", "", name, "", "", "", "", "", "", emptyList(), "", sub = line)

    /** Minutes in "2h 6m", "52 min", "1 h"; 0 when it doesn't say. */
    internal fun minutes(runtime: String): Int {
        val h = Regex("(\\d+)\\s*h").find(runtime)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val m = Regex("(\\d+)\\s*m").find(runtime)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return h * 60 + m
    }

    /** "S2 · E5, 31 minutes left  ·  Nuvio": where you are in [h], or what it is; then the app ([label]). [tr]: into the language on. */
    fun line(h: HeroItem, label: String, tr: (String) -> String): String {
        val left = when {
            h.progress < 0f -> ""
            h.upNext -> tr("up next")
            else -> {
                val m = Math.round(minutes(h.runtime) * (1f - h.progress))
                if (m > 1) tr("$m minutes left") else if (h.progress > 0f) tr("${Math.round(h.progress * 100)}% watched") else ""
            }
        }
        val at = if (h.progress >= 0f) listOf(h.sub, left).filter { it.isNotBlank() }.joinToString(", ")
        else listOf(h.genres.firstOrNull().orEmpty().let { if (it.isBlank()) "" else tr(it) }, h.year).filter { it.isNotBlank() }.joinToString(" · ")
        return listOf(at.replaceFirstChar { it.uppercase() }, label).filter { it.isNotBlank() }.joinToString("  ·  ")
    }

    /** "On now on 9665 · Hub Premier 1, until 10:30". */
    fun liveLine(channel: String, until: String, tr: (String) -> String): String =
        (if (channel.isBlank()) tr("On now") else tr("On now on $channel")) + if (until.isBlank()) "" else ", " + tr("until $until")
}
