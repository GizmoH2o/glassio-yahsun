package com.glasslauncher.tv.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** What the episodes' screen says of each one. */
class VodSeasonTest {
    @Test fun lengthsSentSixtyTimesTooLong() {
        assertEquals(listOf(58, 60, 0, 0), listOf(3480, 216_660, 0, -5).map { VodIndex.minutes(it) })
    }

    @Test fun factsAreByNumberAndNullsAreNothing() {
        val m = VodSeason.facts(JSONObject("""{"episodes":[
            {"episode_number":1,"name":"Pilot","overview":" A start. ","runtime":58,"still_path":"/a.jpg","air_date":"2008-01-20"},
            {"episode_number":2,"name":null,"overview":null,"runtime":null,"still_path":null,"air_date":null}]}"""))
        assertEquals("Pilot", m[1]!!.name); assertEquals("A start.", m[1]!!.plot); assertEquals(58, m[1]!!.minutes)
        assertEquals("https://image.tmdb.org/t/p/w500/a.jpg", m[1]!!.still)
        assertEquals("", m[2]!!.name); assertEquals("", m[2]!!.plot); assertEquals("", m[2]!!.still); assertEquals(0, m[2]!!.minutes)
        assertTrue(VodSeason.facts(JSONObject("{}")).isEmpty())
    }

    @Test fun theProvidersOwnWordsAreReadWhenItHasThem() {
        val l = VodIndex.episodes(JSONObject("""{"episodes":{"1":[
            {"id":"5","episode_num":1,"season":1,"title":"Show - S01E01 - Pilot","container_extension":"mkv",
             "info":{"movie_image":"http://p/1.jpg","plot":"It begins.","duration_secs":3480,"releasedate":"2008-01-20"}},
            {"id":"6","episode_num":2,"season":1,"title":"Show - S01E02","container_extension":"mkv","info":[]},
            {"id":"7","episode_num":3,"season":1,"title":"x","container_extension":"mkv","info":{"movie_image":"null","plot":null}}]}}"""))
        assertEquals("http://p/1.jpg", l[0].picture); assertEquals("It begins.", l[0].plot); assertEquals(58, l[0].minutes); assertEquals("2008-01-20", l[0].date)
        for (e in l.drop(1)) { assertEquals("", e.picture); assertEquals("", e.plot); assertEquals(0, e.minutes) }
    }

    @Test fun aTitleThatOnlySaysTheNumberIsNone() {
        assertEquals("", VodPlay.title("Episode 4")); assertEquals("", VodPlay.title(" ")); assertEquals("Pilot", VodPlay.title("Pilot"))
        assertEquals("S1 E4", VodPlay.label(1, 4, "Episode 4")); assertEquals("S1 E1  ·  Pilot", VodPlay.label(1, 1, "Pilot"))
    }

    @Test fun aDateReadsOrIsLeftOut() {
        assertEquals("", VodPicker.day("")); assertEquals("", VodPicker.day("0000")); assertEquals("", VodPicker.day("not a date!"))
        assertTrue(VodPicker.day("2008-01-20").contains("2008"))
    }

    @Test fun theStillForTheWholeScreen() {
        assertEquals("https://image.tmdb.org/t/p/w1280/a.jpg", VodArt.big("https://image.tmdb.org/t/p/w500/a.jpg"))
        assertEquals("the provider's own is as it is", "http://x/t/p/w500/a.jpg", VodArt.big("http://x/t/p/w500/a.jpg"))
    }
}
