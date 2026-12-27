package com.glasslauncher.tv.live

import android.content.Context
import java.util.Collections
import java.util.function.Predicate

/**
 * The channels of the categories hidden in the settings: left out of what Glassio picks by itself (match alerts, the home
 * screen's rows, suggestions) and, with Hide everywhere, of search, All channels and History too (a typed number and a
 * reminder or recording set by hand still find them). One that's also in a category shown, in a group of your own or a favorite isn't hidden.
 *
 * And the channels hidden one by one (OK held on them › Hide): out of everything there is, favorites and your own groups
 * too, whatever Hide everywhere says. They keep their places there for when they're shown again.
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
        val own = if (l == null) Collections.emptySet() else own(l, LiveOptions.hiddenChannels(c))
        if (l == null || hidden.isEmpty() && own.isEmpty() && !locked) return Collections.emptySet()
        val keep = HashSet<Int>()
        if (!hidden.isEmpty()) {
            for (f in Xtream.favorites(c)) keep(l, keep, f.id)
            for (g in LiveGroups.names(c)) if (!hidden.contains("group:$g")) for (id in LiveGroups.ids(c, g)) keep(l, keep, id)
        }
        val away = away(l.categories, Predicate { hidden.contains(it) }, keep)
        if (locked) away.addAll(away(l.categories, Predicate { id -> LiveOptions.isLockedAnyProcess(c, id) }, Collections.emptySet()))
        away.addAll(own)
        return away
    }

    /** The channels hidden one by one, as `l` shows them: a merged one by its own id, whichever of its sources `ids` has besides. Pure. */
    @JvmStatic
    fun own(l: Xtream.Lineup, ids: Set<Int>): Set<Int> {
        val out = HashSet<Int>()
        for (id in ids) {
            val at = l.find(id)
            if (at == null || ids.contains(at.id)) out.add(id)
        }
        return out
    }

    /** Takes channels `ids` out of `categories` (from the first, Favorites), and out with a provider's category or a group left empty by it. Pure. */
    @JvmStatic
    fun takeOut(categories: MutableList<Xtream.Category>, ids: Set<Int>, stays: Predicate<Xtream.Category>) {
        for (i in categories.size - 1 downTo 0) {
            val cg = categories[i]
            if (cg.channels.removeIf { ids.contains(it.id) } && cg.channels.isEmpty() && i > 1 && !stays.test(cg)) categories.removeAt(i)
        }
    }

    /** `ids`, hidden one by one, out of all of `l`; still found by id and by their numbers. Pure. */
    @JvmStatic
    fun out(l: Xtream.Lineup, ids: Set<Int>) {
        if (ids.isEmpty() || l.categories.size < 2) return
        if (l.everyone == null) l.everyone = ArrayList(l.categories[1].channels)
        l.away = HashSet(l.away).apply { addAll(ids) }
        takeOut(l.categories, ids) { false }
    }

    /** The favorites but those hidden one by one (they stay favorites, for when they're shown again). */
    @JvmStatic
    fun favorites(c: Context): MutableList<Xtream.Channel> {
        val out = Xtream.favorites(c)
        val ids = LiveOptions.hiddenChannels(c)
        if (ids.isNotEmpty()) out.removeIf { ids.contains(it.id) }
        return out
    }

    /** What's out of search, History and the home screen's rows: the channels hidden one by one, and with Hide everywhere the categories'. Background thread. */
    @JvmStatic
    fun everywhere(c: Context): Set<Int> = if (LiveOptions.hideEverywhere(c)) away(c) else LiveOptions.hiddenChannels(c)

    /** As the list shows it: a merged channel for one of its sources. */
    private fun keep(l: Xtream.Lineup, keep: MutableSet<Int>, id: Int) {
        val ch = l.find(id)
        keep.add(if (ch == null) id else ch.id)
    }

    /**
     * `l` with the hidden categories' channels out of All channels (Hide everywhere; the categories as they were), and
     * those hidden one by one out of it all. Finding by id stays.
     */
    @JvmStatic
    fun apply(c: Context, l: Xtream.Lineup?): Xtream.Lineup? {
        if (l != null) {
            if (LiveOptions.hideEverywhere(c)) apply(l, away(c, l, false))
            out(l, own(l, LiveOptions.hiddenChannels(c)))
        }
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

    /** `list` (the channels watched lately) without the hidden ones. Background thread. */
    @JvmStatic
    fun shown(c: Context, list: List<Xtream.Channel>): List<Xtream.Channel> {
        val away = everywhere(c)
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
        return (Xtream.lineupStamp(c) * 31 + LiveOptions.hidden(c).hashCode() + LiveOptions.hiddenChannels(c).hashCode() * 43 + (if (LiveOptions.hideEverywhere(c)) 1 else 0)) * 31 * 31 + Xtream.favoritesStamp(c) * 31 + LiveGroups.stamp(c) + LiveChannelEdits.stamp(c) * 41 +
            (if (LiveProfiles.kids(c)) 1_000_003L + LiveFamily.channelsStamp(c) * 37 else 0L)       // a Kids profile's own channels
    }

    /** Those hidden of the saved list, kept while nothing changes. Background thread: it reads the list. */
    @JvmStatic
    fun away(c: Context): MutableSet<Int> {
        synchronized(this) {
            if (LiveOptions.hidden(c).isEmpty() && LiveOptions.hiddenChannels(c).isEmpty()) return Collections.emptySet()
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
