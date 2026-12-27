package com.glasslauncher.tv.ui

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.TitlePeople
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What Search looks up as you type, each list on its own as it comes: titles, people, and what Live TV has. */
@Stable
internal class SearchFinder(private val app: GlassApp, private val ctx: Context) {
    var titles by mutableStateOf(emptyList<HeroItem>()); private set
    var people by mutableStateOf(emptyList<TitlePeople.Person>()); private set
    var channels by mutableStateOf(emptyList<LiveHome.Airing>()); private set
    var shows by mutableStateOf(emptyList<LiveHome.Airing>()); private set
    /** Shows that are over but on catch-up: OK plays one from its start. */
    var catchup by mutableStateOf(emptyList<LiveHome.Airing>()); private set
    var recordings by mutableStateOf(emptyList<LiveHome.Airing>()); private set
    /** The words everything was last looked up for: until it's these, "Searching…", not "Nothing found". */
    var doneFor by mutableStateOf(""); private set

    /** [guide]: the TV guide and the recordings too. */
    suspend fun find(q: String, guide: Boolean) {
        if (q.length < 2) {
            titles = emptyList(); people = emptyList(); channels = emptyList(); shows = emptyList(); catchup = emptyList(); recordings = emptyList()
            doneFor = q
            return
        }
        delay(350)      // not at every key
        coroutineScope {
            launch { titles = withContext(Dispatchers.IO) { titlesFor(q) } }
            launch { people = if (q.length < 3) emptyList() else withContext(Dispatchers.IO) { app.recs.searchPeople(q) }.distinctBy { it.id } }
            launch { channels = live { LiveHome.findChannels(ctx, q, 12) }.distinctBy { it.channel } }
            launch { shows = if (!guide) emptyList() else live { LiveHome.findShows(ctx, q, 30) } }
            launch { catchup = if (!guide) emptyList() else live { LiveHome.findCatchup(ctx, q, 30) } }
            launch { recordings = if (!guide) emptyList() else live { LiveHome.findRecordings(ctx, q, 12) } }
        }
        doneFor = q
    }

    private suspend fun live(read: () -> List<LiveHome.Airing>): List<LiveHome.Airing> = withContext(Dispatchers.IO) { runCatching(read).getOrDefault(emptyList()) }

    private suspend fun titlesFor(q: String): List<HeroItem> = coroutineScope {
        val found = async { app.recs.search(likeTarget(q) ?: q) }
        // Your Jellyfin server's titles first; a server that doesn't answer never holds up the rest.
        val jf = app.cw.jellyfin
        // (In a scope of its own: a request can't be cut short, only left behind.)
        val own = if (!app.settings.searchJellyfin || !jf.connected || likeTarget(q) != null) emptyList() else {
            val asked = CoroutineScope(Dispatchers.IO).async { runCatching { jf.search(q, 10).map { com.glasslauncher.tv.data.heroOf(jf, it) } }.getOrDefault(emptyList()) }
            withTimeoutOrNull(2_500) { asked.await() }.orEmpty()
        }
        (own + found.await()).distinctBy { it.key }.take(20)
    }
}
