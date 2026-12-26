package com.glasslauncher.tv

/**
 * The home screen can be started by any app on the TV. Asked that way, it only opens pages (Live TV, Settings, My
 * List, a title, a search: what Live TV, the remote's buttons and the phone ask of it). Everything else a launch can
 * carry (the theme, the Home Assistant link, Sync pairing, a dump of the settings: the terminal helpers) only counts
 * from the TV's own command line, which alone can write the flag in Android's global settings:
 * `adb shell settings put global glassio_dev_helpers 1`.
 */
object LaunchGuard {
    /** The global setting that lets the terminal helpers work (other apps can read it, not write it). */
    const val FLAG = "glassio_dev_helpers"

    /** What any app may ask: pages, a title, a search, the small Live TV window (read from Glassio's own file). */
    private val OPEN = AskFor.REQUESTS.toSet() + setOf(
        "open_tmdb", "open_tmdb_tv", "open_tmdb_name", "open_tmdb_year", "open_tmdb_back", "open_search_filter", "open_search_back", "open_settings_back", "open_app",
        "live_open", "now_playing", "open_quick", HomeKeyService.EXTRA_BY_KEY,
    )

    /** Whether a launch's [key] counts ([dev]: the command line's flag is on). Pure. */
    fun allowed(key: String, dev: Boolean): Boolean = dev || key in OPEN

    /** The keys of a launch that count. Pure. */
    fun kept(keys: Set<String>, dev: Boolean): Set<String> = keys.filterTo(HashSet()) { allowed(it, dev) }

    /** Whether the command line's flag is on. */
    fun dev(ctx: android.content.Context): Boolean =
        runCatching { android.provider.Settings.Global.getString(ctx.contentResolver, FLAG) == "1" }.getOrDefault(false)

    /** [i] with only what counts: what's left out is logged once. */
    fun clean(ctx: android.content.Context, i: android.content.Intent): android.content.Intent {
        val keys = i.extras?.keySet()?.toSet().orEmpty()
        if (keys.isEmpty()) return i
        val dev = dev(ctx)
        val drop = keys - kept(keys, dev)
        if (drop.isEmpty()) return i
        com.glasslauncher.tv.data.Glog.w("A launch asked for $drop: left out (only from the TV's command line)")
        return android.content.Intent(i).apply { drop.forEach { removeExtra(it) } }
    }
}
