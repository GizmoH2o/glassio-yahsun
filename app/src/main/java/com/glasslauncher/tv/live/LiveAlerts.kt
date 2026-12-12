package com.glasslauncher.tv.live

import android.content.Context
import java.util.Collections
import java.util.function.Predicate
import kotlin.math.abs

/** The rules of the sports alerts beyond a kick-off: close games, what's offered, and what would spoil a recording. */
internal object LiveAlerts {
    /** A close game is told from this minute, with no more than one goal in it. */
    private const val CLOSE_FROM = 80
    private const val CLOSE_MARGIN = 1
    private const val AHEAD = 60_000L

    /** Whether a match on now is close and late. Pure. */
    @JvmStatic
    fun closeGame(state: String?, clock: String?, home: Int, away: Int): Boolean =
        "in" == state && LiveMoments.minuteOf(clock) >= CLOSE_FROM && abs(home - away) <= CLOSE_MARGIN

    /** Whether any of the titles recording now (folded) is the match. Pure. */
    @JvmStatic
    fun recording(titles: List<String>, isMatch: Predicate<String>): Boolean {
        for (t in titles) if (isMatch.test(t)) return true
        return false
    }

    /** Whether to offer going to `channel` while `playing` is on (-1: none); never what's already on. Pure. */
    @JvmStatic
    fun offer(channel: Int, playing: Int): Boolean = channel >= 0 && channel != playing

    /** Whether a match of `term` (folded) is being recorded right now, so an alert would spoil it. */
    @JvmStatic
    fun recording(c: Context, term: String?): Boolean {
        if (!LiveOptions.alertsQuietRecording(c)) return false
        val titles = ArrayList<String>()
        for (r in LiveRecordings.all(c)) if (LiveRecordings.RECORDING == r.state && r.title != null) titles.add(Xtream.fold(r.title))
        val names = LiveNames.of(c, term)
        return recording(titles, Predicate { names.`in`(it) })
    }

    /**
     * Whether a title (folded) is this match and not just one with a similar name: it has to name the other side too,
     * by a word that side doesn't share with `own`. "UC San Diego vs CA Baptist" isn't San Diego Wave v Utah. Pure.
     */
    @JvmStatic
    fun sameMatch(title: String?, own: String, other: String): Boolean {
        val theirs = listOf(*own.jsplit("\\s+"))
        for (word in other.jsplit("\\s+")) if (word.length >= 3 && !theirs.contains(word) && hasWord(title, word)) return true
        return false
    }

    private fun hasWord(title: String?, word: String): Boolean = (" $title ").contains(" $word ")

    /** Whether the show on the channel playing (its title) is this match: then no card, you're watching it. */
    @JvmStatic
    fun watching(c: Context, s: LiveScores.Score, playingTitle: String?): Boolean {
        if (playingTitle == null || playingTitle.isEmpty()) return false
        val home = Xtream.fold(s.homeName)
        val away = Xtream.fold(s.awayName)
        val homeIsMine = LiveNames.of(c, s.term).`in`(home)
        val title = Xtream.fold(playingTitle)
        return LiveNames.of(c, s.term).`in`(title) && sameMatch(title, if (homeIsMine) home else away, if (homeIsMine) away else home)
    }

    /**
     * The channel showing the match right now, or null: better no offer than the wrong channel. Blocking: it reads the
     * guide.
     */
    @JvmStatic
    fun channelFor(c: Context, s: LiveScores.Score): Xtream.Channel? {
        val now = System.currentTimeMillis()
        val home = Xtream.fold(s.homeName)
        val away = Xtream.fold(s.awayName)
        val homeIsMine = LiveNames.of(c, s.term).`in`(home)
        for (o in LiveHome.airings(c, Collections.singletonList(s.term), now, AHEAD, 8)) {
            val p = o[1] as Xtream.Program
            if (p.start > now) continue
            if (sameMatch(Xtream.fold(p.title), if (homeIsMine) home else away, if (homeIsMine) away else home)) return o[0] as Xtream.Channel?
        }
        return null
    }
}
