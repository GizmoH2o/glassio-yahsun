package com.glasslauncher.tv.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.wrapContentSize
import kotlinx.coroutines.async
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.SuccessResult
import coil3.toBitmap
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.R
import com.glasslauncher.tv.data.AppEntry
import com.glasslauncher.tv.data.Art
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.NuvioLaunch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class Screen { Home, Settings, Library, LiveTv, Following, Search, Title, Today, News }

/**
 * Test only (am start --ei dbg_hide <bits>): 1 backdrop, 2 carousel text, 4 top bar, 8 dock; 1048576 Continue
 * Watching's shade, 2097152 its row, 4194304 the Live TV pages' card shadows, 8388608 Prime Video rows' dimmed strip;
 * 67108864 the Top Shelf band drawn every frame (not kept in its texture), 134217728 the app tiles' glass each its own
 * texture (not drawn from the shared GlassSheet). Finds what the GPU spends a frame on.
 */
val DebugHide = androidx.compose.runtime.mutableIntStateOf(0)

const val DOCK_COLUMNS = 6
/** The places in Settings other screens open (SettingsPages.STOPS): the phone page, the catalogs, the accounts, the backups, the Home button. */
val PHONE_CATEGORY = SettingsPages.at(SettingsPages.PHONE)
val CATALOGS_CATEGORY = SettingsPages.at(SettingsPages.CATALOGS)
private val darkLogos = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

val NUVIO_CATEGORY = SettingsPages.at(SettingsPages.ACCOUNTS)
val BACKUP_CATEGORY = SettingsPages.at(SettingsPages.BACKUP)
val HOME_BUTTON_CATEGORY = SettingsPages.at(SettingsPages.HOME_BUTTON)
/** Pseudo package used by move mode for the Apps folder tile. */
private const val FOLDER = FOLDER_KEY

/** Backdrops are decoded at the size they are prepared at (2/3 of the screen in Performance). */
@Volatile private var backdropScale = 1f

/**
 * The big picture as Glassio starts (its first half minute): read from the picture cache's own file and decoded here,
 * past the image loader, which decodes two at a time in the order asked, and every card's picture and Live TV's
 * look-ups are asked at once as Glassio starts: the big picture, on the TV already, came 6 to 12 s after the asking.
 */
private object StartDisk {
    /** Its own thread, at the screen's priority: as Glassio starts the processor is taken by everything starting at once,
     * and the big picture's file took 5 to 7 s to read on an ordinary one. */
    val thread = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY); r.run() }, "start-picture").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    fun read(loader: coil3.ImageLoader, urls: List<String>, width: Int): androidx.compose.ui.graphics.ImageBitmap? {
        val up = android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()
        if (up > 30_000) return null
        val cache = loader.diskCache ?: return null
        for (u in urls.distinct()) {
            val snap = runCatching { cache.openSnapshot(u) }.getOrNull() ?: continue
            val b = snap.use { s ->
                runCatching {
                    val path = s.data.toFile().path
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(path, bounds)
                    var sample = 1
                    while (bounds.outWidth / (sample * 2) >= width) sample *= 2
                    android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = sample; inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
                    })
                }.getOrNull()
            } ?: continue
            return b.asImageBitmap()
        }
        return null
    }
}

private fun imgReq(ctx: android.content.Context, data: Any?, w: Int = 1920, h: Int = 1080) =
    ImageRequest.Builder(ctx).data(data).size(if (w == 1920) (w * backdropScale).toInt() else w, if (w == 1920) (h * backdropScale).toInt() else h)
        // Backdrops are baked into a new bitmap on the CPU (bakeBackdrop): decode them in software, a
        // hardware bitmap would have to be read back from the GPU first, which stalls the render thread.
        .apply { if (w == 1920) allowHardware(false) }
        .build()

/**
 * Motion › Snappy (Settings › Home): the big picture following the card you're on changes in one short move, its words
 * with it (Prime Video's rows: one motion of about half a second per press, then stillness). [url] is the picture that
 * should change that way; anything else (the carousel, a new title) keeps its own crossfade.
 */
internal object FollowMotion {
    /** Prime Video's picture change (from recordings): the old one out to dark in 170 ms as the new title comes in
     *  (while the new picture loads), at least 100 ms of dark, then the new one in over 180 ms. */
    const val OUT_MS = 170
    const val DARK_MS = 100L
    const val IN_MS = 180
    @Volatile var url: String? = null
    /** The card you've stopped on: its picture is prepared now (HomeScreen), so it's ready when the page shows it. */
    val warm = androidx.compose.runtime.mutableStateOf<String?>(null)
    /** How dark the big picture is gone (0: as it is, 1: dark). Read while drawing (FadeBackdrop). */
    val out = androidx.compose.runtime.mutableFloatStateOf(0f)
}

private fun Modifier.clipR(r: Dp): Modifier = this.clip(RoundedCornerShape(r))

/** Every dock measurement in dp, from the screen width and the "Dock size" setting (1.0 = full width). */
private class DockMetrics(val s: Float, screenW: Float, dockScale: Float) {
    val padH = 18 * s * dockScale
    val gap = 14 * s * dockScale
    private val fullCellW = (screenW - 2 * 24 * s - 2 * 18 * s - (DOCK_COLUMNS - 1) * 12 * s) / DOCK_COLUMNS
    val cellW = fullCellW * dockScale
    val dockW = DOCK_COLUMNS * cellW + (DOCK_COLUMNS - 1) * gap + 2 * padH
    val sideMargin = (screenW - dockW) / 2f
    val tileH = cellW / 1.6f
    val cellH = tileH
    // The bottom padding is smaller than the row gap so the next row never peeks out of a collapsed dock.
    val padTop = 12 * s * dockScale
    val padBottom = 10 * s * dockScale
    val bottomMargin = 22 * s
    val collapsedH = padTop + cellH + padBottom
}

@Composable
fun HomeScreen(app: GlassApp, screen: Screen, onScreenAsked: (Screen) -> Unit) {
    val settings = app.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<DialogState?>(null) }
    val showDialog: (DialogState) -> Unit = remember { { d -> dialog = d } }
    /** Kids mode: Home's PIN first ([then] once it's right). No PIN set: at once. */
    val askPin: (then: () -> Unit) -> Unit = { then ->
        val pin = settings.homePin
        if (!settings.kidsMode || pin.isBlank()) then()
        else dialog = TextEntry("PIN", "", "Home's PIN, to leave Kids mode", secret = true, digits = 4) { typed ->
            if (typed.trim() == pin) then() else toast(ctx, "That's not the PIN")
        }
    }
    // Who's watching: as on Apple TV (Settings › Page look), a screen of round avatars; Classic: the menu.
    var whoOpen by remember { mutableStateOf(false) }
    val appleWho = appleLook()
    val openWho: () -> Unit = { if (appleWho) whoOpen = true else dialog = profileMenu(app, ctx, askPin) { d -> scope.launch { delay(80); dialog = d } } }
    // Kids mode: anything but Home (Settings, the Library, Live TV, the menu's pages) asks for the PIN.
    val onScreen: (Screen) -> Unit = { to -> if (to == Screen.Home || to == Screen.Title || !settings.kidsMode) onScreenAsked(to) else askPin { onScreenAsked(to) } }
    // Who's watching? as Glassio starts (Settings › Home), with more than one profile.
    LaunchedEffect(Unit) {
        if (settings.askProfile && app.profiles.all().size > 1) {
            delay(1500)
            openWho()
        }
    }
    LaunchedEffect(Unit) {
        var seenPanel = QuickAsk.panel.intValue
        androidx.compose.runtime.snapshotFlow { QuickAsk.panel.intValue }.collect { n -> if (n != seenPanel) { seenPanel = n; dialog = QuickPanelState } }
    }
    // Control Center's Who's watching: the profiles (once its panel has gone).
    LaunchedEffect(Unit) {
        var seenAsk = QuickAsk.profiles.intValue
        androidx.compose.runtime.snapshotFlow { QuickAsk.profiles.intValue }.collect { n ->
            if (n == seenAsk) return@collect
            seenAsk = n
            delay(120)
            openWho()
        }
    }
    val backdropS = remember { mutableStateOf<String?>(null) }
    var backdrop by backdropS
    var movingPkg by remember { mutableStateOf<String?>(null) }
    /** The big picture's trailer playing (a YouTube id), and whether the last one has ended (the titles move on then). */
    var trailer by remember { mutableStateOf<String?>(null) }
    var trailerOver by remember { mutableStateOf(false) }
    /** It playing (not just loading), and how far the page's picture over it has faded away (0 to 1). */
    var trailerPlaying by remember { mutableStateOf(false) }
    // Cinematic: the page faded away over the trailer, and the press that brings it back (its key up swallowed too).
    var cineHidden by remember { mutableStateOf(false) }
    // The title whose trailer plays: its logo and Play over the trailer in Cinematic.
    var trailerItem by remember { mutableStateOf<HeroItem?>(null) }
    var cineSwallowUp by remember { mutableStateOf(false) }
    var inboxOpen by remember { mutableStateOf(false) }
    /** How far through the trailer is (0 to 1), for the line along the bottom in Cinematic. */
    val trailerAt = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val cineAlpha = animateFloatAsState(if (cineHidden) 0f else 1f, tween(if (cineHidden) 900 else 250), label = "cinematic")
    val trailerShown = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(trailer, trailerPlaying) {
        if (trailer == null) trailerShown.snapTo(0f) else trailerShown.animateTo(if (trailerPlaying) 1f else 0f, tween(700))
    }
    var settingsCat by remember { mutableIntStateOf(0) }
    var settingsTurn by remember { mutableIntStateOf(0) }
    /** A title's page: the titles gone through (More like this adds to it; Back goes back), and the page it was opened from. */
    val titleStack = remember { androidx.compose.runtime.mutableStateListOf<com.glasslauncher.tv.data.HeroItem>() }
    var titleFrom by remember { mutableStateOf(Screen.Home) }
    var restoreFocus by remember { mutableIntStateOf(0) }
    var seenRestore by remember { mutableIntStateOf(0) }
    val searchQuery = remember { mutableStateOf("") }
    /** Where the card a title was opened from sits (a fraction of the screen): its page grows out of it. */
    var titleOrigin by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    val openTitle: (com.glasslauncher.tv.data.HeroItem) -> Unit = { item ->
        titleOrigin = CardOrigin.fraction()
        // Prime Video's motion: the title's name glides from Home's big picture to its page (no card growing into it).
        val prime = settings.primeMotion && !settings.reduceMotion
        if (prime) { if (screen == Screen.Home && !com.glasslauncher.tv.data.Browse.isPage(item)) TitleFlight.open(item) else TitleFlight.now.value = null }
        else if (!settings.reduceMotion && !com.glasslauncher.tv.data.Browse.isPage(item)) CardFlight.start(item)
        if (screen != Screen.Title) { titleFrom = screen; titleStack.clear() }
        titleStack.add(item)
        onScreen(Screen.Title)
    }
    val closeTitle: () -> Unit = {
        if (titleStack.size > 1) titleStack.removeAt(titleStack.lastIndex)
        else {
            // Prime Video's motion: back to Home, the name glides back to the big picture.
            if (titleFrom == Screen.Home && settings.primeMotion && !settings.reduceMotion) titleStack.lastOrNull()?.let { TitleFlight.back(it) }
            titleStack.clear()
            if (titleFrom == Screen.Home) restoreFocus++
            onScreen(titleFrom)
        }
    }
    // OK on the Posters screensaver: that title's page, rising in on its own (no card it came from).
    // (One watcher for good: clearing the request mustn't cancel the opening it started.)
    val openTitleNow by androidx.compose.runtime.rememberUpdatedState(openTitle)
    // Hold OK on a title's card, on every page over Home (Home gives its own, with the row's lines).
    val titleHold: ((com.glasslauncher.tv.data.HeroItem) -> Unit)? = remember(settings.kidsMode) {
        if (settings.kidsMode) null else ({ t -> dialog = titleMenu(app, ctx, t, scope, showDialog, { openTitleNow(it) }) })
    }
    @Composable fun Held(content: @Composable () -> Unit) = CompositionLocalProvider(LocalTitleMenu provides titleHold, LocalAsk provides showDialog, content = content)
    // Which home screen this is: with two copies open (Home's own and one in an app's task), what's asked for goes to
    // the one asked, else the one last in front, never to a copy out of sight (AskFor).
    val me = System.identityHashCode(androidx.compose.ui.platform.LocalContext.current)
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { app.requestTitle.value }.collect { t ->
            if (t == null || !com.glasslauncher.tv.AskFor.takes(com.glasslauncher.tv.AskFor.owner(0, app.frontHome), me)) return@collect
            app.requestTitle.value = null
            CardOrigin.coords = null
            delay(120)
            openTitleNow(t)
        }
    }
    // Search asked for from elsewhere (Live TV's More info with no title page): its words, on Titles.
    val onScreenNow by androidx.compose.runtime.rememberUpdatedState(onScreen)
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { app.requestSearch.value }.collect { q ->
            // Another copy of the home screen (in an app's task) leaves what was asked of this one.
            if (q == null || !com.glasslauncher.tv.AskFor.takes(com.glasslauncher.tv.AskFor.owner(app.requestSearchFor, app.frontHome), me)) return@collect
            app.requestSearch.value = null
            app.requestSearchFor = 0
            searchQuery.value = q
            SearchFilter.now.value = app.requestSearchFilter
            app.requestSearchFilter = "titles"
            SearchFilter.backTo.value = app.requestSearchBack
            app.requestSearchBack = ""
            onScreenNow(Screen.Search)
        }
    }
    // The remote's microphone: Search, on All, listening (SearchPage starts the recogniser).
    LaunchedEffect(Unit) {
        var seen = app.requestVoice.intValue
        androidx.compose.runtime.snapshotFlow { app.requestVoice.intValue }.collect { n ->
            if (n == seen) return@collect
            seen = n
            if (!com.glasslauncher.tv.AskFor.takes(com.glasslauncher.tv.AskFor.owner(0, app.frontHome), me)) return@collect     // the front one listens
            searchQuery.value = ""
            SearchFilter.now.value = "all"; SearchFilter.backTo.value = ""
            SearchFilter.listen.value = true
            onScreenNow(Screen.Search)
        }
    }
    /** The welcome, on a first run; What's new, after an update. */
    var welcomeOn by remember { mutableStateOf(false) }
    val welcomeStep = remember { mutableIntStateOf(0) }
    // The Inbox's What's new line: the sheet, as after an update.
    LaunchedEffect(Inbox.openWhatsNew.value) {
        if (!Inbox.openWhatsNew.value) return@LaunchedEffect
        val v = app.updater.current
        val lines = withContext(Dispatchers.IO) { com.glasslauncher.tv.data.Changelog.forVersion(ctx, v) }
        delay(150)
        if (lines.isNotEmpty()) dialog = WhatsNew(v, lines)
        // Last: this starts the effect again, which stopped it before the sheet was shown.
        Inbox.openWhatsNew.value = false
    }
    // Settings › System › Show the welcome tour.
    LaunchedEffect(WelcomeAsk.show.value) { if (WelcomeAsk.show.value) { WelcomeAsk.show.value = false; welcomeStep.intValue = 0; onScreen(Screen.Home); welcomeOn = true } }
    val screenIs by androidx.compose.runtime.rememberUpdatedState(screen)
    LaunchedEffect(Unit) {
        val st = settings
        val current = app.updater.current
        val used = app.library.nuvio.connected || app.library.stremio.connected || app.catalogs.addons.isNotEmpty() || app.profiles.all().size > 1
        if (!st.welcomeDone && !used && st.seenVersion.isBlank()) { welcomeOn = true; st.seenVersion = current; return@LaunchedEffect }
        st.welcomeDone = true
        if (st.seenVersion != current) {
            val lines = com.glasslauncher.tv.data.Changelog.forVersion(ctx, current)
            // In the Inbox for a week (the bell's dot says so), unless it's wanted as a pop-up as before.
            if (lines.isNotEmpty() && st.whatsNewPopup) { delay(2000); if (dialog == null) dialog = WhatsNew(current, lines) }
            if (lines.isNotEmpty()) st.whatsNewAt = System.currentTimeMillis()
            st.seenVersion = current
        }
        // The Apple TV look, offered once: nobody's look changes by itself. After anything else that's open.
        if (Presets.offerApple(st.appleAsked, st.motion, st.pageLook) && !st.kidsMode) {
            delay(2500)
            while (dialog != null || screenIs != Screen.Home) delay(1000)
            st.appleAsked = true
            dialog = MenuDialog("A new look: Apple TV's", listOf(
                "Use the Apple TV look" to {
                    Presets.use(st, Presets.APPLE); Presets.tellLive(ctx, st)
                    toast(ctx, "The Apple TV look is on. To undo it: Settings › Look › More look settings")
                },
                "Keep mine" to { },
            ), sub = "Home, Live TV and Settings look and move as one")
        }
    }
    /** The tab of the page on, and whether a tab is selected (it keeps an auto-hidden top bar showing). */
    val tabFocus = remember { FocusRequester() }
    var tabFocused by remember { mutableStateOf(false) }
    /** Down on a tab, on a page with tabs: counted, the page takes the focus where it last had it. */
    var tabDown by remember { mutableIntStateOf(0) }
    /** The big picture's Play button, and the apps row: where the page starts, and where the apps are. */
    val heroFocus = remember { FocusRequester() }
    val appsFocus = remember { FocusRequester() }
    var onHero by remember { mutableStateOf(false) }
    val folderFocus = remember { FocusRequester() }
    var pickerFor by remember { mutableStateOf<AppEntry?>(null) }
    var folderOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val gearReq = remember { FocusRequester() }
    val bellReq = remember { FocusRequester() }
    // Just closed: focus can pass over the settings button on its way back, which must not open it again.
    var menuClosedAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var folderMoving by remember { mutableStateOf<String?>(null) }
    val tileFocus = remember { HashMap<String, FocusRequester>() }
    /** How far down the home page is (0..1): the clock, weather and settings button fade out under the rows. */
    val pageDown = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    /** How far the home page has moved up, in px: the big picture goes up with it (Settings › Home › Going down the page). */
    val pageOffset = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }

    // The current backdrop as a small bitmap: every glass surface refracts it. The page backdrop only
    // switches once the glass copy is ready, and both crossfade together, so the glass never lags behind.
    // Each a State of its own: the page backdrop and the glass read them where they draw (PageBackdrop, GlassPics),
    // so a slide change doesn't recompose this whole screen.
    val backImgsS = remember { mutableStateOf<Triple<ImageBitmap, ImageBitmap, ImageBitmap>?>(null) }
    var backImgs by backImgsS
    val prevImgsS = remember { mutableStateOf<Triple<ImageBitmap, ImageBitmap, ImageBitmap>?>(null) }
    var prevImgs by prevImgsS
    val shownBackdropS = remember { mutableStateOf<ImageBitmap?>(null) }
    var shownBackdrop by shownBackdropS
    val prevBackdropS = remember { mutableStateOf<ImageBitmap?>(null) }
    // Bumped when a new title's picture comes in, not when a sharper copy of the same one replaces it: the slow zoom
    // goes by this, so the swap doesn't start the picture's zoom over.
    val backdropSlide = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var prevBackdrop by prevBackdropS
    // The page's colour from that picture (BackdropTint), null for neutral.
    val pageTint = remember { mutableStateOf<Int?>(null) }
    // Which picture is on screen: the title text waits for it, so text and picture change together.
    val shownUrl = remember { mutableStateOf<String?>(null) }
    var fadeMs by remember { mutableIntStateOf(settings.transitionMs) }
    val mix = remember { androidx.compose.animation.core.Animatable(1f) }
    // 0 = crossfade; 1 / -1 = the new picture slides in from the right / left (Slide animation).
    val slideDirS = remember { mutableIntStateOf(0) }
    var slideDir by slideDirS
    // The slide's picture, its glass copies and the switch to them. The picture's address is collected here instead
    // of being a key of this effect: read as a key, every slide recomposed this whole screen. A new address still
    // cancels the work for the old one (collectLatest), as restarting the effect did.
    // The screen now, for the picture's long-running effect below: its keys don't include the screen, so read directly
    // there it kept the value from when the effect started.
    val screenNow = androidx.compose.runtime.rememberUpdatedState(screen)
    // Prime Video's motion: the picture of the card you've stopped on, prepared ahead exactly as the page prepares it
    // below (the same download, glass copies and baked picture, into the same caches), so it comes in on time.
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { FollowMotion.warm.value }.collectLatest { u ->
            if (u.isNullOrBlank()) return@collectLatest
            val res = SingletonImageLoader.get(ctx).execute(imgReq(ctx, if (settings.imageQuality == "high") sized(u, "w1280") else u))
            val src = (res as? SuccessResult)?.image?.toBitmap()?.asImageBitmap() ?: return@collectLatest
            withContext(Dispatchers.Default) {
                runCatching {
                    if (GlassCache.peek(u, settings.blurRadius) == null) GlassCache.fromBitmap(u, settings.blurRadius, src.asAndroidBitmap().let { b ->
                        if (b.config == android.graphics.Bitmap.Config.HARDWARE) b.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else b })
                    val tint = if (settings.backdropTint && !settings.highContrast) BackdropTint.of(src.asAndroidBitmap()) else null
                    val bk = u + "|" + settings.pageScale + "|" + settings.memTier + "|" + tint
                    val dm = ctx.resources.displayMetrics
                    val baked = BakeCache.get(bk, src) ?: bakeBackdrop(src, (dm.widthPixels * settings.pageScale).toInt(), (dm.heightPixels * settings.pageScale).toInt(), true, tint).also { BakeCache.put(bk, src, it) }
                    if (GlassHalf.peek(baked) == null) GlassHalf.of(baked)
                    baked.asAndroidBitmap().prepareToDraw()
                }
            }
        }
    }
    LaunchedEffect(settings.backdropTint, settings.highContrast, settings.blurRadius, settings.glassRes, settings.slideAnim, settings.pageScale, settings.memTier, settings.bgMode, settings.bgImage, settings.bgVideo, CustomBackground.aerial.value, CustomBackground.frameRev.intValue) {
        androidx.compose.runtime.snapshotFlow { backdropS.value }.collectLatest { backdrop ->
            GlassCache.res = settings.glassRes
            BakeCache.max = when (settings.memTier) { 0 -> 2; 2 -> 4; else -> 3 }
            backdropScale = settings.pageScale
            backdrop565 = settings.memTier == 0
            GlassCache.limit(settings.memTier)
            // Your own picture / video: it replaces every title's backdrop (one picture, so nothing changes per slide).
            val custom: String? = null
            // Prime Video's motion: the picture going to dark starts now, while the new one loads (FollowMotion); anything
            // else brings a dark picture back first.
            val goingDark = FollowMotion.url != null && FollowMotion.url == backdrop && screenNow.value == Screen.Home
            var darkAt = 0L
            val darkDone = kotlinx.coroutines.CompletableDeferred<Unit>()
            kotlinx.coroutines.CoroutineScope(currentCoroutineContext()).launch {
                val from = FollowMotion.out.floatValue
                val to = if (goingDark) 1f else 0f
                if (from != to) atOwnSpeed(settings.homeTvSpeed) { androidx.compose.animation.core.animate(from, to, animationSpec = tween(
                    ((if (goingDark) FollowMotion.OUT_MS else FollowMotion.IN_MS) * kotlin.math.abs(to - from)).toInt(), easing = androidx.compose.animation.core.LinearEasing)) { v, _ -> FollowMotion.out.floatValue = v } }
                darkAt = android.os.SystemClock.uptimeMillis()
                darkDone.complete(Unit)
                // Never left dark: no new picture (a failed download), the old one comes back.
                if (goingDark) {
                    delay(2_500)
                    if (FollowMotion.out.floatValue > 0f && shownUrl.value != backdrop)
                        androidx.compose.animation.core.animate(FollowMotion.out.floatValue, 0f, animationSpec = tween(FollowMotion.IN_MS)) { v, _ -> FollowMotion.out.floatValue = v }
                }
            }
            val u = custom ?: backdrop ?: return@collectLatest
            if (custom != null && shownUrl.value == custom && backImgs != null) return@collectLatest
            // Wait for both the full picture and its glass copy, then switch them in the same frame.
            // Originals are big downloads: if the original is not cached yet, show the 1280 px copy first
            // (fast) and swap in the original silently once it arrives.
            val loader = SingletonImageLoader.get(ctx)
            val t0 = android.os.SystemClock.uptimeMillis()
            fun bmpOf(r: coil3.request.ImageResult?) = (r as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
            var fullBmp: ImageBitmap? = null
            var upgrade: kotlinx.coroutines.Deferred<coil3.request.ImageResult?>? = null
            val high = settings.imageQuality == "high"
            // As Glassio starts: straight from the picture cache's file, past the queue (StartDisk).
            com.glasslauncher.tv.data.StartLog.mark("first picture asked")
            val pinnedBmp = GlassCache.pinnedFull[u] ?: withContext(StartDisk.thread) {
                StartDisk.read(loader, listOf(if (high) sized(u, "w1280") else u, sized(u, "w1280")), (1920 * backdropScale).toInt())
            }
            val orig = async { if (pinnedBmp != null) null else loader.execute(imgReq(ctx, if (high) sized(u, "w1280") else u)) }
            val next = kotlinx.coroutines.coroutineScope {
                // Glass copies: ready (prepared ahead), or made from the page picture itself once it is here.
                val g = async { GlassCache.peek(u, settings.blurRadius) }
                fullBmp = pinnedBmp ?: kotlinx.coroutines.withTimeoutOrNull(120) { bmpOf(orig.await()) }
                if (fullBmp == null && !high && sized(u, "w1280") != u) {
                    fullBmp = bmpOf(loader.execute(imgReq(ctx, sized(u, "w1280"))))
                    upgrade = orig
                } else if (fullBmp == null && app.browsing() && sized(u, "w780") != u) {
                    // Moving fast through the carousel and this picture isn't here yet: a small copy (a third of the
                    // download) goes on screen now, the full one replaces it silently when it arrives.
                    fullBmp = kotlinx.coroutines.withTimeoutOrNull(1500) { bmpOf(loader.execute(imgReq(ctx, sized(u, "w780")))) }
                    if (fullBmp != null) upgrade = orig else fullBmp = bmpOf(orig.await())
                } else if (fullBmp == null) fullBmp = bmpOf(orig.await())
                if (fullBmp != null) com.glasslauncher.tv.data.StartLog.mark(if (pinnedBmp != null) "first picture here (cache file or pinned)" else "first picture here (loader)")
                (g.await() ?: fullBmp?.let { fb -> withContext(Dispatchers.Default) { runCatching { GlassCache.fromBitmap(u, settings.blurRadius, fb.asAndroidBitmap().let { b ->
                    if (b.config == android.graphics.Bitmap.Config.HARDWARE) b.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else b }) }.getOrNull() } })
                    ?.let { Triple(it.blurred, it.sharp, it.heavy) }
            }
            // A slow or busy TV sometimes loses a download: try again (smaller copy) before giving up on this title.
            var tries = 0
            while (fullBmp == null && tries < 3) {
                delay(700L * (tries + 1))
                val res = loader.execute(imgReq(ctx, sized(u, "w1280")))
                fullBmp = bmpOf(res)
                if (fullBmp == null) com.glasslauncher.tv.data.Glog.w("Backdrop $u failed (try ${tries + 1})", (res as? coil3.request.ErrorResult)?.throwable)
                tries++
            }
            if (fullBmp == null) return@collectLatest
            com.glasslauncher.tv.data.StartLog.mark("first picture loaded, glass made")
            val first = backImgs == null
            // Changing title Quick (Settings › Home): the big picture's crossfade as on the streaming apps (measured from a
            // recording): 850 ms, a quick start that settles slowly.
            // Following the card you're on, Prime Video's motion: out to dark, then the new one in (FollowMotion).
            val snappy = FollowMotion.url == u && screenNow.value == Screen.Home
            val quickChange = !snappy && !app.browsing() && settings.heroChange == "quick" && screenNow.value == Screen.Home
            fadeMs = if (app.browsing()) 260 else if (quickChange) QUICK_CROSSFADE_MS else settings.transitionMs
            val dm = ctx.resources.displayMetrics
            val src = fullBmp
            // Slide: the side shade must stay put while pictures move, so it is drawn on top instead of baked in.
            val slide = false
            val tint = if (settings.backdropTint && !settings.highContrast) withContext(Dispatchers.Default) { BackdropTint.of(src.asAndroidBitmap()) } else null
            val bk = (if (slide) "$u|slide" else u) + "|" + settings.pageScale + "|" + settings.memTier + "|" + tint
            val baked = BakeCache.get(bk, src) ?: withContext(Dispatchers.Default) { bakeBackdrop(src, (dm.widthPixels * settings.pageScale).toInt(), (dm.heightPixels * settings.pageScale).toInt(), !slide, tint) }.also { BakeCache.put(bk, src, it) }
            if (GlassHalf.peek(baked) == null) withContext(Dispatchers.Default) { GlassHalf.of(baked) }
            // Its upload to the graphics chip, started now: on its first frame it would stall the crossfade (a TV
            // took a quarter of a second, so the fade was over almost as soon as it was seen).
            runCatching { baked.asAndroidBitmap().prepareToDraw() }
            androidx.compose.runtime.withFrameNanos { }
            com.glasslauncher.tv.data.StartLog.mark("first picture ready to show")
            if (com.glasslauncher.tv.data.Glog.timing) com.glasslauncher.tv.data.Glog.i("Slide ready in ${android.os.SystemClock.uptimeMillis() - t0} ms (${u.substringAfterLast('/')})")
            // Prime Video's: the new picture under the dark, once the old one is out and it has been dark a moment.
            if (snappy && goingDark) {
                darkDone.await()
                delay((FollowMotion.DARK_MS - (android.os.SystemClock.uptimeMillis() - darkAt)).coerceAtLeast(0))
            }
            // Page and glass fade in the same frames with the same timing, so the bar never runs ahead.
            prevImgs = backImgs
            prevBackdrop = shownBackdrop
            if (next != null) backImgs = next
            slideDir = if (slide && !first && prevBackdrop != null) SlideDir.dir else 0
            if (!first && next != null) mix.snapTo(0f)
            backdropSlide.intValue++
            shownBackdrop = baked
            pageTint.value = tint
            shownUrl.value = u
            val fadeFrom = android.os.SystemClock.uptimeMillis()
            try {
                if (first || next == null) mix.snapTo(1f)
                else if (snappy && goingDark) {
                    // Swapped under the dark, then back out of it over Prime Video's 180 ms.
                    mix.snapTo(1f)
                    atOwnSpeed(settings.homeTvSpeed) { androidx.compose.animation.core.animate(FollowMotion.out.floatValue, 0f, animationSpec = tween(FollowMotion.IN_MS,
                        easing = androidx.compose.animation.core.LinearEasing)) { v, _ -> FollowMotion.out.floatValue = v } }
                }
                // Quick: at its own speed (HomeMotion), whatever the TV's animation speed, unless Follow the TV's is on.
                else atOwnSpeed(!(quickChange || snappy) || settings.homeTvSpeed) { mix.animateTo(1f, tween(fadeMs, easing = when {
                    slideDir == 0 -> if (quickChange) FastOutSlowInEasing else androidx.compose.animation.core.LinearEasing
                    // Apple TV: a quick start that settles slowly.
                    settings.slideAnim == "apple" -> androidx.compose.animation.core.CubicBezierEasing(0.22f, 0.0f, 0.0f, 1.0f)
                    else -> FastOutSlowInEasing
                })) }
                if (com.glasslauncher.tv.data.Glog.timing) com.glasslauncher.tv.data.Glog.i("Crossfade ${if (quickChange) "quick" else "plain"} $fadeMs ms, took ${android.os.SystemClock.uptimeMillis() - fadeFrom} ms")
            } finally {
                // Also when this fade is cut short by the next slide: never leave the glass half faded with the
                // old layer underneath (every glass surface would then be drawn twice, translucent, on every frame).
                prevImgs = null
                prevBackdrop = null
                slideDir = 0
                withContext(kotlinx.coroutines.NonCancellable) { mix.snapTo(1f) }
                // A change that wasn't Prime Video's never leaves the picture dark.
                if (!(snappy && goingDark)) FollowMotion.out.floatValue = 0f
            }
            upgrade?.let { d -> bmpOf(d.await())?.let { hi ->
                val dm = ctx.resources.displayMetrics
                val b = withContext(Dispatchers.Default) { bakeBackdrop(hi, (dm.widthPixels * settings.pageScale).toInt(), (dm.heightPixels * settings.pageScale).toInt(), !slide, tint).also { GlassHalf.of(it) } }
                fadeMs = 0; shownBackdrop = b
            } }
        }
    }
    LaunchedEffect(app.homeRev.intValue) {
        folderOpen = false; folderMoving = null; pickerFor = null; dialog = null; movingPkg = null
        if (app.homeRev.intValue > 0) { menuOpen = false; inboxOpen = false }
    }
    LaunchedEffect(app.requestSettingsRev.intValue) {
        val c = app.requestSettings.intValue
        when {
            c == 100 -> { onScreen(Screen.Home); menuOpen = true; app.requestSettings.intValue = -1 }
            c == 101 -> { menuOpen = false; onScreen(Screen.Library); app.requestSettings.intValue = -1 }
            c == 102 -> { menuOpen = false; onScreen(Screen.LiveTv); app.requestSettings.intValue = -1 }
            c == 103 -> { menuOpen = false; onScreen(Screen.Following); app.requestSettings.intValue = -1 }
            c == 104 -> { menuOpen = false; onScreen(Screen.Today); app.requestSettings.intValue = -1 }
            c >= 0 -> { settingsCat = c; settingsTurn++; onScreen(Screen.Settings); app.requestSettings.intValue = -1 }
        }
    }
    // The menu opened: Live TV's and Following's pages read ahead, so either opens at once.
    LaunchedEffect(menuOpen) { if (menuOpen && settings.menuLive) prefetchLive(app) }
    LaunchedEffect(app.requestFolder.value) { if (app.requestFolder.value) { folderOpen = true; app.requestFolder.value = false } }
    // Back on the home screen: the library rows read again (at most once a minute).
    LaunchedEffect(screen) { if (screen == Screen.Home) withContext(Dispatchers.IO) { app.shelf.refreshLists() } }

    LaunchedEffect(screen) {
        // Back from a title's page: HomePage puts the focus back on its card, not on the big picture.
        if (screen == Screen.Home && restoreFocus != seenRestore) { seenRestore = restoreFocus; return@LaunchedEffect }
        // The big picture first. Tried for a few seconds: on a cold start it comes a moment after the screen. As it
        // starts, the system may hand the focus to the first thing on screen (the settings button) a moment later:
        // done once it has stayed where it belongs for half a second.
        if (screen == Screen.Home && restoreFocus == seenRestore) {
            delay(400)
            var held = 0
            repeat(50) {
                if (onHero) { if (++held >= 5) return@LaunchedEffect }
                else { held = 0; runCatching { heroFocus.requestFocus() } }
                delay(100)
            }
        }
    }
    // Back from the top bar (a tab, the buttons): down to the big picture.
    var topBarFocused by remember { mutableStateOf(false) }
    BackHandler(enabled = screen == Screen.Home && (tabFocused || topBarFocused) && !menuOpen) { runCatching { heroFocus.requestFocus() } }
    BackHandler(enabled = screen == Screen.Home && movingPkg != null) { movingPkg = null }
    BackHandler(enabled = settings.backSaver && screen == Screen.Home && movingPkg == null && !folderOpen && pickerFor == null && onHero) {
        // The first time it says what Back does here (and where to change it), and does nothing else.
        if (!settings.backSaverHinted) {
            settings.backSaverHinted = true
            toast(ctx, "Back on Home starts the screensaver. Press it again, or change it in Settings › Accounts and system › Screensaver")
        } else runCatching { ctx.startActivity(android.content.Intent(ctx, com.glasslauncher.tv.saver.ScreensaverActivity::class.java)) }
    }

    // Moving an app in the grid: ◀ ▶ one place, ▲ ▼ a row; OK puts it down.
    val onMoveKey: (KeyEvent) -> Boolean = { ev ->
        val p = movingPkg
        if (p == null) false
        else when {
            ev.isSelect -> { if (ev.type == KeyEventType.KeyUp) movingPkg = null; true }
            ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight || ev.key == Key.DirectionUp || ev.key == Key.DirectionDown -> {
                if (ev.type == KeyEventType.KeyDown) {
                    val n = settings.appsPerRow.coerceIn(APPS_MIN, APPS_MAX)
                    val delta = when (ev.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; Key.DirectionUp -> -n; else -> n }
                    if (p == FOLDER) {
                        val n = app.apps.ordered().size
                        val cur = settings.folderPos.let { if (it < 0 || it > n) n else it }
                        settings.folderPos = (cur + delta).coerceIn(0, n)
                    } else app.apps.moveVisible(p, delta)
                }
                true
            }
            else -> false
        }
    }

    val showMenu: (AppEntry, Boolean) -> Unit = showMenu@{ e, inFolder ->
        if (settings.kidsMode) return@showMenu     // Kids mode: no app menu (hide, move, change icon)
        dialog = appMenu(
            app, e, ctx,
            startMove = if (inFolder) ({ folderMoving = e.pkg }) else ({ movingPkg = e.pkg }),
            pickIcon = { pickerFor = e },
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val density = LocalDensity.current
        val rootW = with(density) { maxWidth.roundToPx() }
        val rootH = with(density) { maxHeight.roundToPx() }
        val s = maxWidth.value / 960f
        val screenHdp = maxHeight.value
        val still = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        // The pictures behind the glass (the menu, the folder, panels), from the page's picture.
        val pics = remember {
            androidx.compose.runtime.derivedStateOf {
                val b = backImgsS.value; val p = prevImgsS.value
                val pageSharp = if (PageGlass.on.value) GlassHalf.peek(shownBackdropS.value) else null
                GlassPics(b?.first, pageSharp ?: b?.second, b?.third,
                    p?.first, if (p != null) (GlassHalf.peek(prevBackdropS.value) ?: p.second) else null,
                    sharpIsPage = pageSharp != null, slide = slideDirS.intValue)
            }
        }
        HomeGround.pics = pics      // for Live TV's pages
        val env = GlassEnv(pics, rootW, rootH, settings.glassTint, settings.refraction, 1f, still, mix.asState(), still,
            slideKind = SLIDE_PUSH, pageNoSideShade = false, blur = still)
        val radius = settings.cornerRadius
        val metrics = remember(s, maxWidth, settings.dockScale) { DockMetrics(s, maxWidth.value, settings.dockScale) }

        // Prime Video's motion (Settings › Home › Motion) on every page under this.
        CompositionLocalProvider(LocalGlassEnv provides env, LocalScale provides s, LocalPrimeMotion provides (settings.primeMotion && !LocalReduceMotion.current)) {
            // The page's picture: the title's backdrop, the side and bottom shades painted in (bakeBackdrop).
            // The big picture's trailer (Settings › Home › Trailers): under the picture, which fades away once it plays.
            // Over: the picture back, then the trailer gone.
            val trailerDrawn = trailer != null && !folderOpen && screen == Screen.Home
            // Trailer mode Cinematic (Settings › Home): with sound, and once it has played a few seconds untouched, the page
            // fades away and the trailer has the screen; the next button brings the page back (and does nothing else).
            val cinematic = settings.trailerLook == "cinematic"
            LaunchedEffect(cinematic, trailer, trailerPlaying, onHero, screen, menuOpen, dialog, folderOpen, app.interaction.longValue) {
                cineHidden = false
                if (cinematic && trailer != null && trailerPlaying && onHero && screen == Screen.Home && !menuOpen && dialog == null && !folderOpen) {
                    delay(CINEMATIC_AFTER_MS)
                    cineHidden = true
                }
            }
            trailer?.let { id ->
                if (trailerDrawn) HeroTrailer(id, { trailerShown.value }, onPlaying = { trailerPlaying = true }, onWaiting = { trailerPlaying = false },
                    muted = !cinematic, shade = { cineAlpha.value }, onProgress = { trailerAt.floatValue = it }) {
                    trailerPlaying = false
                    scope.launch { delay(700); if (trailer == id) { trailer = null; trailerOver = true } }
                }
            }
            val motionOff = LocalReduceMotion.current
            val onHome = screen == Screen.Home
            // Under a tab's page (a solid page over all of it) once it has come in, and under Kids Home: not drawn at all.
            // Still painted it cost a weak TV's graphics chip about 7 ms every frame, for nothing seen (30 fps instead of 60).
            val tabOver = screen == Screen.Library || screen == Screen.LiveTv || screen == Screen.Following || screen == Screen.Search || screen == Screen.News
            var backdropCovered by remember { mutableStateOf(false) }
            LaunchedEffect(tabOver) { if (tabOver) { delay(700); backdropCovered = true } else backdropCovered = false }
            val kidsOwnHome = settings.kidsMode && settings.kidsHome
            // Prime Video's motion: Home goes out in 200 ms, its picture too (all but the title's name, TitleFlight), and
            // comes back after the page has gone (200 ms), in 400 ms. No sinking back.
            val primeNav = LocalPrimeMotion.current
            // Home's bar, back from a tab: there at once (the tab page's went at once). Read as the screen changes.
            val lastScreenSeen = remember { arrayOf(screen) }
            val homeBarSolid = remember { booleanArrayOf(false) }
            if (lastScreenSeen[0] != screen) { homeBarSolid[0] = screen == Screen.Home && screenIsTab(lastScreenSeen[0]); lastScreenSeen[0] = screen }
            val homeIn = screen == Screen.Home && !folderOpen
            val homeAlphaState = animateAtOwnSpeed(if (homeIn) 1f else 0f,
                if (!primeNav) tween(220, easing = Motion.EaseOut)
                else if (homeIn) tween(PrimePage.HOME_IN_MS, delayMillis = PrimePage.OUT_MS, easing = androidx.compose.animation.core.LinearEasing)
                else tween(PrimePage.OUT_MS, easing = PrimePage.OutEasing), settings.homeTvSpeed)
            val homeVisible by remember { androidx.compose.runtime.derivedStateOf { homeAlphaState.value > 0.001f } }
            if (!folderOpen && (screen != Screen.Title || primeNav && homeVisible) && !(tabOver && backdropCovered) && !kidsOwnHome && DebugHide.intValue and 1 == 0) PageBackdrop(prevBackdropS, shownBackdropS, slideDirS, mix, "fade", backdropSlide,
                slowZoom = !motionOff && settings.slowZoom in setOf("hero", "both"),
                lift = { if (onHome && settings.heroScroll == "away") pageOffset.floatValue else 0f }) {
                (if (trailerDrawn) 1f - trailerShown.value else 1f) * (if (primeNav) homeAlphaState.value else 1f)
            }

            // Kept under a title's page opened from Home (its row, its scroll stay as they were).
            if (homeVisible || (screen == Screen.Home && !folderOpen) || (screen == Screen.Title && titleFrom == Screen.Home)) Box(
                Modifier.fillMaxSize().graphicsLayer {
                    // (Prime Video's motion: the page and the bar each fade on their own, below.)
                    alpha = (if (primeNav) 1f else homeAlphaState.value) * cineAlpha.value
                    // Another page coming over it: Home sinks back a little as it fades (none with Reduce motion, nor Prime Video's).
                    if (!motionOff && !primeNav) { val k = 0.96f + 0.04f * homeAlphaState.value; scaleX = k; scaleY = k }
                }
                    .focusProperties { canFocus = screen == Screen.Home && pickerFor == null && !folderOpen && !menuOpen && !inboxOpen && !welcomeOn && !Handoff.cardOn.value && RowHere.open.value == null }
                    .onPreviewKeyEvent { ev ->
                        when {
                            // OK plays the title (as on its page); any other button brings the page back, and does nothing else.
                            cineHidden && ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown -> {
                                val t = trailerItem
                                if (ev.isSelect && t != null && NuvioLaunch.playable(ctx, settings)) NuvioLaunch.play(ctx, settings, app.http, app.cw.items.value.firstOrNull { it.key == t.key } ?: t)
                                cineHidden = false; cineSwallowUp = true; true
                            }
                            cineSwallowUp && ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp -> { cineSwallowUp = false; true }
                            else -> false
                        }
                    }
            ) {
                Box(Modifier.fillMaxSize().graphicsLayer { if (primeNav) alpha = homeAlphaState.value }) {
                // A kids profile: its own Home (mockup 34); the grown-ups' way out is the profile menu, behind the PIN.
                if (settings.kidsMode && settings.kidsHome) {
                    LaunchedEffect(Unit) { backdrop = null; trailer = null; trailerItem = null }
                    CompositionLocalProvider(LocalTheme provides homeTheme()) {
                    KidsHome(app, s, heroFocus, active = screen == Screen.Home && !folderOpen && !menuOpen && dialog == null, onTitle = openTitle,
                        onGrownUps = { openWho() })
                    }
                } else CompositionLocalProvider(LocalTheme provides homeTheme()) { HomePage(
                    app, s, screenHdp, visible = screen == Screen.Home && !folderOpen, paused = screen != Screen.Home,
                    heroFocus = heroFocus, appsFocus = appsFocus, folderFocus = folderFocus, tileFocus = tileFocus,
                    movingPkg = movingPkg, onMoveKey = onMoveKey, shownUrl = shownUrl, tint = pageTint, onBackdrop = { backdrop = it },
                    onHeroFocus = { onHero = it }, onDialog = { dialog = it },
                    onAppMenu = { showMenu(it, false) },
                    onFolder = { folderOpen = true },
                    onFolderMenu = { dialog = MenuDialog("Apps", listOf(
                        "Open" to { folderOpen = true },
                        "Move" to { movingPkg = FOLDER },
                        "Hide from the apps row" to {
                            settings.showFolder = false
                            scope.launch { delay(80); runCatching { appsFocus.requestFocus() } }
                            com.glasslauncher.tv.ui.toast(ctx, "Apps folder hidden. Show it again: Settings › Home › Apps and icons")
                        },
                    ), card = true) },
                    onLibrary = { onScreen(Screen.Library) },
                    onTrailer = { id, t -> trailer = id; trailerItem = t; trailerPlaying = false; if (id != null) trailerOver = false }, trailerOver = trailerOver,
                    down = pageDown,
                    pageOffset = pageOffset,
                    tabFocus = tabFocus,
                    onTitle = openTitle,
                    restoreFocus = restoreFocus,
                    onToday = { onScreen(Screen.Today) },
                ) }
                }
                // Settings › Home › Hide the top bar: out of the way on Home until you go up to it, as on Apple TV.
                val barShown = TopBarRules.shown(settings.topAutoHide, topBarFocused || tabFocused)
                if (DebugHide.intValue and 4 == 0) Box(Modifier.fillMaxWidth().align(Alignment.TopStart).topBarReveal(barShown, s).graphicsLayer {
                    // Prime Video's motion: between Home and a tab the bar stays (this one goes, the tab page's is there at
                    // once, and back); elsewhere it goes and comes with Home.
                    val bar = if (!primeNav) 1f else if (screenIsTab(screen)) 0f else if (homeBarSolid[0]) 1f else homeAlphaState.value
                    alpha = (1f - pageDown.floatValue) * bar
                }) {
                    // So the clock, tabs and weather read on a bright picture too.
                    Box(Modifier.fillMaxWidth().height((64 * s).dp).background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 1f to Color.Transparent)))
                    CompositionLocalProvider(LocalTopNames provides settings.topNames) {
                    TopBar(app, s, gearReq, bellReq, onSettings = { onScreen(Screen.Settings) }, onMenu = { pressed ->
                        // Kids mode: the menu only when asked for (OK on the button), and after the PIN.
                        if (settings.kidsMode) { if (pressed && !menuOpen) askPin { menuOpen = true } }
                        else if (!menuOpen && (pressed || android.os.SystemClock.uptimeMillis() - menuClosedAt > 400)) menuOpen = true
                    }, modifier = Modifier.fillMaxWidth().onFocusChanged { topBarFocused = it.hasFocus },
                        onProfile = { openWho() },
                        onQuick = { dialog = QuickPanelState },
                        // Motion › Apple TV: one button for all four, Settings one press down. (Kids mode keeps its own, behind the PIN.)
                        onMine = if (!appleMotion() || settings.kidsMode) null else ({ dialog = MenuDialog(app.profiles.current().name, buildList {
                            add("Who's watching" to { openWho() })
                            add("Settings" to { onScreen(Screen.Settings) })
                            add("Quick panel" to { dialog = QuickPanelState })
                            if (settings.menuMode != "off") add("Menu" to { menuOpen = true })
                        }) }), keepShown = tabFocused, onInbox = { inboxOpen = true })
                    }
                    TabBar(app, Screen.Home, s, tabFocus, Modifier.align(Alignment.TopCenter).padding(top = (17 * s).dp),
                        // Down: back into the page where you were (Play), as on Apple TV, not whatever happens to be under the tab.
                        onFocus = { tabFocused = it }, onDown = { runCatching { heroFocus.requestFocus() } }) { to -> if (to == Screen.Search) SearchFilter.now.value = "all"; SearchFilter.backTo.value = ""; if (to == Screen.Home) runCatching { heroFocus.requestFocus() } else onScreen(to) }
                    // A followed team playing now: its score under the tabs, going with them as the page scrolls
                    // (Settings › Home › Live match ticker).
                    if (settings.homeTicker) MatchTicker(app, s, Modifier.align(Alignment.TopCenter).padding(top = (50 * s).dp))
                }
            }
            // Cinematic: over the trailer, the title's logo at the top left and Play at the bottom left (as on its page).
            val cineItem = trailerItem
            if (cineItem != null && screen == Screen.Home && cineAlpha.value < 0.999f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - cineAlpha.value }) {
                Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent), center = androidx.compose.ui.geometry.Offset.Zero, radius = 900f)))
                Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(0f, Float.POSITIVE_INFINITY), radius = 900f)))
                Box(Modifier.padding(start = (EDGE * s).dp, top = (26 * s).dp).width((220 * s).dp)) { Title(cineItem, settings.titleMode.takeIf { it != "hidden" } ?: "text", settings.titleScale * 0.7f, s) }
                Column(Modifier.align(Alignment.BottomStart).padding(start = (EDGE * s).dp, bottom = (26 * s).dp), verticalArrangement = Arrangement.spacedBy((5 * s).dp)) {
                    val cwNow by app.cw.items.collectAsState()
                    val r = cwNow.firstOrNull { it.key == cineItem.key }
                    if (NuvioLaunch.playable(ctx, settings)) Row(Modifier.height((30 * s).dp).clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = (18 * s).dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        PlayGlyph(Modifier.size((9 * s).dp), Ds.Ink)
                        Spacer(Modifier.width((7 * s).dp))
                        Text(if (r != null) (if (r.upNext) "Play" else "Resume") + (r.sub.takeIf { it.isNotBlank() }?.let { " $it" } ?: "") else "Play",
                            color = Ds.Ink, fontSize = (11.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Text(Lang.tr("Any other button: back to the page"), color = Color.White.copy(alpha = 0.6f), fontSize = (7.5f * s).sp, fontWeight = FontWeight.SemiBold)
                }
                CinematicChrome({ trailerAt.floatValue }, { 1f }, s)
            }
            // The folder: the blurred page fades in under it and the panel grows a little as it comes; Back, the reverse.
            Presence(if (folderOpen) true else null, if (motionOff) Motion.PLAIN_MS else 260, if (motionOff) Motion.PLAIN_MS else 200, Modifier.fillMaxSize(),
                transform = { k, _ -> alpha = k; if (!motionOff) { val sc = 0.97f + 0.03f * k; scaleX = sc; scaleY = sc } }) {
                Box(Modifier.fillMaxSize()) {
                FolderOverlay(
                    app, s, metrics, radius, screenHdp,
                    moving = folderMoving, onMoveDone = { folderMoving = null }, blocked = pickerFor != null,
                    onMenu = { showMenu(it, true) },
                    onClose = {
                        folderMoving = null
                        folderOpen = false
                        scope.launch { delay(150); runCatching { folderFocus.requestFocus() } }
                    },
                )
                }
            }
            if (screen == Screen.Home && !folderOpen) UpdateBanner(app, s, Modifier.align(Alignment.TopEnd).padding(end = (34 * s).dp))
            // The menu slides in by itself; on closing it slides back out to the right as it fades.
            val menuSlide = with(androidx.compose.ui.platform.LocalDensity.current) { (40 * s).dp.toPx() }
            Presence(if (screen == Screen.Home && menuOpen) true else null, 0, if (motionOff) Motion.PLAIN_MS else 200, Modifier.align(Alignment.TopEnd),
                transform = { k, leaving -> if (leaving) { alpha = k; if (!motionOff) translationX = (1f - k) * menuSlide } }) {
            SideMenu(
                app, s,
                onClose = {
                    menuClosedAt = android.os.SystemClock.uptimeMillis()
                    menuOpen = false
                    scope.launch { delay(30); runCatching { heroFocus.requestFocus() } }
                },
                onLibrary = { menuClosedAt = android.os.SystemClock.uptimeMillis(); menuOpen = false; onScreen(Screen.Library) },
                onLiveTv = { menuClosedAt = android.os.SystemClock.uptimeMillis(); menuOpen = false; onScreen(Screen.LiveTv) },
                onFollowing = { menuClosedAt = android.os.SystemClock.uptimeMillis(); menuOpen = false; onScreen(Screen.Following) },
                onSettings = { menuClosedAt = android.os.SystemClock.uptimeMillis(); menuOpen = false; onScreen(Screen.Settings) },
                onToday = { menuClosedAt = android.os.SystemClock.uptimeMillis(); menuOpen = false; onScreen(Screen.Today) },
            )
            }
            PageLayer(if (screen == Screen.Settings) Screen.Settings else null, motionOff) {
                // Asked for while it's open: made again on that page.
                key(settingsTurn) { SettingsScreen(app, if (settingsCat == 0) SettingsAsk.lastCat else settingsCat) { settingsCat = 0; onScreen(Screen.Home) } }
            }
            PageLayer(if (screen == Screen.Today || screen == Screen.Title && titleFrom == Screen.Today) Screen.Today else null, motionOff) {
                Box(Modifier.fillMaxSize().focusProperties { canFocus = screen != Screen.Title }) {
                    TodayScreen(app, active = screen == Screen.Today, onTitle = openTitle) { onScreen(Screen.Home) }
                }
            }
            // The pages with tabs: the bar above them, the page below it.
            // (Library and Search stay there under a title's page opened from them, as they were.)
            val tabPageNow = if (screen == Screen.Title) titleFrom else screen
            val themeNow = LocalTheme.current
            val isTab = tabPageNow == Screen.Library || tabPageNow == Screen.LiveTv || tabPageNow == Screen.Following || tabPageNow == Screen.Search || tabPageNow == Screen.News
            // Prime Video's motion: one layer for all the tabs' pages, so the bar stays as the page under it changes (below).
            val lastTab = remember { mutableStateOf(Screen.Library) }
            var pageBarFocused by remember { mutableStateOf(false) }
            // (Arriving by the tabs, Prime Video's motion: shown from the start, as the bar you were on just was; it took
            // its tab a moment later and slid in, the bar gone for a beat.)
            val pageBarShown = TopBarRules.shown(settings.topAutoHide, pageBarFocused || primeNav && TabHandoff.barFocused)
            val backFromPage: () -> Unit = {
                if (TopBarRules.backToBar(settings.topAutoHide, pageBarFocused)) runCatching { tabFocus.requestFocus() } else onScreen(Screen.Home)
            }
            // The tabs' bar, and what scrolls up behind it: in the page's own colour, so nothing reads through them and the
            // colour runs on up (My List); Live TV's picture fades up into them under a soft shade, as Home's does.
            @Composable fun androidx.compose.foundation.layout.BoxScope.pageBar(tabPage: Screen) {
                Box(Modifier.fillMaxWidth().height(((if (tabPage == Screen.LiveTv) 64 else 58) * s).dp).topBarReveal(pageBarShown, s).drawBehind {
                    drawRect(if (tabPage == Screen.LiveTv || tabPage == Screen.Following && MatchdayTop.shown.value || themeNow.glass) Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 1f to Color.Transparent)
                        else Brush.verticalGradient(0.72f to (if (tabPage == Screen.Library) TabPageTint.color.value?.value ?: themeNow.bg else themeNow.bg), 1f to Color.Transparent))
                })
                TabBar(app, screen, s, tabFocus, Modifier.align(Alignment.TopCenter).padding(top = (14 * s).dp).topBarReveal(pageBarShown, s),
                    onFocus = { pageBarFocused = it }, onDown = { tabDown++ }) { to -> if (to == Screen.Search) SearchFilter.now.value = "all"; SearchFilter.backTo.value = ""; onScreen(to) }
            }
            if (isTab) lastTab.value = tabPageNow
            PageLayer(if (!isTab) null else if (primeNav) Screen.Library else tabPageNow, motionOff) { layerTab -> val tabPage = if (primeNav) lastTab.value else layerTab; Box(
                // My List's colour (its selected poster's) runs up behind the tabs too, as Home's picture does.
                Modifier.fillMaxSize().then(if (tabPage == Screen.LiveTv) Modifier.background(themeNow.bg) else Modifier.themeGround()).drawBehind { if (tabPage == Screen.Library) TabPageTint.color.value?.value?.let { drawRect(it) } }.focusProperties { canFocus = screen != Screen.Title && FollowHere.pages.isEmpty() },
            ) {
                val onTop = screen != Screen.Title
                // Live TV's picture runs up behind the tabs; the others start under them.
                // (Prime Video's motion: another tab's page fades out, then the new one in, under the bar.)
                // (The page drawn is the one PrimePresence shows: the one before, until it has gone.)
                @Composable fun tabBody(page: Screen, content: @Composable (Screen) -> Unit) =
                    if (primeNav) PrimePresence(page, title = false, firstAtOnce = true) { content(it) } else content(page)
                tabBody(tabPage) { tabPage ->
                Box(Modifier.fillMaxSize().padding(top = if (tabPage == Screen.LiveTv || tabPage == Screen.Following && settings.sportPage) 0.dp else (48 * s).dp)) {
                    if (tabPage == Screen.Library) Held { LibraryScreen(app, active = onTop, downAsk = tabDown, toTabs = tabFocus, onBrowse = { SearchFilter.now.value = "all"; SearchFilter.backTo.value = ""; onScreen(Screen.Search) }, onTitle = openTitle) { if (onTop) backFromPage() } }
                    if (tabPage == Screen.LiveTv) LiveTvScreen(app, downAsk = tabDown, toTabs = tabFocus, onClose = backFromPage, onFollowing = { onScreen(Screen.Following) },
                        onSearch = { onScreen(Screen.Search) })
                    if (tabPage == Screen.Following) FollowingScreen(app, downAsk = tabDown, toTabs = tabFocus) { backFromPage() }
                    if (tabPage == Screen.News) Held { NewsScreen(app, downAsk = tabDown, toTabs = tabFocus) { backFromPage() } }
                    if (tabPage == Screen.Search) Held { SearchPage(app, s, searchQuery, active = onTop, downAsk = tabDown, toTabs = tabFocus, onClose = backFromPage, onTitle = openTitle) }
                }
                }
                // What scrolls up goes behind the tabs: in the page's own colour, so nothing reads through them and the
                // colour runs on up (My List); Live TV's picture fades up into them under a soft shade, as Home's does.
                if (onTop && !primeNav) pageBar(tabPage)
            } }
            // Prime Video's motion: the bar over the tabs' pages, not fading with them (there at once, from Home and back).
            if (primeNav && isTab && screen != Screen.Title) Box(Modifier.fillMaxSize().focusProperties { canFocus = FollowHere.pages.isEmpty() }) { pageBar(lastTab.value) }
            // Following's pages (a team's, choosing who to follow) over the tab they were opened on; they go with it.
            LaunchedEffect(screen) { FollowHere.leave() }
            FollowHost(app, motionOff)
            // A row opened as a page (the card sheet's See all), over Home; a title opens over it, and Back from that comes back here.
            PageLayer(if (screen == Screen.Home || screen == Screen.Title && titleFrom == Screen.Home) RowHere.open.value else null, motionOff) { ask ->
                Held { RowPage(app, s, ask, active = screen == Screen.Home, onTitle = openTitle) { RowHere.open.value = null; scope.launch { delay(if (motionOff) 60 else 450); runCatching { (RowHere.back ?: heroFocus).requestFocus() } } } }
            }
            PageLayer(if (screen == Screen.Title) titleStack.lastOrNull() else null, motionOff, origin = titleOrigin, title = true) { t ->
                androidx.compose.runtime.key(t.key) {
                    // A genre's or a person's page goes on the same stack (Back and the titles opened from it work the same).
                    Held { if (com.glasslauncher.tv.data.Browse.isPage(t)) BrowsePage(app, t, s, onClose = closeTitle, onOpen = openTitle)
                    else TitlePage(app, t, s, onClose = closeTitle, onOpen = openTitle, onDialog = { dialog = it }) }
                }
            }
            // The card's picture growing into the page (Apple TV's), over the page as it settles in.
            CardFlightHost()
            // Prime Video's: the title's name gliding between Home and its page.
            if (primeNav) TitleFlightHost(s, TitleFlight.Look(settings.titleMode.takeIf { it != "hidden" } ?: "text", settings.titleScale * 1.05f, LocalTheme.current.light))
            // The icon picker and the welcome: they settle in and leave like the other pages.
            Presence(pickerFor, if (motionOff) Motion.PLAIN_MS else 300, if (motionOff) Motion.PLAIN_MS else 200, Modifier.fillMaxSize(),
                transform = { k, _ -> alpha = k; if (!motionOff) { val sc = 0.97f + 0.03f * k; scaleX = sc; scaleY = sc } }) { e ->
                IconPicker(
                    app, e,
                    onPhone = { settingsCat = PHONE_CATEGORY; onScreen(Screen.Settings) },
                    onClose = {
                        val back = tileFocus[e.pkg] ?: appsFocus
                        pickerFor = null
                        scope.launch { delay(200); runCatching { back.requestFocus() } }
                    },
                )
            }
            Presence(if (welcomeOn && screen == Screen.Home) true else null, if (motionOff) Motion.PLAIN_MS else 420, if (motionOff) Motion.PLAIN_MS else 240, Modifier.fillMaxSize(),
                transform = { k, _ -> alpha = k }) {
                Welcome(app, s, welcomeStep, onSettings = { settingsCat = it; onScreen(Screen.Settings) }) { settings.welcomeDone = true; welcomeOn = false; scope.launch { delay(120); runCatching { heroFocus.requestFocus() } } }
            }
            DialogHost(dialog) { dialog = null }
            // Music playing (Settings › Music): the island at the top of the home screen.
            if (screen == Screen.Home && settings.musicOn && settings.islandHome && !MusicUi.forced.value) MusicIsland(app, s)
            if (MusicUi.fullOpen.value) NowPlayingScreen(s) { MusicUi.fullOpen.value = false }
            // A locked app's code window, over everything.
            AppLockHost(app, s, settings.menuStyle)
            // The inbox: it slides in at the right, the page dimmed.
            InboxWatch(app)
            Presence(if (inboxOpen && screen == Screen.Home) true else null, if (motionOff) Motion.PLAIN_MS else 280, if (motionOff) Motion.PLAIN_MS else 200, Modifier.fillMaxSize(),
                transform = { k, _ -> alpha = k; if (!motionOff) translationX = (1f - k) * 40 * this.density }) {
                // Closed: back on the bell it was opened from. (On the menu button, as before, the menu opened at once.)
                InboxPanel(app, s, onTitle = openTitle) { inboxOpen = false; scope.launch { delay(60); runCatching { bellReq.requestFocus() } } }
            }
            // Back from watching: what's next for it.
            if (screen == Screen.Home) UpNextHost(app, s, heroFocus)
            // Play: "Opening in Nuvio" over everything until the app is up.
            HandoffHost(s)
            // As Glassio starts: its name, then Welcome back.
            OpeningHost(app, s) { openWho() }
            if (whoOpen) WhoIsWatching(app, s, onClose = { whoOpen = false },
                onPick = { to -> whoOpen = false; val now = app.profiles.current(); if (to.id != now.id) { if (now.kids) askPin { switchProfile(app, ctx, to) } else switchProfile(app, ctx, to) } },
                onMore = { whoOpen = false; scope.launch { delay(120); dialog = profileMenu(app, ctx, askPin) { d -> scope.launch { delay(80); dialog = d } } } })
        }
    }
}

/**
 * Who's watching (the top bar's profile button): each profile (✓ the one on), then adding one. Leaving a kids profile
 * asks for the PIN; a kids profile can't be made without one. [show] opens the next dialog (after this one has gone).
 */
/**
 * Who's watching, as on Apple TV: the profiles as big round avatars in a row on a screen of their own, the one on
 * selected first; selected, an avatar lifts. Add a profile (not from a kids profile): the menu's ways to add one.
 */
@Composable
private fun WhoIsWatching(app: GlassApp, s: Float, onClose: () -> Unit, onPick: (com.glasslauncher.tv.data.HomeProfiles.Profile) -> Unit, onMore: () -> Unit) {
    val all = remember { app.profiles.all() }
    val now = remember { app.profiles.current() }
    val th = LocalTheme.current
    val first = remember { FocusRequester() }
    val colors = listOf(Color(0xFF3A7BFF), Color(0xFFFF6B5E), Color(0xFF34C759), Color(0xFFFFB020), Color(0xFFAF52DE), Color(0xFF00C7BE))
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(th.bg.copy(alpha = 0.96f)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(Lang.tr("Who's watching?"), color = th.ink, fontSize = (26 * s).sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height((34 * s).dp))
                Row(horizontalArrangement = Arrangement.spacedBy((30 * s).dp)) {
                    all.forEachIndexed { i, pr ->
                        WhoAvatar(pr.name.take(1).uppercase(), pr.name, if (pr.kids) Lang.tr("Kids") else "", colors[i % colors.size], s,
                            if (pr.id == now.id) Modifier.focusRequester(first) else Modifier) { onPick(pr) }
                    }
                    if (!now.kids) WhoAvatar("+", Lang.tr("Add profile"), "", th.surfaceHi, s, Modifier) { onMore() }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

/** One avatar of Who's watching: a big circle with the first letter, the name under it; selected, it lifts. */
@Composable
private fun WhoAvatar(letter: String, name: String, tag: String, color: Color, s: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val k by animateFloatAsState(if (focused && !LocalReduceMotion.current) 1.12f else 1f, tween(200), label = "who")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier.size((96 * s).dp).graphicsLayer { scaleX = k; scaleY = k }.then(if (focused) Modifier.drawBehind { drawCardShadow() } else Modifier)
            .onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Text(letter, color = Color.White, fontSize = (38 * s).sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height((14 * s).dp))
        Text(name, color = if (focused) th.ink else th.ink.copy(alpha = 0.6f), fontSize = (12 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (tag.isNotEmpty()) Text(tag, color = th.text2, fontSize = (9 * s).sp)
    }
}

/** Another profile on: Live TV follows, Continue watching and the rows are read again, back to the top of Home. */
internal fun switchProfile(app: GlassApp, ctx: android.content.Context, to: com.glasslauncher.tv.data.HomeProfiles.Profile) {
    app.profiles.switchTo(to.id)
    // Live TV follows: its profile of that name (favorites, history) comes on too.
    Thread { com.glasslauncher.tv.live.LiveHome.followProfile(ctx, to.name, to.kids) }.start()
    app.cw.rebuild(); app.cw.syncNuvioNow(); app.cw.syncStremioNow(); app.cw.syncTraktNow()
    app.shelf.rebuild()
    app.homeRev.intValue++      // back to the top of Home
    toast(ctx, "${to.name}" + if (to.kids) " · Kids mode" else "")
}

internal fun profileMenu(app: GlassApp, ctx: android.content.Context, askPin: (() -> Unit) -> Unit, show: (DialogState) -> Unit): MenuDialog {
    val p = app.profiles
    val now = p.current()
    fun switch(to: com.glasslauncher.tv.data.HomeProfiles.Profile) = switchProfile(app, ctx, to)
    val options = ArrayList<Pair<String, () -> Unit>>()
    for (pr in p.all()) {
        options += ((if (pr.id == now.id) "✓  " else "     ") + pr.name + if (pr.kids) "  (Kids)" else "") to {
            if (pr.id != now.id) { if (now.kids) askPin { switch(pr) } else switch(pr) }
        }
    }
    if (!now.kids) {
        options += "Add a profile" to {
            show(TextEntry("New profile", "", "A name, e.g. Sam") { name -> p.add(name, false).let { toast(ctx, "${it.name} added: choose it here to use it") } })
        }
        options += "Add a kids profile" to {
            show(TextEntry("New kids profile", "Kids", "A name") { name ->
                val add = { val k = p.add(name, true); toast(ctx, "${k.name} added: family titles and the apps you choose (Settings › Home)") }
                if (app.settings.homePin.length == 4) add()
                else show(TextEntry("Home PIN (4 digits)", "", "Asked to leave Kids mode", secret = true, digits = 4) { pin ->
                    if (pin.trim().matches(Regex("\\d{4}"))) { app.settings.homePin = pin.trim(); add() } else toast(ctx, "The PIN must be 4 digits: no kids profile added")
                })
            })
        }
    }
    return MenuDialog("Who's watching?", options)
}

/** An app's tile at the top of its menu. */
@Composable
internal fun AppHead(app: GlassApp, e: AppEntry) {
    val art by androidx.compose.runtime.produceState(app.apps.cachedArtwork(e), e.pkg, app.apps.artLook) { value = app.apps.artwork(e) }
    Box(Modifier.width(96.dp).height(60.dp).clip(RoundedCornerShape(9.dp)).background(if (app.settings.tileStyle == "bow") Color.White else Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
        art?.let { IconArt(it, e.label, app.settings.tileStyle, 0.6f) }
    }
}

private fun appMenu(
    app: GlassApp, e: AppEntry, ctx: android.content.Context,
    startMove: (() -> Unit)?, pickIcon: () -> Unit,
): DialogState {
    val hidden = e.pkg in app.settings.hiddenApps
    val opts = mutableListOf<Pair<String, () -> Unit>>()
    opts += "Open" to { com.glasslauncher.tv.ui.AppLock.open(app, ctx, e) }
    if (startMove != null) opts += "Move" to startMove
    opts += "Change icon" to pickIcon
    // App lock (Settings › Home › Apps and icons): unlocking asks for the code.
    opts += (if (com.glasslauncher.tv.ui.AppLock.locked(app, e.pkg)) "Unlock" else "Lock") to { com.glasslauncher.tv.ui.AppLock.toggle(app, ctx, e) }
    opts += "App info" to {
        runCatching {
            ctx.startActivity(
                Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${e.pkg}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { toast(ctx, "App info is not available on this device") }
    }
    opts += (if (hidden) "Show in dock" else "Hide") to { app.apps.toggleHidden(e.pkg) }
    return MenuDialog(e.label, opts, card = true, head = { AppHead(app, e) })
}

/** The picture a title shows: the Settings choice, or the one picked for it with a long press. */
internal fun withArtwork(i: HeroItem, choice: String, pick: String?): HeroItem {
    val chosen = pick?.takeIf { it.isNotBlank() } ?: when (choice) {
        "second" -> i.gallery.getOrNull(1)
        "best" -> i.bestArt.takeIf { it.isNotBlank() }
        "addon" -> i.addonArt.takeIf { it.isNotBlank() }
        else -> null
    }
    if (chosen == null || chosen == i.background) return i
    return i.copy(background = chosen, gallery = (listOf(chosen) + i.gallery).distinct())
}

/** Every picture a long press cycles through: TMDB backdrops, the highest-resolution one, the add-on's own. */
internal fun artOptions(i: HeroItem): List<String> =
    (listOf(i.background) + i.gallery + listOf(i.bestArt, i.addonArt)).filter { it.isNotBlank() }.distinct()

/** Play triangle drawn as a path: crisp at any size, optically centred. */
@Composable
internal fun PlayGlyph(modifier: Modifier, color: Color) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width; val h = size.height
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.14f, h * 0.06f); lineTo(w * 0.94f, h * 0.5f); lineTo(w * 0.14f, h * 0.94f); close()
        }
        drawPath(path, color)
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.10f,
            join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

/** The last few baked backdrops (~8 MB each), keyed by picture and source bitmap. */
/**
 * Half-size copy of a baked page picture, for the clear glass: sharp (2x, not 4x, enlargement like the old
 * 480 px copy) and lined up exactly with the page, at a quarter of the texture reading a full-size copy costs.
 */
/** Test switch (adb extra page_glass): clear glass from the page picture, or from the small GlassCache copy. */
object PageGlass { val on = mutableStateOf(true) }

private object GlassHalf {
    private val map = java.util.WeakHashMap<ImageBitmap, ImageBitmap>()
    @Synchronized fun peek(b: ImageBitmap?): ImageBitmap? = b?.let { map[it] }
    fun of(b: ImageBitmap): ImageBitmap {
        peek(b)?.let { return it }
        val a = b.asAndroidBitmap()
        val h = immutable(android.graphics.Bitmap.createScaledBitmap(a, a.width / 2, a.height / 2, true)).asImageBitmap()
        synchronized(this) { map[b] = h }
        return h
    }
}

/** Low memory: drop the prepared backdrops (the one on screen stays referenced by the page). */
fun trimPageCaches() { BakeCache.clear() }

private object BakeCache {
    /** How many prepared backdrops to keep (by memory tier: 2 / 3 / 4). */
    @Volatile var max = 4
    @Synchronized fun clear() = map.clear()
    private val map = object : LinkedHashMap<String, Pair<Int, ImageBitmap>>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Int, ImageBitmap>>?) = size > max
    }
    @Synchronized fun get(url: String, src: ImageBitmap): ImageBitmap? =
        map[url]?.takeIf { it.first == src.width * 10000 + src.height }?.second
    @Synchronized fun put(url: String, src: ImageBitmap, baked: ImageBitmap) { map[url] = (src.width * 10000 + src.height) to baked }
}

/**
 * The backdrop scaled to the screen (centre crop) with the two scrims painted in, as one bitmap.
 * Done once per picture on a background thread; drawing it is then a single full-screen copy.
 */
@Volatile private var backdrop565 = false

private fun bakeBackdrop(src: ImageBitmap, w: Int, h: Int, hScrim: Boolean = true, tint: Int? = null): ImageBitmap {
    var bmp = src.asAndroidBitmap()
    if (bmp.config == android.graphics.Bitmap.Config.HARDWARE) bmp = bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
    // Performance (small memory tier): 16-bit colour, dithered. Half the memory and half the GPU reads per frame.
    val out = android.graphics.Bitmap.createBitmap(w, h, if (backdrop565) android.graphics.Bitmap.Config.RGB_565 else android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(out)
    val scale = maxOf(w / bmp.width.toFloat(), h / bmp.height.toFloat())
    val dw = bmp.width * scale; val dh = bmp.height * scale
    val dst = android.graphics.RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f)
    c.drawBitmap(bmp, null, dst, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.DITHER_FLAG))
    val p = android.graphics.Paint(android.graphics.Paint.DITHER_FLAG)
    p.shader = android.graphics.LinearGradient(0f, 0f, w * 0.62f, 0f, 0xE0000000.toInt(), 0x00000000, android.graphics.Shader.TileMode.CLAMP)
    if (hScrim) c.drawRect(0f, 0f, w * 0.62f, h.toFloat(), p)
    // The bottom shade, in the page's colour (BackdropTint) when it has one.
    val floor = (tint ?: 0) and 0xFFFFFF
    p.shader = android.graphics.LinearGradient(0f, h * 0.58f, 0f, h.toFloat(), floor, floor or 0xCC000000.toInt(), android.graphics.Shader.TileMode.CLAMP)
    c.drawRect(0f, h * 0.58f, w.toFloat(), h.toFloat(), p)
    // Fully covered: marked opaque, so it is drawn without blending.
    out.setHasAlpha(false)
    return immutable(out).asImageBitmap()
}

/**
 * The GPU keeps an immutable bitmap's texture; a mutable one may be uploaded again whenever a surface that
 * draws it is re-recorded (every glass tile, on every focus move), which doubled the dock's GPU time.
 */
private fun immutable(b: android.graphics.Bitmap): android.graphics.Bitmap {
    val r = if (b.isMutable) b.copy(b.config ?: android.graphics.Bitmap.Config.ARGB_8888, false).also { b.recycle() } else b
    r.prepareToDraw()
    return r
}

/** Which way the next slide moves (set by the remote / auto-play just before the index changes). */
object SlideDir { @Volatile var dir = 1 }

/**
 * Slide animation: the old picture leaves to one side while the new one comes in from the other, both moved
 * as cached layers (no redraw). The side shade is not baked into these pictures; it is drawn once on top and
 * stays still, so no dark band travels across the screen.
 */
@Composable
private fun SlideBackdrop(prev: ImageBitmap?, cur: ImageBitmap?, mix: androidx.compose.animation.core.Animatable<Float, *>, dir: Int, kind: Int) {
    // One canvas: both pictures drawn straight (no layers), the old one darkened by a colour filter in the
    // same pass instead of a full-screen rectangle on top.
    if (cur == null && prev == null) {
        Box(Modifier.fillMaxSize().background(Ds.Bg))
        return
    }
    Canvas(Modifier.fillMaxSize()) {
        val W = size.width; val H = size.height
        val dst = androidx.compose.ui.unit.IntSize(W.toInt(), H.toInt())
        fun img(b: ImageBitmap, dx: Float, dim: Float = 0f) = drawImage(
            b, dstOffset = androidx.compose.ui.unit.IntOffset(dx.roundToInt(), 0), dstSize = dst,
            filterQuality = if (b.width < W - 8) androidx.compose.ui.graphics.FilterQuality.Low else androidx.compose.ui.graphics.FilterQuality.None,
            colorFilter = if (dim > 0.002f) androidx.compose.ui.graphics.ColorFilter.tint(Color.Black.copy(alpha = dim), androidx.compose.ui.graphics.BlendMode.SrcAtop) else null,
        )
        if (prev == null || dir == 0 || cur == null) { (cur ?: prev)?.let { img(it, 0f) } }
        else {
            val f = slideFrame(kind, dir, mix.value, W)
            // Each picture only where it shows: nothing is drawn twice, the TV GPU reads each pixel once.
            clipRect(left = if (f.curRight) -1e5f else f.edge, right = if (f.curRight) f.edge else 1e5f) { img(prev, f.prevShift, f.dim) }
            clipRect(left = if (f.curRight) f.edge else -1e5f, right = if (f.curRight) 1e5f else f.edge) { img(cur, f.curShift) }
            // A soft shadow on the old picture along the moving edge gives the new one some depth.
            if (kind == SLIDE_APPLE) {
                val sw = W * 0.05f; val a = 0.35f * (1f - mix.value); val e = f.edge
                if (f.curRight) drawRect(Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = a), startX = e - sw, endX = e),
                    topLeft = Offset(e - sw, 0f), size = androidx.compose.ui.geometry.Size(sw, H))
                else drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha = a), 1f to Color.Transparent, startX = e, endX = e + sw),
                    topLeft = Offset(e, 0f), size = androidx.compose.ui.geometry.Size(sw, H))
            }
        }
        // The side shade stays still on top (a pre-painted picture: a live gradient this size was costly).
        drawImage(Scrims.side, dstSize = dst, filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
    }
}

/**
 * The page's picture: its own composable, so a slide change (new pictures, the slide's direction) recomposes only
 * this. [opacity]: fading away over the big picture's trailer, which is under it.
 */
@Composable
private fun PageBackdrop(
    prev: androidx.compose.runtime.State<ImageBitmap?>, cur: androidx.compose.runtime.State<ImageBitmap?>,
    dir: androidx.compose.runtime.State<Int>, mix: androidx.compose.animation.core.Animatable<Float, *>, anim: String, slide: androidx.compose.runtime.State<Int>,
    /** Each picture slowly zooms in from the moment it comes in (Settings › Home › Slow zoom). */
    slowZoom: Boolean = false,
    /** How far up the page has gone, px: the picture goes up with it (0: it stays). */
    lift: () -> Float = { 0f },
    /** Sideways, px: the parallax as the selection moves (0: none). */
    opacity: () -> Float,
) {
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = opacity(); translationY = -lift() }) {
        if (anim != "fade") SlideBackdrop(prev.value, cur.value, mix, dir.value, if (anim == "apple") SLIDE_APPLE else SLIDE_PUSH)
        else FadeBackdrop(prev.value, cur.value, mix, slide.value, slowZoom)
    }
}

/**
 * Crossfade driven by the very same [mix] value as the glass: the old picture stays fully drawn and the new
 * one's opacity goes 0 → 1 on top, exactly what every glass surface does. (Compose's Crossfade also fades the
 * old picture out, so mid-fade the page was darker than the glass and the two looked out of step.)
 */
@Composable
private fun FadeBackdrop(prev: ImageBitmap?, cur: ImageBitmap?, mix: androidx.compose.animation.core.Animatable<Float, *>,
    slide: Int, slowZoom: Boolean = false) {
    // The slow zoom, as on the streaming apps (measured from a recording): each picture grows at a steady pace from the
    // moment it comes in, towards a point right of its middle, and the old one keeps growing while the new one fades in
    // over it. When each came in (uptime ms): [0] the shown one, [1] the one before it.
    val since = remember { LongArray(2) }
    // By the slide, not the picture: a sharper copy of the same picture swapped in keeps its zoom where it is.
    remember(slide, slowZoom) { since[1] = since[0]; since[0] = android.os.SystemClock.uptimeMillis(); 0 }
    // The frame's time, ticking only while a picture is still growing (read while drawing: a redraw, never a recompose).
    val now = remember { androidx.compose.runtime.mutableLongStateOf(android.os.SystemClock.uptimeMillis()) }
    // Paused while you're moving around (and a moment after): a picture changing size every frame has everything that
    // shows it through glass drawn again too, which on a weak TV halved Home's frame rate as you navigated (34 ms a
    // frame, 20 without). The zoom is slow enough that the pause can't be seen; it goes on from where it was.
    val app = LocalContext.current.applicationContext as GlassApp
    // While only the zoom moves, a frame each time the screen's farthest edge has moved half a pixel (~16 a second at
    // 1080p), not 60: a whole screen drawn again for an eighth of a pixel kept the TV's graphics busy all the time Home
    // sat still. During a crossfade, every frame.
    val dm = LocalContext.current.resources.displayMetrics
    val stepMs = remember(dm.widthPixels, dm.heightPixels) { zoomStepMs(dm.widthPixels, dm.heightPixels, HERO_ZOOM_X, HERO_ZOOM_Y, HERO_ZOOM_PER_S) }
    LaunchedEffect(slide, slowZoom, cur == null) {
        if (!slowZoom || cur == null) return@LaunchedEffect
        // Paused: nothing changes (no redraw). Going on: the time it was paused is added to when each picture came in,
        // so the zoom takes up exactly where it stopped.
        var pausedAt = 0L
        while (slowZoomOf(since[0], now.longValue, HERO_ZOOM_PER_S) < SLOW_ZOOM_MAX || mix.value < 1f) {
            val t = android.os.SystemClock.uptimeMillis()
            if (t - app.lastKeyAt < ZOOM_PAUSE_MS) {
                // (Waiting without asking for frames: no frame at all for the zoom while paused.)
                if (pausedAt == 0L) pausedAt = now.longValue
                kotlinx.coroutines.delay(100)
            } else {
                if (mix.value >= 1f && stepMs > 0L) kotlinx.coroutines.delay(stepMs)
                androidx.compose.runtime.withFrameMillis {
                    val f = android.os.SystemClock.uptimeMillis()
                    if (pausedAt != 0L) { val gap = f - pausedAt; since[0] += gap; since[1] += gap; pausedAt = 0L }
                    now.longValue = f
                }
            }
        }
    }
    val origin = androidx.compose.ui.graphics.TransformOrigin(HERO_ZOOM_X, HERO_ZOOM_Y)
    // Drawn 1:1 normally; prepared at 2/3 size (Performance) it is scaled up, so it needs filtering (and so does a zoom).
    val fq = if (slowZoom || (cur ?: prev)?.width?.let { it < 1800 } == true) androidx.compose.ui.graphics.FilterQuality.Low else androidx.compose.ui.graphics.FilterQuality.None
    // The old picture only while the new one fades in: covered by it after that, drawn for nothing (a second full-screen
    // picture every frame, a quarter of a TV graphics chip's time).
    if (prev != null) Image(prev, null, contentScale = ContentScale.FillBounds, filterQuality = fq,
        modifier = Modifier.fillMaxSize().graphicsLayer {
            // Prime Video's change: the old picture goes to dark first (FollowMotion).
            alpha = (if (cur != null && mix.value >= 1f) 0f else 1f) * (1f - FollowMotion.out.floatValue)
            // (One picture: its opacity straight into the draw. Faded through an offscreen pass, a full-screen picture each
            // frame of the dark-out as the big picture followed the card moving down.)
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            if (slowZoom) { val z = slowZoomOf(since[1], now.longValue, HERO_ZOOM_PER_S); scaleX = z; scaleY = z; transformOrigin = origin }
        })
    if (cur != null) Image(cur, null, contentScale = ContentScale.FillBounds, filterQuality = fq,
        modifier = Modifier.fillMaxSize().graphicsLayer {
            // Prime Video's change: the whole picture goes to dark and back (FollowMotion.out).
            alpha = (if (prev == null) 1f else mix.value) * (1f - FollowMotion.out.floatValue)
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            if (slowZoom) { val z = slowZoomOf(since[0], now.longValue, HERO_ZOOM_PER_S); scaleX = z; scaleY = z; transformOrigin = origin }
        })
    else if (prev == null) Box(Modifier.fillMaxSize().background(Ds.Bg))
}

/**
 * A page coming in, as on the streaming apps: it rises 20 dp and fades in over 380 ms, settling slowly (ease-out
 * 0.2, 0.8, 0.2, 1), each time [key] changes (a tab, a title). With Reduce motion: a plain 150 ms fade.
 */
@Composable
internal fun Modifier.pageEnter(key: Any?, reduce: Boolean): Modifier {
    val p = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(key) {
        p.snapTo(0f)
        p.animateTo(1f, tween(if (reduce) 150 else PAGE_ENTER_MS, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)))
    }
    val rise = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.toPx() }
    return graphicsLayer {
        val v = p.value
        alpha = v
        if (!reduce) { translationY = (1f - v) * rise; val k = 0.98f + 0.02f * v; scaleX = k; scaleY = k }
    }
}
internal const val PAGE_ENTER_MS = 380

/** How long after a key the big picture's slow zoom stays paused (it resumes once you've stopped moving). */
private const val ZOOM_PAUSE_MS = 1_200L

/**
 * Slow zoom (Settings › Home), measured from a streaming app's recording: a steady pace from the moment a picture
 * comes in, up to [SLOW_ZOOM_MAX]. The big picture 0.47% a second towards 87% across, 46% down; an open card's
 * picture 1.8% a second towards 60% across, 45% down. Pure.
 */
internal fun slowZoomOf(since: Long, now: Long, perSecond: Float): Float =
    (1f + perSecond * ((now - since).coerceAtLeast(0L) / 1000f)).coerceAtMost(SLOW_ZOOM_MAX)
/** Cinematic: how long a trailer plays untouched before the page fades away from over it. */
internal const val CINEMATIC_AFTER_MS = 4000L
internal const val SLOW_ZOOM_MAX = 1.12f

/**
 * How long (ms) a picture of [w]×[h] px zooming [perSecond] around ([ox], [oy]) takes for its farthest edge to move
 * [px]: the time between the frames the zoom needs. 0 for no zoom. Pure.
 */
internal fun zoomStepMs(w: Int, h: Int, ox: Float, oy: Float, perSecond: Float, px: Float = 0.5f): Long {
    val far = maxOf(w * maxOf(ox, 1f - ox), h * maxOf(oy, 1f - oy))
    if (far <= 0f || perSecond <= 0f) return 0L
    return (px / (perSecond * far) * 1000f).toLong()
}
internal const val HERO_ZOOM_PER_S = 0.0047f
internal const val HERO_ZOOM_X = 0.87f
internal const val HERO_ZOOM_Y = 0.46f
internal const val CARD_ZOOM_PER_S = 0.018f
internal const val CARD_ZOOM_X = 0.6f
internal const val CARD_ZOOM_Y = 0.45f
/** Changing title Quick: the big picture's crossfade (FastOutSlowIn). */
internal const val QUICK_CROSSFADE_MS = 850


// ───────────────────────────── hero / carousel ─────────────────────────────

/**
 * Shown while the carousel has nothing: after a fresh install, the steps to set Glassio Yahsun up, each with where it
 * stands and OK to go there. Its first row holds [heroFocus]: the dock's first row points Up at it, and without a
 * focus target there Up did nothing, so Settings could not be reached from the dock.
 */
@Composable
internal fun EmptyHint(
    app: GlassApp, status: String, s: Float, heroFocus: FocusRequester, firstTile: FocusRequester,
    modifier: Modifier, onFocus: (Boolean) -> Unit, onSettings: (category: Int) -> Unit,
) {
    val ctx = LocalContext.current
    // Where each step stands, looked at again every few seconds (it changes in Settings and on the TV).
    val state by produceState(SetupState(), Unit) {
        while (true) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                SetupState(
                    catalogs = app.catalogs.addons.isNotEmpty() || app.catalogs.accountOnly().isNotEmpty(),
                    nuvio = app.library.nuvio.connected || app.library.stremio.connected,
                    adb = com.glasslauncher.tv.data.LocalShell.run(ctx, "echo ok").isSuccess,
                    home = isHomeKeyOn(ctx),
                    live = runCatching { com.glasslauncher.tv.live.LiveHome.ready(ctx) }.getOrDefault(false),
                )
            }
            delay(5_000)
        }
    }
    val steps = listOf(
        SetupStep("Restore a backup", "Had Glassio before? Everything back in one go", null) { onSettings(BACKUP_CATEGORY) },
        SetupStep("Add catalogs", "Nuvio or Stremio add-ons fill the carousel", state.catalogs) { onSettings(CATALOGS_CATEGORY) },
        SetupStep("Sign in to Nuvio or Stremio", "Continue Watching and your library", state.nuvio) { onSettings(NUVIO_CATEGORY) },
        SetupStep("Allow TV access (ADB)", "Silent updates, the screensaver, Nuvio Legacy", state.adb) { onSettings(HOME_BUTTON_CATEGORY) },
        SetupStep("Turn on the Home button", "Home opens Glassio", state.home) { onSettings(HOME_BUTTON_CATEGORY) },
        SetupStep("Sign in to Live TV", "Your IPTV playlist", state.live) {
            runCatching { ctx.startActivity(com.glasslauncher.tv.live.LiveHome.open(ctx, -1, false)) }
        },
    )
    val reqs = remember { List(steps.size) { FocusRequester() } }
    // Two columns of three, so the steps stay above Continue Watching's row: ↑ ↓ in a column, ← → across.
    val half = (steps.size + 1) / 2
    Column(modifier.padding(start = (EDGE * s).dp, top = (96 * s).dp)) {
        Text("Glassio", color = Color.White, fontSize = (30 * s).sp, fontWeight = FontWeight.Light, letterSpacing = 4.sp)
        Text("YAHSUN", color = Color.White.copy(alpha = 0.8f), fontSize = (9 * s).sp, fontWeight = FontWeight.SemiBold, letterSpacing = (4 * s).sp,
            modifier = Modifier.padding(start = (3 * s).dp, top = (2 * s).dp))
        Spacer(Modifier.height((10 * s).dp))
        Text(if (status.isBlank()) "Loading…" else status, color = Color.White.copy(alpha = 0.7f), fontSize = (13 * s).sp)
        Spacer(Modifier.height((12 * s).dp))
        Row(horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            for (col in 0 until 2) Column(verticalArrangement = Arrangement.spacedBy((5 * s).dp)) {
                for (i in col * half until minOf(steps.size, (col + 1) * half)) {
                    fun req(j: Int) = if (j == 0) heroFocus else reqs[j]
                    SetupRow(
                        steps[i], s,
                        Modifier.focusRequester(req(i))
                            .focusProperties {
                                if (i != col * half) up = req(i - 1)
                                down = if (i == minOf(steps.size, (col + 1) * half) - 1) firstTile else req(i + 1)
                                left = if (col == 1) req(i - half) else FocusRequester.Cancel
                                right = if (col == 0 && i + half < steps.size) req(i + half) else FocusRequester.Cancel
                            },
                        onFocus,
                    )
                }
            }
        }
    }
}

private data class SetupState(
    val catalogs: Boolean? = null, val nuvio: Boolean? = null, val adb: Boolean? = null, val home: Boolean? = null, val live: Boolean? = null,
)

/** A step: its name, a line about it, done (true), to do (false) or nothing to tell (null), and where OK goes. */
private class SetupStep(val title: String, val about: String, val done: Boolean?, val open: () -> Unit)

@Composable
private fun SetupRow(step: SetupStep, s: Float, modifier: Modifier, onFocus: (Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused && !LocalReduceMotion.current) 1.03f else 1f, spring(0.6f, 450f), label = "setupRow")
    val ink = if (focused) Color.Black else Color.White
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .tvPress(onClick = step.open)
            .clip(RoundedCornerShape((11 * s).dp))
            .background(if (focused) Color.White.copy(alpha = 0.95f) else Color.Black.copy(alpha = 0.28f))
            // (a faint light over the dark, as glass, so the row reads on a bright picture and on the plain page)
            .background(if (focused) Color.Transparent else Color.White.copy(alpha = 0.07f))
            .width((236 * s).dp)
            .padding(horizontal = (11 * s).dp, vertical = (5 * s).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Done: a green check; to do: an empty ring; nothing to tell: a dot.
        androidx.compose.foundation.Canvas(Modifier.size((11 * s).dp)) {
            val r = size.minDimension / 2
            when (step.done) {
                true -> {
                    drawCircle(Color(0xFF34C77B), r)
                    val p = androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width * 0.28f, size.height * 0.52f); lineTo(size.width * 0.45f, size.height * 0.68f); lineTo(size.width * 0.74f, size.height * 0.36f)
                    }
                    drawPath(p, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.28f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                false -> drawCircle(ink.copy(alpha = 0.55f), r * 0.86f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.22f))
                null -> drawCircle(ink.copy(alpha = 0.45f), r * 0.32f)
            }
        }
        Spacer(Modifier.width((9 * s).dp))
        Column {
            Text(step.title, color = ink, fontSize = (11.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(step.about, color = ink.copy(alpha = 0.6f), fontSize = (8.5f * s).sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/**
 * Logos come in every shape: very wide word marks and almost square stacked ones. Sizing them by a
 * fixed height made wide logos tiny and tall ones huge, so every logo gets the same visual *area*,
 * then is capped in width and height.
 */
@Composable
internal fun Title(item: HeroItem, mode: String, scale: Float, s: Float, onLight: Boolean = false) {
    if (mode == "hidden") return
    // On a light page ([onLight], the title page in Black on white): the name and the logo in near-black, as a white
    // logo would vanish there (a dark logo stays as it is).
    val lightInk = Color(0xFF111114)
    @Composable fun asText() = RawText(
        item.name, color = if (onLight) lightInk else Color.White, fontSize = (30 * s * scale).sp, fontWeight = FontWeight.Light,
        letterSpacing = (4 * scale).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    if (mode == "text" || item.logo.isBlank()) { asText(); return }
    val ctx = LocalContext.current
    val pinnedLogo = GlassCache.pinnedLogo[item.logo] ?: GlassCache.logos.get(item.logo)
    // Logos that fail to download are tried twice more before the title is shown as text.
    var attempt by remember(item.logo) { mutableIntStateOf(0) }
    // In software: its pixels are read once, to see if it's a black logo.
    val req = remember(item.logo, attempt) { ImageRequest.Builder(ctx).data(item.logo).size(1000, 400).allowHardware(false).build() }
    var dark by remember(item.logo) { mutableStateOf(darkLogos[item.logo] == true) }
    var ratio by remember(item.logo) { mutableStateOf<Float?>(null) }
    var failed by remember(item.logo) { mutableStateOf(item.logo in emptyLogos) }
    var retryAt by remember(item.logo) { mutableIntStateOf(0) }
    LaunchedEffect(retryAt) { if (retryAt > 0) { delay(900L * retryAt); attempt = retryAt } }
    if (failed) { asText(); return }
    val r = (ratio ?: 3f).coerceIn(0.6f, 8f)
    val baseH = 70f * s * scale
    val area = baseH * baseH * 3.2f
    var h = sqrt(area / r)
    var w = h * r
    val maxW = 420f * s * scale
    val maxH = 118f * s * scale
    if (w > maxW) { w = maxW; h = w / r }
    if (h > maxH) { h = maxH; w = h * r }
    if (pinnedLogo != null) {
        val pr = (pinnedLogo.width.toFloat() / pinnedLogo.height).coerceIn(0.6f, 8f)
        var ph = sqrt(area / pr); var pw = ph * pr
        if (pw > maxW) { pw = maxW; ph = pw / pr }
        if (ph > maxH) { ph = maxH; pw = ph * pr }
        Image(pinnedLogo, item.name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, modifier = Modifier.size(pw.dp, ph.dp),
            colorFilter = if (onLight && darkLogos[item.logo] != true) ColorFilter.tint(lightInk) else null)
        return
    }
    // A logo that hasn't come after a moment (a slow or stuck logo service): the name meanwhile, the logo once it comes.
    var slow by remember(item.logo) { mutableStateOf(false) }
    LaunchedEffect(item.logo) { delay(2_500); slow = true }
    if (slow && ratio == null) asText()
    AsyncImage(
        model = req, contentDescription = item.name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
        onSuccess = { st ->
            val sz = st.painter.intrinsicSize
            if (sz.width > 0f && sz.height > 0f) ratio = sz.width / sz.height
            if (!darkLogos.containsKey(item.logo)) runCatching {
                val small = android.graphics.Bitmap.createScaledBitmap((st.result.image as coil3.BitmapImage).bitmap, 48, 24, false)
                val px = IntArray(48 * 24)
                small.getPixels(px, 0, 48, 0, 0, 48, 24)
                darkLogos[item.logo] = logoIsDark(px)
                dark = darkLogos[item.logo] == true
                // An empty picture (a logo service's stand-in for one it hasn't got): the name instead.
                if (logoIsEmpty(px)) { emptyLogos += item.logo; failed = true }
            }
        },
        colorFilter = if (onLight) (if (dark) null else ColorFilter.tint(lightInk)) else if (dark) ColorFilter.tint(Color.White) else null,
        onError = { e ->
            if (retryAt < 2) retryAt++ else failed = true
            com.glasslauncher.tv.data.Glog.w("Logo ${item.logo} failed", e.result.throwable)
        },
        modifier = Modifier.size(if (slow && ratio == null) 0.dp else w.dp, if (slow && ratio == null) 0.dp else h.dp).alpha(if (ratio == null) 0f else 1f),
    )
}

// ───────────────────────────── top bar ─────────────────────────────

@Composable
private fun TopBar(app: GlassApp, s: Float, gearReq: FocusRequester, bellReq: FocusRequester, onSettings: () -> Unit, onMenu: (pressed: Boolean) -> Unit, modifier: Modifier,
                   onProfile: () -> Unit = {}, onQuick: () -> Unit = {}, onMine: (() -> Unit)? = null, keepShown: Boolean = false, onInbox: () -> Unit = {}) {
    val settings = app.settings
    // The settings button opens the menu (as soon as it is selected, or with OK), or Settings when the menu is off.
    // A key pressed on it (OK, or Up again when it is already selected) always opens it: that is never by accident.
    val gearClick = if (settings.menuMode == "off") onSettings else { { onMenu(true) } }
    val gearUp: () -> Boolean = { if (settings.menuMode == "auto") { onMenu(true); true } else false }
    // Only when you went up to it: focus can also land there by itself when Glassio starts or comes back.
    val since = remember { android.os.SystemClock.uptimeMillis() }
    // Still on the button a moment later (it was just closed, or the TV was busy): that's on purpose, open it.
    var gearOn by remember { mutableStateOf(false) }
    // Not in Kids mode: the menu there only with OK (and the PIN), never by staying on the button.
    LaunchedEffect(gearOn) {
        if (gearOn && settings.menuMode == "auto" && !settings.kidsMode) {
            delay(450)
            // A key brought the focus here (not the system, handing it to the first thing on screen as Glassio starts).
            if (gearOn && android.os.SystemClock.uptimeMillis() - since > 1200 && System.currentTimeMillis() - app.interaction.longValue < 2500) onMenu(true)
        }
    }
    val gearFocus: (Boolean) -> Unit = {
        gearOn = it
        if (it && settings.menuMode == "auto" && android.os.SystemClock.uptimeMillis() - since > 1200 &&
            System.currentTimeMillis() - app.interaction.longValue < 2500) onMenu(false)
    }
    val time by produceState(clockText(settings.clock24h), settings.clock24h) {
        while (true) { value = clockText(settings.clock24h); delay(10_000) }
    }
    var barFocused by remember { mutableStateOf(false) }
    // Auto-hide: the clock and the settings button stay hidden while you move around the home screen
    // and only appear when focus goes up to the settings button. (A few seconds at first, so you see where it is.)
    // Shown and hidden with the whole bar (topBarReveal, where it's used): nothing of its own here.
    val a = 1f
    val date by produceState(dateText(), Unit) { while (true) { value = dateText(); delay(60_000) } }
    val wx by app.weather.now.collectAsState()
    val shade = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 8f))
    // Where the weather may end (px): before the buttons beside it, or at the bar's right edge when it sits under the clock.
    var weatherEnd by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Row(
        modifier.padding(top = (18 * s).dp, start = (EDGE * s).dp, end = (EDGE * s).dp).graphicsLayer { alpha = a }
            .onGloballyPositioned { if (settings.clockPos == "right") weatherEnd = it.boundsInWindow().right },
        verticalAlignment = Alignment.Top,
    ) {
        val right = settings.clockPos == "right"
        // Apple TV: time and date, top left.
        if (settings.showClock && !right) Column {
            Text(time, color = Color.White, fontSize = (19 * s).sp, fontWeight = FontWeight.SemiBold, style = shade)
            if (settings.showDate) Text(date, color = Color.White.copy(alpha = 0.75f), fontSize = (8.5f * s).sp,
                fontWeight = FontWeight.SemiBold, letterSpacing = (0.6f * s).sp, style = shade)
        }
        Spacer(Modifier.weight(1f))
        @Composable fun weatherRow() {
            val w = wx
            if (w != null && settings.weatherMode != "off") Row(verticalAlignment = Alignment.CenterVertically) {
                WeatherIcon(w.icon, Modifier.size((15 * s).dp))
                Spacer(Modifier.width((5 * s).dp))
                val parts = buildList {
                    add(w.temp(settings.weatherF))
                    if (settings.weatherMode == "condition" || settings.weatherMode == "all") w.condition.takeIf { it.isNotBlank() }?.let { add(Lang.weather(it)) }
                    if (settings.weatherMode == "city" || settings.weatherMode == "all") add(w.city)
                }
                // At most what leaves the tabs clear: from where they end to where the weather must stop, less its icon.
                val tabsEnd = tabsRight.floatValue
                val room = (if (tabsEnd <= 0f || weatherEnd <= 0f) (170 * s).dp
                    else with(density) { (weatherEnd - tabsEnd).toDp() } - (34 * s).dp).coerceIn(0.dp, (170 * s).dp)
                // Whole parts only, as many as fit (the city goes first, then the condition): cut mid-word with "…" it read
                // as "Drizzle · Mo…". Measured at the size it's drawn at (small text is lifted: see legibleSp).
                val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                val look = androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = legibleSp(10 * s, s).sp)
                val roomPx = with(density) { room.toPx() }
                val line = fittingParts(parts) { measurer.measure(it, look, maxLines = 1, softWrap = false).size.width <= roomPx }
                Text(line, color = Color.White.copy(alpha = 0.9f), fontSize = (10 * s).sp, fontWeight = FontWeight.Medium, style = shade,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = room))
            }
        }
        if (right) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy((4 * s).dp)) {
            // Clock next to Settings, weather under it.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                if (settings.showClock) Column(horizontalAlignment = Alignment.End) {
                    Text(time, color = Color.White, fontSize = (17 * s).sp, fontWeight = FontWeight.SemiBold, style = shade)
                    if (settings.showDate) Text(date, color = Color.White.copy(alpha = 0.75f), fontSize = (8 * s).sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = (0.6f * s).sp, style = shade)
                }
                NowBadge(app, s)
                UpdateDot(app, s) { barFocused = it }
                BellButton(s, onInbox, bellReq) { barFocused = it }
                if (onMine != null) ProfileButton(app, s, onMine, gearReq) { barFocused = it }
                else {
                QuickButton(s, onQuick) { barFocused = it }
                ProfileButton(app, s, onProfile) { barFocused = it }
                GearButton(s, if (settings.menuMode == "off") "Settings" else "Menu", gearClick, gearReq, gearUp) { barFocused = it; gearFocus(it) }
                }
            }
            weatherRow()
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
            weatherRow()
            Row(Modifier.onGloballyPositioned { weatherEnd = it.boundsInWindow().left - with(density) { (10 * s).dp.toPx() } },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                NowBadge(app, s)
                UpdateDot(app, s) { barFocused = it }
                BellButton(s, onInbox, bellReq) { barFocused = it }
                if (onMine != null) ProfileButton(app, s, onMine, gearReq) { barFocused = it }
                else {
                QuickButton(s, onQuick) { barFocused = it }
                ProfileButton(app, s, onProfile) { barFocused = it }
                GearButton(s, if (settings.menuMode == "off") "Settings" else "Menu", gearClick, gearReq, gearUp) { barFocused = it; gearFocus(it) }
                }
            }
        }
    }
}

/** True while the Update pill in the top bar is selected: the banner below it shows what's new. */
private val updateFocused = mutableStateOf(false)

/**
 * What's playing, small, in the top bar (as a streaming app's mini player): Live TV's small window (a red dot and its
 * channel), else music (when its island isn't showing it already). Settings › Look & motion › Now playing in the top bar.
 */
@Composable
private fun NowBadge(app: GlassApp, s: Float) {
    if (!app.settings.nowBadge) return
    val mini = MiniLive.now.value
    val track by com.glasslauncher.tv.data.NowPlaying.track.collectAsState()
    val islandShows = app.settings.musicOn && app.settings.islandHome && !MusicUi.forced.value
    val live = mini != null
    val label = when {
        live -> mini!!.name
        track?.playing == true && !islandShows -> track!!.title.ifBlank { track!!.artist }
        else -> return
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))
            .padding(start = (6 * s).dp, end = (8 * s).dp, top = (3 * s).dp, bottom = (3 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((4 * s).dp),
    ) {
        if (live) Box(Modifier.size((5 * s).dp).clip(CircleShape).background(LocalAccent.current))
        else Text("♪", color = Color.White, fontSize = (8 * s).sp, fontWeight = FontWeight.Bold)
        RawText(label, color = Color.White, fontSize = (8 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.widthIn(max = (110 * s).dp))
    }
}

/**
 * A small pill when a new version is on GitHub, next to the settings button. Select it (Up, then Left)
 * and press OK: it downloads and installs right there, showing its progress, no trip to Settings.
 */
@Composable
private fun UpdateDot(app: GlassApp, s: Float, onFocus: (Boolean) -> Unit = {}) {
    val r by app.updater.available.collectAsState()
    val status by app.updater.status.collectAsState()
    val rel = r ?: return
    var focused by remember { mutableStateOf(false) }
    val busy = status.isNotBlank() && !status.startsWith("Update failed")
    Text(
        if (status.isNotBlank()) status else "Update ${rel.version}",
        color = if (focused) Color.Black else Color.White, fontSize = (9f * s).sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (focused) Color.White.copy(alpha = 0.95f) else Color.White.copy(alpha = 0.22f))
            .onFocusChanged { focused = it.isFocused; updateFocused.value = it.isFocused; onFocus(it.isFocused) }
            .clickable { if (!busy) app.updater.install() }
            .padding(horizontal = (9 * s).dp, vertical = (3 * s).dp),
    )
}

/** The release notes' bullet points, shortened to their headline ("**Sharp glass**: …" → "Sharp glass"). */
private fun noteLines(notes: String, max: Int = 4): List<String> =
    notes.lines().map { it.trim() }.filter { it.startsWith("- ") || it.startsWith("* ") }
        .map { l ->
            val t = l.drop(2).trim()
            val bold = Regex("""^\*\*(.+?)\*\*""").find(t)?.groupValues?.get(1)
            (bold ?: t.replace("**", "")).trim().trimEnd(':', '.')
        }.filter { it.isNotBlank() }.take(max)

/** One-time card when an update is found: tvOS-style banner, top centre, for a few seconds. */
@Composable
fun UpdateBanner(app: GlassApp, s: Float, modifier: Modifier) {
    val r by app.updater.available.collectAsState()
    var shownFor by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val status by app.updater.status.collectAsState()
    val pill by updateFocused
    LaunchedEffect(r?.version) {
        val v = r?.version ?: return@LaunchedEffect
        if (v == shownFor) return@LaunchedEffect
        shownFor = v; visible = true; delay(9000); visible = false
    }
    // Shown once when the update is found, and again whenever the Update pill is selected.
    AnimatedVisibility((visible || pill || status.isNotBlank()) && r != null, modifier, enter = fadeIn(tween(250)), exit = fadeOut(tween(300))) {
        GlassPanel(Modifier.padding(top = (54 * s).dp).width((300 * s).dp), (16 * s).dp, style = resolveStyle(app.settings.panelStyle, LocalTheme.current), darken = 0.55f) {
            Column(Modifier.padding(horizontal = (16 * s).dp, vertical = (11 * s).dp)) {
                Text("Glassio Yahsun ${r?.version}", color = Color.White, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height((5 * s).dp))
                noteLines(r?.notes.orEmpty()).forEach {
                    Text("·  $it", color = AppleSecondary, fontSize = (10 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height((6 * s).dp))
                Text(
                    when { status.isNotBlank() -> status; pill -> "Press OK to update now"; else -> "Go up to Update and press OK" },
                    color = Color.White, fontSize = (10 * s).sp, fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

private fun dateText(): String =
    java.text.SimpleDateFormat("d MMM ''yy", Lang.locale()).format(java.util.Date()).uppercase()

@Composable
private fun GearButton(s: Float, name: String, onClick: () -> Unit, req: FocusRequester, onUp: () -> Boolean = { false }, onFocus: (Boolean) -> Unit) {
    // tvOS 26 top-right button: a small glass circle with the gearshape glyph; selected it turns white.
    var focused by remember { mutableStateOf(false) }
    val scale = animateFloatAsState(if (focused && !LocalReduceMotion.current) 1.16f else 1f, spring(0.8f, 900f), label = "gear")
    val lit = animateFloatAsState(if (focused) 1f else 0f, tween(120), label = "gearLit")
    Box(Modifier.size((20 * s).dp)) {
    TopName(name, s, focused)
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .focusRequester(req)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .tvPress(onKey = { ev -> ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp && onUp() }, onClick = onClick)
            .semantics { contentDescription = Lang.tr(name) },
        contentAlignment = Alignment.Center,
    ) {
        SlidersGlyph(Modifier.fillMaxSize(), Color.White) { lit.value }
    }
    }
}

/** A small glass circle in the top bar, white when selected ([content] gets whether it is), its [name] under it then. */
@Composable
private fun TopCircle(s: Float, name: String, onClick: () -> Unit, onFocus: (Boolean) -> Unit, req: FocusRequester? = null, content: @Composable (Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale = animateFloatAsState(if (focused && !LocalReduceMotion.current) 1.16f else 1f, spring(0.8f, 900f), label = "topCircle")
    Box(Modifier.size((20 * s).dp)) {
    TopName(name, s, focused)
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .clip(CircleShape)
            .background(if (focused) Color.White.copy(alpha = 0.95f) else Color.White.copy(alpha = 0.18f))
            .border((1 * s).dp, Color.White.copy(alpha = if (focused) 0f else 0.85f), CircleShape)
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .tvPress(onClick = onClick)
            .semantics { contentDescription = Lang.tr(name) },
        contentAlignment = Alignment.Center,
    ) { content(focused) }
    }
}

/**
 * The name of a round button of the top bar, under it while it's selected (Settings › Clock & glass › Button names):
 * icons alone didn't say that the switch is the quick panel or that the sliders open the menu. Drawn past the
 * button's own bounds, so the bar doesn't move.
 */
@Composable
private fun BoxScope.TopName(name: String, s: Float, shown: Boolean) {
    if (!LocalTopNames.current) return
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 160 else 100), label = "topName")
    if (a <= 0.01f) return
    Text(
        name, color = Color.White, fontSize = (8.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        modifier = Modifier.align(Alignment.TopCenter).wrapContentSize(Alignment.TopCenter, unbounded = true)
            .offset(y = (26 * s).dp).graphicsLayer { alpha = a }
            .clip(Ds.Pill).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = (7 * s).dp, vertical = (2.5f * s).dp),
    )
}

/**
 * As many of [parts] as [fits] (joined with " · "), from the first: the last ones go first. The first stays even when
 * nothing fits (the line then ends in "…"). Pure.
 */
internal fun fittingParts(parts: List<String>, fits: (String) -> Boolean): String {
    for (n in parts.size downTo 1) { val t = parts.take(n).joinToString("  ·  "); if (fits(t)) return t }
    return parts.firstOrNull().orEmpty()
}

/** Settings › Clock & glass › Button names, for the top bar's buttons. */
internal val LocalTopNames = androidx.compose.runtime.compositionLocalOf { true }

/** The quick panel's button (inputs, sleep timer, volume): a switch glyph. */
@Composable
private fun QuickButton(s: Float, onClick: () -> Unit, onFocus: (Boolean) -> Unit) = TopCircle(s, "Quick panel", onClick, onFocus) { focused ->
    val c = if (focused) Color.Black else Color.White
    androidx.compose.foundation.Canvas(Modifier.size((11 * s).dp)) {
        val w = size.width; val h = size.height
        val sw = w * 0.13f
        val track = androidx.compose.ui.geometry.Size(w, h * 0.56f)
        val top = (h - track.height) / 2
        drawRoundRect(c, topLeft = androidx.compose.ui.geometry.Offset(0f, top), size = track,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(track.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
        drawCircle(c, radius = track.height / 2 - sw * 1.3f, center = androidx.compose.ui.geometry.Offset(w - track.height / 2, h / 2))
    }
}

/** The inbox (Inbox): a bell, with a red dot while there's something not seen. */
@Composable
private fun BellButton(s: Float, onClick: () -> Unit, req: FocusRequester, onFocus: (Boolean) -> Unit) = TopCircle(s, "Inbox", onClick, onFocus, req) { focused ->
    val c = if (focused) Color.Black else Color.White
    Box {
        androidx.compose.foundation.Canvas(Modifier.size((11 * s).dp)) {
            val w = size.width; val h = size.height
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.11f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.18f, h * 0.74f); lineTo(w * 0.82f, h * 0.74f)
                cubicTo(w * 0.72f, h * 0.62f, w * 0.74f, h * 0.5f, w * 0.74f, h * 0.4f)
                cubicTo(w * 0.74f, h * 0.2f, w * 0.62f, h * 0.1f, w * 0.5f, h * 0.1f)
                cubicTo(w * 0.38f, h * 0.1f, w * 0.26f, h * 0.2f, w * 0.26f, h * 0.4f)
                cubicTo(w * 0.26f, h * 0.5f, w * 0.28f, h * 0.62f, w * 0.18f, h * 0.74f); close()
            }
            drawPath(p, c, style = st)
            drawLine(c, androidx.compose.ui.geometry.Offset(w * 0.42f, h * 0.9f), androidx.compose.ui.geometry.Offset(w * 0.58f, h * 0.9f), strokeWidth = w * 0.11f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
        if (Inbox.unseen.value) Box(Modifier.align(Alignment.TopEnd).size((4 * s).dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFFF453A)))
    }
}

/** Who's watching: the profile on's first letter. */
@Composable
private fun ProfileButton(app: GlassApp, s: Float, onClick: () -> Unit, req: FocusRequester? = null, onFocus: (Boolean) -> Unit) =
    TopCircle(s, if (req != null) "Profile" else "Who's watching", onClick, onFocus, req) { _ ->
    val name = app.profiles.current().name
    // On the profile's own colour (its accent), as a streaming app's profile picture.
    Box(Modifier.size((15 * s).dp).clip(CircleShape).background(LocalAccent.current), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = Color.White, fontSize = (9 * s).sp, fontWeight = FontWeight.Bold)
    }
}

/** Settings glyph: three sliders in a rounded square. */
@Composable
private fun SlidersGlyph(modifier: Modifier, outline: Color, litOf: () -> Float = { 0f }) {
    // The highlight is read while drawing: animating it redraws the glyph, it never recomposes.
    androidx.compose.foundation.Canvas(modifier) {
        val lit = litOf()
        val w = size.minDimension
        val sw = w * 0.085f
        val st = androidx.compose.ui.graphics.drawscope.Stroke(width = sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val tl = androidx.compose.ui.geometry.Offset(sw / 2, sw / 2)
        val sz = androidx.compose.ui.geometry.Size(w - sw, w - sw)
        val cr = androidx.compose.ui.geometry.CornerRadius(w * 0.26f)
        // Selected: the square fills white and the sliders turn dark.
        if (lit > 0.01f) drawRoundRect(Color.White.copy(alpha = lit), topLeft = tl, size = sz, cornerRadius = cr)
        val color = androidx.compose.ui.graphics.lerp(outline, Color(0xFF1C1C1E), lit)
        drawRoundRect(androidx.compose.ui.graphics.lerp(outline.copy(alpha = 0.9f), Color.White, lit), topLeft = tl, size = sz, cornerRadius = cr, style = st)
        val knobs = floatArrayOf(0.40f, 0.62f, 0.40f)
        for (i in 0..2) {
            val y = w * (0.30f + i * 0.20f)
            val kx = w * knobs[i]; val kr = w * 0.075f
            // The track stops at the knob, so the knob reads as a ring.
            drawLine(color, androidx.compose.ui.geometry.Offset(w * 0.24f, y), androidx.compose.ui.geometry.Offset(kx - kr, y), sw * 0.9f, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(color, androidx.compose.ui.geometry.Offset(kx + kr, y), androidx.compose.ui.geometry.Offset(w * 0.76f, y), sw * 0.9f, androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(color, w * 0.075f, androidx.compose.ui.geometry.Offset(kx, y), style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw * 0.9f))
        }
    }
}

/** SF Symbols "gearshape.fill" style: a toothed wheel with a hole. */
@Composable
private fun GearGlyph(modifier: Modifier, color: Color) {
    androidx.compose.foundation.Canvas(modifier) {
        val c = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2)
        val ro = size.minDimension / 2; val ri = ro * 0.74f; val teeth = 8
        val p = androidx.compose.ui.graphics.Path()
        for (i in 0 until teeth * 4) {
            val a = (i / (teeth * 4f)) * 2 * Math.PI - Math.PI / 2
            val r = if ((i % 4) == 1 || (i % 4) == 2) ro else ri
            val x = c.x + (kotlin.math.cos(a) * r).toFloat(); val y = c.y + (kotlin.math.sin(a) * r).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        val hole = androidx.compose.ui.graphics.Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(c, ro * 0.30f))
        }
        drawPath(androidx.compose.ui.graphics.Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, p, hole), color)
    }
}

// ───────────────────────────── dock ─────────────────────────────

/** Which arrows lead out of a grid cell (left of the first column, right of the last, below the last row …). */
private fun gridEdges(col: Int, rowSize: Int, row: Int, rows: Int, allowUp: Boolean): Set<androidx.compose.ui.focus.FocusDirection> = buildSet {
    if (col == 0) add(androidx.compose.ui.focus.FocusDirection.Left)
    if (col == rowSize - 1) add(androidx.compose.ui.focus.FocusDirection.Right)
    if (row == rows - 1) add(androidx.compose.ui.focus.FocusDirection.Down)
    if (row == 0 && !allowUp) add(androidx.compose.ui.focus.FocusDirection.Up)
}

/** The plate behind an icon, in the chosen style. */
@Composable
internal fun TilePlate(style: String, focused: Boolean, s: Float, radius: Dp, flat: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val env = LocalGlassEnv.current
    // Dock opened (page blurred and darkened behind it) or inside the folder: the page behind is already one
    // blurred image, so plain translucent glass looks the same and costs the GPU nothing extra. With glass
    // tiles the open dock took the TV GPU twice as long per frame.
    val veiled by remember(env.veil) { androidx.compose.runtime.derivedStateOf { (env.veil?.value ?: 0f) > 0.95f } }
    if ((flat || veiled) && (style == "liquid" || style == "clear" || style.startsWith("water"))) {
        // Folder: frosted plate solid enough that transparent icons read cleanly on it.
        Box(
            Modifier.fillMaxSize()
                .background(Color(0xFF2A2C33).copy(alpha = if (focused) 0.92f else 0.78f))
                .then(if (appleMotion()) Modifier else Modifier.border(if (focused) 1.2.dp else 0.6.dp, Color.White.copy(alpha = if (focused) 0.55f else 0.12f), RoundedCornerShape(radius))),
            contentAlignment = Alignment.Center, content = content,
        )
        return
    }
    when (style) {
        "water", "water_still" -> LiquidSurface(
            Modifier.fillMaxSize(), radius = radius, refraction = if (focused) (env.refractionDp * 1.2f).dp else 0.dp, bezel = (16 * s).dp,
            tint = Color.White.copy(alpha = if (focused) 0.05f else 0.02f), sharp = true, wobble = if (focused && style == "water") env.wobble else 0f,
        ) {
            Box(Modifier.matchParentSize().border(0.6.dp, Color.White.copy(alpha = if (focused) 0.30f else 0.16f), RoundedCornerShape(radius)))
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center, content = content)
        }
        "amoled" -> Box(Modifier.fillMaxSize().background(Color.Black).border(0.6.dp, Color.White.copy(alpha = if (focused) 0.5f else 0.10f), RoundedCornerShape(radius)), contentAlignment = Alignment.Center, content = content)
        "bow" -> Box(Modifier.fillMaxSize().background(Color(0xFFF4F4F6)), contentAlignment = Alignment.Center, content = content)
        // Clear (matte): the dock behind is already frosted glass, so the plate is just a light veil over it.
        // Drawing the blurred picture again in every icon cost the TV GPU about as much as the whole page.
        "clear" -> Box(
            Modifier.fillMaxSize().background(Color.White.copy(alpha = if (focused) 0.18f else 0.10f))
                .border(0.6.dp, Color.White.copy(alpha = if (focused) 0.32f else 0.14f), RoundedCornerShape(radius)),
            contentAlignment = Alignment.Center, content = content,
        )
        else -> LiquidSurface(
            // Only the selected icon bends light: no extra GPU layer per icon, fast dock and folder.
            Modifier.fillMaxSize(), radius = radius, refraction = if (focused) (env.refractionDp * 0.75f).dp else 0.dp, bezel = (14 * s).dp,
            tint = Color.White.copy(alpha = if (focused) 0.10f else 0.04f),
            // Frosted icons show a blurred copy: crossfading it during a slide looks the same as sliding it
            // and saved the TV GPU half its frame time.
            slideInside = false,
            // Not selected (no bending): drawn from the picture every plain glass shares (see GlassSheet).
            shared = true,
        ) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center, content = content)
        }
    }
}

private val grayscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
private val whiteGlyph = ColorFilter.tint(Color.White, BlendMode.SrcIn)
private val blackGlyph = ColorFilter.tint(Color(0xFF111114), BlendMode.SrcIn)

/**
 * tvOS focus colouring: at rest the icon is a white glyph (or a grey banner); selected, it shows its own
 * colours on a light plate. [lit] animates 0..1, both looks are drawn and cross-faded.
 */
@Composable
internal fun FocusColorArt(art: Art?, label: String, s: Float, litState: androidx.compose.runtime.State<Float>, plate: String, restOnLight: Boolean = false) {
    if (art == null) {
        Text(label, color = androidx.compose.ui.graphics.lerp(Color.White, if (plate == "light") Color.Black else Color.White, litState.value), fontSize = (11 * s).sp, maxLines = 2, textAlign = TextAlign.Center)
        return
    }
    val bm = art.bmp
    val wide = bm.width > bm.height * 1.3f
    val crop = wide && !art.transparent
    val mod = Modifier.fillMaxSize().padding(if (crop) 0.dp else (8 * s).dp)
    val scale = if (crop) ContentScale.Crop else ContentScale.Fit
    // The colour layers (plate, the icon in its own colours) only while it's selected or fading: at rest they draw
    // nothing, yet every tile made and recorded them, three layers a tile; the Apps folder's ~40 at once stalled its
    // opening for a quarter of a second. Their alpha is still read while drawing: one recomposition as it lights or goes out.
    val lit by remember(litState) { androidx.compose.runtime.derivedStateOf { litState.value > 0.001f } }
    Box(Modifier.fillMaxSize()) {
        // White: soft frosted white (not paper white). Dark: near-black glass. Glass: no plate at all, the tile
        // stays as it is and only the icon's colours come in. Black AMOLED: pure black.
        val light = plate == "light"
        // ModulateAlpha: each layer is one draw, so its opacity goes straight into the draw instead of an
        // off-screen pass per icon (eighteen of them every frame while the dock opened).
        if (lit && plate != "glass") Box(Modifier.fillMaxSize().graphicsLayer { alpha = litState.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }
            .background(when (plate) { "light" -> Color(0xE6E4E4EA); "glass" -> Color.Transparent; "amoled" -> Color.Black; else -> Color(0xF0141416) }))
        Image(bm, label, colorFilter = if (art.transparent) (if (restOnLight) blackGlyph else whiteGlyph) else grayscale, contentScale = scale,
            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            modifier = mod.graphicsLayer { alpha = (1f - litState.value) * if (art.transparent) 0.92f else 0.75f; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha })
        if (lit) Image(if (light) art.onLight else bm, label, contentScale = scale, filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            modifier = mod.graphicsLayer { alpha = litState.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha })
    }
}

/** The icon itself; in "black on white" glyph icons turn black and full banners turn grey. */
@Composable
internal fun IconArt(art: Art?, label: String, style: String, s: Float) {
    if (art == null) {
        Text(label, color = if (style == "bow") Color.Black else Color.White, fontSize = (11 * s).sp, maxLines = 2, textAlign = TextAlign.Center)
        return
    }
    val bm = art.bmp
    val wide = bm.width > bm.height * 1.3f
    val filter = when {
        style == "bow" && art.transparent -> ColorFilter.tint(Color(0xFF0E0E10), BlendMode.SrcIn)
        style == "bow" -> grayscale
        else -> null
    }
    Image(
        bm, label, colorFilter = filter, filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
        contentScale = if (wide && !art.transparent) ContentScale.Crop else ContentScale.Fit,
        modifier = Modifier.fillMaxSize().padding(if (wide && !art.transparent) 0.dp else (8 * s).dp),
    )
}

@Composable
private fun TileFrame(
    s: Float, radius: Int, moving: Boolean, label: String, alwaysLabel: Boolean, modifier: Modifier,
    onFocus: (Boolean) -> Unit, onMoveKey: (KeyEvent) -> Boolean, onClick: () -> Unit, onLong: () -> Unit,
    solid: Boolean = false,
    lift: Boolean = true,
    bounce: Boolean = true,
    /** Directions with no neighbour inside the grid: pressing them bounces instead of moving focus. */
    edges: Set<androidx.compose.ui.focus.FocusDirection> = emptySet(),
    plate: @Composable (focused: Boolean, radius: Dp) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // tvOS rubber band: at the edge, pressing further nudges the icon that way and it springs back.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val nudge = remember { androidx.compose.animation.core.Animatable(androidx.compose.ui.geometry.Offset.Zero, androidx.compose.ui.geometry.Offset.VectorConverter) }
    val tileScope = rememberCoroutineScope()
    val still = LocalReduceMotion.current
    val backOwner = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
    val keys: (KeyEvent) -> Boolean = keys@{ ev ->
        if (onMoveKey(ev)) return@keys true
        if (ev.key == Key.Back) {
            if (ev.type == KeyEventType.KeyUp) backOwner?.onBackPressedDispatcher?.onBackPressed()
            return@keys true
        }
        if (!bounce) return@keys false
        val dir = when (ev.key) {
            Key.DirectionLeft -> androidx.compose.ui.focus.FocusDirection.Left
            Key.DirectionRight -> androidx.compose.ui.focus.FocusDirection.Right
            Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
            Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
            else -> return@keys false
        }
        if (ev.type != KeyEventType.KeyDown) return@keys true
        if (dir in edges || !focusManager.moveFocus(dir)) {
            val d = 9f * s
            val push = when (dir) {
                androidx.compose.ui.focus.FocusDirection.Left -> androidx.compose.ui.geometry.Offset(-d, 0f)
                androidx.compose.ui.focus.FocusDirection.Right -> androidx.compose.ui.geometry.Offset(d, 0f)
                androidx.compose.ui.focus.FocusDirection.Down -> androidx.compose.ui.geometry.Offset(0f, d * 0.7f)
                else -> androidx.compose.ui.geometry.Offset(0f, -d * 0.7f)
            }
            if (!still) tileScope.launch {
                nudge.animateTo(push, tween(90, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
                nudge.animateTo(androidx.compose.ui.geometry.Offset.Zero, spring(0.45f, 380f))
            }
        }
        true
    }
    // tvOS: the selected icon rises. Done as a layout offset so the glass behind it follows the icon.
    val rise by animateDpAsState(if (focused && lift && !still) (-7 * s).dp else 0.dp, spring(0.7f, 420f), label = "tileRise")
    // Apple TV style: no frame. The icon lifts, grows a little and casts a soft shadow.
    val scale by animateFloatAsState(if (focused && !still) (if (moving) 1.14f else 1.09f) else 1f, spring(0.72f, 520f), label = "tileScale")
    val shadow by animateDpAsState(if (focused && solid) (16 * s).dp else 0.dp, tween(180), label = "tileShadow")
    val r = (radius * 0.75f * s).dp
    val shape = RoundedCornerShape(r)
    Column(
        modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .tvPress(onLong = onLong, onKey = keys, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.6f)
                .offset { androidx.compose.ui.unit.IntOffset((nudge.value.x * density).toInt(), rise.roundToPx() + (nudge.value.y * density).toInt()) }
                .graphicsLayer {
                    scaleX = scale; scaleY = scale
                    shadowElevation = shadow.toPx()
                    this.shape = shape; clip = true
                    ambientShadowColor = Color.Black; spotShadowColor = Color.Black
                },
        ) {
            plate(focused, r)
            if (moving) {
                Text(
                    "◀ ▶ ▲ ▼  ·  OK", color = Color.White, fontSize = (9 * s).sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (4 * s).dp)
                        .clipR((6 * s).dp).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = (6 * s).dp, vertical = (2 * s).dp),
                )
            }
        }
        if (alwaysLabel) {
            Box(Modifier.fillMaxWidth().height((18 * s).dp), contentAlignment = Alignment.Center) {
                Text(
                    label, color = Color.White.copy(alpha = if (focused) 1f else 0.7f), fontSize = (10.5f * s).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DockTile(
    entry: AppEntry, app: GlassApp, s: Float, radius: Int, moving: Boolean, modifier: Modifier,
    onFocus: (Boolean) -> Unit, onMoveKey: (KeyEvent) -> Boolean, onClick: () -> Unit, onLong: () -> Unit,
    alwaysLabel: Boolean = false, label: String = entry.label, flat: Boolean = false,
    edges: Set<androidx.compose.ui.focus.FocusDirection> = emptySet(),
) {
    val style = app.settings.tileStyle
    val art by produceState(app.apps.cachedArtwork(entry), entry.pkg, app.apps.artLook) { value = app.apps.artwork(entry) }
    val solid = style == "amoled" || style == "bow"
    val colorOnFocus = app.settings.focusColor
    TileFrame(s, radius, moving, label, alwaysLabel, modifier, onFocus, onMoveKey, onClick, onLong, solid, app.settings.tileLift, app.settings.edgeBounce, edges) { focused, r ->
        if (colorOnFocus) {
            val lit = animateFloatAsState(if (focused) 1f else 0f, tween(220), label = "lit")
            TilePlate(style, focused, s, r, flat) { FocusColorArt(art, entry.label, s, lit, app.settings.focusPlate, restOnLight = style == "bow") }
        } else TilePlate(style, focused, s, r, flat) { IconArt(art, entry.label, style, s) }
    }
}

/** Every app, hidden ones included, in a glass folder like tvOS. */
@Composable
private fun FolderOverlay(
    app: GlassApp, s: Float, metrics: DockMetrics, radius: Int, screenH: Float,
    moving: String?, onMoveDone: () -> Unit, blocked: Boolean,
    onMenu: (AppEntry) -> Unit, onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val all by app.apps.apps.collectAsState()
    val list = remember(all, app.settings.dockOrder, app.settings.hiddenApps, app.settings.showMobileApps) { app.apps.ordered(includeHidden = true) }
    val hidden = app.settings.hiddenApps.toSet()
    val first = remember { FocusRequester() }
    val focusOf = remember { HashMap<String, FocusRequester>() }
    // While moving, the arrows carry the app through the grid and focus stays on it.
    LaunchedEffect(list, moving) { moving?.let { p -> delay(30); runCatching { focusOf[p]?.requestFocus() } } }
    val onMoveKey: (KeyEvent) -> Boolean = { ev ->
        val p = moving
        if (p == null) false
        else when {
            ev.isSelect -> { if (ev.type == KeyEventType.KeyUp) onMoveDone(); true }
            ev.key == Key.Back -> { if (ev.type == KeyEventType.KeyUp) onMoveDone(); true }
            ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight || ev.key == Key.DirectionUp || ev.key == Key.DirectionDown -> {
                if (ev.type == KeyEventType.KeyDown) app.apps.move(p, when (ev.key) {
                    Key.DirectionLeft -> -1; Key.DirectionRight -> 1
                    Key.DirectionUp -> -DOCK_COLUMNS; else -> DOCK_COLUMNS
                })
                true
            }
            else -> false
        }
    }
    BackHandler(enabled = moving != null, onBack = onMoveDone)
    BackHandler(enabled = moving == null && !blocked, onBack = onClose)
    // The focus on the first app as soon as it's there (a frame or two): with a fixed wait, a key pressed just after
    // opening went nowhere, as nothing had the focus yet.
    LaunchedEffect(Unit) {
        repeat(20) {
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(16)
        }
    }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }

    val outer = LocalGlassEnv.current
    // Inside the folder every glass shows the heavily blurred page, still (no crossfade, no slide, no ripple).
    val folderPics = remember(outer.pics) {
        androidx.compose.runtime.derivedStateOf { outer.pics.value.let { p -> GlassPics(p.heavy ?: p.bmp, p.heavy ?: p.sharp, p.heavy) } }
    }
    val env = outer.copy(pics = folderPics, wobble = 0f, mix = null, veil = null)
    CompositionLocalProvider(LocalGlassEnv provides env) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Blurred page and its dimming in one pass.
        val bg = env.bmp
        if (bg != null) Image(bg, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            colorFilter = ColorFilter.tint(Color.Black.copy(alpha = 0.45f), BlendMode.SrcAtop))
        else Box(Modifier.fillMaxSize().background(Color(0xFF101014)))
        AnimatedVisibility(shown, enter = fadeIn(tween(160))) {
            Column(Modifier.fillMaxWidth(0.9f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Apps", color = Color.White, fontSize = (26 * s).sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(bottom = (12 * s).dp))
                // Only the glass is clipped to the rounded corners, not the grid (see clipContent): the grid scrolls in
                // a plain rectangle that stays inside them, and keeps its own room for the selected app to rise and grow.
                val corner = radius * 1.6f * s
                val pad = 20 * s
                val inset = folderCornerInset(corner, pad)
                GlassPanel(Modifier.fillMaxWidth().heightIn(max = (screenH * 0.74f).dp), radius = corner.dp, style = app.settings.dockStyle, refract = false, clipContent = false) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = inset.dp).verticalScroll(rememberScrollState())
                            .padding(horizontal = pad.dp, vertical = maxOf(pad - inset, 14 * s).dp),
                        verticalArrangement = Arrangement.spacedBy((14 * s).dp),
                    ) {
                        val folderRows = list.chunked(DOCK_COLUMNS)
                        val rowsCount = folderRows.size
                        folderRows.forEachIndexed { r, row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(metrics.gap.dp)) {
                                row.forEachIndexed { c, e ->
                                    key(e.pkg) {
                                        val fr = focusOf.getOrPut(e.pkg) { FocusRequester() }
                                        val edges = gridEdges(c, row.size, r, rowsCount, allowUp = false)
                                        DockTile(
                                            entry = e, app = app, s = s, radius = radius, moving = moving == e.pkg,
                                            modifier = Modifier.weight(1f).focusProperties { canFocus = !blocked }.focusRequester(fr).then(if (r == 0 && c == 0) Modifier.focusRequester(first) else Modifier),
                                            onFocus = {}, onMoveKey = onMoveKey,
                                            onClick = { com.glasslauncher.tv.ui.AppLock.open(app, ctx, e) },
                                            onLong = { onMenu(e) },
                                            alwaysLabel = true, flat = true,
                                            label = if (e.pkg in hidden) "${e.label} · hidden" else e.label, edges = edges,
                                        )
                                    }
                                }
                                repeat(DOCK_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
}

/**
 * How far in from the top and bottom (dp) the Apps folder's grid must stop so that a rectangle starting [side] in from
 * the sides stays inside corners of radius [corner]: where the corner's curve crosses that line. Pure.
 */
internal fun folderCornerInset(corner: Float, side: Float): Float {
    if (corner <= side) return 0f
    val d = corner - side
    return corner - kotlin.math.sqrt(corner * corner - d * d)
}

/** A page with the tabs over it (Prime Video's motion keeps the bar between them and Home). Pure. */
internal fun screenIsTab(s: Screen): Boolean = s == Screen.Library || s == Screen.LiveTv || s == Screen.Following || s == Screen.Search || s == Screen.News
