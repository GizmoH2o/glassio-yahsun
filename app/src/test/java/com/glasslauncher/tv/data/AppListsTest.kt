package com.glasslauncher.tv.data

import com.glasslauncher.tv.data.AppLists.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The apps' own lists in Continue Watching: which title an entry is, one card for each, and what stays out. */
class AppListsTest {
    private val aio = "io.github.viren070.aiostreams"
    private val vlc = "org.videolan.vlc"
    private val hour = 3600_000L
    private fun entry(id: String = "a", pkg: String = aio, title: String = "Sicario", s: Int = 0, e: Int = 0, p: Float = 0.5f, at: Long = 10 * hour) =
        Entry(pkg, id, title, "", s, e, "art", "link", p, at, false)
    private fun card(id: String, name: String = "Bleach", sub: String = "S17 · E49", p: Float = 0.3f, at: Long = 10 * hour, source: String = "Nuvio", key: String = "$source:$id") =
        HeroItem(key, id, "series", name, "", "", "", "", "", "", emptyList(), "", progress = p, sub = sub, source = source, watchedAt = at)

    @Test fun `an entry's id says which title it is`() {
        assertEquals("tt3397884", AppLists.imdbOf(aio, "a1110100000033d8fcffffffff000000", 0, 0))
        assertEquals("tt0988824", AppLists.imdbOf(aio, "a141020000000f169800120008000000", 18, 8))
        assertEquals("tt0434665", AppLists.imdbOf(aio, "a1410200000006a1e900110031000000", 17, 49))
        assertEquals("tt7441658", AppLists.imdbOf("com.stremio.one", "tt7441658", 1, 160))
    }

    @Test fun `an id that doesn't fit its episode, or isn't one, says nothing`() {
        assertEquals("", AppLists.imdbOf(aio, "a1410200000006a1e900110031000000", 17, 50))
        assertEquals("", AppLists.imdbOf(aio, "a1110100000033d8fcffffffff000000", 1, 1))
        assertEquals("", AppLists.imdbOf(aio, "zz", 0, 0)); assertEquals("", AppLists.imdbOf(vlc, "681", 0, 0))
        assertEquals("", AppLists.imdbOf(aio, "a142020000000f169800120008000000", 18, 8))       // another service's number
    }

    @Test fun `a title the account has isn't shown twice`() {
        val mine = card("tt0434665")
        // (The app's copy came through the account: the same place, milliseconds apart.)
        assertEquals(listOf(mine), AppLists.joined(listOf(mine), listOf(card("tt0434665", at = 10 * hour + 256, source = "AIOStreams")), emptyList()))
        assertEquals(listOf(mine), AppLists.joined(listOf(mine), listOf(card("other", name = "BLEACH!", source = "AIOStreams")), emptyList()))
    }

    @Test fun `watched further in the app since, its card takes the place`() {
        val mine = card("tt0434665"); val app = card("tt0434665", sub = "S17 · E50", p = 0.1f, at = 12 * hour, source = "AIOStreams")
        assertEquals(listOf(app), AppLists.joined(listOf(mine), listOf(app), emptyList()))
        val back = app.copy(sub = "S17 · E2")
        assertEquals(listOf(mine), AppLists.joined(listOf(mine), listOf(back), emptyList()))
    }

    @Test fun `a film and a series of one name are two titles, and other titles stay`() {
        val film = card("x", name = "Fargo", sub = "", source = "VLC"); val series = card("tt2802850", name = "Fargo")
        assertEquals(listOf(series, film), AppLists.joined(listOf(series), listOf(film), emptyList()))
    }

    @Test fun `finished elsewhere since, it leaves`() {
        val app = card("tt0434665", source = "AIOStreams")
        fun done(e: Int, at: Long) = listOf(Finished("tt0434665", 17, e, at, "Nuvio"))
        assertTrue(AppLists.joined(emptyList(), listOf(app), done(49, 11 * hour)).isEmpty())
        assertEquals(1, AppLists.joined(emptyList(), listOf(app), done(48, 11 * hour)).size)
        assertEquals(1, AppLists.joined(emptyList(), listOf(app), done(49, 2 * hour)).size)       // watched again after
    }

    @Test fun `the same title in two apps is the one watched last`() {
        val a = card("tt1", source = "AIOStreams"); val b = card("tt1", source = "VLC", at = 20 * hour)
        assertEquals(listOf(b), AppLists.joined(emptyList(), listOf(a, b), emptyList()))
        assertEquals(1, AppLists.joined(emptyList(), listOf(a, b.copy(watchedAt = a.watchedAt)), emptyList()).size)
    }

    @Test fun `an app that gives no times keeps its order, and what moves on comes first`() {
        val l = listOf(entry("a", at = 0), entry("b", at = 0))
        val (one, seen) = AppLists.timed(l, emptyMap(), 100 * 24 * hour)
        assertTrue(one[0].at > one[1].at)
        val (same, _) = AppLists.timed(l, seen, 200 * 24 * hour)
        assertEquals(one, same)
        // Watched on: at the front now.
        val (two, _) = AppLists.timed(listOf(l[1].copy(progress = 0.7f), l[0]), seen, 200 * 24 * hour)
        assertEquals(200 * 24 * hour, two[0].at); assertEquals(one[0].at, two[1].at)
        // Changed where it was (the app brought its row up to date): still behind the one ahead of it.
        val (still, _) = AppLists.timed(listOf(l[0], l[1].copy(progress = 0.7f)), seen, 200 * 24 * hour)
        assertEquals(one[0].at, still[0].at); assertTrue(still[1].at < still[0].at)
        // Gone for a moment (the row written anew), it keeps its time.
        val (_, less) = AppLists.timed(l.take(1), seen, 200 * 24 * hour)
        assertEquals(one, AppLists.timed(l, less, 201 * 24 * hour).first)
    }

    @Test fun `taken out, it comes back once watched further`() {
        val e = entry(); val out = mapOf(e.key to e.state)
        assertTrue(AppsWatching.listed(listOf(e), out, { true }, 0).isEmpty())
        assertEquals(1, AppsWatching.listed(listOf(e.copy(at = 11 * hour, progress = 0.6f)), out, { true }, 0).size)
        assertTrue(AppsWatching.listed(listOf(e), emptyMap(), { false }, 0).isEmpty())
        assertTrue(AppsWatching.listed(listOf(e), emptyMap(), { true }, 11 * hour).isEmpty())
        assertEquals(AppsWatching.PER_LIST, AppsWatching.listed((1..30).map { entry("$it") }, emptyMap(), { true }, 0).size)
    }

    @Test fun `a stream in VLC's list opens by its address`() {
        val own = "vlclauncher://org.videolan.vlc/video?contentId="
        assertEquals("http://nas/film.mp4", AppLists.linkOf(vlc, own + 0, "http://nas/film.mp4"))
        assertEquals(own + 10, AppLists.linkOf(vlc, own + 10, "missing://"))
        assertEquals(own + 0, AppLists.linkOf(vlc, own + 0, "missing://"))
        assertEquals(own + 0, AppLists.linkOf(aio, own + 0, "http://nas/film.mp4"))
    }

    @Test fun `VLC's list has no place, what Glassio saw of it does`() {
        val e = entry("0", vlc, "My film.mkv", p = -1f)
        val seen = AppsWatching.Seen(vlc, "My film.mkv", "My film.mkv", "", "", 100, 40, 9 * hour)
        assertEquals(0.4f, AppsWatching.together(listOf(e), listOf(seen))[0].progress, 0.001f)
        assertTrue(AppsWatching.together(listOf(e), listOf(seen.copy(hidden = true, at = 10 * hour))).isEmpty())       // seen to its end, or taken out
        assertFalse(AppsWatching.together(listOf(e), listOf(seen.copy(hidden = true))).isEmpty())
        assertEquals(-1f, AppsWatching.together(listOf(e), emptyList())[0].progress, 0f)
    }
}
