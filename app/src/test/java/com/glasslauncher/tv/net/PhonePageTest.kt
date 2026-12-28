package com.glasslauncher.tv.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone page's script: one broken string and the browser drops all of it (an apostrophe in "TV's" did, and the
 * remote, typing and search did nothing from 2.2.0 to 2.5.0).
 */
class PhonePageTest {
    private fun part(name: String) = java.io.File("src/main/assets/phone/$name").readText()
    private val js = part("page.js")
    private val html = part("page.html")

    /** Lines of [js] with a quoted string still open at their end: "line: text". */
    private fun unclosed(js: String): List<String> = js.lines().mapIndexedNotNull { n, line ->
        var quote: Char? = null
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quote != null && c == '\\' -> i++
                quote != null && c == quote -> quote = null
                quote == null && (c == '\'' || c == '"') -> quote = c
                // A comment to the end of the line, outside strings (not "//" inside a regex like /^(https?:\/\/...)/).
                quote == null && c == '/' && line.getOrNull(i + 1) == '/' && line.getOrNull(i - 1) != '\\' && line.getOrNull(i - 1) != ':' -> break
            }
            i++
        }
        if (quote != null) "${n + 1}: ${line.take(120)}" else null
    }

    @Test fun `every string in the page's script is closed`() {
        assertTrue("the page has its script", js.contains("function k(key)"))
        // Put in whole by the server: neither may close its own tag.
        assertTrue(html.contains("/*script*/") && html.contains("/*look*/"))
        assertTrue(!js.contains("</script") && !part("page.css").contains("</style"))
        assertEquals(emptyList<String>(), unclosed(js))
    }

    @Test fun `the check finds an apostrophe that ends a string`() {
        assertEquals(1, unclosed("say('Saved in the TV's Downloads',true)").size)
        assertEquals(0, unclosed("say('Saved in the TV’s Downloads',true);var u=x.replace(/^(https?:\\/\\/[^\\/]+).*$/,'$1')").size)
    }

    @Test fun `the page asks only for what the server answers`() {
        val server = java.io.File("src/main/java/com/glasslauncher/tv/net/PhoneServer.kt").readText()
        val asked = Regex("/api/[a-z/]+(?:\\.ics)?").findAll(js + html).map { it.value }.toSet() - setOf("/api/ha/", "/api/webhook/your")   // Home Assistant’s, in what to paste there
        assertTrue(asked.size > 30)
        assertEquals(emptyList<String>(), asked.filterNot { server.contains("\"$it\"") })
    }

    @Test fun `every button of the page is one of the remote's`() {
        val server = java.io.File("src/main/java/com/glasslauncher/tv/net/PhoneServer.kt").readText()
        val keys = (Regex("\\bk\\('([a-z]+)'\\)").findAll(js + html) + Regex("data-k=\"([a-z]+)\"").findAll(html)).map { it.groupValues[1] }.toSet()
        assertTrue(keys.containsAll(listOf("back", "home", "power", "ok", "up")))
        assertEquals(emptyList<String>(), keys.filterNot { server.contains("\"$it\" to ") || server.contains("\"$it\" ->") })
    }

    @Test fun `what the page looks for by its id is there`() {
        val ids = Regex("id=\"([^\"]+)\"").findAll(html).map { it.groupValues[1] }.toSet() + Regex("id:'([a-z0-9]+)'").findAll(js).map { it.groupValues[1] }
        val wanted = Regex("\\$\\('([^']+)'\\)").findAll(js + html).map { it.groupValues[1] }.filterNot { it.startsWith("v-set-") }.toSet()
        assertEquals(emptyList<String>(), wanted.filterNot { it in ids })
    }
}
