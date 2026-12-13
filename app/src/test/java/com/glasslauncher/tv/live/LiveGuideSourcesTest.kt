package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayList
import java.util.Arrays

class LiveGuideSourcesTest {
    companion object {
        private fun three(): MutableList<LiveGuideSources.Link> {
            return ArrayList(Arrays.asList(LiveGuideSources.Link("https://a.com/a.xml", true),
                LiveGuideSources.Link("https://b.com/b.xml", false), LiveGuideSources.Link("https://c.com/c.xml", true)))
        }

        private fun urls(links: List<LiveGuideSources.Link>): String {
            val b = StringBuilder()
            for (l in links) b.append(l.url!![8])
            return b.toString()
        }
    }

    @Test
    fun siteIsTheHostOnly() {
        assertEquals("epg.example.com", LiveGuideSources.site("https://epg.example.com/guide.xml.gz"))
        assertEquals("epg.example.com", LiveGuideSources.site("http://user:secret@epg.example.com:8080/xmltv.php?password=x"))
        assertEquals("host.tv", LiveGuideSources.site("HTTPS://host.tv"))
    }

    @Test
    fun validNeedsHttp() {
        assertTrue(LiveGuideSources.valid("https://a.com/g.xml"))
        assertTrue(LiveGuideSources.valid("  HTTP://a.com/g.xml.gz "))
        assertFalse(LiveGuideSources.valid("ftp://a.com/g.xml"))
        assertFalse(LiveGuideSources.valid("https://"))
        assertFalse(LiveGuideSources.valid(null))
    }

    @Test
    fun readWriteRoundTrip() {
        val back = LiveGuideSources.read(LiveGuideSources.write(three()))
        assertEquals(3, back.size)
        assertEquals("abc", urls(back))
        assertTrue(back[0].on)
        assertFalse(back[1].on)
    }

    @Test
    fun readSkipsWhatIsNotALink() {
        assertEquals(0, LiveGuideSources.read("not json").size)
        val l = LiveGuideSources.read("[{\"u\":\"nope\"},{\"u\":\"https://x.com/g\"},5]")
        assertEquals(1, l.size)
        assertTrue(l[0].on)      // on unless said otherwise
    }

    @Test
    fun movedStaysWithinTheList() {
        assertEquals("bac", urls(LiveGuideSources.moved(three(), 1, -1)))
        assertEquals("acb", urls(LiveGuideSources.moved(three(), 1, 1)))
        assertEquals("abc", urls(LiveGuideSources.moved(three(), 0, -1)))
        assertEquals("abc", urls(LiveGuideSources.moved(three(), 2, 1)))
    }
}
