package com.glasslauncher.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Any app can start the home screen: only pages are asked for that way, settings only from the TV's own command line. */
class LaunchGuardTest {
    @Test fun pagesOpenFromAnywhere() {
        for (k in listOf("open_live", "open_settings", "open_library", "open_search", "open_search_filter", "open_tmdb", "mini_live", AskFor.EXTRA_PHONE))
            assertTrue(k, LaunchGuard.allowed(k, dev = false))
    }

    @Test fun settingsNeedTheCommandLine() {
        for (k in listOf("theme", "ha_webhook", "sync_pair", "sync_on", "dump_prefs", "reset_icon", "focus_plate", "set_pref", "widgets_reset"))
            assertFalse(k, LaunchGuard.allowed(k, dev = false))
    }

    /** Everything Live TV's own code puts in a launch of the home screen counts on every TV, not only with the flag on. */
    @Test fun whatLiveTvAsksOfHomeCounts() {
        val said = java.io.File("src/main/java/com/glasslauncher/tv/live").walk().filter { it.extension == "kt" }
            .flatMap { Regex("putExtra\\(\"(open_[a-z_]+)\"").findAll(it.readText()).map { m -> m.groupValues[1] } }.toSet()
        assertTrue(said.toString(), "open_tmdb_back" in said && "open_search_back" in said && "open_settings_back" in said)
        assertEquals(said, LaunchGuard.kept(said, dev = false))
    }

    @Test fun withTheFlagEverythingWorks() = assertTrue(LaunchGuard.allowed("ha_webhook", dev = true))

    @Test fun whatIsLeftOfALaunch() =
        assertEquals(setOf("open_live"), LaunchGuard.kept(setOf("open_live", "theme", "ha_webhook"), dev = false))
}
