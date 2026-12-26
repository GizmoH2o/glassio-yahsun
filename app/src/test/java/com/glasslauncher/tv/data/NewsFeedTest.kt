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

    @Test fun numberedLetters() {
        val l = NewsFeed.parse(rss.replace("No picture here", "Britain&#8217;s caf&#xE9;s &amp;#8211;&nbsp;open &#99999999;"), "x")
        assertEquals("Britain\u2019s caf\u00e9s \u2013 open &#99999999;", l[1].title)
    }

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

    /** A feed with the picture in two sizes (The Guardian's): the larger one. */
    @Test fun theLargerPicture() {
        val xml = """<rss><channel><item><title>Idris Elba on ageing</title><link>https://g/1</link>
<description>&lt;p&gt;He talks about it.&lt;/p&gt;</description>
<media:content width="140" url="https://i.guim.co.uk/a.jpg?width=140&amp;s=1"/>
<media:content width="460" url="https://i.guim.co.uk/a.jpg?width=460&amp;s=2"/></item></channel></rss>"""
        val st = NewsFeed.parse(xml, "The Guardian")[0]
        assertEquals("https://i.guim.co.uk/a.jpg?width=460&s=2", st.picture)
        assertEquals("He talks about it.", st.summary)
    }

    /** The sources in Settings: BBC News first (the one before there was a choice), each with its rows. */
    @Test fun sources() {
        assertEquals("bbc", NewsFeed.source("").key)
        assertEquals("BBC News", NewsFeed.source("bbc-world").name)
        assertEquals("The Guardian", NewsFeed.source("guardian-us").name)
        assertTrue(NewsFeed.source("bbc-world").rows.all { it.second.contains("edition=int") || it.second.contains("bbc") })
        assertEquals("Top stories", NewsFeed.source("guardian").rows.first().first)
    }
}
