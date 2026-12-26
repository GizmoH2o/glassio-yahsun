package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test

/** The films and series of an M3U playlist, which Live TV's own list leaves out. */
class VodM3uTest {
    private val list = """#EXTM3U
#EXTINF:-1 tvg-id="bbc1" group-title="UK",BBC One
http://p.example/live/u/p/1.ts
#EXTINF:-1 tvg-logo="x" group-title="Films, new",The Matrix (1999)
http://p.example/movie/u/p/22.mkv
#EXTINF:-1 group-title="Films",Local film (2020)
http://p.example/files/local.mp4?token=1
#EXTINF:-1 group-title="Series",Severance (2022) S01 E02
http://p.example/series/u/p/31.mkv
#EXTINF:-1 group-title="Series",Severance (2022) - S01E01 - Good News About Hell
http://p.example/series/u/p/30.mp4
#EXTINF:-1 group-title="Series",A series file with no number
http://p.example/series/u/p/32.mp4
"""

    @Test fun filmsSeriesAndTheirEpisodes() {
        val v = VodM3u.read(list.lineSequence())
        assertEquals(listOf("The Matrix (1999)" to "mkv", "Local film (2020)" to "mp4"), v.films.map { it.name to it.ext })
        assertEquals("http://p.example/movie/u/p/22.mkv", v.films[0].ref)
        assertEquals(1999, v.films[0].year)
        assertEquals(listOf("Severance (2022)"), v.series.map { it.name })
        assertEquals(2022, v.series[0].year)
        val eps = VodM3u.episodes(v.episodes.map { it.line() }.asSequence(), v.series[0])
        assertEquals(listOf(Triple(1, 1, "Good News About Hell"), Triple(1, 2, "")), eps.map { Triple(it.season, it.number, it.title) })
        assertEquals("http://p.example/series/u/p/30.mp4", eps[0].ref)
    }

    @Test fun aListOfChannelsAloneHasNone() {
        val v = VodM3u.read(list.lineSequence().take(3))
        assertEquals(0, v.films.size + v.series.size + v.episodes.size)
    }
}
