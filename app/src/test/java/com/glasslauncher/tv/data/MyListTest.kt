package com.glasslauncher.tv.data

import com.glasslauncher.tv.live.LiveHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** My List: its order, its filters, what's next in it and what Surprise me picks. */
class MyListTest {
    private val now = 1_800_000_000_000L
    private val hour = 3600_000L
    private fun film(n: String, added: Long = 0, year: String = "", rating: String = "", runtime: String = "") =
        HeroItem("movie:$n", n, "movie", n, "", "", "", "", rating, year, emptyList(), "", runtime = runtime, addedAt = added)
    private fun series(n: String) = film(n).copy(key = "series:$n", type = "series")
    private fun show(start: Long, end: Long) = LiveHome.Airing().also { it.start = start; it.end = end }
    private fun next(list: List<HeroItem>, going: List<HeroItem> = emptyList(), count: Map<String, Int> = emptyMap(), airing: List<Airing> = emptyList(),
                     finished: Map<String, Long> = emptyMap(), shows: Map<String, LiveHome.Airing> = emptyMap(), recorded: Map<String, LiveHome.Airing> = emptyMap()) =
        MyList.upNext(list, going.associateBy { it.key }, count, airing.associateBy { it.item.key }, { finished[it] ?: 0 }, shows, recorded, now)

    @Test fun `the lists as one, last saved first, each title once`() {
        val l = MyList.joined(listOf(listOf(film("a", 5), film("b", 3)), listOf(film("c", 4), film("b", 9)), listOf(film("d"), film("e"))))
        assertEquals(listOf("b", "a", "c", "d", "e"), l.map { it.name })
    }

    @Test fun `each order, what isn't known last`() {
        val l = listOf(film("The Bridge", year = "2011", rating = "8.6", runtime = "1h"), film("Alien", year = "1979", rating = "8.5", runtime = "1h 57m"), film("Éclair"), film("Dune", year = "2021", rating = "8.0", runtime = "30 min"))
        fun by(s: String) = MyList.sorted(l, s).map { it.name }
        assertEquals(l.map { it.name }, by("added"))
        assertEquals(listOf("Dune", "The Bridge", "Alien", "Éclair"), by("newest"))
        assertEquals(listOf("Alien", "The Bridge", "Dune", "Éclair"), by("name"))
        assertEquals(listOf("The Bridge", "Alien", "Dune", "Éclair"), by("rating"))
        assertEquals(listOf("Dune", "The Bridge", "Alien", "Éclair"), by("short"))
    }

    @Test fun `the filters`() {
        val a = film("a", runtime = "50 min"); val b = film("b")
        fun shown(f: ListFilter) = listOf(a, b).filter { MyList.shown(it, f, setOf(a.key), mapOf("trakt" to setOf("b"))) }
        assertEquals(listOf(a, b), shown(ListFilter()))
        assertEquals(listOf(b), shown(ListFilter(started = 1)))
        assertEquals(listOf(a), shown(ListFilter(started = 2)))
        assertEquals(listOf(a), shown(ListFilter(length = 60)))      // a length not known doesn't pass
        assertEquals(listOf(b), shown(ListFilter(place = "trakt")))
        assertEquals(emptyList<HeroItem>(), shown(ListFilter(place = "gone")))
        assertFalse(ListFilter().on); assertTrue(ListFilter(length = 30).on)
    }

    @Test fun `up next goes by why, each title once`() {
        val s = series("s"); val on = film("on"); val part = film("part", runtime = "2h"); val rec = film("rec"); val late = film("late"); val week = series("week"); val old = film("old")
        val r = next(listOf(old, week, late, rec, part, on, s),
            going = listOf(part.copy(progress = 0.75f), s.copy(upNext = true, sub = "S2 · E3", episodeTitle = "Low Tide")), count = mapOf(s.key to 2),
            airing = listOf(Airing(week, Episode(1, 6, "Friday", now + 48 * hour), 0)),
            shows = mapOf("on" to show(now - hour, now + hour), "late" to show(now + 3 * hour, now + 4 * hour), "part" to show(now - hour, now + hour)),
            recorded = mapOf("rec" to show(now - 50 * hour, now - 49 * hour), "late" to show(1, 2)))
        // (On a channel now comes before going on with it; a recording before a later showing.)
        assertEquals(listOf("s", "on", "part", "late", "rec", "week", "old"), r.map { it.item.name }.let { l -> l.sortedBy { n -> listOf("s", "on", "part", "late", "rec", "week", "old").indexOf(n) } })
        assertEquals(listOf(NextWhy.NEW, NextWhy.NOW, NextWhy.NOW, NextWhy.RECORDED, NextWhy.RECORDED, NextWhy.COMING, NextWhy.ADDED), r.map { it.why })
        assertEquals(NextUp(s, NextWhy.NEW, 2, 3, "Low Tide", 2), r[0].copy(at = 0))
    }

    @Test fun `what's in progress says what's left`() {
        val f = film("f", runtime = "2h 6m"); val g = film("g")
        val r = next(listOf(f, g), going = listOf(f.copy(progress = 0.5f, watchedAt = 1), g.copy(progress = 0.5f, watchedAt = 2)))
        assertEquals(listOf("g", "f"), r.map { it.item.name })       // the last watched first
        assertEquals(listOf(0, 63), r.map { it.left })
        assertEquals(0.5f, r[1].progress, 0f)
    }

    @Test fun `an episode already watched isn't new`() {
        val s = series("s"); val a = listOf(Airing(s, Episode(1, 4, "", now - 10 * hour), 0))
        assertEquals(NextWhy.NEW, next(listOf(s), airing = a).single().why)
        assertEquals(NextWhy.ADDED, next(listOf(s), airing = a, finished = mapOf(s.key to now - hour)).single().why)
        // Half way through one: that's what's next.
        assertEquals(NextWhy.GOING, next(listOf(s), going = listOf(s.copy(progress = 0.3f, sub = "S1 · E3")), airing = a, count = mapOf(s.key to 1)).single().why)
    }

    @Test fun `later ones soonest first, twelve at most`() {
        val l = (1..20).map { film("f$it") }
        val r = next(l, shows = mapOf("f3" to show(now + 5 * hour, now + 6 * hour), "f9" to show(now + 2 * hour, now + 3 * hour)))
        assertEquals(listOf("f9", "f3", "f1", "f2"), r.take(4).map { it.item.name })
        assertEquals(MyList.NEXT, r.size)
    }

    @Test fun `the row on screen stays in its order`() {
        val r = next(listOf(film("a"), film("b"), film("c")))
        assertEquals(listOf("c", "a", "b"), MyList.kept(listOf("movie:c", "movie:gone", "movie:a"), r).map { it.item.name })
    }

    @Test fun `surprise picks what isn't started first`() {
        val l = (1..6).map { film("f$it") }
        val p = MyList.picks(l, setOf("movie:f1", "movie:f2"), Random(1))
        assertEquals(setOf("f1", "f2"), p.takeLast(2).map { it.name }.toSet())
        assertEquals(6, p.toSet().size)
    }

    @Test fun `surprise's posters have the pick in the middle, none beside itself`() {
        for (seed in 0..200) for (n in listOf(2, 3, 5, 9)) {
            val l = (1..n).map { film("f$it") }
            val r = Random(seed)
            var s = emptyList<HeroItem>()
            for (pick in MyList.picks(l, emptySet(), r) + l.first()) {
                val was = s
                s = MyList.strip(was, pick, l, r)
                assertEquals(pick, s[s.size - 3])
                assertTrue(s.size >= was.size + 2 || was.isEmpty())
                if (n >= 3) for (i in 1 until s.size) assertTrue("$n: ${s.map { it.name }}", s[i] != s[i - 1])
            }
        }
        assertEquals(5, MyList.strip(emptyList(), film("one"), listOf(film("one"))).size)
    }

    @Test fun `days and evenings`() {
        assertEquals(0, MyList.days(now, now)); assertEquals(1, MyList.days(now + 24 * hour, now)); assertEquals(1 to 48, MyList.hours("1h 48m"))
    }
}
