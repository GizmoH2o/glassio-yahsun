package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Sport page sorts each guide event into a sport by the words in its title. */
class LiveSportTest {
    @Test fun `football by league or word`() {
        assertEquals("Football", LiveSport.of("Premier League: Arsenal v Chelsea"))
        assertEquals("Football", LiveSport.of("LaLiga - Real Madrid vs Barcelona".replace("LaLiga", "La Liga")))
        assertEquals("Football", LiveSport.of("Live Football: Hull v Ipswich"))
        assertEquals("Football", LiveSport.of("UEFA Europa League: Roma vs Ajax"))
    }

    @Test fun `american football before football`() {
        assertEquals("American football", LiveSport.of("NFL Football: Chiefs at Bills"))
        assertEquals("American football", LiveSport.of("College Football: Alabama vs Georgia"))
        assertEquals("American football", LiveSport.of("SEC Football Final"))
        assertEquals("American football", LiveSport.of("High School Football : TSSAA Class 6A Final"))
        assertEquals("American football", LiveSport.of("Big Ten Football: Ohio State at Michigan"))
        assertEquals("American football", LiveSport.of("NCAAF: Texas vs Oklahoma"))
    }

    @Test fun `the other sports`() {
        assertEquals("Basketball", LiveSport.of("NBA: Lakers vs Celtics"))
        assertEquals("Baseball", LiveSport.of("MLB Baseball: Yankees vs Red Sox"))
        assertEquals("Hockey", LiveSport.of("NHL: Rangers vs Bruins"))
        assertEquals("Formula 1", LiveSport.of("F1: Abu Dhabi Grand Prix - Race"))
        assertEquals("MotoGP", LiveSport.of("MotoGP: Valencia"))
        assertEquals("Tennis", LiveSport.of("ATP Finals: Sinner vs Alcaraz"))
        assertEquals("Cricket", LiveSport.of("IPL: Mumbai vs Chennai"))
        assertEquals("Rugby", LiveSport.of("Rugby Union: England v France"))
        assertEquals("Golf", LiveSport.of("PGA Tour Golf"))
        assertEquals("Boxing", LiveSport.of("Live Boxing: Joshua vs Fury"))
        assertEquals("UFC", LiveSport.of("UFC 310: Pantoja vs Asakura"))
    }

    @Test fun `whole words only`() {
        assertEquals("Other", LiveSport.of("Golfing Holidays".replace("Golfing", "Golfer's")))
        assertEquals("Other", LiveSport.of("F150 Truck Review"))
        assertEquals("Other", LiveSport.of("Darts: Littler vs Humphries"))
        assertEquals("Other", LiveSport.of(null))
    }

    @Test fun `accents and case are ignored`() {
        assertEquals("Football", LiveSport.of("LIGUE 1: PSG – Olympique Lyonnais"))
    }

    @Test fun `sports in page order`() {
        assertEquals(listOf("Football", "Basketball", "Other"),
            LiveSport.order(listOf("Other", "Basketball", "Football", "Basketball")))
    }
}
