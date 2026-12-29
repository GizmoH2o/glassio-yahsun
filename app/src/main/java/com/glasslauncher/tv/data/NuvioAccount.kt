package com.glasslauncher.tv.data

import android.content.Context
import com.glasslauncher.tv.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The Nuvio account (api.nuvio.tv), signed in on the TV with a code like the Nuvio apps do: its Library is the
 * one Nuvio Legacy, the official Nuvio app and the forks that sync with the account all share.
 *
 * Sign-in: an anonymous session asks for a TV code, the person approves it on nuvio.tv with the phone, and the
 * code is exchanged for the account's tokens. Tokens stay on the TV, in their own preferences file.
 *
 * A self-hosted Nuvio backend (its own Supabase project) works too: its address, its anon key and, if it has one,
 * its TV sign-in page are set in Settings → Connections or on the phone page; without that page, the account
 * signs in with its email and password.
 */
class NuvioAccount(ctx: Context) {
    private val sp = ctx.getSharedPreferences("glass_nuvio", Context.MODE_PRIVATE)
    /** The backend: the official one unless a self-hosted one is set. */
    val server: String get() = sp.getString("server", "").orEmpty()
    private val customKey: String get() = sp.getString("serverKey", "").orEmpty()
    /** The page where a TV code is approved (the official nuvio.tv one by default). */
    val loginPage: String get() = sp.getString("loginPage", "").orEmpty().ifBlank { if (custom) "" else OFFICIAL_LOGIN }
    val custom: Boolean get() = server.isNotBlank()
    private val key: String get() = if (custom) customKey else BuildConfig.NUVIO_ANON_KEY
    private val base: String get() = AccountsTest.base?.plus("/nuvio") ?: if (custom) server else OFFICIAL

    /**
     * Uses a self-hosted backend ([url] blank: the official one again). Signs out first: an account's tokens
     * belong to the server that gave them.
     */
    fun setServer(url: String, anonKey: String, login: String) {
        val u = url.trim().trimEnd('/')
        require(u.isBlank() || u.startsWith("https://") || u.startsWith("http://")) { "The address starts with https://" }
        require(u.isBlank() || anonKey.isNotBlank() || u == server && customKey.isNotBlank()) { "Add the server's anon key (Supabase → Project Settings → API)" }
        signOut()
        sp.edit().putString("server", u).apply {
            if (u.isBlank()) { remove("serverKey"); remove("loginPage") }
            else { if (anonKey.isNotBlank()) putString("serverKey", anonKey.trim()); putString("loginPage", login.trim()) }
        }.apply()
    }

    val available: Boolean get() = key.isNotBlank()
    val connected: Boolean get() = sp.getString("refresh", "").orEmpty().isNotBlank()
    val email: String get() = sp.getString("email", "").orEmpty()
    @Volatile var lastError: String = ""

    data class Code(val code: String, val url: String, val nonce: String, val anon: String, val interval: Int)

    private fun call(path: String, body: JSONObject, bearer: String?): Pair<Int, String> {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 15000
        c.requestMethod = "POST"
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("apikey", key)
        c.setRequestProperty("Authorization", "Bearer ${bearer ?: key}")
        try {
            c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = runCatching { (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            return code to text
        } finally { c.disconnect() }
    }

    /** Step 1: a code to approve at nuvio.tv (shown as a QR). */
    fun startLogin(): Code {
        val (sc, st) = call("/auth/v1/signup", JSONObject(), null)
        val anon = if (sc in 200..299) JSONObject(st).optString("access_token") else ""
        check(anon.isNotBlank()) { "Nuvio answered HTTP $sc" }
        val nonce = java.util.UUID.randomUUID().toString()
        fun start(withName: Boolean) = call("/rest/v1/rpc/start_tv_login_session", JSONObject()
            .put("p_device_nonce", nonce).put("p_redirect_base_url", "https://nuvio.tv/tv-login")
            .apply { if (withName) put("p_device_name", "Glassio Yahsun") }, anon)
        var (code, text) = start(true)
        if (code !in 200..299) { val r = start(false); code = r.first; text = r.second }
        check(code in 200..299) { "Nuvio answered HTTP $code" }
        val o = text.trim().let { if (it.startsWith("[")) JSONArray(it).getJSONObject(0) else JSONObject(it) }
        val c = o.getString("code")
        val page = o.optString("web_url").ifBlank { loginPage.takeIf { it.isNotBlank() }?.let { "$it?code=$c" }.orEmpty() }
        check(page.isNotBlank()) { "This server has no TV sign-in page: sign in with email instead" }
        return Code(c, page, nonce, anon, o.optInt("poll_interval_seconds", 3).coerceIn(1, 30))
    }

    /** Step 2: waits until the code is approved, then keeps the account's tokens. */
    fun waitForApproval(c: Code, cancelled: () -> Boolean): Boolean {
        lastError = "The code expired"
        val end = System.currentTimeMillis() + 10 * 60_000L
        while (System.currentTimeMillis() < end && !cancelled()) {
            Thread.sleep(c.interval * 1000L)
            val (pc, pt) = runCatching { call("/rest/v1/rpc/poll_tv_login_session", JSONObject().put("p_code", c.code).put("p_device_nonce", c.nonce), c.anon) }
                .getOrNull() ?: continue
            if (pc !in 200..299) continue
            val o = pt.trim().let { if (it.startsWith("[")) JSONArray(it).optJSONObject(0) ?: JSONObject() else JSONObject(it) }
            when (val status = o.optString("status")) {
                "", "pending" -> continue
                "expired", "cancelled" -> { lastError = "The code $status"; return false }
                else -> {
                    val (ec, et) = call("/functions/v1/tv-logins-exchange", JSONObject().put("code", c.code).put("device_nonce", c.nonce), c.anon)
                    if (ec in 200..299 && keep(et)) return true
                    if (ec >= 500) continue
                    Glog.w("Nuvio exchange ($status): HTTP $ec"); lastError = "Nuvio refused the sign-in (HTTP $ec)"; return false
                }
            }
        }
        return false
    }

    private fun keep(text: String): Boolean {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return false
        val s = o.optJSONObject("session") ?: o
        val access = s.optString("access_token"); val refresh = s.optString("refresh_token")
        if (access.isBlank() || refresh.isBlank()) return false
        val exp = System.currentTimeMillis() + s.optLong("expires_in", 3600) * 1000
        val mail = (s.optJSONObject("user") ?: o.optJSONObject("user"))?.optString("email").orEmpty()
        sp.edit().putString("access", access).putString("refresh", refresh).putLong("exp", exp)
            .apply { if (mail.isNotBlank()) putString("email", mail) }.apply()
        return true
    }

    // One refresh at a time: the Library and Continue Watching ask from their own threads, and a refresh token is
    // good for one use.
    @Synchronized
    private fun access(refused: String? = null): String? {
        if (!connected) return null
        val a = sp.getString("access", "").orEmpty()
        // ([refused]: the one the server just turned down. Another thread may have changed it already.)
        if (a.isNotBlank() && a != refused && System.currentTimeMillis() < sp.getLong("exp", 0) - 60_000) return a
        val (c, t) = call("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", sp.getString("refresh", "")), null)
        if (c in 200..299 && keep(t)) return sp.getString("access", null)
        Glog.w("Nuvio refresh: HTTP $c")
        if (c == 400 || c == 401) signOut()
        return null
    }

    /** Signs in with the account's email and password (any Nuvio backend, self-hosted ones included). Blocking. */
    fun signInWithPassword(email: String, password: String): Boolean {
        lastError = ""
        val (c, t) = runCatching { call("/auth/v1/token?grant_type=password", JSONObject().put("email", email.trim()).put("password", password), null) }
            .getOrElse { lastError = it.message ?: "No answer"; return false }
        if (c in 200..299 && keep(t)) {
            if (email.isNotBlank() && this.email.isBlank()) sp.edit().putString("email", email.trim()).apply()
            return true
        }
        lastError = runCatching { JSONObject(t).let { it.optString("error_description").ifBlank { it.optString("msg") } } }.getOrNull()?.ifBlank { null } ?: "HTTP $c"
        return false
    }

    /** Signs out (the server chosen stays). */
    fun signOut() { sp.edit().remove("access").remove("refresh").remove("exp").remove("email").apply() }

    companion object {
        /**
         * A list read [size] rows at a time while other devices may change it. Each page starts with the last row of the one
         * before: when it doesn't, or has a row of an earlier page, rows moved between the two and one may be in neither. It is
         * read again then, three times at most, and what any of them had counts.
         */
        internal fun <T> overlapped(size: Int, key: (T) -> String, page: (offset: Int) -> List<T>): List<T> {
            val all = LinkedHashMap<String, T>()
            repeat(3) {
                val seen = LinkedHashSet<String>(); var moved = false; var offset = 0
                do {
                    val p = page(offset); val keys = p.map(key)
                    if (offset > 0 && (keys.firstOrNull() != seen.last() || keys.drop(1).any { it in seen })) moved = true
                    seen += keys; p.forEachIndexed { i, t -> all[keys[i]] = t }
                    offset += size - 1
                } while (p.size == size && (offset < 20_000 || error("the list doesn't end")))
                if (!moved) return all.values.toList()
            }
            return all.values.toList()
        }
        const val OFFICIAL = "https://api.nuvio.tv"
        const val OFFICIAL_LOGIN = "https://nuvio.tv/tv-login"
    }

    private fun rawPage(profile: Int, offset: Int, tok0: String): Pair<JSONArray, String> {
        var tok = tok0
        val body = JSONObject().put("p_profile_id", profile).put("p_limit", 500).put("p_offset", offset)
        var (c, t) = call("/rest/v1/rpc/sync_pull_library", body, tok)
        if (c == 401) { tok = access(tok) ?: error("signed out"); val r = call("/rest/v1/rpc/sync_pull_library", body, tok); c = r.first; t = r.second }
        check(c in 200..299) { "Nuvio answered HTTP $c" }
        return JSONArray(t) to tok
    }

    private val clientId: String get() = sp.getString("client", null) ?: java.util.UUID.randomUUID().toString().also { sp.edit().putString("client", it).apply() }

    /** The account's whole Library as the server keeps it, and the token that read it. Never an empty or half-read list for a
     *  failure: the sync would take every title missing from it for a removed one. */
    private fun rawLibrary(profile: Int): Pair<List<JSONObject>, String> {
        var tok = access() ?: error("Nuvio couldn't be reached")
        return overlapped(500, { it.optString("content_type") + ":" + it.optString("content_id") }) { offset ->
            val (a, t) = rawPage(profile, offset, tok); tok = t
            (0 until a.length()).map { a.getJSONObject(it) }
        } to tok
    }

    /**
     * Adds titles to the account's Library, or takes them out: those alone, as Nuvio's own apps do. (The whole list was
     * written back for each change before: whatever another TV or phone had saved meanwhile went with it, and everything
     * after the first 2,000 titles.)
     */
    fun setSaved(add: Boolean, titles: List<HeroItem>, profile: Int = 1): Boolean = runCatching {
        val (rows, tok) = rawLibrary(profile)
        val there = rows.groupBy({ it.optString("content_id") }, { it.optString("content_type") })
        val now = System.currentTimeMillis()
        val change = if (add) titles.filter { it.id !in there }.mapIndexed { i, t ->
            JSONObject().put("content_id", t.id).put("content_type", if (t.type.equals("movie", true)) "movie" else "series").put("name", t.name.ifBlank { "Untitled" })
                .put("poster", t.poster.ifBlank { JSONObject.NULL }).put("poster_shape", "POSTER").put("background", t.background.ifBlank { JSONObject.NULL })
                .put("description", "").put("release_info", "").put("imdb_rating", JSONObject.NULL).put("genres", JSONArray()).put("addon_base_url", JSONObject.NULL)
                // (Each its own moment: the server lists them by it, page by page, and equal ones in any order.)
                .put("added_at", now - i)
        } else titles.flatMap { t -> there[t.id].orEmpty().map { type -> JSONObject().put("content_id", t.id).put("content_type", type) } }
        change.chunked(500).all { some ->
            val body = JSONObject().put("p_profile_id", profile).put("p_origin_client_id", clientId).put(if (add) "p_items" else "p_keys", JSONArray(some))
            val (c, _) = call(if (add) "/rest/v1/rpc/sync_push_library_items" else "/rest/v1/rpc/sync_delete_library_items", body, tok)
            if (c !in 200..299) Glog.w("Nuvio library ${if (add) "add" else "remove"}: HTTP $c")
            c in 200..299
        }
    }.getOrElse { Glog.w("Nuvio library change", it); false }

    private fun get(pathQuery: String, bearer: String): Pair<Int, String> {
        val c = URL(base + pathQuery).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 15000
        c.setRequestProperty("apikey", key)
        c.setRequestProperty("Authorization", "Bearer $bearer")
        try {
            val code = c.responseCode
            val text = runCatching { (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            return code to text
        } finally { c.disconnect() }
    }

    /** The account id inside the access token (its "sub"). */
    private fun userId(tok: String): String = runCatching {
        val part = tok.split(".")[1]
        JSONObject(String(android.util.Base64.decode(part, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP))).optString("sub")
    }.getOrDefault("")

    /**
     * The add-ons installed on the account (profile 1, in the account's order, only the ones turned on): the same
     * list Nuvio Legacy and the Nuvio web app read. Null when it couldn't be read (signed out, offline).
     */
    fun addons(profile: Int = 1): List<String>? = runCatching {
        var tok = access() ?: return null
        val uid = userId(tok).ifBlank { return null }
        val q = "/rest/v1/addons?user_id=eq.$uid&profile_id=eq.$profile&select=*&order=sort_order.asc"
        var (c, t) = get(q, tok)
        if (c == 401) { tok = access(tok) ?: return null; val r = get(q, tok); c = r.first; t = r.second }
        if (c !in 200..299) { Glog.w("Nuvio add-ons: HTTP $c"); lastError = "Nuvio answered HTTP $c"; return null }
        val a = JSONArray(t)
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .filter { !it.has("enabled") || it.opt("enabled").toString() != "false" }
            .map { it.optString("url").trim() }
            .filter { it.startsWith("http") || it.startsWith("stremio") }
    }.getOrElse { Glog.w("Nuvio add-ons", it); null }

    /** One title in progress in the official Nuvio app (and the apps that sync with the account), as the account keeps it. */
    data class Progress(val id: String, val type: String, val season: Int, val episode: Int, val percent: Int, val at: Long, val key: String)

    /**
     * What's being watched, as the official Nuvio app saves it to the account (profile 1): the same list its own
     * Continue Watching reads. Null when it couldn't be read (signed out, offline).
     */
    fun watchProgress(profile: Int = 1): List<Progress>? = runCatching {
        var tok = access() ?: return null
        val body = JSONObject().put("p_profile_id", profile)
        var (c, t) = call("/rest/v1/rpc/sync_pull_watch_progress", body, tok)
        if (c == 401) { tok = access(tok) ?: return null; val r = call("/rest/v1/rpc/sync_pull_watch_progress", body, tok); c = r.first; t = r.second }
        if (c !in 200..299) { Glog.w("Nuvio watch progress: HTTP $c"); lastError = "Nuvio answered HTTP $c"; return null }
        val a = JSONArray(t)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("content_id").trim()
            val dur = o.optLong("duration"); val pos = o.optLong("position")
            if (id.isBlank() || dur <= 0) return@mapNotNull null
            val season = if (o.isNull("season")) 0 else o.optInt("season")
            val episode = if (o.isNull("episode")) 0 else o.optInt("episode")
            val type = if (o.optString("content_type").equals("movie", true)) "movie" else "series"
            Progress(id, type, season, episode, (pos * 100 / dur).toInt().coerceIn(0, 100), o.optLong("last_watched"), o.optString("progress_key"))
        }
    }.getOrElse { Glog.w("Nuvio watch progress", it); null }

    /**
     * Marks a film, or one episode, watched on the account, as the Nuvio apps do: the server adds (or updates) only the
     * rows it's sent, so the rest of what's been watched stays as it is.
     */
    fun markWatched(id: String, type: String, title: String, season: Int, episode: Int, profile: Int = 1): Boolean = runCatching {
        var tok = access() ?: return false
        val movie = type == "movie"
        val item = JSONObject().put("content_id", id).put("content_type", if (movie) "movie" else "series").put("title", title.ifBlank { id })
            .put("season", if (movie) JSONObject.NULL else season).put("episode", if (movie) JSONObject.NULL else episode)
            .put("watched_at", System.currentTimeMillis())
        val body = JSONObject().put("p_items", JSONArray().put(item)).put("p_profile_id", profile).put("p_origin_client_id", clientId)
        var c = call("/rest/v1/rpc/sync_push_watched_items", body, tok).first
        if (c == 401) { tok = access(tok) ?: return false; c = call("/rest/v1/rpc/sync_push_watched_items", body, tok).first }
        if (c !in 200..299) { Glog.w("Nuvio mark watched: HTTP $c"); lastError = "Nuvio answered HTTP $c" }
        c in 200..299
    }.getOrElse { Glog.w("Nuvio mark watched", it); false }

    /**
     * Where a film or an episode is, as the Nuvio apps save it: that row alone. Watched to its end, it's marked watched and
     * its row goes, as theirs does. [look]: first whether another device has watched it since (its row stays then). Whether
     * it's settled, false to try again.
     */
    fun setProgress(p: WatchPoint, look: Boolean, profile: Int = 1): Boolean = runCatching {
        if (look) {
            val had = watchProgress(profile) ?: return false
            if (had.any { it.id == p.imdb && it.season == p.season && it.episode == p.episode && it.at > p.time + 1000 }) return true
        }
        if (p.done) return markWatched(p.imdb, p.type, p.name, p.season, p.episode, profile) && removeProgress(listOf(p.nuvioKey), profile)
        var tok = access() ?: return false
        val row = JSONObject().put("content_id", p.imdb).put("content_type", p.type).put("video_id", p.key)
            .put("season", if (p.movie) JSONObject.NULL else p.season).put("episode", if (p.movie) JSONObject.NULL else p.episode)
            .put("position", p.at).put("duration", p.length).put("last_watched", p.time).put("progress_key", p.nuvioKey)
        val body = JSONObject().put("p_profile_id", profile).put("p_origin_client_id", clientId).put("p_entries", JSONArray().put(row))
        var c = call("/rest/v1/rpc/sync_push_watch_progress", body, tok).first
        if (c == 401) { tok = access(tok) ?: return false; c = call("/rest/v1/rpc/sync_push_watch_progress", body, tok).first }
        if (c !in 200..299) { Glog.w("Nuvio progress: HTTP $c"); lastError = "Nuvio answered HTTP $c" }
        c in 200..299
    }.getOrElse { Glog.w("Nuvio progress", it); false }

    /** Takes titles out of the account's watch progress (removed from Continue Watching here, so in Nuvio too). */
    fun removeProgress(keys: List<String>, profile: Int = 1): Boolean = runCatching {
        if (keys.isEmpty()) return true
        var tok = access() ?: return false
        val body = JSONObject().put("p_keys", JSONArray(keys)).put("p_profile_id", profile).put("p_origin_client_id", clientId)
        var c = call("/rest/v1/rpc/sync_delete_watch_progress", body, tok).first
        if (c == 401) { tok = access(tok) ?: return false; c = call("/rest/v1/rpc/sync_delete_watch_progress", body, tok).first }
        if (c !in 200..299) Glog.w("Nuvio remove progress: HTTP $c")
        c in 200..299
    }.getOrElse { Glog.w("Nuvio remove progress", it); false }

    /** An episode marked watched on the account (finished in Nuvio, or marked by hand). */
    data class Watched(val imdb: String, val season: Int, val episode: Int, val at: Long)

    /**
     * The account's watched episodes (newest first), where Nuvio's own "Next up" comes from: a finished
     * episode leaves the watch progress, so the next one has to be worked out from these. Null on failure.
     */
    fun watchedEpisodes(profile: Int = 1, maxPages: Int = 4): List<Watched>? = watchedItems(profile, maxPages)?.filter { it.season > 0 && it.episode > 0 }

    /** The account's watched films, by IMDb id. Null on failure. */
    fun watchedFilms(): Set<String>? = watchedItems()?.filter { it.season <= 0 && it.episode <= 0 }?.mapTo(HashSet()) { it.imdb }

    /** Both (a film's season and episode are 0), newest first. */
    private fun watchedItems(profile: Int = 1, maxPages: Int = 4): List<Watched>? = runCatching {
        var tok = access() ?: return null
        val out = mutableListOf<Watched>()
        var page = 1
        while (page <= maxPages) {
            val body = JSONObject().put("p_profile_id", profile).put("p_page", page).put("p_page_size", 900)
            var (c, t) = call("/rest/v1/rpc/sync_pull_watched_items", body, tok)
            if (c == 401) { tok = access(tok) ?: return null; val r = call("/rest/v1/rpc/sync_pull_watched_items", body, tok); c = r.first; t = r.second }
            check(c in 200..299) { "Nuvio answered HTTP $c" }
            val a = JSONArray(t)
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val imdb = o.optString("content_id").substringBefore(':')
                if (!imdb.startsWith("tt")) continue
                val season = o.optInt("season", 0); val ep = o.optInt("episode", 0)
                val at = o.opt("watched_at").let { v -> (v as? Number)?.toLong() ?: runCatching { java.time.OffsetDateTime.parse(v.toString()).toInstant().toEpochMilli() }.getOrNull() } ?: 0L
                out += Watched(imdb, season, ep, at)
            }
            if (a.length() < 900) break
            page++
        }
        out.sortedByDescending { it.at }
    }.getOrElse { Glog.w("Nuvio watched", it); null }

    /** Takes a title out of the account's Continue Watching. */
    fun deleteProgress(key: String, profile: Int = 1): Boolean = runCatching {
        val tok = access() ?: return false
        call("/rest/v1/rpc/sync_delete_watch_progress", JSONObject().put("p_profile_id", profile).put("p_keys", JSONArray().put(key)), tok).first in 200..299
    }.getOrDefault(false)

    data class Saved(val id: String, val type: String, val name: String, val poster: String, val background: String,
                     val description: String, val year: String, val at: Long)

    /** The account's Library (profile 1, newest first). Throws when it can't be read whole. */
    fun library(profile: Int = 1): List<Saved> = rawLibrary(profile).first.map { o ->
        fun str(k: String) = o.optString(k).takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        val at = runCatching { java.time.OffsetDateTime.parse(str("added_at")).toInstant().toEpochMilli() }.getOrDefault(0L)
        Saved(str("content_id"), str("content_type").ifBlank { "movie" }, str("name"), str("poster"), str("background"),
            str("description"), Regex("(19|20)\\d{2}").find(str("release_info"))?.value.orEmpty(), at)
    }.sortedByDescending { it.at }
}
