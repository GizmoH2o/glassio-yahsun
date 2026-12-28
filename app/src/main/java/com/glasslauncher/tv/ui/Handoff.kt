package com.glasslauncher.tv.ui

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import coil3.compose.AsyncImage
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import coil3.request.allowHardware
import coil3.toBitmap
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.R
import com.glasslauncher.tv.data.HomeShelf
import com.glasslauncher.tv.data.MyList
import com.glasslauncher.tv.live.HandoffLook
import com.glasslauncher.tv.live.Live
import com.glasslauncher.tv.live.LiveHome
import com.glasslauncher.tv.live.LiveLogos
import com.glasslauncher.tv.live.NavSound
import com.glasslauncher.tv.live.VodArt
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.NuvioLaunch

/**
 * Going from Glassio to Live TV or another app: the title's picture over the whole screen, its lettering filling up at
 * the lower left, over it where it goes ("Opening in Nuvio", the channel) and under it what plays, as Live TV and on
 * demand open (live/HandoffLook). Live TV goes on with the very same picture; another app fades in over it. Back stops it.
 */
object Handoff {
    /** What it shows: [item] with an app ([app], [pkg]), or a channel's show ([airing]). */
    data class Going(val item: HeroItem?, val app: String, val pkg: String, val airing: LiveHome.Airing?, val at: Long)
    val now = mutableStateOf<Going?>(null)
    /** An app's words are read before it covers them; Live TV has the same ones. */
    private const val SHOW_MS = 480L
    private const val LIVE_MS = 260L
    private val main = Handler(Looper.getMainLooper())
    private var start: Runnable? = null

    /** What Live TV goes on with (HandoffLook.Shown), as last drawn. */
    @Volatile internal var shown: String? = null

    /** Glassio's context, for keeping what went to be watched (Android may close Glassio meanwhile). */
    @Volatile var ctx: android.content.Context? = null

    /** [item] in the app [target] (NuvioLaunch's): the cover, then [open] (the app opening) a moment later. */
    fun go(item: HeroItem, target: String, open: () -> Unit) {
        if (bedtime()) return
        ctx?.let { NavSound.play(it) }
        last = item
        ctx?.getSharedPreferences("handoff", 0)?.edit()?.putString("key", item.key)?.putLong("at", System.currentTimeMillis())?.apply()
        val pkg = ctx?.let { NuvioLaunch.pkgOf(it, target) } ?: NuvioLaunch.TARGETS[target].orEmpty()
        cover(Going(filled(item), shortName(target), pkg, null, SystemClock.uptimeMillis()), SHOW_MS, open)
    }

    /** The same for a streaming app's own link; [open] false: it couldn't. */
    fun app(item: HeroItem, name: String, pkg: String, open: () -> Unit) {
        if (!bedtime()) cover(Going(filled(item), name, pkg, null, SystemClock.uptimeMillis()), SHOW_MS, open)
    }

    /** Live TV on [a]'s channel. */
    fun live(c: android.content.Context, a: LiveHome.Airing) {
        val g = Going(null, "", "", a, SystemClock.uptimeMillis())
        val open: () -> Unit = { if (lost > 0) lost-- else c.startActivity(LiveHome.open(c, a.channel, false).putExtra(Live.EXTRA_SHOWN, shown), over(c)) }
        cover(g, LIVE_MS) { open(); main.postDelayed({ again(c, g, open) }, AGAIN_MS) }
    }

    /**
     * The TV now and then never gets Live TV's process going (it hangs before any of its code runs, mostly just after an
     * update) and gives it up after 10 s, not always trying again: asked for once more, behind the same picture.
     */
    private fun again(c: android.content.Context, g: Going, open: () -> Unit) {
        if (now.value !== g || liveUp(c)) return
        com.glasslauncher.tv.data.Glog.w("Live TV's process never came: asked again")
        runCatching(open)
        main.postDelayed({
            if (now.value === g && !liveUp(c)) {
                stop()
                toast(c, "Live TV didn't open. Try again")
                // Its empty window is on top of Glassio's.
                runCatching { c.startActivity(android.content.Intent(c, com.glasslauncher.tv.MainActivity::class.java)) }
            }
        }, AGAIN_MS)
    }

    /** Live TV's process is running (one that never came isn't in the list). */
    private fun liveUp(c: android.content.Context): Boolean = runCatching {
        c.getSystemService(android.app.ActivityManager::class.java).runningAppProcesses.orEmpty().any { it.processName == c.packageName + ":live" }
    }.getOrDefault(true)

    /** After the TV's own 10 s, and the moment it may take to try again itself. */
    private const val AGAIN_MS = 12_000L
    /** For a check from the computer: this many openings of Live TV are lost, as when its process never comes. */
    @Volatile internal var lost = 0

    /** The app coming in fades over the cover, which stays as it is. */
    fun over(c: android.content.Context): android.os.Bundle? = android.app.ActivityOptions.makeCustomAnimation(c, R.anim.handoff_enter, R.anim.handoff_exit).toBundle()

    /** For a check from the computer: the cover for [item] on its way to [target], nothing opened. Back closes it. */
    fun test(item: HeroItem, target: String, c: android.content.Context) = cover(Going(filled(item), shortName(target), NuvioLaunch.pkgOf(c, target), null, SystemClock.uptimeMillis()), 60_000) {}

    /** The covers of titles in My List and Continue watching know their lettering from the shelf. */
    private fun filled(item: HeroItem): HeroItem = (ctx?.applicationContext as? GlassApp)?.shelf?.filled(item) ?: item

    /** A Kids profile after bedtime (Live TV's Family rules, the same for Glassio): nothing starts. */
    private fun bedtime(): Boolean {
        val c = ctx
        val app = c?.applicationContext as? GlassApp ?: return false
        if (!app.settings.kidsMode || !runCatching { LiveHome.bedtimeNow(c) }.getOrDefault(false)) return false
        Notice.show(Lang.tr("It's past bedtime. A parent can switch profile to watch"))
        return true
    }

    private fun cover(g: Going, wait: Long, open: () -> Unit) {
        if (busy()) return      // OK twice: once
        shown = null
        now.value = g
        val r = Runnable {
            start = null
            runCatching(open).onFailure { com.glasslauncher.tv.data.Glog.w("Handing off", it); now.value = null }
        }
        start = r
        main.postDelayed(r, wait)
        // Nothing opened (a link refused): it goes by itself. An app on its way may take longer on a busy TV: Glassio is
        // paused by then, and the cover stays for it.
        left = false
        if (g.airing == null) main.postDelayed({ if (now.value === g && !left && start == null) now.value = null }, 6_000)
        main.postDelayed({ if (now.value === g && start == null) now.value = null }, if (g.airing == null) 25_000 else 40_000)
    }

    /** Glassio paused with it up: what it opens is coming. */
    private var left = false
    fun leaving() { if (start == null) left = true }

    /** It's up: nothing under it takes a button. */
    fun busy(): Boolean = now.value != null

    /** Back on it, or the app couldn't open: Glassio as it was. */
    fun stop() {
        start?.let { main.removeCallbacks(it) }
        start = null
        now.value = null
    }

    /** Glassio in front again (MainActivity.onResume): the cover goes, though not during its own moment. */
    fun back(c: android.content.Context) {
        ctx = c.applicationContext
        now.value?.let { g -> if (SystemClock.uptimeMillis() - g.at > SHOW_MS + 300) now.value = null }
        // Back from watching (not a quick look; kept in a file, so a Glassio closed meanwhile still knows): Up next.
        val p = c.getSharedPreferences("handoff", 0)
        val key = p.getString("key", null) ?: return
        val away = System.currentTimeMillis() - p.getLong("at", 0)
        if (away < 20_000) return
        p.edit().clear().apply()
        if (away < 6 * 3_600_000L) returnedKey.value = key
        (c.applicationContext as? GlassApp)?.cw?.let { it.syncNuvioNow(); it.syncStremioNow(); it.syncTraktNow() }
    }

    /** Episodes played one after another from the Up next card (reset after a long break): the third asks first. */
    var inARow = 0
    var inARowAt = 0L

    /** The key of the title just watched, for Home's Up next card (taken by it). */
    val returnedKey = mutableStateOf<String?>(null)

    /** The title last sent to be watched (while Glassio stayed open), if Continue watching has nothing for it. */
    @Volatile var last: HeroItem? = null

    /** The Up next card is up (Home then takes no focus, so it can't pull the selection back to its big picture). */
    val cardOn = mutableStateOf(false)

    /** "Nuvio" for Nuvio Legacy / (official) / Arc, "Stremio". Pure. */
    fun shortName(target: String): String = (NuvioLaunch.NAMES[target] ?: "").substringBefore(' ')

    /** "S1 E3 · Halden" and "25 min left", or a film's length and kind. */
    internal fun words(h: HeroItem): Pair<String, String> {
        val ep = HomeShelf.episodeOf(h.sub)
        val m = MyList.hours(h.runtime)?.let { (a, b) -> a * 60 + b } ?: 0
        val left = if (h.progress > 0f && h.progress < 1f && m > 0) HandoffLook.left((m * 60_000L * (1f - h.progress)).toLong()) else ""
        val main = if (ep != null) "S${ep.first} E${ep.second}" + (if (h.episodeTitle.isNotBlank()) " · " + h.episodeTitle else "") else ""
        val facts = listOf(listLength(h.runtime).takeIf { ep == null && MyList.isFilm(h) }.orEmpty().ifEmpty { h.year }, h.genres.firstOrNull()?.let { Lang.tr(it) }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
        return main to left.ifEmpty { if (ep != null) "" else facts }
    }
}

/** A title in a streaming app, by its own link. */
internal fun openService(ctx: android.content.Context, item: HeroItem, l: com.glasslauncher.tv.data.StreamLinks.Link) = Handoff.app(item, l.service, l.pkg) {
    runCatching { ctx.startActivity(l.intent(), Handoff.over(ctx)) }.onFailure { Handoff.stop(); toast(ctx, "${l.service} couldn't open it") }
}

@Composable
fun HandoffHost(s: Float) {
    val g = Handoff.now.value
    // Going back to Glassio, it fades; under another app it's gone unseen.
    var held by remember { mutableStateOf<Handoff.Going?>(null) }
    val a = remember { Animatable(0f) }
    val still = LocalReduceMotion.current
    LaunchedEffect(g) {
        if (g != null) { held = g; a.animateTo(1f, tween(if (still) Motion.PLAIN_MS else 200, easing = Motion.EaseOut)) }
        else if (held != null) { a.animateTo(0f, tween(if (still) Motion.PLAIN_MS else 240, easing = Motion.EaseOut)); held = null }
    }
    val shown = g ?: held ?: return
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = a.value }) { androidx.compose.runtime.key(shown) { HandoffCover(shown) } }
}

@Composable
private fun HandoffCover(g: Handoff.Going) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val black = LocalTheme.current.bg == Color.Black
    val accent = LocalAccent.current.toArgb()
    val ts = LocalTextScale.current.coerceAtLeast(1f)
    val still = LocalReduceMotion.current
    val look = remember { HandoffLook(ctx) }
    var known by remember { mutableIntStateOf(0) }      // TMDB answered: its picture and lettering
    val main = remember { Handler(Looper.getMainLooper()) }
    val live = remember(known) { g.airing?.let { HandoffLook.shown(ctx, it) { main.post { known++ } } } }
    val item = g.item
    val name = live?.title ?: item?.name.orEmpty()
    val pic = live?.back ?: item?.let { it.background.ifBlank { it.bestArt } }.orEmpty()
    val lettering = live?.logo ?: item?.logo?.takeIf { it !in emptyLogos }.orEmpty()
    val back by picture(pic, 1280, 720, 1.2f)
    val logo by picture(lettering, 1000, 400, 0f)
    val faint by picture(if (pic.isEmpty()) g.airing?.logo.orEmpty() else "", 1000, 400, 0f)
    val dark = remember(logo) { logo?.let { LiveLogos.dark(it) } == true }
    val ground = remember(back, faint) { if (black) 0xFF000000.toInt() else (back ?: faint)?.let { BackdropTint.of(it) } ?: 0xFF0B0B0D.toInt() }
    // On the TV for Live TV, which reads them itself.
    LaunchedEffect(live) { if (live != null) { if (live.back.isNotEmpty()) VodArt.ahead(ctx, live.back); if (live.logo.isNotEmpty()) LiveLogos.get(ctx, live.logo, null) } }
    val words = remember(live) {
        if (live != null) live.episode to (if (live.a.end > System.currentTimeMillis()) HandoffLook.left(live.a.end - System.currentTimeMillis()) else "") else item?.let { Handoff.words(it) } ?: ("" to "")
    }
    val head = remember(live) {
        val a = g.airing
        if (a != null) HandoffLook.Head((if (a.number > 0) "${a.number}  " else "") + a.channelName, a.country, a.badge, if (a.end > 0) HandoffLook.pillOf(a) else "")
        else HandoffLook.Head(Lang.tr("Opening in") + " " + g.app, icon = appIcon(ctx, g.pkg))
    }
    var t by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    val came = remember { LongArray(3) }      // when it began, the picture came, the lettering came
    LaunchedEffect(Unit) { while (true) androidx.compose.runtime.withFrameNanos { t = it / 1_000_000 } }
    val last = remember { LongArray(1) }
    val named = remember { BooleanArray(1) }      // its name was shown: until the lettering is there to take its place
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val at = t
        if (at == 0L) { drawRect(Color(ground)); return@Canvas }
        if (came[0] == 0L) came[0] = at
        if (back != null && came[1] == 0L) came[1] = at
        if (logo != null && came[2] == 0L) came[2] = at
        fun inn(from: Long, ms: Float) = if (from == 0L) 0f else if (still) 1f else ((at - from) / ms).coerceIn(0f, 1f)
        val dt = if (last[0] == 0L) 0f else ((at - last[0]) / 1000f).coerceIn(0f, 0.1f)
        last[0] = at
        // Never quite full: the app's own opening is what ends it.
        val reach = if (g.airing != null) 0.22f else 0.9f * (1f - Math.exp(-(at - came[0]) / 1100.0).toFloat())
        drawIntoCanvas {
            look.draw(it.nativeCanvas, size.width, size.height, ts, dt, reach, androidx.core.graphics.ColorUtils.blendARGB(if (black) 0xFF000000.toInt() else 0xFF0B0B0D.toInt(), ground, if (back == null) 1f else inn(came[1], 260f)), back, inn(came[1], 260f), faint, logo, dark, inn(came[2], 220f),
                lettering.isNotEmpty() && logo == null && !named[0] && at - came[0] < 1500, name, head, words.first, words.second, accent)
        }
        if (logo == null && (lettering.isEmpty() || at - came[0] >= 1500)) named[0] = true
        if (live != null) Handoff.shown = live.text(if (black) 0 else ground, look.full())
    }
}

/** A picture for the cover; a logo is asked for exactly as Home's Title does, so it's there already. [wide]: at least that much wider than high. */
@Composable
private fun picture(url: String, w: Int, h: Int, wide: Float): androidx.compose.runtime.State<android.graphics.Bitmap?> {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, url) {
        value = if (url.isBlank()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val r = runCatching { coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data(if (wide > 0f) sized(url, "w1280") else url).size(w, h).allowHardware(false).build()) }.getOrNull()
            (r as? coil3.request.SuccessResult)?.image?.toBitmap()?.takeIf { it.width >= it.height * wide }
        }
    }
}

/**
 * Back from watching: what's next for the title just watched, as Netflix offers it. A card at the bottom right of Home
 * with its picture, Up next (the next episode) or Continue (the rest), Play and Not now; it goes by itself after a few
 * seconds or with Back. [restore]: where the selection goes after it.
 */
@Composable
fun UpNextHost(app: com.glasslauncher.tv.GlassApp, s: Float, restore: androidx.compose.ui.focus.FocusRequester) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var card by androidx.compose.runtime.remember { mutableStateOf<HeroItem?>(null) }
    var backTo by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Watched through snapshotFlow: clearing the key mustn't restart (cancel) this wait, as keying on it did.
    LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow { Handoff.returnedKey.value }.collect { key ->
        if (key == null) return@collect
        Handoff.returnedKey.value = null
        val b = app.cw.items.value.firstOrNull { it.key == key }
        // Continue Watching catches up after watching (a few seconds): its entry for the title, with the next episode.
        var entry: HeroItem? = null
        for (i in 0 until 16) {
            entry = app.cw.items.value.firstOrNull { it.key == key }
            if (entry != null && (b == null || entry.sub != b.sub || entry.upNext)) break
            kotlinx.coroutines.delay(500)
        }
        card = entry ?: Handoff.last?.takeIf { it.key == key } ?: return@collect
        kotlinx.coroutines.delay(12_000)
        if (card != null) { card = null; backTo++ }
    } }
    // The card gone: the selection back on Home once Home can take it again (a frame later): on the card you played,
    // in its row, else the big picture.
    LaunchedEffect(backTo) {
        if (backTo > 0) {
            androidx.compose.runtime.withFrameNanos { }; kotlinx.coroutines.delay(30)
            if (RowHere.back?.let { runCatching { it.requestFocus() }.isSuccess } != true) runCatching { restore.requestFocus() }
        }
    }
    androidx.compose.runtime.DisposableEffect(card != null) { Handoff.cardOn.value = card != null; onDispose { Handoff.cardOn.value = false } }
    val c = card ?: return
    val play = androidx.compose.runtime.remember(c) { androidx.compose.ui.focus.FocusRequester() }
    var has by androidx.compose.runtime.remember(c) { mutableStateOf(false) }
    // Home puts its selection back on the big picture as Glassio comes back: asked again until the card has kept it.
    LaunchedEffect(c) {
        kotlinx.coroutines.delay(80)
        var held = 0
        repeat(30) {
            if (has) { if (++held >= 4) return@LaunchedEffect } else { held = 0; runCatching { play.requestFocus() } }
            kotlinx.coroutines.delay(100)
        }
    }
    androidx.activity.compose.BackHandler { card = null; backTo++ }
    val a = androidx.compose.runtime.remember(c) { Animatable(0f) }
    LaunchedEffect(c) { a.animateTo(1f, tween(320, easing = Motion.EaseOut)) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        Row(
            Modifier.padding(end = (EDGE * s).dp, bottom = (30 * s).dp).onFocusChanged { has = it.hasFocus }.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 24 * density }
                .clip(RoundedCornerShape((Ds.R_SHEET * s).dp)).background(LocalTheme.current.sheet).padding((8 * s).dp),
            horizontalArrangement = Arrangement.spacedBy((10 * s).dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            val pic = c.background.ifBlank { c.poster }
            Box(Modifier.width((120 * s).dp).height((68 * s).dp).clip(RoundedCornerShape((Ds.R_CARD * s).dp)).background(LocalTheme.current.surfaceHi)) {
                if (pic.isNotBlank()) AsyncImage(sized(pic, "w780"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                val still = c.upNext && Handoff.inARow >= 2 && System.currentTimeMillis() - Handoff.inARowAt < 3 * 3_600_000L
                Text(if (still) Lang.tr("STILL WATCHING?") else if (c.upNext) Lang.tr("UP NEXT") else Lang.tr("CONTINUE"), color = Color(0xFFFF6B5E), fontSize = (6.5f * s).sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (0.6f * s).sp)
                RawText(c.name, color = LocalTheme.current.ink, fontSize = (10 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (c.sub.isNotBlank()) RawText(c.sub, color = Text2, fontSize = (7.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = (3 * s).dp), horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
                    DsButton(if (still) "Keep watching" else if (c.upNext) "Play" else "Resume", s, Modifier.focusRequester(play), primary = true) {
                        val now = System.currentTimeMillis()
                        Handoff.inARow = if (c.upNext && now - Handoff.inARowAt < 3 * 3_600_000L) Handoff.inARow + 1 else if (c.upNext) 1 else 0
                        Handoff.inARowAt = now
                        card = null; com.glasslauncher.tv.data.VodCards.play(app, ctx, c)
                    }
                    DsButton(if (still) "Done for now" else "Not now", s) { if (still) Handoff.inARow = 0; card = null; backTo++ }
                }
            }
        }
    }
}
