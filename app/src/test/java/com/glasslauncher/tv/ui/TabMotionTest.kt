package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tab bar's selection, and how one tab's page gives way to another's. */
class TabMotionTest {
    private val ways = listOf(TabMotion.CARRY, TabMotion.DISSOLVE, TabMotion.OPEN, TabMotion.STILL)

    @Test fun `a page comes from its tab's side`() {
        assertEquals(1, TabMotion.side(Screen.Home, Screen.LiveTv)); assertEquals(-1, TabMotion.side(Screen.LiveTv, Screen.Home))
        assertEquals(1, TabMotion.side(Screen.Library, Screen.Search)); assertEquals(-1, TabMotion.side(Screen.Following, Screen.Library))
    }

    @Test fun `every way ends with all of the page, in its place`() = ways.forEach {
        val end = TabMotion.inMs(it).toFloat()
        assertEquals(it, 1f, TabMotion.alphaIn(it, end), 0.001f); assertEquals(it, 0f, TabMotion.awayIn(it, end), 0.001f)
        assertEquals(it, 1f, TabMotion.alphaIn(it, end * 3), 0.001f)
    }

    @Test fun `it only ever comes closer`() = ways.forEach { way ->
        val ms = (0..600 step 20).map { it.toFloat() }
        ms.zipWithNext { a, b -> assertTrue(way, TabMotion.alphaIn(way, b) >= TabMotion.alphaIn(way, a) && TabMotion.awayIn(way, b) <= TabMotion.awayIn(way, a)) }
    }

    @Test fun `the page before waits dimmed, then goes`() {
        val out = TabMotion.OUT_MS.toFloat()
        assertEquals(1f, TabMotion.alphaOut(0f), 0.001f); assertEquals(1f, TabMotion.alphaOut(-5f), 0.001f)
        assertEquals(TabMotion.WAIT, TabMotion.alphaOut(out), 0.001f)
        assertEquals(0f, TabMotion.alphaOut(out * 2), 0.001f); assertEquals(0f, TabMotion.alphaOut(out * 9), 0.001f)
    }

    @Test fun `only carry sees the page before out first`() = assertEquals(listOf(false, true, true, true), ways.map { TabMotion.over(it) })

    @Test fun `open goes from the tab to the whole screen`() { assertEquals(0f, TabMotion.openAt(0f), 0.001f); assertEquals(1f, TabMotion.openAt(520f), 0.001f) }

    @Test fun `the selection's front edge gets there first`() {
        assertEquals(TabLook.TRAIL_MS to TabLook.LEAD_MS, TabLook.edges(10f, 90f)); assertEquals(TabLook.LEAD_MS to TabLook.TRAIL_MS, TabLook.edges(90f, 10f))
    }

    @Test fun `how much of a show is over, under its tab`() {
        assertEquals(0.5f, TabRest.part(100, 200, 150), 0.001f); assertEquals(1f, TabRest.part(100, 200, 900), 0.001f); assertEquals(0f, TabRest.part(100, 200, 50), 0.001f)
        assertEquals(-1f, TabRest.part(0, 200, 50), 0f); assertEquals(-1f, TabRest.part(200, 200, 50), 0f)
        assertFalse(TabRest.part(300, 200, 250) >= 0f)
    }
}

/** A title's logo on My List's cards. */
class CardLogoTest {
    @Test fun `it always fits, whatever its shape`() = listOf(0.1f, 0.7f, 1f, 2.5f, 4f, 9f, 40f).forEach { r ->
        val (w, h) = cardLogo(r, 118f, 34f)
        assertTrue("$r", w <= 118.01f && h <= 34.01f && w > 0f && h > 0f)
    }
    @Test fun `a very wide one is lower than a square one`() { assertTrue(cardLogo(6f, 118f, 34f).second < cardLogo(1f, 118f, 34f).second) }
}
