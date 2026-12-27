package com.glasslauncher.tv.live

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Several Xtream accounts. One is in use: its files are where the rest of Live TV reads them; the others' are put
 * aside in files/playlists/<id>/ (their channels, favorites, History, reminders, series, what each source turned out
 * to be), their guide (cache and full guide) and their own settings (hidden, locked and separate categories, the
 * full guide's link) with them. Switching puts the one in use aside and brings the other back. The rest (playback,
 * sorting, the theme, the remote's buttons, the PIN, recordings) stays the same for all.
 */
internal object LivePlaylists {
    class Playlist {
        @JvmField var id: String? = null
        @JvmField var server = ""
        @JvmField var user = ""
        /** The name given to it ("": none). */
        @JvmField var label = ""
        /** What was known of it as it was last in use. */
        @JvmField var channels = 0
        @JvmField var guideAt = 0L

        fun host(): String {
            return server.replaceFirst(Regex("^https?://"), "").replaceFirst(Regex("[:/].*$"), "")
        }

        /** Its own name, else the user and the server's host. */
        fun name(): String {
            return if (label.isEmpty()) user + "  ·  " + host() else label
        }
    }

    /** What a playlist's card says. */
    class Info {
        @JvmField var channels = 0
        @JvmField var max = 0
        @JvmField var reminders = 0
        @JvmField var recordings = 0
        @JvmField var daysLeft = -1L
        @JvmField var guideAt = 0L
    }

    /** Each account's own files (in the app's files). */
    private val FILES = arrayOf("live-login.json", "live-channels.json", "live-favorites.json", "live-recent.json",
        "live-sources.json", "live-preferred.json", "live-speed.txt", "live-schedule.json", "live-series.json", "live-watch-next.json",
        "live-resume.json", "live-account.json", "live-guide-shift.txt", LiveWatchTime.FILE)
    /** Its own too, by its channels' ids, but one set for all the playlists until 5.2 (see [unstash]). */
    private val SHARED_BEFORE = arrayOf("live-channel-edits.json", "live-groups.json", "live-kids-channels.json", "live-logo-picks.json",
        "live-logo-shown.json", "live-health.json", "live-source-trouble.json")
    /** Of [FILES], each profile's own: put aside by profile, so nobody gets another's favorites, or another playlist's. */
    private val PERSONAL = arrayOf("live-favorites.json", "live-recent.json", "live-resume.json", LiveWatchTime.FILE)
    private val OPTION_SETS = arrayOf("hidden", "locked", "separate", "hiddenChannels")
    private const val GUIDE_DB = "live-guide.db"

    // MARK: - The list

    @JvmStatic
    fun all(c: Context): MutableList<Playlist> {
        synchronized(this) {
            val out = ArrayList<Playlist>()
            val o = registry(c)
            val a = o.optJSONArray("list")
            var i = 0
            while (a != null && i < a.length()) {
                val p = a.optJSONObject(i++) ?: continue
                val pl = Playlist()
                pl.id = p.optString("id")
                pl.server = p.optString("server")
                pl.user = p.optString("user")
                pl.label = p.optString("label")
                pl.channels = p.optInt("channels")
                pl.guideAt = p.optLong("guideAt")
                out.add(pl)
            }
            // The account signed in before there were playlists: the first one.
            if (out.isEmpty() && !journalFile(c).exists() && Xtream.signedIn(c)) {
                val pl = current(c, "p1")
                out.add(pl)
                save(c, out, pl.id, null)
            }
            return out
        }
    }

    /** The one in use (null while adding one, on the sign-in screen). */
    @JvmStatic
    fun active(c: Context): String? {
        synchronized(this) {
            all(c)
            val a = registry(c).optString("active")
            return if (a.isEmpty()) null else a
        }
    }

    /** While adding one: the one to go back to if the sign-in is left (null otherwise). */
    @JvmStatic
    fun returnTo(c: Context): String? {
        synchronized(this) {
            val r = registry(c).optString("return")
            return if (r.isEmpty()) null else r
        }
    }

    // MARK: - Switching

    /** `id` in use instead of the one now. Live TV loads its channels again after. */
    @JvmStatic
    fun switchTo(c: Context, id: String?) {
        LiveSave.flush()      // before the lock: a save may be waiting for it
        LiveLock.run(c) { switchToNow(c, id) }
    }

    private fun switchToNow(c: Context, id: String?) {
        synchronized(this) {
            val list = all(c)
            val now = active(c)
            if (id!! == now) return
            journal(c, now, id, false, null)
            if (now != null) {
                for (p in list) if (p.id!! == now) p.guideAt = XmltvStore.updatedAt(c)
                stash(c, now)
            }
            journal(c, now, id, true, null)
            unstash(c, id, now)
            setPending(c, "")
            save(c, list, id, null)
            journalDone(c)
            armOthers(c)
        }
    }

    // MARK: - A switch cut short (the power going): finished at the next start

    private fun journalFile(c: Context): File {
        return File(c.filesDir, "live-switch.json")
    }

    private fun journal(c: Context, from: String?, to: String?, out: Boolean, back: String?) {
        try {
            Xtream.write(journalFile(c), JSONObject().put("from", from ?: "").put("to", to ?: "")
                .put("out", out).put("back", back ?: "").toString())
        } catch (e: IOException) {
            AppLog.w("live: switch: " + e.message)
        } catch (e: JSONException) {
            AppLog.w("live: switch: " + e.message)
        }
    }

    private fun journalDone(c: Context) {
        journalFile(c).delete()
    }

    /** The switch under way when everything stopped, if there was one: the rest of it. */
    @JvmStatic
    fun finish(c: Context) {
        LiveSave.flush()      // before the lock: a save may be waiting for it
        LiveLock.run(c) { finishNow(c) }
    }

    private fun finishNow(c: Context) {
        synchronized(this) {
            val f = journalFile(c)
            if (!f.exists()) return
            try {
                FileInputStream(f).use { input ->
                    val o = JSONObject(Xtream.read(input))
                    val from = o.optString("from")
                    val to = o.optString("to")
                    val back = o.optString("back")
                    AppLog.w("live: finishing a playlist switch")
                    val list = all(c)
                    if (!from.isEmpty() && !o.optBoolean("out")) stash(c, from, true)
                    if (!to.isEmpty()) unstash(c, to, from.ifEmpty { null })
                    save(c, list, if (to.isEmpty()) null else to, if (back.isEmpty()) null else back)
                }
            } catch (e: IOException) {
                AppLog.w("live: switch: " + e.message)
            } catch (e: JSONException) {
                AppLog.w("live: switch: " + e.message)
            } catch (e: RuntimeException) {
                AppLog.w("live: switch: " + e.message)
            }
            journalDone(c)
            armOthers(c)
        }
    }

    // MARK: - What's known of each

    /** Its login's file while it's put aside, or null (the one in use, or none known). */
    @JvmStatic
    fun loginOf(c: Context, id: String?): File? {
        val now = active(c)
        if (id == null || id.isEmpty() || id == "null" || id == now) return null
        val f = File(dir(c, id), "live-login.json")
        return if (f.exists() || now != null) f else null      // removed since: no login, rather than another account's
    }

    @JvmStatic
    fun rename(c: Context, id: String?, label: String?) {
        LiveLock.run(c) { renameNow(c, id, label) }
    }

    private fun renameNow(c: Context, id: String?, label: String?) {
        synchronized(this) {
            val list = all(c)
            for (p in list) if (p.id!! == id) p.label = label?.jtrim() ?: ""
            save(c, list, active(c), returnTo(c))
        }
    }

    /** The one in use has `channels` (its card, once it's put aside). */
    @JvmStatic
    fun seen(c: Context, channels: Int) {
        LiveLock.run(c) { seenNow(c, channels) }
    }

    private fun seenNow(c: Context, channels: Int) {
        synchronized(this) {
            val list = all(c)
            val now = active(c)
            var change = false
            for (p in list) if (p.id!! == now && p.channels != channels) {
                p.channels = channels
                change = true
            }
            if (change) save(c, list, now, returnTo(c))
        }
    }

    @JvmStatic
    fun info(c: Context, p: Playlist): Info {
        val n = Info()
        val on = p.id!! == active(c)
        n.channels = p.channels
        n.guideAt = if (on) XmltvStore.updatedAt(c) else p.guideAt
        val a = if (on) Xtream.savedAccount(c) else Xtream.savedAccount(File(dir(c, p.id!!), "live-account.json"))
        if (a != null) {
            n.max = a.max
            if (a.expires > 0) n.daysLeft = Math.max(0L, (a.expires - System.currentTimeMillis()) / (24 * 3600_000L))
        }
        for (it in if (on) LiveSchedule.all(c) else LiveSchedule.`in`(File(dir(c, p.id!!), "live-schedule.json"))) {
            if (LiveSchedule.RECORD == it.kind) n.recordings++
            else if (LiveSchedule.REMIND == it.kind) n.reminders++
        }
        return n
    }

    /** The playlist to use once what's recording is over ("": none). */
    @JvmStatic
    fun pending(c: Context): String {
        synchronized(this) {
            return registry(c).optString("pending")
        }
    }

    @JvmStatic
    fun setPending(c: Context, id: String?) {
        LiveLock.run(c) { setPendingNow(c, id) }
    }

    private fun setPendingNow(c: Context, id: String?) {
        synchronized(this) {
            val o = registry(c)
            try {
                o.put("pending", id)
                Xtream.write(File(c.filesDir, "live-playlists.json"), o.toString())
            } catch (e: IOException) {
                AppLog.w("live: couldn't save the playlists")
            } catch (e: JSONException) {
                AppLog.w("live: couldn't save the playlists")
            }
        }
    }

    // MARK: - What's set on the ones put aside

    const val OTHERS = "com.glasslauncher.tv.live.action.OTHER_PLAYLIST"
    private const val TOLD_BEFORE = 3600_000L
    /** One card at a time: the next no sooner than this. */
    private const val APART = 60_000L

    /** An alarm an hour before the first thing set on each playlist put aside (Tell me about other playlists). */
    @JvmStatic
    fun armOthers(c: Context) {
        synchronized(this) {
            val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager?
            val now = active(c)
            if (am == null) return
            val t = System.currentTimeMillis()
            val toldAt = Math.min(t, registry(c).optLong("toldAt"))
            for (p in all(c)) {
                val pi = otherIntent(c, p.id)
                am.cancel(pi)
                if (p.id!! == now || !LiveOptions.tellOthers(c)) continue
                val first = nextOn(c, p.id!!) ?: continue
                val at = Math.max(Math.max(t + 2000, toldAt + APART), first.start - TOLD_BEFORE)
                try {
                    if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setWindow(AlarmManager.RTC_WAKEUP, at, 60_000, pi)
                    else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                } catch (e: SecurityException) {
                    am.setWindow(AlarmManager.RTC_WAKEUP, at, 60_000, pi)
                }
            }
        }
    }

    private fun otherIntent(c: Context, id: String?): PendingIntent {
        return PendingIntent.getBroadcast(c, ("other$id").hashCode(), Intent(c, ScheduleReceiver::class.java)
            .setAction(OTHERS).setData(Uri.parse("zero-playlist:$id")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The first reminder or recording still ahead on playlist `id`, not told of yet. */
    private fun nextOn(c: Context, id: String): LiveSchedule.Item? {
        val now = System.currentTimeMillis()
        val told = registry(c).optString("told")
        for (it in LiveSchedule.`in`(File(dir(c, id), "live-schedule.json"))) {
            if (it.start > now && LiveSchedule.SWITCH != it.kind && !told.contains("|" + id + ":" + it.key() + "|")) return it
        }
        return null
    }

    /** The alarm: what it's for (told now, not again), or null. */
    @JvmStatic
    fun tell(c: Context, id: String?): LiveSchedule.Item? {
        val out = arrayOfNulls<LiveSchedule.Item>(1)
        LiveLock.run(c) { out[0] = tellNow(c, id) }
        return out[0]
    }

    private fun tellNow(c: Context, id: String?): LiveSchedule.Item? {
        synchronized(this) {
            var it = if (id!! == active(c) || !LiveOptions.tellOthers(c)) null else nextOn(c, id)
            if (it != null && it.start - System.currentTimeMillis() > TOLD_BEFORE + 60_000) it = null
            if (it != null) {
                val o = registry(c)
                var told = o.optString("told")
                if (told.length > 4000) told = ""
                try {
                    o.put("toldAt", System.currentTimeMillis())
                    o.put("told", told + "|" + id + ":" + it.key() + "|")
                    Xtream.write(File(c.filesDir, "live-playlists.json"), o.toString())
                } catch (ignored: IOException) {
                } catch (ignored: JSONException) {
                }
            }
            armOthers(c)
            return it
        }
    }

    @JvmStatic
    fun nameOf(c: Context, id: String?): String {
        for (p in all(c)) if (p.id!! == id) return p.name()
        return ""
    }

    /** The one in use put aside, for the sign-in screen (a new account); Back there brings it back. */
    @JvmStatic
    fun startAdding(c: Context) {
        LiveSave.flush()      // before the lock: a save may be waiting for it
        LiveLock.run(c) { startAddingNow(c) }
    }

    private fun startAddingNow(c: Context) {
        synchronized(this) {
            val list = all(c)
            val now = active(c)
            journal(c, now, null, false, now)
            if (now != null) {
                for (p in list) if (p.id!! == now) p.guideAt = XmltvStore.updatedAt(c)
                stash(c, now)
            }
            save(c, list, null, now)
            journalDone(c)
        }
    }

    /** The sign-in left without a new account: the one before, back. False when there was none. */
    @JvmStatic
    fun cancelAdding(c: Context): Boolean {
        val out = BooleanArray(1)
        LiveSave.flush()      // before the lock: a save may be waiting for it
        LiveLock.run(c) { out[0] = cancelAddingNow(c) }
        return out[0]
    }

    private fun cancelAddingNow(c: Context): Boolean {
        synchronized(this) {
            val back = returnTo(c)
            if (back == null || active(c) != null) return false
            journal(c, null, back, true, null)
            unstash(c, back, null)
            save(c, all(c), back, null)
            journalDone(c)
            return true
        }
    }

    /** Signed in (the sign-in screen): that account is in use, a new playlist or the one that was. */
    @JvmStatic
    fun signedIn(c: Context) {
        LiveLock.run(c) { signedInNow(c) }
    }

    private fun signedInNow(c: Context) {
        synchronized(this) {
            val list = all(c)
            val now = active(c)
            val me = current(c, now)
            if (now == null) {      // a new one (or the first ever)
                val ids = HashSet<String?>()
                for (p in list) ids.add(p.id)
                var n = 1
                while (ids.contains("p$n")) n++
                me.id = "p$n"
                list.add(me)
            } else {
                for (i in list.indices) if (list[i].id!! == now) {
                    me.label = list[i].label
                    me.channels = list[i].channels
                    list[i] = me
                }
            }
            save(c, list, me.id, null)
            armOthers(c)
        }
    }

    /**
     * The one in use removed (its files went with signing out): another one in use if there is one, its id (null:
     * none left, the sign-in screen).
     */
    @JvmStatic
    fun removeActive(c: Context): String? {
        val out = arrayOfNulls<String>(1)
        LiveSave.flush()      // before the lock: a save may be waiting for it
        LiveLock.run(c) { out[0] = removeActiveNow(c) }
        return out[0]
    }

    private fun removeActiveNow(c: Context): String? {
        synchronized(this) {
            val list = all(c)
            val now = active(c)
            for (i in list.size - 1 downTo 0) if (list[i].id!! == now) list.removeAt(i)
            // What it kept goes with it (what an older version kept for them all stays for one put aside then).
            for (name in FILES) File(c.filesDir, name).delete()
            if (list.isEmpty() || ownFiles(c, list[0].id!!)) for (name in SHARED_BEFORE) File(c.filesDir, name).delete()
            if (!list.isEmpty()) File(c.filesDir, "profiles").listFiles()?.forEach { p -> for (name in PERSONAL) File(p, name).delete() }
            forget()
            if (list.isEmpty()) {
                save(c, list, null, null)
                return null
            }
            val next = list[0].id
            journal(c, null, next, true, null)
            unstash(c, next!!, null)
            save(c, list, next, null)
            journalDone(c)
            return next
        }
    }

    /** One put aside, removed with everything it kept. */
    @JvmStatic
    fun remove(c: Context, id: String?) {
        LiveLock.run(c) { removeNow(c, id) }
    }

    private fun removeNow(c: Context, id: String?) {
        synchronized(this) {
            val list = all(c)
            if (id!! == active(c)) return
            if (id == pending(c)) setPending(c, "")
            for (i in list.size - 1 downTo 0) if (list[i].id!! == id) list.removeAt(i)
            val dir = dir(c, id)
            deleteTree(dir)
            deleteTree(File(c.cacheDir, "live-epg-$id"))
            c.getDatabasePath("live-guide-$id.db").delete()
            save(c, list, active(c), returnTo(c))
        }
    }

    // MARK: - Putting aside and back

    private fun stash(c: Context, id: String) {
        stash(c, id, false)
    }

    /** `again`: the rest of one cut short: what's put aside already stays (a file made since is another's). */
    private fun stash(c: Context, id: String, again: Boolean) {
        LiveSchedule.disarmAll(c)      // its reminders' alarms (they come back with it)
        XmltvStore.release()
        val dir = dir(c, id)
        dir.mkdirs()
        for (name in FILES + SHARED_BEFORE) if (name !in PERSONAL) putAside(File(c.filesDir, name), File(dir, name), again)
        peopleAside(c.filesDir, dir, LiveProfiles.active(c).id!!, again)
        putAside(File(c.cacheDir, "live-epg"), File(c.cacheDir, "live-epg-$id"), again)
        putAside(c.getDatabasePath(GUIDE_DB), c.getDatabasePath("live-guide-$id.db"), again)
        File(c.getDatabasePath(GUIDE_DB).path + "-journal").delete()
        // Its own settings, and where it was (the last channel and category).
        val opt = options(c)
        val ui = ui(c)
        val s = JSONObject()
        // There already (a switch cut short, finished now): the settings were cleared since, not to be written over it.
        if (!File(dir, "settings.json").exists()) try {
            for (k in OPTION_SETS) s.put(k, JSONArray(opt.getStringSet(k, HashSet())))
            s.put("guideUrl", opt.getString("guideUrl", ""))
            s.put("fullGuide", LiveOptions.fullGuide(c))      // on when never touched
            s.put("guideLinks", opt.getString("guideLinks", "[]"))
            s.put("guideProvider", opt.getBoolean("guideProvider", true))
            s.put("guideMigrated", opt.getBoolean("guideMigrated", false))
            val languages = JSONObject()
            for ((k, v) in opt.all) if (v is String && (k.startsWith("audio:") || k.startsWith("text:"))) languages.put(k, v)
            s.put("languages", languages)
            s.put("own", true)
            s.put("channel", ui.getInt("channel", -1))
            s.put("category", ui.getString("category", ""))
            Xtream.write(File(dir, "settings.json"), s.toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't put a playlist's settings aside")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't put a playlist's settings aside")
        }
        val e = opt.edit()
        for (k in OPTION_SETS) e.remove(k)
        e.remove("guideUrl").remove("fullGuide").remove("guideLinks").remove("guideProvider").remove("guideMigrated")
        for (k in opt.all.keys) if (k.startsWith("guideStatus:") || k.startsWith("audio:") || k.startsWith("text:")) e.remove(k)
        e.commit()
        ui.edit().clear().commit()
        forget()
    }

    /** What's kept in memory of the last playlist's channels. */
    private fun forget() {
        LiveMerge.forget()
        LiveHealth.forget()
        LiveReliability.forget()
        LiveLogoChoice.forget()
    }

    /** Whether playlist `id` was put aside with files of its own for its channels' names, groups and the like. */
    private fun ownFiles(c: Context, id: String): Boolean {
        val sf = File(dir(c, id), "settings.json")
        if (!sf.exists()) return true
        return try {
            FileInputStream(sf).use { JSONObject(Xtream.read(it)).optBoolean("own") }
        } catch (e: IOException) {
            true
        } catch (e: JSONException) {
            true
        }
    }

    /** `before`: the playlist just put aside. One put aside by an older version has no names, groups… of its own: it keeps those it shared. */
    private fun unstash(c: Context, id: String, before: String?) {
        val dir = dir(c, id)
        if (before != null && !ownFiles(c, id)) for (name in SHARED_BEFORE) {
            val shared = File(dir(c, before), name)
            if (shared.exists() && !File(dir, name).exists()) try {
                shared.copyTo(File(dir, name))
            } catch (e: IOException) {
                AppLog.w("live: couldn't copy " + name)
            }
        }
        for (name in FILES + SHARED_BEFORE) move(File(dir, name), File(c.filesDir, name))
        val people = HashSet<String>()
        for (p in LiveProfiles.all(c)) people.add(p.id!!)
        peopleBack(c.filesDir, dir, LiveProfiles.active(c).id!!, people)
        move(File(c.cacheDir, "live-epg-$id"), File(c.cacheDir, "live-epg"))
        move(c.getDatabasePath("live-guide-$id.db"), c.getDatabasePath(GUIDE_DB))
        val sf = File(dir, "settings.json")
        if (sf.exists()) {
            try {
                FileInputStream(sf).use { input ->
                    val s = JSONObject(Xtream.read(input))
                    val e = options(c).edit()
                    for (k in OPTION_SETS) {
                        val a = s.optJSONArray(k)
                        val set = HashSet<String>()
                        var i = 0
                        while (a != null && i < a.length()) set.add(a.optString(i++))
                        e.putStringSet(k, set)
                    }
                    e.putString("guideUrl", s.optString("guideUrl")).putBoolean("fullGuide", s.optBoolean("fullGuide", true))
                        .putString("guideLinks", s.optString("guideLinks", "[]")).putBoolean("guideProvider", s.optBoolean("guideProvider", true))
                        .putBoolean("guideMigrated", s.optBoolean("guideMigrated", false))
                    val languages = s.optJSONObject("languages")
                    if (languages != null) for (k in languages.keys()) e.putString(k, languages.optString(k))
                    e.commit()
                    val u = ui(c).edit()
                    if (s.optInt("channel", -1) >= 0) u.putInt("channel", s.optInt("channel"))
                    u.putString("category", s.optString("category")).commit()
                }
            } catch (e: IOException) {
                AppLog.w("live: a playlist's settings unreadable")
            } catch (e: JSONException) {
                AppLog.w("live: a playlist's settings unreadable")
            }
            sf.delete()
        }
        forget()
        LiveSchedule.armAll(c, Ui.tr("outra lista estava em uso", "another playlist was in use"), id)
        LiveSeries.arm(c)
    }

    // MARK: - Files

    private fun current(c: Context, id: String?): Playlist {
        val p = Playlist()
        p.id = id
        p.server = Xtream.server(c)
        p.user = Xtream.user(c)
        return p
    }

    /** `from` to `to`; `again`, with one there already: that one stays, `from` goes. */
    @JvmStatic
    fun putAside(from: File, to: File, again: Boolean) {
        if (again && to.exists()) deleteTree(from)
        else move(from, to)
    }

    /** Each profile's own files (`who` watching: Live TV's folder, `files`; the others': files/profiles) put aside in `dir`, by profile. */
    fun peopleAside(files: File, dir: File, who: String, again: Boolean) {
        for (name in PERSONAL) putAside(File(files, name), File(dir, "profiles/$who/$name"), again)
        val others = File(files, "profiles").listFiles() ?: return
        for (p in others) if (p.name != who) for (name in PERSONAL) putAside(File(p, name), File(dir, "profiles/${p.name}/$name"), again)
    }

    /** They come back, `who` watching now; those of a profile taken out meanwhile (not in `people`) go. */
    fun peopleBack(files: File, dir: File, who: String, people: Set<String>) {
        val aside = File(dir, "profiles")
        val kept = aside.listFiles() ?: return
        for (p in kept) if (p.name in people) for (name in PERSONAL)
            move(File(p, name), if (p.name == who) File(files, name) else File(files, "profiles/${p.name}/$name"))
        deleteTree(aside)
    }

    private fun move(from: File, to: File) {
        if (!from.exists()) return
        if (to.exists()) deleteTree(to)
        to.parentFile!!.mkdirs()
        if (!from.renameTo(to)) AppLog.w("live: couldn't move " + from.name)
    }

    private fun deleteTree(f: File) {
        val inner = f.listFiles()
        if (inner != null) for (x in inner) deleteTree(x)
        f.delete()
    }

    private fun dir(c: Context, id: String): File {
        return File(File(c.filesDir, "playlists"), id)
    }

    private fun options(c: Context): SharedPreferences {
        return c.applicationContext.getSharedPreferences("live-options", Context.MODE_PRIVATE)
    }

    private fun ui(c: Context): SharedPreferences {
        return c.applicationContext.getSharedPreferences("live-ui", Context.MODE_PRIVATE)
    }

    private fun registry(c: Context): JSONObject {
        val f = File(c.filesDir, "live-playlists.json")
        if (!f.exists()) return JSONObject()
        try {
            FileInputStream(f).use { input -> return JSONObject(Xtream.read(input)) }
        } catch (e: IOException) {
            return JSONObject()
        } catch (e: JSONException) {
            return JSONObject()
        }
    }

    private fun save(c: Context, list: List<Playlist>, active: String?, returnTo: String?) {
        val a = JSONArray()
        try {
            for (p in list) a.put(JSONObject().put("id", p.id).put("server", p.server).put("user", p.user)
                .put("label", p.label).put("channels", p.channels).put("guideAt", p.guideAt))
            val was = registry(c)
            Xtream.write(File(c.filesDir, "live-playlists.json"), JSONObject().put("list", a)
                .put("pending", was.optString("pending")).put("told", was.optString("told")).put("toldAt", was.optLong("toldAt")).put("active", active ?: "").put("return", returnTo ?: "").toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the playlists")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't save the playlists")
        }
    }
}
