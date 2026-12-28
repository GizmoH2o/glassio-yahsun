package com.glasslauncher.tv.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale

/** The add-on name of a Jellyfin server's libraries among the catalogs (it is no address). */
const val JELLYFIN = "jellyfin"

data class CatalogRef(val addon: String, val addonName: String, val type: String, val id: String, val name: String) {
    val key: String get() = "$addon|$type|$id"
}

data class HeroItem(
    val key: String, val id: String, val type: String, val name: String,
    val poster: String, val background: String, val logo: String,
    val overview: String, val rating: String, val year: String,
    val genres: List<String>, val platform: String,
    /** 0..1 for Continue Watching items, -1 otherwise. */
    val progress: Float = -1f,
    /** e.g. "S1 · E3" for an episode in progress. */
    val sub: String = "",
    /** Extra backdrops of this title (TMDB), shown one after another like the Apple TV app. */
    val gallery: List<String> = emptyList(),
    /** The add-on's own picture (before TMDB) and TMDB's highest-resolution backdrop. */
    val addonArt: String = "",
    val bestArt: String = "",
    /** A Live TV card's channel country (US, UK…): its tag beside the line under the card; "" for the others. */
    val country: String = "",
    /** A Live TV card's channel resolution (4K, 2K, FHD, HD, SD): its badge at the picture's top right; "" for the others. */
    val badge: String = "",
    /** How long it runs ("2h 6m", "52 min"); "" when not known. */
    val runtime: String = "",
    /**
     * The app a Continue Watching card or a Library title came from: "Nuvio Legacy", "Nuvio" or "Stremio" (a card's tag,
     * and the app OK opens it in); "" for the others, Trakt's included (watched anywhere), which open in the app
     * "Open titles in" picks.
     */
    val source: String = "",
    /** The episode in progress's own title ("Risky Business"), under a Continue Watching card; "" when not known. */
    val episodeTitle: String = "",
    /** When you last watched it, for the row's order; 0 for what's on now, and for the catalogs. */
    val watchedAt: Long = 0,
    /** A Continue Watching card for the next episode (in [sub]), the one before it finished. */
    val upNext: Boolean = false,
    /** When it was saved to My List, for its order; 0 when the list doesn't say. */
    val addedAt: Long = 0,
)

/**
 * Nuvio add-on catalogs, the same way Nuvio TV Relay reads them: manifests -> selected catalogs ->
 * metas, merged round-robin into one endless hero list. The shared pref keys ("addons", "selected",
 * "manual_addons") deliberately match the relay so a relay export imports one-to-one.
 */
class CatalogRepository(private val ctx: Context, private val settings: Settings, private val http: Http) {
    private val sp = ctx.getSharedPreferences("glass_catalogs", Context.MODE_PRIVATE)
    private val tmdb = Tmdb(http)
    private val tmdbLock = Mutex()
    private val loadLock = Mutex()

    val catalogs = MutableStateFlow<List<CatalogRef>>(emptyList())
    val selectedKeys = MutableStateFlow(sp.getStringSet("selected", emptySet()) ?: emptySet())
    val items = MutableStateFlow<List<HeroItem>>(emptyList())
    val addonList = MutableStateFlow(sp.getStringSet("addons", emptySet()) ?: emptySet())
    val status = MutableStateFlow("")
    /** The titles showing are last time's (HeroSnapshot), till this run's list is whole. */
    @Volatile private var fromSnapshot = false
    private val SNAPSHOT = "catalogs"
    private val enriched = MutableStateFlow<Map<String, HeroItem>>(emptyMap())
    val enrichedItems: StateFlow<Map<String, HeroItem>> = enriched

    val addons: Set<String> get() = sp.getStringSet("addons", emptySet()) ?: emptySet()
    private val manual: Set<String> get() = sp.getStringSet("manual_addons", emptySet()) ?: emptySet()

    private fun saveAddons(set: Set<String>) {
        sp.edit().putStringSet("addons", set).apply(); addonList.value = set
    }
    /** Add-ons read from the Nuvio account (kept apart from the TV's own list, so turning it off removes only them). */
    val accountAddons = MutableStateFlow(sp.getStringSet("account_addons", emptySet()) ?: emptySet())
    /** Reads the account's add-ons; set once the Library (which holds the account) exists. */
    @Volatile var account: (() -> List<String>?)? = null
    /** Add-ons read from the Stremio account (kept apart too, so turning it off removes only them). */
    val stremioAddons = MutableStateFlow(sp.getStringSet("stremio_addons", emptySet()) ?: emptySet())
    /** Reads the Stremio account's add-ons; set once the Library (which holds the account) exists. */
    @Volatile var stremioAccount: (() -> List<String>?)? = null

    /** A Jellyfin server: each of its film and series libraries is a catalog, newest first. */
    @Volatile var jellyfin: Jellyfin? = null
    private fun jellyfinOn() = jellyfin?.takeIf { settings.catalogsJellyfin && it.connected }

    /** One add-on, however its link is written: host without case, path without the trailing slash. */
    fun addonKey(u: String): String = normalize(u).let { n ->
        runCatching { val x = java.net.URI(n); x.host.orEmpty().lowercase() + (if (x.port > 0) ":${x.port}" else "") + x.rawPath.orEmpty().trimEnd('/') + (x.rawQuery?.let { "?$it" } ?: "") }
            .getOrDefault(n.lowercase())
    }
    /** The TV's add-ons, then the Nuvio account's, then the Stremio account's, each add-on once. */
    fun allAddons(): List<String> {
        val out = LinkedHashMap<String, String>()
        for (u in addons.sorted()) out.putIfAbsent(addonKey(u), u)
        if (settings.catalogsNuvio) for (u in accountAddons.value) out.putIfAbsent(addonKey(u), u)
        if (settings.catalogsStremio) for (u in stremioAddons.value) out.putIfAbsent(addonKey(u), u)
        return out.values.toList()
    }
    /** The accounts' add-ons that aren't also on the TV's own list (each once: the Nuvio account's first). */
    fun accountOnly(): List<String> {
        val mine = addons.map { addonKey(it) }.toMutableSet()
        val out = ArrayList<String>()
        if (settings.catalogsNuvio) for (u in accountAddons.value) if (mine.add(addonKey(u))) out += u
        if (settings.catalogsStremio) for (u in stremioAddons.value) if (mine.add(addonKey(u))) out += u
        return out
    }
    /** Which account an add-on of [accountOnly] comes from: "Nuvio" or "Stremio". */
    fun accountOf(u: String): String {
        val k = addonKey(u)
        return if (settings.catalogsNuvio && accountAddons.value.any { addonKey(it) == k }) "Nuvio" else "Stremio"
    }
    /** The link already in use for this add-on (so its selected catalogs keep their keys), else [u] itself. */
    private fun canonical(u: String): String { val k = addonKey(u); return (addons + accountAddons.value + stremioAddons.value).firstOrNull { addonKey(it) == k } ?: normalize(u) }
    private fun saveAccount(list: List<String>) {
        val set = list.map { normalize(it) }.toCollection(LinkedHashSet())
        sp.edit().putStringSet("account_addons", set).apply(); accountAddons.value = set
    }
    private fun saveStremio(list: List<String>) {
        val set = list.map { normalize(it) }.toCollection(LinkedHashSet())
        sp.edit().putStringSet("stremio_addons", set).apply(); stremioAddons.value = set
    }

    private fun saveSelected(set: Set<String>) {
        sp.edit().putStringSet("selected", set).apply(); selectedKeys.value = set
    }

    fun normalize(raw: String): String {
        var u = raw.trim().replace("stremio://", "https://")
        if (!u.endsWith("manifest.json")) u = u.trimEnd('/') + "/manifest.json"
        return u
    }

    fun start(scope: CoroutineScope) {
        importSeed()
        scope.launch(Dispatchers.IO) {
            // The titles as last shown, at once (asking every add-on again takes a while, and some never answer).
            if (items.value.isEmpty()) HeroSnapshot.load(ctx, SNAPSHOT).takeIf { it.isNotEmpty() }?.let {
                items.value = it
                fromSnapshot = true
                StartLog.mark("big picture's titles (saved)")
            }
            while (true) {
                runCatching { refresh() }
                delay(30 * 60 * 1000L)
            }
        }
    }

    /** One-shot import file dropped by the user or by tooling: {"addons":[],"selected":[],"tmdb":""}. */
    private fun importSeed() {
        val f = File(ctx.getExternalFilesDir(null), "seed.json")
        if (!f.exists()) return
        runCatching {
            val j = JSONObject(f.readText())
            j.optJSONArray("addons")?.let { a ->
                val set = (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }.toSet()
                if (set.isNotEmpty()) saveAddons(set + addons)
            }
            j.optJSONArray("selected")?.let { a ->
                val set = (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }.toSet()
                if (set.isNotEmpty()) saveSelected(set)
            }
            j.optString("tmdb").takeIf { it.isNotBlank() }?.let { settings.tmdbToken = it }
        }
        f.delete()
    }

    private fun parseCatalogs(url: String, fallbackName: String, manifest: JSONObject): List<CatalogRef> {
        val arr = manifest.optJSONArray("catalogs") ?: JSONArray()
        val name = manifest.optString("name").ifBlank { fallbackName }
        return (0 until arr.length()).mapNotNull { i ->
            val c = arr.optJSONObject(i) ?: return@mapNotNull null
            val type = c.optString("type"); val id = c.optString("id")
            if (type.isBlank() || id.isBlank()) null
            else CatalogRef(url, name, type, id, c.optString("name").ifBlank { id })
        }
    }

    suspend fun refresh() = loadLock.withLock {
        withContext(Dispatchers.IO) {
            status.value = "Loading catalogs…"
            if (settings.catalogsNuvio) account?.invoke()?.let { saveAccount(it) }
            if (settings.catalogsStremio) stremioAccount?.invoke()?.let { saveStremio(it) }
            val urls = allAddons()
            val refs = java.util.Collections.synchronizedList(mutableListOf<CatalogRef>())
            val gate = Semaphore(4)
            coroutineScope {
                urls.map { u ->
                    async {
                        gate.withPermit {
                            runCatching {
                                val m = http.json(u, 24L * 3600 * 1000)
                                refs += parseCatalogs(u, java.net.URI(u).host ?: "Add-on", m)
                            }.onFailure { android.util.Log.w("GlassCatalogs", "manifest failed for ${java.net.URI(u).host}: ${it.javaClass.simpleName} ${it.message}") }
                        }
                    }
                }.awaitAll()
            }
            // (Not answering, it is waited for like an add-on: what is ticked stays ticked.)
            val jf = jellyfinOn()
            if (jf != null) runCatching {
                refs += jf.libraries().map { (id, name, kind) -> CatalogRef(JELLYFIN, "Jellyfin", if (kind == "tvshows") "series" else "movie", id, name) }
            }.onFailure { Glog.w("Jellyfin: its libraries", it) }
            val all = refs.sortedWith(compareBy({ it.addonName.lowercase() }, { it.name.lowercase() }))
            catalogs.value = all
            // Signed in to a Jellyfin server for the first time: its libraries join what is ticked already, once.
            if (jf != null && !jf.seeded && refs.any { it.addon == JELLYFIN }) {
                if (selectedKeys.value.isNotEmpty()) saveSelected(selectedKeys.value + refs.filter { it.addon == JELLYFIN }.map { it.key })
                jf.seeded = true
            }
            val before = selectedKeys.value
            val choice = CatalogChoice.of(before, all, if (jf != null) urls + JELLYFIN else urls)
            val sel = choice.selected
            if (sel != before) saveSelected(sel)
            val chosen = all.filter { it.key in sel }
            // One line per refresh, by host only: an add-on's full address can hold a token.
            fun host(u: String) = runCatching { java.net.URI(u).host }.getOrNull() ?: "?"
            val answered = all.map { it.addon }.toSet()
            val byAddon = before.groupBy { it.substringBefore('|') }
            android.util.Log.i("GlassCatalogs", "refresh: ${urls.size} add-ons, ${answered.size} with catalogs, ${all.size} catalogs; " +
                "selected ${before.size}, now ${sel.size}, matched ${chosen.size}; selected before, by add-on: " +
                byAddon.entries.joinToString { (u, k) -> host(u) + " x" + k.size + (if (u in urls) (if (u in answered) " answered" else " no answer") else " not in the list") })
            if (chosen.isEmpty() && all.isEmpty() && (urls.isNotEmpty() || jf != null) && fromSnapshot) {
                // No add-on answered (no connection): last time's titles stay.
                status.value = "Couldn't reach the add-ons"
                return@withContext
            }
            if (chosen.isEmpty() && choice.waiting.isNotEmpty()) {
                // Your catalogs' add-ons didn't answer this time: the titles showing stay, and the page says who.
                val names = choice.waiting.map { addonName(it) }
                status.value = "Couldn't reach " + names.take(2).joinToString(", ") + (if (names.size > 2) " and ${names.size - 2} more" else "")
                return@withContext
            }
            if (chosen.isEmpty()) {
                items.value = emptyList()
                fromSnapshot = false
                HeroSnapshot.save(ctx, SNAPSHOT, emptyList())
                status.value = if (urls.isEmpty() && jf == null) "No add-ons yet" else "No catalogs selected"
                return@withContext
            }
            val per = settings.perCatalog
            val results = java.util.concurrent.ConcurrentHashMap<String, List<HeroItem>>()
            val answers = java.util.concurrent.atomic.AtomicInteger()
            fun merge(shuffle: Boolean): List<HeroItem> {
                val merged = mutableListOf<HeroItem>()
                val seen = HashSet<String>()
                val iters = chosen.mapNotNull { results[it.key] }.map { it.iterator() }
                val cap = settings.maxItems
                loop@ while (iters.any { it.hasNext() }) {
                    for (it in iters) {
                        if (!it.hasNext()) continue
                        val item = it.next()
                        if (seen.add(item.key)) merged += item
                        if (cap > 0 && merged.size >= cap) break@loop
                    }
                }
                return if (shuffle) merged.shuffled() else merged
            }
            coroutineScope {
                chosen.map { c ->
                    async {
                        gate.withPermit {
                            results[c.key] = runCatching { fetchCatalog(c, per).also { answers.incrementAndGet() } }.getOrDefault(emptyList())
                            // Show the first results early instead of waiting for every catalog (not over the
                            // titles from last time: those stay till the new list is whole; nor over the titles on
                            // screen on a reload, which rebuilt the home screen each time).
                            if (!fromSnapshot && items.value.isEmpty() && (results.size <= 3 || results.size % 8 == 0)) items.value = merge(false)
                            status.value = "Loading ${results.size}/${chosen.size} catalogs…"
                        }
                    }
                }.awaitAll()
            }
            val merged = merge(settings.shuffle)
            // Every add-on failing (no connection) leaves the titles there are in place.
            if (answers.get() == 0 && items.value.isNotEmpty()) { status.value = "Couldn't reach the add-ons"; return@withContext }
            if (merged.isNotEmpty() || !fromSnapshot) {
                // The same titles as now (in the same order, unless shuffled on purpose): nothing changes on screen.
                // Titles from the saved snapshot are always replaced: it keeps only some of each title's details.
                if (fromSnapshot || merged.map { it.key } != items.value.map { it.key }) items.value = merged
                fromSnapshot = false
                if (merged.isNotEmpty()) HeroSnapshot.save(ctx, SNAPSHOT, merged)
            }
            status.value = "${merged.size} titles from ${chosen.size} catalogs"
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun fetchCatalog(c: CatalogRef, limit: Int): List<HeroItem> {
        if (c.addon == JELLYFIN) return jellyfinOn()?.let { jf -> jf.latest(c.id, limit).map { heroOf(jf, it) } }.orEmpty()
        val base = c.addon.removeSuffix("/manifest.json").trimEnd('/')
        val out = mutableListOf<HeroItem>()
        var skip = 0
        while (out.size < limit && skip < 1000) {
            val url = "$base/catalog/${enc(c.type)}/${enc(c.id)}.json?skip=$skip&limit=100"
            val metas = http.json(url, 15 * 60 * 1000L).optJSONArray("metas") ?: break
            if (metas.length() == 0) break
            for (i in 0 until metas.length()) parseMeta(metas.optJSONObject(i) ?: continue, c.type)?.let(out::add)
            skip += metas.length()
            if (metas.length() < 20) break
        }
        return out.take(limit)
    }

    private fun first(m: JSONObject, vararg keys: String) =
        keys.map { m.optString(it).trim() }.firstOrNull { it.isNotBlank() && !it.equals("null", true) }.orEmpty()
    private fun httpUrl(m: JSONObject, vararg keys: String) =
        keys.map { m.optString(it).trim() }.firstOrNull { it.startsWith("http") }.orEmpty()
    private fun big(u: String) = Regex("(/t/p/)(w45|w92|w154|w185|w300|w342|w500|w780|w1280)(/)")
        .replace(u) { it.groupValues[1] + "original" + it.groupValues[3] }
        .replace(Regex("(metahub\\.space/(?:background|logo|poster))/(?:small|medium)/"), "$1/large/")

    private fun parseMeta(m: JSONObject, catType: String): HeroItem? {
        val id = first(m, "id", "_id", "imdb_id", "imdbId")
        val name = first(m, "name", "title", "original_name", "original_title")
        if (id.isBlank() || name.isBlank()) return null
        val type = m.optString("type", catType).ifBlank { catType }
        val poster = httpUrl(m, "poster", "poster_url", "posterUrl")
        val bg = httpUrl(m, "background", "backdrop", "backdropUrl").ifBlank { poster }
        val logo = httpUrl(m, "logo", "logo_url", "logoUrl")
        val rating = listOf("imdbRating", "imdb_rating", "vote_average", "rating", "score").firstNotNullOfOrNull { k ->
            m.opt(k)?.toString()?.toDoubleOrNull()?.takeIf { it in 0.1..10.0 }?.let { String.format(Locale.US, "%.1f", it) }
        }.orEmpty()
        val year = listOf("year", "releaseInfo", "released", "release_date", "first_air_date")
            .firstNotNullOfOrNull { k -> Regex("(19|20)\\d{2}").find(m.optString(k))?.value }.orEmpty()
        val genres = mutableListOf<String>()
        (m.optJSONArray("genres") ?: m.optJSONArray("genre"))?.let { a ->
            for (i in 0 until a.length()) {
                val g = a.opt(i); val n = (if (g is JSONObject) g.optString("name") else g?.toString()).orEmpty().trim()
                if (n.isNotBlank() && genres.size < 3) genres += n
            }
        }
        return HeroItem(
            key = "$type:$id", id = id, type = type, name = name,
            poster = big(poster), background = big(bg), logo = big(logo),
            overview = first(m, "overview", "description", "plot", "synopsis", "summary"),
            rating = rating, year = year, genres = genres, platform = "",
        )
    }

    fun resolve(item: HeroItem): HeroItem = enriched.value[item.key] ?: item

    /** Fetches TMDB details for [item] in the background; no-op without a token. */
    suspend fun enrich(item: HeroItem) {
        val token = settings.tmdbToken
        if (token.isBlank() || enriched.value.containsKey(item.key)) return
        if (System.currentTimeMillis() - (unanswered[item.key] ?: 0L) < 60_000L) return
        withContext(Dispatchers.IO) {
            tmdbLock.withLock {
                if (enriched.value.containsKey(item.key)) return@withLock
                // (No answer: asked again in a minute, not taken for "TMDB doesn't know it" until Glassio starts again.)
                val r = runCatching { tmdb.enrich(item, token, settings.descLang) }.getOrElse { unanswered[item.key] = System.currentTimeMillis(); return@withLock }
                enriched.value = enriched.value + (item.key to (r ?: item))
            }
        }
    }

    private val unanswered = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun clearEnrichment() { enriched.value = emptyMap(); unanswered.clear() }

    // ---- Management
    fun toggleCatalog(key: String) {
        val s = selectedKeys.value.toMutableSet()
        if (!s.remove(key)) s.add(key)
        saveSelected(s)
    }
    fun selectAll(on: Boolean) = saveSelected(if (on) catalogs.value.map { it.key }.toSet() else emptySet())

    /** Reads the add-ons installed in Nuvio through its local "Manage from phone" server. */
    suspend fun connectLocal(): String = withContext(Dispatchers.IO) {
        var arr: JSONArray? = null
        for (port in 8080..8089) {
            try { arr = http.liveArray("http://127.0.0.1:$port/api/addons"); break } catch (_: Exception) { }
        }
        val a = arr ?: return@withContext "Nuvio add-on server not found. Open Nuvio > Add-ons > Manage from phone (QR) and keep it open."
        val urls = linkedSetOf<String>()
        for (i in 0 until a.length()) {
            val u = a.optJSONObject(i)?.optString("url")?.trim().orEmpty()
            if (u.isNotBlank()) urls += canonical(u)
        }
        if (urls.isEmpty()) return@withContext "Nuvio returned no add-ons."
        saveAddons(urls + manual)
        saveSelected(emptySet())
        refresh()
        "Imported ${urls.size} add-ons, ${catalogs.value.size} catalogs."
    }

    suspend fun addAddon(raw: String): String = withContext(Dispatchers.IO) {
        val url = canonical(raw)
        val m = try { http.json(url, 0) } catch (e: Exception) { throw IllegalStateException("Could not read that add-on (${e.message})") }
        val refs = parseCatalogs(url, java.net.URI(url).host ?: "Add-on", m)
        sp.edit().putStringSet("manual_addons", manual + url).apply()
        saveAddons(addons + url)
        saveSelected(selectedKeys.value + refs.filter { it.type == "movie" || it.type == "series" }.map { it.key })
        refresh()
        "Added ${m.optString("name").ifBlank { url }} (${refs.size} catalogs)"
    }

    suspend fun removeAddon(url: String): String = withContext(Dispatchers.IO) {
        sp.edit().putStringSet("manual_addons", manual - url).apply()
        saveAddons(addons - url)
        saveSelected(selectedKeys.value.filterNot { it.startsWith("$url|") }.toSet())
        refresh()
        "Removed"
    }

    /**
     * Turns the account's add-ons on or off. Their catalogs are listed but not put in the carousel by themselves
     * (you pick them, like any other catalog); turning it off also takes theirs out of the carousel.
     */
    suspend fun useAccount(on: Boolean, which: String = "nuvio"): String = withContext(Dispatchers.IO) {
        if (which == "stremio") return@withContext useStremio(on)
        if (!on) {
            // The Nuvio account's alone: one the Stremio account has too stays, with its catalogs.
            val stremioKeys = if (settings.catalogsStremio) stremioAddons.value.map { addonKey(it) }.toSet() else emptySet()
            val only = accountOnly().filter { accountOf(it) == "Nuvio" && addonKey(it) !in stremioKeys }.toSet()
            settings.catalogsNuvio = false
            if (only.isNotEmpty()) saveSelected(selectedKeys.value.filterNot { k -> only.any { k.startsWith("$it|") } }.toSet())
            refresh(); return@withContext "Nuvio account add-ons off"
        }
        settings.catalogsNuvio = true
        val list = account?.invoke() ?: run { settings.catalogsNuvio = false; return@withContext "Couldn't read add-ons from your Nuvio account. Connect it first (Menu, Library & themes)." }
        saveAccount(list)
        refresh()
        val only = accountOnly().size
        val same = list.size - only
        "${list.size} add-ons on your Nuvio account: $only new" + (if (same > 0) ", $same already here (not added twice)" else "") + ". Pick their catalogs below."
    }

    /**
     * Turns the Stremio account's add-ons on or off, as [useAccount] does the Nuvio account's: their catalogs are
     * listed for you to pick; turning it off takes theirs out of the carousel (one also on the TV or on the Nuvio
     * account stays).
     */
    suspend fun useStremio(on: Boolean): String = withContext(Dispatchers.IO) {
        if (!on) {
            val only = accountOnly().filter { accountOf(it) == "Stremio" }.toSet()
            settings.catalogsStremio = false
            if (only.isNotEmpty()) saveSelected(selectedKeys.value.filterNot { k -> only.any { k.startsWith("$it|") } }.toSet())
            refresh(); return@withContext "Stremio account add-ons off"
        }
        settings.catalogsStremio = true
        val list = stremioAccount?.invoke() ?: run { settings.catalogsStremio = false; return@withContext "Couldn't read add-ons from your Stremio account. Connect it first (the row below)." }
        saveStremio(list)
        refresh()
        val only = accountOnly().count { accountOf(it) == "Stremio" }
        val same = list.size - only
        "${list.size} add-ons on your Stremio account: $only new" + (if (same > 0) ", $same already here (not added twice)" else "") + ". Pick their catalogs below."
    }

    fun addonName(url: String) = catalogs.value.firstOrNull { it.addon == url }?.addonName ?: (if (url == JELLYFIN) "Jellyfin" else null) ?: (runCatching { java.net.URI(url).host }.getOrNull() ?: url)
}
