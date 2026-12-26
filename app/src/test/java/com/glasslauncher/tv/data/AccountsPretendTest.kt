package com.glasslauncher.tv.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/** Trakt, Simkl and Jellyfin's own code against a pretend server on this computer: what they ask, and that no one's list loses more than was asked. */
class AccountsPretendTest {
    /** The preferences, in memory. */
    private class Prefs : SharedPreferences {
        val m = HashMap<String, Any?>()
        override fun getAll() = m
        override fun getString(k: String, d: String?) = m[k] as String? ?: d
        @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: MutableSet<String>?) = m[k] as MutableSet<String>? ?: d
        override fun getInt(k: String, d: Int) = m[k] as Int? ?: d
        override fun getLong(k: String, d: Long) = m[k] as Long? ?: d
        override fun getFloat(k: String, d: Float) = m[k] as Float? ?: d
        override fun getBoolean(k: String, d: Boolean) = m[k] as Boolean? ?: d
        override fun contains(k: String) = k in m
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit() = object : SharedPreferences.Editor {
            override fun putString(k: String, v: String?) = apply { m[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { m[k] = v }
            override fun putInt(k: String, v: Int) = apply { m[k] = v }
            override fun putLong(k: String, v: Long) = apply { m[k] = v }
            override fun putFloat(k: String, v: Float) = apply { m[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { m[k] = v }
            override fun remove(k: String) = apply { m.remove(k) }
            override fun clear() = apply { m.clear() }
            override fun commit() = true
            override fun apply() {}
        }
    }
    private val prefs = HashMap<String, Prefs>()
    private val ctx = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs.getOrPut(name) { Prefs() }
    }

    private class Ask(val method: String, val path: String, val head: String, val body: String) { override fun toString() = "$method $path $body" }
    private val asked = CopyOnWriteArrayList<Ask>()
    private lateinit var server: ServerSocket
    private val base get() = "http://127.0.0.1:${server.localPort}"
    @Volatile private var answer: (Ask) -> Pair<Int, String> = { 200 to "{}" }

    @Before fun start() {
        server = ServerSocket(0, 20, java.net.InetAddress.getByName("127.0.0.1"))
        AccountsTest.base = base
        Thread {
            while (true) {
                val c = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { c.use {
                    val i = it.getInputStream().buffered()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) { val b = i.read(); if (b < 0) return@use; head.append(b.toChar()) }
                    val n = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                    val first = head.lineSequence().first().split(' ')
                    val a = Ask(first[0], first[1], head.toString(), String(i.readNBytes(n)))
                    asked += a
                    val (code, text) = answer(a)
                    val out = text.toByteArray()
                    it.getOutputStream().apply { write("HTTP/1.1 $code X\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(out); flush() }
                } }
            }
        }.apply { isDaemon = true }.start()
    }
    @After fun stop() { AccountsTest.base = null; server.close() }

    private fun title(id: String, type: String = "movie") = HeroItem(id, id, type, id, "", "", "", "", "", "", emptyList(), "")
    private fun changes() = asked.filter { it.method != "GET" && "/sync/watched" !in it.path && "/oauth" !in it.path }

    @Test fun `Trakt signs in, reads a long list whole and changes only what is asked`() {
        answer = { a -> when {
            "/oauth/device/code" in a.path -> 200 to """{"device_code":"d","user_code":"ABCD","interval":1,"expires_in":60}"""
            "/oauth/device/token" in a.path -> if (asked.count { "/oauth/device/token" in it.path } < 2) 400 to "" else
                200 to """{"access_token":"A1","refresh_token":"R1","expires_in":604800,"created_at":${System.currentTimeMillis() / 1000}}"""
            "/users/settings" in a.path -> 200 to """{"user":{"username":"me"}}"""
            "/sync/watchlist?" in a.path -> {
                val page = Regex("page=(\\d+)").find(a.path)!!.groupValues[1].toInt()
                val n = if (page == 1) 0 until 250 else if (page == 2) 250 until 300 else IntRange.EMPTY
                200 to n.joinToString(",", "[", "]") { """{"type":"movie","listed_at":"2026-01-01T00:00:00Z","movie":{"ids":{"imdb":"tt$it"}}}""" }
            }
            else -> 201 to "{}"
        } }
        val t = Trakt(ctx)
        assertTrue(t.waitForApproval(t.deviceCode()) { false })
        assertEquals("me", t.user); assertTrue(t.connected)
        assertEquals(300, t.watchlist().size)
        assertTrue(asked.last { "/sync/watchlist?" in it.path }.head.contains("Bearer A1"))
        assertTrue(t.setWatchlist(false, listOf(title("tt5"))))
        val c = changes().single()
        assertEquals("/trakt/sync/watchlist/remove", c.path)
        assertEquals("tt5", JSONObject(c.body).getJSONArray("movies").getJSONObject(0).getJSONObject("ids").getString("imdb"))
    }

    @Test fun `Trakt half read is a failure, not a short list`() {
        val t = Trakt(ctx)
        for (p in prefs.values) p.m.putAll(mapOf("access" to "A", "refresh" to "R", "expires" to System.currentTimeMillis() + 86400_000L * 5))
        answer = { a -> if ("page=1" in a.path) 200 to """[{"type":"movie","movie":{"ids":{"imdb":"tt1"}}}]""" else 502 to "" }
        assertTrue(t.connected)
        assertTrue(runCatching { t.watchlist() }.isFailure)
        // The old sign-in's token refused at the new address is asked for at the old one before anyone is signed out.
        for (p in prefs.values) p.m["expires"] = 1L
        answer = { a -> if ("/oauth/token" in a.path) (if (asked.count { "/oauth/token" in it.path } < 3) 401 to "" else
            200 to """{"access_token":"A2","refresh_token":"R2","expires_in":604800}""") else 200 to "[]" }
        assertEquals(0, t.watchlist().size)
        assertTrue(t.connected); assertTrue(asked.last().head.contains("Bearer A2"))
    }

    private val simklList = """{"movies":[
        {"status":"plantowatch","movie":{"title":"Plain","ids":{"simkl":1,"imdb":"tt1"}}},
        {"status":"plantowatch","last_watched_at":"2025-01-02T00:00:00Z","movie":{"title":"Seen","ids":{"simkl":2,"imdb":"tt2"}}},
        {"status":"plantowatch","user_rating":7,"movie":{"title":"Rated","ids":{"simkl":3,"imdb":"tt3"}}},
        {"status":"completed","user_rating":10,"last_watched_at":"2025-01-02T00:00:00Z","movie":{"title":"Loved","ids":{"simkl":4,"imdb":"tt4"}}}]}"""

    @Test fun `Simkl keeps what was watched and rated`() {
        val lists = mapOf("tt1" to "plantowatch", "tt2" to "plantowatch", "tt3" to "plantowatch", "tt4" to "completed")
        answer = { a -> when {
            "/sync/activities" in a.path -> 200 to """{"all":"1"}"""
            "/sync/all-items" in a.path -> 200 to simklList
            "/sync/watched" in a.path -> 200 to org.json.JSONArray(a.body).let { q -> (0 until q.length()).joinToString(",", "[", "]") { i ->
                val id = q.getJSONObject(i).getJSONObject("ids").getString("imdb")
                """{"simkl":${id.removePrefix("tt")},"list":${lists[id]?.let { "\"$it\"" } ?: "null"}}""" } }
            else -> 200 to "{}"
        } }
        val s = Simkl(ctx).apply { clientId = "test" }
        prefs.getValue("glass_simkl").m["token"] = "T"
        assertEquals(setOf("tt1", "tt2", "tt3"), s.planToWatch()!!.map { it.imdb }.toSet())

        assertTrue(s.setPlanToWatch(false, listOf(title("tt1"))))
        assertTrue(changes().single().let { "/sync/history/remove" in it.path && "\"simkl\":1" in it.body })
        asked.clear()
        // Watched once: moved to the watched ones with its date, never removed.
        assertTrue(s.setPlanToWatch(false, listOf(title("tt2"))))
        assertTrue(changes().single().let { "/sync/add-to-list" in it.path && "completed" in it.body && "2025-01-02" in it.body })
        asked.clear()
        // Only rated: stays (taken out, the rating would go).
        assertFalse(s.setPlanToWatch(false, listOf(title("tt3")))); assertTrue(changes().isEmpty())
        // Added: only one that is in no list; a watched one isn't moved back to planned.
        assertTrue(s.setPlanToWatch(true, listOf(title("tt4"), title("tt9"))))
        assertTrue(changes().single().body.let { "tt9" in it && "tt4" !in it })
        asked.clear()
        // Unliked: only its 10 goes; a 7 the person gave stays.
        assertTrue(s.setLiked(false, listOf(title("tt3")))); assertTrue(changes().isEmpty())
        assertTrue(s.setLiked(false, listOf(title("tt4"))))
        assertTrue(changes().single().let { "/sync/ratings/remove" in it.path && "\"simkl\":4" in it.body })
    }

    @Test fun `Jellyfin signs in, reads and changes a favourite, and signs out when refused`() {
        val film = """{"Id":"f1","Type":"Movie","Name":"Film","ProductionYear":2020,"ProviderIds":{"Imdb":"tt100"},"RunTimeTicks":72000000000,"BackdropImageTags":["a"],"ImageTags":{"Primary":"p"}}"""
        val episode = """{"Id":"e1","Type":"Episode","Name":"Two","SeriesId":"s1","SeriesName":"Show","ParentIndexNumber":1,"IndexNumber":2,"UserData":{"PlayedPercentage":40.0,"LastPlayedDate":"2026-12-01T10:00:00.1234567Z"}}"""
        var refuse = false
        answer = { a -> when {
            refuse -> 401 to ""
            "/System/Info/Public" in a.path -> 200 to """{"ServerName":"Den","Version":"10.10.3"}"""
            "/Users/AuthenticateByName" in a.path -> if ("\"Pw\":\"right\"" in a.body) 200 to """{"AccessToken":"JT","User":{"Id":"u1","Name":"Sam"}}""" else 401 to ""
            "/UserItems/Resume" in a.path -> 200 to """{"Items":[$episode]}"""
            "Ids=s1" in a.path -> 200 to """{"Items":[{"Id":"s1","Type":"Series","ProviderIds":{"Imdb":"tt200"}}]}"""
            "/Items?" in a.path -> 200 to """{"Items":[$film]}"""
            else -> 200 to "{}"
        } }
        val j = Jellyfin(ctx)
        assertEquals("http://box.local:8096", j.normalize("box.local/"))
        assertEquals("Den · 10.10.3", j.check(base).getOrThrow())
        assertEquals("Wrong user name or password", j.signIn(base, "Sam", "wrong").exceptionOrNull()!!.message)
        assertFalse(j.connected)
        j.signIn(base, "Sam", "right").getOrThrow()
        assertTrue(j.connected); assertEquals("Den", j.serverName)
        val e = j.continueWatching().single()
        assertEquals("tt200", e.key); assertEquals(1 to 2, e.season to e.episode); assertEquals(0.4f, e.progress, 0.001f); assertTrue(e.lastPlayed > 0)
        assertEquals("f1", j.find("tt100")!!.id); assertEquals(120, j.latest().single().runtimeMin)
        // The token goes in a header, never in an address (nor in a picture's, which is saved and shared).
        assertTrue(asked.none { "JT" in it.path }); assertTrue(asked.last().head.contains("Token=\"JT\""))
        assertFalse("JT" in heroOf(j, j.find("tt100")!!).toString())
        assertTrue(j.setFavourite("f1", true)); assertTrue(asked.last().let { it.method == "POST" && "/UserFavoriteItems/f1" in it.path })
        assertTrue(j.setFavourite("f1", false)); assertEquals("DELETE", asked.last().method)
        refuse = true
        assertTrue(runCatching { j.search("x") }.isFailure); assertFalse(j.connected)
    }

    // MARK: - Played on demand

    private val soon = System.currentTimeMillis()
    private fun point(s: Int = 1, e: Int = 2, done: Boolean = false) = WatchPoint("tt1234567", s, e, "Show", 600_000, 2_400_000, 60_000, soon, done)
    private fun nuvio() = NuvioAccount(ctx).also { prefs.getValue("glass_nuvio").m.putAll(mapOf("access" to "A", "refresh" to "R", "exp" to soon + 86400_000L)) }

    @Test fun `Nuvio is sent that row alone`() {
        val n = nuvio()
        answer = { 200 to "[]" }
        assertTrue(n.setProgress(point(), look = true))
        val b = JSONObject(asked.single { "sync_push_watch_progress" in it.path }.body)
        val row = b.getJSONArray("p_entries").getJSONObject(0)
        assertEquals(1, b.getJSONArray("p_entries").length())
        assertEquals("tt1234567", row.getString("content_id")); assertEquals("series", row.getString("content_type"))
        assertEquals("tt1234567:1:2", row.getString("video_id")); assertEquals("tt1234567_s1e2", row.getString("progress_key"))
        assertEquals(600_000L, row.getLong("position")); assertEquals(2_400_000L, row.getLong("duration")); assertEquals(soon, row.getLong("last_watched"))
        asked.clear()
        assertTrue(n.setProgress(point(0, 0), look = false))
        val film = JSONObject(asked.single().body).getJSONArray("p_entries").getJSONObject(0)
        assertTrue(film.isNull("season")); assertEquals("movie", film.getString("content_type")); assertEquals("tt1234567", film.getString("progress_key"))
    }

    @Test fun `Nuvio keeps what was watched since, marks a finished one, and says when it failed`() {
        val n = nuvio()
        answer = { a -> 200 to if ("pull_watch_progress" in a.path)
            """[{"content_id":"tt1234567","content_type":"series","season":1,"episode":2,"position":1,"duration":10,"last_watched":${soon + 60_000},"progress_key":"k"}]""" else "[]" }
        assertTrue(n.setProgress(point(), look = true))
        assertTrue(asked.none { "push" in it.path || "delete" in it.path })
        asked.clear(); answer = { 200 to "[]" }
        assertTrue(n.setProgress(point(done = true), look = true))
        assertTrue(asked.any { "sync_push_watched_items" in it.path }); assertTrue(asked.last().let { "sync_delete_watch_progress" in it.path && "tt1234567_s1e2" in it.body })
        assertTrue(asked.none { "sync_push_watch_progress" in it.path })
        answer = { 500 to "" }
        assertFalse(n.setProgress(point(), look = false))
    }

    private val episodes = StremioWatched.order(org.json.JSONArray((1..4).map {
        JSONObject().put("id", "tt1234567:1:$it").put("season", 1).put("episode", it).put("released", if (it < 4) "2020-01-01T00:00:00Z" else "2090-01-01T00:00:00Z") }))
    private fun stremio(item: JSONObject?) = StremioAccount(ctx).also {
        prefs.getValue("glass_stremio").m["authKey"] = "K"
        answer = { a -> 200 to if ("datastoreGet" in a.path) """{"result":${if (item == null) "[]" else "[$item]"}}""" else """{"result":{"success":true}}""" }
    }
    private fun sent() = JSONObject(asked.last { "datastorePut" in it.path }.body).getJSONArray("changes").getJSONObject(0)

    @Test fun `Stremio's new title is being watched, not in the Library`() {
        assertTrue(stremio(null).setProgress(point(), episodes, "Show", "", soon))
        val i = sent()
        assertTrue(i.getBoolean("removed")); assertTrue(i.getBoolean("temp"))
        i.getJSONObject("state").let {
            assertEquals("tt1234567:1:2", it.getString("video_id")); assertEquals(600_000L, it.getLong("timeOffset")); assertEquals(60_000L, it.getLong("timeWatched"))
            assertEquals(2_400_000L, it.getLong("duration")); assertEquals(0, it.getInt("timesWatched"))
        }
    }

    @Test fun `Stremio's saved title keeps everything else, and goes on to its next episode`() {
        val had = JSONObject().put("_id", "tt1234567").put("type", "series").put("name", "Mine").put("removed", false).put("temp", false).put("other", "kept")
            .put("state", JSONObject().put("video_id", "tt1234567:1:1").put("timeWatched", 5).put("overallTimeWatched", 7).put("timesWatched", 1).put("lastWatched", "2020-01-01T00:00:00Z")
                .put("watched", StremioWatched.write(booleanArrayOf(true, false, false, false), episodes.map { it.id })))
        assertTrue(stremio(had).setProgress(point(done = true), episodes, "Show", "", soon))
        val i = sent()
        assertEquals("Mine", i.getString("name")); assertEquals("kept", i.getString("other")); assertFalse(i.getBoolean("removed")); assertFalse(i.getBoolean("temp"))
        val s = i.getJSONObject("state")
        assertEquals("tt1234567:1:3", s.getString("video_id")); assertEquals(1L, s.getLong("timeOffset")); assertEquals(2, s.getInt("timesWatched"))
        assertEquals(listOf(true, true, false, false), StremioWatched.read(s.getString("watched"), episodes.map { it.id })!!.toList())
        // The next one isn't out yet: it stays on the last.
        assertTrue(stremio(null).setProgress(point(e = 3, done = true), episodes, "Show", "", soon))
        assertEquals("tt1234567:1:3", sent().getJSONObject("state").getString("video_id")); assertEquals(0L, sent().getJSONObject("state").getLong("timeOffset"))
    }

    @Test fun `Stremio watched since on another device stays, a refused write is tried again`() {
        val had = JSONObject().put("_id", "tt1234567").put("type", "series").put("state", JSONObject().put("lastWatched", StremioAccount.iso(soon + 60_000)))
        assertTrue(stremio(had).setProgress(point(), episodes, "", "", soon))
        assertTrue(asked.none { "datastorePut" in it.path })
        val a = stremio(null)
        answer = { 500 to "" }
        assertFalse(a.setProgress(point(), episodes, "", "", soon))
    }

    @Test fun `what waits for an account adds up`() {
        val p = point(done = true).then(WatchPoint("tt1234567", 1, 2, "Show", 5, 10, 40_000, soon + 1, false))
        assertTrue(p.done); assertEquals(100_000L, p.spent); assertEquals(5L, p.at); assertEquals(soon + 1, p.time)
        assertEquals(p.key, WatchPoint.of(p.json())!!.key)
        assertEquals(null, WatchPoint.of(JSONObject().put("imdb", "x").put("length", 1)))
    }
}
