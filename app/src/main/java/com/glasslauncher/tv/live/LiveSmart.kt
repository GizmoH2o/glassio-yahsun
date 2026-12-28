package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Collections
import kotlin.math.max

/**
 * Smart channels: rows of the guide made from a rule (the teams you follow, new episodes tonight, your own words) rather
 * than one channel. Each show in the row says which real channel has it ([Xtream.Program.via]): OK there tunes to
 * that channel, so nothing is ever played from the rule itself.
 */
internal object LiveSmart {
    /** The presets' numbers; your own rules come after them. */
    const val FOLLOWING = 1
    const val NEW = 2
    private const val FIRST_ID = -1000
    /** How far ahead a row looks, and how many channels the new-episodes rule reads. */
    private const val AHEAD = 24 * 3600_000L
    private const val NEW_CHANNELS = 40
    private const val FOUND_MAX = 400
    /** Longer than this, an entry is a channel's filler rather than a show. */
    private const val BLOCK = 6 * 3600_000L

    /** A rule of your own: what it's called, which is also what it looks for. */
    class Rule {
        @JvmField var id = 0
        @JvmField var name: String = ""
    }

    @JvmStatic
    fun idOf(rule: Int): Int = FIRST_ID - rule

    @JvmStatic
    fun ruleOf(id: Int): Int = FIRST_ID - id

    /** `words` folded, as the guide's titles are searched; empty for none. */
    @JvmStatic
    fun words(words: String?): Array<String> {
        val folded = Xtream.fold(words).jtrim()
        return if (folded.isEmpty()) arrayOf() else folded.jsplit("\\s+")
    }

    // MARK: - The rules

    @JvmStatic
    fun addRule(rules: List<Rule>, name: String): MutableList<Rule> {
        val out = ArrayList(rules)
        val wanted = Xtream.fold(name).jtrim()
        if (wanted.isEmpty()) return out
        var id = NEW
        for (r in rules) {
            if (Xtream.fold(r.name).jtrim() == wanted) return out
            id = max(id, r.id)
        }
        val r = Rule()
        r.id = id + 1
        r.name = name.jtrim()
        out.add(r)
        return out
    }

    @JvmStatic
    fun removeRule(rules: List<Rule>, id: Int): MutableList<Rule> {
        val out = ArrayList<Rule>()
        for (r in rules) if (r.id != id) out.add(r)
        return out
    }

    @JvmStatic
    fun write(rules: List<Rule>): String {
        val a = JSONArray()
        try {
            for (r in rules) a.put(JSONObject().put("id", r.id).put("name", r.name))
        } catch (ignored: JSONException) {
        }
        return a.toString()
    }

    @JvmStatic
    fun parse(json: String?): MutableList<Rule> {
        val out = ArrayList<Rule>()
        try {
            val a = JSONArray(json)
            for (i in 0 until a.length()) {
                val r = Rule()
                r.id = a.getJSONObject(i).getInt("id")
                r.name = a.getJSONObject(i).getString("name")
                out.add(r)
            }
        } catch (ignored: JSONException) {
        }
        return out
    }

    @JvmStatic
    fun rules(c: Context): MutableList<Rule> = parse(LiveOptions.smartRules(c))

    @JvmStatic
    fun add(c: Context, name: String) {
        LiveOptions.setSmartRules(c, write(addRule(rules(c), name)))
    }

    @JvmStatic
    fun remove(c: Context, rule: Int) {
        LiveOptions.setSmartRules(c, write(removeRule(rules(c), rule)))
    }

    // MARK: - The rows

    private fun row(rule: Int, name: String?): Xtream.Channel {
        val ch = Xtream.Channel()
        ch.id = idOf(rule)
        ch.name = name
        ch.key = Xtream.fold(name)
        ch.epg = ""
        ch.logo = ch.epg
        ch.category = "smart"
        ch.smart = true
        return ch
    }

    /** The rows there are; none with Smart channels off, on a Kids profile, or without the full guide they read. */
    @JvmStatic
    fun channels(c: Context): MutableList<Xtream.Channel> {
        val out = ArrayList<Xtream.Channel>()
        if (!LiveOptions.smartChannels(c) || !LiveOptions.fullGuide(c) || LiveProfiles.kids(c)) return out
        if (LiveOptions.smartFollowing(c)) out.add(row(FOLLOWING, Ui.tr("Ao vivo dos times que você segue", "Live from teams you follow")))
        if (LiveOptions.smartNew(c)) out.add(row(NEW, Ui.tr("Episódios novos hoje", "New episodes tonight")))
        for (r in rules(c)) out.add(row(r.id, r.name))
        return out
    }

    /** What the row shows from now on. Blocking: it reads the guide. */
    @JvmStatic
    fun schedule(c: Context, smart: Xtream.Channel): MutableList<Xtream.Program> {
        val now = System.currentTimeMillis()
        val rule = ruleOf(smart.id)
        val found = ArrayList<Xtream.Program>()
        if (rule == FOLLOWING) {
            for (o in LiveHome.airings(c, LiveFollow.all(c), now, AHEAD, FOUND_MAX)) add(found, o[1] as Xtream.Program, o[0] as Xtream.Channel)
        } else if (rule == NEW) {
            for (ch in own(c)) {
                val list = XmltvStore.programs(c, ch.epg, now, now + AHEAD)
                if (list != null) for (p in list) if (p.fresh && !p.doubt) add(found, p, ch)
            }
        } else {
            val parts = words(smart.name)
            if (parts.size > 0) {
                val phrases = ArrayList<Array<String>>()
                phrases.add(parts)
                val byEpg = LiveHome.byEpg(c)
                for (f in XmltvStore.findAny(c, phrases, now, now + AHEAD, FOUND_MAX)) {
                    val ch = (if (f.epg == null) null else byEpg[f.epg!!.lowercase()]) ?: continue
                    if (LiveOptions.isLockedAnyProcess(c, ch.category)) continue
                    val p = Xtream.Program()
                    p.title = f.title!!
                    p.start = f.start
                    p.end = f.end
                    p.icon = f.icon ?: ""
                    p.about = if (f.about == null) "" else f.about
                    Xtream.mark(p)
                    LiveTags.apply(c, p, f.tags, f.epg)
                    add(found, p, ch)
                }
            }
        }
        return lineUp(found, now)
    }

    /** Your channels: the favorites, then the lately watched, each guide once; none hidden or locked. */
    @JvmStatic
    fun own(c: Context): List<Xtream.Channel> {
        val all = ArrayList<Xtream.Channel>(LiveHide.favorites(c))
        all.addAll(Xtream.recent(c))
        val read = ArrayList<String>()
        val hide = LiveHide.away(c)
        val out = ArrayList<Xtream.Channel>()
        for (ch in all) {
            if (read.size >= NEW_CHANNELS || ch.epg == null || ch.epg!!.isEmpty() || read.contains(ch.epg) || hide.contains(ch.id) || LiveOptions.isLockedAnyProcess(c, ch.category)) continue
            read.add(ch.epg!!)
            out.add(ch)
        }
        return out
    }

    private fun add(found: MutableList<Xtream.Program>, p: Xtream.Program, ch: Xtream.Channel) {
        p.via = ch
        p.sub = ch.name!!     // the tile's second line: where it's on
        found.add(p)
    }

    /**
     * One row from what was found: in time order and never two at once. What's on now counts as starting together, so a
     * live one goes ahead of a repeat that began earlier; a live show also goes ahead of another starting with it.
     */
    @JvmStatic
    fun lineUp(found: List<Xtream.Program>, now: Long): MutableList<Xtream.Program> {
        var list: MutableList<Xtream.Program> = ArrayList()
        val real = ArrayList<Xtream.Program>()
        for (p in found) {
            if (p.end <= now) continue
            list.add(p)
            if (p.end - p.start <= BLOCK) real.add(p)
        }
        if (!real.isEmpty()) list = real     // a whole day of "Premier League Channel" would hide the matches
        Collections.sort(list) { a, b ->
            val x = max(a.start, now)
            val y = max(b.start, now)
            if (x != y) return@sort java.lang.Long.compare(x, y)
            if (a.live != b.live) return@sort if (a.live) -1 else 1
            java.lang.Long.compare(a.start, b.start)
        }
        val out = ArrayList<Xtream.Program>()
        var free = Long.MIN_VALUE
        for (p in list) {
            if (max(p.start, now) < free) continue
            out.add(p)
            free = p.end
        }
        return out
    }

    @JvmStatic
    fun onNow(row: List<Xtream.Program>?, now: Long): Xtream.Program? {
        if (row != null) for (p in row) if (p.start <= now && p.end > now) return p
        return null
    }

    @JvmStatic
    fun next(row: List<Xtream.Program>?, now: Long): Xtream.Program? {
        if (row != null) for (p in row) if (p.start > now) return p
        return null
    }
}
