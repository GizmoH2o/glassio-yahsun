package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.Settings
import org.json.JSONObject

/**
 * Settings' pages in the order they're listed, by name: other screens open one by its name (their numbers changed each
 * time a page was added, and the welcome's Restore a backup opened Screensaver).
 */
object SettingsPages {
    const val PHONE = "Manage from phone"
    const val CATALOGS = "Catalogs"
    const val ACCOUNTS = "Accounts & Home Assistant"
    const val SYSTEM = "System"
    /** Live TV's own pages, in its sections' order (LiveRow.page). */
    val LIVE = listOf("Player", "Channels", "Guide", "Live TV design", "Alerts", "Recordings")
    const val LIVE_REST = "Family & account"

    val ORDER = listOf("Home", "Look & motion", "Apps & icons", CATALOGS, "Continue Watching", "Watch history") + LIVE + LIVE_REST +
        listOf(ACCOUNTS, "Screensaver", PHONE, SYSTEM, "Cameras", "Music", "Hue lights", "Remote mapping", "About")

    fun at(name: String): Int = ORDER.indexOf(name).coerceAtLeast(0)

    /** The rows a page shows first; the others are under Advanced. A page not here shows them all. */
    private val MAIN = mapOf(
        "Home" to setOf("Presets", "Accent colour", "Text size", "Motion", "Home rows", "My List on Home", "Airing this week", "Live TV on Home",
            "Open card", "Trailers", "Auto-play", "Synopsis language", "At a glance row", "Ask who's watching", "Kids Home"),
        "Look & motion" to setOf("Language", "Theme", "Light and dark", "Reduce motion", "High contrast", "Mode", "Live TV follows the theme",
            "Keep the channel playing", "Navigation sounds", "Show clock", "Weather", "Weather city", "Hide the top bar", "Sport tab", "News tab"),
        "Screensaver" to setOf("Type", "Start after", "TV screensaver starts after (ADB)", "Your titles first", "Show clock", "Followed matches",
            "Back on the home screen starts it", "Preview now", "Use as system screensaver"),
        SYSTEM to setOf("Phone remote", "Back up settings", "Restore a backup", "Weekly backup", "Sync with other TVs", "Open Glassio when the TV starts",
            "Replace Google TV's home", "Home button opens Glassio", "Turn on the accessibility service", "Turn it on with ADB", "Storage",
            "Test the connection", "Save a problem report"),
    )

    /** Fewer than this left over isn't worth hiding. */
    private const val FEW = 4

    /**
     * A page's rows as (shown, under Advanced), in their own order. A row of another's ("  · Size") stays with it, and a
     * note with what's above it. [name] of a row: null for a note; [urgent]: something's wrong with it, always shown. Pure.
     */
    fun <T> split(page: String, rows: List<T>, name: (T) -> String?, urgent: (T) -> Boolean = { false }): Pair<List<T>, List<T>> {
        val main = MAIN[page] ?: return rows to emptyList()
        val shown = ArrayList<T>(); val rest = ArrayList<T>()
        var last = shown
        for (r in rows) {
            val n = name(r)
            if (n != null && !n.startsWith("  ·")) last = if (n in main || urgent(r)) shown else rest
            last.add(r)
        }
        return if (rest.size < FEW) rows to emptyList() else shown to rest
    }
}

/** Many settings at once, for a way of using the TV. What each changes is shown first, and it can be undone. */
class Preset(val name: String, val about: String, val changes: List<String>, val apply: (Settings) -> Unit)

object Presets {
    /** The Apple TV look, offered once after the update that brought it. */
    val APPLE = Preset("Apple TV look", "Home, Live TV and Settings look and move as one",
        listOf("The selected card lifts and leans, with no outline", "Selected buttons and rows are white", "Live TV's channels are under the player", "Settings in panels, in Live TV too")) { s ->
        s.motion = "apple"; s.pageLook = "apple"; s.posterTilt = true
    }
    val ALL = listOf(
        APPLE,
        Preset("Simple", "A calm Home: your lists, what's on and your apps",
            listOf("Trailers don't play by themselves", "No suggestions, automatic rows or At a glance", "No match ticker, News tab or Sport tab", "No titles above your apps")) { s ->
            s.trailerMode = "off"; s.cardTrailerSec = 0
            s.homeForYou = false; s.homeAuto = false; s.widgetsRow = false; s.heroBecause = false
            s.homeTicker = false; s.newsTab = false; s.sportTab = false; s.topShelf = false
        },
        Preset("Cinematic", "Big pictures that move, and trailers",
            listOf("Trailers play by themselves, with sound in the open card", "Posters open up as you rest on them", "The page takes the picture's colour", "Titles above your apps")) { s ->
            s.trailerMode = "auto"; s.cardTrailerSec = 3; s.cardTrailerSound = true
            s.homeExpand = true; s.backdropTint = true; s.heroGallery = true; s.titleRich = true; s.topShelf = true; s.posterTilt = true
        },
        Preset("Sport fan", "Your teams first, everywhere",
            listOf("Sport and Following tabs in the top bar", "Matches and scores on Home", "Who's playing now first on Following", "Your next match on the screensaver")) { s ->
            s.sportTab = true; s.sportPage = true; s.menuFollowing = true; s.followSoonest = true
            s.homeTicker = true; s.homeLive = true; s.widgetsRow = true; s.saverMatch = true
        },
        Preset("Fast", "For a slower TV: the smoothest it can be",
            listOf("Lighter pictures and glass", "Trailers don't play by themselves", "Posters don't open up", "No colour from the picture or titles above your apps")) { s ->
            s.applyMode("performance")
            s.homeExpand = false; s.backdropTint = false; s.topShelf = false
        },
    )

    /** [p] on; what it changed is kept for Undo. A second one keeps what was there before the first. */
    fun use(s: Settings, p: Preset) {
        val before = s.dumpAll().toMap()
        val had = runCatching { JSONObject(s.presetUndo) }.getOrNull()
        p.apply(s)
        val now = s.dumpAll()
        val keys = (before.keys + now.keys).filter { it != "presetUndo" && before[it] != now[it] }.toSet()
        val old = had?.optJSONObject("was") ?: JSONObject()
        val known = had?.optJSONArray("keys")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty().toSet()
        for (k in keys - known) Settings.typed(before[k])?.let { old.put(k, it) }
        s.presetUndo = JSONObject().put("name", p.name).put("was", old).put("keys", org.json.JSONArray((known + keys).toList())).toString()
    }

    /** Live TV (another program) told how things move now: after a preset, and after undoing one. */
    fun tellLive(c: android.content.Context, s: Settings) = com.glasslauncher.tv.live.LiveHome.setMotion(c, s.primeMotion, s.appleMotion)

    /** Whether to offer the Apple TV look: asked once, and not when it's on already. Pure. */
    fun offerApple(asked: Boolean, motion: String, pageLook: String): Boolean = !asked && !(motion == "apple" && pageLook != "classic")

    /** The preset on, to undo; "" none. */
    fun on(s: Settings): String = runCatching { JSONObject(s.presetUndo).getString("name") }.getOrDefault("")

    fun undo(s: Settings) {
        val o = runCatching { JSONObject(s.presetUndo) }.getOrNull() ?: return
        val a = o.getJSONArray("keys")
        s.restore(List(a.length()) { a.getString(it) }, o.getJSONObject("was"))
        s.presetUndo = ""
    }
}
