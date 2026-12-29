package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.Settings
import com.glasslauncher.tv.live.LiveRows
import org.json.JSONObject

/**
 * Settings as it's laid out: eight pages, each a handful of lines. A line is one setting, or a group that opens in its
 * place. The settings themselves come from their sources (SettingsScreen's lists, Live TV's rows); this says where each
 * one goes. A row this doesn't know goes with the row above it, so nothing can be lost.
 */
object SettingsPages {
    sealed interface Line
    /** One setting on the page itself: the row named [title] of [source] (a Live TV one: its [live] id). */
    class One(val source: String, val title: String, val live: Int = -1) : Line
    /** A group: [inside] names some of what it has, for the panel beside it; [heads] the headings over its sources' rows. */
    class Group(val name: String, val inside: List<String>, val order: List<String> = emptyList(), val heads: Map<String, String> = emptyMap(), val preview: Preview = Preview.NONE) : Line
    class Page(val name: String, val icon: String, val preview: Preview, val lines: List<Line>)
    /** The picture beside a page's settings. */
    enum class Preview { NONE, HOME, GUIDE, PLAYER }

    // The sources: the lists the rows are written in (SettingsScreen) and Live TV's.
    const val HOME = "Home"; const val LOOK = "Look & motion"; const val GLASS = "Clock & glass"; const val APPS = "Apps & icons"
    const val MENU = "Menu & themes"; const val MY_LIST = "My List"; const val CATALOG = "Catalogs"; const val CONTINUE = "Continue Watching"
    const val HISTORY = "Watch history"; const val SIGN_INS = "Nuvio, Stremio & Home Assistant"; const val SAVER = "Screensaver"
    const val DEVICE = "System"; const val CAMERAS = "Cameras"; const val MUSIC = "Music"; const val BUTTONS = "Remote mapping"
    const val HUE = "Hue lights"; const val SPEED = "Performance"; const val ABOUT = "About"; const val LIVE = "Live TV"; const val VOD = "On demand"; const val ALERTS = "Alerts"

    // Groups other screens open by name.
    const val PHONE = "Phone remote"
    const val CATALOGS = "Catalogs"
    const val ACCOUNTS = "Accounts"
    const val BACKUP = "Back up and restore"
    const val HOME_BUTTON = "Home button and TV access"

    val PAGES = listOf(
        Page("Look", "M12 3a9 9 0 1 0 0 18c1.5 0 2-1 1.5-2.2-.6-1.5.4-2.8 2-2.8H18a3 3 0 0 0 3-3c0-5.5-4-10-9-10zM7.5 11h.01M11 7.5h.01M15.5 8.5h.01", Preview.HOME, listOf(
            One(MENU, "Theme"), One(HOME, "Accent colour"), One(HOME, "Text size"), One(LOOK, "Light and dark"), One(HOME, "Motion"), One(LOOK, "High contrast"), One(LOOK, "Language"),
            Group("Clock and weather", listOf("Show clock", "24-hour clock", "Weather", "Weather city", "Fahrenheit"), listOf(GLASS, LOOK), preview = Preview.HOME),
            Group("More look settings", listOf("Presets", "Reduce motion", "Night mode", "Navigation sounds", "Glass blur", "Poster tilt", "Dialog style"), listOf(HOME, LOOK, MY_LIST, GLASS), preview = Preview.HOME),
        )),
        Page("Home", "M4 11l8-7 8 7v9h-5v-6H9v6H4z", Preview.HOME, listOf(
            Group("Rows on Home", listOf("First under the picture", "Home rows", "Airing this week", "For You", "Live TV on Home", "Collections", "Today page"), preview = Preview.HOME),
            Group("Big picture", listOf("Big picture shows", "Title time", "Title style", "Synopsis lines", "Artwork", "Recommendations"), preview = Preview.HOME),
            Group("Posters and cards", listOf("Posters on Home", "Posters open up when selected", "Trailer in the open card", "OK on a card", "Match cards"), listOf(HOME, LOOK), preview = Preview.HOME),
            Group("Trailers", listOf("Trailers", "Trailer mode", "Trailer player", "Trailer on More info")),
            Group("Continue Watching", listOf("Continue watching on Home", "Keep", "New episodes first", "Up next", "Clear the list"), listOf(CONTINUE, HOME)),
            Group("At a glance", listOf("At a glance row", "Weather forecast", "Prayer times", "Guest Wi-Fi", "Calendars")),
            Group("Apps and icons", listOf("Icon pack", "Apps in the dock", "Live TV in the dock", "Top Shelf", "Show Apps folder", "App lock code", "App tiles"), listOf(HOME, GLASS, APPS)),
            Group("Tabs and Control Center", listOf("Live TV tab and Following", "My List tab", "Tabs while you're in the page", "Page changes", "Preview under the tabs")),
            Group("Search", listOf("Search everything", "Mood and time filters", "Browse by genre", "Mic opens Glassio's search"), listOf(MENU, LOOK)),
        )),
        Page("Live TV", "M4 7h16v12H4zM8 3l4 4 4-4", Preview.PLAYER, listOf(
            Group("Playlists", listOf("Playlists", "Add a playlist", "Subscription", "Warn before switching")),
            Group("Connection", listOf("Connection check", "Buffer", "Live reserve", "Stream format", "Stream health")),
            Group("Player", listOf("Player buttons", "OK opens on", "Stream details on the bar", "Help when a channel keeps stopping", "Keep the channel playing"), listOf(LIVE, LOOK), preview = Preview.PLAYER),
            Group("Sound and captions", listOf("Audio language", "Captions", "Size", "Audio passthrough"), preview = Preview.PLAYER),
            Group("Guide", listOf("Guide health", "Days ahead in the guide", "Guide sources", "Guide size", "Past days to keep in the guide"), preview = Preview.GUIDE),
            Group("Channels", listOf("Hidden categories", "Sort channels", "Country tags", "Favorites order", "Channel logos"), preview = Preview.GUIDE),
            Group("Recordings", listOf("Recorded shows", "Start recordings", "Keep recording", "Delete old recordings", "Record to a USB drive")),
            Group("Live TV design", listOf("Live TV follows the theme", "Design", "Design at night", "My designs", "Community designs"), listOf(LOOK, LIVE), preview = Preview.GUIDE),
            Group("When Live TV opens", listOf("Open when the TV starts", "Open when the TV wakes up", "Live TV opens on", "Loading screen", "Previews on the home screen"), listOf(LIVE, HOME)),
        )),
        Page("Sport and alerts", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 8l4 3-1.5 4.5h-5L8 11z", Preview.NONE, listOf(
            One(LIVE, "Following", LiveRows.FOLLOW_ROW),
            One(LIVE, "Match alerts", LiveRows.MATCH_ROW),
            One(LIVE, "Hide scores on catch-up", LiveRows.SPOILER_GUARD_ROW),
            One(LIVE, "Remind me before", LiveRows.REMIND_LEAD_ROW),
            Group("Alerts and scores", listOf("Live matches on your channels", "Goal alerts", "New episodes of my series", "While something plays", "Quiet hours", "Sound"), listOf(LIVE, ALERTS), mapOf(LIVE to "Tell me about")),
            Group("Reminders", listOf("Reminders set", "Series reminders", "When the show starts", "Reminder snooze")),
            Group("Sport page and tabs", listOf("Sport page", "Sport tab", "Following tab", "On now first on Following")),
        )),
        Page("My List and catalogs", "M6 4h12v16l-6-4-6 4z", Preview.NONE, listOf(
            Group(CATALOGS, listOf("Add add-ons from my phone (QR)", "Connect to Nuvio", "Add add-on link", "Refresh catalogs")),
            Group("Lists shown in My List", listOf("Up next in My List", "Trakt watchlist in My List", "Nuvio library", "Stremio library")),
            Group("What + saves to", listOf("Save to the Nuvio library too", "Save to the Stremio library too", "Save to the Trakt watchlist too")),
            One(SIGN_INS, "Open titles in"),
            Group("On demand", listOf("On demand from your provider", "Play the next episode", "Play collections", "Play the next one", "Pass over what I've watched", "Preload the next one", "OK to confirm a seek", "Pause screen", "Preview pictures", "Are you still watching?", "Skip intros", "Skip end credits")),
            Group("Watch history", listOf("What you're watching", "The episodes you finished")),
        )),
        Page("Family", "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM3 20c0-4 2.5-6 6-6s6 2 6 6M16 5a3 3 0 0 1 0 6M17.5 14c2.3.5 3.5 2.5 3.5 6", Preview.NONE, listOf(
            Group("Profiles", listOf("Home's profiles", "Live TV's profiles"), listOf(HOME, LIVE), mapOf(LIVE to "Live TV")),
            Group("PIN", listOf("Home PIN", "Parental PIN"), listOf(HOME, LIVE)),
            Group("Locked channels and shows", listOf("Locked categories", "Lock adult categories", "Lock shows rated")),
            One(HOME, "Ask who's watching"),
            Group("Kids limits", listOf("Kids Home", "Kids profiles' time a day", "Kids profiles' bedtime", "Kids profiles' age rating"), listOf(HOME, LIVE)),
        )),
        Page("Remote and devices", "M8 3h8v18H8zM12 7h.01M11 12h2M11 15h2", Preview.NONE, listOf(
            Group("Buttons", listOf("Add a button", "Hold Home", "Live TV's buttons", "Hold Back for Home", "Mouse", "Remote guide"), listOf(BUTTONS, LOOK, DEVICE)),
            Group(PHONE, listOf("Phone remote", "Live TV on the phone page", "Calendar on the phone page")),
            Group("Hue lights", listOf("Hue Sync", "Find the bridge", "Lights", "Intensity", "Brightness")),
            Group("Cameras", listOf("Find cameras", "Cameras in Control Center", "Hold Home shows a camera", "Doorbell pop-up")),
            Group("Home Assistant", listOf("Home Assistant address", "Home Assistant token", "Tell Home Assistant what's on", "Pictures in alerts")),
            Group("Music", listOf("Music", "Music in Control Center", "Lyrics", "Island on the screensaver")),
        )),
        Page("Accounts and system", "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.1 2.1M16.3 16.3l2.1 2.1M18.4 5.6l-2.1 2.1M7.7 16.3l-2.1 2.1", Preview.NONE, listOf(
            Group(ACCOUNTS, listOf("Nuvio", "Stremio", "Trakt", "Simkl", "Jellyfin", "TMDB token"), listOf(SIGN_INS, CONTINUE)),
            Group(BACKUP, listOf("Back up settings", "Restore a backup", "Weekly backup", "Sync with other TVs"), listOf(DEVICE, LIVE), mapOf(LIVE to "Live TV")),
            Group("Performance", listOf("Mode", "Picture quality", "Picture cache", "Glass detail")),
            Group("Screensaver", listOf("Type", "Start after", "Your titles first", "Followed matches", "Preview now")),
            Group(HOME_BUTTON, listOf("Home button opens Glassio", "Replace Google TV's home", "Open Glassio when the TV starts", "Allow Glassio")),
            Group("Updates and about", listOf("Check for updates", "Beta updates", "Storage", "Test the connection", "Save a problem report"), listOf(ABOUT, DEVICE)),
        )),
    )

    /** Where a source's rows go: [rest] unless named in [to] (a note: by how it starts). */
    private class Src(val rest: String, val to: Map<String, String> = emptyMap())
    private fun to(vararg p: Pair<String, List<String>>): Map<String, String> = p.flatMap { (place, rows) -> rows.map { it to place } }.toMap()

    private val PLACES: Map<String, Src> = mapOf(
        HOME to Src("Big picture", to(
            "Look" to listOf("Accent colour", "Text size", "Motion"),
            "More look settings" to listOf("Presets", "Follow the TV's animation speed", "Slow zoom"),
            "Rows on Home" to listOf("First under the picture", "My List on Home", "Today page", "Open Today in the morning", "Airing this week", "Movies in your library", "Series in your library", "Home rows",
                "Collections", "Your collections", "For You", "Live TV on Home", "Automatic rows"),
            "Big picture" to listOf("Big picture follows the selection", "The big picture:", "Big picture shows", "Changing title", "Going down the page", "Because you watched", "Seasonal picks first",
                "Recommendations", "Titles you're not interested in", "Auto-play", "Title time", "Slide transition", "Title style", "Logo / title size", "Synopsis lines", "Titles per catalog",
                "Total titles", "Shuffle all catalogs", "Synopsis language", "Artwork", "Reset pictures picked per title", "Reload titles now"),
            "Posters and cards" to listOf("Posters on Home", "For You cards", "Numbers on charts", "Service logos on posters", "Posters open up when selected", "Open card", "Card opens after", "Card opening", "Keep the row open", "Card style", "Trailer in the open card", "Trailer sound in the card",
                "Episodes", "OK on a card", "Rich title pages", "Match cards", "Channel colours"),
            "Trailers" to listOf("Trailers", "Trailer player", "Trailer on More info"),
            "Continue Watching" to listOf("OK on Continue watching"),
            "Apps and icons" to listOf("Top Shelf"),
            "When Live TV opens" to listOf("Live TV opens on"),
            "At a glance" to listOf("At a glance:", "At a glance row", "Weather forecast", "Prayer times", "Guest Wi-Fi", "Calendars", "Home Assistant readings"),
            "Profiles" to listOf("Profiles:"),
            "Family" to listOf("Ask who's watching"),
            "PIN" to listOf("Home PIN"),
            "Kids limits" to listOf("Kids Home", "Apps in Kids mode"),
        )),
        LOOK to Src("More look settings", to(
            "Look" to listOf("Language", "Light and dark", "High contrast"),
            "More look settings" to listOf("Night mode", "Reduce motion", "Landing page", "What's new after an update", "Poster tilt", "Scroll long text", "Bounce at a row's end", "No connection banner",
                "Navigation sounds", "Dialog style", "Colour from the picture"),
            "Clock and weather" to listOf("Now playing in the top bar"),
            "Buttons" to listOf("Remote guide", "Live TV's buttons", "Hold Back for Home"),
            "Live TV design" to listOf("Live TV follows the theme"),
            "Posters and cards" to listOf("People's pages"),
            "Search" to listOf("Search keyboard", "Browse by genre", "Glassio's listening screen", "Search from Live TV", "Mic opens Glassio's search"),
            "Player" to listOf("Keep the channel playing"),
        )),
        GLASS to Src("Clock and weather", to(
            "Clock and weather" to listOf("Show clock", "24-hour clock", "Show date", "Clock position", "Weather", "Weather city", "Fahrenheit", "Button names"),
            "More look settings" to listOf("Corner radius", "Glass blur", "Glass brightness"),
            "Apps and icons" to listOf("App tiles", "Colour on focus", "Selected icon plate", "Bounce at the edges", "Lift selected icon", "Show phone apps too", "Inputs in their own row", "Name what's plugged in"),
        )),
        APPS to Src("Apps and icons"),
        MENU to Src("Tabs and Control Center", to(
            "Look" to listOf("Theme"),
            "Tabs and Control Center" to listOf("Live TV tab and Following", "My List tab", "Tabs while you're in the page", "Page changes", "Preview under the tabs", "Live match on the tabs", "Weather in Control Center"),
            "Sport page and tabs" to listOf("Following tab", "Sport page", "Sport tab", "On now first on Following"),
            "Search" to listOf("Search everything", "Mood and time filters"),
        )),
        MY_LIST to Src("Lists shown in My List", to(
            "What + saves to" to listOf("Save to the Nuvio library too", "Save to the Stremio library too", "Save to the Trakt watchlist too"),
            "Lists shown in My List" to listOf("Up next in My List", "Trakt watchlist in My List", "Nuvio library", "Stremio library", "In My List:"),
            "More look settings" to listOf("Page look"),
        )),
        CATALOG to Src(CATALOGS),
        CONTINUE to Src("Continue Watching", to(
            ACCOUNTS to listOf("Connect Trakt account", "Sign out of Trakt"),
            "Continue Watching" to listOf("Other video apps"),
        )),
        HISTORY to Src("Watch history"),
        SIGN_INS to Src(ACCOUNTS, to(
            "My List and catalogs" to listOf("Open titles in"),
            "Home Assistant" to listOf("Home Assistant webhook", "Tell Home Assistant what's on", "Events to Home Assistant", "Send a test event", "Control from Home Assistant", "Pictures in alerts",
                "Home Assistant address", "Home Assistant token"),
            ACCOUNTS to listOf("TMDB token"),
        )),
        SAVER to Src("Screensaver"),
        DEVICE to Src(HOME_BUTTON, to(
            "Updates and about" to listOf("Save a problem report", "Beta updates", "Storage", "Test the connection", "What's new", "Set up Glassio again", "Unneeded apps"),
            PHONE to listOf("Phone remote", "Live TV on the phone page", "Calendar on the phone page"),
            BACKUP to listOf("Weekly backup", "Backup to WebDAV", "Sync with other TVs", "Pair a TV", "Paired TVs", "Back up settings", "Restore a backup"),
            "Buttons" to listOf("Guide button opens Live TV's guide", "Mouse"),
            HOME_BUTTON to listOf("Open Glassio when the TV starts", "Replace Google TV's home", "Home button opens Glassio", "Back from standby: Glassio", "Turn on the accessibility service",
                "Turn it on with ADB", "Choose default home app", "TV access (ADB):"),
        )),
        ALERTS to Src("Alerts and scores"), VOD to Src("On demand"), CAMERAS to Src("Cameras"), MUSIC to Src("Music"), BUTTONS to Src("Buttons"), HUE to Src("Hue lights"), SPEED to Src("Performance"), ABOUT to Src("Updates and about"),
    )

    val SOURCES: Set<String> = PLACES.keys

    /** Where each row of [source] goes, in their order: by its name ([name]; a note's words, null: a heading), a row it doesn't know with the one above. Pure. */
    fun places(source: String, names: List<String?>): List<String> {
        val src = PLACES.getValue(source)
        var last = src.rest
        var page: String? = null        // the page the one above is on itself
        val out = names.map { n ->
            val at = if (n == null) null else src.to[n] ?: src.to.entries.firstOrNull { it.key.endsWith(":") && n.startsWith(it.key) }?.value
            // What follows a setting that's on a page itself has no place there: with the rest of its list. What's under it does.
            if (at == null && SettingsNest.marked(n)) page?.let { return@map it }
            page = at?.takeIf { PAGES.any { p -> p.name == it } }
            if (at != null) last = if (page != null) src.rest else at
            at ?: last
        }.toMutableList()
        // A heading goes with what's under it.
        for (i in out.indices.reversed()) if (names[i] == null && i + 1 < out.size) out[i] = out[i + 1]
        return out
    }

    /** Whether [source] says where a row named [title] goes. */
    internal fun knows(source: String, title: String): Boolean = PLACES.getValue(source).let { it.to.isEmpty() || title in it.to }
    internal fun named(source: String): Set<String> = PLACES.getValue(source).to.keys

    /** Where Live TV's setting [id] goes; [section]: its section there (each has its own Reset). Pure. */
    fun livePlace(id: Int, section: Int): String = when (if (id == LiveRows.RESET_ROW && section == 6) LiveRows.AGE_ROW else id) {     // (6's Reset: the age lock's)
        LiveRows.FOLLOW_ROW, LiveRows.MATCH_ROW, LiveRows.SPOILER_GUARD_ROW, LiveRows.REMIND_LEAD_ROW -> "Sport and alerts"
        LiveRows.SCHEDULE_ROW, LiveRows.SERIES_ROW, LiveRows.REMIND_AUTO_ROW, LiveRows.SNOOZE_ROW, LiveRows.REMIND_WATCHING_ROW, LiveRows.UP_NEXT_ROW -> "Reminders"
        LiveRows.PASSTHROUGH_ROW, LiveRows.AUDIO_LANG_ROW, LiveRows.CC_ON_ROW, LiveRows.CC_SIZE_ROW, LiveRows.CC_STYLE_ROW, LiveRows.CC_COLOR_ROW -> "Sound and captions"
        LiveRows.BOOT_ROW, LiveRows.WAKE_ROW, LiveRows.OPENING_ROW, LiveRows.PREVIEW_ROW -> "When Live TV opens"
        LiveRows.CHECK_ROW, LiveRows.FORMAT_ROW, LiveRows.BUFFER_ROW, LiveRows.RESERVE_ROW, LiveRows.GROW_ROW, LiveRows.REWIND_ANY_ROW, LiveRows.BRIDGE_ROW, LiveRows.FRAME_RATE_ROW,
        LiveRows.TUNNELING_ROW, LiveRows.MERGE_ROW, LiveRows.HD_TWINS_ROW, LiveRows.AVOID_BAD_ROW, LiveRows.SEPARATE_ROW, LiveRows.HEALTH_ROW -> "Connection"
        LiveRows.PIN_ROW -> "PIN"
        LiveRows.LOCKED_ROW, LiveRows.LOCK_ADULT_ROW, LiveRows.AGE_ROW, LiveRows.UNRATED_ROW -> "Locked channels and shows"
        LiveRows.PROFILES_ROW, LiveRows.ASK_PROFILE_ROW -> "Profiles"
        LiveRows.EXPORT_ROW, LiveRows.IMPORT_ROW -> BACKUP
        else -> when (section) { 0 -> "Player"; 1 -> "Channels"; 2 -> "Guide"; 3 -> "Live TV design"; 4 -> "Alerts and scores"; 5 -> "Recordings"; 6 -> "Kids limits"; else -> "Playlists" }
    }

    /** What Live TV's Reset of [section] puts back (LiveRows.reset). */
    fun resets(section: Int): String = when (section) {
        0 -> "Back to how they first were: the player, the connection, sound and captions, and when Live TV opens"
        1 -> "Back to how they first were: how channels are sorted, their logos and badges, and suggested favorites"
        2 -> "Back to how it first was: the guide's look, times and tags"
        3 -> "Back to how it first was: Live TV's design"
        4 -> "Back to how they first were: reminders, match alerts and scores"
        5 -> "Back to how they first were: recording times and what's asked. Your recordings stay"
        6 -> "Back to how they first were: Lock shows rated, Live TV's Ask who's watching and how much history is kept. The PIN stays"
        else -> "These settings as they first were"
    }

    /** The sources with rows on [place] (a page or a group), in the order they're listed there. */
    fun sources(place: String): List<String> {
        val page = PAGES.firstOrNull { it.name == place }
        if (page != null) return page.lines.filterIsInstance<One>().map { it.source }.distinct()
        val g = group(place) ?: return emptyList()
        val all = PLACES.filter { (_, s) -> s.rest == place || s.to.containsValue(place) }.keys + (if (place in LIVE_PLACES) listOf(LIVE) else emptyList())
        return g.order.filter { it in all } + all.filter { it !in g.order }
    }
    private val LIVE_PLACES: Set<String> by lazy {
        LiveRows.SECTION_ROWS.flatMapIndexed { s, rows -> rows.filterNot { LiveRows.head(it) }.map { livePlace(it, s) } }.toSet()
    }

    fun group(name: String): Group? = PAGES.firstNotNullOfOrNull { p -> p.lines.filterIsInstance<Group>().firstOrNull { it.name == name } }
    /** The page [place] is on (itself, when it's a page). */
    fun pageOf(place: String): Page = PAGES.firstOrNull { p -> p.name == place || p.lines.any { it is Group && it.name == place } } ?: PAGES[0]

    /** Every place Settings can be opened at, by number (an intent's, a button's); 0: where it was left. */
    val STOPS: List<String> = listOf("") + PAGES.flatMap { p -> listOf(p.name) + p.lines.filterIsInstance<Group>().map { it.name } }
    fun at(place: String): Int = STOPS.indexOf(place).coerceAtLeast(0)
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
            listOf("Trailers don't play by themselves", "No suggestions, automatic rows or At a glance", "No Sport tab", "No pictures as you move along your apps")) { s ->
            s.trailerMode = "off"; s.cardTrailerSec = 0
            s.homeForYou = false; s.homeAuto = false; s.widgetsRow = false; s.heroBecause = false
            s.homeTicker = false; s.sportTab = false; s.topShelf = false
        },
        Preset("Cinematic", "Big pictures that move, and trailers",
            listOf("Trailers play by themselves, with sound in the open card", "Posters open up as you rest on them", "The page takes the picture's colour", "What you were watching, as you move along your apps")) { s ->
            s.trailerMode = "auto"; s.cardTrailerSec = 3; s.cardTrailerSound = true
            s.homeExpand = true; s.backdropTint = true; s.heroGallery = true; s.titleRich = true; s.topShelf = true; s.posterTilt = true
        },
        Preset("Sport fan", "Your teams first, everywhere",
            listOf("Sport and Following tabs in the top bar", "Matches and scores on Home", "Who's playing now first on Following", "Your next match on the screensaver")) { s ->
            s.sportTab = true; s.sportPage = true; s.menuFollowing = true; s.followSoonest = true
            s.homeTicker = true; s.homeLive = true; s.widgetsRow = true; s.saverMatch = true
        },
        Preset("Fast", "For a slower TV: the smoothest it can be",
            listOf("Lighter pictures and glass", "Trailers don't play by themselves", "Posters don't open up", "No colour from the picture or pictures as you move along your apps")) { s ->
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
