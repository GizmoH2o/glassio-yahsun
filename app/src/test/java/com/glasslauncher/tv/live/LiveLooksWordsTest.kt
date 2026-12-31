package com.glasslauncher.tv.live

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The looks' pages say everything in every language. */
class LiveLooksWordsTest {
    @Test fun `each text of the looks and setups is translated`() {
        val at = listOf(File("src/main/java/com/glasslauncher/tv/live"), File("app/src/main/java/com/glasslauncher/tv/live")).first { it.isDirectory }
        val call = Regex("""Ui\.tr\(\s*"(?:[^"\\]|\\.)*"\s*,\s*"((?:[^"\\]|\\.)*)"\s*\)""")
        val words = listOf("LiveLooks.kt", "LiveSetup.kt", "LiveTheme.kt").flatMap { f -> call.findAll(File(at, f).readText()).map { it.groupValues[1] } }.toSet()
        assertTrue(words.size > 100)
        for (l in listOf("French", "German", "Italian", "Spanish", "Russian")) {
            val t = File(at, "$l.kt").readText()
            val missing = words.filter { "\"$it\" ->" !in t && "\"$it\", \"" !in t }
            assertTrue("$l: $missing", missing.isEmpty())
        }
    }
}
