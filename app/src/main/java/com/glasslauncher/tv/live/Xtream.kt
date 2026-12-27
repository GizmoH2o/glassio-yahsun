@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.live

import android.content.Context
import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern

/**
 * Live TV from an IPTV provider's Xtream Codes API: signing in (server, username, password), the categories and
 * channels, and each channel's stream address. The login stays in this app's private storage, in the :live process,
 * and is never logged (stream addresses carry it too). The channel list is saved, so Live TV opens on it right away
 * and refreshes in the background.
 */
internal object Xtream {
    /** Refreshed in the background when older than this. */
    const val LIST_EVERY = 12 * 3600_000L

    class Channel {
        @JvmField var id = 0
        @JvmField var num = 0
        /** Days of catch-up the provider keeps (its archive, tv_archive_duration); 0: none. */
        @JvmField var archive = 0
        /** A playlist channel's catch-up: its `catchup` kind and `catchup-source` (LiveCatchup.m3u); "" for Xtream's. */
        @JvmField var catchupMode = ""
        @JvmField var catchupSource = ""
        @JvmField var name: String? = null
        @JvmField var logo: String? = null
        @JvmField var epg: String? = null
        @JvmField var category: String? = null
        /** The provider's own logo, kept when another source's is shown instead (LivePublicLogos, the guide's). */
        @JvmField var providerLogo: String? = null
        /** The name as search and sorting compare it (fold): made with the list, off the screen's thread. */
        @JvmField var key = ""
        /** Its picture's tier (LiveMerge.SD to UHD, from the name's tags) and whether it's HEVC. */
        @JvmField var quality = LiveMerge.HD
        @JvmField var hevc = false
        /** Its resolution badge's level from its name (LiveMerge.nameBadge), -1 until read. */
        @JvmField var badge = -1
        /** A merged channel's group (LiveMerge), or a channel's kept apart from its group; null for the others. */
        @JvmField var group: String? = null
        /** A merged channel's sources (each one of the provider's channels), the best first; null for the others. */
        @JvmField var sources: List<Channel>? = null
        /** An M3U channel's address, a MAG channel's command; "" for Xtream's (made from the login). */
        @JvmField var url = ""
        /** A row made from a rule (LiveSmart), not one of the provider's channels: never played or kept. */
        @JvmField var smart = false
    }

    open class Category {
        @JvmField var id: String? = null
        @JvmField var name: String? = null
        @JvmField val channels: MutableList<Channel> = ArrayList()
    }

    /** Favorites, "All channels", then the provider's categories in its order, each with its channels. */
    class Lineup {
        @JvmField val categories: MutableList<Category> = ArrayList()
        @JvmField var at: Long = 0
        /** The saved list's version: older ones lack what came later (the catch-up days) and are fetched again. */
        @JvmField var version = 0
        @JvmField var format = "ts"   // the output the provider allows: "ts" (MPEG-TS) or "m3u8" (HLS)

        /** Every channel ("All channels", right after Favorites). */
        fun all(): MutableList<Channel> {
            return if (categories.size > 1) categories[1].channels else ArrayList()
        }

        /** The channels hidden everywhere (LiveHide): out of All channels, in `everyone`. */
        @JvmField var away: Set<Int> = Collections.emptySet()
        /** Every channel, the hidden ones too; null: none is hidden. */
        @JvmField var everyone: MutableList<Channel>? = null

        fun every(): MutableList<Channel> {
            return everyone ?: all()
        }

        /** Each of the provider's channel ids to the channel that shows it (a merged one for its sources). */
        @JvmField val byId: MutableMap<Int, Channel> = HashMap()

        /** Each category's country (LiveCountry.categories), worked out off the screen's thread; null: not yet. */
        @JvmField var countries: MutableMap<String, String>? = null

        /** The channel showing provider channel `id` (a favorite or a recent one saved before merging finds it too), or null. */
        fun find(id: Int): Channel? {
            return byId[id]
        }

        /**
         * The list as it is now, for another thread to walk: the screen goes on changing its own (History, Smart
         * channels, favorites, hidden categories), and a walk through that closed Live TV with a
         * ConcurrentModificationException. The same channels, in lists of its own. On the screen's thread.
         */
        fun still(): Lineup {
            val out = Lineup()
            out.at = at
            out.version = version
            out.format = format
            for (cg in categories) {
                val n = Category()
                n.id = cg.id
                n.name = cg.name
                n.channels.addAll(cg.channels)
                out.categories.add(n)
            }
            out.byId.putAll(byId)
            out.away = away
            out.everyone = everyone?.let { ArrayList(it) }
            out.countries = countries
            return out
        }
    }

    /** The saved list's current version: 2 added the catch-up days. */
    const val LIST_VERSION = 2

    /** The favorites' category (first in the list, even while empty). */
    const val FAVORITES = "fav"

    // The login and the favorites live in small private files rather than SharedPreferences: the home screen (:home)
    // reads them too, and SharedPreferences are cached per process (a sign-in in :live wouldn't reach it).
    /** What kind of playlist the login is: Xtream Codes, an M3U link, or a MAG (Stalker) portal. */
    const val XTREAM = "xtream"
    const val M3U = "m3u"
    const val MAG = "mag"

    private class Login {
        /** M3U: server is the playlist's link, epg its guide's. MAG: server is the portal's API, mac its MAC. */
        var kind = XTREAM
        var server = ""
        var user = ""
        var pass = ""
        var format = "ts"
        var zone = ""
        var epg = ""
        var mac = ""
        /** How many streams the account may play at once (user_info.max_connections); 0: not known yet. */
        var max = 0
    }

    private fun login(c: Context): Login {
        val l = Login()
        val f = loginFile(c)
        if (!f.exists()) migrate(c)
        if (!f.exists()) return l
        try {
            FileInputStream(f).use { input ->
                val o = JSONObject(read(input))
                l.server = o.optString("server")
                l.user = o.optString("user")
                l.pass = o.optString("pass")
                l.format = o.optString("format", "ts")
                l.zone = o.optString("zone")
                l.max = o.optInt("max")
                l.kind = o.optString("kind", XTREAM)
                l.epg = o.optString("epg")
                l.mac = o.optString("mac")
            }
        } catch (e: IOException) {
            AppLog.w("live: login unreadable")
        } catch (e: JSONException) {
            AppLog.w("live: login unreadable")
        }
        return l
    }

    @Throws(IOException::class)
    private fun saveLogin(c: Context, l: Login) {
        try {
            write(loginFile(c), JSONObject().put("server", l.server).put("user", l.user).put("pass", l.pass)
                .put("format", l.format).put("zone", l.zone).put("max", l.max).put("kind", l.kind).put("epg", l.epg)
                .put("mac", l.mac).toString())
        } catch (e: JSONException) {
            throw IOException(e.message)
        }
    }

    /** A login saved by the first version (in SharedPreferences) moves to the file once. */
    private fun migrate(c: Context) {
        val old = c.getSharedPreferences("live", Context.MODE_PRIVATE)
        if (old.getString("server", "")!!.isEmpty()) return
        val l = Login()
        l.server = old.getString("server", "")!!
        l.user = old.getString("user", "")!!
        l.pass = old.getString("pass", "")!!
        l.format = old.getString("format", "ts")!!
        try {
            saveLogin(c, l)
            old.edit().clear().commit()
        } catch (ignored: IOException) {
        }
    }

    @JvmStatic
    fun signedIn(c: Context): Boolean {
        val l = login(c)
        if (l.kind == M3U) return !l.server.isEmpty()
        if (l.kind == MAG) return !l.server.isEmpty() && !l.mac.isEmpty()
        return !l.server.isEmpty() && !l.user.isEmpty()
    }

    @JvmStatic
    fun kind(c: Context): String { return login(c).kind }

    /** M3U: the guide link typed; MAG: the MAC; Xtream: "" (the sign-in screen's second field). */
    @JvmStatic
    fun second(c: Context): String {
        val l = login(c)
        return if (l.kind == M3U) l.epg else if (l.kind == MAG) l.mac else l.user
    }

    /** Signed in, with a channel list: Live TV opens straight on the channels (the home screen's Live TV button). */
    @JvmStatic
    fun ready(c: Context): Boolean {
        return loginFile(c).exists() && listFile(c).exists()
    }

    @JvmStatic
    fun server(c: Context): String { return login(c).server }

    /** The account as the lists name it: Xtream's user, "M3U", or the MAG's MAC. */
    @JvmStatic
    fun user(c: Context): String {
        val l = login(c)
        return if (l.kind == M3U) "M3U" else if (l.kind == MAG) "MAG " + l.mac else l.user
    }

    @JvmStatic
    fun signOut(c: Context) {
        loginFile(c).delete()
        listFile(c).delete()
        favoritesFile(c).delete()     // another provider numbers its channels differently
        recentFile(c).delete()
        c.getSharedPreferences("live", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // MARK: - Favorites

    /** The favorite channels, in the order they were added (what the home screen's Live TV row shows). */
    @JvmStatic
    fun favorites(c: Context): MutableList<Channel> {
        val out: MutableList<Channel> = ArrayList()
        val f = favoritesFile(c)
        if (!f.exists()) return out
        try {
            FileInputStream(f).use { input ->
                val a = JSONArray(read(input))
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i)
                    if (o != null) out.add(channel(o))
                }
            }
        } catch (e: IOException) {
            AppLog.w("live: favorites unreadable")
        } catch (e: JSONException) {
            AppLog.w("live: favorites unreadable")
        }
        return out
    }

    @JvmStatic
    fun setFavorite(c: Context, ch: Channel, on: Boolean) {
        LiveLock.run(c, Runnable {
            val list = favorites(c)
            for (i in list.size - 1 downTo 0) if (list[i].id == ch.id) list.removeAt(i)
            if (on) list.add(ch)
            saveFavorites(c, list)
        })
    }

    /** The favorites in this order (Live TV's settings reorder them; the home screen's row follows). */
    @JvmStatic
    fun saveFavorites(c: Context, list: List<Channel>) {
        val a = JSONArray()
        try {
            for (f in list) a.put(json(f))
            write(favoritesFile(c), a.toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the favorites")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't save the favorites")
        }
    }

    // MARK: - Recently watched (the home screen's On now row, after the favorites)

    /** The channels watched lately, the latest first. */
    @JvmStatic
    fun recent(c: Context): MutableList<Channel> {
        val out: MutableList<Channel> = ArrayList()
        val f = recentFile(c)
        if (!f.exists()) return out
        try {
            FileInputStream(f).use { input ->
                val a = JSONArray(read(input))
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i)
                    if (o != null) out.add(channel(o))
                }
            }
        } catch (e: IOException) {
            AppLog.w("live: recent channels unreadable")
        } catch (e: JSONException) {
            AppLog.w("live: recent channels unreadable")
        }
        return out
    }

    /** `ch` was just watched: first in the recent ones. Background thread. */
    @JvmStatic
    fun watched(c: Context, ch: Channel) {
        LiveLock.run(c, Runnable {
            val list = recent(c)
            for (i in list.size - 1 downTo 0) if (list[i].id == ch.id) list.removeAt(i)
            list.add(0, ch)
            saveRecent(c, list)
        })
    }

    /** `id` out of History. */
    @JvmStatic
    fun removeRecent(c: Context, id: Int) {
        LiveLock.run(c, Runnable {
            val list = recent(c)
            for (i in list.size - 1 downTo 0) if (list[i].id == id) list.removeAt(i)
            saveRecent(c, list)
        })
    }

    /** History emptied. */
    @JvmStatic
    fun clearRecent(c: Context) {
        LiveLock.run(c, Runnable {
            saveRecent(c, ArrayList())
            LiveWatchTime.clear(c)
        })
    }

    /** History down to the number of channels picked in the settings (as one is watched, or the number changes). */
    @JvmStatic
    fun trimRecent(c: Context) {
        LiveLock.run(c, Runnable {
            val list = recent(c)
            if (list.size > LiveOptions.historyMax(c)) saveRecent(c, list)
        })
    }

    private fun saveRecent(c: Context, list: MutableList<Channel>) {
        val max = LiveOptions.historyMax(c)
        while (list.size > max) list.removeAt(list.size - 1)
        val a = JSONArray()
        try {
            for (r in list) a.put(json(r))
            write(recentFile(c), a.toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the recent channels")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't save the recent channels")
        }
    }

    private fun recentFile(c: Context): File {
        return File(c.filesDir, "live-recent.json")
    }

    /** The provider's stream format ("ts" or "m3u8"). */
    @JvmStatic
    fun format(c: Context): String {
        return login(c).format
    }

    @JvmStatic
    @Throws(JSONException::class)
    fun json(ch: Channel): JSONObject {
        // The provider's own logo (another source's is picked again from the setting where it's shown).
        return JSONObject().put("id", ch.id).put("num", ch.num).put("name", ch.name)
            .put("logo", if (ch.providerLogo != null) ch.providerLogo else ch.logo)
            .put("epg", ch.epg).put("cat", ch.category).put("arch", ch.archive).put("url", ch.url)
            .put("cu", ch.catchupMode).put("cus", ch.catchupSource)
    }

    @JvmStatic
    fun channel(o: JSONObject): Channel {
        val ch = Channel()
        ch.id = o.optInt("id")
        ch.num = o.optInt("num")
        ch.name = o.optString("name")
        ch.logo = o.optString("logo")
        ch.epg = o.optString("epg")
        ch.category = o.optString("cat")
        ch.archive = o.optInt("arch")
        ch.url = o.optString("url")
        ch.catchupMode = o.optString("cu")
        ch.catchupSource = o.optString("cus")
        return ch
    }

    @JvmStatic
    @Throws(IOException::class)
    fun write(f: File, text: String) {
        val tmp = File(f.path + "." + android.os.Process.myPid() + "." + Thread.currentThread().id + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(StandardCharsets.UTF_8))
            out.fd.sync()
        }
        if (!tmp.renameTo(f)) {
            tmp.delete()
            throw IOException("couldn't save " + f.name)
        }
    }

    /** On this thread, another playlist's login than the one in use (a recording going on from it). */
    private val OTHER = ThreadLocal<File>()

    fun interface Ask<T> {
        @Throws(IOException::class)
        fun get(): T
    }

    /** `ask` with the login in `login` (null: the one in use). */
    @JvmStatic
    @Throws(IOException::class)
    fun <T> `as`(login: File?, ask: Ask<T>): T {
        if (login == null) return ask.get()
        OTHER.set(login)
        try {
            return ask.get()
        } finally {
            OTHER.remove()
        }
    }

    private fun loginFile(c: Context): File {
        val other = OTHER.get()
        if (other != null) return other
        return File(c.filesDir, "live-login.json")
    }

    /** When the favorites last changed. */
    @JvmStatic
    fun favoritesStamp(c: Context): Long {
        val f = favoritesFile(c)
        return if (f.exists()) f.lastModified() * 31 + f.length() else 0
    }

    private fun favoritesFile(c: Context): File {
        return File(c.filesDir, "live-favorites.json")
    }

    /** "provider.tv:8080" → "http://provider.tv:8080" (no trailing slash). */
    @JvmStatic
    fun normalize(server: String?): String {
        var s = server?.jtrim() ?: ""
        while (s.endsWith("/")) s = s.substring(0, s.length - 1)
        if (s.endsWith("/player_api.php")) s = s.substring(0, s.length - "/player_api.php".length)
        if (!s.isEmpty() && !s.matches(Regex("(?i)^https?://.*"))) s = "http://$s"
        return s
    }

    /**
     * Checks the login with the provider and keeps it when it works. Background thread. Throws with a message for the
     * person (wrong password, expired account, server unreachable).
     */
    @JvmStatic
    @Throws(IOException::class)
    fun signIn(c: Context, server: String?, user: String?, pass: String?) {
        val base = normalize(server)
        if (base.isEmpty() || user!!.jtrim().isEmpty() || pass!!.isEmpty()) {
            throw IOException(Ui.tr("Preencha o servidor, o usuário e a senha.", "Fill in the server, username and password."))
        }
        val info: JSONObject
        try {
            info = JSONObject(get(api(base, user.jtrim(), pass, null)))
        } catch (e: JSONException) {
            throw IOException(Ui.tr("O servidor não respondeu como um Xtream Codes.", "The server didn't answer like an Xtream Codes server."))
        }
        val u = info.optJSONObject("user_info")
        if (u == null || u.optInt("auth", 0) != 1) {
            throw IOException(Ui.tr("O provedor recusou o usuário ou a senha.", "The provider rejected the username or password."))
        }
        val status = u.optString("status", "Active")
        if (!status.equals("Active", ignoreCase = true)) {
            throw IOException(Ui.tr("A conta não está ativa: ", "The account isn't active: ") + status)
        }
        val l = Login()
        l.server = base
        l.user = user.jtrim()
        l.pass = pass
        l.format = format(u.optJSONArray("allowed_output_formats"))
        l.zone = zoneOf(info)
        l.max = u.optInt("max_connections", 0)
        saveLogin(c, l)
    }

    /** An M3U playlist's link (and its guide's, optional): checked by reading it. Background thread. */
    @JvmStatic
    @Throws(IOException::class)
    fun signInM3u(c: Context, link: String?, guide: String?) {
        var url = link?.jtrim() ?: ""
        if (url.isEmpty()) throw IOException(Ui.tr("Preencha o link da lista.", "Fill in the playlist link."))
        if (!url.matches(Regex("(?i)^https?://.*"))) url = "http://$url"
        val p = LiveM3u.parse(get(url))
        val l = Login()
        l.kind = M3U
        l.server = url
        l.epg = if (guide == null || guide.jtrim().isEmpty()) p.guide else guide.jtrim()
        saveLogin(c, l)
    }

    /** A MAG portal's address and MAC: the portal found and asked. Background thread. */
    @JvmStatic
    @Throws(IOException::class)
    fun signInMag(c: Context, portal: String?, typedMac: String?) {
        val mac = LiveMag.mac(typedMac) ?: throw IOException(Ui.tr("O MAC tem 12 letras e números, como 00:1A:79:12:34:56.",
            "A MAC has 12 letters and digits, like 00:1A:79:12:34:56."))
        val endpoint = LiveMag.endpoint(portal, mac)
        LiveMag.signIn(endpoint, mac)
        val l = Login()
        l.kind = MAG
        l.server = endpoint
        l.mac = mac
        saveLogin(c, l)
    }

    /** MPEG-TS when allowed (it starts faster), else HLS. */
    private fun format(allowed: JSONArray?): String {
        if (allowed == null || allowed.length() == 0) return "ts"
        var ts = false
        var hls = false
        for (i in 0 until allowed.length()) {
            val f = allowed.optString(i).lowercase(Locale.ROOT)
            ts = ts or (f == "ts")
            hls = hls or (f == "m3u8")
        }
        return if (ts || !hls) "ts" else "m3u8"
    }

    /** The saved lineup, or null. Background thread (the list can hold thousands of channels). */
    /** The saved list (its JSON, read only), kept in this process for the same file (its time and size): read once, not every opening. */
    private var savedJson: JSONObject? = null
    private var savedStamp: Long = -1
    /**
     * The saved list read and merged (before Hide everywhere and the favorites), kept in this process for the same file,
     * merging and language; every caller gets its own copy, which it may change. Reading and merging 12,000 channels took over a
     * second, and Live TV did it three times as it opened (the list, the hidden channels, what's followed), the home
     * screen's Search at each letter typed. Favorites are added to each copy.
     */
    private var savedLineup: Lineup? = null
    private var savedLineupKey = ""

    @JvmStatic
    fun saved(c: Context): Lineup? {
        val f = listFile(c)
        if (!f.exists()) return null
        try {
            val copy: Lineup
            synchronized(this) {
                copy = copyOf(merged(c, f))
            }
            LiveChannelEdits.apply(c, copy)      // names and numbers changed by hand: on Home and in Search too
            addFavorites(copy, favorites(c))
            return LiveHide.apply(c, copy)
        } catch (e: IOException) {
            AppLog.w("live: saved list unreadable: " + e.message)
            return null
        } catch (e: JSONException) {
            AppLog.w("live: saved list unreadable: " + e.message)
            return null
        } catch (e: RuntimeException) {
            AppLog.w("live: saved list unreadable: " + e.message)
            return null
        }
    }

    /** The saved list read and merged into this process's memory now (Live TV opening), for saved() to copy. Background thread. */
    @JvmStatic
    fun warm(c: Context) {
        val f = listFile(c)
        if (!f.exists()) return
        try {
            synchronized(this) { merged(c, f) }
        } catch (e: IOException) {
            AppLog.w("live: saved list unreadable: " + e.message)
        } catch (e: JSONException) {
            AppLog.w("live: saved list unreadable: " + e.message)
        } catch (e: RuntimeException) {
            AppLog.w("live: saved list unreadable: " + e.message)
        }
    }

    /** The merged list kept for list file `f` as it is now (kept in memory, else in its file, else read and merged). Under this object's lock. */
    @Throws(IOException::class, JSONException::class)
    private fun merged(c: Context, f: File): Lineup {
        val stamp = f.lastModified() * 31 + f.length()
        val format = login(c).format
        val separate = mergeKeeping(c)
        val key = lineupKey(stamp, format, separate, Ui.language)
        val had = savedLineup
        if (had != null && savedLineupKey == key) return had
        // Another process (or Live TV's last opening) merged it already: as it kept it.
        val kept = LiveLineupFile.file(f)
        var l = LiveLineupFile.read(kept, key)
        if (l == null) {
            if (savedJson == null || savedStamp != stamp) {
                FileInputStream(f).use { input -> savedJson = JSONObject(read(input)) }
                savedStamp = stamp
            }
            val made = parse(savedJson!!, format, emptyList(), separate)
            l = made
            Thread({ LiveLineupFile.write(kept, key, made) }, "lineup-keep").start()
        }
        savedLineup = l
        savedLineupKey = key
        return l
    }

    /**
     * What Live TV's prepared list (LiveLineupFile.preparedFile) is first shown for: the merged list's key, the favorites,
     * the profile watching and Kids. Anything else that changes it (edits, groups, logos, guide names) is caught after
     * it shows, by preparing the list again and comparing. "" without a list.
     */
    @JvmStatic
    fun preparedKey(c: Context): String {
        val f = listFile(c)
        if (!f.exists()) return ""
        val stamp = f.lastModified() * 31 + f.length()
        return lineupKey(stamp, login(c).format, mergeKeeping(c), Ui.language) + "|fav" + favoritesStamp(c) +
            "|who" + LiveProfiles.active(c).id + "|kids" + LiveProfiles.kids(c) +
            "|out" + LiveOptions.hiddenChannels(c).hashCode()
    }

    /** What a merged list depends on, as one string: the same key, the same list. Pure. */
    @JvmStatic
    fun lineupKey(stamp: Long, format: String, separate: Set<String>?, language: String?): String {
        val b = StringBuilder().append(stamp).append('|').append(format).append('|').append(language).append('|')
        if (separate == null) b.append("unmerged") else for (k in separate.sorted()) b.append(k.length).append(':').append(k)
        return b.toString()
    }

    /**
     * The favorites into `l`'s Favorites, as the provider lists them now (a channel it dropped drops out), in the order
     * they were added (a merged one once). Pure.
     */
    @JvmStatic
    fun addFavorites(l: Lineup, favorites: List<Channel>) {
        val favs = l.categories.firstOrNull { it.id == FAVORITES } ?: return
        for (f in favorites) {
            val ch = l.byId[f.id]
            if (ch != null && !favs.channels.contains(ch)) favs.channels.add(ch)
        }
    }

    /**
     * A deep copy of `l`: its own categories and channels (a merged channel's sources too), each copied once, so a
     * channel in two categories is still one channel. Pure.
     */
    @JvmStatic
    fun copyOf(l: Lineup): Lineup {
        val made = java.util.IdentityHashMap<Channel, Channel>(l.byId.size * 2)
        fun one(ch: Channel): Channel {
            made[ch]?.let { return it }
            val n = Channel()
            n.id = ch.id
            n.num = ch.num
            n.archive = ch.archive
            n.catchupMode = ch.catchupMode
            n.catchupSource = ch.catchupSource
            n.name = ch.name
            n.logo = ch.logo
            n.epg = ch.epg
            n.category = ch.category
            n.providerLogo = ch.providerLogo
            n.key = ch.key
            n.quality = ch.quality
            n.hevc = ch.hevc
            n.badge = ch.badge
            n.group = ch.group
            n.url = ch.url
            n.smart = ch.smart
            made[ch] = n
            val src = ch.sources
            if (src != null) n.sources = src.map { one(it) }
            return n
        }
        val out = Lineup()
        out.at = l.at
        out.version = l.version
        out.format = l.format
        for (cg in l.categories) {
            val n = Category()
            n.id = cg.id
            n.name = cg.name
            for (ch in cg.channels) n.channels.add(one(ch))
            out.categories.add(n)
        }
        for ((id, ch) in l.byId) out.byId[id] = one(ch)
        out.away = l.away
        val every = l.everyone
        if (every != null) out.everyone = every.mapTo(ArrayList(every.size)) { one(it) }
        return out
    }

    /** Fetches the categories and channels from the provider and saves them. Background thread. */
    /** The list just fetched, unless another playlist came into use while it was (its files are there now). */
    @Throws(IOException::class)
    private fun saveList(c: Context, was: Login, list: String, channels: Int) {
        synchronized(LivePlaylists) {
            val now = login(c)
            if (now.kind != was.kind || now.server != was.server || now.user != was.user || now.mac != was.mac) {
                throw IOException("another playlist is in use now")
            }
            // No channels from the provider (a hiccup on its side, the account for a moment): the list it had stays. Saved
            // over it, Live TV had no channels at all until the next read, 12 hours on.
            val had = savedChannels(c)
            AppLog.w("live: list read: " + channels + " channels" + (if (channels == 0 && had > 0) ", kept the last one ($had)" else ""))
            if (keepOld(channels, had)) throw IOException(Ui.tr(
                "O provedor não enviou canais agora. A última lista foi mantida.",
                "The provider sent no channels just now. The last list was kept."))
            write(listFile(c), list)
        }
    }

    /** A list just read replaces the saved one unless it came with no channels and the saved one has some. Pure. */
    @JvmStatic
    fun keepOld(fresh: Int, saved: Int): Boolean {
        return fresh == 0 && saved > 0
    }

    /** How many channels the saved list has (0: none, or no list). */
    @JvmStatic
    fun savedChannels(c: Context): Int {
        val f = listFile(c)
        if (!f.exists()) return 0
        try {
            FileInputStream(f).use { input ->
                val a = JSONObject(read(input)).optJSONArray("channels")
                return a?.length() ?: 0
            }
        } catch (e: IOException) {
            return 0
        } catch (e: JSONException) {
            return 0
        } catch (e: RuntimeException) {
            return 0
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun fetch(c: Context): Lineup {
        val l = login(c)
        val base = l.server
        val user = l.user
        val pass = l.pass
        if (base.isEmpty()) throw IOException("not signed in")
        if (l.kind != XTREAM) {
            try {
                val all: JSONObject
                if (l.kind == M3U) {
                    val body = get(base)
                    val p = LiveM3u.parse(body)
                    all = p.list!!
                    VodCatalog.fromM3u(c, body)
                    if (l.epg.isEmpty() && !p.guide.isEmpty()) {     // the list gained a guide link
                        l.epg = p.guide
                        synchronized(LivePlaylists) {
                            if (login(c).server == l.server) saveLogin(c, l)
                        }
                    }
                } else {
                    all = LiveMag.fetch(base, l.mac)
                }
                all.put("at", System.currentTimeMillis()).put("v", LIST_VERSION)
                val got = all.optJSONArray("channels")
                saveList(c, l, all.toString(), got?.length() ?: 0)
                return LiveHide.apply(c, parse(all, l.format, favorites(c), mergeKeeping(c)))!!
            } catch (e: JSONException) {
                throw IOException(e.message)
            }
        }
        try {
            val cats = JSONArray(get(api(base, user, pass, "get_live_categories")))
            val streams = JSONArray(get(api(base, user, pass, "get_live_streams")))
            // Saved compact: only what Live TV uses.
            val outCats = JSONArray()
            val outChannels = JSONArray()
            for (i in 0 until cats.length()) {
                val o = cats.optJSONObject(i) ?: continue
                outCats.put(JSONObject().put("id", o.optString("category_id")).put("name", o.optString("category_name")))
            }
            for (i in 0 until streams.length()) {
                val o = streams.optJSONObject(i)
                if (o == null || o.optInt("stream_id", 0) <= 0) continue
                outChannels.put(JSONObject().put("id", o.optInt("stream_id")).put("num", o.optInt("num", i + 1))
                    .put("name", o.optString("name")).put("logo", clean(o.optString("stream_icon")))
                    .put("epg", clean(o.optString("epg_channel_id"))).put("cat", o.optString("category_id"))
                    .put("arch", if (o.optInt("tv_archive", 0) == 1) Math.max(1, o.optInt("tv_archive_duration", 1)) else 0))
            }
            val all = JSONObject().put("categories", outCats).put("channels", outChannels)
                .put("at", System.currentTimeMillis()).put("v", LIST_VERSION)
            saveList(c, l, all.toString(), outChannels.length())
            return LiveHide.apply(c, parse(all, l.format, favorites(c), mergeKeeping(c)))!!
        } catch (e: JSONException) {
            throw IOException(Ui.tr("A lista de canais veio num formato inesperado.", "The channel list came in an unexpected format."))
        }
    }

    /** A program in the guide: from `start` to `end` (ms, UTC), its title and synopsis. */
    class Program {
        @JvmField var start: Long = 0
        @JvmField var end: Long = 0
        @JvmField var title = ""
        @JvmField var about = ""
        /** The show's picture (the full guide's icon), "" without one. */
        @JvmField var icon = ""
        /** A new episode, a live broadcast (the guide's marks, taken out of the title: the badges). */
        @JvmField var fresh = false
        @JvmField var live = false
        /** Shown before (the full guide's previously-shown): the guide's REPEAT tag. */
        @JvmField var repeat = false
        /** A season's or a series' first episode, its last (LiveTags). */
        @JvmField var premiere = false
        @JvmField var finale = false
        /** The episode's own title (the full guide's sub-title), "" without one: the tile's second line. */
        @JvmField var sub = ""
        /** The age it's rated for (the full guide's rating: TV-14 is 14, R 17, 18 18…), -1 when it has none. */
        @JvmField var age = -1
        /** The channel's country (LiveFacts.land), "" when not known. */
        @JvmField var land = ""
        /** LiveFacts': the marks as the guide had them (-1: not looked at yet), when it was last settled and asked about. */
        @JvmField var said = -1
        @JvmField var settled = 0
        @JvmField var wanted = 0
        /** Called NEW, but it first aired before: neither shows. */
        @JvmField var doubt = false
        /** In a Smart channel's row: the real channel that has it; null everywhere else. */
        @JvmField var via: Channel? = null
    }

    private val MARK_BRACKET =
        Pattern.compile("(?i)\\s*[\\[(](new|live|premiere|en vivo|ao vivo|en directo|directo|en direct|diretta|in diretta|repeat|rpt|rerun|recorded)[\\])]\\s*")
    private val REPEAT_MARKS: Set<String> = HashSet(Arrays.asList("repeat", "rpt", "rerun", "recorded"))
    private val MARK_PREFIX =
        Pattern.compile("(?i)^(new|live|premiere)\\s*[:|\\-–]\\s*")
    private val SPACES = Pattern.compile("\\s{2,}")

    /** Two spaces of any kind side by side (what SPACES is for). */
    private fun spaced(t: String): Boolean {
        var before = false
        for (ch in t) {
            val space = ch <= ' ' || ch.code > 127 && Character.isSpaceChar(ch) || ch == '\u0085'
            if (space && before) return true
            before = space
        }
        return false
    }

    /**
     * The new and live marks providers put in titles: superscripts (ᴺᵉʷ, ᴸᶦᵛᵉ), in brackets ("(New)", "[LIVE]") or
     * first ("LIVE: …"). They come out of the title and set the flags (only ever on: running it twice is the same).
     * It runs for every show of a guide (400,000): each pattern only on a title that has what it starts with.
     */
    @JvmStatic
    fun mark(p: Program) {
        // The episode line: many guides send it as the description's own short first line ("S03 E09 Vae Victis").
        @Suppress("SENSELESS_COMPARISON")
        if (p.sub.isEmpty() && p.about != null) {
            val nl = p.about.indexOf('\n')
            if (nl > 0 && nl <= 90) p.sub = p.about.substring(0, nl).jtrim()
        }
        var t: String? = p.title
        if (t == null || t.isEmpty()) return
        var out: StringBuilder? = null
        var i = 0
        while (i < t.length) {
            var j = i
            while (j < t.length && t[j].code > 127 && Character.getType(t[j]) == Character.MODIFIER_LETTER.toInt()) j++
            if (j - i >= 3) {      // a run of superscript letters: a mark when it reads as one
                val w = Normalizer.normalize(t.substring(i, j), Normalizer.Form.NFKC)
                    .replace('ɪ', 'i').lowercase(Locale.ROOT)
                val fresh = w == "new" || w == "premiere"
                val live = w == "live"
                if (fresh || live) {
                    p.fresh = p.fresh or fresh
                    p.live = p.live or live
                    if (out == null) out = StringBuilder(t.substring(0, i))
                    i = j
                    continue
                }
            }
            if (j > i) {
                out?.append(t, i, j)
                i = j
                continue
            }
            out?.append(t[i])
            i++
        }
        if (out != null) t = out.toString()
        if (t.indexOf('(') >= 0 || t.indexOf('[') >= 0) {
            val m = MARK_BRACKET.matcher(t)
            while (m.find()) {
                val w = m.group(1)!!.lowercase(Locale.ROOT)
                if (w == "new" || w == "premiere") p.fresh = true
                else if (REPEAT_MARKS.contains(w)) p.repeat = true
                else p.live = true
            }
            t = m.replaceAll(" ")!!
        }
        if (!t.isEmpty() && "nlpNLP".indexOf(t[0]) >= 0) {
            val m = MARK_PREFIX.matcher(t)
            if (m.find()) {
                if (m.group(1)!!.equals("live", ignoreCase = true)) p.live = true
                else p.fresh = true
                t = t.substring(m.end())
            }
        }
        t = (if (spaced(t)) SPACES.matcher(t).replaceAll(" ") else t).jtrim()
        // "WDAY News Encore" (a song's title has its dash: "Artist – Encore").
        if ((t.endsWith(" Encore") || t.endsWith(" Repeat")) && t.indexOf('–') < 0) p.repeat = true
        if (!t.isEmpty()) p.title = t
    }

    /**
     * The channel's guide for Live TV: on a channel with catch-up, its past days too (the provider's full table,
     * get_simple_data_table, kept to the catch-up days and the next half day); else from now on (the short guide).
     * Background thread.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun guide(c: Context, ch: Channel, limit: Int): MutableList<Program> {
        if (kind(c) != XTREAM) {      // M3U: the full guide only; MAG: the portal's
            if (kind(c) == MAG) return programs(c, ch.id, limit)
            val now = System.currentTimeMillis()
            val back = Math.max(3 * 3600_000L, ch.archive * 24 * 3600_000L)      // as far as its catch-up goes
            val full = XmltvStore.programs(c, ch.epg, now - back, now + 24 * 3600_000L)
            return full ?: ArrayList()
        }
        if (ch.archive <= 0) return programs(c, ch.id, limit)
        val l = login(c)
        val url = api(l.server, l.user, l.pass, "get_simple_data_table") + "&stream_id=" + ch.id
        val now = System.currentTimeMillis()
        val from = now - ch.archive * 24 * 3600_000L
        val to = now + 12 * 3600_000L
        val out = listings(get(url), from, to, LiveOptions.guideShift(c))
        if (out.isEmpty()) return programs(c, ch.id, limit)     // a server without the full table
        return out
    }

    /**
     * What's on the channel from now on: up to `limit` programs, in order (the provider's short guide, get_short_epg).
     * Empty when the provider has no guide for it. Background thread.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun programs(c: Context, streamId: Int, limit: Int): MutableList<Program> {
        val l = login(c)
        if (l.kind == MAG) {
            val shift = LiveOptions.guideShift(c)
            val out = LiveMag.programs(l.server, l.mac, streamId, limit)
            for (p in out) {
                p.start += shift
                p.end += shift
            }
            return out
        }
        if (l.kind == M3U) return ArrayList()     // its guide is the full one (XMLTV), by guide id
        val url = api(l.server, l.user, l.pass, "get_short_epg") +
            "&stream_id=" + streamId + "&limit=" + limit
        return listings(get(url), 0, Long.MAX_VALUE, LiveOptions.guideShift(c))
    }

    /** A channel's guide as saved on the TV: when it was fetched and its programs. */
    class SavedGuide {
        @JvmField var at: Long = 0
        @JvmField val programs: MutableList<Program> = ArrayList()
    }

    /** The channel's saved guide, or null (never saved, or unreadable). Background thread. */
    @JvmStatic
    fun savedGuide(c: Context, streamId: Int): SavedGuide? {
        val f = guideFile(c, streamId)
        if (!f.exists()) return null
        try {
            FileInputStream(f).use { input ->
                val o = JSONObject(read(input))
                val g = SavedGuide()
                g.at = o.optLong("at")
                val list = o.optJSONArray("p")
                var i = 0
                while (list != null && i < list.length()) {
                    val e = list.optJSONArray(i)
                    i++
                    if (e == null) continue
                    val p = Program()
                    p.start = e.optLong(0)
                    p.end = e.optLong(1)
                    p.title = e.optString(2)
                    p.about = e.optString(3)
                    val marks = e.optInt(4)
                    p.fresh = (marks and 1) != 0
                    p.live = (marks and 2) != 0
                    p.repeat = (marks and 4) != 0
                    p.premiere = (marks and 8) != 0
                    p.finale = (marks and 16) != 0
                    mark(p)
                    g.programs.add(p)
                }
                return g
            }
        } catch (e: IOException) {
            return null
        } catch (e: JSONException) {
            return null
        }
    }

    /** Keeps the channel's guide on the TV (the cache: Android may clear it, it's fetched again then). */
    @JvmStatic
    fun saveGuide(c: Context, streamId: Int, programs: List<Program>, at: Long) {
        try {
            val list = JSONArray()
            for (p in programs) {
                list.put(JSONArray().put(p.start).put(p.end).put(p.title).put(p.about)
                    .put(LiveFacts.marks(p)))
            }
            val f = guideFile(c, streamId)
            f.parentFile!!.mkdirs()
            write(f, JSONObject().put("at", at).put("p", list).toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't save a guide")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't save a guide")
        }
    }

    /** Signed out: the saved guides were that provider's. */
    @JvmStatic
    fun clearGuides(c: Context) {
        val files = File(c.cacheDir, "live-epg").listFiles()
        if (files != null) for (f in files) f.delete()
    }

    private fun guideFile(c: Context, streamId: Int): File {
        return File(File(c.cacheDir, "live-epg"), "$streamId.json")
    }

    /**
     * The programs in a guide answer, moved by `shift` (the guide offset), that end after `from` and start before `to`,
     * in order, without overlaps.
     */
    private fun listings(body: String, from: Long, to: Long, shift: Long): MutableList<Program> {
        val out: MutableList<Program> = ArrayList()
        val list: JSONArray?
        try {
            list = JSONObject(body).optJSONArray("epg_listings")
        } catch (e: JSONException) {
            return out     // some servers answer [] or nothing for a channel without a guide
        }
        var i = 0
        while (list != null && i < list.length()) {
            val e = list.optJSONObject(i)
            i++
            if (e == null) continue
            val p = Program()
            p.start = e.optLong("start_timestamp", 0) * 1000
            p.end = e.optLong("stop_timestamp", e.optLong("end_timestamp", 0)) * 1000
            if (p.start <= 0 || p.end <= p.start) continue
            p.start += shift
            p.end += shift
            if (p.end <= from || p.start >= to) continue
            p.title = text(e.optString("title"))
            p.about = text(e.optString("description"))
            mark(p)
            out.add(p)
        }
        Collections.sort(out) { a, b -> java.lang.Long.compare(a.start, b.start) }
        // The full table can list a program twice (two guide sources): the first one at each time wins.
        for (k in out.size - 1 downTo 1) if (out[k].start < out[k - 1].end) out.removeAt(k)
        return out
    }

    /** Xtream sends the guide's text in Base64 (most servers); plain text from the others stays as it is. */
    private fun text(s: String?): String {
        if (s == null || s.isEmpty() || s == "null") return ""
        try {
            val decoded = String(android.util.Base64.decode(s, android.util.Base64.DEFAULT), StandardCharsets.UTF_8).jtrim()
            if (!decoded.isEmpty() && decoded.indexOf('�') < 0 && !decoded.matches(Regex("(?s).*[\\x00-\\x08\\x0E-\\x1F].*"))) return decoded
        } catch (ignored: IllegalArgumentException) {
        }
        return s.jtrim()
    }

    /** The provider's full guide (XMLTV) address (it carries the login: never logged). */
    @JvmStatic
    fun xmltvUrl(c: Context): String {
        val l = login(c)
        if (l.kind != XTREAM) return if (l.kind == M3U) l.epg else ""
        return l.server + "/xmltv.php?username=" + Uri.encode(l.user) + "&password=" + Uri.encode(l.pass)
    }

    /** One of the provider's questions (it carries the login: never logged). */
    @JvmStatic
    fun apiUrl(c: Context, action: String): String {
        val l = login(c)
        return api(l.server, l.user, l.pass, action)
    }

    /** The account in use, as its files on the TV are named: nothing of it can be read back. */
    @JvmStatic
    fun accountId(c: Context): String {
        val l = login(c)
        return VodIndex.account(l.kind, l.server, if (l.kind == MAG) l.mac else l.user)
    }

    /** A film's or an episode's address (it carries the login: never logged); an M3U playlist's is its `ref`. */
    @JvmStatic
    fun vodUrl(c: Context, episode: Boolean, ref: String, ext: String): String {
        val l = login(c)
        if (l.kind == M3U) return ref
        return l.server + (if (episode) "/series/" else "/movie/") + Uri.encode(l.user) + "/" + Uri.encode(l.pass) + "/" + ref + "." + ext.ifEmpty { "mp4" }
    }

    /** The channel's stream address (it carries the login: never logged). */
    @JvmStatic
    fun streamUrl(c: Context, ch: Channel, format: String?): String {
        val l = login(c)
        if (l.kind == M3U) return ch.url
        if (l.kind == MAG) return LiveMag.SCHEME + ch.url      // asked for as it plays (resolve)
        return l.server + "/live/" + Uri.encode(l.user) + "/" + Uri.encode(l.pass) + "/" + ch.id + "." + format
    }

    /**
     * A past program from the catch-up (its stream address carries the login: never logged). The provider wants the
     * start in its own time zone, to the minute, and the length in minutes: from `start` (the program's own, or later
     * into it) to its end. Background thread (the zone may be asked).
     */
    @JvmStatic
    @Throws(IOException::class)
    fun catchupUrl(c: Context, ch: Channel, p: Program, start: Long, format: String?): String {
        val l = login(c)
        if (l.kind == M3U) {
            return LiveCatchup.m3u(ch.url, ch.catchupMode, ch.catchupSource, start, p.end, System.currentTimeMillis(), TimeZone.getDefault())
                ?: throw IOException(Ui.tr("Esta lista não tem reprise.", "This playlist has no catch-up."))
        }
        if (l.kind != XTREAM) throw IOException(Ui.tr("Esta lista não tem reprise.", "This playlist has no catch-up."))
        if (l.zone.isEmpty()) {     // signed in before catch-up came: ask the server once
            try {
                l.zone = zoneOf(JSONObject(get(api(l.server, l.user, l.pass, null))))
                if (!l.zone.isEmpty()) saveLogin(c, l)
            } catch (ignored: JSONException) {
            }
        }
        val at = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.ROOT)
        at.timeZone = if (l.zone.isEmpty()) TimeZone.getDefault() else TimeZone.getTimeZone(l.zone)
        val minutes = Math.max(1, (p.end - start + 59_999) / 60_000)
        return l.server + "/timeshift/" + Uri.encode(l.user) + "/" + Uri.encode(l.pass) + "/" + minutes + "/" +
            at.format(Date(start)) + "/" + ch.id + "." + format
    }

    /** As maxConnections, without asking the provider (0: not known). */
    @JvmStatic
    fun knownMax(c: Context): Int {
        val l = login(c)
        return if (l.kind == XTREAM) l.max else 0
    }

    /**
     * How many streams the account may play at once (Multiview's boxes), asked once and kept; 1 when the server
     * doesn't say. Background thread.
     */
    @JvmStatic
    fun maxConnections(c: Context): Int {
        val l = login(c)
        if (l.kind != XTREAM) return 1
        if (l.max > 0) return l.max
        try {
            val u = JSONObject(get(api(l.server, l.user, l.pass, null))).optJSONObject("user_info")
            val max = u?.optInt("max_connections", 0) ?: 0
            if (max > 0) {
                l.max = max
                saveLogin(c, l)
                return max
            }
        } catch (e: IOException) {
            AppLog.w("live: couldn't ask how many streams the account allows")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't ask how many streams the account allows")
        }
        return 1
    }

    /** The subscription, as the provider tells it (user_info): when it ends, its streams, how many play now. */
    class Account {
        /** When it ends (ms; 0: no end date), when it was asked. */
        @JvmField var expires: Long = 0
        @JvmField var at: Long = 0
        @JvmField var max = 0
        @JvmField var active = 0
        @JvmField var status = ""
        @JvmField var trial = false
    }

    /** The provider asked again (the network: a background thread); kept for the settings. Null when it couldn't. */
    @JvmStatic
    fun account(c: Context): Account? {
        val l = login(c)
        if (l.server.isEmpty() || l.kind != XTREAM) return null
        try {
            val u = JSONObject(get(api(l.server, l.user, l.pass, null))).optJSONObject("user_info") ?: return null
            val a = Account()
            val exp = u.optString("exp_date", "")
            try {
                a.expires = if (exp.isEmpty() || exp == "null") 0 else java.lang.Long.parseLong(exp.jtrim()) * 1000L
            } catch (e: NumberFormatException) {
                a.expires = 0
            }
            a.max = u.optInt("max_connections", 0)
            a.active = u.optInt("active_cons", 0)
            a.status = clean(u.optString("status", ""))
            a.trial = "1" == u.optString("is_trial", "0")
            a.at = System.currentTimeMillis()
            write(File(c.filesDir, "live-account.json"), JSONObject().put("expires", a.expires).put("max", a.max)
                .put("active", a.active).put("status", a.status).put("trial", a.trial).put("at", a.at).toString())
            return a
        } catch (e: IOException) {
            AppLog.w("live: couldn't ask about the subscription")
            return null
        } catch (e: JSONException) {
            AppLog.w("live: couldn't ask about the subscription")
            return null
        }
    }

    /** The subscription as last asked (no network), or null. */
    @JvmStatic
    fun savedAccount(c: Context): Account? {
        return savedAccount(File(c.filesDir, "live-account.json"))
    }

    @JvmStatic
    fun savedAccount(f: File): Account? {
        if (!f.exists()) return null
        try {
            FileInputStream(f).use { input ->
                val o = JSONObject(read(input))
                val a = Account()
                a.expires = o.optLong("expires")
                a.max = o.optInt("max")
                a.active = o.optInt("active")
                a.status = o.optString("status")
                a.trial = o.optBoolean("trial")
                a.at = o.optLong("at")
                return a
            }
        } catch (e: IOException) {
            return null
        } catch (e: JSONException) {
            return null
        }
    }

    /**
     * The address to open for `url` now: a MAG channel's asked for from the portal (it expires), the others as they are.
     * Background thread.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun resolve(c: Context, url: String?): String? {
        if (url == null || !url.startsWith(LiveMag.SCHEME)) return url
        val l = login(c)
        return LiveMag.link(l.server, l.mac, url.substring(LiveMag.SCHEME.length))
    }

    /**
     * The stream's type for the player: Xtream's from the format; an M3U or MAG address's from its name (HLS when it
     * says .m3u8), else null (the player looks at the stream itself).
     */
    @JvmStatic
    fun mime(c: Context, url: String?, format: String?): String? {
        if (kind(c) == XTREAM) return if (format!! == "m3u8") MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP2T
        return if (url != null && url.lowercase(Locale.ROOT).contains(".m3u8")) MimeTypes.APPLICATION_M3U8 else null
    }

    /** The player's sources with MAG's addresses asked for as each one plays (on the loading thread). */
    @JvmStatic
    fun resolving(c: Context, upstream: DataSource.Factory): DataSource.Factory {
        val app = c.applicationContext
        return ResolvingDataSource.Factory(upstream, ResolvingDataSource.Resolver { spec ->
            val u = spec.uri.toString()
            if (!u.startsWith(LiveMag.SCHEME)) return@Resolver spec
            spec.withUri(Uri.parse(resolve(app, u)))
        })
    }

    /** The server's time zone, from its answer to the login (server_info.timezone), or "". */
    private fun zoneOf(info: JSONObject): String {
        val server = info.optJSONObject("server_info")
        val zone = if (server == null) "" else clean(server.optString("timezone"))
        return if (zone.isEmpty() || !Arrays.asList(*TimeZone.getAvailableIDs()).contains(zone)) "" else zone
    }

    /** The saved list as parsed: its file, and the merging that shapes it (kept in the settings, not the file). */
    @JvmStatic
    fun lineupStamp(c: Context): Long {
        val keeping = mergeKeeping(c)
        return savedStamp(c) * 31 + (keeping?.hashCode() ?: -1)
    }

    /** With merging on, the groups kept apart (none: an empty set); off, null. */
    private fun mergeKeeping(c: Context): MutableSet<String>? {
        if (!LiveOptions.merge(c)) return null
        val keeping: MutableSet<String> = HashSet(LiveOptions.separateGroups(c))
        if (LiveOptions.hdTwins(c)) keeping.add(LiveMerge.TWINS)
        return keeping
    }

    /**
     * Favorites first (even while empty), then "All channels", then the provider's categories that have channels.
     * With `separate` (merging on), similar channels merged except those groups.
     */
    private fun parse(all: JSONObject, format: String, favorites: List<Channel>, separate: Set<String>?): Lineup {
        val l = Lineup()
        l.at = all.optLong("at")
        l.version = all.optInt("v", 1)
        l.format = format
        val favs = Category()
        favs.id = FAVORITES
        favs.name = Ui.tr("Favoritos", "Favorites")
        l.categories.add(favs)
        val everything = Category()
        everything.id = ""
        everything.name = Ui.tr("Todos os canais", "All channels")
        l.categories.add(everything)
        val byId: MutableMap<String?, Category> = HashMap()
        val cats = all.optJSONArray("categories")
        var i = 0
        while (cats != null && i < cats.length()) {
            val o = cats.optJSONObject(i)
            i++
            if (o == null) continue
            val cat = Category()
            cat.id = o.optString("id")
            cat.name = o.optString("name")
            byId[cat.id] = cat
            l.categories.add(cat)
        }
        val chans = all.optJSONArray("channels")
        i = 0
        while (chans != null && i < chans.length()) {
            val o = chans.optJSONObject(i)
            i++
            if (o == null) continue
            val ch = Channel()
            ch.id = o.optInt("id")
            ch.num = o.optInt("num")
            ch.name = o.optString("name")
            ch.logo = o.optString("logo")
            ch.epg = o.optString("epg")
            ch.category = o.optString("cat")
            ch.archive = o.optInt("arch")
            ch.url = o.optString("url")
            ch.catchupMode = o.optString("cu")
            ch.catchupSource = o.optString("cus")
            ch.key = fold(ch.name)
            everything.channels.add(ch)
            val cat = byId[ch.category]
            cat?.channels?.add(ch)
        }
        if (separate != null) {
            l.byId.putAll(LiveMerge.apply(l, separate))
        } else {
            for (ch in everything.channels) l.byId[ch.id] = ch
        }
        addFavorites(l, favorites)
        // Empty categories only get in the way (but Favorites stays, to be found).
        for (k in l.categories.size - 1 downTo 2) if (l.categories[k].channels.isEmpty()) l.categories.removeAt(k)
        return l
    }

    /** Lowercase, without accents or punctuation, single spaces: what search and sorting by name compare. */
    @JvmStatic
    fun fold(s: String?): String {
        if (s == null || s.isEmpty()) return ""
        // One pass, no regular expressions: it runs for every channel (thousands) as the list loads.
        var ascii = true
        var i = 0
        while (i < s.length && ascii) {
            ascii = s[i].code < 128
            i++
        }
        val n = if (ascii) s else MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("")
        val b = StringBuilder(n.length)
        var gap = false
        for (k in 0 until n.length) {
            val c = n[k]
            if (Character.isLetterOrDigit(c)) {
                if (gap && b.length > 0) b.append(' ')
                b.append(Character.toLowerCase(c))
                gap = false
            } else {
                gap = true
            }
        }
        return b.toString()
    }

    private val MARKS = Pattern.compile("\\p{M}+")

    /** Whether channel `id` is a favorite (in the lineup's Favorites). */
    @JvmStatic
    fun isFavorite(l: Lineup?, id: Int): Boolean {
        if (l == null || l.categories.isEmpty()) return false
        for (ch in l.categories[0].channels) if (ch.id == id) return true
        return false
    }

    private fun clean(s: String?): String {
        return if (s == null || s == "null") "" else s.jtrim()
    }

    /** Changes when the saved channel list does (Live TV fetched it again): for the home screen's cache of it. */
    @JvmStatic
    fun savedStamp(c: Context): Long {
        val f = listFile(c)
        return f.lastModified() * 31 + f.length()
    }

    @JvmStatic
    fun listFile(c: Context): File {
        val other = OTHER.get()
        if (other != null) return File(other.parentFile, "live-channels.json")
        return File(c.filesDir, "live-channels.json")
    }

    private fun api(base: String, user: String, pass: String, action: String?): String {
        return base + "/player_api.php?username=" + Uri.encode(user) + "&password=" + Uri.encode(pass) +
            (if (action == null) "" else "&action=$action")
    }

    @Throws(IOException::class)
    private fun get(url: String): String {
        val c: HttpURLConnection
        try {
            c = URL(url).openConnection() as HttpURLConnection
        } catch (e: IllegalArgumentException) {
            throw IOException(Ui.tr("Endereço do servidor inválido.", "That server address isn't valid."))
        }
        c.connectTimeout = 10000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", Live.USER_AGENT)
        try {
            val code = c.responseCode
            if (code == 401 || code == 403) {
                throw IOException(Ui.tr("O provedor recusou o usuário ou a senha.", "The provider rejected the username or password."))
            }
            if (code != 200) throw IOException(Ui.tr("O servidor respondeu com o erro ", "The server answered with error ") + code + ".")
            c.inputStream.use { input -> return read(input) }
        } catch (e: UnknownHostException) {
            throw IOException(Ui.tr("Não deu para falar com o servidor. Confira o endereço.", "Couldn't reach the server. Check the address."))
        } catch (e: ConnectException) {
            throw IOException(Ui.tr("Não deu para falar com o servidor. Confira o endereço.", "Couldn't reach the server. Check the address."))
        } catch (e: SocketTimeoutException) {
            throw IOException(Ui.tr("Não deu para falar com o servidor. Confira o endereço.", "Couldn't reach the server. Check the address."))
        } finally {
            c.disconnect()
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun read(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(65536)
        var n: Int
        while (true) {
            n = input.read(buffer)
            if (n <= 0) break
            out.write(buffer, 0, n)
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }
}
