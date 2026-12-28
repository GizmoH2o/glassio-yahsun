package com.glasslauncher.tv.live

import org.json.JSONException
import org.json.JSONObject
import kotlin.math.abs

/** One thing to tell: what it is, its words and picture, and what can be done about it. Goes between the processes as JSON. */
internal class LiveAlert(@JvmField val kind: String, @JvmField val title: String) {
    /** The line over the title ("Just started"), and the one under it (an episode, why a recording failed). */
    @JvmField var line = ""
    @JvmField var note = ""
    /** When it was told, when what it's about starts and ends (0: not known). */
    @JvmField var at = 0L
    @JvmField var start = 0L
    @JvmField var until = 0L
    /** The channel it's on: its id (-1: none), its number, name, country and logo. */
    @JvmField var channel = -1
    @JvmField var num = 0
    @JvmField var name = ""
    @JvmField var country = ""
    @JvmField var logo = ""
    /** What's followed that it's for (folded), "" when nothing is. */
    @JvmField var term = ""
    /** A picture's address; and the title's own key (an episode). */
    @JvmField var picture = ""
    @JvmField var item = ""
    /** What tells it from the others: told once each. */
    @JvmField var key = ""
    /** A match's score, when there's one to show. */
    @JvmField var home = ""
    @JvmField var away = ""
    @JvmField var homeScore = -1
    @JvmField var awayScore = -1
    @JvmField var clock = ""
    /** A reminder as it was set (LiveSchedule.Item), the playlist it's on when that's another one, and changing channel by itself. */
    @JvmField var set = ""
    @JvmField var playlist = ""
    @JvmField var changes = false
    /** How long it stays (seconds), 0: as its kind does. */
    @JvmField var seconds = 0
    /** Shown already (else it only went to the list). */
    @JvmField var seen = false

    fun json(): JSONObject = JSONObject().put("kind", kind).put("title", title).put("line", line).put("note", note).put("at", at).put("start", start)
        .put("until", until).put("channel", channel).put("num", num).put("name", name).put("country", country).put("logo", logo).put("term", term)
        .put("picture", picture).put("item", item).put("key", key).put("home", home).put("away", away).put("homeScore", homeScore).put("awayScore", awayScore)
        .put("clock", clock).put("set", set).put("playlist", playlist).put("changes", changes).put("seconds", seconds).put("seen", seen)

    fun on(c: android.content.Context, ch: Xtream.Channel?): LiveAlert {
        if (ch == null) return this
        channel = ch.id
        num = ch.num
        name = LiveHome.shownName(c, ch)
        country = LiveHome.countryOf(c, ch)
        logo = ch.logo ?: ""
        return this
    }

    companion object {
        /** A live match starting (followed, or on one of your channels); a show's first episode; a reminder set by hand. */
        const val MATCH = "match"
        const val SHOW = "show"
        const val REMINDER = "reminder"
        /** What happens in a followed match. */
        const val GOAL = "goal"
        const val CLOSE = "close"
        const val NEWS = "news"
        /** A new episode of a series in your library; a recording gone wrong; the subscription ending; Home Assistant's words. */
        const val EPISODE = "episode"
        const val RECORDING = "recording"
        const val SUBSCRIPTION = "subscription"
        const val WORDS = "words"

        fun of(json: String?): LiveAlert? {
            val o = try { JSONObject(json ?: return null) } catch (e: JSONException) { return null }
            val kind = o.optString("kind")
            if (kind.isEmpty()) return null
            return LiveAlert(kind, o.optString("title")).also {
                it.line = o.optString("line"); it.note = o.optString("note")
                it.at = o.optLong("at"); it.start = o.optLong("start"); it.until = o.optLong("until")
                it.channel = o.optInt("channel", -1); it.num = o.optInt("num"); it.name = o.optString("name"); it.country = o.optString("country"); it.logo = o.optString("logo")
                it.term = o.optString("term"); it.picture = o.optString("picture"); it.item = o.optString("item"); it.key = o.optString("key")
                it.home = o.optString("home"); it.away = o.optString("away"); it.homeScore = o.optInt("homeScore", -1); it.awayScore = o.optInt("awayScore", -1)
                it.clock = o.optString("clock"); it.set = o.optString("set"); it.playlist = o.optString("playlist"); it.changes = o.optBoolean("changes")
                it.seconds = o.optInt("seconds"); it.seen = o.optBoolean("seen")
            }
        }
    }
}

/** What's told, what waits in the list, and what goes together. All pure. */
internal object LiveAlertRules {
    enum class Go { SHOW, KEEP, DROP }

    /** How things stand as one comes in. */
    class Now(
        /** Kids mode, and whether they may watch its channel. */
        @JvmField val kids: Boolean = false, @JvmField val theirs: Boolean = false,
        @JvmField val quiet: Boolean = false,
        /** Only your own reminders over what's playing, and whether something is (Glassio's Home isn't in front). */
        @JvmField val onlyMine: Boolean = false, @JvmField val playing: Boolean = false,
        @JvmField val scoresHidden: Boolean = false, @JvmField val muted: Boolean = false,
        /** What its team is set to: ALL, STARTS or NONE. */
        @JvmField val team: Int = ALL,
        /** What it's about is what's on already. */
        @JvmField val watching: Boolean = false,
        /** The TV is off (or black for a recording). */
        @JvmField val dark: Boolean = false,
    )

    const val ALL = 0
    const val STARTS = 1
    const val NONE = 2

    /** Asked for by hand: these come at any hour. */
    fun mine(kind: String): Boolean = kind == LiveAlert.REMINDER || kind == LiveAlert.WORDS

    /** What gives a match's score away. */
    fun scored(kind: String): Boolean = kind == LiveAlert.GOAL || kind == LiveAlert.CLOSE || kind == LiveAlert.NEWS

    /** One that starts something: several at once share a card. */
    fun starts(kind: String): Boolean = kind == LiveAlert.MATCH || kind == LiveAlert.SHOW || kind == LiveAlert.EPISODE

    fun go(kind: String, n: Now): Go = when {
        n.muted || n.team == NONE || n.team == STARTS && scored(kind) -> Go.DROP
        n.kids && !(kind == LiveAlert.WORDS || kind == LiveAlert.REMINDER && n.theirs) -> Go.DROP
        scored(kind) && n.scoresHidden || n.watching -> Go.DROP
        n.dark -> Go.KEEP
        mine(kind) -> Go.SHOW
        n.quiet || n.onlyMine && n.playing -> Go.KEEP
        else -> Go.SHOW
    }

    /** Whether minute `at` of the day is within the quiet hours (they may go past midnight; the same twice: none). */
    fun quiet(at: Int, from: Int, until: Int): Boolean = if (from <= until) at in from until until else at >= from || at < until

    /** Whether `b` tells of the same thing as `a`: the same key, or the same match starting (whatever each channel calls it). */
    fun same(a: LiveAlert, b: LiveAlert): Boolean {
        if (a.kind == b.kind && a.key.isNotEmpty() && a.key == b.key) return true
        if (!startsMatch(a) || !startsMatch(b)) return false
        return LiveMatchGroup.of(a.title, a.start)?.same(LiveMatchGroup.of(b.title, b.start), null) == true
    }

    private fun startsMatch(a: LiveAlert): Boolean = a.kind == LiveAlert.MATCH || a.kind == LiveAlert.REMINDER

    /** The first of `waiting`, with the others that go on its card: what starts something, of the same kind. */
    fun together(waiting: List<LiveAlert>): List<LiveAlert> {
        val first = waiting.firstOrNull() ?: return emptyList()
        return if (starts(first.kind)) waiting.filter { it.kind == first.kind } else listOf(first)
    }

    /** How long a small card stays. */
    fun stays(a: LiveAlert): Long = when {
        a.seconds > 0 -> a.seconds.coerceIn(5, 120) * 1000L
        a.kind == LiveAlert.REMINDER -> 25_000L
        scored(a.kind) -> 9_000L
        else -> 14_000L
    }

    private const val DAY = 24 * 3600_000L
    private const val MOST = 40

    /** The list with `a` in it: one line a match (its goals take the place of its start), a day's worth. */
    fun with(list: List<LiveAlert>, a: LiveAlert, now: Long): List<LiveAlert> =
        (listOf(a) + kept(list, now).filterNot { same(it, a) || a.term.isNotEmpty() && it.term == a.term && abs(it.at - a.at) < 4 * 3600_000L && it.channel >= 0 }).take(MOST)

    fun kept(list: List<LiveAlert>, now: Long): List<LiveAlert> = list.filter { now - it.at in 0 until DAY }

    /** Still on to go to: its channel, and not over. */
    fun stillOn(a: LiveAlert, now: Long): Boolean = a.channel >= 0 && a.playlist.isEmpty() && a.until > now
}
