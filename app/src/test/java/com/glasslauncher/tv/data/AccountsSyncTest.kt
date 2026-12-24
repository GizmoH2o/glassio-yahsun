package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** The accounts: lists read whole, and the sync taking out only what a person took out. (From upstream Glassio 6.3.) */
class AccountsSyncTest {
    /** A list is read to its end, and one that lost most of its titles at once isn't taken for a person's removals. */
    @Test fun listsAreReadWholeAndABadAnswerRemovesNothing() {
        val all = (1..620).toList()
        assertEquals(all, com.glasslauncher.tv.data.Trakt.allPages { n -> all.drop((n - 1) * 250).take(250) })
        assertEquals(true, runCatching { com.glasslauncher.tv.data.Trakt.allPages { n -> if (n == 2) error("HTTP 502") else all.take(250) } }.isFailure)
        val s = com.glasslauncher.tv.data.Sync; val ten = (1..10).map { "movie:tt$it" }.toSet()
        assertEquals(true, s.mostlyGone(ten, emptySet())); assertEquals(true, s.mostlyGone(ten, ten.take(4).toSet()))
        assertEquals(false, s.mostlyGone(ten, ten.take(5).toSet())); assertEquals(false, s.mostlyGone(setOf("movie:tt1"), emptySet()))
    }

    /** The accounts' sync: what the person took out of Nuvio or Glassio goes from every list, and nothing else does. */
    @Test fun syncTakesOutOnlyWhatThePersonTookOut() {
        fun ids(s: String) = s.split(' ').filter { it.isNotBlank() }.map { "tt$it" }.toSet()
        fun nuvio(before: String?, now: String) = com.glasslauncher.tv.data.Sync.Side(before?.let { ids(it) }, ids(now), own = true)
        fun trakt(before: String?, now: String, left: String = "") = com.glasslauncher.tv.data.Sync.Side(before?.let { ids(it) }, ids(now), own = false, left = ids(left))
        fun plan(n: com.glasslauncher.tv.data.Sync.Side, t: com.glasslauncher.tv.data.Sync.Side, gone: String = "") = com.glasslauncher.tv.data.Sync.plan(listOf(n, t), ids(gone))
        // The first sync only puts the lists together.
        plan(nuvio(null, "1 2"), trakt(null, "2 3")).let { assertEquals(listOf(ids("3"), ids("1")), it.add); assertEquals(listOf(ids(""), ids("")), it.remove) }
        // Watched: Trakt lets go of it by itself. It stays in Nuvio, and isn't put back on Trakt, then or later.
        plan(nuvio("1 2", "1 2"), trakt("1 2", "1")).let { assertEquals(listOf(ids(""), ids("")), it.remove); assertEquals(listOf(ids(""), ids("")), it.add); assertEquals(ids("2"), it.left[1]); assertEquals(ids(""), it.gone) }
        plan(nuvio("1 2", "1 2"), trakt("1", "1", left = "2")).let { assertEquals(ids(""), it.add[1]); assertEquals(ids("2"), it.left[1]) }
        // Taken out of Nuvio by the person: out of Trakt too; tried again when that failed, and not brought back meanwhile.
        plan(nuvio("1 2", "1"), trakt("1 2", "1 2")).let { assertEquals(ids("2"), it.remove[1]); assertEquals(ids(""), it.add[0]); assertEquals(ids("2"), it.gone) }
        plan(nuvio("1", "1"), trakt("1 2", "1 2"), gone = "2").let { assertEquals(ids("2"), it.remove[1]); assertEquals(ids(""), it.add[0]) }
        // Saved again, in either: back in both, also one that had once left Trakt by itself.
        plan(nuvio("1", "1"), trakt("1", "1 2"), gone = "2").let { assertEquals(ids("2"), it.add[0]); assertEquals(ids(""), it.gone) }
        assertEquals(ids(""), plan(nuvio("1 2", "1"), trakt("1", "1", left = "2")).left[1])
        assertEquals(ids("2"), plan(nuvio("1", "1 2"), trakt("1", "1"), gone = "2").add[1])
        // One that left Trakt's list, or Simkl's as far as it can be seen, is asked for there when it is taken out.
        assertEquals(ids("2"), plan(nuvio("1 2", "1"), trakt("1", "1", left = "2")).remove[1])
        // Most of Nuvio's list gone (Sync.odd): what left it isn't put back there, nor taken out of the others.
        plan(com.glasslauncher.tv.data.Sync.Side(ids("1"), ids("1"), own = true, left = ids("2 3")), trakt("1 2 3", "1 2 3"))
            .let { assertEquals(listOf(ids(""), ids("")), it.add); assertEquals(listOf(ids(""), ids("")), it.remove); assertEquals(ids("2 3"), it.left[0]) }
        // An account signed in just now is never emptied by what was taken out before.
        plan(nuvio("1 2", "1"), trakt(null, "1 2")).let { assertEquals(listOf(ids(""), ids("")), it.remove) }
        // Only titles the others can know are sent.
        assertEquals(ids(""), com.glasslauncher.tv.data.Sync.plan(listOf(com.glasslauncher.tv.data.Sync.Side(null, setOf("kitsu:7"), true), trakt(null, "")), emptySet()).add[1])
    }

    /** Simkl's list: what can be taken out of "plan to watch", what has to be moved, and what stays for its rating. */
    @Test fun simklRows() {
        fun row(kind: String, imdb: String, list: String, rating: String = "null", seen: String = "null", of: String = "0/10", more: String = "") =
            """{"status":"$list","user_rating":$rating,"last_watched_at":$seen,"watched_episodes_count":${of.substringBefore('/')},"total_episodes_count":${of.substringAfter('/')},$more"$kind":{"title":"T","poster":null,"ids":{"simkl":7,"imdb":"$imdb"}}}"""
        val s = com.glasslauncher.tv.data.Simkl
        assertEquals(0, s.rowsIn("null").size); assertEquals(0, s.rowsIn("{}").size)
        val l = s.rowsIn("""{"movies":[${row("movie", "tt1", "plantowatch")},${row("movie", "tt2", "completed", "8")},${row("movie", "tt3", "completed")},${row("movie", "tt4", "plantowatch", "10")}],
            "shows":[${row("show", "tt5", "plantowatch", "9", "\"2026-05-15T00:13:09Z\"", "4/10")},${row("show", "tt6", "plantowatch", seen = "\"2026-05-15T00:13:09Z\"", of = "10/10")}],
            "anime":[${row("show", "", "plantowatch", more = "\"anime_type\":\"movie\",")}]}""")
        assertEquals(listOf("tt1", "tt2", "tt4", "tt5", "tt6", ""), l.map { it.imdb })
        assertEquals(listOf(false, false, true, false, false, false), l.map { it.stays })
        assertEquals(listOf("", "", "", "2026-05-15T00:13:09Z", "2026-05-15T00:13:09Z", ""), l.map { it.seen })
        assertEquals(listOf(false, true), l.subList(3, 5).map { it.whole })
        assertEquals("shows" to "movie", l.last().let { it.kind to it.type }); assertEquals("", l[0].poster)
    }

    /** A long list read page by page: whole, also when a title goes from it in between. */
    @Test fun pagesThatMove() {
        val n = com.glasslauncher.tv.data.NuvioAccount
        val list = (1..1200).map { "$it" }.toMutableList(); var asked = 0
        fun read(between: (Int) -> Unit = {}) = n.overlapped(500, { it: String -> it }) { offset -> asked++; list.drop(offset).take(500).also { between(asked) } }
        assertEquals(list, read()); assertEquals(3, asked)
        for (size in listOf(0, 1, 499, 500, 501, 998, 999, 1000)) assertEquals(size, n.overlapped(500, { it: String -> it }) { list.take(size).drop(it).take(500) }.size)
        // (The first title goes after the first page: without the check "501" was in neither page.)
        asked = 0; val got = read { if (it == 1) list.removeAt(0) }
        assertEquals(true, got.containsAll(list)); assertEquals(6, asked)
    }

    /** The weather is asked again soon after a failure, and never more often than it was once it answers. */
    @Test fun weatherCityWithItsCountry() {
        org.junit.Assert.assertEquals(listOf("Montego Bay", "Jamaica"), Weather.townAndPlace("Montego Bay. Jamaica"))
        org.junit.Assert.assertEquals(listOf("Paris", "Texas", "US"), Weather.townAndPlace("Paris, Texas, US"))
        org.junit.Assert.assertEquals(listOf("St. Louis"), Weather.townAndPlace("St. Louis"))
        val a = org.json.JSONArray("""[{"name":"Paris","country":"France","country_code":"FR"},{"name":"Paris","country":"United States","country_code":"US","admin1":"Texas"}]""")
        org.junit.Assert.assertEquals("Texas", Weather.inPlace(a, listOf("texas", "US"))!!.getString("admin1"))
        org.junit.Assert.assertNull(Weather.inPlace(a, listOf("Jamaica")))
    }
    @Test fun weatherRetries() {
        assertEquals(15 * 60_000L, Weather.retryMs(0)); assertEquals(15_000L, Weather.retryMs(1)); assertEquals(30_000L, Weather.retryMs(2))
        assertEquals(15 * 60_000L, Weather.retryMs(7)); assertEquals(15 * 60_000L, Weather.retryMs(500))
    }
}
