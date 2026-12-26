package com.glasslauncher.tv.data

import com.glasslauncher.tv.data.AppsWatching.Seen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Other video apps in Continue Watching: what becomes a card, what leaves the row, and each app's switch. */
class AppsWatchingTest {
    private val tube = "org.smarttube.stable"
    private val min = 60_000L
    private fun seen(id: String = "aqz-KE-bpKQ", pos: Long = 3 * min, at: Long = 100, dur: Long = 10 * min, title: String = "Bunny", pkg: String = tube, hidden: Boolean = false) =
        Seen(pkg, id, title, "Blender", "art", dur, pos, at, hidden)

    @Test fun `left partway it's kept, further on it's the same card`() {
        val a = AppsWatching.note(emptyList(), seen(), true)
        val b = AppsWatching.note(a, seen(pos = 5 * min, at = 200, title = ""), true)
        assertEquals(1, b.size)
        assertEquals(5 * min, b[0].position)
        assertEquals("Bunny", b[0].title)       // its name isn't lost when the app stops giving it
    }

    @Test fun `finished, it leaves`() {
        assertTrue(AppsWatching.note(listOf(seen()), seen(pos = 10 * min - 15_000), true).isEmpty())
        assertTrue(AppsWatching.done(96 * min, 100 * min)); assertFalse(AppsWatching.done(90 * min, 100 * min))
    }

    @Test fun `clips, live channels, a first look and the 0 on opening again change nothing`() {
        val l = listOf(seen())
        assertSame(l, AppsWatching.note(l, seen("bbbbbbbbbbb", dur = 50_000, pos = 40_000), true))
        assertSame(l, AppsWatching.note(l, seen("bbbbbbbbbbb", dur = 0), true))
        assertSame(l, AppsWatching.note(l, seen("bbbbbbbbbbb", dur = 24 * 60 * min), true))
        assertSame(l, AppsWatching.note(l, seen("bbbbbbbbbbb", pos = 10_000), true))
        assertSame(l, AppsWatching.note(l, seen(pos = 0, at = 900), true))
    }

    @Test fun `taken out, it comes back only when watched again`() {
        val l = listOf(seen(hidden = true))
        assertSame(l, AppsWatching.note(l, seen(at = 900), false))
        assertFalse(AppsWatching.note(l, seen(at = 900, pos = 4 * min), true)[0].hidden)
    }

    @Test fun `still paused there, its time stays`() {
        val l = listOf(seen(at = 100))
        assertSame(l, AppsWatching.note(l, seen(at = 900, pos = 3 * min + 1000), false))
    }

    @Test fun `where it is while playing, and while not`() {
        assertEquals(25_000L, AppsWatching.positionAt(5_000, 1_000, 2f, true, 11_000, min))
        assertEquals(5_000L, AppsWatching.positionAt(5_000, 1_000, 1f, false, 11_000, min))
        assertEquals(min, AppsWatching.positionAt(5_000, 1_000, 1f, true, 10 * min, min))
    }

    @Test fun `a few cards for each app, named, and only the apps turned on`() {
        val l = (1..9).map { seen("v$it", at = it.toLong()) } + seen("x", pkg = "org.videolan.vlc", at = 50) + seen("n", title = "", at = 60)
        val s = AppsWatching.shown(l, { it == tube }, 0)
        assertEquals(listOf("v9", "v8", "v7", "v6", "v5"), s.map { it.id })
        assertEquals("x", AppsWatching.shown(l, { true }, 0)[0].id)
        assertEquals(1, AppsWatching.shown(l, { it == tube }, 9).size)
    }

    @Test fun `songs aren't videos`() {
        assertTrue(AppsWatching.song("some.player", "The Hails", "", 4 * min)); assertTrue(AppsWatching.song("some.player", "", "An album", 60 * min))
        assertFalse(AppsWatching.song("some.player", "", "", 4 * min)); assertFalse(AppsWatching.song("some.player", "A studio", "", 90 * min))
        assertFalse(AppsWatching.song(tube, "Blender", "", 4 * min))       // a YouTube video's channel
    }

    @Test fun `every app is on until turned off`() {
        assertTrue(AppsWatching.isOn(emptyList(), tube)); assertTrue(AppsWatching.isOn(emptyList(), "some.player"))
        val c = AppsWatching.choose(AppsWatching.choose(emptyList(), tube, false), "org.videolan.vlc", true)
        assertFalse(AppsWatching.isOn(c, tube)); assertTrue(AppsWatching.isOn(c, "org.videolan.vlc"))
        assertEquals(listOf("org.videolan.vlc", tube), AppsWatching.choose(c, tube, true))
    }

    @Test fun `only a YouTube video's own id opens by link`() {
        assertEquals("aqz-KE-bpKQ", AppsWatching.videoId(tube, "aqz-KE-bpKQ"))
        assertNull(AppsWatching.videoId(tube, "a title")); assertNull(AppsWatching.videoId("org.videolan.vlc", "aqz-KE-bpKQ"))
    }
}
