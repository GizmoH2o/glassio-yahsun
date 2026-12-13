package com.glasslauncher.tv.live

import android.content.Context
import java.util.Collections
import kotlin.math.min

/** Suggested favorite channels: the ones watched most, those in History, and those that show the teams followed. */
object LiveSuggest {
    const val MOST = 12
    const val TEAM_MOST = 3
    /** Watched this long at least: named with its hours. */
    const val WATCHED = 20 * 60

    private val QUALITY = Regex("\\b(uhd|fhd|hd|sd|4k|2k|hevc|h265|h264|1080p|720p|raw|backup|low latency)\\b")
    private val NOT_WORDS = Regex("[^\\p{L}\\p{N}+]+")

    class One {
        @JvmField var id = 0
        @JvmField var num = 0
        @JvmField var name: String = ""
        @JvmField var logo: String = ""
        @JvmField var why: String = ""
    }

    /** A channel's name without its quality: its copies have the same. Pure. */
    @JvmStatic
    fun copyKey(name: String?): String = Xtream.fold(name).replace(QUALITY, " ").replace(NOT_WORDS, " ").jtrim()

    /**
     * Which channels, in order, with why ("time", "history", "team"): the most watched first, then History's, with up to
     * TEAM_MOST of the teams' among them; `skip`ped ones out. Pure.
     */
    @JvmStatic
    fun pick(seconds: Map<Int, Int>, history: List<Int>, team: List<Int>, skip: Set<Int>): LinkedHashMap<Int, String> {
        val out = LinkedHashMap<Int, String>()
        val byTime = ArrayList(seconds.keys)
        Collections.sort(byTime) { a, b -> Integer.compare(seconds[b]!!, seconds[a]!!) }
        var teams = 0
        for (id in team) if (!skip.contains(id)) teams++
        val room = MOST - min(TEAM_MOST, teams)
        for (id in byTime) if (seconds[id]!! >= WATCHED && out.size < room && !skip.contains(id)) out[id] = "time"
        for (id in history) if (out.size < room && !skip.contains(id) && !out.containsKey(id)) out[id] = "history"
        var n = 0
        for (id in team) {
            if (n >= TEAM_MOST || out.size >= MOST) break
            if (skip.contains(id) || out.containsKey(id)) continue
            out[id] = "team"
            n++
        }
        return out
    }

    /** Background thread: it reads the list, the guide and what was watched. */
    @JvmStatic
    fun get(c: Context): MutableList<One> {
        val out = ArrayList<One>()
        if (!LiveOptions.suggestFavorites(c)) return out
        var l = Xtream.saved(c) ?: return out
        if (LiveProfiles.kids(c)) l = LiveProfiles.kidsOnly(c, l)
        val byId = HashMap<Int, Xtream.Channel>()
        val byEpg = HashMap<String, MutableList<Xtream.Channel>>()
        val away = LiveHide.away(c, l, true)
        for (ch in l.all()) {
            if (away.contains(ch.id)) continue
            byId[ch.id] = ch
            if (ch.epg == null || ch.epg.isEmpty()) continue
            val e = ch.epg.lowercase()
            var at = byEpg[e]
            if (at == null) {
                at = ArrayList()
                byEpg[e] = at
            }
            at.add(ch)
        }
        val skip = HashSet<Int>()
        val copies = HashSet<String>()
        for (f in Xtream.favorites(c)) {
            skip.add(f.id)
            copies.add(copyKey(f.name))
        }
        val seconds = HashMap<Int, Int>()
        for ((key, value) in LiveWatchTime.totals(c)) if (byId.containsKey(key)) seconds[key] = value
        val history = ArrayList<Int>()
        for (r in Xtream.recent(c)) if (byId.containsKey(r.id)) history.add(r.id)
        // One of each channel's copies: the one watched longest, else the latest in History.
        val order = ArrayList(seconds.keys)
        Collections.sort(order) { a, b -> Integer.compare(seconds[b]!!, seconds[a]!!) }
        order.addAll(history)
        val kept = HashSet<Int>()
        for (id in order) {
            if (kept.contains(id) || skip.contains(id)) continue
            if (LiveHealth.recent(c, id, 7 * 24 * 3600_000L) > 40 || !copies.add(copyKey(byId[id]!!.name))) skip.add(id)
            else kept.add(id)
        }
        val team = teams(c, byEpg, skip, copies, kept)
        for ((key, value) in pick(seconds, history, team, skip)) {
            val ch = byId[key]!!
            val o = One()
            o.id = ch.id
            o.num = ch.num
            o.name = ch.name
            o.logo = if (ch.logo == null) "" else ch.logo
            o.why = value
            if (value == "time") {
                val minutes = seconds[ch.id]!! / 60
                o.why = if (minutes >= 90) Math.round(minutes / 60f).toString() + " h this month" else "$minutes min this month"
            } else {
                o.why = if (value == "team") "Shows your team" else "Watched lately"
            }
            out.add(o)
        }
        return out
    }

    /** The channels that show the teams followed most in the next week's guide, the most matches first. */
    private fun teams(c: Context, byEpg: Map<String, List<Xtream.Channel>>, skip: Set<Int>, copies: MutableSet<String>, kept: Set<Int>): MutableList<Int> {
        val out = ArrayList<Int>()
        if (!LiveOptions.fullGuide(c)) return out
        val n = HashMap<Int, Int>()
        val at = HashMap<Int, Xtream.Channel>()
        val now = System.currentTimeMillis()
        try {
            for (term in LiveFollow.all(c)) {
                val found = LiveNames.find(c, LiveNames.of(c, Xtream.fold(term)), now, now + 7 * 24 * 3600_000L, 300)
                for (f in found) {
                    val chs = (if (f.epg == null) null else byEpg[f.epg!!.lowercase()]) ?: continue
                    val ch = chs[0]
                    val was = n[ch.id]
                    n[ch.id] = if (was == null) 1 else was + 1
                    at[ch.id] = ch
                }
            }
        } catch (e: RuntimeException) {
            AppLog.w("suggest: " + e.message)
        }
        val ids = ArrayList(n.keys)
        Collections.sort(ids) { a, b -> Integer.compare(n[b]!!, n[a]!!) }
        for (id in ids) {
            if (kept.contains(id) || skip.contains(id) || out.size >= TEAM_MOST || !copies.add(copyKey(at[id]!!.name))) continue
            out.add(id)
        }
        return out
    }
}
