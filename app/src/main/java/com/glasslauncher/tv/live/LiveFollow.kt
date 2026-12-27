package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Collections
import java.util.Locale

/**
 * Following (NOW's, YouTube TV's): a team, a show or anything by its words ("Arsenal", "Formula 1"). Every airing on
 * any channel whose title has all of them, in the next day and a half, gets a reminder: from the full guide, and from
 * each channel's guide as Live TV loads it, again every few hours with the series' alarm. One reminder per airing
 * (a show on several copies of a channel: once); one cancelled by hand stays out. Home shows them in a row.
 */
internal object LiveFollow {
    private const val AHEAD = 36 * 3600_000L
    /** At most this many reminders per word in the time ahead (a word as common as "news" won't flood the TV). */
    private const val PER_TERM = 8
    const val SERIES = "follow:"
    /** A cancelled match as it's written (its other listings stay out too). */
    private const val MATCH = "="

    /** What's followed, as typed ("Arsenal"), the order they were added. */
    @JvmStatic
    fun all(c: Context): MutableList<String> {
        synchronized(this) {
            val out = ArrayList<String>()
            val a = read(c).optJSONArray("terms")
            var i = 0
            while (a != null && i < a.length()) {
                val t = a.optString(i++)
                if (!t.jtrim().isEmpty()) out.add(t)
            }
            return out
        }
    }

    /** A followed word as it was typed ("Chelsea") for its folded form ("chelsea"); the folded one if it's gone. */
    @JvmStatic
    fun named(c: Context, folded: String): String {
        for (t in all(c)) if (Xtream.fold(t) == folded) return t
        return folded
    }

    @JvmStatic
    fun follows(c: Context, term: String?): Boolean {
        val k = LiveNames.key(term)
        for (t in all(c)) if (LiveNames.key(t) == k) return true
        return false
    }

    /** Whether every match of what's followed is recorded, not just reminded of. */
    @JvmStatic
    fun recordsMatches(c: Context, term: String?): Boolean {
        synchronized(this) {
            val a = read(c).optJSONArray("record")
            val k = Xtream.fold(term)
            var i = 0
            while (a != null && i < a.length()) if (k == a.optString(i++)) return true
            return false
        }
    }

    /** Sets it, and makes the airings ahead again that way. Background thread. */
    @JvmStatic
    fun setRecordsMatches(c: Context, term: String?, on: Boolean) {
        val k = Xtream.fold(term)
        LiveLock.run(c) {
            synchronized(this) {
                val o = read(c)
                val a = o.optJSONArray("record")
                val out = JSONArray()
                var i = 0
                while (a != null && i < a.length()) {
                    if (k != a.optString(i)) out.put(a.optString(i))
                    i++
                }
                if (on) out.put(k)
                try {
                    o.put("record", out)
                } catch (ignored: JSONException) {
                }
                save(c, o)
            }
        }
        for (it in LiveSchedule.all(c)) {
            if (SERIES + k == it.series) LiveSchedule.remove(c, it.key())
        }
        sync(c)
    }

    /** The other names typed for what's followed ("Man U, MUFC"). */
    @JvmStatic
    fun alsoCalled(c: Context, term: String?): String {
        synchronized(this) {
            val also = read(c).optJSONObject("also")
            return if (also == null) "" else also.optString(Xtream.fold(term))
        }
    }

    /** All the names typed, by what's followed (folded). */
    @JvmStatic
    fun alsoAll(c: Context): MutableMap<String, String> {
        synchronized(this) {
            val out = HashMap<String, String>()
            val also = read(c).optJSONObject("also") ?: return out
            val keys = also.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = also.optString(k)
            }
            return out
        }
    }

    /** Sets the other names, then looks through the guide again with them. Background thread. */
    @JvmStatic
    fun setAlsoCalled(c: Context, term: String?, typed: String?) {
        val k = Xtream.fold(term)
        val names = typed?.jtrim() ?: ""
        LiveLock.run(c) {
            synchronized(this) {
                val o = read(c)
                var also = o.optJSONObject("also")
                try {
                    if (also == null) also = JSONObject()
                    if (names.isEmpty()) also.remove(k)
                    else also.put(k, names)
                    o.put("also", also)
                } catch (ignored: JSONException) {
                }
                save(c, o)
            }
        }
        LiveNames.changed()
        for (it in LiveSchedule.all(c)) {
            if (SERIES + k == it.series) LiveSchedule.remove(c, it.key())
        }
        sync(c)
    }

    /** Follows `term`, and puts in its airings already in the full guide (a background thread). */
    @JvmStatic
    fun add(c: Context, term: String) {
        val app = c.applicationContext
        LiveLock.run(app, Runnable {
            synchronized(this) {
                if (follows(app, term)) return@Runnable
                val o = read(app)
                var a = o.optJSONArray("terms")
                if (a == null) a = JSONArray()
                a.put(term.jtrim())
                try {
                    o.put("terms", a)
                } catch (ignored: JSONException) {
                }
                save(app, o)
            }
        })
        LiveSeries.arm(app)
        Thread({ sync(app) }, "follow").start()
    }

    /** Stops following `term`: its reminders still to come go too. */
    @JvmStatic
    fun remove(c: Context, term: String?) {
        val k = LiveNames.key(term)
        val gone = HashSet<String>()
        gone.add(SERIES + Xtream.fold(term))
        LiveLock.run(c) {
            synchronized(this) {
                val o = read(c)
                val a = o.optJSONArray("terms")
                val out = JSONArray()
                val also = o.optJSONObject("also")
                var i = 0
                while (a != null && i < a.length()) {
                    val t = a.optString(i++)
                    if (LiveNames.key(t) != k) {
                        out.put(t)
                        continue
                    }
                    gone.add(SERIES + Xtream.fold(t))
                    also?.remove(Xtream.fold(t))
                }
                try {
                    o.put("terms", out)
                } catch (ignored: JSONException) {
                }
                save(c, o)
            }
        }
        LiveNames.changed()
        for (it in LiveSchedule.all(c)) {
            if (it.series != null && gone.contains(it.series)) LiveSchedule.remove(c, it.key())
        }
        LiveSeries.arm(c)
    }

    /** Whether a reminder came from something followed (a match alert). */
    @JvmStatic
    fun isAlert(it: LiveSchedule.Item?): Boolean {
        return it != null && it.series != null && it.series!!.startsWith(SERIES)
    }

    /**
     * What a show's title offers to follow: a match's teams and its competition ("Premier League : Aston Villa v
     * Manchester City"), else the title itself (without a trailing episode or year).
     */
    @JvmStatic
    fun choices(title: String?): MutableList<String> {
        val out = ArrayList<String>()
        val t = title?.jtrim() ?: ""
        var comp: String? = null
        var rest = t
        val colon = t.indexOf(':')
        if (colon > 0) {
            comp = t.substring(0, colon).jtrim()
            rest = t.substring(colon + 1).jtrim()
        }
        val sides = rest.jsplit("(?i)\\s+(?:v|vs\\.?|x|@|/)\\s+")
        if (sides.size == 2) {
            for (s in sides) {
                val team = s.replace(Regex("\\s*[(\\[].*$"), "").jtrim()
                if (!team.isEmpty() && !out.contains(team)) out.add(team)
            }
            if (comp != null && !comp.isEmpty()) out.add(comp)
        } else {
            val show = t.replace(Regex("\\s*[(\\[].*$"), "").replace(Regex("\\s+S\\d+\\s*E\\d+.*$"), "").jtrim()
            if (!show.isEmpty()) out.add(show)
        }
        return out
    }

    /** A reminder a follow put in, cancelled by hand: left out from now on. */
    @JvmStatic
    fun skip(c: Context, it: LiveSchedule.Item) {
        LiveLock.run(c) { skipNow(c, it) }
    }

    private fun skipNow(c: Context, it: LiveSchedule.Item) {
        synchronized(this) {
            if (it.series == null || !it.series!!.startsWith(SERIES)) return
            val o = read(c)
            var s = o.optJSONArray("skip")
            if (s == null) s = JSONArray()
            s.put(Xtream.fold(it.title) + "|" + it.start)
            if (LiveMatchGroup.of(it.title, it.start) != null) s.put(MATCH + it.title + "|" + it.start)
            try {
                o.put("skip", s)
            } catch (ignored: JSONException) {
            }
            save(c, o)
        }
    }

    /** A cancelled one is back: not left out any more. */
    @JvmStatic
    fun unskip(c: Context, it: LiveSchedule.Item?) {
        LiveLock.run(c) { unskipNow(c, it!!) }
    }

    private fun unskipNow(c: Context, it: LiveSchedule.Item) {
        synchronized(this) {
            if (it.series == null || !it.series!!.startsWith(SERIES)) return
            val o = read(c)
            val s = o.optJSONArray("skip")
            val keep = JSONArray()
            val id = Xtream.fold(it.title) + "|" + it.start
            val match = MATCH + it.title + "|" + it.start
            var i = 0
            while (s != null && i < s.length()) {
                if (id != s.optString(i) && match != s.optString(i)) keep.put(s.optString(i))
                i++
            }
            try {
                o.put("skip", keep)
            } catch (ignored: JSONException) {
            }
            save(c, o)
        }
    }

    /** How good a channel is to watch something on: a favorite, then the most watched, then History; trouble counts against. Pure. */
    @JvmStatic
    fun rank(favorite: Boolean, seconds: Int, recent: Boolean, trouble: Int): Long {
        return (if (favorite) 1_000_000_000L else 0L) + seconds * 10L + (if (recent) 5_000L else 0L) - trouble * 2_000L
    }

    /** rank, for many channels (its files read once). */
    class Rank(private val c: Context) {
        private val favorites: MutableSet<Int> = HashSet()
        private val recent: MutableSet<Int> = HashSet()
        private val seconds: Map<Int, Int>

        init {
            for (f in LiveHide.favorites(c)) favorites.add(f.id)
            for (r in Xtream.recent(c)) recent.add(r.id)
            seconds = LiveWatchTime.totals(c)
        }

        fun of(ch: Xtream.Channel): Long {
            val s = seconds[ch.id]
            return rank(favorites.contains(ch.id), s ?: 0, recent.contains(ch.id), LiveHealth.recent(c, ch.id, 7 * 24 * 3600_000L))
        }
    }

    /** The saved channels with the edits and the guides found by name, as Live TV has them; null: none. Background thread. */
    private fun matched(c: Context): Xtream.Lineup? {
        val l = Xtream.saved(c) ?: return null
        LiveChannelEdits.apply(c, l)
        LiveGroups.apply(c, l)
        XmltvStore.matchNames(c, l)
        return l
    }

    /** The channels only in groups hidden or locked. */
    private fun away(c: Context, l: Xtream.Lineup): Set<Int> {
        return LiveHide.away(c, l, true)
    }

    /** Every channel showing `it` then ({channel, program}), its own first, then the best. Background thread. */
    @JvmStatic
    fun showing(c: Context, it: LiveSchedule.Item): MutableList<Array<Any?>> {
        val out = ArrayList<Array<Any?>>()
        val more = ArrayList<Array<Any?>>()
        val own = Xtream.Program()
        own.title = it.title
        own.start = it.start
        own.end = it.end
        out.add(arrayOf(it.ch, own))
        val l = if (LiveOptions.fullGuide(c)) matched(c) else null
        val key = Xtream.fold(it.title)
        val teams = LiveHome.teamsKey(it.title)
        if (l == null || key.isEmpty()) return out
        val away = away(c, l)
        val byEpg = HashMap<String, MutableList<Xtream.Channel>>()
        for (ch in l.all()) {
            if (ch.epg == null || ch.epg!!.isEmpty() || away.contains(ch.id)) continue
            val id = ch.epg!!.lowercase(Locale.ROOT)
            var at = byEpg[id]
            if (at == null) {
                at = ArrayList()
                byEpg[id] = at
            }
            at.add(ch)
        }
        val rank = Rank(c)
        val words = ArrayList<Array<String>>()
        words.add(key.jsplit(" "))
        for (f in XmltvStore.findAny(c, words, it.start - 15 * 60_000L, it.start + 15 * 60_000L, 200)) {
            if (Math.abs(f.start - it.start) > 15 * 60_000L || f.epg == null) continue
            if (Xtream.fold(f.title) != key && (teams == null || teams != LiveHome.teamsKey(f.title))) continue
            val chs = byEpg[f.epg!!.lowercase(Locale.ROOT)] ?: continue
            val p = Xtream.Program()
            p.title = f.title!!
            p.start = f.start
            p.end = f.end
            for (ch in chs) if (ch.id != it.ch!!.id) more.add(arrayOf(ch, p))
        }
        Collections.sort(more) { a, b -> java.lang.Long.compare(rank.of(b[0] as Xtream.Channel), rank.of(a[0] as Xtream.Channel)) }
        val names = HashSet<String>()        // one of each channel's copies: the best
        names.add(LiveSuggest.copyKey(it.ch!!.name))
        for (m in more) {
            if (out.size > 20) break
            if (names.add(LiveSuggest.copyKey((m[0] as Xtream.Channel).name))) out.add(m)
        }
        return out
    }

    /** Whether `title` has every word of `term` (both folded), as words. */
    @JvmStatic
    fun matches(term: String, title: String?): Boolean {
        val t = " $title "
        for (w in term.jsplit(" ")) if (!w.isEmpty() && !t.contains(" $w ")) return false
        return !term.isEmpty()
    }

    /** A channel's programs just loaded (Live TV's guide): the airings of what's followed into the schedule. */
    @JvmStatic
    fun match(c: Context, ch: Xtream.Channel, programs: List<Xtream.Program>?) {
        val terms = all(c)
        if (terms.isEmpty() || programs == null || LiveHide.away(c).contains(ch.id)) return
        val now = System.currentTimeMillis()
        val skipped = skipped(c)
        for (term in terms) {
            val k = Xtream.fold(term)
            val names = LiveNames.of(c, k)
            LiveSchedule.dropMoved(c, ch.id, SERIES + k, programs)
            for (p in programs) {
                if (p.start <= now || p.start > now + AHEAD) continue
                if (!names.`in`(Xtream.fold(p.title))) continue
                remind(c, k, ch, p, skipped)
            }
        }
    }

    /** How long after the alert's start an airing elsewhere still counts as the same match (a later kick-off coverage). */
    private const val SAME_MATCH = 15 * 60_000L

    /**
     * Every channel showing what match alert `it` is about at its start: its own channel first, then the others by
     * number, one per channel name (copies of a channel once), each {Xtream.Channel, Xtream.Program}. The full guide's,
     * when it's on; else only its own. Background thread.
     */
    @JvmStatic
    fun airing(c: Context, it: LiveSchedule.Item): MutableList<Array<Any?>> {
        val out = ArrayList<Array<Any?>>()
        val names = HashSet<String>()
        val own = Xtream.Program()
        own.title = it.title
        own.start = it.start
        own.end = it.end
        out.add(arrayOf(it.ch, own))
        names.add(Xtream.fold(it.ch!!.name))
        if (!isAlert(it) || !LiveOptions.fullGuide(c)) return out
        val lineup = Xtream.saved(c) ?: return out
        val byEpg = HashMap<String, MutableList<Xtream.Channel>>()
        val hide = LiveHide.away(c, lineup, false)
        for (ch in lineup.all()) {
            if (ch.epg == null || ch.epg!!.isEmpty() || hide.contains(ch.id)) continue
            val id = ch.epg!!.lowercase(Locale.ROOT)
            var l = byEpg[id]
            if (l == null) {
                l = ArrayList()
                byEpg[id] = l
            }
            l.add(ch)
        }
        val term = it.series!!.substring(SERIES.length)
        val all = LiveOptions.followAll(c)
        val more = ArrayList<Array<Any?>>()
        for (f in LiveNames.find(c, LiveNames.of(c, term), it.start, it.start + SAME_MATCH, 80)) {
            if (f.epg == null) continue
            val p = Xtream.Program()
            p.title = f.title!!
            p.start = f.start
            p.end = f.end
            Xtream.mark(p)
            LiveTags.apply(c, p, f.tags, f.epg)
            if (!p.live && !all) continue      // Match alerts: live events only
            val chs = byEpg[f.epg!!.lowercase(Locale.ROOT)] ?: continue
            for (ch in chs) if (names.add(Xtream.fold(ch.name))) more.add(arrayOf(ch, p))
        }
        Collections.sort(more) { a, b -> Integer.compare((a[0] as Xtream.Channel).num, (b[0] as Xtream.Channel).num) }
        out.addAll(more)
        return out
    }

    /** Match alerts changed: the followed reminders made again (the ones cancelled by hand stay out). Background thread. */
    @JvmStatic
    fun redo(c: Context) {
        for (it in LiveSchedule.all(c)) {
            if (it.series != null && it.series!!.startsWith(SERIES)) LiveSchedule.remove(c, it.key())
        }
        sync(c)
    }

    /** Every followed word through the full guide (any channel), into reminders. Background thread. */
    @JvmStatic
    fun sync(c: Context) {
        val terms = all(c)
        if (terms.isEmpty() || !LiveOptions.fullGuide(c)) return
        val lineup = (if (LiveOptions.bestChannel(c)) matched(c) else Xtream.saved(c)) ?: return
        val byEpg = HashMap<String, Xtream.Channel>()
        val away = away(c, lineup)
        val hide = LiveHide.away(c, lineup, false)
        for (it in LiveSchedule.all(c)) {      // set before its channel was hidden
            if (isAlert(it) && !it.mine && hide.contains(it.ch!!.id)) LiveSchedule.remove(c, it.key())
        }
        val rank = if (LiveOptions.bestChannel(c)) Rank(c) else null
        val ranks = HashMap<Int, Long>()
        for (ch in lineup.all()) {
            if (ch.epg == null || ch.epg!!.isEmpty() || hide.contains(ch.id)) continue
            val id = ch.epg!!.lowercase(Locale.ROOT)
            val had = byEpg[id]
            if (rank != null) ranks[ch.id] = rank.of(ch) - (if (away.contains(ch.id)) 2_000_000_000L else 0L)
            if (had == null || rank != null && ranks[ch.id]!! > ranks[had.id]!!) byEpg[id] = ch
        }
        val now = System.currentTimeMillis()
        val skipped = skipped(c)
        for (term in terms) {
            val k = Xtream.fold(term)
            val episodes = episodes(c, k)
            var n = 0
            val found = LiveNames.find(c, LiveNames.of(c, k), now, now + AHEAD, 80)
            if (rank != null) {     // the same match on several: the best channel's first (it's the one set)
                Collections.sort(found) { a, b ->
                    if (a.start != b.start) java.lang.Long.compare(a.start, b.start)
                    else java.lang.Long.compare(rankOn(b, byEpg, ranks), rankOn(a, byEpg, ranks))
                }
            }
            val list = ArrayList<Array<Any?>>()        // {channel, program, its match or null}
            for (f in found) {
                if (f.start <= now) continue
                val ch = (if (f.epg == null) null else byEpg[f.epg!!.lowercase(Locale.ROOT)]) ?: continue
                val p = Xtream.Program()
                p.title = f.title!!
                p.start = f.start
                p.end = f.end
                Xtream.mark(p)
                LiveTags.apply(c, p, f.tags, f.epg)     // its LIVE mark (taken out of the title)
                if (p.live || LiveOptions.followAll(c) || episodes) list.add(arrayOf(ch, p, LiveMatchGroup.of(p.title, p.start)))
            }
            // One listing of each match: the match itself before a show about it, then the best channel's, then the first.
            val team = LiveNames.known(k)
            Collections.sort(list) { a, b ->
                val ga = a[2] as LiveMatchGroup?
                val gb = b[2] as LiveMatchGroup?
                val sa = ga != null && ga.show
                val sb = gb != null && gb.show
                if (sa != sb) (if (sa) 1 else -1)
                else if (rank == null || ga == null || gb == null) 0
                else java.lang.Long.compare(ranks[(b[0] as Xtream.Channel).id]!!, ranks[(a[0] as Xtream.Channel).id]!!)
            }
            val matches = ArrayList<LiveMatchGroup?>()
            for (one in list) matches.add(one[2] as LiveMatchGroup?)
            val chosen = ArrayList<Array<Any?>>()
            for (one in list) {
                val g = one[2] as LiveMatchGroup?
                var again = false
                for (had in chosen) again = again or (g != null && g.same(had[2] as LiveMatchGroup?, team))
                for (first in list) again = again or (g != null && g.rerunOf(first[2] as LiveMatchGroup?))
                again = again or (g != null && g.shownAgain(matches))
                if (!again) chosen.add(one)
            }
            Collections.sort(chosen) { a, b -> java.lang.Long.compare((a[1] as Xtream.Program).start, (b[1] as Xtream.Program).start) }
            for (it in LiveSchedule.all(c)) {       // a rerun set before
                if (SERIES + k != it.series || it.mine || it.auto || it.lead >= 0 || it.at > 0) continue
                val g = LiveMatchGroup.of(it.title, it.start)
                var again = false
                for (first in list) again = again or (g != null && g.rerunOf(first[2] as LiveMatchGroup?))
                again = again or (g != null && g.shownAgain(matches))
                if (again) LiveSchedule.remove(c, it.key())
            }
            for (one in chosen) {
                if (n >= PER_TERM) break
                tidy(c, k, team, one[0] as Xtream.Channel, one[1] as Xtream.Program, one[2] as LiveMatchGroup?, rank != null, list)
                if (remind(c, k, one[0] as Xtream.Channel, one[1] as Xtream.Program, skipped)) n++
            }
        }
    }

    /** A match that started (told of): not again for its other listings or its reruns. */
    @JvmStatic
    fun told(c: Context, it: LiveSchedule.Item?) {
        LiveLock.run(c) { toldNow(c, it) }
    }

    private fun toldNow(c: Context, it: LiveSchedule.Item?) {
        synchronized(this) {
            if (it == null || it.series == null || !it.series!!.startsWith(SERIES)) return
            val g = LiveMatchGroup.of(it.title, it.start)
            if (g == null || g.show) return
            val id = MATCH + it.title + "|" + it.start
            val o = read(c)
            var s = o.optJSONArray("skip")
            if (s == null) s = JSONArray()
            for (i in 0 until s.length()) if (id == s.optString(i)) return
            s.put(id)
            try {
                o.put("skip", s)
            } catch (ignored: JSONException) {
            }
            save(c, o)
        }
    }

    /** The reminders there for one match: one stays (as it was set, when it was; else `p` on `ch`, with `best`). */
    private fun tidy(c: Context, term: String, team: String?, ch: Xtream.Channel, p: Xtream.Program, g: LiveMatchGroup?, best: Boolean,
                     list: List<Array<Any?>>) {
        if (g == null) return
        val soon = System.currentTimeMillis() + 10 * 60_000L
        val own = ArrayList<LiveSchedule.Item>()
        var stays: LiveSchedule.Item? = null
        for (each in LiveSchedule.all(c)) {
            var it = each
            val of = LiveMatchGroup.of(it.title, it.start)
            if (LiveSchedule.SWITCH == it.kind || of == null || !g.same(of, team)) continue
            val mine = SERIES + term == it.series
            if (!mine) continue
            val moved = moved(it, list)
            if (moved != null) {        // its channel shows it at another time now: as it was set
                LiveSchedule.remove(c, it.key())
                LiveSchedule.add(c, moved)
                it = moved
            }
            if (it.mine || it.auto || it.lead >= 0 || it.at > 0 || it.start < soon) stays = it
            else own.add(it)
            if (mine && stays == null && !of.show && !best) stays = it
            else if (mine && stays == null && it.ch!!.id == ch.id && it.start == p.start) stays = it
        }
        for (it in own) {
            if (it !== stays) LiveSchedule.remove(c, it.key())
        }
    }

    /** `it` at its channel's new time (the same title there, at no longer `it`'s time), or null. */
    private fun moved(it: LiveSchedule.Item, list: List<Array<Any?>>): LiveSchedule.Item? {
        if (it.at > 0 || it.ch!!.epg == null || it.ch!!.epg!!.isEmpty()) return null
        var to: Xtream.Program? = null
        for (one in list) {
            val p = one[1] as Xtream.Program
            if (!it.ch!!.epg.equals((one[0] as Xtream.Channel).epg, ignoreCase = true) || Math.abs(p.start - it.start) > LiveMatchGroup.NEAR ||
                Xtream.fold(p.title) != Xtream.fold(it.title)) continue
            if (p.start == it.start) return null
            if (to == null || Math.abs(p.start - it.start) < Math.abs(to.start - it.start)) to = p
        }
        if (to == null) return null
        val out = it.`as`(it.kind)
        out.was = if (it.was > 0) it.was else it.start
        out.start = to.start
        out.end = to.end
        AppLog.w("follow: the guide moved a match to " + to.start)
        return out
    }

    /** Whether the match was told of already and is on now. */
    private fun started(c: Context, g: LiveMatchGroup, team: String?): Boolean {
        for (it in LiveSchedule.onNow(c)) {
            val of = LiveMatchGroup.of(it.title, it.start)
            if (of != null && !of.show && g.same(of, team)) return true
        }
        return false
    }

    private fun rankOn(f: XmltvStore.Found, byEpg: Map<String, Xtream.Channel>, ranks: Map<Int, Long>): Long {
        val ch = if (f.epg == null) null else byEpg[f.epg!!.lowercase(Locale.ROOT)]
        val r = if (ch == null) null else ranks[ch.id]
        return r ?: Long.MIN_VALUE
    }

    /** A reminder for `p` on `ch` (unless one is there for that show then, on any channel, or it was cancelled). */
    private fun remind(c: Context, term: String, ch: Xtream.Channel, p: Xtream.Program, skipped: Set<String>): Boolean {
        val episodes = episodes(c, term)
        if (!p.live && !LiveOptions.followAll(c) && !episodes) return false     // Match alerts: live events only (a show recorded: all)
        val id = Xtream.fold(p.title) + "|" + p.start
        if (skipped.contains(id)) return false
        // The same match under another name ("Man Utd v Roma"), or a show about it: cancelled, told of or set already is the same.
        val match = LiveHome.teamsKey(p.title)
        val team = LiveNames.known(term)
        val g = LiveMatchGroup.of(p.title, p.start)
        if (g != null) {
            for (s in skipped) {
                val bar = s.lastIndexOf('|')
                if (bar <= 0 || !s.startsWith(MATCH)) continue
                try {
                    val of = LiveMatchGroup.of(s.substring(MATCH.length, bar), java.lang.Long.parseLong(s.substring(bar + 1)))
                    if (of != null && (g.show || !of.show) && (g.same(of, team) || g.rerunOf(of))) return false
                } catch (ignored: NumberFormatException) {
                }
            }
            if (started(c, g, team)) return false
        }
        var mine = 0
        for (it in LiveSchedule.all(c)) {
            if (it.start == p.start && Xtream.fold(it.title) == Xtream.fold(p.title)) return false     // there already
            val of = if (g == null) null else LiveMatchGroup.of(it.title, it.start)
            if (of != null && (g!!.show || !of.show) && (g.same(of, team) || g.rerunOf(of))) return false
            if (SERIES + term == it.series) mine++
        }
        if (mine >= PER_TERM) return false
        val it = LiveSchedule.Item()
        it.kind = if ((match != null || episodes) && recordsMatches(c, term)) LiveSchedule.RECORD else LiveSchedule.REMIND     // a show about it: a reminder
        it.ch = ch
        it.start = p.start
        it.end = p.end
        it.title = p.title
        it.about = p.about
        it.series = SERIES + term
        LiveSchedule.add(c, it)
        AppLog.w("follow: reminder at " + p.start)
        return true
    }

    /** A show followed with Record every episode: each of its airings ahead is recorded, live or not. */
    private fun episodes(c: Context, term: String): Boolean =
        recordsMatches(c, term) && LiveHome.kind(c, term) == LivePopular.Kind.SHOW

    private fun skipped(c: Context): Set<String> {
        val out = HashSet<String>()
        val s = read(c).optJSONArray("skip")
        var i = 0
        while (s != null && i < s.length()) out.add(s.optString(i++))
        return out
    }

    private fun read(c: Context): JSONObject {
        val f = file(c)
        if (!f.exists()) return JSONObject()
        try {
            FileInputStream(f).use { input -> return JSONObject(Xtream.read(input)) }
        } catch (e: IOException) {
            return JSONObject()
        } catch (e: JSONException) {
            return JSONObject()
        }
    }

    private fun save(c: Context, o: JSONObject) {
        try {
            // Only the skips still ahead are worth keeping.
            val s = o.optJSONArray("skip")
            val keep = JSONArray()
            val old = System.currentTimeMillis() - 24 * 3600_000L
            var i = 0
            while (s != null && i < s.length()) {
                val v = s.optString(i++)
                val bar = v.lastIndexOf('|')
                try {
                    if (bar > 0 && java.lang.Long.parseLong(v.substring(bar + 1)) > old) keep.put(v)
                } catch (ignored: NumberFormatException) {
                }
            }
            o.put("skip", keep)
            Xtream.write(file(c), o.toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't save what's followed")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't save what's followed")
        }
    }

    private fun file(c: Context): File {
        return File(c.applicationContext.filesDir, "live-follow.json")
    }
}
