package com.glasslauncher.tv.live

import android.app.Application
import android.content.Context
import android.content.Intent
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * What Glassio's home screen shows of Live TV (its Live TV and Following pages, drawn in Compose): the same choices
 * Zero's home screen tabs made (HomePages), as plain data. Every read is blocking: call it off the main thread.
 */
object LiveHome {
    /** Glassio's language changed (Settings › Look & motion). */
    @JvmStatic
    fun languageChanged() {
        Ui.applyLanguage()
    }

    /** Choosing favorite channels from the Live TV page: the list's categories and channels. */
    class Picker {
        class Pick {
            @JvmField var id = 0
            @JvmField var num = 0
            @JvmField var name: String? = null
        }

        internal val categories: MutableList<Xtream.Category> = ArrayList()
        internal val byId: MutableMap<Int, Xtream.Channel> = HashMap()
        internal val favorites: MutableSet<Int> = HashSet()

        fun categories(): MutableList<String> {
            val out: MutableList<String> = ArrayList()
            for (cg in categories) out.add(cg.name!!)
            return out
        }

        fun channels(category: Int): MutableList<Pick> {
            val out: MutableList<Pick> = ArrayList()
            for (ch in categories[category].channels) {
                val p = Pick()
                p.id = ch.id
                p.num = ch.num
                p.name = ch.name
                out.add(p)
            }
            return out
        }

        fun favorite(id: Int): Boolean {
            return favorites.contains(id)
        }

        fun count(): Int {
            return favorites.size
        }

        /** In or out of the favorites; true when it's in now. Background thread: it writes the file. */
        fun toggle(c: Context, id: Int): Boolean {
            val on = !favorites.contains(id)
            if (on) favorites.add(id)
            else favorites.remove(id)
            val ch = byId[id]
            if (ch != null) Xtream.setFavorite(c, ch, on)
            return on
        }
    }

    /** What the picker lists: the saved list without hidden or locked categories (a Kids profile: its own). Background thread. */
    @JvmStatic
    fun picker(c: Context): Picker {
        val out = Picker()
        var l = Xtream.saved(c) ?: return out
        if (LiveProfiles.kids(c)) l = LiveProfiles.kidsOnly(c, l)
        val hidden = LiveOptions.hidden(c)
        val away = LiveHide.away(c, l, true)
        for (i in 1 until l.categories.size) {
            var cg = l.categories[i]
            if (i == 1 && !away.isEmpty()) {       // All channels, without those
                val all = Xtream.Category()
                all.id = cg.id
                all.name = cg.name
                for (ch in cg.channels) if (!away.contains(ch.id)) all.channels.add(ch)
                cg = all
            }
            if (cg.channels.isEmpty() || hidden.contains(cg.id) || LiveOptions.isLockedAnyProcess(c, cg.id)) continue
            out.categories.add(cg)
            for (ch in cg.channels) out.byId[ch.id] = ch
        }
        for (ch in LiveHide.favorites(c)) out.favorites.add(ch.id)
        return out
    }

    /** A team's crest, as already saved on the TV ("": none or not looked for yet). */
    @JvmStatic
    fun crest(c: Context, term: String?): String {
        val f = LiveTeamInfo.saved(c, Xtream.fold(term))
        return if (f == null) "" else f.crest
    }

    /** A crest, else a popular league's or team's logo ("": none). */
    @JvmStatic
    fun picture(c: Context, term: String?): String = crest(c, term).ifEmpty { LivePopular.picture(term) }

    /** Whether something followed is a team, a league or sport, or a show (a team ESPN found counts as one). */
    @JvmStatic
    fun kind(c: Context, term: String?): LivePopular.Kind {
        val f = LiveTeamInfo.saved(c, Xtream.fold(term))
        return LivePopular.kind(term, f != null && !f.none())
    }

    /** Follows a popular one, with its other names in the guide (F1 for Formula 1). Background thread. */
    @JvmStatic
    fun followPopular(c: Context, term: String, also: String) {
        LiveFollow.add(c, term)
        if (also.isNotBlank() && LiveFollow.alsoCalled(c, term).isBlank()) LiveFollow.setAlsoCalled(c, term, also)
    }

    /** What's followed, its colour (ARGB, white words read on it): a team's own, a league's; a show's from its name. */
    @JvmStatic
    fun color(c: Context, term: String?): Int = when (kind(c, term)) {
        LivePopular.Kind.TEAM -> LiveTeamInfo.saved(c, Xtream.fold(term))?.color?.takeIf { it != 0 } ?: SportDay.sportColor("")
        LivePopular.Kind.LEAGUE -> LivePopular.color(term)
        LivePopular.Kind.SHOW -> FollowDay.showColor(term)
    }

    /** All a league's teams (ESPN's), as saved on the TV; [ask]: asked for when they aren't (background thread). */
    @JvmStatic
    fun leagueTeams(c: Context, league: LivePopular.League, ask: Boolean): List<LiveTeamInfo.Listed> =
        if (league.espn.isEmpty()) emptyList() else if (ask) LiveTeamInfo.listed(c, league.espn) else LiveTeamInfo.listedSaved(c, league.espn)

    /** Looks the followed teams up, for their crests. Background thread. */
    @JvmStatic
    fun findTeams(c: Context) {
        for (t in LiveFollow.all(c)) LiveTeamInfo.find(c, Xtream.fold(t))
    }

    /** A team's table, results, fixtures and match stats. Background thread: the network. */
    @JvmStatic
    fun teamInfo(c: Context, term: String?): LiveTeamInfo.Info? {
        if (kind(c, term) == LivePopular.Kind.LEAGUE) return LiveTeamInfo.table(LivePopular.league(term)?.espn.orEmpty())
        return LiveTeamInfo.info(c, Xtream.fold(term))
    }

    @JvmStatic
    fun recordsMatches(c: Context, term: String?): Boolean {
        return LiveFollow.recordsMatches(c, term)
    }

    @JvmStatic
    fun setRecordsMatches(c: Context, term: String?, on: Boolean) {
        LiveFollow.setRecordsMatches(c, term, on)
    }

    /**
     * The Sport page's board: live broadcasts (the guide's mark) from now to two days ahead, on the list's channels, one
     * per match (its other channels in [Airing.others]), each with its sport and, for a followed team's, its term; by
     * start. `back`: how long ago ones already over still count (Matchday's schedule: earlier today). Background thread.
     */
    @JvmStatic
    @JvmOverloads
    fun sportBoard(c: Context, back: Long = 0): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        val byEpg = if (LiveOptions.fullGuide(c)) byEpg(c) else HashMap()
        if (byEpg.isEmpty()) return out
        val phrases: MutableList<Array<String>> = ArrayList()
        for (s in LiveSport.SPORTS) for (i in 1 until s.size) phrases.add(s[i].jsplit(" "))
        val now = System.currentTimeMillis()
        val seen: MutableMap<String, MutableList<Airing>> = HashMap()
        val marks = marks(c)
        val mine = LiveFollow.all(c).map { Xtream.fold(it) }.map { it to LiveNames.of(c, it) }
        for (f in XmltvStore.findAny(c, phrases, now - back, now + 48 * 3600_000L, 6000)) {
            val ch = if (f.epg == null) null else byEpg[f.epg!!.lowercase(Locale.ROOT)]
            if (ch == null || filler(f.title) || aboutMatch(f.title)) continue
            val sport = LiveSport.of(f.title)
            if (LiveSport.OTHER == sport) continue    // a word inside another word, not a sport
            val p = Xtream.Program()
            p.title = f.title!!
            p.start = f.start
            p.end = f.end
            p.icon = f.icon ?: ""
            Xtream.mark(p)
            LiveTags.apply(c, p, f.tags, f.epg)
            if (!p.live) continue
            val same = seen.getOrPut(teamsKey(p.title) ?: Xtream.fold(p.title)) { ArrayList() }
            val at = sameBroadcast(same, p.start, p.end, teamsKey(p.title) != null)
            if (at >= 0) {
                val a = same[at]
                if (a.start < p.end && a.end > p.start && a.others.size < MORE_CHANNELS && a.channel != ch.id && a.others.none { it.channel == ch.id } &&
                    (listOf(a) + a.others).count { station(it.ch?.name) == station(ch.name) } < SAME_STATION)
                    a.others.add(airing(c, arrayOf(ch, p, a.term), marks))
                continue
            }
            if (out.size >= 400) continue
            val folded = Xtream.fold(p.title)
            val a = airing(c, arrayOf(ch, p, mine.firstOrNull { it.second.`in`(folded) }?.first ?: ""), marks)
            a.sport = sport
            out.add(a)
            same.add(a)
        }
        return out
    }

    /** A match's other channels kept, at most (the Sport page's Channels). */
    private const val MORE_CHANNELS = 11
    /** Of one station's regional channels (CTV Calgary, CTV Halifax…) at most: others would be left out for them. */
    private const val SAME_STATION = 3

    /** A channel's station: its name's first word after its country ("CA: CTV Calgary" → "ctv"). Pure. */
    @JvmStatic
    internal fun station(name: String?): String {
        val words = Xtream.fold(LiveCountry.splitCached(name ?: "", false).name.ifEmpty { name ?: "" }).jsplit(" ").filter { it.isNotEmpty() }
        return words.firstOrNull().orEmpty()
    }

    /**
     * Which of `had` (the same teams', or the same title's) a listing from `start` to `end` is again, or -1: a match's on
     * another channel or shown again within the day; anything else's only while they overlap. The same two teams the
     * next night (the NBA, baseball) are another game. Pure.
     */
    @JvmStatic
    internal fun sameBroadcast(had: List<Airing>, start: Long, end: Long, match: Boolean): Int =
        had.indexOfFirst { if (match) start < it.start + 16 * 3600_000L else start < it.end && end > it.start }

    /** The two sides of a match as its title has them ("Arsenal", "Chelsea"), or null for anything else. Pure. */
    @JvmStatic
    fun sideNames(title: String?): Pair<String, String>? {
        if (title == null || teamsKey(title) == null) return null
        val t = LiveMatchDay.teams(title)
        val low = t.lowercase(Locale.ROOT)
        for (v in VERSUS) {
            val at = low.indexOf(v)
            if (at <= 0 || at + v.length >= t.length) continue
            return t.substring(0, at).jtrim() to t.substring(at + v.length).jtrim()
        }
        return null
    }

    /** A game that's over, from its start where the channel keeps catch-up; null where it doesn't. */
    @JvmStatic
    fun openPast(c: Context, a: Airing): Intent? = if (keepsPast(a)) LiveResume.intent(c, a.ch!!, a.p!!, 0) else null

    /** Whether the channel keeps catch-up as far back as this listing. */
    @JvmStatic
    fun keepsPast(a: Airing): Boolean = a.ch != null && a.p != null && a.ch!!.archive > 0

    /**
     * Signs in to Live TV from the phone page. Refused when it's set up already: another provider is a playlist of its
     * own, in Live TV's settings. Background thread: it asks the provider. A message for the phone.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun signIn(c: Context, kind: String?, server: String, user: String?, pass: String?): String {
        if (Xtream.ready(c)) throw IOException("Live TV is set up already. To add another provider: Live TV, Settings, Profiles and account, Add a playlist.")
        if (server.isEmpty()) throw IOException("The server or link is missing.")
        if ("m3u" == kind) Xtream.signInM3u(c, server, user)
        else if ("mag" == kind) Xtream.signInMag(c, server, user)
        else Xtream.signIn(c, server, user, pass)
        LivePlaylists.signedIn(c)
        GuideJob.arm(c)
        return "Signed in. Open Live TV on the TV: it loads your channels."
    }

    /** How long the provider took to answer, in ms; 0: not signed in or a list with no account (M3U); -1: no answer. Background thread. */
    @JvmStatic
    fun pingProvider(c: Context): Long {
        if (!Xtream.ready(c) || Xtream.XTREAM != Xtream.kind(c)) return 0
        val t0 = System.currentTimeMillis()
        return if (Xtream.account(c) != null) Math.max(1, System.currentTimeMillis() - t0) else -1
    }

    /** What Live TV keeps on the TV, in bytes: the recordings, the guide. */
    @JvmStatic
    fun storage(c: Context): LongArray {
        return longArrayOf(LiveRecordings.bytes(c), c.getDatabasePath("live-guide.db").length())
    }

    /** Home is showing: an old full guide is fetched in the background, with Live TV closed. */
    @JvmStatic
    fun guideLook(c: Context) {
        GuideJob.look(c)
    }

    /** A followed team whose scores stay hidden (for watching it later). */
    @JvmStatic
    fun spoilerFree(c: Context, term: String?): Boolean {
        return LiveOptions.spoilerFree(c).contains(LiveNames.key(term))
    }

    /** `hours`: when it ends by itself (0: when you show them again). */
    @JvmStatic
    fun setSpoilerFree(c: Context, term: String?, on: Boolean, hours: Int) {
        LiveOptions.setSpoilerFree(c, LiveNames.key(term), on, if (hours <= 0) 0 else System.currentTimeMillis() + hours * 3600_000L)
        LiveMatchCards.hush(c)
    }

    /** Reduce motion, for Live TV's process too: a file, as it can't see the preferences change. */
    /**
     * The home screen's profile changed to `name`: Live TV's profile of the same name (its favorites, history and
     * design) comes on too; with none of that name, a Kids profile for a kids one. Otherwise Live TV's stays.
     */
    @JvmStatic
    fun followProfile(c: Context, name: String, kids: Boolean) {
        try {
            var pick: LiveProfiles.Profile? = null
            for (p in LiveProfiles.all(c)) if (p.name != null && p.name!!.jtrim().equals(name.jtrim(), ignoreCase = true)) { pick = p; break }
            if (pick == null && kids) for (p in LiveProfiles.all(c)) if (p.kids) { pick = p; break }
            if (pick != null) LiveProfiles.switchTo(c, pick.id)
        } catch (e: RuntimeException) {
            AppLog.w("live: couldn't follow the home screen's profile: " + e.message)
        }
    }

    /** Live TV in the home screen's own design (Settings › Look & motion), or back to the design it had. */
    @JvmStatic
    fun setMatchGlassio(c: Context, on: Boolean) { LiveTheme.matchGlassio(c, on) }
    @JvmStatic
    fun matchesGlassio(c: Context): Boolean { return LiveTheme.matchesGlassio(c) }

    /** Settings › Home › Motion, for Live TV's own rows (its Channels tab): Prime Video's, Apple TV's, or neither. */
    @JvmStatic
    fun setMotion(c: Context, prime: Boolean, apple: Boolean) {
        flag(c, "ui_prime", prime)
        flag(c, "ui_apple", apple)
    }

    private fun flag(c: Context, name: String, on: Boolean) {
        val f = File(c.filesDir, name)
        try {
            if (!on) f.delete()
            else if (!f.exists()) f.createNewFile()
        } catch (ignored: IOException) {
        }
    }

    @JvmStatic
    fun setReduceMotion(c: Context, on: Boolean) {
        val f = File(c.filesDir, "ui_still")
        try {
            if (!on) f.delete()
            else if (!f.exists()) f.createNewFile()
        } catch (ignored: IOException) {
        }
        Spring.still = on
    }

    /** Long lines scroll in Live TV (its own process: it reads the file as it opens). */
    @JvmStatic
    fun setScrollText(c: Context, on: Boolean) {
        flag(c, Marquee.OFF_FILE, !on)
        Marquee.off = !on
    }

    /** One program on one channel, as a page shows it. */
    class Airing {
        @JvmField var channel = 0
        @JvmField var number = 0
        @JvmField var channelName = ""
        @JvmField var logo = ""
        @JvmField var title = ""
        @JvmField var teams = ""
        @JvmField var sub = ""
        @JvmField var art = ""
        @JvmField var term = ""
        /** The channel's country tag ("" with the tags off or none known); channelName is then without it. */
        @JvmField var country = ""
        /** Its resolution badge (4K, 2K, FHD, HD, SD; LiveMerge.badge), "" when unknown or Resolution badges is off. */
        @JvmField var badge = ""

        @JvmField var start: Long = 0
        @JvmField var end: Long = 0
        /** A live broadcast (the guide's mark); a reminder or a recording set for it. */
        @JvmField var live = false
        @JvmField var remind = false
        @JvmField var record = false
        /** The live score's line ("2 – 1  63'"), "" without one. */
        @JvmField var score = ""
        /** On a team's page: the day's name above its first match ("Today", "Sat 18"), "" for the next ones. */
        @JvmField var day = ""
        /** A finished recording's id, for Home's search; "" for anything else. */
        @JvmField var recording = ""
        /** How far into a recording you are (0..1; -1: not started, or all watched), and what's left of it. */
        @JvmField var part = -1f
        @JvmField var leftMs = 0L
        /** The match it is, on the boards (LiveMatchCards), for a card in its teams' colours; null for none. */
        @JvmField var match: LiveMatchCards.Match? = null
        /** Its sport on the Sport page ("Football", LiveSport.of), "" elsewhere. */
        @JvmField var sport = ""
        /** The episode's own title, "" without one. */
        val episode: String get() = p?.sub.orEmpty()
        /** On the Sport page: the same broadcast on the other channels showing it. */
        @JvmField val others: MutableList<Airing> = ArrayList()
        @JvmField internal var ch: Xtream.Channel? = null
        @JvmField internal var p: Xtream.Program? = null

        fun onNow(now: Long): Boolean {
            return start <= now && end > now
        }

        /** Same airing (for keeping the focus on it as the page is read again). */
        fun key(): String {
            return channel.toString() + ":" + start + ":" + title
        }
    }

    /** The Following page: the spotlight (the soonest match, on now first), then the rows under it. */
    class Following {
        @JvmField val terms: MutableList<String> = ArrayList()
        @JvmField var spot: Airing? = null
        @JvmField val also: MutableList<Airing> = ArrayList()
        @JvmField val next: MutableList<Airing> = ArrayList()
        @JvmField val shows: MutableList<Airing> = ArrayList()
    }

    /** A followed team's (or show's) page: its next 7 days' matches (each with its day's name), then the rest. */
    class Team {
        @JvmField val matches: MutableList<Airing> = ArrayList()
        @JvmField val shows: MutableList<Airing> = ArrayList()
    }

    /**
     * The Live TV page: the channel last watched, the favorites on now, the channels watched lately (newest first, after
     * the last one), sports, soon.
     */
    class Page {
        @JvmField var last: Airing? = null
        @JvmField val onNow: MutableList<Airing> = ArrayList()
        @JvmField val recent: MutableList<Airing> = ArrayList()
        @JvmField val sports: MutableList<Airing> = ArrayList()
        @JvmField val soon: MutableList<Airing> = ArrayList()
    }

    // MARK: - Glassio's side

    /** Every process: Live TV's settings readable, its crashes kept; the home screen's process watches the TV waking. */
    @JvmStatic
    fun init(app: Application) {
        CrashLog.install(app)
        Prefs.init(app)
        if (app.packageName == Application.getProcessName()) {
            LiveStart.watchWake(app)
            Thread({ LiveVoice.apply(app) }, "live-voice-apply").start()     // the voice entry as the setting is
        }
    }

    /** The home screen is showing: Live TV's "open when the TV starts". */
    @JvmStatic
    fun homeShown(c: Context) {
        LiveStart.homeShown(c)
    }

    /** Signed in to a provider, with its channels read. */
    @JvmStatic
    fun ready(c: Context): Boolean {
        return Xtream.ready(c)
    }

    /** Live TV on a channel (-1: the one last watched), or on its guide. */
    @JvmStatic
    fun open(c: Context, channel: Int, guide: Boolean): Intent {
        return HomeApps.liveIntent(c, channel, guide)
    }

    /** Live TV's own search (its results have Follow). */
    @JvmStatic
    fun search(c: Context): Intent {
        return HomeApps.liveIntent(c, -1, false).putExtra(Live.EXTRA_SEARCH, "")
    }

    /** Live TV's search with `words` in it (the phone remote's Search). */
    @JvmStatic
    fun search(c: Context, words: String?): Intent {
        return HomeApps.liveIntent(c, -1, false).putExtra(Live.EXTRA_SEARCH, words)
    }

    @JvmStatic
    fun followed(c: Context): MutableList<String> {
        return LiveFollow.all(c)
    }

    @JvmStatic
    fun follows(c: Context, term: String?): Boolean {
        return LiveFollow.follows(c, term)
    }

    /** Follows a team or a show (its airings already in the full guide come in the background). */
    @JvmStatic
    fun follow(c: Context, term: String?) {
        if (term == null || term.jtrim().isEmpty()) return
        LiveFollow.add(c, term.jtrim())
    }

    /** Its other names in the guide, as typed ("Man U, MUFC"). */
    @JvmStatic
    fun alsoCalled(c: Context, term: String?): String {
        return LiveFollow.alsoCalled(c, term)
    }

    /** Sets them, and looks through the guide again. Background thread. */
    @JvmStatic
    fun setAlsoCalled(c: Context, term: String?, typed: String?) {
        LiveFollow.setAlsoCalled(c, term, typed)
    }

    /** Stops following it: its reminders still to come go too. */
    @JvmStatic
    fun unfollow(c: Context, term: String?) {
        LiveFollow.remove(c, term)
    }

    /**
     * Remind (or Record, `remind` false) set for an airing, or cancelled when it was. Returns what to tell the
     * person ("Reminder at 8:00 PM").
     */
    @JvmStatic
    fun toggle(c: Context, a: Airing, remind: Boolean): String {
        val set = if (remind) a.remind else a.record
        val kind = if (remind) LiveSchedule.REMIND else LiveSchedule.RECORD
        if (set) {
            LiveSchedule.cancel(c, kind + ":" + a.ch!!.id + ":" + a.p!!.start)
        } else {
            val s = LiveSchedule.Item()
            s.kind = kind
            s.ch = a.ch
            s.start = a.p!!.start
            s.end = a.p!!.end
            s.title = a.p!!.title
            s.about = LiveNames.about(c, a.p!!.title, a.p!!.about)!!
            LiveSchedule.add(c, s)
        }
        if (remind) a.remind = !set
        else a.record = !set
        return if (remind) (if (set) "Reminder cancelled" else "Reminder at " + Ui.time(a.p!!.start))
            else (if (set) "Recording cancelled" else "Records at " + Ui.time(a.p!!.start))
    }

    /** "Today", "Tomorrow", "Sat 18". */
    @JvmStatic
    fun day(t: Long, now: Long): String {
        val days = -LiveCatchup.daysAgo(t, now)
        if (days == 0) return "Today"
        if (days == 1) return "Tomorrow"
        return SimpleDateFormat("EEE d", Locale.US).format(Date(t))
    }

    /** "8:00 PM" (Live TV's own way). */
    @JvmStatic
    fun time(t: Long): String {
        return Ui.time(t)
    }

    /** "in 45 min", "in 2 h 10 min". */
    @JvmStatic
    fun until(ms: Long): String {
        val m = Math.max(1, (ms + 59_999) / 60_000)
        if (m < 60) return Ui.tr("em ", "in ") + m + Ui.min()
        val h = m / 60
        val rest = m % 60
        return Ui.tr("em ", "in ") + h + " h" + (if (rest > 0) " $rest min" else "")
    }

    // MARK: - Match day (the screensaver)

    /** A followed team's next match, as the screensaver shows it (two lines under its clock). */
    class MatchDay {
        /** "FOLLOWING" or the competition ("PREMIER LEAGUE"); the score once it's on (MUN 1–0 BOU · 63'), else the match. */
        @JvmField var label = ""
        @JvmField var headline = ""
        /** LIVE (or the kick-off time) and the channel, without its country (that's [country], drawn as a tag). */
        @JvmField var where = ""
        /** The channel's country tag ("" with the tags off or none known). */
        @JvmField var country = ""
        @JvmField var live = false
        @JvmField var channel = 0
        /** When it starts (wall clock), and the same key while it's the same match (the home screen's kick-off alert). */
        @JvmField var start: Long = 0
        @JvmField var key = ""
        /** What the alert card calls it. */
        @JvmField var tag = "KICK-OFF"
    }

    /** What the home screen's alert card is told: a goal or a close game, ready to show. */
    fun interface Alerts {
        fun told(alert: MatchDay)
    }

    /**
     * Goals and close games of followed teams while the home screen is in front (Goal alerts, Close games, On the home
     * screen); `alerts` runs on another thread, and only for a match with a channel to go to. Hand the result to stopScores.
     */
    @JvmStatic
    fun watchAlerts(c: Context, alerts: Alerts): Any {
        val app = c.applicationContext
        val l: LiveScores.Listener = object : LiveScores.Listener {
            override fun changed() {
            }

            override fun goal(s: LiveScores.Score, forHome: Boolean) {
                tell(s, if (forHome) s.home else s.away, if (s.goals()) "GOAL" else "SCORE")
            }

            override fun close(s: LiveScores.Score) {
                tell(s, "FOLLOWING", "CLOSE GAME")
            }

            private fun tell(s: LiveScores.Score, label: String, tag: String) {
                Thread({
                    val ch = LiveAlerts.channelFor(app, s) ?: return@Thread
                    val out = MatchDay()
                    out.label = label
                    out.tag = tag
                    out.headline = s.line()
                    out.where = Ui.tr("AO VIVO", "LIVE") + "  ·  " + (if (ch.num > 0) ch.num.toString() + "  " else "") + shownName(app, ch)
                    out.country = countryOf(app, ch)
                    out.live = true
                    out.channel = ch.id
                    out.key = s.event + ":" + s.homeScore + ":" + s.awayScore
                    alerts.told(out)
                }, "live-alert").start()
            }
        }
        if (LiveOptions.scores(app) && LiveOptions.alertsOnHome(app)) LiveScores.get(app).watch(l)
        return l
    }

    /** A made-up goal on channel number `num`, for looking at the home screen's card (the test intent). Blocking. */
    @JvmStatic
    fun testAlert(c: Context, num: Int): MatchDay? {
        val l = Xtream.saved(c) ?: return null
        for (ch in l.all()) {
            if (ch.num != num) continue
            val out = MatchDay()
            out.label = "HAR"
            out.tag = "GOAL"
            out.headline = "HAR 1–0 NOR  ·  63'"
            out.where = Ui.tr("AO VIVO", "LIVE") + "  ·  " + ch.num + "  " + shownName(c, ch)
            out.country = countryOf(c, ch)
            out.live = true
            out.channel = ch.id
            out.key = "test"
            return out
        }
        return null
    }

    /**
     * The soonest followed match starting within 18 hours, from the follow reminders (nothing asked online); null
     * when there's none. From half an hour before, its live score is asked for (Live scores on).
     */
    @JvmStatic
    fun matchDay(c: Context): MatchDay? {
        val m = LiveMatchDay.next(c) ?: return null
        val now = System.currentTimeMillis()
        if (LiveMatchDay.soon(m, now) && LiveOptions.scores(c)) LiveScores.get(c).want(m.term)
        val out = MatchDay()
        val comp = competition(m.title!!)
        out.label = (if (comp.isEmpty()) "Following" else comp).uppercase(Locale.US)
        out.headline = LiveMatchDay.headline(m, LiveMatchDay.score(c, m))!!
        val ch = m.ch!!
        out.where = (if (now >= m.start) Ui.tr("AO VIVO", "LIVE") else Ui.time(m.start)) + "  ·  " + (if (ch.num > 0) ch.num.toString() + "  " else "") + shownName(c, ch)
        out.country = countryOf(c, ch)
        out.live = now >= m.start
        out.channel = ch.id
        out.start = m.start
        out.key = ch.id.toString() + ":" + m.start
        return out
    }

    /**
     * Live scores read while a page or the screensaver shows them (ESPN's boards, only for a followed team on air);
     * `changed` runs on the main thread when one moves. Hand the result back to stopScores.
     */
    @JvmStatic
    fun watchScores(c: Context, changed: Runnable): Any {
        val l: LiveScores.Listener = object : LiveScores.Listener {
            override fun changed() {
                changed.run()
            }

            override fun goal(s: LiveScores.Score, forHome: Boolean) {
                changed.run()
            }
        }
        if (LiveOptions.scores(c)) LiveScores.get(c).watch(l)
        return l
    }

    @JvmStatic
    fun stopScores(c: Context, watching: Any?) {
        if (watching is LiveScores.Listener) LiveScores.get(c).unwatch(watching)
    }

    // MARK: - Following

    @JvmStatic
    fun following(c: Context): Following {
        val out = Following()
        val now = System.currentTimeMillis()
        val terms = LiveFollow.all(c)
        out.terms.addAll(terms)
        if (terms.isEmpty()) return out
        val marks = marks(c)
        val earlier = earlier(c, terms, now)
        var list = airings(c, terms, now, 36 * 3600_000L, 40)
        if (!list.isEmpty() && LiveOptions.scores(c)) LiveScores.get(c).want(list[0][2] as String)
        val first = firstAirings(list, earlier)
        for (i in 1 until list.size) {
            if (!firstAiring(list[i], first)) continue
            if (firstAiring(list[0], first)) break
            list = ArrayList(list)       // a match ahead of the shows in the spotlight
            list.add(0, list.removeAt(i))
            break
        }
        if (list.isEmpty()) return out
        out.spot = airing(c, list[0], marks)
        // After the spotlight: the same match on other channels, the other matches, then replays and the shows about
        // them (a match's later airings are replays: Match Day Review, the 9:00 one on the club's channel).
        val sp = list[0][1] as Xtream.Program
        val spotKey = teamsKey(sp.title)
        val also: MutableList<Array<Any?>> = ArrayList()
        var next: MutableList<Array<Any?>> = ArrayList()
        val shows: MutableList<Array<Any?>> = ArrayList()
        for (i in 1 until list.size) {
            val p = list[i][1] as Xtream.Program
            val k = teamsKey(p.title)
            if (k != null && k == spotKey && Math.abs(p.start - sp.start) <= SAME_AIRING) also.add(list[i])
            else if (firstAiring(list[i], first)) next.add(list[i])
            else shows.add(list[i])
        }
        var left = 12
        run {
            var i = 0
            while (i < also.size && left > 0) { out.also.add(airing(c, also[i], marks)); i++; left-- }
        }
        next = merged(next)
        run {
            var i = 0
            while (i < next.size && left > 0) { out.next.add(airing(c, next[i], marks)); i++; left-- }
        }
        run {
            var i = 0
            while (i < shows.size && left > 0) { out.shows.add(airing(c, shows[i], marks)); i++; left-- }
        }
        return out
    }

    /** The Today page's Live TV part: your matches and shows today, recordings finished since yesterday, what's set for today. */
    class Today {
        @JvmField val matches: MutableList<Airing> = ArrayList()
        @JvmField val shows: MutableList<Airing> = ArrayList()
        @JvmField val recordings: MutableList<Airing> = ArrayList()
        @JvmField val set: MutableList<Airing> = ArrayList()
    }

    /** What's in Today (LiveToday): blocking, it reads the guide. Empty when Live TV isn't signed in (or a Kids profile's). */
    @JvmStatic
    fun today(c: Context): Today {
        val out = Today()
        if (!Xtream.ready(c)) return out
        val now = System.currentTimeMillis()
        val day = LiveToday.day(now, TimeZone.getDefault())
        val f = following(c)
        val firsts: MutableList<Airing> = ArrayList()
        if (f.spot != null) firsts.add(f.spot!!)
        firsts.addAll(f.next)
        for (a in firsts) {
            if (!LiveToday.within(a.start, a.end, day)) continue
            (if (teamsKey(a.title) != null) out.matches else out.shows).add(a)
        }
        for (a in f.shows) if (teamsKey(a.title) == null && LiveToday.within(a.start, a.end, day)) out.shows.add(a)
        val byStart = Comparator<Airing> { x, y -> java.lang.Long.compare(x.start, y.start) }
        Collections.sort(out.matches, byStart)
        Collections.sort(out.shows, byStart)
        val kids = LiveProfiles.kids(c)
        val recs: MutableList<LiveRecordings.Rec> = ArrayList()
        for (r in LiveRecordings.all(c)) {
            if (LiveRecordings.DONE == r.state && r.ch != null && LiveToday.recent(r.end, now)) recs.add(r)
        }
        Collections.sort(recs) { x, y -> java.lang.Long.compare(y.end, x.end) }
        var i = 0
        while (i < recs.size && i < 6 && !kids) {
            val r = recs[i]
            val ch = r.ch!!
            val p = Xtream.Program()
            p.title = if (r.title.isEmpty()) (ch.name ?: "") else r.title
            p.start = r.start
            p.end = r.end
            val a = airing(c, ch, p)
            a.recording = r.id!!
            out.recordings.add(a)
            i++
        }
        // What's set, but not what shows above already (a followed match's reminder is on its own row there).
        val listed: MutableSet<String> = HashSet()
        for (a in out.matches) listed.add(a.channel.toString() + ":" + a.start)
        for (a in out.shows) listed.add(a.channel.toString() + ":" + a.start)
        for (it in LiveSchedule.all(c)) {
            val ch = it.ch
            if (ch == null || !LiveToday.within(it.start, it.end, day)) continue
            if (listed.contains(ch.id.toString() + ":" + it.start)) continue
            val p = Xtream.Program()
            p.title = if (it.title.isEmpty()) (ch.name ?: "") else it.title
            p.start = it.start
            p.end = it.end
            val a = airing(c, ch, p)
            a.remind = LiveSchedule.reminder(it)
            a.record = !a.remind
            out.set.add(a)
        }
        Collections.sort(out.set, byStart)
        return out
    }

    @JvmStatic
    fun team(c: Context, name: String): Team {
        val out = Team()
        val now = System.currentTimeMillis()
        val marks = marks(c)
        val earlier = earlier(c, listOf(name), now)
        val list = airings(c, listOf(name), now, 7 * 24 * 3600_000L, 200)
        Collections.sort(list) { a, b -> java.lang.Long.compare((a[1] as Xtream.Program).start, (b[1] as Xtream.Program).start) }
        val first = firstAirings(list, earlier)
        var matches: MutableList<Array<Any?>> = ArrayList()
        val shows: MutableList<Array<Any?>> = ArrayList()
        // A show: its airings by day (first airings and repeats are a match's).
        val isShow = kind(c, name) == LivePopular.Kind.SHOW
        for (a in list) (if (isShow || firstAiring(a, first)) matches else shows).add(a)
        matches = merged(matches)
        var day: String? = null
        var i = 0
        while (i < matches.size && i < 24) {
            val a = airing(c, matches[i], marks)
            val d = day(a.start, now)
            a.day = if (d == day) "" else d
            day = d
            out.matches.add(a)
            i++
        }
        i = 0
        while (i < shows.size && i < 10) {
            out.shows.add(airing(c, shows[i], marks))
            i++
        }
        return out
    }

    /** What one of those followed has on in the next 7 days, from the guide. */
    class Followed(@JvmField val term: String, @JvmField val kind: LivePopular.Kind) {
        /** Its games (a show's episodes), each once with its other channels, by start. */
        @JvmField val games: MutableList<Airing> = ArrayList()
        /** Replays and shows about them (a show's repeats). */
        @JvmField val more: MutableList<Airing> = ArrayList()
        /** A team's next matches as its league has them, further ahead than the guide. */
        @JvmField var fixtures: List<LiveTeamInfo.Game> = emptyList()
    }

    /** The Following page: each one followed. Background thread. */
    @JvmStatic
    fun followedAll(c: Context): List<Followed> {
        val terms = LiveFollow.all(c)
        // The guide gone through once for all of them (each on its own took seconds).
        val now = System.currentTimeMillis()
        val found = if (terms.isEmpty() || !LiveOptions.fullGuide(c)) null
            else XmltvStore.findAny(c, terms.flatMap { LiveNames.of(c, Xtream.fold(it)).search() }, now - 12 * 3600_000L, now + 7 * 24 * 3600_000L, 9000)
        return terms.map { followedOne(c, it, found, now) }
    }

    private fun followedOne(c: Context, term: String, found: List<XmltvStore.Found>?, now: Long): Followed {
        val kind = kind(c, term)
        val out = Followed(term, kind)
        val marks = marks(c)
        val list = airings(c, listOf(term), now - 2 * 3600_000L, 7 * 24 * 3600_000L, 4000, true, found)       // (one running over its listing too)
        Collections.sort(list) { a, b -> java.lang.Long.compare((a[1] as Xtream.Program).start, (b[1] as Xtream.Program).start) }
        val first = firstAirings(list, earlier(c, listOf(term), now, found))
        val seen: MutableMap<String, MutableList<Airing>> = HashMap()
        val episodes: MutableSet<String> = HashSet()
        val again: MutableSet<String> = HashSet()
        for (o in list) {
            val p = o[1] as Xtream.Program
            val ch = o[0] as Xtream.Channel
            val key = teamsKey(p.title)
            val name = key ?: Xtream.fold(p.title)
            val same = seen.getOrPut(name) { ArrayList() }
            val at = sameBroadcast(same, p.start, p.end, key != null && kind != LivePopular.Kind.SHOW)
            val into = when {
                // An episode shown before, or named and shown again later: a repeat.
                kind == LivePopular.Kind.SHOW -> !p.repeat && (at >= 0 || p.sub.isEmpty() || episodes.add(name + "|" + Xtream.fold(p.sub)))
                firstAiring(o, first) -> true
                // A league's races and rounds have no two sides.
                else -> kind == LivePopular.Kind.LEAGUE && key == null && p.live && !aboutMatch(p.title)
            }
            if (p.end <= now && (!into || kind == LivePopular.Kind.SHOW)) continue
            if (!into) {
                if (out.more.size < 20 && again.add(name + "|" + p.start)) out.more.add(airing(c, o, marks))
                continue
            }
            if (at >= 0) {
                val a = same[at]
                if (a.start < p.end && a.end > p.start && a.others.size < MORE_CHANNELS && a.channel != ch.id && a.others.none { it.channel == ch.id } &&
                    (listOf(a) + a.others).count { station(it.ch?.name) == station(ch.name) } < SAME_STATION)
                    a.others.add(airing(c, o, marks))
                continue
            }
            if (out.games.size >= 60) continue
            val a = airing(c, o, marks)
            a.sport = LiveSport.of(p.title).let { if (it == LiveSport.OTHER) LiveSport.of(term).replace(LiveSport.OTHER, "") else it }
            out.games.add(a)
            same.add(a)
        }
        // The channel its reminder or recording is on goes first: that's where it will be watched.
        for (i in out.games.indices) {
            val a = out.games[i]
            if (a.remind || a.record) continue
            val b = a.others.firstOrNull { it.remind || it.record } ?: continue
            b.sport = a.sport
            b.others.add(a)
            for (x in a.others) if (x !== b) b.others.add(x)
            out.games[i] = b
        }
        return out
    }

    /** A followed team's next matches as its league has them (an hour kept); empty for anything else. Background thread. */
    @JvmStatic
    fun fixtures(c: Context, f: Followed): List<LiveTeamInfo.Game> = if (f.kind == LivePopular.Kind.TEAM) LiveTeamInfo.fixtures(c, Xtream.fold(f.term)) else emptyList()

    /** Airings of the same match within this of each other: the same airing on other channels. */
    private const val SAME_AIRING = 30 * 60_000L

    private fun airing(c: Context, o: Array<Any?>, marks: Set<String>): Airing {
        val a = airing(c, o[0] as Xtream.Channel, o[1] as Xtream.Program?)
        a.term = if (o.size > 2) o[2] as String else ""
        // The line under it: the competition, and the match's other channels.
        val comp = competition(a.title)
        val also = if (o.size > 3) o[3] as String else ""
        a.sub = if (also.isEmpty()) comp else if (comp.isEmpty()) also else "$comp  ·  $also"
        a.remind = marks.contains(LiveSchedule.REMIND + ":" + a.channel + ":" + a.start)
        a.record = marks.contains(LiveSchedule.RECORD + ":" + a.channel + ":" + a.start)
        val now = System.currentTimeMillis()
        if (a.onNow(now) && !a.term.isEmpty() && LiveOptions.scores(c)) {
            val s = LiveScores.get(c).forTerm(a.term)
            if (s != null && "pre" != s.state) a.score = s.homeScore.toString() + " – " + s.awayScore + (if (s.clock.isEmpty()) "" else "   " + s.clock)
        }
        return a
    }

    private fun airing(c: Context, kept: Xtream.Channel, p: Xtream.Program?): Airing {
        val a = Airing()
        a.ch = kept
        a.p = p
        a.channel = kept.id
        val ch = current(c, kept)
        a.number = ch.num
        a.channelName = ch.name ?: ""
        if (LiveOptions.countryTags(c)) {       // the country on its tag, the name without it
            a.country = LiveCountry.of(ch, LiveCountry.savedCategories(c))
            val plain = LiveCountry.splitCached(a.channelName, false).name
            if (!plain.isEmpty()) a.channelName = plain
        }
        a.logo = logoOf(c, ch)
        if (LiveOptions.resolutionBadges(c)) a.badge = badgeOf(c, ch)
        if (p != null) {
            a.title = if (LiveNames.spoiled(c, p.title)) LiveNames.withoutResult(p.title) else p.title
            a.teams = LiveMatchDay.teams(p.title)
            a.start = p.start
            a.end = p.end
            a.live = p.live
            // The guide's picture, else TMDB's for the show (found once, then known).
            a.art = LiveArt.of(c, p, null)
        }
        return a
    }

    /**
     * One row per match: its other channels at about the same time go into the first one's 4th place ("Also on MUTV,
     * TV4"), in order. Airings that aren't matches stay as they are.
     */
    private fun merged(list: List<Array<Any?>>): MutableList<Array<Any?>> {
        val out: MutableList<Array<Any?>> = ArrayList()
        val keys: MutableList<String?> = ArrayList()
        for (a in list) {
            val p = a[1] as Xtream.Program
            val k = teamsKey(p.title)
            var same = -1
            var i = 0
            while (k != null && i < out.size) {
                if (k == keys[i] && Math.abs((out[i][1] as Xtream.Program).start - p.start) <= SAME_AIRING) same = i
                i++
            }
            if (same < 0) {
                out.add(arrayOf(a[0], a[1], a[2], ""))
                keys.add(k)
                continue
            }
            val row = out[same]
            val name = (a[0] as Xtream.Channel).name
            row[3] = if ((row[3] as String).isEmpty()) "Also on $name" else row[3].toString() + ", " + name
        }
        return out
    }

    /** Whether `airing` is a match's first airing (or the same one on another channel): not a replay, not a show. */
    private fun firstAiring(airing: Array<Any?>, first: Map<String, Long>): Boolean {
        val p = airing[1] as Xtream.Program
        val k = teamsKey(p.title)
        return k != null && first.containsKey(k) && Math.abs(p.start - first[k]!!) <= SAME_AIRING
    }

    /**
     * Each match's first airing (its teams' key → start), counting those earlier today; later ones are replays. The
     * first live broadcast of it when there's one (a classic or a preview of the same two teams before it isn't the game).
     */
    private fun firstAirings(list: List<Array<Any?>>, earlier: Map<String, List<Pair<Long, Int>>>): Map<String, Long> {
        val live: MutableMap<String, MutableList<Pair<Long, Int>>> = HashMap()
        for ((k, l) in earlier) live[k] = ArrayList(l)
        val any: MutableMap<String, Long> = HashMap()
        for (a in list) {
            val p = a[1] as Xtream.Program
            val k = teamsKey(p.title) ?: continue
            if (p.live) live.getOrPut(k) { ArrayList() }.add(p.start to (a[0] as Xtream.Channel).epg.orEmpty().lowercase(Locale.ROOT).hashCode())
            else any[k] = minOf(any[k] ?: p.start, p.start)
        }
        return any + live.mapValues { firstStart(it.value) }
    }

    /**
     * When a match is really on, of its live listings (start, channel): the first time, unless many more channels have it
     * at a later one (a channel whose guide is a day out has it a day early, and made the real one a replay). Pure.
     */
    @JvmStatic
    internal fun firstStart(shown: List<Pair<Long, Int>>): Long {
        val times: MutableList<MutableList<Pair<Long, Int>>> = ArrayList()
        for (s in shown.sortedBy { it.first }) {
            if (times.isEmpty() || s.first > times.last().first().first + SAME_AIRING) times.add(ArrayList())
            times.last().add(s)
        }
        fun channels(t: List<Pair<Long, Int>>) = t.distinctBy { it.second }.size
        val first = times.first()
        val real = times.firstOrNull { channels(it) >= 4 && channels(it) >= 4 * channels(first) } ?: first
        return real.first().first
    }

    private fun marks(c: Context): MutableSet<String> {
        val out: MutableSet<String> = HashSet()
        for (it in LiveSchedule.all(c)) if (it.ch != null) out.add(it.key())
        return out
    }

    /**
     * The airings of `terms` from now to `ahead`: from the full guide (on now too), else the follow reminders. As the
     * reminders count them: live events only, unless Match alerts is All airings. One channel per airing; on now
     * first, a match (X v Y) before the shows about it; at most `max`. `every`: every channel of an airing, not one.
     */
    @JvmStatic
    internal fun airings(c: Context, terms: List<String>, now: Long, ahead: Long, max: Int, every: Boolean = false,
        /** The guide already gone through for them, from 12 hours back (else it is here). */ found: List<XmltvStore.Found>? = null): MutableList<Array<Any?>> {
        val out: MutableList<Array<Any?>> = ArrayList()
        val seen: MutableSet<String> = HashSet()
        val folded: MutableSet<String> = HashSet()
        val all = LiveOptions.followAll(c)
        val byEpg = if (LiveOptions.fullGuide(c)) byEpg(c) else HashMap()
        for (term in terms) {
            val k = Xtream.fold(term)
            folded.add(k)
            if (byEpg.isEmpty()) continue
            val names = LiveNames.of(c, k)
            // A show followed: its every episode (live or not). Its reminders still follow Match alerts (live only, unless all).
            val anyAiring = all || kind(c, term) == LivePopular.Kind.SHOW
            for (f in found?.filter { it.end > now && names.`in`(it.key) } ?: LiveNames.find(c, names, now, now + ahead, max * 2)) {
                val ch = (if (f.epg == null) null else byEpg[f.epg!!.lowercase(Locale.ROOT)]) ?: continue
                val p = Xtream.Program()
                p.title = f.title!!
                p.start = f.start
                p.end = f.end
                p.icon = f.icon ?: ""
                p.sub = f.sub
                Xtream.mark(p)
                LiveTags.apply(c, p, f.tags, f.epg)
                if (!p.live && !anyAiring) continue
                if (!names.`in`(Xtream.fold(p.title))) continue
                if (!seen.add(Xtream.fold(p.title) + "|" + p.start) && !every) continue
                out.add(arrayOf(ch, p, k))
            }
        }
        val hide = LiveHide.away(c)
        for (it in LiveSchedule.all(c)) {     // without the full guide (or a channel it lacks)
            if (it.ch != null && !it.mine && hide.contains(it.ch!!.id)) continue
            if (it.series == null || !it.series!!.startsWith(LiveFollow.SERIES) || it.ch == null || it.end <= now) continue
            if (it.start > now + ahead || !folded.contains(it.series!!.substring(LiveFollow.SERIES.length))) continue
            if (it.kind!! == LiveSchedule.SWITCH || !seen.add(Xtream.fold(it.title) + "|" + it.start)) continue
            val p = Xtream.Program()
            p.title = it.title
            p.start = it.start
            p.end = it.end
            p.about = it.about
            out.add(arrayOf(it.ch, p, it.series!!.substring(LiveFollow.SERIES.length)))
        }
        Collections.sort(out) { a, b ->
            val x = a[1] as Xtream.Program
            val y = b[1] as Xtream.Program
            val xn = x.start <= now
            val yn = y.start <= now
            if (xn != yn) (if (xn) -1 else 1)
            else if (xn && match(x.title) != match(y.title)) (if (match(x.title)) -1 else 1)
            else java.lang.Long.compare(x.start, y.start)
        }
        while (out.size > max) out.removeAt(out.size - 1)
        return out
    }

    /** The matches of `terms` that started in the last 12 hours: each one's live listings, start and channel (from the full guide). */
    private fun earlier(c: Context, terms: List<String>, now: Long, found: List<XmltvStore.Found>? = null): Map<String, List<Pair<Long, Int>>> {
        val out: MutableMap<String, MutableList<Pair<Long, Int>>> = HashMap()
        if (!LiveOptions.fullGuide(c)) return out
        for (term in terms) {
            val k = Xtream.fold(term)
            val names = LiveNames.of(c, k)
            for (f in found?.filter { it.start < now && names.`in`(it.key) } ?: LiveNames.find(c, names, now - 12 * 3600_000L, now, 80)) {
                if (f.start >= now) continue
                val key = teamsKey(f.title) ?: continue
                // Only a live broadcast was the game: a classic of the same two teams earlier made the coming game a "replay".
                val p = Xtream.Program()
                p.title = f.title!!
                p.start = f.start
                p.end = f.end
                Xtream.mark(p)
                LiveTags.apply(c, p, f.tags, f.epg)
                if (!p.live) continue
                out.getOrPut(key) { ArrayList() }.add(f.start to f.epg.orEmpty().lowercase(Locale.ROOT).hashCode())
            }
        }
        return out
    }

    /** "Manchester United v Bournemouth": a match, not a show about one. */
    private fun match(title: String?): Boolean {
        return teamsKey(title) != null
    }

    // What a show about a match has in its name (Match Day Review: Arsenal v Spurs), folded.
    private val SHOWS = arrayOf("review", "highlights", "preview", "reaction", "build up", "classic", "replay",
        "rewind", "magazine", "match day", "matchday", "analysis", "news", "show", "podcast", "goals", "best of",
        "story", "talk", "countdown", "press conference", "extra time", "warm up", "the big match", "flashback",
        "antevisao", "estudio", "pre jogo", "pos jogo", "previa", "previo", "resumo", "resumen", "vorbericht", "pre partita",
        "prepartita", "post partita", "avant match", "pregame", "pre game", "postgame", "post game", "gameday", "game day",
        "soccer saturday", "episode", "classics", "greatest", "archive", "memorable")
    // Between the two sides of a match, in the title as it's written (fold drops the "@" and "-").
    private val VERSUS = arrayOf(" v ", " vs ", " vs. ", " x ", " - ", " – ", " @ ", " at ", " c. ", " contre ")
    // Left out of a side's name, so "AFC Bournemouth" and "Bournemouth" are the same team.
    // "(F)" and "(W)": the women's side, as the guide marks it on some channels and not others.
    // "(Z)", "MD4": marks some channels add after a team's name.
    private val CLUB_WORDS: Set<String> = HashSet(listOf("fc", "afc", "cf", "sc", "the", "f", "w", "z"))

    /** The two sides of a match, sorted and folded, each by its team's main name ("bournemouth|manchester united"); null for anything else. */
    /** A game ("A v B"), not a show about one: the Sport page's big card prefers one. */
    @JvmStatic
    fun isGame(title: String?): Boolean {
        return teamsKey(title) != null
    }

    @JvmStatic
    fun teamsKey(title: String?): String? {
        return if (aboutMatch(title)) null else sides(title)
    }

    /** Whether it's a show about matches, by its name. */
    @JvmStatic
    fun aboutMatch(title: String?): Boolean {
        val f = " " + Xtream.fold(title) + " "
        for (w in SHOWS) if (f.contains(" $w ")) return true
        return false
    }

    /** teamsKey, of a show about the match too. */
    @JvmStatic
    fun sides(title: String?): String? {
        val t = LiveMatchDay.teams(title!!)
        val low = t.lowercase(Locale.ROOT)
        for (v in VERSUS) {
            val at = low.indexOf(v)
            if (at <= 0 || at + v.length >= t.length) continue
            val a = side(t.substring(0, at))
            val b = side(t.substring(at + v.length))
            if (a.isEmpty() || b.isEmpty()) return null
            return if (a.compareTo(b) < 0) "$a|$b" else "$b|$a"
        }
        return null
    }

    private fun side(s: String): String {
        val b = StringBuilder()
        for (w in Xtream.fold(s).jsplit(" ")) {
            if (w.isEmpty() || CLUB_WORDS.contains(w) || w.matches(Regex("md\\d+"))) continue
            if (b.length > 0) b.append(' ')
            b.append(w)
        }
        return LiveNames.side(b.toString())
    }

    private fun competition(title: String): String {
        val at = title.lastIndexOf(':')
        return if (at > 0) title.substring(0, at).jtrim() else ""
    }

    // MARK: - The home screen's Continue Watching

    /** A card Live TV adds to the front of the home screen's Continue Watching row. */
    class HomeCard {
        @JvmField var kind = 0
        @JvmField var channel = 0
        /** RESUME: when the show started. */
        @JvmField var start: Long = 0
        /** When it was watched or recorded, for the row's order; 0: on now, in front. */
        @JvmField var at: Long = 0
        /** Stays the same while it's the same card (hidden with hold OK by it). */
        @JvmField var key = ""
        @JvmField var title = ""
        @JvmField var sub = ""
        @JvmField var art = ""
        @JvmField var logo = ""
        @JvmField var recording = ""
        /** The channel's country tag ("" with the tags off or none known). */
        @JvmField var country = ""
        /** The channel's resolution badge (4K, 2K, FHD, HD, SD), "" when unknown or Resolution badges is off. */
        @JvmField var badge = ""
        /** How far into the show (0 to 1), -1: none. */
        @JvmField var progress = -1f
        /** MATCH, CHANNEL: what's on, for the way in to Live TV. */
        @JvmField var airing: Airing? = null

        companion object {
            /** MATCH (a followed match on now), CHANNEL (the channel last watched), RECORDING (a finished one), RESUME (a past show left partway). */
            const val MATCH = 0
            const val CHANNEL = 1
            const val RECORDING = 2
            const val RESUME = 3
        }
    }

    /** The finished recordings shown, at most, and how long one stays there after it ended. */
    private const val RECORDINGS_MAX = 3
    private const val RECORDING_DAYS = 14 * 24 * 3600_000L
    /** The past shows left partway shown, at most. */
    private const val RESUMES_MAX = 3

    /**
     * The cards: a followed match on now, the channel last watched (what's on it now), then past shows left partway and
     * the newest finished recordings. Empty when Live TV isn't signed in.
     */
    @JvmStatic
    fun homeCards(c: Context): MutableList<HomeCard> {
        val out: MutableList<HomeCard> = ArrayList()
        if (!Xtream.ready(c)) return out
        val now = System.currentTimeMillis()
        val m = LiveMatchDay.next(c)
        var matchChannel = -1
        if (m != null && m.ch != null && now >= m.start && now < m.end) {
            val mch = m.ch!!
            val k = HomeCard()
            k.kind = HomeCard.MATCH
            matchChannel = mch.id
            k.channel = matchChannel
            k.key = "live-match:" + mch.id + ":" + m.start
            k.title = LiveMatchDay.headline(m, LiveMatchDay.score(c, m))!!
            k.sub = "Following  ·  " + channelLine(c, mch)
            k.country = countryOf(c, mch)
            k.badge = cardBadge(c, mch)
            k.logo = logoOf(c, mch)
            k.art = LiveArt.of(c, onNow(c, mch, now), null)
            k.progress = progress(m.start, m.end, now)
            k.airing = airing(c, mch, onNow(c, mch, now))
            out.add(k)
        }
        val recent = LiveHide.shown(c, Xtream.recent(c))
        if (!recent.isEmpty() && recent[0].id != matchChannel) {
            val ch = current(c, recent[0])
            val p = onNow(c, ch, now)
            val k = HomeCard()
            k.kind = HomeCard.CHANNEL
            k.channel = ch.id
            k.key = "live-channel:" + ch.id
            k.title = if (p != null && !p.title.isEmpty()) p.title else shownName(c, ch)
            k.sub = channelLine(c, ch)
            k.country = countryOf(c, ch)
            k.badge = cardBadge(c, ch)
            k.logo = logoOf(c, ch)
            k.art = LiveArt.of(c, p, null)
            if (p != null) k.progress = progress(p.start, p.end, now)
            k.airing = airing(c, ch, p)
            out.add(k)
        }
        var resumes = 0
        val away: Set<Int> = LiveHide.everywhere(c)
        for (e in LiveResume.entries(c)) {
            if (resumes >= RESUMES_MAX) break
            val ch = channelOf(c, e.channel)
            if (ch == null || !carriesOn(c, e, ch, away, now)) continue
            val k = HomeCard()
            k.kind = HomeCard.RESUME
            k.channel = ch.id
            k.start = e.program.start
            k.at = e.at
            k.key = "live-resume:" + ch.id + ":" + e.program.start
            k.title = if (e.program.title.isEmpty()) shownName(c, ch) else e.program.title
            k.sub = "Catch-up  ·  " + shownName(c, ch) + "  ·  " + day(e.program.start, now)
            k.country = countryOf(c, ch)
            k.badge = cardBadge(c, ch)
            k.logo = logoOf(c, ch)
            k.art = LiveArt.of(c, e.program, null)
            if (e.length > 0) k.progress = Math.min(1f, e.position.toFloat() / e.length)
            out.add(k)
            resumes++
        }
        val done: MutableList<LiveRecordings.Rec> = ArrayList()
        for (r in LiveRecordings.all(c)) {
            if (LiveRecordings.DONE != r.state || r.file.isNullOrEmpty() || r.ch == null) continue
            if (now - r.end > RECORDING_DAYS || !File(r.file).exists()) continue
            done.add(r)
        }
        Collections.sort(done) { a, b -> java.lang.Long.compare(b.end, a.end) }
        var i = 0
        while (i < done.size && i < RECORDINGS_MAX) {
            val r = done[i]
            val rch = r.ch!!
            val p = Xtream.Program()
            p.start = r.start
            p.end = r.end
            p.title = r.title
            p.about = r.about
            val k = HomeCard()
            k.kind = HomeCard.RECORDING
            k.channel = rch.id
            k.recording = r.id!!
            k.key = "live-rec:" + r.id
            k.at = r.end
            k.title = if (p.title.isEmpty()) shownName(c, rch) else p.title
            k.sub = "Recorded  ·  " + shownName(c, rch) + "  ·  " + day(r.start, now)
            k.country = countryOf(c, rch)
            k.badge = cardBadge(c, rch)
            k.logo = logoOf(c, rch)
            k.art = LiveArt.of(c, p, null)
            out.add(k)
            i++
        }
        return out
    }

    /** A past show left partway that a card may offer: still in the channel's catch-up, the channel neither hidden nor locked. */
    private fun carriesOn(c: Context, e: LiveResume.Entry, ch: Xtream.Channel, away: Set<Int>, now: Long): Boolean =
        !away.contains(ch.id) && !LiveOptions.isLockedAnyProcess(c, ch.category) && LiveResume.canCarryOn(e, ch.archive, now)

    @Volatile private var tidied: Set<String>? = null

    /** The TV's own Continue Watching list with the past shows that can be carried on, but those [hidden] here (their cards' keys). Blocking; nothing when nothing changed. */
    fun tidyWatchNext(c: Context, hidden: Set<String>) {
        if (!Xtream.ready(c)) return
        val entries = LiveResume.entries(c)
        val found = entries.mapNotNull { e -> channelOf(c, e.channel)?.let { LiveResume.Card(it, e) } }
        if (found.isEmpty() && entries.isNotEmpty()) return      // the channels aren't here yet
        val away: Set<Int> = LiveHide.everywhere(c)
        val now = System.currentTimeMillis()
        val cards = found.filter { carriesOn(c, it.e, it.ch, away, now) && "live-resume:" + it.ch.id + ":" + it.e.program.start !in hidden }
        val keys = cards.map { it.ch.id.toString() + ":" + it.e.program.start }.toSet()
        if (keys == tidied) return
        LiveResume.tidy(c, cards)
        tidied = keys
    }

    /** [openResume] for a card on another home screen: null (just Live TV) for a show no card may offer any more. Blocking. */
    fun resumeFromOutside(c: Context, channel: Int, start: Long): Intent? {
        val ch = channelOf(c, channel) ?: return null
        val away: Set<Int> = LiveHide.everywhere(c)
        val e = LiveResume.entries(c).firstOrNull { it.channel == channel && it.program.start == start } ?: return null
        return if (carriesOn(c, e, ch, away, System.currentTimeMillis())) LiveResume.resumeIntent(c, ch, start) else null
    }

    /** Live TV on a past show left partway, where it was left; just the channel when it's gone from the list. Blocking. */
    @JvmStatic
    fun openResume(c: Context, channel: Int, start: Long): Intent {
        val i = LiveResume.resumeIntent(c, channelOf(c, channel), start)
        return i ?: open(c, channel, false)
    }

    /** Whether what's on now on `channel` is being recorded (the home card's menu: Record or Stop recording). Blocking. */
    @JvmStatic
    fun recordingNow(c: Context, channel: Int): Boolean {
        val ch = channelOf(c, channel)
        val p = if (ch == null) null else onNow(c, ch, System.currentTimeMillis())
        return p != null && LiveRecordings.recording(c, ch!!.id, p.start)
    }

    /**
     * From the home card: records what's on now on `channel` until it ends (as Live TV's Record button), or stops the
     * recording when it already is. Returns what to tell the person. Blocking.
     */
    @JvmStatic
    fun recordNow(c: Context, channel: Int): String {
        val ch = channelOf(c, channel) ?: return "That channel isn't in your list any more"
        val p = onNow(c, ch, System.currentTimeMillis()) ?: return "No guide for this channel: there's no telling when the show ends"
        if (LiveRecordings.recording(c, ch.id, p.start)) {
            RecordService.stop(c, LiveRecordings.idOf(ch.id, p.start))
            return "Recording stopped"
        }
        val it = LiveSchedule.Item()
        it.kind = LiveSchedule.RECORD
        it.ch = ch
        it.start = p.start
        it.end = p.end
        it.title = p.title
        it.about = p.about
        val full = LiveStreams.refusal(c)
        if (full != null) return full
        RecordService.start(c, it, true)
        return "Recording " + (if (p.title.isEmpty()) ch.name else p.title) + " until " + Ui.time(p.end)
    }

    /** `channel` from the saved list (the one kept for the small window when it's there). */
    private fun channelOf(c: Context, channel: Int): Xtream.Channel? {
        var l: Xtream.Lineup?
        synchronized(this) {
            l = miniLineup
        }
        if (l == null) l = Xtream.saved(c)
        return if (l == null) null else l!!.find(channel)
    }

    /** Live TV playing a finished recording (from its card). */
    /** Whether it's past the Kids profiles' bedtime (Live TV › Settings › Family), for Glassio's Play too. */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun bedtimeNow(c: Context): Boolean {
        val bed = c.applicationContext.getSharedPreferences("live-family", Context.MODE_MULTI_PROCESS).getInt("bedtime", 0)
        return LiveFamily.inBedtime(System.currentTimeMillis(), TimeZone.getDefault(), bed)
    }

    /** What the remote's buttons do in Live TV (its [section] of settings); Back from it comes back. */
    @JvmStatic
    fun openSettings(c: Context, section: Int): Intent {
        return HomeApps.liveIntent(c, -1, false).putExtra(Live.EXTRA_SETTINGS, section)
    }

    /** Live TV's settings at one of them (LiveRow.id). */
    @JvmStatic
    fun openSetting(c: Context, row: LiveRow): Intent = openSettings(c, row.page).putExtra(Live.EXTRA_SETTINGS_ROW, row.id)

    @JvmStatic
    fun openRecording(c: Context, id: String?): Intent {
        return HomeApps.liveIntent(c, -1, false).putExtra(Live.EXTRA_RECORDING, id)
    }

    private fun channelLine(c: Context, ch: Xtream.Channel): String {
        return (if (ch.num > 0) ch.num.toString() + "  " else "") + shownName(c, ch)
    }

    /** `ch`'s logo as Live TV shows it (the guide's, the public database's, its own pick), else the provider's. */
    private fun logoOf(c: Context, ch: Xtream.Channel): String {
        val shown = LiveLogoChoice.shown(c, ch.id)
        if (shown != null) return shown
        return ch.logo ?: ""
    }

    /** `ch`'s name as the home screen shows it: without its country when the tags show it. */
    private fun shownName(c: Context, ch: Xtream.Channel): String {
        val n = ch.name ?: ""
        if (!LiveOptions.countryTags(c)) return n
        val plain = LiveCountry.splitCached(n, false).name
        return if (plain.isEmpty()) n else plain
    }

    /** `ch`'s country tag for the home screen ("" with the tags off or none known). */
    private fun countryOf(c: Context, ch: Xtream.Channel): String {
        return if (LiveOptions.countryTags(c)) LiveCountry.of(ch, LiveCountry.savedCategories(c)) else ""
    }

    private fun progress(start: Long, end: Long, now: Long): Float {
        return if (end > start) Math.max(0f, Math.min(1f, (now - start) / (end - start).toFloat())) else -1f
    }

    // MARK: - Watch on Home

    /** A channel handed from Live TV to the home screen's small window: its address (it carries the login: never logged). */
    class Mini {
        @JvmField var url = ""
        @JvmField var mime = ""
        @JvmField var name = ""
        @JvmField var logo = ""
        @JvmField var channel = 0
        /** Live TV's own stream, still open (LiveKeep): played from its buffer, with no address of its own. */
        @JvmField var kept = false
    }

    private const val MINI_FILE = "mini_live.json"
    /** A handover older than this is stale (the home screen wasn't opened from it). */
    private const val MINI_FRESH = 60_000L

    /** Live TV's side: the channel for the home screen, in a file of the app's own. False when it couldn't be written. */
    @JvmStatic
    @JvmName("putMini")
    internal fun putMini(c: Context, url: String?, mime: String?, ch: Xtream.Channel): Boolean {
        try {
            val o = JSONObject().put("url", url).put("mime", mime ?: "")
                .put("name", ch.name ?: "").put("logo", ch.logo ?: "")
                .put("channel", ch.id).put("at", System.currentTimeMillis())
            Xtream.write(File(c.filesDir, MINI_FILE), o.toString())
            return true
        } catch (e: IOException) {
            AppLog.w("live: couldn't hand the channel to the home screen")
            return false
        } catch (e: JSONException) {
            AppLog.w("live: couldn't hand the channel to the home screen")
            return false
        }
    }

    /** The home screen's side: the channel handed over (read once, then gone), null when there's none or it's stale. */
    @JvmStatic
    fun takeMini(c: Context): Mini? {
        val f = File(c.filesDir, MINI_FILE)
        if (!f.exists()) return null
        try {
            FileInputStream(f).use { input ->
                val o = JSONObject(Xtream.read(input))
                if (Math.abs(System.currentTimeMillis() - o.optLong("at")) > MINI_FRESH) return null
                val m = Mini()
                m.url = o.optString("url")
                m.mime = o.optString("mime")
                m.name = o.optString("name")
                m.logo = o.optString("logo")
                m.channel = o.optInt("channel", -1)
                return if (m.url.isEmpty()) null else m
            }
        } catch (e: IOException) {
            return null
        } catch (e: JSONException) {
            return null
        } finally {
            f.delete()
        }
    }

    /** The channel list read for the small window's channel changes, kept while its file stays the same. */
    private var miniLineup: Xtream.Lineup? = null
    private var miniLineupAt: Long = 0

    /** The saved list (a Kids profile's own), read again only when it changed. Blocking the first time. */
    private fun cachedLineup(c: Context): Xtream.Lineup? {
        synchronized(this) {
            val at = LiveHide.stamp(c)
            if (miniLineup == null || miniLineupAt != at) {
                miniLineup = Xtream.saved(c)
                if (miniLineup != null && LiveProfiles.kids(c)) miniLineup = LiveProfiles.kidsOnly(c, miniLineup!!)
                miniLineupAt = at
            }
            return miniLineup
        }
    }

    /**
     * `ch` as the list has it now. A favorite, one watched or a reminder's is kept as it was that day, and the provider
     * numbers its channels again as some come and go: Search said 1266 for the one Live TV had at 1265.
     */
    private fun current(c: Context, ch: Xtream.Channel): Xtream.Channel {
        return LiveSearchRules.listed(ch, cachedLineup(c))
    }

    /** A home card's badge: `ch`'s resolution, "" with Resolution badges off. */
    private fun cardBadge(c: Context, ch: Xtream.Channel): String {
        return if (LiveOptions.resolutionBadges(c)) badgeOf(c, ch) else ""
    }

    /** `ch`'s resolution badge as Live TV shows it: the merged channel's (its best source), not one source's as it was kept. */
    private fun badgeOf(c: Context, ch: Xtream.Channel): String {
        val l = if (ch.sources == null) cachedLineup(c) else null
        val m = l?.find(ch.id)
        return LiveMerge.badge(c, m ?: ch)
    }

    /**
     * The channel before (`dir` -1) or after (1) `channel` for the small window: in its own category (the first of the
     * provider's that has it, else All channels), round, skipping channels locked behind the parental PIN; with a
     * Kids profile, among the children's channels only. Its address asked for now (a MAG portal's). Null when there's
     * none. Blocking: the first call reads the whole channel list.
     */
    @JvmStatic
    fun miniStep(c: Context, channel: Int, dir: Int): Mini? {
        val l = cachedLineup(c) ?: return null
        val now = l.find(channel) ?: return null
        var list: List<Xtream.Channel>? = null
        var i = 2
        while (i < l.categories.size && list == null) {
            if (l.categories[i].channels.contains(now)) list = l.categories[i].channels
            i++
        }
        if (list == null) list = l.all()
        val at = list.indexOf(now)
        if (at < 0 || list.size < 2) return null
        val hide = LiveHide.away(c)
        for (step in 1 until list.size) {
            val ch = list[Math.floorMod(at + dir * step, list.size)]
            if (hide.contains(ch.id) || LiveOptions.isLockedAnyProcess(c, ch.category)) continue
            return miniOf(c, l, ch)
        }
        return null
    }

    /**
     * `channel` for the small window (the kick-off alert's Small window): null when it isn't in the list, is locked
     * behind the parental PIN, or its address can't be had. Blocking.
     */
    @JvmStatic
    fun miniFor(c: Context, channel: Int): Mini? {
        var l = Xtream.saved(c)
        if (l != null && LiveProfiles.kids(c)) l = LiveProfiles.kidsOnly(c, l)
        val ch = l?.find(channel)
        if (ch == null || LiveOptions.isLockedAnyProcess(c, ch.category)) return null
        return miniOf(c, l!!, ch)
    }

    /** `ch`'s address asked for now (a MAG portal's), for the small window; null when it can't be had. */
    private fun miniOf(c: Context, l: Xtream.Lineup, ch: Xtream.Channel): Mini? {
        val src = if (ch.sources != null && !ch.sources!!.isEmpty()) ch.sources!![0] else ch
        var format = LiveOptions.format(c)
        if (format == LiveOptions.AUTO) format = l.format
        try {
            val url = Xtream.resolve(c, Xtream.streamUrl(c, src, format))
            val m = Mini()
            m.url = url!!
            m.mime = Xtream.mime(c, url, format) ?: ""
            m.name = ch.name ?: ""
            m.logo = ch.logo ?: ""
            m.channel = ch.id
            return m
        } catch (e: IOException) {
            AppLog.w("live: the small window couldn't get the channel's address")
            return null
        }
    }

    /** The channel the small window changed to, for Live TV's next start (Live.show reads it once, then it's gone). */
    const val NEXT_CHANNEL_FILE = "live-next-channel.txt"

    /**
     * The small window went to `channel`: it's the one watched last now (History, the home screen's Live TV card) and the
     * one Live TV opens on next. Blocking.
     */
    @JvmStatic
    fun miniWatched(c: Context, channel: Int) {
        val ch = channelOf(c, channel) ?: return
        Xtream.watched(c, ch)
        try {
            Xtream.write(File(c.filesDir, NEXT_CHANNEL_FILE), ch.id.toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't keep the small window's channel")
        }
    }

    /** Live TV's side: the channel the small window left on (-1: none), read once. */
    /** Whether the small window changed channel since Live TV last opened (takeNextChannel would give it). */
    @JvmStatic
    fun nextChannelPending(c: Context): Boolean = File(c.filesDir, NEXT_CHANNEL_FILE).exists()

    @JvmStatic
    fun takeNextChannel(c: Context): Int {
        val f = File(c.filesDir, NEXT_CHANNEL_FILE)
        if (!f.exists()) return -1
        try {
            FileInputStream(f).use { input -> return Integer.parseInt(Xtream.read(input).jtrim()) }
        } catch (e: IOException) {
            return -1
        } catch (e: NumberFormatException) {
            return -1
        } finally {
            f.delete()
        }
    }

    /** The user agent Live TV's own player sends (some providers only answer it). */
    @JvmStatic
    fun userAgent(): String {
        return Live.USER_AGENT
    }

    // MARK: - Live TV

    /** The On now row's cards (the favorites), and the Recently watched row's. */
    private const val LIVE_MAX = 16
    private const val RECENT_MAX = 12

    /** What's set on the page's shows: a reminder, a recording. */
    private fun marked(c: Context, page: Page) {
        val marks = marks(c)
        if (marks.isEmpty()) return
        for (a in listOfNotNull(page.last) + page.onNow + page.recent + page.soon) {
            a.remind = marks.contains(LiveSchedule.REMIND + ":" + a.channel + ":" + a.start)
            a.record = marks.contains(LiveSchedule.RECORD + ":" + a.channel + ":" + a.start)
        }
    }

    /** What a show on the page is about, in a line or two: a match's competition first, its episode; "" when nothing's known. */
    @JvmStatic
    fun about(c: Context, a: Airing): String {
        val p = a.p ?: return ""
        val text = (LiveNames.about(c, p.title, p.about) ?: "").jtrim()
        val nl = text.indexOf('\n')
        // (The guide's text starts with the episode's name on a line of its own.)
        val line = if (nl in 1..90) text.substring(0, nl).jtrim().trimEnd('.') + ". " + text.substring(nl + 1).jtrim() else text
        val comp = if (a.teams.isEmpty()) "" else competition(a.title)
        return aboutLine(comp, line.replace('\n', ' '))
    }

    /** The competition, then the guide's words: once, when those start with it. Pure. */
    @JvmStatic
    fun aboutLine(comp: String, text: String): String =
        if (comp.isEmpty() || text.startsWith(comp, true)) text else if (text.isEmpty()) comp else "$comp. $text"

    /** Whether a show that's on can be played from its start: its channel keeps catch-up as far back. */
    @JvmStatic
    fun canStartOver(a: Airing, now: Long): Boolean {
        val ch = a.ch ?: return false
        return ch.archive > 0 && a.p != null && a.onNow(now) && a.start >= LiveView.catchupFrom(ch, now)
    }

    @JvmStatic
    fun isFavorite(c: Context, a: Airing): Boolean = Xtream.favorites(c).any { it.id == a.channel }

    /** In or out of the favorites. Background thread. */
    @JvmStatic
    fun setFavorite(c: Context, a: Airing, on: Boolean) {
        Xtream.setFavorite(c, a.ch ?: return, on)
    }

    /** "15 min", "1h 5 min" (as [left] writes it). */
    @JvmStatic
    fun length(ms: Long): String {
        val m = Math.max(1, (ms + 59_999) / 60_000)
        return if (m < 60) "$m" + Ui.min() else (m / 60).toString() + (if (Ui.en) "h" else Ui.hr()) + (if (m % 60 > 0) " " + m % 60 + Ui.min() else "")
    }

    /** "15 min left", in the TV's language. */
    @JvmStatic
    fun left(ms: Long): String = LiveView.minutesLeft(Math.max(1, (ms + 59_999) / 60_000).toInt())

    @JvmStatic
    fun page(c: Context): Page {
        val out = Page()
        if (!Xtream.ready(c)) return out
        val now = System.currentTimeMillis()
        val recent = LiveHide.shown(c, Xtream.recent(c))
        if (!recent.isEmpty()) out.last = airing(c, recent[0], onNow(c, recent[0], now))
        val seen: MutableSet<Int> = HashSet()
        for (ch in LiveHide.favorites(c)) {
            if (out.onNow.size < LIVE_MAX && seen.add(ch.id)) out.onNow.add(airing(c, ch, onNow(c, ch, now)))
        }
        // Recently watched: newest first, the last one left out (it's `last`, first in the page's row).
        val recentSeen: MutableSet<Int> = HashSet()
        var i = 1
        while (i < recent.size && out.recent.size < RECENT_MAX) {
            val ch = recent[i]
            if (recentSeen.add(ch.id)) out.recent.add(airing(c, ch, onNow(c, ch, now)))
            i++
        }
        for (o in soon(c, now)) out.soon.add(airing(c, o[0] as Xtream.Channel, o[1] as Xtream.Program))
        marked(c, out)
        return out
    }

    /**
     * Channels whose name has all of `words` in it, from the list kept on the TV, favourites first, with what's on now;
     * locked groups left out. Empty before Live TV is set up.
     */
    /** The airings from now on of the title called `name` (its title page). */
    @JvmStatic
    fun airingsOf(c: Context, name: String, max: Int): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        for (a in findShows(c, name, max, true)) if (LiveSearchRules.sameTitle(a.title, name)) out.add(a)
        return out
    }

    /**
     * For each of `names`, its next showing on a channel of yours that isn't hidden or locked, from now to `ahead` ms on (one
     * on now first, your favorite and recent channels before the others): one pass over the guide for all of them. Background thread.
     */
    fun nextShowings(c: Context, names: Collection<String>, ahead: Long): Map<String, Airing> {
        if (!Xtream.ready(c) || LiveProfiles.kids(c)) return emptyMap()
        val l = Xtream.saved(c) ?: return emptyMap()
        val now = System.currentTimeMillis()
        val byKey = names.groupBy { LiveSearchRules.plain(it) }.filterKeys { it.isNotEmpty() }
        val found = XmltvStore.findKeys(c, byKey.keys, now, now + ahead).filter { LiveSearchRules.plain(it.title.orEmpty()) == it.key }
        if (found.isEmpty()) return emptyMap()
        val wanted = found.mapTo(HashSet()) { it.epg }
        val hide = LiveHide.away(c, l, false)
        val byGuide = HashMap<String, Xtream.Channel>()
        for (ch in l.all()) {
            val key = ch.epg?.lowercase(Locale.ROOT)?.takeIf { it in wanted && it !in byGuide } ?: continue
            if (!hide.contains(ch.id) && !LiveOptions.isLockedAnyProcess(c, ch.category)) byGuide[key] = ch
        }
        val mine = (LiveHide.favorites(c) + Xtream.recent(c)).mapNotNullTo(HashSet()) { it.epg?.lowercase(Locale.ROOT)?.ifEmpty { null } }
        val out = HashMap<String, Airing>()
        for ((key, shows) in found.filter { it.epg in byGuide }.groupBy { it.key }) {
            val f = LiveSearchRules.shows(shows, mine, now, 1).firstOrNull() ?: continue
            val p = Xtream.Program()
            p.title = f.title!!
            p.about = ""
            p.icon = f.icon!!
            p.start = f.start
            p.end = f.end
            Xtream.mark(p)
            p.sub = f.sub
            val a = airing(c, byGuide[f.epg]!!, p)
            for (n in byKey[key].orEmpty()) out[n] = a
        }
        return out
    }

    /** For each of `names`, its newest recording that's there to watch and not watched to the end. Background thread. */
    fun recordedOf(c: Context, names: Collection<String>): Map<String, Airing> {
        if (LiveProfiles.kids(c)) return emptyMap()
        val byName = names.groupBy { LiveSearchRules.bare(it) }.filterKeys { it.isNotEmpty() }
        val out = HashMap<String, Airing>()
        for (r in LiveRecordings.all(c).reversed()) {
            if (LiveRecordings.RECORDING == r.state || r.file!!.isEmpty()) continue
            val theirs = byName[LiveSearchRules.bare(r.title.orEmpty())] ?: continue
            if (theirs[0] in out) continue
            val at = LiveRecordingPlaces.elsewhere(c, r.id)
            if (at?.watched() == true) continue
            val a = Airing()
            a.title = r.title
            a.sub = LiveLibrary.episodeLine(r.about)
            if (at != null) { a.part = at.at / at.length.toFloat(); a.leftMs = at.left() }
            a.start = r.start
            a.end = r.end
            a.recording = r.id!!
            for (n in theirs) out[n] = a
        }
        return out
    }

    /** At most this many showings of a title. */
    const val SHOWINGS = 60

    /** Whether a title not in the guide can be told of once it is (LiveTell): Live TV set up, with its full guide. */
    @JvmStatic
    fun canTell(c: Context): Boolean = Xtream.ready(c) && LiveOptions.fullGuide(c) && !LiveProfiles.kids(c)

    @JvmStatic
    fun tells(c: Context, name: String): Boolean = LiveTell.has(c, name)

    /** Told of the first time it's on, or not any more. Background thread. */
    @JvmStatic
    fun setTell(c: Context, name: String, on: Boolean) = LiveTell.set(c.applicationContext, name, on)

    /** "S2 E3 · Low Tide", as the guide (or the recording) says; "" without an episode. */
    @JvmStatic
    fun episodeWords(line: String): String {
        val e = LiveEpisode.of(line) ?: return ""
        return LiveShowRules.episode(e.season, e.episode, e.title)
    }

    /** The finished recordings of the title called `name` (its title page). */
    @JvmStatic
    fun recordingsOf(c: Context, name: String, max: Int): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        for (a in findRecordings(c, name, 40)) if (out.size < max && LiveSearchRules.sameShow(a.title, name)) out.add(a)
        return out
    }

    /** Shows in the full guide with these words in their title, from now on: what's on first (Home's search). */
    @JvmStatic
    fun findShows(c: Context, words: String?, max: Int): MutableList<Airing> {
        return findShows(c, words, max, false)
    }

    /** `pick`: a title by its whole name, offered by Glassio and not searched for: without the hidden channels. */
    private fun findShows(c: Context, words: String?, max: Int, pick: Boolean): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        if (!Xtream.ready(c) || LiveProfiles.kids(c)) return out
        val l = Xtream.saved(c)
        val parts = Xtream.fold(words).jtrim().jsplit("\\s+")
        if (l == null || parts.size == 0 || parts[0].isEmpty()) return out
        val now = System.currentTimeMillis()
        val phrases: MutableList<Array<String>> = ArrayList()
        phrases.add(if (pick) arrayOf(LiveSearchRules.bare(words!!)) else parts)
        // More than asked for: one show on many channels comes down to one. A known team under all its names ("Man Utd"
        // finds Manchester United too, and not "outdoor"), as Live TV's own search found them.
        val to = now + LiveOptions.daysAhead(c) * 24 * 3600_000L
        val names = if (pick) null else LiveNames.of(c, Xtream.fold(words).jtrim())
        val found = if (names != null && names.isKnown()) LiveNames.find(c, names, now, to, max * 40)
            else XmltvStore.findAny(c, phrases, now, to, max * 40, pick)
        val byGuide: MutableMap<String, Xtream.Channel> = HashMap()
        val hide: Set<Int> = if (pick) LiveHide.away(c, l, false) else Collections.emptySet()
        for (ch in l.all()) {
            if (ch.epg == null || ch.epg!!.isEmpty() || hide.contains(ch.id) || LiveOptions.isLockedAnyProcess(c, ch.category)) continue
            val key = ch.epg!!.lowercase(Locale.ROOT)
            if (!byGuide.containsKey(key)) byGuide[key] = ch
        }
        val theirs: MutableList<XmltvStore.Found> = ArrayList()
        for (f in found) if (byGuide.containsKey(f.epg) && (!pick || LiveSearchRules.sameTitle(f.title, words!!))) theirs.add(f)
        val mine: MutableSet<String> = HashSet()
        val own: MutableList<Xtream.Channel> = ArrayList(LiveHide.favorites(c))
        own.addAll(Xtream.recent(c))
        for (ch in own) if (ch.epg != null && !ch.epg!!.isEmpty()) mine.add(ch.epg!!.lowercase(Locale.ROOT))
        val marks = marks(c)      // what's already set, so the page says so and OK cancels it
        for (f in LiveSearchRules.shows(theirs, mine, now, max)) {
            val p = Xtream.Program()
            p.title = f.title!!
            p.about = ""
            p.icon = f.icon!!
            p.start = f.start
            p.end = f.end
            Xtream.mark(p)
            LiveTags.apply(c, p, f.tags, f.epg)
            p.sub = f.sub
            val a = airing(c, byGuide[f.epg]!!, p)
            a.remind = marks.contains(LiveSchedule.REMIND + ":" + a.channel + ":" + a.start)
            a.record = marks.contains(LiveSchedule.RECORD + ":" + a.channel + ":" + a.start)
            out.add(a)
        }
        return out
    }

    /** The match `p` is, on now on another channel than `ch`; null when it isn't one or there's none. It reads the guide. */
    @JvmStatic
    @JvmName("matchElsewhere")
    internal fun matchElsewhere(c: Context, p: Xtream.Program?, ch: Xtream.Channel): Airing? {
        val match = if (p == null) null else LiveMatchGroup.of(p.title, p.start)
        if (match == null || match.show || !LiveOptions.fullGuide(c)) return null
        val now = System.currentTimeMillis()
        if (LiveProfiles.kids(c)) return null
        val l = Xtream.saved(c) ?: return null
        val sides: MutableList<Array<String>> = ArrayList()
        for (side in match.pair.jsplit("\\|")) sides.add(side.jsplit(" "))
        val on: MutableMap<String?, Xtream.Program> = HashMap()
        for (f in XmltvStore.findAny(c, sides, now, now + 60_000, 400)) {
            val o = if (f.start > now || f.end <= now) null else LiveMatchGroup.of(f.title, f.start)
            if (o == null || o.show || !match.same(o, null)) continue
            val q = Xtream.Program()
            q.title = f.title!!
            q.about = ""
            q.icon = f.icon!!
            q.start = f.start
            q.end = f.end
            on[f.epg] = q
        }
        if (on.isEmpty()) return null
        // Not another copy of the same channel; yours first.
        val own = if (ch.epg == null) "" else ch.epg!!.lowercase(Locale.ROOT)
        val hide = LiveHide.away(c, l, false)
        val order: MutableList<Xtream.Channel> = ArrayList(LiveHide.favorites(c))
        order.addAll(Xtream.recent(c))
        order.addAll(l.all())
        for (o in order) {
            val at = l.find(o.id)
            if (at == null || at.id == ch.id || at.epg == null || at.epg!!.isEmpty() || hide.contains(at.id) || LiveOptions.isLockedAnyProcess(c, at.category)) continue
            val key = at.epg!!.lowercase(Locale.ROOT)
            if (key != own && on.containsKey(key)) return airing(c, at, on[key])
        }
        return null
    }

    /** Finished recordings with these words in their title, the newest first (Home's search). */
    @JvmStatic
    fun findRecordings(c: Context, words: String?, max: Int): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        if (LiveProfiles.kids(c)) return out
        val all = LiveRecordings.all(c)
        var i = all.size - 1
        while (i >= 0 && out.size < max) {
            val r = all[i--]
            if (LiveRecordings.RECORDING == r.state || r.file!!.isEmpty() || !LiveSearchRules.matches(r.title, words)) continue
            val a = Airing()
            a.title = r.title
            r.ch?.let { kept ->      // its channel as everywhere else: the logo, the country on its tag
                val of = airing(c, kept, null)
                a.channelName = of.channelName
                a.country = of.country
                a.logo = of.logo
            }
            a.sub = LiveLibrary.episodeLine(r.about)
            LiveRecordingPlaces.elsewhere(c, r.id)?.let { p -> if (!p.watched()) { a.part = p.at / p.length.toFloat(); a.leftMs = p.left() } }
            a.start = r.start
            a.end = r.end
            a.recording = r.id!!
            out.add(a)
        }
        return out
    }

    /** When a show found by search is: "On now", or when it starts. */
    @JvmStatic
    fun whenLine(a: Airing): String {
        val now = System.currentTimeMillis()
        return if (a.onNow(now)) Ui.tr("Agora", "On now") else LiveOverlay.startsIn(a.start, now)
    }

    /** The saved list as the profile on sees it: a Kids one, its channels only. */
    private fun seen(c: Context): Xtream.Lineup? {
        val l = Xtream.saved(c)
        return if (l != null && LiveProfiles.kids(c)) LiveProfiles.kidsOnly(c, l) else l
    }

    @JvmStatic
    fun findChannels(c: Context, words: String?, max: Int): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        if (!Xtream.ready(c)) return out
        val l = seen(c) ?: return out
        val parts = Xtream.fold(words).jtrim().jsplit("\\s+")
        val now = System.currentTimeMillis()
        val kids = LiveProfiles.kids(c)
        val order: MutableList<Xtream.Channel> = ArrayList(LiveHide.favorites(c).filter { !kids || l.find(it.id) != null }.map { l.find(it.id) ?: it })
        order.addAll(l.all())
        val seen: MutableSet<Int> = HashSet()
        // A number typed: that channel first (as Live TV's own search found it), then the names with it.
        val typed = Xtream.fold(words).jtrim()
        if (typed.isNotEmpty() && typed.all { it in '0'..'9' }) {
            for (ch in order) {
                if (out.size >= max) break
                if (ch.num.toString() != typed || ch.name == null || LiveOptions.isLockedAnyProcess(c, ch.category) || !seen.add(ch.id)) continue
                out.add(airing(c, ch, onNow(c, ch, now)))
            }
        }
        for (ch in order) {
            if (out.size >= max) break
            if (ch.name == null || !seen.add(ch.id) || LiveOptions.isLockedAnyProcess(c, ch.category)) continue
            val name = Xtream.fold(ch.name)
            var all = true
            for (p in parts) if (!name.contains(p)) { all = false; break }
            if (all) out.add(airing(c, ch, onNow(c, ch, now)))
        }
        return out
    }

    /**
     * The channel [name] means ("sky sports main event uk", "302"), or -1; [exact]: only one that's really called that,
     * not one whose name only starts with it or has it in it. Blocking: the first time it reads the channel list.
     */
    @JvmStatic
    fun channelSaid(c: Context, name: String, exact: Boolean): Int {
        val t0 = android.os.SystemClock.elapsedRealtime()
        val cat = (if (Xtream.ready(c)) LiveVoice.catalog(c) else null) ?: return -1
        val q = LiveVoice.parse(name)
        val t1 = android.os.SystemClock.elapsedRealtime()
        val ch = cat.find(q)
        AppLog.w("search: voice read the list in " + (t1 - t0) + " ms, looked through " + cat.channels.size + " in " + (android.os.SystemClock.elapsedRealtime() - t1) + " ms")
        if (ch == null) return -1
        if (exact && q.number < 0 && maxOf(LiveVoice.fit(LiveCountry.split(ch.name).name, q.name), LiveVoice.fit(ch.name, q.whole)) < 90) return -1
        AppLog.w("search: voice opens " + ch.num + " " + ch.name)
        return ch.id
    }

    /** Reads the channel list ahead of [channelSaid]. Blocking. */
    @JvmStatic
    fun readyForVoice(c: Context) {
        if (Xtream.ready(c)) LiveVoice.catalog(c)
    }

    /** The channels watched lately, newest first, with what's on now (Search's Live TV results before anything is typed). Blocking. */
    @JvmStatic
    fun recentChannels(c: Context, max: Int): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        if (!Xtream.ready(c)) return out
        val now = System.currentTimeMillis()
        val seen: MutableSet<Int> = HashSet()
        val l = if (LiveProfiles.kids(c)) seen(c) ?: return out else null
        for (ch in LiveHide.shown(c, Xtream.recent(c))) {
            if (out.size >= max) break
            if (l != null && l.find(ch.id) == null) continue
            if (ch.name == null || LiveOptions.isLockedAnyProcess(c, ch.category) || !seen.add(ch.id)) continue
            out.add(airing(c, ch, onNow(c, ch, now)))
        }
        return out
    }

    /**
     * Shows that are over but still kept by their channel's catch-up, with these words in their title, the latest first;
     * one show on copies of a channel once. The full guide's, and the guides saved on the TV. Blocking.
     */
    @JvmStatic
    fun findCatchup(c: Context, words: String?, max: Int): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        if (!Xtream.ready(c) || LiveProfiles.kids(c)) return out
        val l = Xtream.saved(c) ?: return out
        val parts = Xtream.fold(words).jtrim().jsplit("\\s+")
        if (parts.size == 0 || parts[0].isEmpty()) return out
        val now = System.currentTimeMillis()
        // The channels that keep catch-up, by guide id (of copies, the one keeping most days).
        val byGuide: MutableMap<String, Xtream.Channel> = HashMap()
        var days = 0
        for (ch in l.all()) {
            if (ch.archive <= 0 || LiveOptions.isLockedAnyProcess(c, ch.category)) continue
            days = Math.max(days, ch.archive)
            val e = ch.epg
            if (e == null || e.isEmpty()) continue
            val k = e.lowercase(Locale.ROOT)
            val had = byGuide[k]
            if (had == null || ch.archive > had.archive) byGuide[k] = ch
        }
        if (days == 0) return out
        val from = now - Math.min(14, days) * 24 * 3600_000L
        val hits: MutableList<Array<Any>> = ArrayList()
        if (LiveOptions.fullGuide(c) && byGuide.isNotEmpty()) {
            val phrases: MutableList<Array<String>> = ArrayList()
            phrases.add(parts)
            // A known team under all its names, as findShows. The last two days first (the guide lists oldest first, up to
            // the limit), the rest when that's not enough.
            val names = LiveNames.of(c, Xtream.fold(words).jtrim())
            val ask = { a: Long -> if (names.isKnown()) LiveNames.find(c, names, a, now, max * 40) else XmltvStore.findAny(c, phrases, a, now, max * 40) }
            var found = ask(now - 2 * 24 * 3600_000L)
            if (found.size < max && from < now - 2 * 24 * 3600_000L) found = ask(from)
            for (f in found) {
                val ch = byGuide[f.epg] ?: continue
                val p = Xtream.Program()
                p.title = f.title!!
                p.about = ""
                p.icon = f.icon ?: ""
                p.start = f.start
                p.end = f.end
                Xtream.mark(p)
                LiveTags.apply(c, p, f.tags, f.epg)
                hits.add(arrayOf(ch, p))
            }
        }
        for (o in LiveSearch.savedShows(c, l, parts, from)) hits.add(o)
        for (o in catchupPicks(hits, now, max)) out.add(airing(c, o[0] as Xtream.Channel, o[1] as Xtream.Program))
        return out
    }

    /**
     * Of `hits` ({channel, programme}), those over and still kept by their channel's catch-up, the latest first, one
     * show on copies of a channel (or found twice) once, `max` at most. Pure.
     */
    @JvmStatic
    fun catchupPicks(hits: List<Array<Any>>, now: Long, max: Int): MutableList<Array<Any>> {
        val kept = hits.filter { LiveView.replayable(it[0] as Xtream.Channel, it[1] as Xtream.Program, now) }
            .sortedByDescending { (it[1] as Xtream.Program).start }
        val out: MutableList<Array<Any>> = ArrayList()
        val seen: MutableSet<String> = HashSet()
        for (o in kept) {
            if (out.size >= max) break
            val ch = o[0] as Xtream.Channel
            val p = o[1] as Xtream.Program
            if (!seen.add(ch.id.toString() + ":" + p.start) || !seen.add(Xtream.fold(ch.name) + "|" + p.title + "|" + p.start)) continue
            out.add(o)
        }
        return out
    }

    /** Live TV playing show `a` (over, kept by its channel's catch-up) from its start. */
    @JvmStatic
    fun openCatchup(c: Context, a: Airing): Intent {
        return HomeApps.liveIntent(c, -1, false)
            .setData(android.net.Uri.parse("zero-live://catchup/" + a.channel + "/" + a.start))     // a distinct intent per show
            .putExtra(Live.EXTRA_RESUME_CHANNEL, a.channel)
            .putExtra(Live.EXTRA_RESUME_START, a.start)
            .putExtra(Live.EXTRA_RESUME_END, a.end)
            .putExtra(Live.EXTRA_RESUME_TITLE, a.p?.title ?: a.title)
            .putExtra(Live.EXTRA_RESUME_AT, 0L)
            .putExtra(Live.EXTRA_PLAYLIST, LivePlaylists.active(c))
    }

    /**
     * The News page's channels: news channels (by name or group, LiveNews), your favourites first, one card per channel
     * however many copies the playlist has, each with what's on now. Blocking.
     */
    @JvmStatic
    fun newsNow(c: Context, max: Int): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        if (!Xtream.ready(c)) return out
        val l = seen(c) ?: return out
        val groups: MutableMap<String, String> = HashMap()
        for (i in 2 until l.categories.size) {
            val g = l.categories[i]
            if (g.id != null) groups[g.id!!] = g.name ?: ""
        }
        val now = System.currentTimeMillis()
        val kids = LiveProfiles.kids(c)
        val order: MutableList<Xtream.Channel> = ArrayList(LiveHide.favorites(c).filter { !kids || l.find(it.id) != null }.map { l.find(it.id) ?: it })
        order.addAll(l.all())
        val seen: MutableSet<Int> = HashSet()
        val names: MutableSet<String> = HashSet()
        for (ch in order) {
            if (out.size >= max) break
            if (ch.name == null || !seen.add(ch.id) || LiveOptions.isLockedAnyProcess(c, ch.category)) continue
            val group = if (ch.category == null) "" else groups.getOrDefault(ch.category.toString(), "")
            if (!LiveNews.isNews(ch.name, group) || !names.add(LiveNews.key(ch.name))) continue
            out.add(airing(c, ch, onNow(c, ch, now)))
        }
        return out
    }

    /** Sports live now (read apart from the page: it searches the whole guide once for each sport). */
    @JvmStatic
    fun sportsNow(c: Context): MutableList<Airing> {
        val out: MutableList<Airing> = ArrayList()
        for (o in sports(c, System.currentTimeMillis())) out.add(airing(c, o[0] as Xtream.Channel, o[1] as Xtream.Program))
        return out
    }

    /**
     * What's on now on the cards that have nothing yet, from the provider (Xtream's short guide), a few at a time:
     * the network, so after the page first showed what the TV already had. True when something was found.
     */
    @JvmStatic
    fun fillFromProvider(c: Context, page: Page): Boolean {
        val missing: MutableList<Airing> = ArrayList()
        if (page.last != null && page.last!!.p == null) missing.add(page.last!!)
        for (a in page.onNow) if (a.p == null) missing.add(a)
        for (a in page.recent) if (a.p == null) missing.add(a)
        if (missing.isEmpty()) return false
        val t = System.currentTimeMillis()
        val found: MutableMap<Int, Xtream.Program> = ConcurrentHashMap()
        val pool = Executors.newFixedThreadPool(4)
        val jobs: MutableList<Callable<Void?>> = ArrayList()
        val asked: MutableSet<Int> = HashSet()
        for (a in missing) {
            if (!asked.add(a.channel)) continue
            jobs.add(Callable<Void?> {
                try {
                    for (p in Xtream.programs(c, a.channel, 2)) if (p.start <= t && p.end > t) found[a.channel] = p
                } catch (ignored: IOException) {   // no "on now" for that one this time
                } catch (ignored: RuntimeException) {
                }
                null
            })
        }
        try {
            pool.invokeAll(jobs, 20, TimeUnit.SECONDS)
        } catch (ignored: InterruptedException) {
        } finally {
            pool.shutdownNow()
        }
        if (found.isEmpty()) return false
        if (page.last != null && page.last!!.p == null && found.containsKey(page.last!!.channel)) {
            page.last = airing(c, page.last!!.ch!!, found[page.last!!.channel])
        }
        for (row in listOf(page.onNow, page.recent)) {
            for (i in row.indices) {
                val a = row[i]
                if (a.p == null && found.containsKey(a.channel)) row[i] = airing(c, a.ch!!, found[a.channel])
            }
        }
        marked(c, page)
        return true
    }

    /** Pictures TMDB found since a row was read (LiveArt keeps them): true when one came in. */
    @JvmStatic
    fun fillArt(c: Context, row: List<Airing>): Boolean {
        var changed = false
        for (a in row) {
            if (!a.art.isEmpty() || a.p == null) continue
            val art = LiveArt.of(c, a.p, null)
            if (!art.isEmpty()) {
                a.art = art
                changed = true
            }
        }
        return changed
    }

    /**
     * The matches the page's shows are (LiveMatchCards), the boards read when it's time (background thread): true when
     * a card's match came in or changed.
     */
    @JvmStatic
    fun fillMatches(c: Context, page: Page?, sports: List<Airing>?): Boolean {
        val read = LiveMatchCards.refresh(c)
        var changed = false
        val rows: MutableList<List<Airing>> = ArrayList()
        if (page != null) {
            rows.add(page.onNow)
            rows.add(page.recent)
            rows.add(page.soon)
        }
        if (sports != null) rows.add(sports)
        for (row in rows) {
            for (a in row) {
                if (a.match != null && !read) continue
                val m = LiveMatchCards.find(a.title)
                if (m !== a.match) {
                    a.match = m
                    changed = true
                }
            }
        }
        return changed
    }

    /** Pictures TMDB found since the page was read (LiveArt keeps them): true when one came in. */
    @JvmStatic
    fun fillArt(c: Context, page: Page): Boolean {
        var changed = false
        val rows: MutableList<List<Airing>> = ArrayList()
        rows.add(page.onNow)
        rows.add(page.recent)
        rows.add(page.sports)
        rows.add(page.soon)
        for (row in rows) {
            for (a in row) {
                if (!a.art.isEmpty() || a.p == null) continue
                val art = LiveArt.of(c, a.p, null)
                if (!art.isEmpty()) {
                    a.art = art
                    changed = true
                }
            }
        }
        val last = page.last
        if (last != null && last.art.isEmpty() && last.p != null) {
            val art = LiveArt.of(c, last.p, null)
            if (!art.isEmpty()) {
                last.art = art
                changed = true
            }
        }
        return changed
    }

    private fun onNow(c: Context, ch: Xtream.Channel, now: Long): Xtream.Program? {
        if (LiveOptions.fullGuide(c)) {
            val l = XmltvStore.programs(c, ch.epg, now, now + 1)
            if (l != null && !l.isEmpty()) return l[0]
        }
        val g = Xtream.savedGuide(c, ch.id)
        if (g != null) for (p in g.programs) if (p.start <= now && p.end > now) return p
        return null
    }

    private val SPORTS = arrayOf("premier league", "champions league", "nfl", "nba", "mlb", "nhl", "grand prix",
        "formula 1", "ufc", "boxing", "cricket", "rugby", "golf", "tennis", "la liga", "serie a", "bundesliga")
    private val FILLER = arrayOf("paid program", "teleshopping", "infomercial", "off air", "sign off",
        "to be announced", "no information", "programming will resume", "highlights")

    private fun filler(title: String?): Boolean {
        val t = Xtream.fold(title)
        if (t.isEmpty()) return true
        for (f in FILLER) if (t.contains(f)) return true
        return false
    }

    /** Live sports on now, on the channels of the list (the full guide's), one tile per event. */
    private fun sports(c: Context, now: Long): MutableList<Array<Any?>> {
        val out: MutableList<Array<Any?>> = ArrayList()
        if (!LiveOptions.fullGuide(c)) return out
        val byEpg = byEpg(c)
        if (byEpg.isEmpty()) return out
        val seen: MutableSet<String> = HashSet()
        val phrases: MutableList<Array<String>> = ArrayList()
        for (w in SPORTS) phrases.add(w.jsplit(" "))
        val found = XmltvStore.findAny(c, phrases, now, now + 1, 5000)
        for (words in phrases) {
            val mine: MutableList<XmltvStore.Found> = ArrayList()
            for (f in found) if (mine.size < 30 && hasAll(f.key, words)) mine.add(f)
            for (f in mine) {
                val ch = if (f.epg == null) null else byEpg[f.epg!!.lowercase(Locale.ROOT)]
                if (ch == null || filler(f.title) || !seen.add(Xtream.fold(f.title) + "|" + f.start)) continue
                val p = Xtream.Program()
                p.title = f.title!!
                p.start = f.start
                p.end = f.end
                p.icon = f.icon ?: ""
                Xtream.mark(p)
                LiveTags.apply(c, p, f.tags, f.epg)
                out.add(arrayOf(ch, p))
                if (out.size >= 16) return out
            }
        }
        return out
    }

    /** Whether the folded title has every word (as the guide's LIKE search does). */
    private fun hasAll(key: String, words: Array<String>): Boolean {
        for (w in words) if (!key.contains(w.replace("%", "").replace("_", ""))) return false
        return true
    }

    /** What starts within an hour and a half on the favorites and the channels watched lately. */
    private fun soon(c: Context, now: Long): MutableList<Array<Any?>> {
        val out: MutableList<Array<Any?>> = ArrayList()
        val seen: MutableSet<Int> = HashSet()
        val yours: MutableList<Xtream.Channel> = ArrayList(LiveHide.favorites(c))
        yours.addAll(Xtream.recent(c))
        val hide = LiveHide.away(c)
        for (ch in yours) {
            if (!seen.add(ch.id) || hide.contains(ch.id)) continue
            var l: List<Xtream.Program>? = if (LiveOptions.fullGuide(c)) XmltvStore.programs(c, ch.epg, now, now + 90 * 60_000L) else null
            if (l == null) {
                val g = Xtream.savedGuide(c, ch.id)
                l = g?.programs
            }
            if (l == null) continue
            for (p in l) {
                if (p.start > now && p.start < now + 90 * 60_000L && !filler(p.title)) {
                    out.add(arrayOf(ch, p))
                    break
                }
            }
            if (out.size >= 16) break
        }
        Collections.sort(out) { a, b -> java.lang.Long.compare((a[1] as Xtream.Program).start, (b[1] as Xtream.Program).start) }
        return out
    }

    private var epgCache: MutableMap<String, Xtream.Channel>? = null
    private var epgStamp: Long = 0

    /** The channels by guide id, kept while the saved list and its merging stay the same. */
    @JvmStatic
    @JvmName("byEpg")
    internal fun byEpg(c: Context): MutableMap<String, Xtream.Channel> {
        synchronized(this) {
            val stamp = LiveHide.stamp(c)
            if (epgCache != null && stamp == epgStamp) return epgCache!!
            val out = readByEpg(c)
            epgCache = out
            epgStamp = stamp
            return out
        }
    }

    private fun readByEpg(c: Context): MutableMap<String, Xtream.Channel> {
        val out: MutableMap<String, Xtream.Channel> = HashMap()
        val l = seen(c) ?: return out
        val hide = LiveHide.away(c, l, false)
        for (ch in l.all()) {
            if (ch.epg == null || ch.epg!!.isEmpty() || hide.contains(ch.id)) continue
            val id = ch.epg!!.lowercase(Locale.ROOT)
            if (!out.containsKey(id)) out[id] = ch
        }
        return out
    }
}
