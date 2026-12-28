package com.glasslauncher.tv.net

import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.PhonePad
import com.glasslauncher.tv.live.PhoneLink
import com.glasslauncher.tv.ui.OnTv
import com.glasslauncher.tv.ui.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone remote as the TV's second screen: what's said of a title, and words typed into another app. */
class PhoneNowTest {
    private fun h(sub: String = "", progress: Float = -1f, upNext: Boolean = false) =
        HeroItem(key = "k", id = "tt1", type = "series", name = "A Show", poster = "", background = "", logo = "", overview = "", rating = "",
            year = "2024-2025", genres = listOf("Drama"), platform = "", sub = sub, progress = progress, upNext = upNext, runtime = "50 min")

    @Test fun `the app in front and its keyboard`() {
        val said = "mInputShown=true\ntopResumedActivity=ActivityRecord{3f1c u0 com.google.android.youtube.tv/.MainActivity t12}"
        assertEquals("com.google.android.youtube.tv", PhoneNow.frontOf(said))
        assertTrue(PhoneNow.keyboardOf(said))
        assertFalse(PhoneNow.keyboardOf("mInputShown=false"))
        assertEquals("", PhoneNow.frontOf(""))
    }

    @Test fun `the button says what it does`() {
        assertEquals("Play", PhoneNow.act(null, false))
        assertEquals("Resume", PhoneNow.act(h(progress = 0.4f), false))
        assertEquals("Play", PhoneNow.act(h(progress = 0f, upNext = true), false))
        assertEquals("Watch", PhoneNow.act(null, true))
    }

    @Test fun `where you are, else what it is`() {
        assertEquals("S1 E4", PhoneNow.facts(h(), h(sub = "S1 · E4"), false))
        assertEquals("2024 · Drama · 50 min", PhoneNow.facts(h(), null, false))
    }

    @Test fun `what's selected on the TV`() {
        val card = h("card"); val page = h("page"); val hero = h("hero")
        assertEquals(page, OnTv.pick(Screen.Title, page, card, hero))
        assertEquals(card, OnTv.pick(Screen.Home, null, card, hero))
        assertEquals(hero, OnTv.pick(Screen.Home, null, null, hero))
        // On another page Home's picture isn't on screen.
        assertEquals(null, OnTv.pick(Screen.Settings, null, null, hero))
    }

    @Test fun `only what changed is typed`() {
        assertEquals(0 to "th", PhonePad.change("nor", "north"))
        assertEquals(2 to "", PhonePad.change("north", "nor"))
        assertEquals(3 to "ght", PhonePad.change("nirth", "night"))
        assertEquals(0 to "", PhonePad.change("same", "same"))
        // One emoji for another of the same half: rubbed out whole.
        assertEquals(1 to "\uD83D\uDE01", PhonePad.change("\uD83D\uDE00", "\uD83D\uDE01"))
    }

    @Test fun `words for the TV's shell stay words`() {
        assertEquals(emptyList<String>(), PhoneNow.typeCommands(""))
        assertEquals(listOf("input text 'a%sb'"), PhoneNow.typeCommands("a b"))
        assertEquals(listOf("input text 'it'\\''s'"), PhoneNow.typeCommands("it's"))
        assertEquals(listOf("input text '\$(reboot);`x`'"), PhoneNow.typeCommands("\$(reboot);`x`"))
        assertEquals(listOf("input text '100%'", "input text 's'"), PhoneNow.typeCommands("100%s"))
    }

    @Test fun `tracks in two lines, the one on marked`() {
        val a = PhoneLink.tracks(listOf("English · 5.1", "French"), 1)
        assertEquals("English", a.getJSONObject(0).getString("name"))
        assertEquals("5.1", a.getJSONObject(0).getString("sub"))
        assertFalse(a.getJSONObject(0).getBoolean("on"))
        assertTrue(a.getJSONObject(1).getBoolean("on"))
    }
}
