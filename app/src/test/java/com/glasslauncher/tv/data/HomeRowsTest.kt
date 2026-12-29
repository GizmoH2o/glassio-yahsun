package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRowsTest {
    @Test fun `the usual order with nothing saved`() {
        assertEquals(listOf("Watch", "Airing"), HomeRows.order("").take(2))
        assertEquals("Widgets", HomeRows.order("").last())
    }

    @Test fun `your apps come first, or Continue watching, whatever the order`() {
        assertEquals(listOf("Apps", "Watch", "Airing"), HomeRows.order("", "apps").take(3))
        assertEquals(listOf("Watch", "Airing"), HomeRows.order("", "watch").take(2))
        assertEquals("Apps", HomeRows.order("Airing,Watch,Apps", "apps").first())
        assertEquals(HomeRows.order("").size, HomeRows.order("", "apps").distinct().size)
    }

    @Test fun `a row moves one place and stays at the ends, under the first`() {
        val moved = HomeRows.move("", "Airing", -1, "apps")
        assertEquals(listOf("Apps", "Airing", "Watch"), HomeRows.order(moved, "apps").take(3))
        assertEquals(listOf("Apps", "Airing", "Watch"), HomeRows.order(HomeRows.move(moved, "Airing", -1, "apps"), "apps").take(3))
    }

    @Test fun `the first row doesn't move`() {
        assertEquals("Apps", HomeRows.order(HomeRows.move("", "Apps", 1, "apps"), "apps").first())
        assertEquals("Watch", HomeRows.order(HomeRows.move("", "Watch", 1, "watch"), "watch").first())
    }

    @Test fun `new rows join and unknown ones go`() {
        val o = HomeRows.order("Apps,Gone")
        assertEquals("Apps", o.first())
        assertEquals(false, "Gone" in o)
        assertEquals(true, "Watch" in o)
    }

    @Test fun `a new row comes after the one it usually follows, not after your apps`() {
        val o = HomeRows.order("Airing,Watch,Col3,Apps,Widgets")
        assertEquals(true, o.indexOf("Mine1") in (o.indexOf("Col3") + 1) until o.indexOf("Apps"))
        assertEquals(o.size, o.distinct().size)
    }

    @Test fun `a row's own name, and back to the usual`() {
        val n = HomeRows.rename("{}", "Movies", " Films ")
        assertEquals("Films", HomeRows.name(n, "Movies"))
        assertEquals("", HomeRows.name(HomeRows.rename(n, "Movies", " "), "Movies"))
    }

    @Test fun inputsComeRightAfterAppsInAnOrderSavedBeforeThem() {
        val order = HomeRows.order("Apps,Watch,Airing")
        assertEquals(order.indexOf("Apps") + 1, order.indexOf("Inputs"))
        assertEquals("Inputs", HomeRows.title("Inputs"))
    }

    @Test fun `an order that starts the old way starts the new way, any other stays`() {
        assertEquals("Watch,Airing,Movies,Apps", HomeRows.watchFirst("Airing,Watch,Movies,Apps"))
        assertEquals("Movies,Airing,Watch", HomeRows.watchFirst("Movies,Airing,Watch"))
        assertEquals("", HomeRows.watchFirst(""))
    }
}
