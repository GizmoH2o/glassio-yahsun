package com.glasslauncher.tv.live

import android.content.Context
import android.media.MediaCodecList
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.text.Normalizer
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.function.Predicate
import java.util.regex.Pattern

/**
 * Similar channels as one: in a category, "BBC One", "BBC One HD", "UK: BBC One FHD" and "BBC One HEVC" are the same
 * channel in other qualities, so Live TV shows one BBC One with those as its sources, the best picture first (the same
 * name in another category is another feed, and stays apart). What plays is the best
 * the connection carries (its speed, measured while watching, is kept in a small file); catch-up and the guide come
 * from the source that has them. A real difference stays apart ("BBC One London", "ITV +1"), and so does a channel the
 * person keeps separate.
 */
internal object LiveMerge {
    /**
     * Another copy of `ch` to try when it won't play: the first with its guide channel, not tried and not locked. A
     * guide channel is the same programme, unlike a same-sounding name. Null when there's none. Pure.
     */
    @JvmStatic
    fun copyOf(all: Iterable<Xtream.Channel>, ch: Xtream.Channel, tried: Set<Int>, locked: Predicate<Xtream.Channel>): Xtream.Channel? {
        if (ch.epg == null || ch.epg!!.isEmpty()) return null
        for (o in all) {
            if (o === ch || o.id == ch.id || tried.contains(o.id) || !ch.epg.equals(o.epg, ignoreCase = true)) continue
            if (!locked.test(o)) return o
        }
        return null
    }

    /** The picture's tiers: 4 (4K) to 1 (SD); a channel without a tag counts as HD. */
    const val SD = 1
    const val HD = 2
    const val FHD = 3
    const val UHD = 4

    /** What a source needs (kbit/s) by tier; HEVC about 60% of that. */
    private val NEED = intArrayOf(0, 2500, 5000, 8000, 20000)

    // The tags that tell a quality or a codec, not the channel (as the key's words).
    private val TAGS: Set<String> = HashSet(listOf(
        "4k", "8k", "uhd", "fhd", "hd", "sd", "hevc", "h265", "h264", "x265", "x264", "avc",
        "2160p", "2160", "qhd", "1440p", "1440", "1080p", "1080i", "1080", "720p", "720", "576p", "576i", "576", "480p", "480",
        "50fps", "60fps", "fps", "hdr", "raw", "hq", "lq", "hb", "lb", "lbw", "backup", "bk"))

    // A country code before the name: "UK: ", "UK | ", "|UK| ", "[UK] ", "UK - ".
    private val PREFIX = Pattern.compile("^\\s*[|\\[(]?\\s*([A-Za-z]{2,3})\\s*[|\\]):\\-]\\s*(?=\\S)")
    // The same tags in a name as it shows ("BBC One HD (1080p)" → "BBC One").
    private val SHOWN_TAGS = Pattern.compile(
        "(?i)(?<![\\p{L}\\p{N}])(4k|8k|uhd|fhd|full ?hd|hd|sd|hevc|h\\.?26[45]|x26[45]|avc|qhd|(?:2160|1440|1080|720|576|480)[pi]?" +
                "|[56]0 ?fps|hdr|raw|hq|lq|hb|lb|backup)(?![\\p{L}\\p{N}])")
    private val EMPTY_BRACKETS = Pattern.compile("[(\\[{]\\s*[)\\]}]")
    private val LOOSE_ENDS = Pattern.compile("^[\\s:\\-·]+|[\\s|:\\-·]+$")

    /** A name read apart: the country code (or ""), the rest as compared, its tier and whether it's HEVC. */
    private class Name {
        var prefix = ""
        var rest = ""
        var quality = HD
        var hevc = false
    }

    private fun read(name: String?): Name {
        val n = Name()
        var s = name ?: ""
        var ascii = true
        var i = 0
        while (i < s.length && ascii) ascii = s[i++].code < 128
        // Superscript tags (ᴴᴰ, ᵁᴴᴰ) are letters again, accents go.
        if (!ascii) s = Normalizer.normalize(s, Normalizer.Form.NFKD).replace(Regex("\\p{M}+"), "")
        val m = PREFIX.matcher(s)
        var body = s
        if (m.lookingAt()) {
            n.prefix = m.group(1)!!.lowercase(Locale.ROOT)
            body = s.substring(m.end())
        }
        n.rest = words(body, n)
        if (n.rest.isEmpty() && !n.prefix.isEmpty()) {     // "TVJ - HD": that was the name, not a country
            n.prefix = ""
            n.rest = words(s, n)
        }
        return n
    }

    /** The words that name the channel, lowercase ("+" kept: "ITV +1" isn't ITV); the tags set the tier on `n`. */
    private fun words(s: String, n: Name): String {
        val out = StringBuilder(s.length)
        var max = 0
        var hevc = false
        var last = ""
        var i = 0
        val len = s.length
        while (i < len) {
            while (i < len && !word(s[i])) i++
            val start = i
            while (i < len && word(s[i])) i++
            if (start == i) break
            val w = s.substring(start, i).lowercase(Locale.ROOT)
            val q = tier(w, last)
            if (w == "hevc" || w == "h265" || w == "x265" || w == "265" && last == "h") hevc = true
            val tag = TAGS.contains(w) || (w == "265" || w == "264") && last == "h" || w == "hd" && last == "full"
            if (tag) {
                // "H 265", "Full HD": the word before was part of the tag
                if ((last == "h" || last == "full") && out.length >= last.length &&
                    out.substring(out.length - last.length) == last) {
                    out.setLength(Math.max(0, out.length - last.length - 1))
                }
                max = Math.max(max, q)
            } else {
                if (out.length > 0) out.append(' ')
                out.append(w)
            }
            last = w
        }
        n.quality = if (max > 0) max else HD
        n.hevc = hevc
        return out.toString()
    }

    private fun word(c: Char): Boolean {
        return Character.isLetterOrDigit(c) || c == '+'
    }

    private fun tier(w: String, last: String): Int {
        return when (w) {
            "4k", "8k", "uhd", "2160p", "2160" -> UHD
            "fhd", "qhd", "1440p", "1440", "1080p", "1080i", "1080" -> FHD
            "hd" -> if (last == "full") FHD else HD
            "720p", "720", "hq" -> HD
            "sd", "576p", "576i", "576", "480p", "480", "lq", "lbw" -> SD
            else -> 0
        }
    }

    /** The name as it shows, without its quality tags ("UK: BBC One FHD" → "UK: BBC One"). */
    private fun shown(name: String): String {
        var s = Normalizer.normalize(name, Normalizer.Form.NFKC)
        s = SHOWN_TAGS.matcher(s).replaceAll(" ")
        s = EMPTY_BRACKETS.matcher(s).replaceAll(" ")
        s = s.replace(Regex("\\s{2,}"), " ")
        s = LOOSE_ENDS.matcher(s).replaceAll("")
        return if (s.isEmpty()) name else s
    }

    /** In `separate`: an SD channel takes the HD copy of itself from another category. */
    const val TWINS = "\u0000hd-twins"

    /** The name as compared, without its country and quality tags. Pure. */
    @JvmStatic
    fun nameKey(name: String?): String {
        return read(name).rest
    }

    /**
     * The better copies of SD channel `ch` in other categories, among the channels of its name: only those with its
     * own guide channel, the proof they're the same programme. Pure.
     */
    @JvmStatic
    fun hdTwins(ch: Xtream.Channel, sameName: List<Xtream.Channel>): MutableList<Xtream.Channel> {
        val out = ArrayList<Xtream.Channel>()
        if (ch.quality != SD || ch.epg == null || ch.epg!!.isEmpty()) return out
        for (o in sameName) {
            if (o !== ch && o.quality > SD && ch.epg.equals(o.epg, ignoreCase = true) && ch.category.toString() != o.category) out.add(o)
        }
        return out
    }

    private var hevcDecoder: Boolean? = null

    /** Whether the TV decodes HEVC (then HEVC sources come first in a tier: the same picture for less). */
    @JvmStatic
    fun hevcOk(): Boolean {
        synchronized(this) {
            if (hevcDecoder == null) {
                var ok = false
                try {
                    for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
                        if (info.isEncoder) continue
                        for (type in info.supportedTypes) ok = ok or type.equals("video/hevc", ignoreCase = true)
                    }
                } catch (ignored: RuntimeException) {
                }
                hevcDecoder = ok
            }
            return hevcDecoder!!
        }
    }

    /**
     * Merges the lineup's similar channels within each of the provider's categories (All channels and the category
     * show one for each), unless their group is in `separate` (kept apart: its channels then carry the group, to be
     * merged again). Returns every provider channel's id to the channel that shows it.
     */
    @JvmStatic
    fun apply(l: Xtream.Lineup, separate: Set<String>): MutableMap<Int, Xtream.Channel> {
        val every = l.all()
        val owner = HashMap<Int, Xtream.Channel>()
        val prefixOf = HashMap<Xtream.Channel, String>()
        // Each name read once (nameKey's reading, kept): read three times, it was most of the merge's time.
        val restOf = IdentityHashMap<Xtream.Channel, String>()
        val byRest = LinkedHashMap<String, MutableList<Xtream.Channel>>()
        for (ch in every) {
            owner[ch.id] = ch
            val n = read(ch.name)
            ch.quality = n.quality
            ch.hevc = n.hevc
            if (n.rest.isEmpty()) continue
            prefixOf[ch] = n.prefix
            restOf[ch] = n.rest
            // Only within the provider's category: the same name in another category is another feed.
            val key = ch.category + "/" + n.rest
            var g = byRest[key]
            if (g == null) {
                g = ArrayList()
                byRest[key] = g
            }
            g.add(ch)
        }
        // An SD channel's HD copies from other categories join its group, and stay where they are too.
        // Each group's own: a visitor here still belongs to its group in its own category.
        val visitors = IdentityHashMap<List<Xtream.Channel>, MutableSet<Xtream.Channel>>()
        if (separate.contains(TWINS)) {
            val byName = HashMap<String, MutableList<Xtream.Channel>>()
            for (ch in prefixOf.keys) {
                val k = restOf[ch]!!
                var same = byName[k]
                if (same == null) {
                    same = ArrayList()
                    byName[k] = same
                }
                same.add(ch)
            }
            for (list in byRest.values) {
                for (ch in ArrayList(list)) {
                    for (o in hdTwins(ch, byName[restOf[ch]!!]!!)) {
                        if (!list.contains(o)) {
                            list.add(o)
                            var here = visitors[list]
                            if (here == null) {
                                here = HashSet()
                                visitors[list] = here
                            }
                            here.add(o)
                        }
                    }
                }
            }
        }
        val hevc = hevcOk()
        val shownAs = HashMap<Xtream.Channel, Xtream.Channel>()
        var merged = 0
        var sources = 0
        val some = StringBuilder()
        for ((key1, list) in byRest) {
            if (list.size < 2) continue
            val visiting: Set<Xtream.Channel> = if (visitors.containsKey(list)) visitors[list]!! else HashSet()
            // Two countries' channels of the same name stay apart ("US: Fox", "UK: Fox"); those without a code go with the first.
            val byPrefix = LinkedHashMap<String, MutableList<Xtream.Channel>>()
            for (ch in list) {
                val p = prefixOf[ch]!!
                if (!p.isEmpty() && !byPrefix.containsKey(p)) byPrefix[p] = ArrayList()
            }
            if (byPrefix.size <= 1) {
                byPrefix.clear()
                byPrefix[""] = list
            } else {
                val first = byPrefix.keys.iterator().next()
                for (ch in list) {
                    val p = prefixOf[ch]!!
                    byPrefix[if (p.isEmpty()) first else p]!!.add(ch)
                }
            }
            for ((gKey, members) in byPrefix) {
                if (members.size < 2) continue
                val group = if (gKey.isEmpty()) key1 else "$gKey:$key1"
                if (separate.contains(group)) {
                    for (ch in members) ch.group = group
                    continue
                }
                var own = false
                for (ch in members) own = own or !visiting.contains(ch)
                if (!own) continue
                val lead = lead(members, group, hevc, visiting)
                for (ch in members) {
                    if (visiting.contains(ch)) continue        // it stays in its own category, as itself
                    shownAs[ch] = lead
                    owner[ch.id] = lead
                }
                if (merged++ < 6) some.append(if (some.length == 0) "" else ", ").append(lead.name).append(" (").append(members.size).append(')')
                sources += members.size
            }
        }
        if (merged == 0) return owner
        // Each list with the merged channel where its first source was, once.
        for (i in 1 until l.categories.size) {
            val list = l.categories[i].channels
            val out = ArrayList<Xtream.Channel>(list.size)
            val seen = HashSet<Xtream.Channel>()
            for (ch in list) {
                val s = shownAs[ch]
                if (s == null) out.add(ch)
                else if (seen.add(s)) out.add(s)
            }
            list.clear()
            list.addAll(out)
        }
        AppLog.w("live: " + sources + " channels merged into " + merged + ": " + some + (if (hevc) "" else "; no HEVC decoder"))
        return owner
    }

    /** The merged channel: its sources best first; its id, catch-up and guide from the source with the most catch-up. */
    private fun lead(members: List<Xtream.Channel>, group: String, hevc: Boolean, visiting: Set<Xtream.Channel>): Xtream.Channel {
        val src = ArrayList(members)
        Collections.sort(src) { a, b -> Integer.compare(rank(b, hevc), rank(a, hevc)) }   // stable: the provider's order after
        var anchor: Xtream.Channel? = null
        var shortest = members[0]
        // Its id is one of its own: a visitor's belongs to that channel, in its category.
        for (s in src) if (!visiting.contains(s) && (anchor == null || s.archive > anchor.archive)) anchor = s
        for (s in members) if (s.name!!.length < shortest.name!!.length) shortest = s
        anchor!!
        val lead = Xtream.Channel()
        lead.id = anchor.id
        lead.num = members[0].num
        lead.name = shown(shortest.name!!)
        lead.key = Xtream.fold(lead.name)
        lead.archive = anchor.archive
        lead.category = members[0].category
        lead.url = anchor.url
        lead.catchupMode = anchor.catchupMode
        lead.catchupSource = anchor.catchupSource
        lead.logo = anchor.logo
        for (s in src) if (lead.logo == null || lead.logo!!.isEmpty()) lead.logo = s.logo
        lead.epg = anchor.epg
        for (s in src) if (lead.epg == null || lead.epg!!.isEmpty()) lead.epg = s.epg
        lead.quality = src[0].quality
        lead.hevc = src[0].hevc
        lead.group = group
        lead.sources = src
        return lead
    }

    /** Better first: the tier, then HEVC when the TV decodes it (else HEVC last). */
    private fun rank(s: Xtream.Channel, hevc: Boolean): Int {
        val h = isHevc(s)
        return tier(s) * 4 + (if (h) (if (hevc) 1 else -8) else 0)
    }

    /** A source's tier: from its picture once it played (many providers don't tag the names), else from its name. */

    @JvmStatic
    fun tier(s: Xtream.Channel): Int {
        val seen = seen(s.id)
        if (seen <= 0) return s.quality
        val h = seen / 10
        return if (h >= 1800) UHD else if (h >= 1000) FHD else if (h >= 700) HD else SD
    }

    private fun isHevc(s: Xtream.Channel): Boolean {
        val seen = seen(s.id)
        return if (seen > 0) seen % 10 == 1 else s.hevc
    }

    /** What a source needs from the connection, kbit/s. */
    @JvmStatic
    fun need(s: Xtream.Channel): Int {
        val n = NEED[Math.max(SD, Math.min(UHD, tier(s)))]
        return if (isHevc(s)) n * 6 / 10 else n
    }

    /** "1080p · HEVC" (as it played), or "FHD" (from the name, not played yet): on the Source button and its list. */
    @JvmStatic
    fun label(s: Xtream.Channel): String {
        val seen = seen(s.id)
        val t = if (seen > 0) (if (seen / 10 >= 1800) "4K" else (seen / 10).toString() + "p") else short_(s)
        return if (isHevc(s)) "$t · HEVC" else t
    }

    /** The tier in a few letters (the Source button): 4K, FHD, HD, SD. */
    @JvmStatic
    fun short_(s: Xtream.Channel): String {
        val t = tier(s)
        return if (t == UHD) "4K" else if (t == FHD) "FHD" else if (t == SD) "SD" else "HD"
    }

    /** The best first, by what's known now (what played may have changed the order since the list was made). */
    private fun ranked(ch: Xtream.Channel): MutableList<Xtream.Channel> {
        val out = ArrayList(ch.sources)
        val hevc = hevcOk()
        Collections.sort(out) { a, b -> Integer.compare(rank(b, hevc), rank(a, hevc)) }
        return out
    }

    /**
     * The source of `ch` to play: the best one the connection carries (all of them while its speed isn't known yet),
     * else the lightest; on a past program only those with catch-up. Not those in `skip` (they failed); null when none
     * is left. A channel on its own plays itself.
     */
    @JvmStatic
    fun pick(c: Context, ch: Xtream.Channel, past: Boolean, skip: Set<Int>): Xtream.Channel? {
        if (ch.sources == null) return if (skip.contains(ch.id)) null else ch
        seen(c)
        val speed = speed(c)
        var best: Xtream.Channel? = null
        var light: Xtream.Channel? = null
        for (s in ranked(ch)) {
            if (skip.contains(s.id) || past && s.archive <= 0) continue
            if (light == null || need(s) < need(light)) light = s
            if (best == null && (speed <= 0 || need(s) <= speed * 8 / 10)) best = s
        }
        return best ?: light
    }

    /** The source after `now` that needs less from the connection (stalls step down to it), or null. */
    @JvmStatic
    fun lighter(ch: Xtream.Channel, now: Xtream.Channel?, past: Boolean, skip: Set<Int>): Xtream.Channel? {
        if (ch.sources == null || now == null) return null
        var out: Xtream.Channel? = null
        for (s in ranked(ch)) {
            if (s.id == now.id || skip.contains(s.id) || past && s.archive <= 0 || need(s) >= need(now)) continue
            if (out == null || need(s) > need(out)) out = s     // the best of the lighter ones
        }
        return out
    }

    /** The sources in the Source list: the best first, as known now. */
    @JvmStatic
    fun inOrder(ch: Xtream.Channel): MutableList<Xtream.Channel>? {
        return if (ch.sources == null) null else ranked(ch)
    }

    // MARK: - What each source really is (its picture's height and codec once it played)

    private var seen: MutableMap<Int, Int>? = null

    /** height * 10 + (1 when HEVC), 0 when not played yet. */
    private fun seen(id: Int): Int {
        synchronized(this) {
            val seen = seen ?: return 0
            val v = seen[id]
            return v ?: 0
        }
    }

    /** Reads what's known (once per process). */
    private fun seen(c: Context) {
        synchronized(this) {
            if (seen != null) return
            val map = HashMap<Int, Int>()
            seen = map
            val f = seenFile(c)
            if (!f.exists()) return
            try {
                FileInputStream(f).use { input ->
                    val o = JSONObject(Xtream.read(input))
                    val it = o.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        map[Integer.parseInt(k)] = o.optInt(k)
                    }
                }
            } catch (ignored: IOException) {
            } catch (ignored: JSONException) {
            } catch (ignored: NumberFormatException) {
            }
        }
    }

    /** Source `id` played at `height` lines (HEVC or not): kept, and the order follows. */
    @JvmStatic
    fun played(c: Context, id: Int, height: Int, hevc: Boolean) {
        synchronized(this) {
            if (height <= 0) return
            seen(c)
            val seen = seen!!
            val v = height * 10 + (if (hevc) 1 else 0)
            val was = seen.put(id, v)
            if (was != null && was == v) return
            val o = JSONObject()
            try {
                for ((key, value) in seen) o.put(key.toString(), value)
            } catch (ignored: JSONException) {
            }
            val text = o.toString()
            val app = c.applicationContext
            Thread {
                try {
                    Xtream.write(seenFile(app), text)
                } catch (ignored: IOException) {
                }
            }.start()
        }
    }

    // MARK: - The resolution badge (4K, 2K, FHD, HD, SD at a logo's corner)

    @JvmField
    val BADGES = arrayOf("", "SD", "HD", "FHD", "2K", "4K")

    /** The badge's level from a picture `lines` tall: 5 (4K) to 1 (SD); 0 unknown. Pure. */
    @JvmStatic
    fun heightBadge(lines: Int): Int {
        return if (lines <= 0) 0 else if (lines >= 1800) 5 else if (lines >= 1300) 4 else if (lines >= 1000) 3 else if (lines >= 700) 2 else 1
    }

    /** The badge's level from a name's tags ("UK: Sky Sports UHD" 5, "BBC One FHD" 3); 0 when it has none. Pure. */
    @JvmStatic
    fun nameBadge(name: String?): Int {
        if (name == null || name.isEmpty()) return 0
        var s: String = name
        for (i in 0 until s.length) {
            if (s[i].code >= 128) {
                s = Normalizer.normalize(s, Normalizer.Form.NFKD)
                break
            }
        }
        s = s.lowercase(Locale.ROOT)
        var best = 0
        var last = ""
        for (w in s.jsplit("[^\\p{L}\\p{N}]+")) {
            if (w.isEmpty()) continue
            val q = when (w) {
                "4k", "8k", "uhd", "2160p", "2160" -> 5
                "2k", "qhd", "1440p", "1440" -> 4
                "fhd", "1080p", "1080i", "1080" -> 3
                "hd" -> if (last == "full") 3 else 2
                "720p", "720" -> 2
                "sd", "576p", "576i", "576", "480p", "480" -> 1
                else -> 0
            }
            best = Math.max(best, q)
            last = w
        }
        return best
    }

    /** One source's level: as it played, else as its name says (kept on the channel, read once). */
    private fun badgeOf(s: Xtream.Channel): Int {
        val seen = seen(s.id)
        if (seen > 0) return heightBadge(seen / 10)
        if (s.badge < 0) s.badge = nameBadge(s.name)
        return s.badge
    }

    /**
     * The badge on channel `ch`'s logo: its resolution as it played (else as its name says); a merged channel's, the
     * highest of its sources. "" when it isn't known (no tag, never played) or for a rule's row.
     */
    @JvmStatic
    fun badge(c: Context?, ch: Xtream.Channel?): String {
        if (ch == null || ch.smart) return ""
        if (c != null) seen(c)
        var best = 0
        if (ch.sources == null) best = badgeOf(ch)
        else for (s in ch.sources) best = Math.max(best, badgeOf(s))
        return BADGES[best]
    }

    // MARK: - The version picked for each channel

    private var preferred: MutableMap<String, Int>? = null

    private fun keyOf(ch: Xtream.Channel): String {
        return if (ch.group != null) "g:" + ch.group else "c:" + ch.id
    }

    /** The source the person picked for channel `ch` (its SD, HD or FHD version), kept for next time; -1 for none. */
    @JvmStatic
    fun preferred(c: Context, ch: Xtream.Channel?): Int {
        synchronized(this) {
            if (ch == null || ch.sources == null) return -1
            if (preferred == null) {
                val map = HashMap<String, Int>()
                preferred = map
                val f = preferredFile(c)
                if (f.exists()) {
                    try {
                        FileInputStream(f).use { input ->
                            val o = JSONObject(Xtream.read(input))
                            val it = o.keys()
                            while (it.hasNext()) {
                                val k = it.next()
                                map[k] = o.optInt(k)
                            }
                        }
                    } catch (ignored: IOException) {
                    } catch (ignored: JSONException) {
                    }
                }
            }
            val id = preferred!![keyOf(ch)] ?: return -1
            for (s in ch.sources) if (s.id == id) return id
            return -1      // that version is gone from the list
        }
    }

    /** Remembers source `id` for channel `ch` (-1: Automatic again). */
    @JvmStatic
    fun prefer(c: Context, ch: Xtream.Channel?, id: Int) {
        synchronized(this) {
            if (ch == null || ch.sources == null) return
            preferred(c, ch)       // read first
            val preferred = preferred!!
            if (id < 0) preferred.remove(keyOf(ch))
            else preferred[keyOf(ch)] = id
            val o = JSONObject()
            try {
                for ((key, value) in preferred) o.put(key, value)
            } catch (ignored: JSONException) {
            }
            val text = o.toString()
            val app = c.applicationContext
            Thread {
                try {
                    Xtream.write(preferredFile(app), text)
                } catch (ignored: IOException) {
                }
            }.start()
        }
    }

    private fun preferredFile(c: Context): File {
        return File(c.applicationContext.filesDir, "live-preferred.json")
    }

    private fun seenFile(c: Context): File {
        return File(c.applicationContext.filesDir, "live-sources.json")
    }

    // MARK: - The connection's speed

    private var speedKbps = -1

    /** Another playlist: what's known is read again (its own files). */
    @JvmStatic
    fun forget() {
        synchronized(this) {
            preferred = null       // another playlist: its own picks
            seen = null
            speedKbps = -1
        }
    }

    /** The connection's speed as last measured, kbit/s (0: not yet). Read once per process. */
    @JvmStatic
    fun speed(c: Context): Int {
        synchronized(this) {
            if (speedKbps < 0) {
                speedKbps = 0
                val f = speedFile(c)
                if (f.exists()) {
                    try {
                        FileInputStream(f).use { input -> speedKbps = Math.max(0, Integer.parseInt(Xtream.read(input).jtrim())) }
                    } catch (ignored: IOException) {
                    } catch (ignored: NumberFormatException) {
                    }
                }
            }
            return speedKbps
        }
    }

    /** A fast transfer seen (a stream's first burst, a past program downloading): the speed goes up toward it. */
    @JvmStatic
    fun measured(c: Context, kbps: Int) {
        synchronized(this) {
            val now = speed(c)
            if (kbps <= now) return     // a live stream comes at its own pace: a slower sample says nothing
            save(c, if (now <= 0) kbps else (now * 7 + kbps * 3) / 10)
        }
    }

    /** It stalled at `kbps`: the speed is below that. */
    @JvmStatic
    fun slower(c: Context, kbps: Int) {
        synchronized(this) {
            val now = speed(c)
            if (now <= 0 || now > kbps) save(c, kbps)
        }
    }

    private fun save(c: Context, kbps: Int) {
        speedKbps = kbps
        val app = c.applicationContext
        Thread {
            try {
                Xtream.write(speedFile(app), kbps.toString())
            } catch (ignored: IOException) {
            }
        }.start()
    }

    private fun speedFile(c: Context): File {
        return File(c.applicationContext.filesDir, "live-speed.txt")
    }
}
