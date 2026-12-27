package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.Moods

/*
 * Search's words: what's asked for in them, which results come first. All pure, apart from the
 * recent searches at the end.
 */

/** The one shown big: the title with exactly that name, else the first that starts with the words, else the first found; of a film and a series with the same name, the better rated. */
internal fun topTitle(q: String, titles: List<HeroItem>): HeroItem? = rivals(q, titles).let { r ->
    if (r.size < 2 || r.any { it.rating.toFloatOrNull() == null }) r.firstOrNull() else r.maxByOrNull { it.rating.toFloat() }
}

/** The ones it could be: the best match by its name and, where one has that very name too, the first of the other kind (Severance: the film and the series). */
internal fun rivals(q: String, titles: List<HeroItem>): List<HeroItem> {
    val t = q.trim()
    val best = titles.firstOrNull { it.name.equals(t, true) } ?: titles.firstOrNull { it.name.startsWith(t, true) }
        ?: closestName(t, titles.map { it.name })?.let { n -> titles.firstOrNull { it.name.equals(n, true) } }      // a slip in it ("snowfalll")
        ?: titles.firstOrNull() ?: return emptyList()
    return listOfNotNull(best, titles.firstOrNull { it.name.equals(best.name, true) && it.type != best.type })
}

/** The names among [names] that [q] could be the start of (of the name, else of a word in it), [max] at most, none twice. Pure. */
internal fun namesFrom(q: String, names: List<String>, max: Int = 6): List<String> {
    val t = q.trim()
    if (t.isEmpty()) return emptyList()
    val fit = names.filter { it.length <= 32 && !it.equals(t, true) }.distinctBy { it.lowercase() }
    val (starts, others) = fit.filter { startsWord(t, it) }.partition { it.startsWith(t, true) }
    return (starts + others).take(max)
}

/** Whether a word of [name] starts with [q] ("de": Dexter, Rio de Janeiro; not Ryders). Pure. */
internal fun startsWord(q: String, name: String): Boolean = q.trim().let { t -> name.startsWith(t, true) || name.contains(" $t", true) }

/** A few of each kind: the first of every group, then the second ones, [max] at most. */
internal fun <T> mixed(groups: List<List<T>>, max: Int): List<T> {
    val out = ArrayList<T>()
    var i = 0
    while (out.size < max && groups.any { i < it.size }) {
        for (g in groups) if (out.size < max) g.getOrNull(i)?.let { out += it }
        i++
    }
    return out
}

/** Whether a channel is what's meant: its number, or its name as it starts. */
internal fun meansChannel(q: String, number: Int, name: String): Boolean {
    val t = q.trim()
    return if (t.isNotEmpty() && t.all { it.isDigit() }) number.toString() == t else t.length >= 3 && name.startsWith(t, true)
}

/** How far a show is, 0..100, and the minutes it has left; null when it isn't on at [now]. */
internal fun onNowLine(start: Long, end: Long, now: Long): Pair<Int, Int>? =
    if (start <= 0 || start > now || end <= now) null
    else (((now - start) * 100 / (end - start)).toInt().coerceIn(1, 100)) to (((end - now) + 59_999) / 60_000).toInt()

/** "1 hr 34 min", "45 min"; "" for nothing. */
internal fun lasted(ms: Long): String {
    val m = (ms / 60_000).toInt()
    return when {
        m <= 0 -> ""
        m < 60 -> "$m min"
        m % 60 == 0 -> "${m / 60} hr"
        else -> "${m / 60} hr ${m % 60} min"
    }
}

/** "something like Severance", "similar to Heat", "like Dark": the title asked about; null for any other search. Pure. */
internal fun likeTarget(q: String): String? =
    Regex("^(?:something |anything |a film |a movie |a show |a series |shows |movies |films |series )?(?:like|similar to) (.+)$", RegexOption.IGNORE_CASE)
        .find(q.trim())?.groupValues?.get(1)?.trim()?.trimEnd('?', '.', '!')?.takeIf { it.length >= 2 }

/** A voice command: a page to open (requestSettings' code), something for Live TV, a title to play, a mood or a length. */
sealed class VoiceCommand {
    class Page(val code: Int) : VoiceCommand()
    object Channel : VoiceCommand()
    class Play(val title: String) : VoiceCommand()
    /** "Watch Sky Sports Main Event UK", "I want to watch Severance": a channel by that name, else a title. */
    class Watch(val name: String) : VoiceCommand()
    /** "Films under 2 hours", "something scary": [mood] null for any, [minutes] 0 for any length. */
    class Fits(val mood: Moods.Mood?, val minutes: Int) : VoiceCommand()
}

/** What was said, as a command; null for words to search for. Pure. */
internal fun voiceCommand(said: String): VoiceCommand? {
    val t = said.trim().trimEnd('.', '?', '!').lowercase().removePrefix("please ").removePrefix("go to ").removePrefix("open ").removePrefix("show ").trim()
    return when {
        t == "my list" || t == "my library" -> VoiceCommand.Page(101)
        t == "live tv" || t == "the guide" || t == "tv guide" -> VoiceCommand.Page(102)
        t == "settings" -> VoiceCommand.Page(0)
        Regex("""^(channel|watch channel)\s+\d{1,5}$""").matches(t) -> VoiceCommand.Channel
        // "Put the football on", "put on the Arsenal game": Live TV finds it in its guide.
        Regex("""^put (on .{2,}|.{2,} on)$""").matches(t) -> VoiceCommand.Channel
        t.startsWith("play ") && t.length > 6 -> VoiceCommand.Play(said.trim().substringAfter(' ').trim())
        else -> fitsAsked(t) ?: com.glasslauncher.tv.live.LiveVoice.watched(said)?.let { w -> fitsAsked(w) ?: VoiceCommand.Watch(w) }
    }
}

private val KINDS = "(?:something|anything|a film|a movie|films?|movies?|shows?|series)"
private val FITS = Regex("^(?:(.+?) )?$KINDS(?: (.+?))??(?: (?:under|shorter than|less than) (.+))?$")

/** "films under 2 hours", "something scary", "scary films under an hour"; null when no mood or length is named. */
private fun fitsAsked(t: String): VoiceCommand.Fits? {
    val m = FITS.find(t) ?: return null
    val (before, after, long) = m.destructured
    val named = listOf(before, after).map { it.removePrefix("a ").trim() }.filter { it.isNotBlank() }
    val mood = named.firstNotNullOfOrNull { w -> Moods.ALL.firstOrNull { it.label.equals(w, true) || it.label.replace('-', ' ').equals(w, true) } }
    // Words that name no mood ("films with Brad Pitt"): a search, not this.
    if (named.isNotEmpty() && mood == null) return null
    val minutes = if (long.isBlank()) 0 else spokenMinutes(long) ?: return null
    return if (mood == null && minutes == 0) null else VoiceCommand.Fits(mood, minutes)
}

/** "2 hours", "an hour", "ninety minutes" said as "90 minutes", as the nearest length offered that holds it. */
private fun spokenMinutes(w: String): Int? {
    val n = when (val first = w.substringBefore(' ')) { "an", "a", "one" -> 1; "two" -> 2; "half" -> return 30; "thirty" -> 30; else -> first.toIntOrNull() } ?: return null
    val mins = if (w.contains("hour")) n * 60 else if (w.contains("min")) n else return null
    return Moods.TIMES.map { it.first }.firstOrNull { it >= mins }
}

/** The name closest to [q] (a few letters off, as a slip of the keys), or null when none is near enough. Pure. */
internal fun closestName(q: String, names: List<String>): String? {
    val t = q.lowercase()
    var best: String? = null
    var bestD = Int.MAX_VALUE
    for (n in names.distinct()) {
        val m = n.lowercase()
        if (m == t || m.length < 3) continue
        val d = editDistance(t, if (m.length > t.length + 3) m.take(t.length) else m)
        if (d < bestD) { bestD = d; best = n }
    }
    return best.takeIf { bestD in 1..maxOf(1, t.length / 4) }
}

/** The same, then one word of a name ("haldne" → "halden", of Last Train to Halden). */
internal fun closestWord(q: String, names: List<String>): String? {
    closestName(q, names)?.let { return it }
    if (q.trim().contains(' ')) return null
    val words = names.flatMap { it.lowercase().split(' ', ':', ',', '-') }.map { it.trim('.', '!', '?', '(', ')', '\'') }.filter { it.length >= 4 && kotlin.math.abs(it.length - q.length) <= 1 }
    return closestName(q, words)
}

/** Letters to change, add, drop or swap with the next one: swapped letters are the commonest slip, and count once. */
private fun editDistance(a: String, b: String): Int {
    val d = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) d[i][0] = i
    for (j in 0..b.length) d[0][j] = j
    for (i in 1..a.length) for (j in 1..b.length) {
        val same = if (a[i - 1] == b[j - 1]) 0 else 1
        d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + same)
        if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
    }
    return d[a.length][b.length]
}

/** What was searched lately (Search's empty page), newest first, eight at most. */
object RecentSearches {
    private fun sp(c: android.content.Context) = c.getSharedPreferences("glass_search", android.content.Context.MODE_PRIVATE)
    fun all(c: android.content.Context): List<String> = sp(c).getString("recent", "").orEmpty().split('\n').filter { it.isNotBlank() }
    fun add(c: android.content.Context, q: String) {
        val t = q.trim()
        if (t.length < 2) return
        sp(c).edit().putString("recent", (listOf(t) + all(c).filterNot { it.equals(t, true) }).take(8).joinToString("\n")).apply()
    }
    fun clear(c: android.content.Context) = sp(c).edit().remove("recent").apply()
    fun remove(c: android.content.Context, q: String) = sp(c).edit().putString("recent", all(c).filterNot { it.equals(q, true) }.joinToString("\n")).apply()
}
