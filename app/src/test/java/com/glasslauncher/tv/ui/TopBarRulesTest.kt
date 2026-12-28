package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The top bar as on Apple TV: out of the way in the page, down when you go up to it; Back from a page goes up to it first. */
class TopBarRulesTest {
    private val all = listOf("fold", "hide", "stay")

    @Test fun `all of it when you go up to it`() = all.forEach {
        assertTrue(TopBarRules.shown(it, true)); assertTrue(TopBarRules.tabs(it, true)); assertFalse(TopBarRules.folded(it, true))
    }
    @Test fun `fold leaves the page's name`() {
        assertFalse(TopBarRules.shown("fold", false)); assertTrue(TopBarRules.tabs("fold", false)); assertTrue(TopBarRules.folded("fold", false))
    }
    @Test fun `hide leaves nothing`() { assertFalse(TopBarRules.shown("hide", false)); assertFalse(TopBarRules.tabs("hide", false)) }
    @Test fun `stay leaves all of it`() { assertTrue(TopBarRules.shown("stay", false)); assertFalse(TopBarRules.folded("stay", false)) }

    @Test fun `Back from a page's content goes up to the bar, unless it stays`() {
        assertTrue(TopBarRules.backToBar("fold", false)); assertTrue(TopBarRules.backToBar("hide", false)); assertFalse(TopBarRules.backToBar("stay", false))
    }
    @Test fun `Back from the bar leaves the page`() = all.forEach { assertFalse(TopBarRules.backToBar(it, true)) }
    @Test fun `what was set before`() { assertEquals("fold", TopBarRules.from(true)); assertEquals("stay", TopBarRules.from(false)) }
}
