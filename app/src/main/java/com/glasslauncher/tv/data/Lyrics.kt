package com.glasslauncher.tv.data

import com.glasslauncher.tv.GlassApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

/**
 * A song's words, in time with it (Settings › Music › Lyrics, off until turned on). Found at LRCLIB (lrclib.net, free,
 * no account) by the song's name, artist and length: those three are all that is sent. (The idea: upstream Glassio 4.8.)
 */
object Lyrics {
    /** One line and when it starts (ms). */
    data class Line(val at: Long, val text: String)
    /** [synced] false: the words have no times, and are only shown. */
    data class Song(val lines: List<Line>, val synced: Boolean)

    /** The last song looked for: its [keyOf], and its words (null: none found). */
    val shown = MutableStateFlow<Pair<String, Song?>?>(null)
    fun keyOf(t: NowPlaying.Track) = "${t.title}|${t.artist}|${t.duration / 1000}"

    private const val KEEP = 30L * 24 * 3600_000L

    /** Looks for the words of [t] when they aren't the ones shown already. */
    suspend fun want(app: GlassApp, t: NowPlaying.Track) {
        val key = keyOf(t)
        if (shown.value?.first == key || t.title.isBlank() || t.artist.isBlank()) return
        val song = withContext(Dispatchers.IO) {
            fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
            val name = cleanTitle(t.title); val who = t.artist.substringBefore(" & ").substringBefore(", ").trim()
            val q = "track_name=${enc(name)}&artist_name=${enc(who)}"
            val exact = if (t.duration <= 0) null else runCatching { of(app.http.json("https://lrclib.net/api/get?$q&duration=${t.duration / 1000}", KEEP)) }.getOrNull()
            if (exact?.synced == true) exact
            else runCatching {
                val a = app.http.jsonArray("https://lrclib.net/api/search?$q", KEEP)
                pick((0 until a.length()).mapNotNull { a.optJSONObject(it) }, t.duration)
            }.onFailure { Glog.w("Lyrics", it) }.getOrNull() ?: exact
        }
        shown.value = key to song
    }

    /** "Song (Official Video)", "Song - Remastered 2011": the song's own name. */
    internal fun cleanTitle(s: String): String = s
        .replace(Regex("""\s*[(\[][^)\]]*(official|video|audio|lyric|remaster|visuali[sz]er|feat\.?|ft\.)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+-\s+(\d{4}\s+)?remaster(ed)?(\s+\d{4})?.*$""", RegexOption.IGNORE_CASE), "").trim().ifBlank { s }

    /** The best answer of a search: with times and of this song's length (within 3 s); without times, the nearest in length. */
    internal fun pick(all: List<JSONObject>, duration: Long): Song? {
        fun off(o: JSONObject) = if (duration <= 0) 0.0 else kotlin.math.abs(o.optDouble("duration", 0.0) - duration / 1000.0)
        val near = all.filter { !it.optBoolean("instrumental") }.sortedBy(::off)
        return near.firstNotNullOfOrNull { o -> of(o)?.takeIf { it.synced && off(o) <= 3 } }
            ?: near.firstNotNullOfOrNull { o -> of(o)?.takeIf { off(o) <= 10 }?.let { if (it.synced) Song(it.lines, false) else it } }
    }

    internal fun of(o: JSONObject): Song? {
        fun str(k: String) = if (o.isNull(k)) "" else o.optString(k)
        parse(str("syncedLyrics")).takeIf { it.isNotEmpty() }?.let { return Song(it, true) }
        val plain = str("plainLyrics").lines().map { it.trim() }.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }
        return if (plain.isEmpty()) null else Song(plain.map { Line(0, it) }, false)
    }

    private val TAG = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    /** The LRC format: "[01:02.34]words", more than one time for a line that comes again. */
    internal fun parse(lrc: String): List<Line> = lrc.lines().flatMap { l ->
        val text = TAG.replace(l, "").replace(Regex("""<\d+:\d+[.:]\d+>"""), "").trim()
        TAG.findAll(l).map { m ->
            val (min, sec, frac) = m.destructured
            Line(min.toLong() * 60_000 + sec.toLong() * 1000 + if (frac.isEmpty()) 0 else frac.padEnd(3, '0').toLong(), text)
        }.toList()
    }.sortedBy { it.at }

    /** The line being sung at [pos]: -1 before the first. */
    internal fun at(lines: List<Line>, pos: Long): Int = lines.indexOfLast { it.at <= pos }
}
