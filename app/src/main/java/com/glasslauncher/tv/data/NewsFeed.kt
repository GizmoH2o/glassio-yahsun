package com.glasslauncher.tv.data

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The News page's headlines: BBC News's free feeds (RSS), read into stories with a picture. Nothing is sent but the
 * request for the feed; kept 10 minutes.
 */
object NewsFeed {
    data class Story(val title: String, val summary: String, val link: String, val picture: String, val time: Long, val source: String)

    /** The rows: their name and feed. */
    val ROWS = listOf(
        "Top stories" to "https://feeds.bbci.co.uk/news/rss.xml",
        "World" to "https://feeds.bbci.co.uk/news/world/rss.xml",
        "UK" to "https://feeds.bbci.co.uk/news/uk/rss.xml",
        "Business" to "https://feeds.bbci.co.uk/news/business/rss.xml",
        "Technology" to "https://feeds.bbci.co.uk/news/technology/rss.xml",
        "Science" to "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml",
        "Entertainment" to "https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml",
        "Sport" to "https://feeds.bbci.co.uk/sport/rss.xml",
    )

    /** One row's stories (blocking; none when the feed can't be read). */
    fun row(http: Http, url: String): List<Story> = runCatching { parse(http.text(url, 10 * 60_000L), "BBC News") }.getOrDefault(emptyList())

    private val ITEM = Regex("""<item\b[^>]*>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
    private val THUMB = Regex("""<media:(?:thumbnail|content)\b[^>]*\burl="([^"]+)"""")

    private fun tag(body: String, name: String): String {
        val m = Regex("""<$name\b[^>]*>(.*?)</$name>""", RegexOption.DOT_MATCHES_ALL).find(body) ?: return ""
        var v = m.groupValues[1].trim()
        if (v.startsWith("<![CDATA[")) v = v.removePrefix("<![CDATA[").substringBeforeLast("]]>")
        return unescape(v).replace(Regex("<[^>]+>"), "").trim()
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&apos;", "'").replace("&amp;", "&")

    /** The stories in a feed, in its order, each once (by its link). */
    fun parse(xml: String, source: String): List<Story> {
        val seen = HashSet<String>()
        val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
        return ITEM.findAll(xml).mapNotNull { m ->
            val b = m.groupValues[1]
            val title = tag(b, "title")
            val link = tag(b, "link")
            if (title.isEmpty() || !seen.add(link.ifEmpty { title })) return@mapNotNull null
            val pic = THUMB.find(b)?.groupValues?.get(1)?.let { unescape(it) }.orEmpty()
            val time = tag(b, "pubDate").let { d -> if (d.isEmpty()) 0L else runCatching { date.parse(d)?.time ?: 0L }.getOrDefault(0L) }
            Story(title, tag(b, "description"), link, bigger(pic), time, source)
        }.toList()
    }

    /** BBC's pictures come 240 wide in the feed; the same picture at 800, for a TV. */
    private fun bigger(url: String) = url.replace(Regex("""(ichef\.bbci\.co\.uk/(?:ace/standard|news))/\d{2,4}/"""), "\$1/800/")

    /** "Just now", "25 min ago", "3 h ago", "2 d ago"; "" when not known. */
    fun ago(t: Long, now: Long): String {
        if (t <= 0) return ""
        val m = (now - t) / 60_000
        return when {
            m < 1 -> "Just now"
            m < 60 -> "$m min ago"
            m < 48 * 60 -> "${m / 60} h ago"
            else -> "${m / 1440} d ago"
        }
    }
}
