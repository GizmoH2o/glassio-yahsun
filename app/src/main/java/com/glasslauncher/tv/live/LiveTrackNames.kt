package com.glasslauncher.tv.live

import java.util.Locale

/**
 * The names a channel's sound and subtitle tracks are chosen by: the language as people write it, never the stream's
 * code (some send broken ones, "en`"), and never two alike.
 */
object LiveTrackNames {
    class Track(val label: String?, val language: String?, val captions: Boolean, val channels: Int, val describes: Boolean = false)

    fun names(tracks: List<Track>): MutableList<String> {
        val out: MutableList<String> = ArrayList()
        for ((i, t) in tracks.withIndex()) {
            val said = if (!t.label.isNullOrBlank()) t.label.trim() else if (t.captions) Ui.tr("Legendas (CC)", "Closed captions") else language(t.language)
            val sound = if (t.channels >= 8) "7.1" else if (t.channels >= 6) "5.1" else ""
            // No name: the only one says what it is; one of several, its number.
            var name = if (said.isNotEmpty()) said + (if (sound.isEmpty()) "" else " \u00b7 $sound")
            else if (tracks.size > 1 || t.channels < 1) Ui.tr("Faixa ", "Track ") + (i + 1) + (if (sound.isEmpty()) "" else " \u00b7 $sound")
            else if (sound.isNotEmpty()) sound
            else if (t.channels == 1) Ui.tr("Mono", "Mono") else Ui.tr("Est\u00e9reo", "Stereo")
            if (t.describes) name += " \u00b7 " + Ui.tr("audiodescri\u00e7\u00e3o", "audio description")
            var one = name
            var n = 2
            while (out.contains(one)) one = name + " (" + n++ + ")"
            out.add(one)
        }
        return out
    }

    /** The language of a stream's code in the TV's language, or "" when the code says none. */
    fun language(code: String?): String {
        val c = clean(code)
        if (c.isEmpty()) return ""
        if (c == "qaa") return Ui.tr("Original", "Original")        // European TV's code for the original language
        val name = Locale(c).getDisplayLanguage(Ui.locale())
        return if (name.isEmpty() || name.equals(c, true)) "" else Ui.capital(name)
    }

    /** The code without what a broken stream or a country adds ("en`", "pt-BR"); "" when it's none or says "unknown". */
    fun clean(code: String?): String {
        val c = (code ?: "").trim().takeWhile { it in 'a'..'z' || it in 'A'..'Z' }.lowercase(Locale.ROOT)
        return if (c.length !in 2..3 || c == "und" || c == "mul" || c == "mis" || c == "zxx") "" else c
    }
}
