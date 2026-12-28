package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test

/** Countries in the ways the real lineup writes them that weren't read before (names from it). */
class LiveCountryMoreTest {
    private fun split(name: String) = LiveCountry.split(name).let { it.code to it.name }

    @Test fun `a code before the feed's own bracket`() {
        assertEquals("AU" to "(STAN 52) | Hong Kong China v USA", split("AU (STAN 52) | Hong Kong China v USA"))
        assertEquals("CA" to "(TSN+ 001) | Formula 1 Driver Tracker", split("CA (TSN+ 001) | Formula 1 Driver Tracker"))
    }

    @Test fun `a code between the service and its feed number`() {
        assertEquals("UK" to "DAZN 01: La Passe FC vs. Cote D'or FC", split("DAZN UK 01: La Passe FC vs. Cote D'or FC"))
        assertEquals("AU" to "Kayo 02: NO EVENT", split("Kayo AU 02: NO EVENT"))
    }

    @Test fun `US Latino is the US`() {
        assertEquals("US" to "CINE LATINO", split("USL: CINE LATINO"))
    }

    @Test fun `low bandwidth is said after the name, not before it`() {
        assertEquals("" to "Cartoon Network (Low BW)", split("LBW: Cartoon Network"))
    }

    @Test fun `regions and teams aren't countries`() {
        assertEquals("" to "LAT: A&E", split("LAT: A&E"))
        assertEquals("" to "4K: USA Network", split("4K: USA Network"))
        assertEquals("", split("(FLSP 929) | live:  USA Seniors Cricket NPL Semifinal #1").first)
        assertEquals("", split("Soccer04: Barcelona vs Paris FC ( ESPN Deportes USA Feed ) @ 3:00 pm").first)
        assertEquals("", split("MLS 07 | New England Revolution vs. Inter Miami CF").first)
        assertEquals("", split("Hub Premier 10").first)
        assertEquals("", split("Coupang | 01").first)
    }

    @Test fun `the Caribbean, as providers write it`() {
        for (p in listOf("CAR: ", "CAR | ", "[CAR] ", "|CAR| ", "CARIB: ", "Caribbean | ", "CARRIBEAN - ", "CRB: ", "West Indies: "))
            assertEquals(p, "CAR" to "TVJ HD", split(p + "TVJ HD"))
        assertEquals("CAR" to "SportsMax", split("SportsMax (CARIBBEAN)"))
        assertEquals("CAR" to "SportsMax", split("SportsMax | CAR"))
        assertEquals("JM" to "TVJ", split("JM: TVJ"))
        for (n in listOf("Car SOS", "My Car TV", "Caribbean Life", "Cartoon Network")) assertEquals("" to n, split(n))
        for (c in listOf("CAR", "CAR | Entertainment", "CARIBBEAN", "Caribbean Sports", "News | Caribbean", "CARIB: News")) assertEquals(c, "CAR", LiveCountry.categoryCode(c))
        assertEquals("", LiveCountry.categoryCode("Cars"))
    }

    @Test fun `a channel without a logo has its own letters, not its country's`() {
        assertEquals("TR", LiveView.initials("CAR: TRINITY TV"))
        assertEquals("TL", LiveView.initials("US: TLC"))
        assertEquals("US", LiveView.initials("CAR: USA"))
        assertEquals("3A", LiveView.initials("3ABN"))
        assertEquals("TV", LiveView.initials(null))
    }

    @Test fun `USA is a channel too`() {
        assertEquals("CAR" to "USA", split("CAR: USA"))
        assertEquals("CAR" to "USA", split("USA | CAR"))
        assertEquals("CAR" to "USA HD", split("CAR: USA HD"))
        assertEquals("" to "LAT: USA", split("LAT: USA"))
        assertEquals("US" to "USA", split("US: USA"))
        assertEquals("US" to "USA", split("US USA"))
        assertEquals("CA" to "USA", split("CA | USA"))
        assertEquals("" to "USA", split("USA"))
        // In a Caribbean category, by itself, it's the category's.
        val ch = Xtream.Channel().also { it.name = "USA"; it.category = "1" }
        assertEquals("CAR" to "USA", LiveCountry.of(ch, mapOf("1" to "CAR")) to LiveCountry.shownName(ch, mapOf("1" to "CAR")))
        assertEquals("US" to "Discovery", split("Discovery USA"))
        assertEquals("US" to "TLC", split("TLC USA"))
        assertEquals("US" to "ESPN", split("ESPN | USA"))
    }

    @Test fun `a category's country from any part of its name`() {
        assertEquals("UK", LiveCountry.categoryCode("Sports | DAZN UK (2)"))
        assertEquals("DE", LiveCountry.categoryCode("Sports | DE Sports"))
        assertEquals("US", LiveCountry.categoryCode("US | Entertainment"))
        assertEquals("ES", LiveCountry.categoryCode("OnePlay | Cine (ES)"))
    }

    @Test fun `a service sold in one country is that country`() {
        assertEquals("AU", LiveCountry.categoryCode("Sports | Kayo"))
        assertEquals("AU", LiveCountry.categoryCode("Sports | Kayo (2)"))
        assertEquals("AU", LiveCountry.categoryCode("Sports | Stan"))
        assertEquals("CA", LiveCountry.categoryCode("Sports | TSN+ (2)"))
        assertEquals("CA", LiveCountry.categoryCode("Sports | Sportsnet+"))
        assertEquals("HK", LiveCountry.categoryCode("Sports | NowHK"))
        assertEquals("SG", LiveCountry.categoryCode("Sports | StarHub"))
        assertEquals("MY", LiveCountry.categoryCode("Sports | AstroSports"))
        assertEquals("KR", LiveCountry.categoryCode("Sports | Coupang Play"))
        assertEquals("TH", LiveCountry.categoryCode("Sports | MonoMAX"))
    }

    @Test fun `categories without a country stay without`() {
        for (c in listOf("Sports | FloSports", "Sports | ESPN+", "Sports | Paramount+", "Sports | NCAA Basketball (W)", "24/7 Kids",
                "Sports | EPL Teams", "Sports | MLS", "Latino | Entertainment", "Sports | NBA League Pass (TEST)",
                "PPV Events | 1", "Sports | F1 TV (2)", "Sports | Football / Soccer", "Radio | Sirius XM", "Sports | TV2 Play",
                "4K / UHD", "OnePlay | Kids International", "Sports | Snooker / Pool", "Sports | OHL/WHL/QMJHL"))
            assertEquals(c, "", LiveCountry.categoryCode(c))
    }
}
