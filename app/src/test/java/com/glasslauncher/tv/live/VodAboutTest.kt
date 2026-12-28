package com.glasslauncher.tv.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** What the pause screen says of what's playing. */
class VodAboutTest {
    @Test fun aFilmHasItsDirectorsAndCast() {
        val a = VodAbout.film(JSONObject("""{"overview":" A train. ","credits":{"cast":[{"id":2,"name":"B","character":"Two","order":1,"profile_path":null},
            {"id":1,"name":"A","character":"One","order":0,"profile_path":"/a.jpg"}],"crew":[{"job":"Director","name":"D"},{"job":"Writer","name":"W"}]}}"""))
        assertEquals("A train.", a.story); assertEquals("D", a.by)
        assertEquals(listOf("A", "B"), a.cast.map { it.name }); assertEquals("", a.cast[1].photo); assertTrue(a.times.isEmpty())
    }

    @Test fun anEpisodesGuestsComeAfterItsRegularsOnce() {
        val a = VodAbout.episode(JSONObject("""{"overview":null,"credits":{"cast":[{"id":1,"name":"A","character":"One","order":5}],
            "guest_stars":[{"id":3,"name":"G","character":"Guest","order":0},{"id":1,"name":"A","character":"One","order":1}]}}"""),
            JSONObject("""{"cast":[{"id":1,"total_episode_count":4}]}"""))
        assertEquals("", a.story); assertEquals(listOf(1, 3), a.cast.map { it.id }); assertEquals("One", a.cast[0].role)
        assertEquals(4, a.times[1]); assertNull(a.times[3])
    }

    @Test fun anEpisodeWithNothingKnownIsEmpty() {
        val a = VodAbout.episode(JSONObject("{}"), null)
        assertEquals("", a.story); assertTrue(a.cast.isEmpty()); assertTrue(a.times.isEmpty())
    }

    @Test fun othersLeaveOutThisOneAndWhatHasNoPoster() {
        fun one(id: Int, kind: String, votes: Int, more: String = "") =
            """{"id":$id,"media_type":"$kind","vote_count":$votes,"character":"X","${if (kind == "tv") "name" else "title"}":"T$id","poster_path":"/$id.jpg"$more}"""
        val o = JSONObject("""{"cast":[${one(1, "tv", 900)},${one(1, "movie", 800)},${one(2, "movie", 700, ""","adult":true""")},${one(3, "tv", 600)},
            {"id":4,"media_type":"movie","vote_count":650,"character":"X","title":"T4","poster_path":null},${one(5, "movie", 500)},${one(6, "movie", 400)}]}""")
        val l = VodAbout.others(o, true, 1)
        assertEquals(listOf("T1", "T3", "T5"), l.map { it.name }); assertEquals("https://image.tmdb.org/t/p/w185/1.jpg", l[0].poster)
        assertEquals("T1", VodAbout.others(o, false, 1)[0].name)
    }

    @Test fun lettersForNoPhoto() {
        assertEquals("ML", VodPause.initials("Mara von Lindqvist")); assertEquals("C", VodPause.initials("Cher")); assertEquals("", VodPause.initials(" "))
    }

    @Test fun theDarkMovesOn() {
        assertNotEquals(VodPause.place(0), VodPause.place(1)); assertEquals(VodPause.place(0), VodPause.place(5))
    }
}
