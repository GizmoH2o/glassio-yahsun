package com.glasslauncher.tv.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.glasslauncher.tv.GlassApp

/**
 * What the video apps themselves say you're watching: Android's Watch Next list, which any of them may add to (VLC,
 * AIOStreams…), and Stremio's own "Continue Watching" row. Reading other apps' entries takes the TV listings right, which
 * Android lets the TV's debugging connection give (LocalShell); without it an app sees only its own.
 * [AppsWatching] makes the cards of it. An entry's link can hold a server's token: it's never written down or logged.
 */
object AppLists {
    private const val RIGHT = "android.permission.READ_TV_LISTINGS"
    const val STREMIO = "com.stremio.one"

    /** One entry. [at]: when it was watched, 0 when the app doesn't say. [progress]: 0..1, -1 when it doesn't say. */
    data class Entry(
        val pkg: String, val id: String, val title: String, val episodeTitle: String, val season: Int, val episode: Int,
        val art: String, val link: String, val progress: Float, val at: Long, val next: Boolean,
    ) {
        val key get() = "$pkg|$id"
        val sub get() = if (episode > 0) "S${season.coerceAtLeast(1)} · E$episode" else ""
        /** Watched further, it's another state: a card taken out comes back. */
        val state get() = "$at/${(progress * 1000).toInt()}/$season/$episode"
        val imdb get() = imdbOf(pkg, id, season, episode)
    }

    // MARK: - Pure

    /** The title's IMDb id when the entry's own id tells it: "tt123" itself, or AIOStreams' (checked against the episode it says). */
    fun imdbOf(pkg: String, id: String, season: Int, episode: Int): String {
        Regex("^tt\\d{5,}").find(id)?.let { return it.value }
        if ("aiostreams" !in pkg || id.length != 32 || !id.startsWith("a1") || id[3] != '1') return ""
        val n = id.substring(6, 18).toLongOrNull(16) ?: return ""
        val s = id.substring(18, 22).toIntOrNull(16) ?: return ""
        val e = id.substring(22, 26).toIntOrNull(16) ?: return ""
        val same = if (episode > 0) s == season && e == episode else s == 0xffff && e == 0xffff
        return if (same && n in 1..9_999_999_999L) "tt" + n.toString().padStart(7, '0') else ""
    }

    private fun plain(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
    private fun episode(i: HeroItem) = HomeShelf.episodeOf(i.sub)

    /** The same title, whichever apps the two cards came from: by its IMDb id when both have one, else by its name. */
    fun same(a: HeroItem, b: HeroItem): Boolean =
        if (a.id.startsWith("tt") && b.id.startsWith("tt")) a.id == b.id
        else plain(a.name).let { it.isNotEmpty() && it == plain(b.name) } && (episode(a) == null) == (episode(b) == null)

    /** [app] got further than [mine], and later (accounts pass a place on to each other a little late). */
    private fun further(app: HeroItem, mine: HeroItem): Boolean {
        if (app.watchedAt <= mine.watchedAt + 10 * 60_000L) return false
        val a = episode(app); val m = episode(mine)
        if (a != m && a != null && m != null) return a.first > m.first || a.first == m.first && a.second > m.second
        return app.progress > mine.progress + 0.02f
    }

    /** One card for each title: the account's, unless the app's own list got further since; nothing [finished] elsewhere since. */
    fun joined(accounts: List<HeroItem>, apps: List<HeroItem>, finished: List<Finished>): List<HeroItem> {
        if (apps.isEmpty()) return accounts
        val fresh = apps.filterNot { a ->
            val e = episode(a) ?: return@filterNot false
            finished.any { f -> f.imdb == a.id && (f.season > e.first || f.season == e.first && f.episode >= e.second) && f.at + 10 * 60_000L >= a.watchedAt }
        }
        val better = fresh.filter { a -> accounts.filter { same(a, it) }.all { further(a, it) } }
        // (The same title in two apps: the one watched last.)
        val one = better.filterNot { a -> better.any { it !== a && it.source != a.source && same(a, it) && (it.watchedAt > a.watchedAt || it.watchedAt == a.watchedAt && it.key < a.key) } }
        return accounts.filterNot { m -> one.any { same(it, m) } } + one
    }

    /**
     * When each of a list's entries was watched, for an app that doesn't say (Stremio's row, the last watched first): when
     * it was first seen in that state at the front. One new or changed further along was watched before the one ahead of
     * it (Stremio, opened, brings its row up to date by itself: that isn't watching). The first time, a day apart in the
     * app's own order: how long ago it really was isn't known. One gone for now (the row being written anew) keeps its own.
     * [seen]: "key" to "state|time", as this returned it last.
     */
    fun timed(list: List<Entry>, seen: Map<String, String>, now: Long): Pair<List<Entry>, Map<String, String>> {
        val first = seen.isEmpty()
        var ahead = now + 1
        val out = list.mapIndexed { i, e ->
            val old = seen[e.key]
            val at = old?.takeIf { it.substringBeforeLast('|') == e.state }?.substringAfterLast('|')?.toLongOrNull()
                ?: if (first) now - (i + 1) * 24 * 3600_000L else ahead - 1
            ahead = minOf(ahead, at)
            e.copy(at = at) to "${e.state}|$at"
        }
        val gone = seen.filterKeys { k -> list.none { it.key == k } }.entries.sortedByDescending { it.value.substringAfterLast('|').toLongOrNull() ?: 0 }.take(30)
        return out.map { it.first } to gone.associate { it.key to it.value } + out.associate { it.first.key to it.second }
    }

    // MARK: - Reading

    fun allowed(c: Context) = c.checkSelfPermission(RIGHT) == PackageManager.PERMISSION_GRANTED

    /** Takes the right over the TV's debugging connection. Blocking. */
    fun grant(c: Context): Boolean {
        if (!allowed(c)) LocalShell.run(c, "pm grant ${c.packageName} $RIGHT")
        return allowed(c)
    }

    private val WATCH_NEXT: Uri get() = Uri.parse("content://android.media.tv/watch_next_program")
    private val ROWS: Uri get() = Uri.parse("content://android.media.tv/channel")
    private val PROGRAMS: Uri get() = Uri.parse("content://android.media.tv/preview_program")

    /** Every app's Watch Next entries, of the apps [wanted]; null when they can't be read now. Blocking. */
    fun watchNext(c: Context, wanted: (String) -> Boolean): List<Entry>? =
        if (!allowed(c)) null else runCatching { entries(c, WATCH_NEXT) { pkg, _ -> wanted(pkg) } }.getOrElse { Glog.w("Apps' lists: ${it.javaClass.simpleName}"); null }

    /** Stremio's own Continue Watching row, in its order. Blocking. */
    fun stremio(c: Context): List<Entry>? = if (!allowed(c)) null else runCatching {
        val rows = HashSet<Long>()
        c.contentResolver.query(ROWS, arrayOf("_id", "package_name", "display_name"), null, null, null)?.use { q ->
            while (q.moveToNext()) if (q.getString(1) == STREMIO && q.getString(2).orEmpty().trim().equals("Continue Watching", true)) rows += q.getLong(0)
        }
        if (rows.isEmpty()) emptyList() else entries(c, PROGRAMS) { pkg, row -> pkg == STREMIO && row in rows }
    }.getOrElse { Glog.w("Stremio's row: ${it.javaClass.simpleName}"); null }

    private const val VLC = "org.videolan.vlc"

    /** What opens an entry. VLC's link for a stream names none ("contentId=0", which opens nothing): its address does. */
    fun linkOf(pkg: String, link: String, content: String): String =
        if (pkg == VLC && link.endsWith("contentId=0") && Regex("^(https?|rtsp|rtmp|smb|file)://.+").matches(content)) content else link

    /** An id for an entry without one (ids are written down, links aren't). */
    private fun short(s: String) = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(10).joinToString("") { "%02x".format(it) }

    private fun entries(c: Context, from: Uri, take: (String, Long) -> Boolean): List<Entry> {
        val out = ArrayList<Entry>()
        c.contentResolver.query(from, null, null, null, null)?.use { q ->
            val at = HashMap<String, Int>()
            fun col(n: String) = at.getOrPut(n) { q.getColumnIndex(n) }
            fun text(n: String) = col(n).let { if (it < 0 || q.isNull(it)) "" else runCatching { q.getString(it) }.getOrNull().orEmpty().trim() }
            fun long(n: String) = text(n).toLongOrNull() ?: 0L
            while (q.moveToNext()) {
                val pkg = text("package_name")
                if (!take(pkg, long("channel_id")) || text("browsable") == "0") continue
                val type = long("watch_next_type")
                val title = text("title"); val link = linkOf(pkg, text("intent_uri"), text("content_id"))
                if (type == 3L || title.isEmpty() || link.isEmpty()) continue       // (3: only on a watchlist)
                val length = long("duration_millis"); val place = long("last_playback_position_millis")
                if (length > 0 && place > 0 && AppsWatching.done(place, length)) continue
                val poster = text("poster_art_uri"); val thumb = text("thumbnail_uri")
                // (Shapes 0 to 2 are wide; a tall poster gives way to the wide picture beside it.)
                val art = if (long("poster_art_aspect_ratio") in 0L..2L && poster.isNotEmpty()) poster else thumb.ifEmpty { poster }
                out += Entry(
                    pkg, text("internal_provider_id").ifEmpty { short("$link|$title") }, title, text("episode_title"),
                    long("season_display_number").toInt(), long("episode_display_number").toInt(), art, link,
                    if (length > 0 && place > 0) (place.toFloat() / length).coerceIn(0f, 1f) else -1f,
                    long("last_engagement_time_utc_millis"), type == 1L || type == 2L,
                )
            }
        }
        return out
    }

    /** An entry's link, kept to its own app: another app wrote it, so it opens nothing else and hands on no rights. */
    fun intent(pkg: String, link: String): Intent? = runCatching {
        val i = Intent.parseUri(link, Intent.URI_INTENT_SCHEME)
        if (i.component != null && i.component?.packageName != pkg) return null
        i.selector = null
        i.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        if (pkg == VLC && i.data != null && i.scheme != "vlclauncher") i.setDataAndType(i.data, "video/*")
        i.setPackage(pkg)
    }.getOrNull()

    /** Kept across starts: the times given to Stremio's entries. */
    fun timedStremio(app: GlassApp, list: List<Entry>): List<Entry> {
        val sp = app.getSharedPreferences("apps_watching", Context.MODE_PRIVATE)
        val seen = sp.getStringSet("stremioSeen", emptySet()).orEmpty().associate { it.substringBefore('\t') to it.substringAfter('\t') }
        val (out, now) = timed(list, seen, System.currentTimeMillis())
        if (now != seen && list.isNotEmpty()) sp.edit().putStringSet("stremioSeen", now.map { "${it.key}\t${it.value}" }.toSet()).apply()
        return out
    }
}
