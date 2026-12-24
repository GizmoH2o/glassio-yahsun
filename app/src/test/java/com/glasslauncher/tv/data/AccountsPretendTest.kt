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
}
