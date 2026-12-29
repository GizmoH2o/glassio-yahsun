package com.glasslauncher.tv.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.glasslauncher.tv.GlassApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * What's played on demand, told to Continue Watching and to the accounts signed in (Stremio, Nuvio, or both). The player
 * runs in Live TV's process and only Home's may use the accounts (their sign-ins are good for one use at a time): it says
 * where it is and Home's writes it. What an account couldn't take (no connection) waits in a file, and is tried again.
 */
class VodSync(private val app: GlassApp) {
    private val io = Executors.newSingleThreadExecutor()
    private val file = File(app.filesDir, FILE)
    private var tried = 0L
    /** What Nuvio's rows were last looked at for: not before each minute's write of the same playing. */
    private var looked = ""
    private var lookedAt = 0L

    private class Waiting(val p: WatchPoint, val nuvio: Boolean, val stremio: Boolean)

    fun told(p: WatchPoint, done: () -> Unit) {
        io.execute {
            try {
                app.cw.onDemand(p)
                if (app.settings.vodTrack) {
                    val nuvio = app.library.nuvio.connected; val stremio = app.library.stremio.connected
                    if (nuvio || stremio) {
                        val had = read()
                        val old = had[p.key]
                        had[p.key] = Waiting(old?.p?.then(p) ?: p, nuvio, stremio)
                        write(had)
                        send()
                    }
                }
            } catch (e: Exception) {
                Glog.w("On demand: progress", e)
            } finally { done() }
        }
    }

    private val asks = Executors.newSingleThreadExecutor()

    /** Both accounts' watched episodes of a series, season × 10000 + number; within the few seconds a receiver has. */
    fun watched(imdb: String, done: (Set<Int>) -> Unit) = asks.execute {
        val out = HashSet<Int>()
        try {
            if (app.library.stremio.connected) runCatching {
                val meta = app.http.json("https://v3-cinemeta.strem.io/meta/series/$imdb.json", 24L * 3600_000).optJSONObject("meta")
                app.library.stremio.watched(imdb, StremioWatched.order(meta?.optJSONArray("videos"))).forEach { out += it.season * 10000 + it.episode }
            }.onFailure { Glog.w("On demand: watched", it) }
            if (app.library.nuvio.connected) app.library.nuvio.watchedEpisodes()?.forEach { if (it.imdb == imdb) out += it.season * 10000 + it.episode }
        } finally { done(out) }
    }

    /** The ones of these films either account has as watched. */
    fun films(ids: List<String>, done: (Set<String>) -> Unit) = asks.execute {
        val out = HashSet<String>()
        try {
            if (app.library.stremio.connected) runCatching { out += app.library.stremio.watchedFilms(ids) }.onFailure { Glog.w("On demand: watched films", it) }
            if (app.library.nuvio.connected) app.library.nuvio.watchedFilms()?.let { l -> out += ids.filter { it in l } }
        } finally { done(out) }
    }

    /** From the accounts' own round: what's still waiting, now and then. */
    fun again() {
        if (file.length() < 3 || System.currentTimeMillis() - tried < 120_000L) return
        io.execute { runCatching { send() }.onFailure { Glog.w("On demand: progress", it) } }
    }

    /** Taken out of Continue Watching: nothing waiting brings it back. */
    fun forget(imdb: String) = io.execute { val l = read(); if (l.values.removeAll { it.p.imdb == imdb }) write(l) }

    private fun send() {
        val now = System.currentTimeMillis()
        tried = now
        val all = read()
        for ((key, w) in all.entries.sortedBy { it.value.p.time }.map { it.key to it.value }) {
            val old = now - w.p.time > OLD
            // (Signed out since: nothing to tell there.)
            val nuvio = w.nuvio && !old && app.library.nuvio.connected && !toNuvio(w.p, now)
            val stremio = w.stremio && !old && app.library.stremio.connected && !toStremio(w.p, now)
            if (nuvio || stremio) all[key] = Waiting(w.p, nuvio, stremio) else all.remove(key)
        }
        write(all)
    }

    private fun toNuvio(p: WatchPoint, now: Long): Boolean {
        val look = looked != p.key || now - lookedAt > 600_000 || now - p.time > 120_000
        val ok = app.library.nuvio.setProgress(p, look)
        if (ok && look) { looked = p.key; lookedAt = now }
        return ok
    }

    private fun toStremio(p: WatchPoint, now: Long): Boolean {
        val meta = runCatching { app.http.json("https://v3-cinemeta.strem.io/meta/${p.type}/${p.imdb}.json", 24L * 3600_000).optJSONObject("meta") }.getOrNull()
        // An episode is marked watched beside the series' whole list: without it, later.
        if (!p.movie && p.done && meta == null) return false
        return app.library.stremio.setProgress(p, if (p.movie) emptyList() else StremioWatched.order(meta?.optJSONArray("videos")),
            meta?.optString("name").orEmpty().ifBlank { p.name }, meta?.optString("poster").orEmpty(), now)
    }

    private fun read(): MutableMap<String, Waiting> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            WatchPoint.of(o)?.let { it.key to Waiting(it, o.optBoolean("nuvio"), o.optBoolean("stremio")) }
        }.toMap(LinkedHashMap())
    }.getOrDefault(LinkedHashMap())

    private fun write(l: Map<String, Waiting>) {
        if (l.isEmpty()) { file.delete(); return }
        val t = File(file.path + ".new")
        t.writeText(JSONArray(l.values.map { it.p.json().put("nuvio", it.nuvio).put("stremio", it.stremio) }).toString())
        if (!t.renameTo(file)) t.delete()
    }

    companion object {
        const val FILE = "vod-progress.json"
        /** The name of the source in Continue Watching. */
        const val APP = "On demand"
        private const val OLD = 30L * 24 * 3600_000
        private const val EXTRA = "point"

        /** From the player's process to Home's. */
        fun tell(c: Context, p: WatchPoint) =
            c.sendBroadcast(Intent(c, VodProgressReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(EXTRA, p.json().toString()))

        private const val WATCHED = "watched"

        /** The episodes of a series the accounts have as watched (season × 10000 + number), asked of Home's process; [got] on the main thread. */
        fun watched(c: Context, imdb: String, got: (Set<Int>) -> Unit) = c.sendOrderedBroadcast(
            Intent(c, VodProgressReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(WATCHED, imdb), null,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    val l = resultData.orEmpty().split(',').mapNotNullTo(HashSet()) { it.toIntOrNull() }
                    if (l.isNotEmpty()) got(l)
                }
            }, null, 0, null, null)

        private const val FILMS = "films"

        /** The same for films, by their IMDb ids. */
        fun films(c: Context, ids: List<String>, got: (Set<String>) -> Unit) = c.sendOrderedBroadcast(
            Intent(c, VodProgressReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(FILMS, ids.toTypedArray()), null,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    val l = resultData.orEmpty().split(',').filterTo(HashSet()) { it.startsWith("tt") }
                    if (l.isNotEmpty()) got(l)
                }
            }, null, 0, null, null)

        private const val SET_NEXT = "setNext"

        /** "Play the next one", changed in the player: Home's process keeps the settings. */
        fun setNext(c: Context, on: Boolean) = c.sendBroadcast(Intent(c, VodProgressReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(SET_NEXT, on))

        internal fun filmsWanted(i: Intent): List<String>? = i.getStringArrayExtra(FILMS)?.toList()
        internal fun nextSet(i: Intent): Boolean? = if (i.hasExtra(SET_NEXT)) i.getBooleanExtra(SET_NEXT, true) else null

        internal fun wanted(i: Intent): String? = i.getStringExtra(WATCHED)

        internal fun point(i: Intent): WatchPoint? = WatchPoint.of(runCatching { JSONObject(i.getStringExtra(EXTRA).orEmpty()) }.getOrNull())
    }
}

/** Where the on demand player is (VodSync.tell), received in Home's process. */
class VodProgressReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.applicationContext as? GlassApp ?: return
        VodSync.wanted(i)?.let { imdb ->
            val going = goAsync()
            app.vodSync.watched(imdb) { runCatching { going.resultData = it.joinToString(","); going.finish() } }
            return
        }
        VodSync.filmsWanted(i)?.let { ids ->
            val going = goAsync()
            app.vodSync.films(ids) { runCatching { going.resultData = it.joinToString(","); going.finish() } }
            return
        }
        VodSync.nextSet(i)?.let {
            app.settings.vodSetNext = it
            return
        }
        val p = VodSync.point(i) ?: return
        val going = goAsync()
        // (Kept in its file before anything is sent: a slow account can't lose it.)
        app.vodSync.told(p) { runCatching { going.finish() } }
    }
}
