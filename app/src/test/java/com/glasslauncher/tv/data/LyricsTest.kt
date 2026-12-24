package com.glasslauncher.tv.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsTest {
    @Test fun timedLinesAreReadInOrder() {
        val l = Lyrics.parse("[ar:Someone]\n[00:12.50]One\n[01:02.345][00:20]Again\n\n[00:15.00]")
        assertEquals(listOf(12_500L to "One", 15_000L to "", 20_000L to "Again", 62_345L to "Again"), l.map { it.at to it.text })
        assertEquals(-1, Lyrics.at(l, 0)); assertEquals(0, Lyrics.at(l, 12_500)); assertEquals(3, Lyrics.at(l, 999_999))
    }

    @Test fun songNamesLoseWhatIsNotTheirs() {
        assertEquals("Blinding Lights", Lyrics.cleanTitle("Blinding Lights (Official Video)"))
        assertEquals("Hey Jude", Lyrics.cleanTitle("Hey Jude - Remastered 2015"))
        assertEquals("Heroes (Single Version)", Lyrics.cleanTitle("Heroes (Single Version)"))
        assertEquals("(Official Video)", Lyrics.cleanTitle("(Official Video)"))
    }

    @Test fun theAnswerOfTheSameLengthWins() {
        fun o(sec: Int, synced: String?, plain: String? = null) = JSONObject().put("duration", sec.toDouble()).put("syncedLyrics", synced ?: JSONObject.NULL).put("plainLyrics", plain ?: JSONObject.NULL)
        assertEquals("right", Lyrics.pick(listOf(o(240, "[00:01.00]live"), o(201, "[00:01.00]right")), 200_000)!!.lines[0].text)
        // Another version's times would be wrong here: its words without them.
        assertEquals(false, Lyrics.pick(listOf(o(207, "[00:01.00]x")), 200_000)!!.synced)
        assertNull(Lyrics.pick(listOf(o(300, "[00:01.00]x")), 200_000)); assertNull(Lyrics.pick(emptyList(), 0))
    }
}
