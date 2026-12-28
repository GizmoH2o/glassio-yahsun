package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The categories of a real list (192 of them), joined and folded. */
class LiveFoldTest {
    private val names = """
24/7 Action & Crime
24/7 Adult
24/7 Anime
24/7 Christmas
24/7 Classic
24/7 Comedy & Drama
24/7 Documentary
24/7 Kids
24/7 Movies
24/7 Music Choice
24/7 Music Videos
24/7 Netflix
24/7 Reality
24/7 Sci-Fi & Fantasy
24/7 Soaps
24/7 Sports
24/7 Teen Cartoons
24/7 Toddler
4K / UHD
AU | Sports
AU | Television
Ambiance | Channels
Arabic | Sports
CA | Entertainment
CA | Kids
CA | Movies
CA | News
CA | Regional
CA | Sports
CAR | Entertainment
CAR | Sports
Christmas 2026
IE | Entertainment
IE | Sky
India | TV
Italy | TV (Test)
NZ | Sports
New Zealand | TV
OnePlay | Adventure
OnePlay | Amazon Prime
OnePlay | Anime
OnePlay | Apple TV+ Series (ES)
OnePlay | Apple TV+ Series
OnePlay | BBC iplayer Series
OnePlay | Cine (ES)
OnePlay | Cinema
OnePlay | Disney+ Series
OnePlay | HBO Max Original
OnePlay | Hulu Original
OnePlay | Kids International
OnePlay | MoviStar+ Estrenos (ES)
OnePlay | MoviStar+ Series (ES)
OnePlay | Netflix Movies
OnePlay | Netflix Series (ES)
OnePlay | Netflix Series
OnePlay | Paramount+ Original
OnePlay | Peacock Original
OnePlay | Prime Video Series (ES)
OnePlay | Reality Shows
OnePlay | Sky Mix Documentaries
OnePlay | Sky Mix Series
OnePlay | Sky Store Premiere
PPV Events | 1
PPV Events | 2
Radio | Sirius XM
Sports | AstroSports
Sports | BIG Ten+ (2)
Sports | BIG Ten+
Sports | BundesLiga Replays
Sports | CHL
Sports | Champions League
Sports | Coupang Play
Sports | DAZN CA
Sports | DAZN UK (2)
Sports | DAZN UK
Sports | DAZN US
Sports | Dirtvision
Sports | EFL Matches
Sports | EFL Teams
Sports | EPL
Sports | EPL Replays
Sports | EPL Teams (2)
Sports | EPL Teams
Sports | ESPN Unlimited
Sports | ESPN+
Sports | F1 (Apple)
Sports | F1 TV (2)
Sports | F1 TV
Sports | FIFA+
Sports | FOX One
Sports | Fanatiz
Sports | Flow Rush
Sports | HBO Max UK
Sports | HBO Max US
Sports | Hub Sports
Sports | Kayo (2)
Sports | Kayo
Sports | Kayo Events
Sports | La Liga
Sports | La Liga Replays
Sports | Ligue 1
Sports | MLB (2)
Sports | MLB
Sports | MLB Teams
Sports | MLS (2)
Sports | MLS
Sports | MLS Teams
Sports | Matchroom
Sports | MiLB
Sports | MonoMAX
Sports | NBA (2)
Sports | NBA
Sports | NBA League Pass
Sports | NBA Replays
Sports | NBA Teams
Sports | NCAA Baseball
Sports | NCAA Basketball (2)
Sports | NCAA Basketball (W)
Sports | NCAA Basketball
Sports | NCAA Football (2)
Sports | NCAA Football
Sports | NFL (Low BW)
Sports | NFL
Sports | NFL Game Pass
Sports | NFL Multi-Screen
Sports | NFL Replays
Sports | NFL Teams
Sports | NHL (2)
Sports | NHL
Sports | NHL Replays
Sports | NHL Teams
Sports | National League
Sports | NowHK
Sports | PDC Darts
Sports | Paramount+ (2)
Sports | Paramount+
Sports | Peacock (2)
Sports | Peacock
Sports | Replays
Sports | Rogers Super Sports
Sports | SEC+ / ACC Extra (2)
Sports | SEC+ / ACC Extra
Sports | SPFL Teams
Sports | Serie A
Sports | Setanta
Sports | Sportsnet+
Sports | Stan Sport (2)
Sports | Stan Sport
Sports | StarHub
Sports | SuperLeague+
Sports | TSN+ (2)
Sports | TSN+
Sports | TV2 Play
Sports | Tennis Channel+
Sports | Triller
Sports | UEFA
Sports | UFC Fight Pass
Sports | USA Soccer
Sports | ViaPlay
Sports | WNBA (2)
Sports | WNBA
UK | Asian
UK | Entertainment (HEVC)
UK | Entertainment
UK | Factual
UK | Kids
UK | Movies (HEVC)
UK | Movies
UK | Music
UK | News
UK | Regional
UK | Sky / TNT Sports (HEVC)
UK | Sky
UK | Sky Sports
UK | Sky Sports+
UK | Sports
UK | TNT Sports
US | Entertainment
US | Kids
US | Local ABC
US | Local CBS
US | Local CW & MY
US | Local FOX
US | Local NBC
US | Local PBS
US | Low BW
US | Movies
US | Music
US | News
US | Peacock TV
US | Religion
US | Sports
""".trim().lines()

    private fun category(name: String, of: Int = 2) = Xtream.Category().also {
        it.id = name
        it.name = name
        for (i in 0 until of) it.channels.add(Xtream.Channel().also { ch -> ch.name = "$name $i" })
    }

    private val all = names.map { category(it) }
    private val joined = LiveJoin.join(all, emptySet(), { true }, LiveJoin.ids(all))

    private fun joined(name: String) = joined.first { it.name == name } as LiveJoin.Joined

    private fun tree(of: List<Xtream.Category>, pins: List<String> = emptyList(), fold: Boolean = true): LiveFold.Group {
        val items = ArrayList(listOf(LiveFold.Item(0, "fav", null, "Favorites"), LiveFold.Item(1, "all", null, "All channels")))
        for (cg in of) items.add(LiveFold.Item(items.size, cg.id!!, LiveCountry.categoryCode(cg.name), cg.name!!))
        return LiveFold.build(items, pins, "US", fold, true)
    }

    private fun LiveFold.Group.open(key: String): LiveFold.Group = rows.first { it.group?.key == key }.group!!
    private fun LiveFold.Group.labels(of: List<Xtream.Category>): List<String> = rows.map { if (it.group != null) it.group.key else LiveFold.label(of[it.cat - 2].name!!, key) }

    @Test fun `a league's lists are one, the numbered copy with the first, its teams a part`() {
        val mlb = joined("Sports | MLB")
        assertEquals(listOf("Sports | MLB (2)", "Sports | MLB", "Sports | MLB Teams"), mlb.members.map { it.name })
        assertEquals(listOf("", "Teams"), mlb.parts.map { it.name })
        assertEquals(listOf(4, 2), mlb.parts.map { it.channels.size })
        assertEquals(6, mlb.channels.size)
        assertEquals("Sports | MLB (2)", mlb.id)
    }

    @Test fun `copies in another quality are one, with a part each`() {
        assertEquals(listOf("", "HEVC"), joined("UK | Movies").parts.map { it.name })
        assertEquals(listOf("Matches", "Teams"), joined("Sports | EFL").parts.map { it.name })
        assertEquals(emptyList<LiveJoin.Part>(), joined("Sports | DAZN UK").parts)
        assertEquals(4, joined("PPV Events").channels.size)
    }

    @Test fun `names that only look alike stay apart`() {
        for (n in listOf("UK | Sky", "UK | Sky Sports", "UK | Sky Sports+", "UK | Sports", "US | Sports", "Sports | Replays", "Sports | SPFL Teams", "US | Low BW",
            "4K / UHD", "24/7 Movies", "Sports | NCAA Basketball (W)", "Sports | UEFA"))
            assertTrue(n, joined.any { it.name == n && it !is LiveJoin.Joined })
    }

    @Test fun `no channel is lost or doubled by joining`() {
        assertEquals(all.flatMap { it.channels }.toSet(), joined.flatMap { it.channels }.toSet())
        assertEquals(all.sumOf { it.channels.size }, joined.sumOf { it.channels.size })
        assertEquals(joined.size, joined.map { it.id }.distinct().size)
    }

    @Test fun `one split by hand stays split, and one hidden doesn't change the id`() {
        val key = joined("Sports | MLB").key
        val apart = LiveJoin.join(all, setOf(key), { true }, LiveJoin.ids(all))
        assertEquals(3, apart.count { it.name!!.startsWith("Sports | MLB") })
        assertTrue(LiveJoin.keysOf("Sports | MLB Teams").contains(key))
        val less = LiveJoin.join(all.filter { it.name != "Sports | MLB (2)" }, emptySet(), { true }, LiveJoin.ids(all))
        assertEquals("Sports | MLB (2)", less.first { it.name == "Sports | MLB" }.id)
    }

    @Test fun `a real list comes down to a screenful`() {
        val root = tree(joined)
        assertEquals(listOf("c:CA", "c:UK", "c:US", "countries", "24/7", "leagues", "sports", "streaming", "events", "rest"), root.rows.mapNotNull { it.group?.key }.sortedBy { if (it.startsWith("c:")) 0 else 1 }.let { l -> l.take(3).sorted() + l.drop(3) })
        assertTrue(root.rows.size <= 14)
        assertEquals(1, root.rows.last().cat)       // All channels
        for (i in joined.indices) assertNotNull(joined[i].name, LiveFold.find(root, i + 2))
    }

    @Test fun `the stations and the colleges are a line of their own, without the word`() {
        val us = tree(joined).open("c:US")
        assertEquals(listOf("ABC", "CBS", "CW & MY", "FOX", "NBC", "PBS"), us.open("w:Local").labels(joined))
        for (n in listOf("Entertainment", "Sports", "DAZN", "HBO Max")) assertTrue(n + " in " + us.labels(joined), us.labels(joined).contains(n))
        assertEquals(listOf("Baseball", "Basketball", "Basketball (W)", "Football"), tree(joined).open("leagues").open("w:NCAA").labels(joined))
    }

    @Test fun `countries in words are countries, the small ones together`() {
        assertEquals("IN", LiveCountry.categoryCode("India | TV"))
        assertEquals("NZ", LiveCountry.categoryCode("New Zealand | TV"))
        assertEquals("", LiveCountry.categoryCode("India"))
        val others = tree(joined).open("countries")
        assertEquals(listOf("c:ES"), others.rows.mapNotNull { it.group?.key }.filter { it == "c:ES" })
        assertTrue(others.rows.any { it.heading == "IN" })
    }

    @Test fun `each kind has its own`() {
        val root = tree(joined)
        assertTrue(root.open("streaming").labels(joined).contains("Netflix Movies"))
        assertTrue(root.open("streaming").labels(joined).contains("Reality Shows"))
        assertTrue(root.open("24/7").labels(joined).contains("Movies"))
        assertTrue(root.open("sports").labels(joined).contains("ESPN+"))
        assertTrue(root.open("rest").labels(joined).contains("4K / UHD"))
    }

    @Test fun `what's pinned is at the top, in its order, and still in its group`() {
        val root = tree(joined, listOf(joined("UK | Movies").id!!, "gone", "US | Sports"))
        val pinned = root.rows.filter { it.pinned }
        assertEquals(listOf("UK | Movies", "US | Sports"), pinned.map { joined[it.cat - 2].name })
        assertEquals(LiveFold.PINNED, pinned[0].heading)
        assertNull(pinned[1].heading)
        assertTrue(root.open("c:US").labels(joined).contains("Sports"))
    }

    private fun sorted(sort: Int, order: List<String> = emptyList(), pins: List<String> = emptyList()): LiveFold.Group {
        val items = ArrayList(listOf(LiveFold.Item(0, "fav", null, "Favorites"), LiveFold.Item(1, "all", null, "All channels")))
        for (cg in joined) items.add(LiveFold.Item(items.size, cg.id!!, LiveCountry.categoryCode(cg.name), cg.name!!))
        return LiveFold.build(items, pins, "US", true, false, sort, order) { it.substringAfter(':') }
    }

    private fun LiveFold.Group.browse(): List<String> = rows.filter { !it.pinned && it.id.isNotEmpty() }.map { it.id }

    @Test fun `a group pinned is at the top and not under Browse, one inside another in both`() {
        val local = LiveFold.pinOf(tree(joined).open("c:US").open("w:Local"))
        val root = tree(joined, listOf("fold:leagues", "US | Sports", local, "fold:gone"))
        val pinned = root.rows.filter { it.pinned }
        assertEquals(listOf("fold:leagues", "US | Sports", local), pinned.map { it.id })
        assertEquals(LiveFold.PINNED, pinned[0].heading)
        assertEquals(1, root.rows.count { it.group?.key == "leagues" })
        assertNotNull(root.open("c:US").rows.firstOrNull { it.group?.key == "w:Local" })
        assertEquals(1, root.rows.count { it.heading == LiveFold.BROWSE })
        for (i in joined.indices) assertNotNull(joined[i].name, LiveFold.find(root, i + 2))
    }

    @Test fun `every group pinned, nothing is lost`() {
        val order = tree(joined).order
        val root = tree(joined, order.map { "fold:$it" })
        assertEquals(order.size, root.rows.count { it.pinned })
        assertEquals(LiveFold.BROWSE, root.rows.last().heading)
        assertEquals(1, root.rows.last().cat)
    }

    @Test fun `the groups by name, by size, in your order`() {
        val smart = sorted(LiveFold.SMART).browse()
        assertEquals(smart, sorted(LiveFold.SMART).order)
        val names = sorted(LiveFold.BY_NAME).browse()
        assertEquals(listOf("countries", "rest"), names.takeLast(2))
        assertEquals(names.dropLast(2), names.dropLast(2).sortedBy { it.substringAfter(':').lowercase() })
        assertEquals(smart.toSet(), names.toSet())
        assertEquals("leagues", sorted(LiveFold.BY_SIZE).browse().first())
        // One new since the order was made comes after it, as Smart has them.
        val yours = sorted(LiveFold.YOURS, listOf("rest", "24/7", "elsewhere"))
        assertEquals(listOf("rest", "24/7") + smart.filter { it != "rest" && it != "24/7" }, yours.browse())
        assertEquals(1, yours.rows.last().cat)
        // Yours keeps the place of one that's pinned.
        assertEquals(yours.order, sorted(LiveFold.YOURS, listOf("rest", "24/7", "elsewhere"), listOf("fold:24/7")).order)
    }

    @Test fun `off, or with few, they're all in one list`() {
        val flat = tree(all, fold = false)
        assertEquals(all.size + 3, flat.rows.size)
        assertEquals(LiveFold.SEARCH, flat.rows[0].cat)
        assertTrue(tree(all.take(10)).rows.none { it.group != null })
        assertTrue(tree(emptyList()).rows.size == 3)
    }

    @Test fun `all of one kind isn't folded into a single line`() {
        assertTrue(tree(all.filter { it.name!!.startsWith("24/7") }).rows.none { it.group != null })
    }
}
