package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Who's watching (Sky's, YouTube TV's profiles): each person's favorites, History and Continue watching. The active
 * profile's files are where Live TV (and the home screen's rows) read them; the others wait in files/profiles/<id>,
 * moved in and out on a switch, as LivePlaylists does with accounts. A Kids profile sees only children's channels
 * (kidsOnly), and leaving it asks for the parental PIN.
 */
internal object LiveProfiles {
    class Profile {
        @JvmField var id: String? = null
        @JvmField var name: String? = null
        @JvmField var kids = false
        @JvmField var color = 0
    }

    /** What's each profile's own. */
    private val FILES = arrayOf("live-favorites.json", "live-recent.json", "live-resume.json", "live-theme.txt", LiveWatchTime.FILE)
    /** Files a profile that has none of its own starts with a copy of (the style on screen), not without. */
    private val INHERIT: Set<String> = HashSet(listOf("live-theme.txt"))
    /** The circles' colors, one per profile in turn. */
    @JvmField
    val COLORS = intArrayOf(0xFFE5322D.toInt(), 0xFF2F6FE4.toInt(), 0xFF30B566.toInt(), 0xFFF2A100.toInt(), 0xFF9B5DE5.toInt(),
        0xFF00B4D8.toInt(), 0xFFEF476F.toInt())
    /** What makes a channel (by its name or its group's) a children's one. */
    @JvmField
    val KIDS_WORDS = arrayOf("kids", "kid", "cartoon", "nick", "disney", "boomerang", "cbbc", "cbeebies",
        "baby", "babyfirst", "babytv", "junior", "pbs kids", "nickelodeon", "nicktoons", "toon", "discovery family", "tiny pop", "jr")
    private const val MAIN = "main"

    @JvmStatic
    fun all(c: Context): MutableList<Profile> {
        synchronized(this) {
            val out = ArrayList<Profile>()
            val a = registry(c).optJSONArray("list")
            var i = 0
            while (a != null && i < a.length()) {
                val o = a.optJSONObject(i)
                if (o != null) {
                    val p = Profile()
                    p.id = o.optString("id")
                    p.name = o.optString("name")
                    p.kids = o.optBoolean("kids")
                    p.color = o.optInt("color", COLORS[i % COLORS.size])
                    out.add(p)
                }
                i++
            }
            if (out.isEmpty()) {        // before any was made: one, everyone's
                val p = Profile()
                p.id = MAIN
                p.name = Ui.tr("Principal", "Main")
                p.color = COLORS[0]
                out.add(p)
            }
            return out
        }
    }

    @JvmStatic
    fun active(c: Context): Profile {
        synchronized(this) {
            val id = registry(c).optString("active", MAIN)
            val list = all(c)
            for (p in list) if (p.id.equals(id)) return p
            return list[0]
        }
    }

    /** Whether the one watching is a Kids profile. */
    @JvmStatic
    fun kids(c: Context): Boolean = active(c).kids

    @JvmStatic
    fun add(c: Context, name: String?, kids: Boolean): Profile {
        synchronized(this) {
            val list = all(c)
            val p = Profile()
            p.id = "p" + System.currentTimeMillis()
            p.name = name
            p.kids = kids
            p.color = COLORS[list.size % COLORS.size]
            list.add(p)
            save(c, list, active(c).id)
            return p
        }
    }

    @JvmStatic
    fun rename(c: Context, id: String?, name: String?) {
        synchronized(this) {
            val list = all(c)
            for (p in list) if (p.id.equals(id)) p.name = name
            save(c, list, active(c).id)
        }
    }

    /** Takes a profile out (never the one watching): its favorites and History go with it. */
    @JvmStatic
    fun remove(c: Context, id: String) {
        synchronized(this) {
            if (id == active(c).id) return
            val list = all(c)
            for (i in list.size - 1 downTo 0) if (list[i].id.equals(id)) list.removeAt(i)
            save(c, list, active(c).id)
            val dir = dir(c, id)
            val files = dir.listFiles()
            if (files != null) for (f in files) f.delete()
            dir.delete()
        }
    }

    /** The profile watching becomes `id`: the current one's files go to its folder, `id`'s come out of its. */
    @JvmStatic
    fun switchTo(c: Context, id: String?) {
        synchronized(this) {
            val from = active(c)
            if (from.id.equals(id)) return
            val out = dir(c, from.id)
            val into = dir(c, id)
            out.mkdirs()
            for (name in FILES) {
                val here = File(c.filesDir, name)
                val kept = File(out, name)
                kept.delete()
                if (here.exists() && !here.renameTo(kept)) here.delete()
                val back = File(into, name)
                if (back.exists()) {
                    back.renameTo(here)
                } else if (INHERIT.contains(name) && kept.exists()) {
                    try {
                        FileInputStream(kept).use { copy -> Xtream.write(here, Xtream.read(copy)) }
                    } catch (ignored: IOException) {
                    }
                }
            }
            save(c, all(c), id)
            AppLog.w("live: profile " + (if (active(c).kids) "(kids)" else "") + " now on")
        }
    }

    /**
     * The list as a Kids profile sees it: its favorites, then the children's channels (by their names or their
     * groups') in "All channels" and in each group that has any.
     */
    @JvmStatic
    fun kidsOnly(c: Context, l: Xtream.Lineup): Xtream.Lineup = kidsOnly(l, LiveFamily.allowed(c), LiveFamily.hidden(c))

    /**
     * As kidsOnly, with the parents' own say (the channel menu, LiveFamily): `allow` joins whatever its name, `hide` goes
     * whatever its name (and wins). Pure.
     */
    @JvmStatic
    fun kidsOnly(l: Xtream.Lineup, allow: Set<Int>, hide: Set<Int>): Xtream.Lineup {
        val out = Xtream.Lineup()
        out.at = l.at
        out.version = l.version
        out.format = l.format
        out.away = l.away
        for (i in 0 until l.categories.size) {
            val cg = l.categories[i]
            val groupIsKids = isKids(cg.name)
            val keep = Xtream.Category()
            keep.id = cg.id
            keep.name = cg.name
            for (ch in cg.channels) {
                if (hide.contains(ch.id)) continue
                if (i == 0 || allow.contains(ch.id) || groupIsKids || isKids(ch.name) || isKids(groupName(l, ch))) keep.channels.add(ch)
            }
            if (i <= 1 || !keep.channels.isEmpty()) out.categories.add(keep)      // Favorites and All always
        }
        val kept: MutableSet<Xtream.Channel> = Collections.newSetFromMap(IdentityHashMap())
        kept.addAll(out.all())
        kept.addAll(out.categories[0].channels)
        for ((key, value) in l.byId) {     // with a merged channel's sources
            if (kept.contains(value)) out.byId[key] = value
        }
        return out
    }

    /** Whether any profile is a Kids one. */
    @JvmStatic
    fun anyKids(c: Context): Boolean {
        for (p in all(c)) if (p.kids) return true
        return false
    }

    /** Whether the word list alone puts `ch` on Kids profiles (its name or its group's). */
    @JvmStatic
    fun kidsByWords(l: Xtream.Lineup, ch: Xtream.Channel): Boolean = isKids(ch.name) || isKids(groupName(l, ch))

    private fun groupName(l: Xtream.Lineup, ch: Xtream.Channel): String? {
        for (cg in l.categories) {
            if (cg is LiveJoin.Joined) cg.members.firstOrNull { it.id == ch.category }?.let { return it.name }
            else if (cg.id != null && cg.id == ch.category) return cg.name
        }
        return ""
    }

    @JvmStatic
    fun isKids(name: String?): Boolean {
        val n = " " + Xtream.fold(name) + " "
        // Short words only as words ("jr" not inside another one), the longer ones anywhere ("cartoon" in "cartoonito").
        for (w in KIDS_WORDS) if (if (w.length <= 4) n.contains(" $w ") else n.contains(w)) return true
        return false
    }

    private fun dir(c: Context, id: String?): File = File(File(c.filesDir, "profiles"), id)

    private fun registry(c: Context): JSONObject {
        val f = File(c.filesDir, "live-profiles.json")
        if (!f.exists()) return JSONObject()
        return try {
            FileInputStream(f).use { input -> JSONObject(Xtream.read(input)) }
        } catch (e: Exception) {
            JSONObject()
        }
    }

    private fun save(c: Context, list: List<Profile>, active: String?) {
        try {
            val a = JSONArray()
            for (p in list) a.put(JSONObject().put("id", p.id).put("name", p.name).put("kids", p.kids).put("color", p.color))
            Xtream.write(File(c.filesDir, "live-profiles.json"), JSONObject().put("list", a).put("active", active).toString())
        } catch (ignored: JSONException) {
        } catch (ignored: IOException) {
        }
    }
}
