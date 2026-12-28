package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LangTest {
    @Test fun `exact words and filled-in patterns`() {
        Lang.set("es", listOf("Home\tInicio", "Saved to Library · %s\tGuardado · %s", "Season %d\tTemporada %d", "%d of %d\t%d de %d"))
        assertEquals("Inicio", Lang.tr("Home"))
        assertEquals("Guardado · Dune", Lang.tr("Saved to Library · Dune"))
        assertEquals("Temporada 2", Lang.tr("Season 2"))
        assertEquals("3 de 10", Lang.tr("3 of 10"))
        Lang.set("en", emptyList())
    }

    @Test fun `numbers only fill number slots, so a title is left alone`() {
        Lang.set("es", listOf("%d of %d\t%d de %d", "Season %d\tTemporada %d"))
        assertEquals("Game of Thrones", Lang.tr("Game of Thrones"))
        assertEquals("Season Finale", Lang.tr("Season Finale"))
        Lang.set("en", emptyList())
    }

    @Test fun `what isn't in the table stays as it is`() {
        Lang.set("de", listOf("Home\tStart"))
        assertEquals("Unknown words", Lang.tr("Unknown words"))
        Lang.set("en", emptyList())
    }

    @Test fun `a weather word is apart from the same word elsewhere`() {
        Lang.set("es", listOf("weather:Clear\tDespejado", "Clear\tClaro"))
        assertEquals("Despejado", Lang.weather("Clear"))
        assertEquals("Claro", Lang.tr("Clear"))
        assertEquals("Hail", Lang.weather("Hail"))
        Lang.set("en", emptyList())
    }

    @Test fun `a row under another's keeps its mark, and the longest pattern wins`() {
        Lang.set("de", listOf("Size\tGröße", "On\tEin", "%s · OK\tkurz %s", "Only white · %s · OK\tlang %s"))
        assertEquals("  · Größe", Lang.tr("  · Size"))
        assertEquals("✓  Ein", Lang.tr("✓  On"))
        assertEquals("  · Lamp", Lang.tr("  · Lamp"))
        assertEquals("lang Ikea", Lang.tr("Only white · Ikea · OK"))
        Lang.set("en", emptyList())
    }

    @Test fun `every row of Settings is in every language`() {
        val src = File("src/main/java/com/glasslauncher/tv/ui/SettingsScreen.kt").readText()
        val str = "\"((?:[^\"\\\\$]|\\\\.)*)\""
        val rows = Regex("\\b(?:Toggle|Adjust|Act|Note|Head)\\($str(?:, $str)?").findAll(src).flatMap { it.groupValues.drop(1) }
            .map { it.replace("\\\"", "\"") }.filter { it.any(Char::isLetter) }.toSet()
        assertTrue("found only ${rows.size}", rows.size > 300)
        // Names, the same in every language; a sentence put together in the code is in the tables whole.
        val names = setOf("Trakt", "Stremio", "Nuvio Legacy", "Music apps on this TV: ")
        for (lang in listOf("pt", "es", "de", "ru", "fr", "it")) {
            val keys = File("src/main/assets/i18n/$lang.txt").readLines().map { it.substringBefore('\t') }.toSet()
            val missing = rows.filter { it !in keys && it.trimStart(' ', '·') !in keys && it !in names }
            assertTrue("$lang is missing $missing", missing.isEmpty())
        }
        Lang.set("en", emptyList())
    }

    @Test fun `every table has the same slots as its English, and the same keys`() {
        val dir = File("src/main/assets/i18n")
        val tables = listOf("pt", "es", "de", "ru", "fr", "it").associateWith { File(dir, "$it.txt").readLines().filter { l -> l.isNotBlank() } }
        val slot = Regex("%[sd]")
        for ((lang, lines) in tables) for (l in lines) {
            val (en, tr) = l.split('\t', limit = 2).let { it[0] to it[1] }
            assertEquals("$lang: $en", slot.findAll(en).count(), slot.findAll(tr).count())
            assertTrue("$lang: $en is blank", tr.isNotBlank())
        }
        val required = setOf("Home", "Settings", "Search", "Play", "Library", "Live TV", "Language")
        for ((lang, lines) in tables) {
            val keys = lines.map { it.substringBefore('\t') }.toSet()
            assertTrue("$lang is missing ${required - keys}", keys.containsAll(required))
        }
    }

    @Test fun aWordForSeveralHasItsOwnEntry() {
        Lang.set("de", listOf("Series\tSerie", "many:Series\tSerien"))
        assertEquals("Serien", Lang.many("Series"))
        assertEquals("Serie", Lang.tr("Series"))
        Lang.set("en", emptyList())
        assertEquals("Series", Lang.many("Series"))
    }
}
