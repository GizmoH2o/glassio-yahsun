package com.glasslauncher.tv.live

import android.content.Context
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * The favorites as a file in the TV's Downloads ("Glassio Yahsun Live favorites.json"), to bring back after signing out, on
 * another provider (matched by name: providers number their channels differently) or after a reset of Live TV.
 * Through MediaStore (Android 10+), so no storage permission: Android lets an app read back only the files it wrote
 * itself, which is the case unless Glassio was uninstalled in between.
 */
internal object LiveBackup {
    const val NAME = "Glassio Yahsun Live favorites.json"
    private val LOGIN_IN_IT = Regex(".*(password|passwd|pass|username|user)=.*")

    @JvmStatic
    fun available(): Boolean = Build.VERSION.SDK_INT >= 29

    /** Writes the favorites (replacing the last export). Background thread. */
    @JvmStatic
    @Throws(IOException::class)
    fun export(c: Context, favorites: List<Xtream.Channel>) {
        if (!available()) throw IOException("Android 10 or newer")
        val a = JSONArray()
        try {
            for (ch in favorites) {
                a.put(JSONObject().put("id", ch.id).put("num", ch.num).put("name", ch.name).put("epg", if (ch.epg == null) "" else ch.epg))
            }
        } catch (e: JSONException) {
            throw IOException(e)
        }
        val r = c.contentResolver
        val old = find(c)
        if (old != null) r.delete(old, null, null)
        val v = ContentValues()
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, NAME)
        v.put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/")
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IOException("no Downloads")
        try {
            r.openOutputStream(uri).use { out ->
                if (out == null) throw IOException("can't write")
                out.write(JSONObject().put("favorites", a).put("at", System.currentTimeMillis()).toString().toByteArray(StandardCharsets.UTF_8))
            }
        } catch (e: JSONException) {
            throw IOException(e)
        }
    }

    /**
     * The exported favorites found in `all` (the lineup's channels): by number and name, else by name alone, else by
     * the guide's id. Null when there's no export to read. Background thread.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun read(c: Context, all: List<Xtream.Channel>): MutableList<Xtream.Channel>? {
        val uri = find(c) ?: return null
        val a: JSONArray?
        try {
            c.contentResolver.openInputStream(uri).use { input ->
                if (input == null) return null
                a = JSONObject(Xtream.read(input)).optJSONArray("favorites")
            }
        } catch (e: JSONException) {
            throw IOException(e)
        }
        val out = ArrayList<Xtream.Channel>()
        val seen = HashSet<Int>()
        var i = 0
        while (a != null && i < a.length()) {
            val o = a.optJSONObject(i)
            i++
            if (o == null) continue
            val ch = match(all, o.optInt("id"), o.optInt("num"), Xtream.fold(o.optString("name")), o.optString("epg"))
            if (ch != null && seen.add(ch.id)) out.add(ch)
        }
        return out
    }

    private fun match(all: List<Xtream.Channel>, id: Int, num: Int, name: String, epg: String): Xtream.Channel? {
        var byName: Xtream.Channel? = null
        var byEpg: Xtream.Channel? = null
        for (ch in all) {
            val same = Xtream.fold(ch.name).equals(name)
            if (same && (ch.id == id || ch.num == num)) return ch     // the same provider
            if (same && byName == null) byName = ch
            if (!epg.isEmpty() && epg.equals(ch.epg, ignoreCase = true) && byEpg == null) byEpg = ch
        }
        return byName ?: byEpg
    }

    // MARK: - Everything (Glassio Live backup.json)

    const val FULL = "Glassio Yahsun Live backup.json"
    /** The settings kept in SharedPreferences: Live TV's options, its look, the remote's buttons. */
    private val PREFS = arrayOf("live-options", "live-ui", "live-keys")
    /** Never in the file (it's in Downloads, where other apps could read it): the parental PIN. */
    private val SECRET: Set<String> = HashSet(listOf("pin", "salt"))
    /** The small files: History, reminders and recordings set for later, series, look, profiles, the start flags. */
    private val FILES = arrayOf("live-recent.json", LiveWatchTime.FILE, "live-schedule.json", "live-series.json", "live-theme.txt",
        "live-remind.txt", "live-resume.json", "live-profiles.json", "live-follow.json", LiveTell.FILE, "live-channel-edits.json", "live-start-boot",
        "live-start-wake", "live-no-previews")

    /**
     * Writes everything but the provider's login and the PIN (replacing the last backup): the favorites (by name, as
     * export does), every setting, the files above, the other profiles' lists. Background thread.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun exportAll(c: Context, favorites: List<Xtream.Channel>) {
        if (!available()) throw IOException("Android 10 or newer")
        try {
            val favs = JSONArray()
            for (ch in favorites) {
                favs.put(JSONObject().put("id", ch.id).put("num", ch.num).put("name", ch.name).put("epg", if (ch.epg == null) "" else ch.epg))
            }
            val prefs = JSONObject()
            for (name in PREFS) {
                val values = JSONObject()
                for ((key, v) in c.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                    if (SECRET.contains(key) || v == null) continue
                    // A guide's address with the login in it (many providers' are) stays out too.
                    if (v is String && v.lowercase().matches(LOGIN_IN_IT)) continue
                    val type = if (v is Boolean) "b" else if (v is Int) "i" else if (v is Long) "l" else if (v is Float) "f"
                    else if (v is Set<*>) "s" else "t"
                    values.put(key, JSONObject().put("t", type).put("v", if (v is Set<*>) JSONArray(v) else v))
                }
                prefs.put(name, values)
            }
            val files = JSONObject()
            for (name in FILES) {
                val f = File(c.filesDir, name)
                files.put(name, if (f.exists()) text(f) else JSONObject.NULL)
            }
            val profiles = JSONObject()
            val dirs = File(c.filesDir, "profiles").listFiles()
            var i = 0
            while (dirs != null && i < dirs.size) {
                val kept = dirs[i].listFiles()
                if (kept != null) {
                    val one = JSONObject()
                    for (f in kept) one.put(f.name, text(f))
                    profiles.put(dirs[i].name, one)
                }
                i++
            }
            write(c, FULL, JSONObject().put("version", 1).put("at", System.currentTimeMillis()).put("favorites", favs)
                .put("prefs", prefs).put("files", files).put("profiles", profiles).toString())
        } catch (e: JSONException) {
            throw IOException(e)
        }
    }

    /**
     * Brings the backup back: the settings (the PIN as it is now), the files, the other profiles' lists, and the
     * favorites found in `all` (by name, as read does). False when there's no backup. Background thread; the caller
     * starts Live TV again after.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun restoreAll(c: Context, all: List<Xtream.Channel>): Boolean {
        val uri = find(c, FULL) ?: return false
        val o: JSONObject
        try {
            c.contentResolver.openInputStream(uri).use { input ->
                if (input == null) return false
                o = JSONObject(Xtream.read(input))
            }
        } catch (e: JSONException) {
            throw IOException(e)
        }
        val prefs = o.optJSONObject("prefs")
        for (name in PREFS) {
            val values = prefs?.optJSONObject(name) ?: continue
            val sp = c.getSharedPreferences(name, Context.MODE_PRIVATE)
            val e = sp.edit()
            for (key in sp.all.keys) if (!SECRET.contains(key)) e.remove(key)
            val keys = values.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val v = values.optJSONObject(key)
                if (v == null || SECRET.contains(key)) continue
                when (v.optString("t")) {
                    "b" -> e.putBoolean(key, v.optBoolean("v"))
                    "i" -> e.putInt(key, v.optInt("v"))
                    "l" -> e.putLong(key, v.optLong("v"))
                    "f" -> e.putFloat(key, v.optDouble("v").toFloat())
                    "s" -> {
                        val set = HashSet<String>()
                        val a = v.optJSONArray("v")
                        var i = 0
                        while (a != null && i < a.length()) {
                            set.add(a.optString(i))
                            i++
                        }
                        e.putStringSet(key, set)
                    }
                    else -> e.putString(key, v.optString("v"))
                }
            }
            e.commit()
        }
        val files = o.optJSONObject("files")
        for (name in FILES) {
            if (files == null || !files.has(name)) continue
            val f = File(c.filesDir, name)
            if (files.isNull(name)) f.delete() else Xtream.write(f, files.optString(name))
        }
        val profiles = o.optJSONObject("profiles")
        if (profiles != null) {
            val ids = profiles.keys()
            while (ids.hasNext()) {
                val id = ids.next()
                val one = profiles.optJSONObject(id)
                if (one == null || id.contains("/") || id.contains("..")) continue
                val dir = File(File(c.filesDir, "profiles"), id)
                dir.mkdirs()
                val names = one.keys()
                while (names.hasNext()) {
                    val n = names.next()
                    if (!n.contains("/") && !n.contains("..")) Xtream.write(File(dir, n), one.optString(n))
                }
            }
        }
        val a = o.optJSONArray("favorites")
        val favs = ArrayList<Xtream.Channel>()
        val seen = HashSet<Int>()
        var i = 0
        while (a != null && i < a.length()) {
            val f = a.optJSONObject(i)
            i++
            if (f == null) continue
            val ch = match(all, f.optInt("id"), f.optInt("num"), Xtream.fold(f.optString("name")), f.optString("epg"))
            if (ch != null && seen.add(ch.id)) favs.add(ch)
        }
        Xtream.saveFavorites(c, favs)
        return true
    }

    @Throws(IOException::class)
    private fun text(f: File): String = FileInputStream(f).use { input -> Xtream.read(input) }

    /** `name` in Downloads, the old one replaced. */
    @Throws(IOException::class)
    private fun write(c: Context, name: String, text: String) {
        if (Build.VERSION.SDK_INT < 29) throw IOException("Downloads needs Android 10")     // available() says so first
        val r = c.contentResolver
        val old = find(c, name)
        val was = try { if (old == null) null else r.openInputStream(old)?.use { it.readBytes() } } catch (e: Exception) { null }
        if (old != null) r.delete(old, null, null)
        try {
            insert(c, name, text.toByteArray(StandardCharsets.UTF_8))
        } catch (e: Exception) {      // couldn't be written (the TV full): the last one goes back
            if (was != null) try { insert(c, name, was) } catch (ignored: Exception) { }
            throw if (e is IOException) e else IOException(e.message, e)
        }
    }

    @androidx.annotation.RequiresApi(29)      // write() has checked
    @Throws(IOException::class)
    private fun insert(c: Context, name: String, bytes: ByteArray) {
        val r = c.contentResolver
        val v = ContentValues()
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        v.put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/")
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IOException("no Downloads")
        try {
            r.openOutputStream(uri).use { out ->
                if (out == null) throw IOException("can't write")
                out.write(bytes)
            }
        } catch (e: Exception) {
            try { r.delete(uri, null, null) } catch (ignored: Exception) { }
            throw e
        }
    }

    private fun find(c: Context): Uri? = find(c, NAME)

    private fun find(c: Context, name: String): Uri? {
        if (!available()) return null
        val cols = arrayOf(MediaStore.MediaColumns._ID)
        try {
            c.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cols,
                MediaStore.MediaColumns.DISPLAY_NAME + " = ?", arrayOf(name), MediaStore.MediaColumns.DATE_MODIFIED + " DESC").use { q ->
                if (q != null && q.moveToFirst()) return Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, q.getLong(0).toString())
            }
        } catch (e: RuntimeException) {
            AppLog.w("live: favorites export unreadable: " + e.message)
        }
        return null
    }
}
