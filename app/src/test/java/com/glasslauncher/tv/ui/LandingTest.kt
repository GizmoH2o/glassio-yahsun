package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.Changelog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LandingTest {
    private val fine = Check.entries.associateWith { Stand.FINE }
    private val all = Check.entries.map { it.name }.toSet()

    @Test fun `only what worked before and doesn't now needs you`() {
        val over = fine + (Check.LIVE to Stand.MISSING)
        assertEquals(listOf(Check.LIVE), LandingRules.needs(over, all))
        assertEquals(emptyList<Check>(), LandingRules.needs(over, all - "LIVE"))                 // never set up: a choice
        assertEquals(emptyList<Check>(), LandingRules.needs(fine + (Check.LIVE to Stand.WAITING), all))
        assertEquals(emptyList<Check>(), LandingRules.needs(fine + (Check.ACCESS to Stand.LOOKING), all))   // no answer: Home isn't held up
    }

    @Test fun `what the page says`() {
        assertEquals(LandingMode.LOOKING, LandingRules.mode(false, true, false, emptyList()))
        assertEquals(LandingMode.FINE, LandingRules.mode(false, true, true, emptyList()))
        assertEquals(LandingMode.NEEDS, LandingRules.mode(false, true, true, listOf(Check.LIVE)))
        assertEquals(LandingMode.OFFLINE, LandingRules.mode(false, false, true, listOf(Check.LIVE)))
        assertEquals(LandingMode.FIRST, LandingRules.mode(true, false, false, emptyList()))
    }

    @Test fun `told once, and again only after it has worked`() {
        val over = fine + (Check.LIVE to Stand.MISSING)
        val told = LandingRules.remember(all, over, listOf(Check.LIVE))
        assertFalse("LIVE" in told)
        assertEquals(emptyList<Check>(), LandingRules.needs(over, told))
        assertTrue("LIVE" in LandingRules.remember(told, fine, emptyList()))
    }

    @Test fun `started again at once goes straight to Home, but not after the TV was off`() {
        val now = 10_000_000_000L
        assertTrue(LandingRules.soonAgain(now, now - 60_000, now - 3_600_000))
        assertFalse(LandingRules.soonAgain(now, now - 60_000, now - 30_000))
        assertFalse(LandingRules.soonAgain(now, now - LandingRules.AGAIN_MS, now - 86_400_000))
        assertFalse(LandingRules.soonAgain(now, 0, now - 86_400_000))
        assertFalse(LandingRules.soonAgain(now, now + 5_000, now - 86_400_000))       // the clock was put back
    }

    @Test fun `the steps left, in order`() {
        assertEquals(5, LandingRules.left(emptyMap()).size)
        assertEquals(listOf(Check.HOME, Check.LIVE), LandingRules.left(fine + (Check.LIVE to Stand.MISSING) + (Check.HOME to Stand.WAITING)))
    }

    private val log = "# Changelog\n\nAbout.\n\n## 6.10.0 — 2027-01-02\n- Later\n\n## 6.5.0 — 2026-12-28\n\nA word first.\n\n**Tabs**\n- One bar, see [the guide](docs/x.md)\n- `Two`\n\n**Fixed**\n- A\n- B\n\n## 6.4.2 — 2026-12-28\n- Old\n\n## 6.4.0-beta\n- Tried\n"

    @Test fun `versions up to this one, with their days and groups`() {
        val v = Changelog.versions(log, "6.5.0")
        assertEquals(listOf("6.5.0", "6.4.2", "6.4.0-beta"), v.map { it.name })
        assertEquals("2026-12-28", v[0].day); assertEquals("", v[2].day)
        assertEquals(listOf("", "Tabs", "Fixed"), v[0].groups.map { it.title })
        assertEquals(listOf("One bar, see the guide", "Two"), v[0].groups[1].points)
        assertEquals("6.10.0", Changelog.versions(log, "6.10.0").first().name)
    }

    @Test fun `a version with no pages of its own is told from its headings, without the fixes`() {
        val v = Changelog.versions(log, "6.5.0")
        assertEquals(listOf("Tabs"), WhatsNew.pages(v[0].copy(name = "6.5.9")).map { it.title })
        assertEquals(emptyList<News>(), WhatsNew.pages(v[1]))                                    // straight to its list
        assertEquals("6.5", WhatsNew.said("6.5.0")); assertEquals("6.5.1", WhatsNew.said("6.5.1")); assertEquals("6.10", WhatsNew.said("6.10.0"))
    }

    @Test fun `two columns keep the order and share the length`() {
        val g = listOf(10, 2, 2, 6).mapIndexed { i, n -> Changelog.Group("g$i", List(n) { "x" }) }
        val (a, b) = WhatsNew.columns(g)
        assertEquals(g, a + b); assertEquals(2, a.size)
        assertEquals(0, WhatsNew.columns(g.take(1)).second.size)
    }

    @Test fun `every feature told is in every language, and the changelog's own versions are read`() {
        val said = WhatsNew.TOLD.values.flatten().flatMap { listOf(it.title, it.short, it.text, it.button) } +
            Check.entries.flatMap { listOf(it.title, it.todo, it.needs, it.fix) }
        for (lang in listOf("pt", "es", "de", "ru", "fr", "it")) {
            val keys = File("src/main/assets/i18n/$lang.txt").readLines().map { it.substringBefore('\t') }.toSet()
            assertEquals(lang, emptyList<String>(), said.filter { it.isNotEmpty() && it != "Glassio" && it !in keys })
        }
        val real = Changelog.versions(File("../CHANGELOG.md").readText(), "6.5.0")
        assertEquals("6.5.0", real.first().name)
        assertTrue(real.size > 30)
    }

    @Test fun `every button of What's new has its place in Settings`() {
        for (p in listOf(SettingsPages.PHONE, "Alerts and scores", "Connection", "Posters and cards", "More look settings", "Rows on Home", "On demand", "Live TV look", "Player")) assertTrue(p, SettingsPages.at(p) > 0)
    }
}
