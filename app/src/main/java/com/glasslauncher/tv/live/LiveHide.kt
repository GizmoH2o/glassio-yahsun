package com.glasslauncher.tv.live

import android.content.Context
import java.util.Collections
import java.util.function.Predicate

/**
 * The channels of the categories hidden in the settings: left out of what Glassio picks by itself (match alerts, the home
 * screen's rows, suggestions) and, with Hide everywhere, of search, All channels and History too (a typed number and a
 * reminder or recording set by hand still find them). One that's also in a category shown, in a group of your own or a favorite isn't hidden.
 */
internal object LiveHide {
    /** The channels only in categories `out` says: favorites (the first one) and All channels don't count. Pure. */
    @JvmStatic
    fun away(categories: List<Xtream.Category>, out: Predicate<String>, keep: Set<Int>): MutableSet<Int> {
        val away = HashSet<Int>()
        val shown = HashSet<Int>(keep)
        for (i in 2 until categories.size) {
            val cg = categories[i]
            val into = if (out.test(cg.id!!)) away else shown
            for (ch in cg.channels) into.add(ch.id)
        }
        away.removeAll(shown)
        return away
    }

    /** Those of `l`; `locked`: the ones behind the PIN too. */
    @JvmStatic
    fun away(c: Context, l: Xtream.Lineup?, locked: Boolean): MutableSet<Int> {
        val hidden = LiveOptions.hidden(c)
        if (l == null || hidden.isEmpty() && !locked) return Collections.emptySet()
        val keep = HashSet<Int>()
        if (!hidden.isEmpty()) {
            for (f in Xtream.favorites(c)) keep(l, keep, f.id)
            for (g in LiveGroups.names(c)) if (!hidden.contains("group:$g")) for (id in LiveGroups.ids(c, g)) keep(l, keep, id)
        }
        val away = away(l.categories, Predicate { hidden.contains(it) }, keep)
        if (locked) away.addAll(away(l.categories, Predicate { id -> LiveOptions.isLockedAnyProcess(c, id) }, Collections.emptySet()))
        return away
    }

    /** As the list shows it: a merged channel for one of its sources. */
    private fun keep(l: Xtream.Lineup, keep: MutableSet<Int>, id: Int) {
        val ch = l.find(id)
        keep.add(if (ch == null) id else ch.id)
    }

    /** `l` with the hidden channels out of All channels (Hide everywhere); its categories, and finding by id, as they were. */
    @JvmStatic
    fun apply(c: Context, l: Xtream.Lineup?): Xtream.Lineup? {
        if (l != null && LiveOptions.hideEverywhere(c)) apply(l, away(c, l, false))
        return l
    }

    /** Pure. */
    @JvmStatic
    fun apply(l: Xtream.Lineup, away: Set<Int>) {
        if (away.isEmpty() || l.categories.size < 2) return
        val all = l.categories[1]
        l.everyone = ArrayList(all.channels)
        l.away = away
        all.channels.removeIf { ch -> away.contains(ch.id) }
    }

    /** `list` (the channels watched lately) without the hidden ones, with Hide everywhere. Background thread. */
    @JvmStatic
    fun shown(c: Context, list: List<Xtream.Channel>): List<Xtream.Channel> {
        val away: Set<Int> = if (LiveOptions.hideEverywhere(c)) away(c) else Collections.emptySet()
        if (away.isEmpty()) return list
        val out = ArrayList<Xtream.Channel>()
        for (ch in list) if (!away.contains(ch.id)) out.add(ch)
        return out
    }

    private var known: MutableSet<Int>? = null
    private var knownFor = 0L

    /** What it changes with. */
    @JvmStatic
    fun stamp(c: Context): Long {
        return (Xtream.lineupStamp(c) * 31 + LiveOptions.hidden(c).hashCode() + (if (LiveOptions.hideEverywhere(c)) 1 else 0)) * 31 * 31 + Xtream.favoritesStamp(c) * 31 + LiveGroups.stamp(c) + LiveChannelEdits.stamp(c) * 41 +
            (if (LiveProfiles.kids(c)) 1_000_003L + LiveFamily.channelsStamp(c) * 37 else 0L)       // a Kids profile's own channels
    }

    /** Those hidden of the saved list, kept while nothing changes. Background thread: it reads the list. */
    @JvmStatic
    fun away(c: Context): MutableSet<Int> {
        synchronized(this) {
            if (LiveOptions.hidden(c).isEmpty()) return Collections.emptySet()
            val now = stamp(c)
            if (known == null || knownFor != now) {
                val l = Xtream.saved(c) ?: return Collections.emptySet()
                known = away(c, l, false)
                knownFor = now
            }
            return known!!
        }
    }
}
