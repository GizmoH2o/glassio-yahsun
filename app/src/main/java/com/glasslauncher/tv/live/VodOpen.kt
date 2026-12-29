package com.glasslauncher.tv.live

import android.content.Context
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** A title found in the provider's library, from More info and the guide. */
object VodOpen {
    /** What to play of that title, or null: the provider hasn't it, or it isn't sure. Background thread. */
    @JvmStatic
    fun find(c: Context, tv: Boolean, imdb: String, tmdb: Int, name: String, year: Int): VodPlay? {
        if (name.isBlank() || !VodCatalog.on(c)) return null
        val copies = VodCatalog.find(c, VodAsk(tv, tmdb, year, listOf(name)))
        return if (copies.isEmpty()) null else VodPlay(tv, imdb, tmdb, name, year, copies, pick = tv)
    }

    /** In a collection: `set` is the one it was opened from (else the player looks for the film's own series). A film plays; a series shows its episodes, at the one it's on; one of its episodes plays. The player asks the PIN itself. */
    @JvmStatic
    @JvmOverloads
    fun play(c: Context, p: VodPlay, set: VodSet? = null) = c.startActivity(VodPlayer.intent(c, p, set).also {
        if (c !is android.app.Activity) it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)      // Android refuses it otherwise
    })

    // MARK: - The guide's shows

    private val io = Executors.newSingleThreadExecutor()
    private val asked = object : LinkedHashMap<String, Future<VodPlay?>>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Future<VodPlay?>>): Boolean = size > 40
    }

    /** Looks the guide's show up (as OK goes down on it: ready by the time its menu is). */
    internal fun prepare(c: Context, p: Xtream.Program?): Future<VodPlay?>? {
        if (p == null || p.title.isEmpty() || !VodCatalog.on(c) || !VodCatalog.has(c)) return null
        val app = c.applicationContext
        val info = LiveTmdb.known(app, p.title)
        val e = LiveEpisode.of(app, p, false, null)
        val tv = info?.tv ?: (e != null)
        // A film nobody has told the year of could be any of its name's.
        if (info == null && !tv) return null
        val sure = tv && e != null && e.season >= 0 && e.episode > 0
        val key = Xtream.accountId(app) + p.title + (info?.id ?: 0) + if (sure) " ${e.season} ${e.episode}" else ""
        synchronized(asked) {
            return asked.getOrPut(key) {
                io.submit<VodPlay?> {
                    val v = find(app, tv, "", info?.id ?: 0, LiveArt.name(p.title), info?.year?.toIntOrNull() ?: 0)
                    val w = if (v != null && sure) v.at(e.season, e.episode, e.title) else v
                    if (info == null) w else w?.art(info.backdrop, info.logo)
                }
            }
        }
    }

    /** The same for one nothing is known about yet: TMDB is asked what it is first. */
    internal fun look(c: Context, p: Xtream.Program?) {
        if (p == null || p.title.isEmpty() || !VodCatalog.on(c) || !VodCatalog.has(c)) return
        val app = c.applicationContext
        if (LiveTmdb.of(app, p) { prepare(app, p) } != null) prepare(app, p)
    }

    /** The same without waiting: null while it's being looked for. */
    internal fun ready(c: Context, p: Xtream.Program?): VodPlay? = prepare(c, p)?.let { if (it.isDone) of(c, p) else null }

    /** What to play of it, when it's found (at most a blink's wait: a look in a file). */
    internal fun of(c: Context, p: Xtream.Program?): VodPlay? = try {
        prepare(c, p)?.get(400, TimeUnit.MILLISECONDS)
    } catch (e: TimeoutException) {
        null
    } catch (e: ExecutionException) {
        null
    }
}
