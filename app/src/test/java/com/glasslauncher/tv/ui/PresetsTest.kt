package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.HomeRows
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PresetsTest {
    private fun typed(vararg v: Pair<String, Any>) = JSONObject().also { o -> v.forEach { (k, x) -> o.put(k, com.glasslauncher.tv.data.Settings.typed(x)) } }

    @Test fun `twelve, each with a name of its own and all four parts told`() {
        assertEquals(12, Presets.ALL.size)
        assertEquals(12, Presets.ALL.map { it.id }.toSet().size)
        for (p in Presets.ALL) for (part in PresetPart.entries) {
            assertTrue(p.name + " " + part, p.says[part].orEmpty().isNotBlank())
            assertTrue(p.name + " " + part, p.sets[part].orEmpty().isNotEmpty())
        }
    }

    @Test fun `what a preset sets is known, in its own part, and kept in the kind the setting is read as`() {
        val src = File("src/main/java/com/glasslauncher/tv/data/Settings.kt").readText()
        val kinds = mapOf("Boolean" to Boolean::class, "Int" to Int::class, "String" to String::class, "Float" to Float::class)
        for (p in Presets.ALL) for ((part, sets) in p.sets) for ((k, v) in sets) {
            assertTrue("${p.name}: $k", k in Presets.KEYS.getValue(part))
            val kind = Regex("var $k: (\\w+) ").find(src)!!.groupValues[1]
            assertEquals("${p.name}: $k", kinds[kind], v::class)
        }
        // Every key is stored under the setting's own name (snapshots and undoing go by it).
        for (k in Presets.KEYS.values.flatMap { it.keys }) assertTrue(k, Regex("var $k: \\w+ get\\(\\) = [bisf]\\(\"$k\"").containsMatchIn(src))
    }

    @Test fun `undoing leaves alone what was changed by hand since`() {
        val undo = JSONObject().put("name", "Cinematic").put("keys", JSONArray(listOf("theme", "accent", "pageScale", "dockApps")))
            .put("was", typed("theme" to "liquid")).put("set", typed("theme" to "clear", "accent" to "orange", "pageScale" to 0.667f, "dockApps" to 7))
        val now = mapOf<String, Any>("theme" to "clear", "accent" to "pink", "pageScale" to 0.667f, "dockApps" to 7)
        assertEquals(listOf("theme", "pageScale", "dockApps"), Presets.putBack(undo, now))
        // A record from before what was set was kept: all of it.
        undo.remove("set")
        assertEquals(listOf("theme", "accent", "pageScale", "dockApps"), Presets.putBack(undo, now))
    }

    /** The stored values after [step]. */
    private fun Map<String, Any>.after(step: Presets.Step): Map<String, Any> = toMutableMap().also { m ->
        for (k in step.keys) { val o = step.to.optJSONObject(k); if (o == null) m.remove(k) else m[k] = o.get(o.keys().next()).let { if (it is Double) it.toFloat() else it } } }

    /** [now]: what's stored, over a few defaults. */
    private val defaults = mapOf<String, Any>("theme" to "water_still", "accent" to "apple", "dockApps" to 6, "textSize" to "normal", "homeExpand" to false, "motion" to "smooth")
    private fun step(stored: Map<String, Any>, undo: String, id: String, values: Map<String, Any>, parts: Collection<PresetPart> = PresetPart.entries) =
        Presets.useStep(stored, undo, id, values, defaults + stored, parts.flatMap { Presets.KEYS.getValue(it).keys }.toSet())

    @Test fun `a part left out stays as it is, whoever set it, and goes with the next whole one`() {
        val mine = mapOf<String, Any>("theme" to "liquid")
        val a = step(mine, "", "A", mapOf("theme" to "bow", "accent" to "pink", "dockApps" to 5))
        val withA = mine.after(a)
        // B without its colours: A's stay; A's dock is put back.
        val b = step(withA, a.undo, "B", mapOf("textSize" to "large"), listOf(PresetPart.HOME, PresetPart.WORDS))
        val withB = withA.after(b)
        assertEquals(mapOf("theme" to "bow", "accent" to "pink", "textSize" to "large"), withB)
        assertEquals(withA, withB.after(Presets.undoStep(withB, b.undo)!!))
        // What the small Homes show with none on: yours again, defaults too.
        val plain = Presets.without(defaults + withB, withB, b.undo, Presets.KEYS.values.flatMap { it.keys }.toSet())
        assertEquals(defaults + mine, plain)
        // C whole: nothing of A or B is left.
        assertEquals(mine + ("dockApps" to 9), withB.after(step(withB, b.undo, "C", mapOf("dockApps" to 9))))
    }

    @Test fun `undo goes one step back, and nothing of one preset stays in the next`() {
        val mine = mapOf<String, Any>("theme" to "liquid", "motion" to "apple", "other" to "x")
        // One put on before the records kept what was set: its motion, over Prime's.
        val old = """{"name":"Apple TV look","was":{"motion":{"s":"prime"}},"keys":["motion","pageLook"]}"""
        val a = step(mine, old, "A", mapOf("theme" to "clear", "homeExpand" to true))
        val withA = mine.after(a)
        assertEquals(mapOf("theme" to "clear", "homeExpand" to true, "motion" to "prime", "other" to "x"), withA)
        val b = step(withA, a.undo, "B", mapOf("theme" to "bow", "dockApps" to 5))
        val withB = withA.after(b)
        assertEquals(mapOf("theme" to "bow", "dockApps" to 5, "motion" to "prime", "other" to "x"), withB)      // A's homeExpand is gone
        val one = Presets.undoStep(withB, b.undo)!!
        assertEquals(withA, withB.after(one)); assertEquals("A", JSONObject(one.undo).getString("name"))
        val two = Presets.undoStep(withA, one.undo)!!
        assertEquals(mine, withA.after(two)); assertEquals("Apple TV look", JSONObject(two.undo).getString("name"))
        // The accent changed by hand since: it stays.
        val hand = withB + ("dockApps" to 9)
        assertEquals(9, hand.after(Presets.undoStep(hand, b.undo)!!)["dockApps"])
        assertNull(Presets.undoStep(mine, ""))
    }

    @Test fun `the records don't grow without end`() {
        var m: Map<String, Any> = emptyMap(); var undo = ""
        repeat(30) { i -> val p = Presets.ALL[i % 12]; val st = step(m, undo, p.id, p.values()); m = m.after(st); undo = st.undo }
        assertTrue("" + undo.length, undo.length < 40_000)
        var n = 0
        while (undo.isNotEmpty()) { val st = Presets.undoStep(m, undo)!!; m = m.after(st); undo = st.undo; n++ }
        assertEquals(6, n)
    }

    @Test fun `your own come back as they were kept, without what isn't known any more`() {
        val set = typed("theme" to "bow", "dockApps" to 5, "titleScale" to 1.2f, "reduceMotion" to true).put("gone", JSONObject().put("s", "x"))
        val p = Presets.parse(JSONArray().put(JSONObject().put("id", "a1").put("name", "Film night").put("set", set)).put(JSONObject().put("name", "no id")).toString()).single()
        assertEquals("own:a1", p.id); assertEquals("Film night", p.name); assertTrue(p.own)
        assertEquals(mapOf("theme" to "bow", "dockApps" to 5, "titleScale" to 1.2f, "reduceMotion" to true), p.values())
        assertEquals(mapOf("theme" to "bow"), p.values(listOf(PresetPart.COLOURS)))
        assertTrue(Presets.parse("not json").isEmpty()); assertTrue(Presets.parse("[]").isEmpty())
    }

    @Test fun `a part that changes nothing is told so`() {
        assertFalse(Presets.changes(PresetPart.WORDS, mapOf("textSize" to "normal", "theme" to "bow"), mapOf("textSize" to "normal", "theme" to "clear")))
        assertTrue(Presets.changes(PresetPart.WORDS, mapOf("textSize" to "large"), mapOf("textSize" to "normal")))
        assertTrue(Presets.same(0.667f, 0.667)); assertFalse(Presets.same(1, 2)); assertFalse(Presets.same(null, "x"))
    }

    @Test fun `the next name isn't one there already`() {
        assertEquals("My look", Presets.nextName("My look", emptyList()))
        assertEquals("My look 3", Presets.nextName("My look", listOf("My look", "My look 2", "Film night")))
    }

    @Test fun `the part of the day, over midnight and in any order`() {
        val day = listOf(Presets.Slot("Day", 420, "Daylight"), Presets.Slot("Evening", 1080, "Cinematic"), Presets.Slot("Night", 1380, "Midnight"))
        fun at(h: Int, m: Int = 0) = Presets.slotAt(day, h * 60 + m).name
        assertEquals("Night", at(0)); assertEquals("Night", at(6, 59)); assertEquals("Day", at(7)); assertEquals("Day", at(17, 59)); assertEquals("Evening", at(18)); assertEquals("Night", at(23, 5))
        val late = listOf(Presets.Slot("Day", 420, "a"), Presets.Slot("Evening", 1080, "b"), Presets.Slot("Night", 60, "c"))
        assertEquals("Evening", Presets.slotAt(late, 30).name); assertEquals("Night", Presets.slotAt(late, 61).name)
    }

    @Test fun `it changes once as a part of the day begins, never over something playing or in Kids mode`() {
        val s = Presets.Slot("Night", 1380, "Midnight")
        assertEquals("Midnight", Presets.due(true, false, false, "", s))
        assertNull(Presets.due(true, false, false, Presets.mark(s), s))
        assertNull(Presets.due(true, false, true, "", s))
        assertNull(Presets.due(true, true, false, "", s))
        assertNull(Presets.due(false, false, false, "", s))
        assertEquals("Neon", Presets.due(true, false, false, Presets.mark(s), Presets.Slot("Night", 1380, "Neon")))
    }

    @Test fun `what comes first under the picture`() {
        assertEquals("LiveNow", HomeRows.order("", "live").first())
        assertEquals("Trending", HomeRows.order("", "trending").first())
        assertEquals("Apps", HomeRows.order("", "picture").first())
        assertEquals("Watch", HomeRows.order("", "watch").first())
    }

    @Test fun `every word of theirs is in every language`() {
        val said = Presets.ALL.flatMap { listOf(it.name, it.about) + it.says.values } + PresetPart.entries.map { it.title } +
            Regex("Text\\((?:[^\"]*?\\) )?\"([A-Z][^\"$]+)\"").findAll(File("src/main/java/com/glasslauncher/tv/ui/PresetsPage.kt").readText()).map { it.groupValues[1] }
        for (lang in listOf("pt", "es", "de", "ru", "fr", "it")) {
            val keys = File("src/main/assets/i18n/$lang.txt").readLines().map { it.substringBefore('\t') }.toSet()
            assertEquals(lang, emptyList<String>(), said.distinct().filter { it !in keys })
        }
    }
}
