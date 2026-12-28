package com.glasslauncher.tv.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Library (My List): the Nuvio account's Library, the Stremio account's Library, the Trakt watchlist and the others
 * connected. The + button saves a title to them; the TV keeps one itself only while neither Nuvio nor Stremio has it (no
 * account, or it couldn't be reached: sent again later).
 */
class Library(
    ctx: Context,
    private val settings: Settings,
    private val http: Http,
    private val trakt: Trakt,
    private val scope: CoroutineScope,
    private val simkl: Simkl? = null,
    private val jellyfin: Jellyfin? = null,
) {
    private val sp = ctx.getSharedPreferences("glass_library", Context.MODE_PRIVATE)
    /** The titles the TV keeps itself: those neither Nuvio's nor Stremio's list shows (see [tidy]). */
    val saved = MutableStateFlow(load())
    val watchlist = MutableStateFlow<List<HeroItem>>(emptyList())
    /** Simkl's "Plan to watch". */
    /** The Jellyfin server's favourites. */
    val jellyfinList = MutableStateFlow<List<HeroItem>>(emptyList())
    val simklList = MutableStateFlow<List<HeroItem>>(emptyList())
    /** The Nuvio account's Library (shared by Nuvio Legacy, the official app and the forks that sync with it). */
    val nuvio = NuvioAccount(ctx)
    val nuvioList = MutableStateFlow<List<HeroItem>>(emptyList())
    val nuvioStatus = MutableStateFlow("")
    /** Nuvio sign-in in progress: the page to open (QR), null when idle. */
    val nuvioUrl = MutableStateFlow<String?>(null)
    @Volatile private var nuvioJob: kotlinx.coroutines.Job? = null
    /** Signed in to Nuvio: Continue Watching reads the account's watch progress right away. */
    @Volatile var onNuvioConnected: () -> Unit = {}
    /** The Stremio account's Library (the Stremio apps' own). */
    val stremio = StremioAccount(ctx)
    val stremioList = MutableStateFlow<List<HeroItem>>(emptyList())
    val stremioStatus = MutableStateFlow("")
    /** Stremio sign-in in progress: the page to open (QR), null when idle. */
    val stremioUrl = MutableStateFlow<String?>(null)
    @Volatile private var stremioJob: kotlinx.coroutines.Job? = null
    /** Signed in to Stremio: Continue Watching and the catalogs read the account right away. */
    @Volatile var onStremioConnected: () -> Unit = {}

    /** The keys and ids of what + shows as in My List: kept here, or in the Nuvio or Stremio library. */
    val mine: StateFlow<Set<String>> by lazy {
        combine(saved, nuvioList, stremioList) { a, b, c -> names(a + b + c) }.stateIn(scope, SharingStarted.Eagerly, names(saved.value + nuvioList.value + stremioList.value))
    }

    fun connectStremio(say: (String) -> Unit) {
        if (stremioJob?.isActive == true) return
        stremioJob = scope.launch(Dispatchers.IO) {
            val c = runCatching { stremio.startLogin() }.getOrElse { say("Stremio: ${it.message}"); return@launch }
            stremioUrl.value = c.url
            val ok = runCatching { stremio.waitForApproval(c) { stremioJob?.isCancelled == true } }.getOrDefault(false)
            stremioUrl.value = null
            say(if (ok) "Stremio account connected" + (stremio.email.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") else "Stremio: ${stremio.lastError}. Try again")
            if (ok) { settings.libraryStremio = true; onStremioConnected(); refreshStremio() }
        }
    }

    /** Reads the Stremio account's Library. Blocking. */
    fun refreshStremio(again: Boolean = false) {
        if (!settings.libraryStremio || !stremio.connected) { stremioList.value = emptyList(); return }
        val list = stremio.library() ?: run { stremioStatus.value = stremio.lastError.ifBlank { "Stremio: couldn't read it" }; return }
        stremioStatus.value = ""
        stremioList.value = list.take(300).map { n ->
            val type = if (n.type == "movie") "movie" else "series"
            // Stremio keeps the poster: Cinemeta only for a title without one (IMDb titles), as the Nuvio list does.
            ((if (n.poster.isBlank() && n.id.startsWith("tt")) meta(type, n.id) else null) ?: HeroItem(
                key = "$type:${n.id}", id = n.id, type = type, name = n.name, poster = n.poster,
                background = n.poster, logo = "", overview = "", rating = "", year = "",
                genres = emptyList(), platform = "",
            )).copy(source = "Stremio", addedAt = n.at)
        }
        tidy()
        if (!again && settings.libraryToStremio) {
            val sent = waiting().filter { stremio.setSaved(true, it.id, it.type.lowercase(), it.name, it.poster) }
            if (sent.isNotEmpty()) refreshStremio(again = true)
        }
    }

    fun removeFromStremio(item: HeroItem, done: (Boolean) -> Unit) {
        remove(item)
        scope.launch(Dispatchers.IO) { done(takeFrom(stremioList, item) { stremio.setSaved(false, item.id, item.type, item.name, item.poster) }) }
    }

    fun connectNuvio(say: (String) -> Unit) {
        if (nuvioJob?.isActive == true) return
        nuvioJob = scope.launch(Dispatchers.IO) {
            val c = runCatching { nuvio.startLogin() }.getOrElse { say("Nuvio: ${it.message}"); return@launch }
            nuvioUrl.value = c.url
            val ok = runCatching { nuvio.waitForApproval(c) { nuvioJob?.isCancelled == true } }.getOrDefault(false)
            nuvioUrl.value = null
            say(if (ok) "Nuvio account connected" + (nuvio.email.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") else "Nuvio: ${nuvio.lastError}. Try again")
            if (ok) { settings.libraryNuvio = true; onNuvioConnected(); refreshNuvio() }
        }
    }

    /** Reads the Nuvio account's Library. Blocking. */
    fun refreshNuvio(again: Boolean = false) {
        if (!settings.libraryNuvio || !nuvio.connected) { nuvioList.value = emptyList(); return }
        val list = runCatching { nuvio.library() }.getOrElse { Glog.w("Nuvio library", it); nuvioStatus.value = "Nuvio: ${it.message}"; return }
        nuvioStatus.value = ""
        nuvioList.value = list.filter { it.id.isNotBlank() }.distinctBy { (it.type == "movie") to it.id }.take(300).map { n ->
            val type = if (n.type == "movie") "movie" else "series"
            val m = if (n.poster.isBlank() && n.id.startsWith("tt")) meta(type, n.id) else null
            (m ?: HeroItem(
                key = "$type:${n.id}", id = n.id, type = type, name = n.name, poster = n.poster,
                background = n.background.ifBlank { n.poster }, logo = "", overview = n.description, rating = "", year = n.year,
                genres = emptyList(), platform = "",
            )).copy(source = "Nuvio", addedAt = n.at)
        }
        tidy()
        if (!again && (settings.libraryToNuvio || settings.syncAll)) waiting().let { if (it.isNotEmpty() && nuvio.setSaved(true, it)) refreshNuvio(again = true) }
    }

    /** What Nuvio's or Stremio's list now shows isn't kept here a second time. */
    @Synchronized private fun tidy() {
        val left = notHeld(saved.value, nuvioList.value + stremioList.value)
        if (left.size != saved.value.size) { saved.value = left; save(left) }
    }

    /** Saved with + for an account that couldn't be reached then: still to be sent there. */
    private fun waiting(): List<HeroItem> = sp.getStringSet("unsent", null).orEmpty().let { ids -> saved.value.filter { it.id in ids } }
    /** "" or why the watchlist could not be read. */
    val status = MutableStateFlow("")

    /** Saves [item]: kept here at once, until an account's list shows it. */
    fun add(item: HeroItem) { change(item, true) }

    /**
     * Takes [item] out of My List: from here, from the Nuvio and Stremio libraries that have it, and from each list the +
     * saves to. [done]: the names of those it couldn't be taken out of (it shows there again).
     */
    fun takeOut(item: HeroItem, done: (List<String>) -> Unit) {
        val asked = change(item, false)
        scope.launch { done(asked.filterNot { it.second.await() }.map { it.first }) }
    }

    /** Off [list] at once; there again when [send] couldn't tell the account. */
    private fun takeFrom(list: MutableStateFlow<List<HeroItem>>, item: HeroItem, send: () -> Boolean): Boolean {
        val was = list.value
        list.value = was.filterNot { same(it, item) }
        if (send()) return true
        list.value = putBackIn(list.value, was, item)
        return was.none { same(it, item) }     // (it never showed there: nothing to say)
    }

    /** What was asked of each account, by its name, and whether it was done. */
    private fun change(item: HeroItem, now: Boolean): List<Pair<String, Deferred<Boolean>>> {
        val asked = ArrayList<Pair<String, Deferred<Boolean>>>()
        fun ask(name: String, list: MutableStateFlow<List<HeroItem>>, send: () -> Boolean, refresh: () -> Unit) {
            asked += name to scope.async(Dispatchers.IO) {
                val ok = if (now) send() else takeFrom(list, item, send)
                if (ok) scope.launch(Dispatchers.IO) { refresh() }
                ok
            }
        }
        val account = item.id.isNotBlank() && !item.id.startsWith("jf:")
        // (Read before it goes from them: what has it is asked to let go of it, whatever the + saves to today.)
        val inNuvio = nuvioList.value.any { it.id == item.id }; val inStremio = stremioList.value.any { it.id == item.id }
        val toNuvio = account && nuvio.connected && (settings.libraryToNuvio || settings.syncAll || !now && inNuvio)
        val toStremio = account && stremio.connected && (settings.libraryToStremio || !now && inStremio)
        if (toStremio) ask("Stremio", stremioList, { stremio.setSaved(now, item.id, item.type.lowercase(), item.name, item.poster) }) { refreshStremio() }
        if (!now && settings.syncAll) { removeEverywhere(item); return asked }
        if (now) synchronized(this) {
            val l = listOf(item.copy(progress = -1f, sub = "", gallery = emptyList(), addedAt = System.currentTimeMillis())) + saved.value.filterNot { it.key == item.key }
            saved.value = l; save(l, if (toNuvio || toStremio) item.id else null)
        } else remove(item)
        if (now && settings.syncAll) scope.launch(Dispatchers.IO) { putBack?.invoke(item.id) }
        if (toNuvio) ask("Nuvio", nuvioList, { nuvio.setSaved(now, listOf(item)) }) { refreshNuvio() }
        if ((settings.libraryToTrakt || settings.syncAll) && trakt.connected && item.id.startsWith("tt"))
            ask("Trakt", watchlist, { trakt.setWatchlist(now, listOf(item)) }) { refreshWatchlist() }
        val sk = simkl
        if ((settings.libraryToSimkl || settings.syncAll) && sk?.connected == true && item.id.startsWith("tt"))
            ask("Simkl", simklList, { sk.setPlanToWatch(now, listOf(item)) }) { refreshSimkl() }
        return asked
    }

    /** No longer kept here (the accounts aren't told). */
    @Synchronized fun remove(item: HeroItem) {
        val l = saved.value.filterNot { it.key == item.key || item.id.isNotBlank() && it.id == item.id }
        saved.value = l; save(l)
    }

    /** The sync: a title the person took out here, and the lists that let go of it at once. */
    @Volatile var takenOut: ((String, List<String>) -> Unit)? = null
    /** The sync: a title saved again, no longer one that was taken out. */
    @Volatile var putBack: ((String) -> Unit)? = null

    /** Sync on: a title taken out of the Library goes from every account, or the next sync would bring it back. */
    fun removeEverywhere(item: HeroItem) {
        remove(item)
        nuvioList.value = nuvioList.value.filterNot { it.key == item.key }
        watchlist.value = watchlist.value.filterNot { it.key == item.key }
        simklList.value = simklList.value.filterNot { it.key == item.key }
        scope.launch(Dispatchers.IO) {
            val from = arrayListOf("Glassio")
            if (nuvio.connected && nuvio.setSaved(false, listOf(item))) from += "Nuvio"
            if (trakt.connected && item.id.startsWith("tt") && trakt.setWatchlist(false, listOf(item))) from += "Trakt"
            val sk = simkl
            if (sk?.connected == true && item.id.startsWith("tt") && sk.setPlanToWatch(false, listOf(item))) from += "Simkl"
            takenOut?.invoke(item.id, from)
        }
    }

    /**
     * Like / unlike a title: kept in Glassio and sent to every account that has something like it (Trakt
     * favorites, a 10/10 rating on Simkl). Nuvio and Stremio have no likes. Returns true when it is now liked.
     */
    fun toggleLike(item: HeroItem): Boolean {
        val now = !settings.liked(item.key)
        settings.setLiked(item.key, now)
        if (trakt.connected && item.id.startsWith("tt")) scope.launch(Dispatchers.IO) {
            if (trakt.setFavorite(now, listOf(item))) settings.setLikeSent("trakt", item.key, now)
        }
        val sk = simkl
        if (sk?.connected == true && item.id.startsWith("tt")) scope.launch(Dispatchers.IO) {
            if (sk.setLiked(now, listOf(item))) settings.setLikeSent("simkl", item.key, now)
        }
        return now
    }

    fun removeFromNuvio(item: HeroItem, done: (Boolean) -> Unit) {
        if (settings.syncAll) { removeEverywhere(item); done(true); return }
        remove(item)
        scope.launch(Dispatchers.IO) { done(takeFrom(nuvioList, item) { nuvio.setSaved(false, listOf(item)) }) }
    }

    fun removeFromWatchlist(item: HeroItem, done: (Boolean) -> Unit) {
        if (settings.syncAll) { removeEverywhere(item); done(true); return }
        scope.launch(Dispatchers.IO) { done(takeFrom(watchlist, item) { trakt.setWatchlist(false, listOf(item)) }) }
    }

    /** False: it stays in Simkl's list (see [Simkl.setPlanToWatch]), and [done] isn't called. */
    fun removeFromSimkl(item: HeroItem, done: (Boolean) -> Unit): Boolean {
        if (item.id in simklStays) return false
        if (settings.syncAll) { removeEverywhere(item); done(true); return true }
        scope.launch(Dispatchers.IO) { done(takeFrom(simklList, item) { simkl?.setPlanToWatch(false, listOf(item)) != false }) }
        return true
    }
    @Volatile private var simklStays = emptySet<String>()

    /** Reads Simkl's "Plan to watch" (posters from Cinemeta). Blocking. */
    fun refreshSimkl() {
        val sk = simkl
        if (!settings.librarySimkl || sk?.connected != true) { simklList.value = emptyList(); return }
        val list = sk.planToWatch() ?: return
        simklStays = list.filter { it.stays }.map { it.imdb }.toSet()
        simklList.value = list.take(120).mapNotNull { meta(it.type, it.imdb) }
    }

    /** Reads the Jellyfin server's favourites (what is shown stays when it doesn't answer). Blocking. */
    fun refreshJellyfin() {
        val jf = jellyfin
        if (!settings.libraryJellyfin || jf?.connected != true) { jellyfinList.value = emptyList(); return }
        runCatching { jf.favourites().map { heroOf(jf, it) } }.onSuccess { jellyfinList.value = it }.onFailure { Glog.w("Jellyfin: favourites", it) }
    }

    /** Takes a title out of the server's favourites. */
    fun removeFromJellyfin(item: HeroItem, done: (Boolean) -> Unit) {
        val jf = jellyfin ?: return
        jellyfinList.value = jellyfinList.value.filterNot { it.key == item.key }
        scope.launch(Dispatchers.IO) {
            val id = if (item.id.startsWith("jf:")) item.id.removePrefix("jf:") else jf.find(item.id)?.id
            val ok = id != null && jf.setFavourite(id, false)
            if (!ok) refreshJellyfin()
            done(ok)
        }
    }

    /** Reads the Trakt watchlist and turns it into posters (Cinemeta, cached a week). Blocking. */
    fun refreshWatchlist() {
        if (!settings.libraryTrakt || !trakt.connected) { watchlist.value = emptyList(); return }
        val list = runCatching { trakt.watchlist() }.getOrElse { Glog.w("Trakt watchlist", it); status.value = "Trakt: ${it.message}"; return }
        status.value = ""
        watchlist.value = list.take(120).mapNotNull { l -> meta(l.type, l.imdb)?.copy(addedAt = l.at) }.distinctBy { it.key }
    }

    /** A title's name and pictures by its IMDb number (Cinemeta, kept a week); null when it can't be found now. */
    internal fun meta(type: String, imdb: String): HeroItem? = runCatching {
        val m = http.json("https://v3-cinemeta.strem.io/meta/$type/$imdb.json", 7L * 24 * 3600 * 1000).optJSONObject("meta") ?: return null
        fun str(k: String) = m.optString(k).takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        HeroItem(
            key = "$type:$imdb", id = imdb, type = type, name = str("name"), poster = str("poster"),
            background = str("background").ifBlank { str("poster") }, logo = str("logo"), overview = str("description"),
            rating = "", year = Regex("(19|20)\\d{2}").find(str("releaseInfo"))?.value.orEmpty(), genres = emptyList(), platform = "",
        )
    }.getOrNull()

    private fun load(): List<HeroItem> = runCatching {
        val a = JSONArray(sp.getString("items", null) ?: "[]")
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            HeroItem(o.getString("key"), o.getString("id"), o.optString("type"), o.optString("name"), o.optString("poster"),
                o.optString("background"), o.optString("logo"), o.optString("overview"), o.optString("rating"), o.optString("year"),
                emptyList(), "", addedAt = o.optLong("at"))
        }
    }.getOrDefault(emptyList())

    /** [toSend]: a title an account still has to get. */
    private fun save(l: List<HeroItem>, toSend: String? = null) {
        val a = JSONArray()
        l.take(500).forEach {
            a.put(JSONObject().put("key", it.key).put("id", it.id).put("type", it.type).put("name", it.name).put("poster", it.poster)
                .put("background", it.background).put("logo", it.logo).put("overview", it.overview).put("rating", it.rating).put("year", it.year).put("at", it.addedAt))
        }
        val ids = l.map { it.id }.toSet()
        sp.edit().putString("items", a.toString()).putStringSet("unsent", (sp.getStringSet("unsent", null).orEmpty() + listOfNotNull(toSend)).filter { it in ids }.toSet()).apply()
    }

    companion object {
        /** The titles of [kept] that none of the accounts' lists ([accounts]) shows. */
        internal fun notHeld(kept: List<HeroItem>, accounts: List<HeroItem>): List<HeroItem> {
            val ids = accounts.map { it.id }.filter { it.isNotBlank() }.toSet()
            return kept.filterNot { it.id in ids }
        }

        /** The same title, whatever a list calls its kind. */
        private fun same(a: HeroItem, b: HeroItem) = a.key == b.key || a.id.isNotBlank() && a.id == b.id

        /** [now] with [item] where it was in [was]; as it is when it's there, or wasn't before. */
        internal fun putBackIn(now: List<HeroItem>, was: List<HeroItem>, item: HeroItem): List<HeroItem> {
            val at = was.indexOfFirst { same(it, item) }
            if (at < 0 || now.any { same(it, item) }) return now
            return now.toMutableList().apply { add(at.coerceAtMost(size), was[at]) }
        }

        /** The keys and ids of [items]. */
        internal fun names(items: List<HeroItem>): Set<String> = items.flatMap { listOf(it.key, it.id) }.filter { it.isNotBlank() }.toSet()

        /** Whether [item] is one of [names]. */
        fun among(names: Set<String>, item: HeroItem) = item.key in names || item.id in names
    }
}
