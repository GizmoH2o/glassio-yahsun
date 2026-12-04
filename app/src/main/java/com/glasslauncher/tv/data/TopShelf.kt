package com.glasslauncher.tv.data

/**
 * Top Shelf (Settings › Home), as on Apple TV: an app selected on Home shows its titles above the apps. Apps can't
 * hand theirs to a launcher other than Google TV's here, so they come from what Glassio knows: what you're watching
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

    /** The Apps folder's shelf: what's from any of its apps [pkgs] (watched in one, or on its service); each once. */
    fun picksForAll(pkgs: Set<String>, watching: List<HeroItem>, more: List<HeroItem>): List<HeroItem> {
        fun onOne(h: HeroItem) = NuvioLaunch.platformPkg(h.platform) in pkgs
        val seen = HashSet<String>()
        return (watching.filter { w -> pkgs.any { watchedIn(w.source, it) } || onOne(w) } + more.filter { onOne(it) })
            .filter { seen.add(it.key) }.take(MAX)
    }

    /** The titles for [pkg]'s shelf: [watching] in it or on its service first, then [more] on its service; each once. */
    fun picks(pkg: String, watching: List<HeroItem>, more: List<HeroItem>): List<HeroItem> {
        fun onIt(h: HeroItem) = NuvioLaunch.platformPkg(h.platform) == pkg
        val seen = HashSet<String>()
        return (watching.filter { watchedIn(it.source, pkg) || onIt(it) } + more.filter { onIt(it) })
            .filter { seen.add(it.key) }.take(MAX)
    }
}
