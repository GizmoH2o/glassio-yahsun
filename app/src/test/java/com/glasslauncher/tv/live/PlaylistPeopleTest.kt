package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A playlist put aside and brought back: each profile's favorites and History stay with that profile and that playlist. */
class PlaylistPeopleTest {
    @get:Rule val tmp = TemporaryFolder()
    private val fav = "live-favorites.json"
    private fun File.put(t: String) { parentFile!!.mkdirs(); writeText(t) }

    @Test fun `each profile gets its own back, whoever is watching by then`() {
        val files = tmp.newFolder("files"); val one = tmp.newFolder("one")
        File(files, fav).put("ann"); File(files, "profiles/ben/$fav").put("ben"); File(files, "profiles/ben/live-theme.txt").put("look")
        LivePlaylists.peopleAside(files, one, "ann", false)
        assertFalse(File(files, fav).exists()); assertFalse(File(files, "profiles/ben/$fav").exists())
        assertEquals("look", File(files, "profiles/ben/live-theme.txt").readText())      // the look isn't the playlist's
        LivePlaylists.peopleBack(files, one, "ben", setOf("ann", "ben"))      // Ben took over on the other playlist
        assertEquals("ben", File(files, fav).readText())
        assertEquals("ann", File(files, "profiles/ann/$fav").readText())
        assertFalse(File(one, "profiles").exists())
    }

    @Test fun `a profile taken out meanwhile doesn't come back`() {
        val files = tmp.newFolder("files"); val one = tmp.newFolder("one")
        File(files, fav).put("ann"); File(files, "profiles/ben/$fav").put("ben")
        LivePlaylists.peopleAside(files, one, "ann", false)
        LivePlaylists.peopleBack(files, one, "ann", setOf("ann"))
        assertEquals("ann", File(files, fav).readText()); assertFalse(File(files, "profiles/ben").resolve(fav).exists())
    }

    @Test fun `cut short and finished later, what was put aside first stays`() {
        val files = tmp.newFolder("files"); val one = tmp.newFolder("one")
        File(one, "profiles/ann/$fav").put("ann"); File(files, fav).put("made since")
        LivePlaylists.peopleAside(files, one, "ann", true)
        LivePlaylists.peopleBack(files, one, "ann", setOf("ann"))
        assertEquals("ann", File(files, fav).readText())
    }

    @Test fun `one account is the same playlist on every TV, another isn't`() {
        assertEquals(LiveSyncStores.tag("http://Example.com:8080", "me"), LiveSyncStores.tag("https://example.com", "me"))
        assertNotEquals(LiveSyncStores.tag("http://example.com", "me"), LiveSyncStores.tag("http://example.com", "you"))
        assertNotEquals(LiveSyncStores.tag("http://example.com/a.m3u", "M3U"), LiveSyncStores.tag("http://example.com/b.m3u", "M3U"))
    }
}
