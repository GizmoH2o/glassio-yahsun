package com.glasslauncher.tv.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.live.FollowDay
import com.glasslauncher.tv.live.LiveHome
import com.glasslauncher.tv.live.LiveMatchArt
import com.glasslauncher.tv.live.LiveMatchCards
import com.glasslauncher.tv.live.LiveNames
import com.glasslauncher.tv.live.LivePopular
import com.glasslauncher.tv.live.SportDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What's followed, for its tiles and cards: each one's crest or logo, its kind and its colour (ARGB). */
internal class FollowKit(
    val terms: List<String>, val crests: Map<String, String>, val kinds: Map<String, LivePopular.Kind>, val colors: Map<String, Int>,
) {
    fun kind(term: String) = kinds[term] ?: LivePopular.Kind.SHOW
    fun color(term: String) = colors[term] ?: SportDay.sportColor("")
}

/** What Following knows, kept while Glassio runs (a page shows it at once and reads again behind it). */
internal object FollowStore {
    /** Its own: following or stopping goes on when the page it was asked on has closed. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val kit = mutableStateOf<FollowKit?>(null)
    val list = mutableStateOf<List<LiveHome.Followed>?>(null)
    @Volatile var ones: List<FollowDay.One>? = null
    /** Something was followed or stopped, or a team's scores hidden: what's read from the guide is read again. */
    val changed = mutableIntStateOf(0)
    /** A reminder or a recording set: drawn again. */
    val marks = mutableIntStateOf(0)
    /** Goes up when one is stopped from its menu or its page, or the first are followed: Following puts the focus on its cards. */
    val stopped = mutableIntStateOf(0)
    /** The card open on Following. */
    val open = mutableStateOf<String?>(null)
    /** On its second button (its page), not its first: Back from that page is there again. */
    val second = mutableStateOf(false)
    /** The show last opened there, and whether the page opens on it (else on its cards). */
    var show = ""
    var toShow = false
    /** Followed or stopped just now, by key: shown at once, till what's followed has been read again. */
    private val picks = mutableStateOf<Map<String, Boolean>>(emptyMap())

    fun follows(term: String): Boolean {
        val k = LiveNames.key(term)
        return picks.value[k] ?: kit.value?.terms.orEmpty().any { LiveNames.key(it) == k }
    }

    /** Follows it, or stops, with its other names in the guide ([also], for a league). */
    fun pick(app: GlassApp, term: String, name: String = term, also: String = "", tell: Boolean = true) {
        val on = !follows(term)
        val key = LiveNames.key(term)
        picks.value = picks.value + (key to on)
        scope.launch {
            withContext(Dispatchers.IO) {
                // Stopped by any of its names: it may be followed under another ("Man Utd").
                if (on) LiveHome.followPopular(app, term, also)
                else LiveHome.followed(app).filter { LiveNames.key(it) == key }.forEach { LiveHome.unfollow(app, it) }
            }
            if (tell) toast(app, if (on) "Following $name" else "Stopped following $name")
            readKit(app)
            changed.intValue++
            if (on) { delay(1_500); changed.intValue++ }      // its reminders come in the background
        }
    }

    fun toggle(app: GlassApp, a: LiveHome.Airing, remind: Boolean) {
        scope.launch { toast(app, withContext(Dispatchers.IO) { LiveHome.toggle(app, a, remind) }); marks.intValue++ }
    }

    /** What's followed, with what's saved about each (quick: no guide, no network). */
    suspend fun readKit(app: GlassApp) {
        val k = withContext(Dispatchers.IO) {
            val terms = LiveHome.followed(app)
            FollowKit(terms, terms.associateWith { LiveHome.picture(app, it) }, terms.associateWith { LiveHome.kind(app, it) }, terms.associateWith { LiveHome.color(app, it) })
        }
        kit.value = k
        val now = k.terms.map { LiveNames.key(it) }.toSet()
        picks.value = picks.value.filter { (key, on) -> (key in now) != on }
    }

    /** The new ones looked up for their crests and colours, then read again. */
    suspend fun findTeams(app: GlassApp) {
        withContext(Dispatchers.IO) { runCatching { LiveHome.findTeams(app) } }
        readKit(app)
    }

    /** Each one's week from the guide, then the teams' matches further ahead. */
    suspend fun read(app: GlassApp) {
        val had = list.value.orEmpty().associateBy { it.term }
        val t = android.os.SystemClock.elapsedRealtime()
        val l = withContext(Dispatchers.IO) { LiveHome.followedAll(app) }
        for (f in l) f.fixtures = had[f.term]?.fixtures.orEmpty()
        com.glasslauncher.tv.data.Glog.i("Live: ${l.size} followed read in ${android.os.SystemClock.elapsedRealtime() - t} ms")
        list.value = l
        val more = withContext(Dispatchers.IO) { runCatching { l.map { LiveHome.fixtures(app, it) } }.getOrNull() } ?: return
        if (more.indices.any { more[it].size != l[it].fixtures.size }) {
            for (i in l.indices) l[i].fixtures = more[i]
            list.value = l.toList()
            marks.intValue++
        }
    }
}

/** A page over the tabs: a team's, choosing who to follow, everything followed. */
internal sealed interface FollowAsk {
    data class Team(val term: String) : FollowAsk
    data object More : FollowAsk
    data object First : FollowAsk
    data object All : FollowAsk
}

/** Following's pages over the tabs, the last one on top (drawn by HomeScreen); Back goes to the one before. */
internal object FollowHere {
    val pages = mutableStateListOf<FollowAsk>()
    /** What takes the focus once they've all closed. */
    private var back: FocusRequester? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** They've closed and what opened them is gone (its tile slid out of its row, its card stopped): the page takes the focus. */
    val lost = mutableIntStateOf(0)
    /** Choosing who to follow: the guide is read again once that's done, not after each one. */
    val picking: Boolean get() = pages.any { it == FollowAsk.More || it == FollowAsk.First }

    fun open(ask: FollowAsk, from: FocusRequester?) { if (pages.isEmpty()) back = from; if (pages.lastOrNull() != ask) pages.add(ask) }

    /** Who to follow: the first time a few well-known teams, then every league. */
    fun more(from: FocusRequester?) = open(if (FollowStore.kit.value?.terms.isNullOrEmpty()) FollowAsk.First else FollowAsk.More, from)

    /** This page in the place of the one it's chosen on. */
    fun instead(ask: FollowAsk, from: FocusRequester?) { if (pages.isEmpty()) open(ask, from) else pages[pages.size - 1] = ask }

    fun close() {
        if (pages.isNotEmpty()) pages.removeAt(pages.size - 1)
        if (pages.isEmpty()) scope.launch { delay(80); val to = back; if (pages.isEmpty() && (to == null || !focusFirst(to, 8))) lost.intValue++ }
    }

    /** Another page of Glassio's: they go with it. */
    fun leave() { pages.clear(); back = null }
}

/** Keeps what's followed read while its page is up: at once, each minute, and when something changes. */
@Composable
internal fun KeepFollowed(app: GlassApp, guide: Boolean) {
    val changed = FollowStore.changed.intValue
    LaunchedEffect(changed) { FollowStore.readKit(app); FollowStore.findTeams(app) }
    val picking = FollowHere.picking
    if (guide && !picking) LaunchedEffect(changed) { while (true) { runCatching { FollowStore.read(app) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }; delay(60_000) } }
}

/** What's followed with its games as they stand (scores and clocks from the boards, kept fresh); null: not read yet. */
@Composable
internal fun followed(now: Long): List<FollowDay.One>? {
    val ctx: Context = LocalContext.current
    val boards = MatchArtRev.value.intValue
    LaunchedEffect(Unit) { while (true) { LiveMatchArt.keepFresh(ctx) { MatchArtRev.value.intValue++ }; delay(20_000) } }
    val list = FollowStore.list.value
    val marks = FollowStore.marks.intValue
    var ones by remember { mutableStateOf(FollowStore.ones) }
    LaunchedEffect(list, boards, now, marks) {
        if (list == null) return@LaunchedEffect
        val l = withContext(Dispatchers.Default) {
            list.map { f ->
                // A league's games the guide lists without its name: the Sport page's, by the boards.
                val league = if (f.kind == LivePopular.Kind.LEAGUE) com.glasslauncher.tv.live.LivePopular.league(f.term) else null
                val extra = if (league == null) emptyList() else sportBoard().filter { a -> FollowDay.inLeague(league, LiveMatchCards.find(a.title, a.start) ?: a.match) == true }
                val games = (f.games + extra).map { a -> SportDay.game(a, LiveMatchCards.find(a.title, a.start) ?: a.match, now) }
                FollowDay.one(f, if (f.kind == LivePopular.Kind.SHOW) games else SportDay.merged(games)) { a -> LiveMatchCards.find(a.title, a.start) }
            }
        }
        ones = l; FollowStore.ones = l
    }
    return ones
}

/** The time, told again every 15 seconds. */
@Composable
internal fun nowTicking(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    return now
}
