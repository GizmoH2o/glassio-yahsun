package com.glasslauncher.tv.data

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The News page's headlines: BBC News's free feeds (RSS), read into stories with a picture. Nothing is sent but the
 * request for the feed; kept 10 minutes.
 */
object NewsFeed {
    data class Story(val title: String, val summary: String, val link: String, val picture: String, val time: Long, val source: String)

    /** Where the headlines come from (Settings › Look & motion › News source): its name in Settings, its name on the page, its rows. */
    data class Source(val key: String, val label: String, val name: String, val rows: List<Pair<String, String>>)

    private const val BBC = "https://feeds.bbci.co.uk/news/"
    private const val GUARDIAN = "https://www.theguardian.com/"

    val SOURCES = listOf(
        Source("bbc", "BBC News (UK)", "BBC News", listOf(
            "Top stories" to "${BBC}rss.xml", "World" to "${BBC}world/rss.xml", "UK" to "${BBC}uk/rss.xml",
            "Business" to "${BBC}business/rss.xml", "Technology" to "${BBC}technology/rss.xml",
            "Science" to "${BBC}science_and_environment/rss.xml", "Entertainment" to "${BBC}entertainment_and_arts/rss.xml",
            "Sport" to "https://feeds.bbci.co.uk/sport/rss.xml")),
        Source("bbc-world", "BBC News (World)", "BBC News", listOf(
            "Top stories" to "${BBC}rss.xml?edition=int", "World" to "${BBC}world/rss.xml?edition=int",
            "US & Canada" to "${BBC}world/us_and_canada/rss.xml?edition=int", "Business" to "${BBC}business/rss.xml?edition=int",
            "Technology" to "${BBC}technology/rss.xml?edition=int", "Science" to "${BBC}science_and_environment/rss.xml?edition=int",
            "Entertainment" to "${BBC}entertainment_and_arts/rss.xml?edition=int", "Sport" to "https://feeds.bbci.co.uk/sport/rss.xml?edition=int")),
        Source("guardian", "The Guardian (UK)", "The Guardian", listOf(
            "Top stories" to "${GUARDIAN}uk/rss", "World" to "${GUARDIAN}world/rss", "UK" to "${GUARDIAN}uk-news/rss",
            "Business" to "${GUARDIAN}uk/business/rss", "Technology" to "${GUARDIAN}uk/technology/rss", "Science" to "${GUARDIAN}science/rss",
            "Culture" to "${GUARDIAN}uk/culture/rss", "Sport" to "${GUARDIAN}uk/sport/rss")),
        Source("guardian-us", "The Guardian (US)", "The Guardian", listOf(
            "Top stories" to "${GUARDIAN}us/rss", "US" to "${GUARDIAN}us-news/rss", "World" to "${GUARDIAN}world/rss",
            "Business" to "${GUARDIAN}us/business/rss", "Technology" to "${GUARDIAN}us/technology/rss", "Science" to "${GUARDIAN}science/rss",
            "Culture" to "${GUARDIAN}us/culture/rss", "Sport" to "${GUARDIAN}us/sport/rss")),
    )

    /** The source for a key, BBC News (UK) for any other (the one before there was a choice). */
    fun source(key: String): Source = SOURCES.firstOrNull { it.key == key } ?: SOURCES[0]

    /** One row's stories (blocking; none when the feed can't be read). */
    fun row(http: Http, url: String, name: String): List<Story> =
        runCatching { parse(http.text(url, 10 * 60_000L), name).take(ROW_MAX) }.getOrDefault(emptyList())

    /** The most a row shows (The Guardian's front page has well over a hundred). */
    const val ROW_MAX = 40

    private val ITEM = Regex("""<item\b[^>]*>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
    private val THUMB = Regex("""<media:(?:thumbnail|content)\b[^>]*\burl="([^"]+)"[^>]*>""")
    private val WIDTH = Regex("""\bwidth="(\d+)"""")

    private fun tag(body: String, name: String): String {
        val m = Regex("""<$name\b[^>]*>(.*?)</$name>""", RegexOption.DOT_MATCHES_ALL).find(body) ?: return ""
        var v = m.groupValues[1].trim()
        if (v.startsWith("<![CDATA[")) v = v.removePrefix("<![CDATA[").substringBeforeLast("]]>")
        return unescape(v).replace(Regex("<[^>]+>"), "").trim()
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&apos;", "'").replace("&nbsp;", " ").replace("&amp;", "&")
        .replace(NUMBERED) { m ->
            val n = m.groupValues[1].let { if (it[0] == 'x' || it[0] == 'X') it.drop(1).toIntOrNull(16) else it.toIntOrNull() }
            if (n != null && n > 0 && Character.isValidCodePoint(n)) String(Character.toChars(n)) else m.value
        }
    private val NUMBERED = Regex("&#([xX][0-9a-fA-F]{1,6}|[0-9]{1,7});")

    /** The stories in a feed, in its order, each once (by its link). */
    fun parse(xml: String, source: String): List<Story> {
        val seen = HashSet<String>()
        val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
        return ITEM.findAll(xml).mapNotNull { m ->
            val b = m.groupValues[1]
            val title = tag(b, "title")
            val link = tag(b, "link")
            if (title.isEmpty() || !seen.add(link.ifEmpty { title })) return@mapNotNull null
            // The largest of the pictures given (The Guardian lists 140 and 460 wide).
            val pic = THUMB.findAll(b).maxByOrNull { WIDTH.find(it.value)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
                ?.groupValues?.get(1)?.let { unescape(it) }.orEmpty()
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
