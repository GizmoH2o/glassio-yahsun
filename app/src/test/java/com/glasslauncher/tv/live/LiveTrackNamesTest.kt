package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTrackNamesTest {
    private fun t(language: String?, channels: Int = 2, label: String? = null, captions: Boolean = false, describes: Boolean = false) =
        LiveTrackNames.Track(label, language, captions, channels, describes)

    private fun names(vararg t: LiveTrackNames.Track): List<String> = LiveTrackNames.names(t.toList())

    @Test fun aBrokenCodeStillSaysItsLanguage() {
        assertEquals("en", LiveTrackNames.clean("en`"))
        assertEquals("pt", LiveTrackNames.clean("pt-BR"))
        for (none in listOf(null, "", "und", "mul", "`", "x", "english")) assertEquals("", LiveTrackNames.clean(none))
        assertEquals(names(t("en")), names(t("en`")))
    }

    @Test fun aCodeNobodyKnowsIsNotShown() {
        assertEquals("", LiveTrackNames.language("qzx"))
        assertEquals(names(t(null)), names(t("qzx")))
    }

    @Test fun theOnlyTrackSaysWhatItIsAndSeveralTheirNumber() {
        assertEquals(listOf("5.1"), names(t(null, 6)))
        assertEquals(listOf("7.1"), names(t(null, 8)))
        assertEquals(listOf(Ui.tr("Estéreo", "Stereo")), names(t(null)))
        assertEquals(listOf(Ui.tr("Faixa ", "Track ") + "1"), names(t(null, -1)))
        assertEquals(listOf(Ui.tr("Faixa ", "Track ") + "1", Ui.tr("Faixa ", "Track ") + "2 · 5.1"), names(t(null), t(null, 6)))
    }

    @Test fun noTwoAreAlike() {
        val en = LiveTrackNames.language("en")
        assertEquals(listOf(en, "$en (2)", "$en · 5.1", "$en (3)"), names(t("en"), t("eng"), t("en", 6), t("en`")))
        assertEquals(listOf(en, en + " · " + Ui.tr("audiodescrição", "audio description")), names(t("en"), t("en", describes = true)))
    }

    @Test fun aNameTheStreamGivesComesFirst() {
        assertEquals(listOf("Commentary"), names(t("en", label = "Commentary")))
        assertEquals(listOf(Ui.tr("Legendas (CC)", "Closed captions")), names(t(null, -1, captions = true)))
    }
}
