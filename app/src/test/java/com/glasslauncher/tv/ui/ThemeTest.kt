package com.glasslauncher.tv.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

/** One theme for the whole app: its look and its colours, from the settings. */
class ThemeTest {
    @Test fun `glass themes are the glass look`() {
        assertEquals(ThemeLook.GLASS, lookOf("liquid", "bow"))
        assertEquals(ThemeLook.GLASS, lookOf("water", "x"))
    }

    @Test fun `black on white is the light look`() = assertEquals(ThemeLook.LIGHT, lookOf("bow", "liquid"))
    @Test fun `amoled is the black look`() = assertEquals(ThemeLook.BLACK, lookOf("amoled", "x"))

    @Test fun `a custom theme follows the dock`() {
        assertEquals(ThemeLook.LIGHT, lookOf("", "bow"))
        assertEquals(ThemeLook.BLACK, lookOf("", "amoled"))
        assertEquals("water", themeFor("", "water", false).style)
    }

    @Test fun `light colours`() {
        val t = themeFor("bow", "clear", false)
        assertEquals(Color(0xFFF2F2F5), t.bg)
        assertEquals(Color.White, t.selInk)
    }

    @Test fun `black ground`() = assertEquals(Color(0xFF000000), themeFor("amoled", "clear", false).bg)

    @Test fun `high contrast secondary text reads on each ground`() {
        assertEquals(Color(0xFF000000), themeFor("bow", "clear", true).text2)
        assertEquals(Color(0xFFEDEDF0), themeFor("liquid", "liquid", true).text2)
    }

    @Test fun `follow theme takes the theme's style`() {
        assertEquals("clear", resolveStyle("theme", themeFor("clear", "clear", false)))
        assertEquals("bow", resolveStyle("theme", themeFor("bow", "clear", false)))
        assertEquals("amoled", resolveStyle("theme", themeFor("", "amoled", false)))
    }

    @Test fun `a style picked by hand stays`() = assertEquals("amoled", resolveStyle("amoled", themeFor("liquid", "liquid", false)))

    @Test fun `the file Live TV reads`() {
        assertEquals("glass,liquid", themeFileText(themeFor("liquid", "liquid", false)))
        assertEquals("black,amoled", themeFileText(themeFor("", "amoled", false)))
        assertEquals("light,bow", themeFileText(themeFor("bow", "clear", false)))
    }

    @Test fun `the file carries the page look`() {
        assertEquals("glass,liquid,apple", themeFileText(themeFor("liquid", "liquid", false), "apple"))
        assertEquals("light,bow,classic", themeFileText(themeFor("bow", "clear", false), "classic"))
    }

    @Test fun `selected is near-black with white text on the light look`() =
        assertEquals(Color(0xFF111114) to Color.White, selColors(themeFor("bow", "bow", false), true))

    @Test fun `resting text is white on the black look`() =
        assertEquals(Color.White, selColors(themeFor("amoled", "amoled", false), false).second)
}
