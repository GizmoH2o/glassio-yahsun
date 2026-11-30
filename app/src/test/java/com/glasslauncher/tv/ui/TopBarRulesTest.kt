package com.glasslauncher.tv.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The top bar as on Apple TV: out of the way in the page, down when you go up to it; Back from a page goes up to it first. */
class TopBarRulesTest {
    @Test fun `hidden while in the page`() = assertFalse(TopBarRules.shown(hide = true, barFocused = false))
    @Test fun `shown when focus is up in it`() = assertTrue(TopBarRules.shown(hide = true, barFocused = true))
    @Test fun `always shown with the setting off`() = assertTrue(TopBarRules.shown(hide = false, barFocused = false))

    @Test fun `Back from a page's content goes up to the bar`() = assertTrue(TopBarRules.backToBar(hide = true, barFocused = false))
    @Test fun `Back from the bar leaves the page`() = assertFalse(TopBarRules.backToBar(hide = true, barFocused = true))
    @Test fun `with the setting off Back leaves the page as before`() = assertFalse(TopBarRules.backToBar(hide = false, barFocused = false))
}
