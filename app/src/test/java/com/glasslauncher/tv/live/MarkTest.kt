package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Normalizer
import java.util.Locale
import java.util.Random
import java.util.regex.Pattern

/** Xtream.mark looks before it runs its patterns: the same titles and marks as when it ran them all on every title. */
class MarkTest {
    @Test
    fun theSameAsRunningEveryPattern() {
        val parts = arrayOf("New", "LIVE", "live", "premiere", "(New)", "[LIVE]", " ( Live ) ", "(Repeat)", "[rerun]", "(En vivo)", ":", " - ", " – ", "|", " ", "  ",
            "\t", "\u00a0", "\u2003", "\u0085", "ᴺᵉʷ", "ᴸᶦᵛᵉ", "ʰᵈ", "ᴺᵉ", " Encore", " Repeat", "News", "The Office", "é", "(2024)", "[HD]", "Plan", "Lost", "(", "]", "Émission")
        val r = Random(7)
        for (n in 0 until 200_000) {
            val title = (0..r.nextInt(6)).joinToString("") { parts[r.nextInt(parts.size)] }
            assertEquals("\"$title\"", said(title) { before(it) }, said(title) { Xtream.mark(it) })
        }
    }

    private fun said(title: String, mark: (Xtream.Program) -> Unit): String {
        val p = Xtream.Program()
        p.title = title
        p.about = "S01 E02 One\nTwo"
        mark(p)
        return listOf(p.title, p.sub, p.fresh, p.live, p.repeat).joinToString("/")
    }

    private val MARK_BRACKET =
        Pattern.compile("(?i)\\s*[\\[(](new|live|premiere|en vivo|ao vivo|en directo|directo|en direct|diretta|in diretta|repeat|rpt|rerun|recorded)[\\])]\\s*")
    private val REPEAT_MARKS = setOf("repeat", "rpt", "rerun", "recorded")
    private val MARK_PREFIX = Pattern.compile("(?i)^(new|live|premiere)\\s*[:|\\-–]\\s*")

    /** As it was. */
    private fun before(p: Xtream.Program) {
        // The episode line: many guides send it as the description's own short first line ("S03 E09 Vae Victis").
        @Suppress("SENSELESS_COMPARISON")
        if (p.sub.isEmpty() && p.about != null) {
            val nl = p.about.indexOf('\n')
            if (nl > 0 && nl <= 90) p.sub = p.about.substring(0, nl).jtrim()
        }
        var t: String? = p.title
        if (t == null || t.isEmpty()) return
        var out: StringBuilder? = null
        var i = 0
        while (i < t.length) {
            var j = i
            while (j < t.length && Character.getType(t[j]) == Character.MODIFIER_LETTER.toInt()) j++
            if (j - i >= 3) {      // a run of superscript letters: a mark when it reads as one
                val w = Normalizer.normalize(t.substring(i, j), Normalizer.Form.NFKC)
                    .replace('ɪ', 'i').lowercase(Locale.ROOT)
                val fresh = w == "new" || w == "premiere"
                val live = w == "live"
                if (fresh || live) {
                    p.fresh = p.fresh or fresh
                    p.live = p.live or live
                    if (out == null) out = StringBuilder(t.substring(0, i))
                    i = j
                    continue
                }
            }
            if (j > i) {
                out?.append(t, i, j)
                i = j
                continue
            }
            out?.append(t[i])
            i++
        }
        if (out != null) t = out.toString()
        var m = MARK_BRACKET.matcher(t)
        while (m.find()) {
            val w = m.group(1)!!.lowercase(Locale.ROOT)
            if (w == "new" || w == "premiere") p.fresh = true
            else if (REPEAT_MARKS.contains(w)) p.repeat = true
            else p.live = true
        }
        t = m.replaceAll(" ")
        m = MARK_PREFIX.matcher(t)
        if (m.find()) {
            if (m.group(1)!!.equals("live", ignoreCase = true)) p.live = true
            else p.fresh = true
            t = t!!.substring(m.end())
        }
        t = t!!.replace(Regex("\\s{2,}"), " ").jtrim()
        // "WDAY News Encore" (a song's title has its dash: "Artist – Encore").
        if ((t.endsWith(" Encore") || t.endsWith(" Repeat")) && t.indexOf('–') < 0) p.repeat = true
        if (!t.isEmpty()) p.title = t
    }
}
