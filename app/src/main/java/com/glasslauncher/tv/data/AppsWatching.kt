package com.glasslauncher.tv.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.glasslauncher.tv.GlassApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Other video apps in Continue Watching: any that says what it plays (SmartTube, VLC…; a switch each in Settings › Continue Watching). Google TV lets
 * only its own launcher read what apps put in its row, so Glassio follows what an app says it is playing while it plays
 * (its media session, through [MusicListener]'s access, as [NowPlaying] does for music): the title, the picture, how far.
 * What's left partway becomes a card. SmartTube names the YouTube video, so OK opens that very one, and it carries on where
 * it was; another app is opened as it is. Nothing is kept of an app whose switch is off, but that it plays videos.
 */
object AppsWatching {
    // MARK: - Pure

    /** One video: [id] is the app's own for it (its title when it gives none); [by] the channel or the like. */
    data class Seen(
        val pkg: String, val id: String, val title: String, val by: String, val art: String,
        val duration: Long, val position: Long, val at: Long, val hidden: Boolean = false,
    ) { val key get() = "$pkg|$id" }

    /** The most cards one app gets (a row of YouTube videos would push everything else away), and the most kept. */
    const val PER_APP = 5
    private const val KEEP = 30
    /** Shorter than this (a clip, an advert), or longer (a live channel's length), isn't something to come back to. */
    private const val SHORTEST = 2 * 60_000L
    private const val LONGEST = 12 * 3600_000L
    /** Less than this watched is only a look. */
    private const val STARTED = 30_000L

    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

    /** Plays YouTube's videos, and opens one by its link where it was left. */
    fun youtube(pkg: String) = "smarttube" in pkg || "smartyoutubetv" in pkg
    fun videoId(pkg: String, id: String): String? = id.takeIf { youtube(pkg) && VIDEO_ID.matches(it) }

    private fun picture(id: String, size: String) = "https://i.ytimg.com/vi/$id/$size.jpg"

    /** Watched to the end, or as good as (the credits, the end cards). */
    fun done(position: Long, duration: Long) = position >= duration * 95 / 100 || duration - position < 20_000L

    /** [list] after [s] was seen, [playing] or stopped there; newest first. */
    fun note(list: List<Seen>, s: Seen, playing: Boolean): List<Seen> {
        if (s.id.isBlank() || s.duration < SHORTEST || s.duration > LONGEST) return list
        val old = list.firstOrNull { it.key == s.key }
        if (done(s.position, s.duration)) return if (old == null) list else list - old
        // (Opened again, an app says 0 for a moment, before it goes to where it was.)
        if (s.position < STARTED) return list
        // Taken out of the row, or no further than it was: not watched again just because the app is still there.
        if (!playing && old != null && (old.hidden || Math.abs(old.position - s.position) < 3_000L))
            return if (old.title.isBlank() && s.title.isNotBlank()) list.map { if (it === old) it.copy(title = s.title, by = s.by) else it } else list
        val new = s.copy(title = s.title.ifBlank { old?.title.orEmpty() }, by = s.by.ifBlank { old?.by.orEmpty() }, art = s.art.ifBlank { old?.art.orEmpty() })
        return (listOf(new) + list.filter { it.key != s.key }).sortedByDescending { it.at }.take(KEEP)
    }

    /** Where it is at [now]: what the app last said, moved on by itself while it plays. */
    fun positionAt(said: Long, saidAt: Long, speed: Float, playing: Boolean, now: Long, duration: Long): Long {
        val p = if (playing && saidAt > 0) said + ((now - saidAt) * (if (speed > 0f) speed else 1f)).toLong() else said
        return p.coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE)
    }

    /** What has cards: each app's newest [PER_APP], of the apps [on], since [since]; none without a name to show. */
    fun shown(list: List<Seen>, on: (String) -> Boolean, since: Long): List<Seen> =
        list.filter { !it.hidden && it.title.isNotBlank() && it.at >= since && on(it.pkg) }
            .groupBy { it.pkg }.values.flatMap { l -> l.sortedByDescending { it.at }.take(PER_APP) }.sortedByDescending { it.at }

    /** Whether [pkg]'s switch is on: any app's is, until it's turned off ("-pkg"). */
    fun isOn(chosen: List<String>, pkg: String) = "-$pkg" !in chosen

    /** A song, not a video: music apps say the same things of theirs. It has an album, or an artist and a song's length. */
    fun song(pkg: String, artist: String, album: String, duration: Long) =
        !youtube(pkg) && (album.isNotBlank() || artist.isNotBlank() && duration < SONG)
    private const val SONG = 12 * 60_000L
    fun choose(chosen: List<String>, pkg: String, on: Boolean) = chosen.filter { it != pkg && it != "-$pkg" } + if (on) pkg else "-$pkg"

    /** With their own way in, through their accounts or the log. */
    private fun ownWay(pkg: String) = "nuvio" in pkg || "stremio" in pkg || pkg == "app.onetube.tv" || pkg.startsWith("com.glassioyahsun") ||
        pkg.startsWith("com.glasslauncher") || pkg.startsWith("com.android.") || pkg in NowPlaying.MUSIC_APPS

    // MARK: - The cards

    const val PLATFORM = "app-video"
    private val _items = MutableStateFlow<List<HeroItem>>(emptyList())
    val items: StateFlow<List<HeroItem>> = _items
    fun isIt(item: HeroItem) = item.platform == PLATFORM

    @Volatile private var list: List<Seen> = emptyList()
    @Volatile private var loaded = false
    private fun file(c: Context) = File(c.filesDir, "apps-watching.json")
    private fun arts(c: Context) = File(c.filesDir, "apps-watching")
    private fun sp(c: Context) = c.getSharedPreferences("apps_watching", Context.MODE_PRIVATE)

    @Synchronized private fun load(c: Context) {
        if (loaded) return
        list = runCatching {
            val f = file(c)
            if (!f.exists()) emptyList() else JSONArray(f.readText()).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
                Seen(o.getString("pkg"), o.getString("id"), o.optString("title"), o.optString("by"), o.optString("art").takeIf { !it.endsWith("/hqdefault.jpg") }.orEmpty(),
                    o.optLong("duration"), o.optLong("position"), o.optLong("at"), o.optBoolean("hidden"))
            } } }
        }.getOrElse { Glog.w("Other apps' list", it); emptyList() }
        loaded = true
    }

    @Synchronized private fun change(c: Context, by: (List<Seen>) -> List<Seen>) {
        load(c)
        val now = by(list)
        if (now == list) return
        val gone = list.map { it.art }.toSet() - now.map { it.art }.toSet()
        list = now
        runCatching {
            val a = JSONArray()
            now.forEach { s -> a.put(JSONObject().put("pkg", s.pkg).put("id", s.id).put("title", s.title).put("by", s.by).put("art", s.art)
                .put("duration", s.duration).put("position", s.position).put("at", s.at).put("hidden", s.hidden)) }
            val tmp = File(file(c).path + ".tmp")
            tmp.writeText(a.toString()); tmp.renameTo(file(c))
        }.onFailure { Glog.w("Other apps' list", it) }
        val mine = arts(c).path
        gone.map { it.removePrefix("file://") }.filter { it.startsWith(mine) }.forEach { File(it).delete() }
    }

    /** The cards as they are now. Blocking (a video's name may be asked of YouTube): off the main thread. */
    fun refresh(ctx: Context) {
        val app = ctx.applicationContext as? GlassApp ?: return
        load(app)
        val st = app.settings
        for (s in list) if (s.title.isBlank() && !s.hidden && isOn(st.cwApps, s.pkg)) videoId(s.pkg, s.id)?.let { id ->
            // SmartTube gives no name for a video opened by its link.
            val o = runCatching { app.http.json("https://www.youtube.com/oembed?format=json&url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3D$id", 30L * 24 * 3600_000) }.getOrNull() ?: return@let
            change(app) { l -> l.map { if (it.key == s.key) it.copy(title = o.optString("title"), by = o.optString("author_name")) else it } }
        }
        for (s in list) if (s.art.isBlank() && !s.hidden && isOn(st.cwApps, s.pkg)) videoId(s.pkg, s.id)?.let { id ->
            // The wide picture; an old video has only a small one that's wide (the others have black bars above and below).
            val art = runCatching {
                val c = java.net.URL(picture(id, "hq720")).openConnection() as java.net.HttpURLConnection
                c.requestMethod = "HEAD"; c.connectTimeout = 5000; c.readTimeout = 5000
                try { when (c.responseCode) { 200 -> picture(id, "hq720"); 404 -> picture(id, "mqdefault"); else -> null } } finally { c.disconnect() }
            }.getOrNull() ?: return@let
            change(app) { l -> l.map { if (it.key == s.key) it.copy(art = art) else it } }
        }
        val since = if (st.cwDays > 0) System.currentTimeMillis() - st.cwDays * 24L * 3600_000 else 0L
        val cards = if (st.continueMode == "off") emptyList() else shown(list, { isOn(st.cwApps, it) && launch(app, it) != null }, since).map { s ->
            HeroItem(
                key = "app:${s.key}", id = s.id, type = PLATFORM, name = s.title, poster = "", background = s.art.ifBlank { videoId(s.pkg, s.id)?.let { picture(it, "mqdefault") }.orEmpty() }, logo = "", overview = "",
                rating = "", year = "", genres = emptyList(), platform = PLATFORM, progress = (s.position.toFloat() / s.duration).coerceIn(0f, 1f),
                sub = s.by, source = label(app, s.pkg), watchedAt = s.at,
            )
        }
        if (cards != _items.value) _items.value = cards
    }

    private fun seenOf(item: HeroItem) = list.firstOrNull { "app:${it.key}" == item.key }
    fun open(ctx: Context, item: HeroItem) {
        val s = seenOf(item) ?: return
        val video = videoId(s.pkg, s.id)?.let { Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$it")).setPackage(s.pkg) }
        val ok = video != null && runCatching { ctx.startActivity(video.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!ok) launch(ctx, s.pkg)?.let { i -> runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Glog.w("Couldn't open ${s.pkg}", it) } }
    }

    /** Out of the row, until it's watched again. */
    fun hide(ctx: Context, item: HeroItem) {
        _items.value = _items.value.filter { it.key != item.key }
        val app = ctx.applicationContext
        Thread({ change(app) { l -> l.map { if ("app:${it.key}" == item.key) it.copy(hidden = true) else it } } }, "glass-apps-hide").start()
    }

    /** Settings › Continue Watching › Clear the list. */
    fun clear(ctx: Context) {
        _items.value = emptyList()
        val app = ctx.applicationContext
        Thread({ change(app) { l -> l.map { it.copy(hidden = true) } } }, "glass-apps-hide").start()
    }

    private fun launch(c: Context, pkg: String): Intent? =
        c.packageManager.let { runCatching { it.getLeanbackLaunchIntentForPackage(pkg) ?: it.getLaunchIntentForPackage(pkg) }.getOrNull() }

    private fun label(c: Context, pkg: String): String =
        runCatching { c.packageManager.let { it.getApplicationLabel(it.getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg.substringAfterLast('.'))

    // MARK: - Which apps

    /** Known to say what they play; any other has its switch once it has played something. */
    private val KNOWN = listOf("com.google.android.youtube.tv", "org.videolan.vlc", "org.xbmc.kodi", "com.plexapp.android")

    /** The apps with a switch, SmartTube first: package and name. */
    fun apps(ctx: Context): List<Pair<String, String>> {
        val all = (ctx.applicationContext as? GlassApp)?.apps?.apps?.value.orEmpty().map { it.pkg }
        return (all.filter(::youtube) + KNOWN + sp(ctx).getStringSet("seen", emptySet()).orEmpty()).distinct()
            .filter { !ownWay(it) && launch(ctx, it) != null }.map { it to label(ctx, it) }
            .sortedWith(compareBy({ !youtube(it.first) }, { it.second.lowercase() }))
    }

    /** A switch turned. Blocking when on (Android's say to see what's playing). True when it can work. */
    fun turn(ctx: Context, pkg: String, on: Boolean): Boolean {
        val ok = !on || NowPlaying.grant(ctx)
        if (on) start(ctx)
        refresh(ctx)
        return ok
    }

    // MARK: - Following what plays

    private class Follow(val c: MediaController) {
        var info: Seen? = null
        var state: PlaybackState? = null
        lateinit var callback: MediaController.Callback
        lateinit var settle: Runnable
    }

    private val hand by lazy { Handler(HandlerThread("glass-apps-watch").apply { start() }.looper) }
    private val following = HashMap<android.media.session.MediaSession.Token, Follow>()     // (on [hand]'s thread only)
    private var msm: MediaSessionManager? = null
    private var ticking = false
    private fun listener(c: Context) = ComponentName(c, MusicListener::class.java)

    /** Follows the apps' sessions from now on (once Glassio may see them). Safe to call again. */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (!NowPlaying.hasAccess(app)) return
        hand.post {
            runCatching {
                if (msm == null) {
                    val m = app.getSystemService(MediaSessionManager::class.java) ?: return@runCatching
                    m.addOnActiveSessionsChangedListener({ look(app, it.orEmpty()) }, listener(app), hand)
                    msm = m
                }
                look(app, msm!!.getActiveSessions(listener(app)))
            }.onFailure { Glog.w("Other apps' playing", it) }
        }
    }

    private fun look(app: Context, sessions: List<MediaController>) {
        val here = sessions.filter { !ownWay(it.packageName) }
        val tokens = here.map { it.sessionToken }.toSet()
        for (t in following.keys - tokens) drop(app, t)
        for (c in here) if (c.sessionToken !in following) {
            val f = Follow(c)
            f.settle = Runnable { f.info = read(app, c); f.state = c.playbackState; record(app, f); tick(app) }
            // What it said until now is written down first: with the next video on, the old one's place would be gone. Then,
            // a moment later, what it says now (the name and the place don't change together).
            f.callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = changed()
                override fun onMetadataChanged(metadata: MediaMetadata?) = changed()
                override fun onSessionDestroyed() = drop(app, c.sessionToken)
                private fun changed() { record(app, f); f.info = null; hand.removeCallbacks(f.settle); hand.postDelayed(f.settle, 1500) }
            }
            following[c.sessionToken] = f
            c.registerCallback(f.callback, hand)
            f.settle.run()
        }
    }

    private fun drop(app: Context, t: android.media.session.MediaSession.Token) {
        val f = following.remove(t) ?: return
        record(app, f)
        hand.removeCallbacks(f.settle)
        runCatching { f.c.unregisterCallback(f.callback) }
    }

    /** Every 20 seconds while something plays: Glassio may be closed by the TV, or the app, without a word. */
    private fun tick(app: Context) {
        if (ticking || following.values.none { it.state?.state == PlaybackState.STATE_PLAYING }) return
        ticking = true
        hand.postDelayed({ ticking = false; following.values.toList().forEach { record(app, it) }; tick(app) }, 20_000)
    }

    /** What [c] is playing; null when it doesn't say, or its app's switch is off (it's only offered then). */
    private fun read(app: Context, c: MediaController): Seen? = runCatching {
        val m = c.metadata ?: return null
        fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> m.getString(k)?.trim()?.takeIf { it.isNotEmpty() } }.orEmpty()
        val title = text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE)
        val id = text(MediaMetadata.METADATA_KEY_MEDIA_ID).ifEmpty { title }
        val duration = m.getLong(MediaMetadata.METADATA_KEY_DURATION)
        if (id.isEmpty() || duration < SHORTEST || duration > LONGEST) return null
        val pkg = c.packageName
        if (song(pkg, text(MediaMetadata.METADATA_KEY_ARTIST), text(MediaMetadata.METADATA_KEY_ALBUM), duration)) return null
        val known = sp(app).getStringSet("seen", emptySet()).orEmpty()
        if (pkg !in known) sp(app).edit().putStringSet("seen", known + pkg).apply()
        if ((app as? GlassApp)?.settings?.let { isOn(it.cwApps, pkg) } != true) return null
        // (A YouTube video's picture is found by its id, in [refresh].)
        val art = videoId(pkg, id)?.let { "" }
            ?: text(MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI).takeIf { it.startsWith("http") }
            ?: (m.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON))?.let { keep(app, "$pkg|$id", it) }
        Seen(pkg, id, title, text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE), art.orEmpty(), duration, 0L, 0L)
    }.getOrNull()

    private fun keep(app: Context, key: String, b: Bitmap): String? = runCatching {
        val name = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(10).joinToString("") { "%02x".format(it) }
        val f = File(arts(app).apply { mkdirs() }, "$name.jpg")
        if (!f.exists()) f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        "file://${f.path}"
    }.getOrNull()

    private fun record(app: Context, f: Follow) {
        val s = f.info ?: return
        val st = f.state ?: return
        val playing = st.state == PlaybackState.STATE_PLAYING
        if (!playing && st.state != PlaybackState.STATE_PAUSED && st.state != PlaybackState.STATE_BUFFERING) return
        val at = positionAt(st.position, st.lastPositionUpdateTime, st.playbackSpeed, playing, SystemClock.elapsedRealtime(), s.duration)
        change(app) { note(it, s.copy(position = at, at = System.currentTimeMillis()), playing) }
    }
}
