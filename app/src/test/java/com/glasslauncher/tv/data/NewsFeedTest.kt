package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The News page's headlines: BBC News's feeds read into stories. */
class NewsFeedTest {
    private val rss = """<?xml version="1.0" encoding="UTF-8"?>
<rss xmlns:media="http://search.yahoo.com/mrss/" version="2.0"><channel><title><![CDATA[BBC News]]></title>
<item><title><![CDATA[Storm brings snow &amp; ice to the north]]></title>
<description><![CDATA[Travel is hit as up to 20cm of snow falls.]]></description>
<link>https://www.bbc.co.uk/news/articles/abc123</link>
<pubDate>Fri, 04 Dec 2026 21:30:00 GMT</pubDate>
<media:thumbnail width="240" height="135" url="https://ichef.bbci.co.uk/ace/standard/240/cpsprodpb/1234/live/pic.jpg"/></item>
<item><title>No picture here</title><description>Short.</description><link>https://www.bbc.co.uk/news/x</link>
<pubDate>Fri, 04 Dec 2026 20:00:00 GMT</pubDate></item>
<item><title>Same story again</title><link>https://www.bbc.co.uk/news/articles/abc123</link></item>
</channel></rss>"""

    @Test fun readsStories() {
        val l = NewsFeed.parse(rss, "BBC News")
        assertEquals(2, l.size)
        val a = l[0]
        assertEquals("Storm brings snow & ice to the north", a.title)
        assertEquals("Travel is hit as up to 20cm of snow falls.", a.summary)
        assertEquals("https://www.bbc.co.uk/news/articles/abc123", a.link)
        assertEquals("BBC News", a.source)
        assertEquals(1796419800000L, a.time)
        assertEquals("", l[1].picture)
    }

    /** BBC's 240-pixel thumbnails, asked for at a size fit for a TV. */
    @Test fun biggerPicture() {
        assertEquals("https://ichef.bbci.co.uk/ace/standard/800/cpsprodpb/1234/live/pic.jpg", NewsFeed.parse(rss, "BBC News")[0].picture)
    }

    @Test fun ago() {
        val now = 1796419800000L
        assertEquals("Just now", NewsFeed.ago(now - 30_000, now))
        assertEquals("25 min ago", NewsFeed.ago(now - 25 * 60_000, now))
        assertEquals("3 h ago", NewsFeed.ago(now - 3 * 3600_000, now))
        assertEquals("", NewsFeed.ago(0, now))
    }

    @Test fun brokenFeedIsEmpty() = assertTrue(NewsFeed.parse("<html>nope", "x").isEmpty())
}
