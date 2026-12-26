package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** The hold-OK menu's icons, its groups, and its ticks. */
class MenuIconsTest {
    private val lines = mapOf(
        "Resume" to "play", "Play" to "play", "Watch the replay" to "play", "Watch on demand" to "demand", "Start over" to "again",
        "Open" to "page", "Open in Stremio" to "out", "Mark S1 · E3 as watched" to "check", "Add to My List" to "plus", "Add to a collection" to "stack",
        "Add to favorites" to "heart", "Remind me" to "bell", "Cancel the reminder" to "bell", "Record this show" to "record", "Stop recording" to "stop",
        "Cancel the recording" to "stop", "Move" to "move", "Move this row up" to "up", "Hide this row" to "hide", "Lock" to "lock", "App info" to "info",
        "Not interested" to "no", "Another picture" to "picture", "Remove from Continue Watching" to "bin", "Stop following" to "bin", "Something new" to "",
    )

    @Test fun `each line has the icon for what it does`() = lines.forEach { (l, icon) -> assertEquals(l, icon, MenuIcons.of(l)) }

    @Test fun `every icon is drawn`() = lines.values.filter { it.isNotEmpty() }.forEach { assertNotNull(it, MenuIcons.path(it)) }

    @Test fun `rules part what opens, what else it does and what removes`() =
        assertEquals(setOf(3, 5), CardMenu.rules(listOf("Resume", "Open", "Open in Stremio", "Mark as watched", "Add to My List", "Remove from Continue Watching")))

    @Test fun `no rule at the edges, nor twice in one place`() {
        assertEquals(emptySet<Int>(), CardMenu.rules(listOf("Open")))
        assertEquals(emptySet<Int>(), CardMenu.rules(listOf("Remove from Home")))
        assertEquals(setOf(1), CardMenu.rules(listOf("Open", "Stop following")))
        assertEquals(emptySet<Int>(), CardMenu.rules(listOf("Remind me", "Watch the channel", "Record", "Add to favorites")))
    }

    @Test fun `a tick goes to the line's end`() {
        assertEquals("Friday films" to true, menuWords("✓  Friday films"))
        assertEquals("Sam" to false, menuWords("     Sam"))
    }
}
