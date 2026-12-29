package com.glasslauncher.tv.data

import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.live.VodOpen
import com.glasslauncher.tv.live.VodPlay
import com.glasslauncher.tv.live.VodSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Home's titles, played on demand from the IPTV provider. */
object VodCards {
    /** Last watched there: OK goes on there. */
    fun isIt(item: HeroItem) = item.source == VodSync.APP

    /** What to play of a title (a series: ready to choose an episode), or null when the provider hasn't it. Blocking. */
    fun find(app: GlassApp, item: HeroItem, details: TitleDetails = TitleDetails.load(app.http, item)): VodPlay? {
        val tmdb = details.tmdb.takeIf { it > 0 } ?: Regex("^tmdb:(\\d+)").find(item.id)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return VodOpen.find(app, !item.type.equals("movie", true), item.id.takeIf { it.matches(Regex("tt\\d+")) }.orEmpty(), tmdb, item.name,
            item.year.ifBlank { details.year }.take(4).toIntOrNull() ?: 0)
            ?.art(item.background.ifBlank { details.background }, item.logo.ifBlank { details.logo })
    }

    /** Play, wherever a title has one: where it was watched last, on demand (in [set], the collection it was opened from) or in the app for titles. */
    fun play(app: GlassApp, ctx: android.content.Context, item: HeroItem, set: VodSet? = null) {
        if (isIt(item)) resume(app, item, set) { NuvioLaunch.play(ctx, app.settings, app.http, item) }
        else NuvioLaunch.play(ctx, app.settings, app.http, item)
    }

    /** Goes on with it, at the card's episode; the provider hasn't it any more: [otherwise]. */
    fun resume(app: GlassApp, item: HeroItem, set: VodSet? = null, otherwise: () -> Unit) {
        app.scope.launch(Dispatchers.IO) {
            val v = runCatching { find(app, item) }.onFailure { Glog.w("On demand", it) }.getOrNull()
            val ep = HomeShelf.episodeOf(item.sub)
            withContext(Dispatchers.Main) {
                if (v == null) otherwise()
                else runCatching { VodOpen.play(app, if (ep != null && v.tv) v.at(ep.first, ep.second, item.episodeTitle) else v, set) }.onFailure { Glog.w("On demand", it); otherwise() }
            }
        }
    }
}
