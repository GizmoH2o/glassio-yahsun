package com.glasslauncher.tv.ui

import com.glasslauncher.tv.BootReceiver

import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.AppEntry
import com.glasslauncher.tv.data.why
import com.glasslauncher.tv.data.NuvioLaunch
import com.glasslauncher.tv.net.Net
import com.glasslauncher.tv.net.PhoneServer
import com.glasslauncher.tv.saver.ScreensaverActivity
import com.glasslauncher.tv.data.Backup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToInt

/** A title's name by its IMDb id, from Cinemeta (kept a week); null when it can't be had. Off the main thread. */
private fun titleName(app: GlassApp, type: String, imdb: String): String? = runCatching {
    app.http.json("https://v3-cinemeta.strem.io/meta/$type/$imdb.json", 7L * 24 * 3600 * 1000)
        .optJSONObject("meta")?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
}.getOrNull()

/** Settings shown on two pages (Performance, and Home or Clock & glass): one row, so both read and act the same. */
private fun transitionRow(st: com.glasslauncher.tv.data.Settings) = Adjust("Slide transition", "Fade between the big picture's titles (lower = faster)",
    { "${st.transitionMs} ms" }, { st.transitionMs += it * 50; st.perfMode = "custom" })
private fun refractionRow(st: com.glasslauncher.tv.data.Settings) = Adjust("Glass refraction", "How much the glass's rim bends what's behind it (0 = flat, the lightest)",
    { "${st.refraction}" }, { st.refraction += it * 2; st.perfMode = "custom" })
/** A list of settings as they're written; where each one is shown: [SettingsPages]. */
private class Category(val title: String, val rows: @Composable () -> List<SRow>)

private fun <T> cycle(list: List<T>, cur: T, d: Int): T {
    val i = list.indexOf(cur).let { if (it < 0) 0 else it }
    return list[(i + d).mod(list.size)]
}

/** Settings › Home › Card opens after: how long on a poster, in ms, and as it's said ("At once", "0.3 s", "2 s"). */
internal val CARD_WAITS = listOf(0, 150, 300, 500, 650, 800, 1_000, 1_500, 2_000, 3_000, 5_000)
internal fun cardWait(ms: Int): String = if (ms <= 0) "At once" else "${(ms / 1000f).toString().removeSuffix(".0")} s"

/** Plates behind the selected icon with "Colour on focus". */
private val PLATES = listOf("light", "dark", "glass", "amoled")
private val PLATE_NAMES = mapOf("light" to "White", "dark" to "Dark", "glass" to "Glass", "amoled" to "Black AMOLED")
private fun styleName(v: String) = when (v) { "theme" -> "Follow theme"; "water" -> "Glass like glass"; "water_still" -> "Glass like glass (still)"; "clear" -> "Clear (matte)"; "amoled" -> "AMOLED black"; "bow" -> "Black on white"; else -> "Liquid glass" }
private fun hostOf(u: String) = runCatching { java.net.URI(u).host }.getOrNull() ?: "add-on"
private fun secName(sec: Int) = if (sec < 60) "$sec s" else "${sec / 60} min"
private fun pct(f: Float) = "${(f * 100).roundToInt()}%"
private fun tenth(f: Float, d: Int) = ((f * 10).roundToInt() + d) / 10f

/** Google Play page of [pkg], or a Play search for [query]; falls back to the web page. */
private fun openPlay(ctx: Context, pkg: String?, query: String?) {
    val q = android.net.Uri.encode(query.orEmpty())
    val market = if (pkg != null) "market://details?id=$pkg" else "market://search?q=$q&c=apps"
    val web = if (pkg != null) "https://play.google.com/store/apps/details?id=$pkg" else "https://play.google.com/store/search?q=$q&c=apps"
    for (u in listOf(market, web)) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return }
        catch (_: Exception) {}
    }
    toast(ctx, "Google Play is not available on this device")
}

/** Is Glassio's Home-button accessibility service switched on? */
internal fun isHomeKeyOn(ctx: Context): Boolean = runCatching {
    AndroidSettings.Secure.getString(ctx.contentResolver, AndroidSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        .contains("${ctx.packageName}/")
}.getOrDefault(false)

private fun openSystem(ctx: Context, action: String) {
    try { ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: Exception) { toast(ctx, "This screen is not available on this device") }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(app: GlassApp, initialCat: Int, onClose: () -> Unit) {
    val s = LocalScale.current
    val ctx = LocalContext.current
    val st = app.settings
    val scope = rememberCoroutineScope()
    val traktCode by app.cw.traktCode.collectAsState()
    val nuvioUrl by app.library.nuvioUrl.collectAsState()
    // The QR dialog closes when this turns null (sign-in finished); the Nuvio code is in the QR itself.
    val nuvioShort = remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }
    LaunchedEffect(nuvioUrl) { nuvioShort.value = nuvioUrl?.let { "" } }
    val stremioUrl by app.library.stremioUrl.collectAsState()
    // The same for Stremio: its link carries the code.
    val stremioShort = remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }
    LaunchedEffect(stremioUrl) { stremioShort.value = stremioUrl?.let { "" } }
    val tvRev = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var tmdbOk by remember { mutableStateOf<Boolean?>(null) }
    var tmdbChecking by remember { mutableStateOf(false) }
    LaunchedEffect(st.tmdbToken) {
        tmdbOk = null
        val t = st.tmdbKey
        if (t.isBlank() || com.glasslauncher.tv.data.Tmdb.looksLikeApiKey(t)) return@LaunchedEffect
        tmdbChecking = true
        tmdbOk = kotlinx.coroutines.withContext(Dispatchers.IO) { com.glasslauncher.tv.data.Tmdb.verify(t) }
        tmdbChecking = false
    }
    var homeKeyOn by remember { mutableStateOf(isHomeKeyOn(ctx)) }
    /** The presets' page, over this one. */
    var gallery by remember { mutableStateOf(false) }
    var replaceState by remember { mutableStateOf(com.glasslauncher.tv.HomeRescue.state(ctx)) }
    var replaceBusy by remember { mutableStateOf("") }
    var adbAccess by remember { mutableStateOf<Boolean?>(if (app.cw.hasLogAccess()) true else null) }
    val catalogs by app.catalogs.catalogs.collectAsState()
    val selected by app.catalogs.selectedKeys.collectAsState()
    val addons by app.catalogs.addonList.collectAsState()
    val accountAddons by app.catalogs.accountAddons.collectAsState()
    val stremioAddons by app.catalogs.stremioAddons.collectAsState()
    val status by app.catalogs.status.collectAsState()
    val allApps by app.apps.apps.collectAsState()
    var dialog by remember { mutableStateOf<DialogState?>(null) }
    var phoneDialog by remember { mutableStateOf(false) }
    // The page selected ([cat]), the one drawn ([shownCat], a moment after: going down the list passes some), and the
    // group open on it ("" none).
    val start = remember { SettingsPages.STOPS.getOrElse(initialCat) { "" } }
    var cat by remember { mutableIntStateOf(SettingsPages.PAGES.indexOf(SettingsPages.pageOf(start))) }
    var shownCat by remember { mutableIntStateOf(cat) }
    var group by remember { mutableStateOf(if (SettingsPages.group(start) != null) start else "") }
    val picked = remember { mutableIntStateOf(0) }
    val ask = remember { RowAsk() }
    // Settings opens again where you left it, as the streaming apps' settings do.
    LaunchedEffect(cat, group) { SettingsAsk.lastCat = SettingsPages.at(group.ifEmpty { SettingsPages.PAGES[cat].name }) }
    LaunchedEffect(cat) { if (cat != shownCat) { kotlinx.coroutines.delay(120); shownCat = cat } }
    // (Projectivy's is there before it's installed: it's the usual one, and the row under it gets it.)
    val packList = remember(app.packs.rev.intValue) { (listOf("", com.glasslauncher.tv.data.IconPacks.PROJECTIVY) + app.packs.installed().map { it.pkg }).distinct() }
    val packLabels = remember(app.packs.rev.intValue) { app.packs.installed().associate { it.pkg to it.label } }
    val packStatus by app.updater.packStatus.collectAsState()
    fun packName(p: String) = if (p.isEmpty()) "None (original icons)" else packLabels[p] ?: if (p == com.glasslauncher.tv.data.IconPacks.PROJECTIVY) "Projectivy (not on this TV yet)" else p
    // Where the remote is: the pages, the settings, the choices beside them.
    var inRows by remember { mutableStateOf(false) }
    var inChoices by remember { mutableStateOf(false) }
    val pageFocus = remember { List(SettingsPages.PAGES.size) { FocusRequester() } }
    val searchFocus = remember { FocusRequester() }
    val choices = remember { FocusRequester() }
    // One list takes another's place: the line under the remote goes, and the focus would fall on the first page (which then
    // opened). It waits here until the new list's line has it.
    val hold = remember { FocusRequester() }
    // (As the screen comes in, the focus passes over the first page by itself: that isn't choosing it.)
    var ready by remember { mutableStateOf(false) }
    // On the settings, or gone from them by itself: a row that's replaced loses the focus, and the first page would get it.
    val onRows = remember { booleanArrayOf(false) }
    var holding by remember { mutableStateOf(false) }
    fun swap(line: Int = -1) { holding = true; runCatching { hold.requestFocus() }; ask.go(line) }
    /** Group [name] opened (from its line, another group's link or a search). */
    fun openGroup(name: String) {
        cat = SettingsPages.PAGES.indexOf(SettingsPages.pageOf(name)); shownCat = cat
        swap(); group = name; picked.intValue = 0
    }

    fun io(block: suspend () -> String) = scope.launch(Dispatchers.IO) {
        toast(ctx, runCatching { block() }.getOrElse { it.message ?: "Failed" })
    }
    // The TV's own apps that aren't needed (data/Debloat), read and switched through its adb. [note]: what the last press did.
    fun unneeded(note: String?) {
        scope.launch {
            val deb = com.glasslauncher.tv.data.Debloat
            val r = kotlinx.coroutines.withContext(Dispatchers.IO) { deb.read(ctx) }
            val list = r.getOrElse { toast(ctx, "Allow TV access (ADB) first: the steps are below"); return@launch }
            if (list.isEmpty()) { toast(ctx, "None of the apps Glassio knows about is on this TV"); return@launch }
            fun flip(pkgs: List<String>, on: Boolean) = scope.launch(Dispatchers.IO) {
                val bad = pkgs.filter { deb.set(ctx, it, on).isFailure }
                if (bad.isNotEmpty()) toast(ctx, "The TV refused: " + bad.joinToString(", "))
                kotlinx.coroutines.delay(80)
                unneeded(null)
            }
            val back = deb.byGlassio(ctx).let { mine -> list.filter { !it.on && it.pkg in mine } }
            dialog = MenuDialog(note ?: "Unneeded apps (✓ = on)", list.map { f ->
                (if (f.on) "✓  " else "     ") + Lang.tr(f.app.title) + "  ·  " + Lang.tr(f.app.what) to {
                    if (f.on && f.screensaver) toast(ctx, "It is the TV's screensaver: choose another one first")
                    else flip(listOf(f.pkg), !f.on)
                    Unit
                }
            } + (if (back.isEmpty()) emptyList() else listOf("Turn back on what Glassio turned off (${back.size})" to { flip(back.map { it.pkg }, true); Unit })))
        }
    }
    // Simkl (from upstream Glassio): its app id comes from the phone page, then a sign-in code on the TV.
    fun connectSimkl() {
        val sk = app.cw.simkl
        scope.launch(Dispatchers.IO) {
            if (!sk.available) {
                val u = com.glasslauncher.tv.net.PhoneHost.start(app) ?: run { toast(ctx, "The TV is not on a network"); return@launch }
                val code = kotlinx.coroutines.flow.MutableStateFlow<String?>("Simkl Client ID")
                dialog = QrCodeDialog("Simkl: add its app id", u, code, "Scan, then paste the Client ID from simkl.com/settings/developer. Sign-in follows here.")
                var n = 0
                while (!sk.available && dialog != null && n++ < 600) kotlinx.coroutines.delay(1000)
                code.value = null
                if (!sk.available) return@launch
                kotlinx.coroutines.delay(400)
            }
            val pin = runCatching { sk.startPin() }.getOrElse { toast(ctx, "Simkl: ${it.message}"); return@launch }
            val code = kotlinx.coroutines.flow.MutableStateFlow<String?>(pin.code)
            dialog = QrCodeDialog("Connect Simkl", pin.qr, code, "Scan and approve on simkl.com (the code is filled in). This closes by itself.")
            val ok = sk.waitPin(pin) { dialog == null }
            code.value = null
            toast(ctx, if (ok) "Simkl connected" else "Simkl: ${sk.lastError}")
            if (ok) { st.cwSimkl = true; app.cw.pollNow(); tvRev.intValue++ }
        }
    }
    fun simklRows(): List<SRow> = buildList {
        tvRev.intValue
        val sk = app.cw.simkl
        if (!sk.connected) add(Act("Connect Simkl", "Scan a QR code with your phone and approve" + (if (!sk.available) " (first its app id, from the phone)" else ""), "") { connectSimkl() })
        else {
            add(Act("Simkl account", if (sk.user.isBlank()) "Signed in" else "Signed in as ${sk.user}", "Sign out", ok = true) {
                dialog = MenuDialog("Sign out of Simkl?", listOf("Sign out" to { sk.signOut(); tvRev.intValue++; toast(ctx, "Signed out of Simkl") }, "Cancel" to { }))
            })
            add(Toggle("Continue Watching from Simkl", "What you paused in any app that uses Simkl", { st.cwSimkl }, { st.cwSimkl = it; app.cw.pollNow() }))
            add(Toggle("Simkl \"Plan to watch\" in My List", "With your other lists; Saved in, in its sort menu, shows it alone", { st.librarySimkl }, { st.librarySimkl = it; scope.launch(Dispatchers.IO) { app.library.refreshSimkl() } }))
            add(Toggle("Adding to My List saves to Simkl too", "", { st.libraryToSimkl }, { st.libraryToSimkl = it }))
        }
        add(Toggle("Sync My List and Continue Watching", "Keeps them the same on every connected account: Nuvio, Trakt and Simkl (Stremio is read). Removing a title removes it everywhere",
            { st.syncAll }, { on -> st.syncAll = on; if (on) app.sync.runSoon { m -> toast(ctx, m) } }))
    }
    // Jellyfin: the server's address, then a code approved in another Jellyfin app, or a user name and password.
    fun connectJellyfin(quick: Boolean) {
        val jf = app.cw.jellyfin
        dialog = TextEntry("Jellyfin server", jf.server, "jellyfin.local:8096") { raw ->
            if (raw.isBlank()) return@TextEntry
            scope.launch(Dispatchers.IO) {
                val base = jf.normalize(raw)
                jf.check(base).getOrElse { toast(ctx, "Jellyfin: ${it.why}"); return@launch }
                suspend fun done() {
                    toast(ctx, "Jellyfin connected")
                    app.cw.pollNow(); tvRev.intValue++
                    runCatching { app.library.refreshJellyfin(); app.catalogs.refresh() }.onFailure { com.glasslauncher.tv.data.Glog.w("Jellyfin: first read", it) }
                }
                if (quick) {
                    val (c, secret) = jf.quickStart(base).getOrElse { toast(ctx, "Jellyfin: ${it.why}"); return@launch }
                    val code = kotlinx.coroutines.flow.MutableStateFlow<String?>(c)
                    dialog = QrCodeDialog("Connect Jellyfin", "$base/web/#/quickconnect", code,
                        "Scan, or in a Jellyfin app already signed in open your profile, Quick Connect, and enter the code. This closes by itself.")
                    val r = jf.quickWait(base, secret) { dialog == null }
                    code.value = null
                    r.onSuccess { done() }.onFailure { if (it.message != "Cancelled") toast(ctx, "Jellyfin: ${it.why}") }
                } else kotlinx.coroutines.withContext(Dispatchers.Main) {
                    dialog = TextEntry("Jellyfin user name", jf.userName, "User name") { user ->
                        scope.launch { delay150(); dialog = TextEntry("Jellyfin password", "", "Left empty if it has none", secret = true) { pw ->
                            scope.launch(Dispatchers.IO) { jf.signIn(base, user, pw).onSuccess { done() }.onFailure { toast(ctx, "Jellyfin: ${it.why}") } }
                        } }
                    }
                }
            }
        }
    }
    fun jellyfinRows(): List<SRow> = buildList {
        tvRev.intValue
        val jf = app.cw.jellyfin
        if (!jf.connected) {
            add(Act("Connect Jellyfin", "Your own server's films and series: its address, then a code you approve in another Jellyfin app", "") { connectJellyfin(true) })
            add(Act("  · With a password instead", "The server's address, your user name and password", "") { connectJellyfin(false) })
            return@buildList
        }
        add(Act("Jellyfin account", "Signed in as ${jf.userName} · ${jf.serverName.ifBlank { jf.server }}" + if (com.glasslauncher.tv.data.Jellyfin.installed(ctx)) "" else ". Install the Jellyfin app to open its titles", "Sign out", ok = true) {
            dialog = MenuDialog("Sign out of Jellyfin?", listOf("Sign out" to { scope.launch(Dispatchers.IO) {
                jf.signOut(); app.cw.dropJellyfin(); app.library.refreshJellyfin(); tvRev.intValue++; toast(ctx, "Signed out of Jellyfin")
                runCatching { app.catalogs.refresh() }
            }; Unit }, "Cancel" to { }))
        })
        add(Toggle("Continue Watching from Jellyfin", "What you are partway through on the server", { st.cwJellyfin }, { st.cwJellyfin = it; if (it) app.cw.pollNow() else scope.launch(Dispatchers.IO) { app.cw.dropJellyfin() } }))
        add(Toggle("Jellyfin libraries in the catalogs", "Each film and series library, newest first. Choose which in Catalogs", { st.catalogsJellyfin }, { st.catalogsJellyfin = it; scope.launch(Dispatchers.IO) { runCatching { app.catalogs.refresh() } } }))
        add(Toggle("Jellyfin favourites in My List", "With your other lists; Saved in, in its sort menu, shows it alone", { st.libraryJellyfin }, { st.libraryJellyfin = it; scope.launch(Dispatchers.IO) { app.library.refreshJellyfin() } }))
        add(Toggle("Jellyfin in Search", "Your server's titles first", { st.searchJellyfin }, { st.searchJellyfin = it }))
        add(Toggle("Prefer Jellyfin", "Any title your server has opens in the Jellyfin app, wherever you found it", { st.playJellyfin }, { st.playJellyfin = it }))
    }
    // A row that opens another group (things that belong together are reachable from both).
    fun link(name: String, desc: String): SRow = Act("→ " + com.glasslauncher.tv.data.I18n.tr(name), desc, "") { openGroup(name) }
    // TMDB: the token is checked with TMDB itself whenever it changes, so "Set" means it really works.
    fun tmdbRow(): SRow {
        val t = st.tmdbToken
        val (value, ok) = when {
            t.isBlank() && st.tmdbKey.isBlank() -> "Not set" to null
            t.isBlank() -> if (tmdbOk == false) "Not working" to false else "Built in" to true.takeIf { tmdbOk == true }
            com.glasslauncher.tv.data.Tmdb.looksLikeApiKey(t) -> "API Key, not the token" to false
            tmdbOk == true -> "Set" to true
            tmdbOk == false -> "Not working" to false
            tmdbChecking -> "Checking…" to null
            else -> "Set (couldn't check, offline?)" to null
        }
        return Act("TMDB token", if (t.isBlank() && st.tmdbKey.isNotBlank()) "Pictures, stories and ratings come from TMDB with Glassio's own token. Add yours to use it instead: the API Read Access Token (long, starts eyJ…)"
            else "Use the API Read Access Token (long, starts eyJ…), not the short API Key",
            value, ok) {
            dialog = TextEntry("TMDB API Read Access Token", "", "The long token starting eyJ… (not the 32-character API Key). Easier from the phone page") {
                st.tmdbToken = it; app.catalogs.clearEnrichment()
            }
        }
    }
    // Connect / sign out of the Nuvio account: the same row in Menu & Library, Catalogs and Nuvio, Stremio & Home Assistant.
    fun nuvioAccountRow(): SRow =
        if (!app.library.nuvio.connected) Act("Connect Nuvio account", "Scan a QR code with your phone and approve, like signing in to Nuvio on a TV", if (nuvioUrl != null) "Waiting…" else "") {
                        val appCtx = ctx.applicationContext
                        app.library.connectNuvio { msg -> toast(appCtx, msg) }
                        scope.launch {
                            var n = 0
                            while (app.library.nuvioUrl.value == null && n++ < 60) kotlinx.coroutines.delay(100)
                            app.library.nuvioUrl.value?.let { u -> dialog = QrCodeDialog("Connect Nuvio", u, nuvioShort,
                                "Scan with your phone and approve on nuvio.tv. This closes by itself once you approve.") }
                        }
                    } else Act("Nuvio account", "Signed in" + app.library.nuvio.email.takeIf { it.isNotBlank() }?.let { " as $it" }.orEmpty() + ": Library, add-ons and saving use it", "Sign out") {
                        dialog = MenuDialog("Sign out of Nuvio?", listOf("Sign out" to {
                            app.library.nuvio.signOut(); app.library.nuvioList.value = emptyList(); st.libraryNuvio = st.libraryNuvio; toast(ctx, "Signed out of Nuvio")
                        }, "Cancel" to { }))
                    }
    // Connect / sign out of the Stremio account: the same row in Menu & Library, Catalogs and Nuvio, Stremio & Home Assistant.
    fun stremioAccountRow(): SRow =
        if (!app.library.stremio.connected) Act("Connect Stremio account", "Scan a QR code with your phone, sign in to Stremio there and confirm, like the Stremio TV app", if (stremioUrl != null) "Waiting…" else "") {
                        val appCtx = ctx.applicationContext
                        app.library.connectStremio { msg -> toast(appCtx, msg) }
                        scope.launch {
                            var n = 0
                            while (app.library.stremioUrl.value == null && n++ < 60) kotlinx.coroutines.delay(100)
                            app.library.stremioUrl.value?.let { u -> dialog = QrCodeDialog("Connect Stremio", u, stremioShort,
                                "Scan with your phone, sign in to Stremio and confirm. This closes by itself once you do.") }
                        }
                    } else Act("Stremio account", "Signed in" + app.library.stremio.email.takeIf { it.isNotBlank() }?.let { " as $it" }.orEmpty() + ": Library, add-ons and saving use it", "Sign out") {
                        dialog = MenuDialog("Sign out of Stremio?", listOf("Sign out" to {
                            app.library.stremio.signOut(); app.library.stremioList.value = emptyList(); st.libraryStremio = st.libraryStremio; toast(ctx, "Signed out of Stremio")
                        }, "Cancel" to { }))
                    }


    val pages = listOf(
        Category("Performance") {
            fun custom() { st.perfMode = "custom" }
            listOf(
                Adjust("Mode", when (st.perfMode) {
                    "auto" -> "Picked for this TV from its memory and graphics chip"
                    "performance" -> "Smoothest: lighter pictures, quick fades, flat glass, and no parallax, tilt or trailers by themselves"
                    "quality" -> "Sharpest: original pictures, slow fades, full glass"
                    "balanced" -> "Sharp pictures, smooth navigation"
                    else -> "Your own mix of the settings below"
                }, {
                    fun n(m: String) = when (m) { "performance" -> "Performance"; "quality" -> "Quality"; "balanced" -> "Balanced"; else -> "Custom" }
                    if (st.perfMode == "auto") "Auto (${Lang.tr(n(st.autoTier))})" else n(st.perfMode)
                }, { st.applyMode(cycle(listOf("auto", "performance", "balanced", "quality"), st.perfMode.takeIf { m -> m != "custom" } ?: "auto", it)) }, { listOf("Auto", "Performance", "Balanced", "Quality") }),
                Adjust("Glass detail", "Resolution of the picture the glass bends (higher = crisper glass, more memory)", {
                    when (st.glassRes) { 720 -> "Sharp (720 px)"; else -> "Standard (480 px)" }
                }, { st.glassRes = cycle(listOf(480, 720), st.glassRes, it); custom() }, { listOf("Standard (480 px)", "Sharp (720 px)") }),
                Adjust("Picture quality", "The home screen's big picture", { if (st.imageQuality == "high") "High (1280 px)" else "Maximum (original)" },
                    { st.imageQuality = cycle(listOf("high", "max"), st.imageQuality, it); custom() }, { listOf("High (1280 px)", "Maximum (original)") }),
                Adjust("Picture cache", "Posters and backdrops kept on the TV's storage (fewer downloads; less free space). From the next start of Glassio",
                    { if (st.cacheMb >= 1024) "%.1f GB".format(st.cacheMb / 1024f) else "${st.cacheMb} MB" }, { st.cacheMb += it * 256 }),
                // Also on Home and Clock & glass: the same rows (a change there makes the mode Custom too).
                transitionRow(st),
                refractionRow(st),
            )
        },
        Category("Home") {
            val preset = Presets.on(st)
            val named = Presets.byId(st, preset)
            listOf(
                Act("Presets", "Twelve whole looks, seen on your own Home before you choose. Save your own, or let them change with the time of day.", named?.let { if (it.own) it.name else Lang.tr(it.name) }.orEmpty(),
                    pictures = { f -> PresetPictures(app, preset, f, s) }) { gallery = true },
                Adjust("Accent colour", "LIVE, NEW, the progress bars and the FILM / SERIES line, on Home and the Live TV page", {
                    (ACCENTS.firstOrNull { it.first == st.accent } ?: ACCENTS[0]).second.first
                }, { st.accent = cycle(ACCENTS.map { it.first }, st.accent, it) }, { ACCENTS.map { it.second.first } }),
                Adjust("Text size", "Every screen of Glassio's own, and Live TV's (unless it has its own in Live TV's settings)", {
                    (TEXT_SIZES.firstOrNull { it.first == st.textSize } ?: TEXT_SIZES[1]).second.first
                }, { st.textSize = cycle(TEXT_SIZES.map { it.first }, st.textSize, it) }, { TEXT_SIZES.map { it.second.first } }),
                Adjust("First under the picture", "Apps: your apps in a dock, one press down. Continue watching: that row, and the apps further down",
                    { when (st.homeFirst) { "watch" -> "Continue watching"; "live" -> "On now on your channels"; "trending" -> "Trending now"; "picture" -> "Only the picture"; else -> "Apps" } },
                    { st.homeFirst = cycle(listOf("apps", "watch", "live", "trending", "picture"), st.homeFirst, it) }, { listOf("Apps", "Continue watching", "On now on your channels", "Trending now", "Only the picture") },
                    about = listOf("", "", "When Live TV on Home is on", "When Recommendations are on", "It fills the screen; the rows come up as you go down")),
                Adjust("My List on Home", "Airing this week, Movies and Series: from your Nuvio library, your Stremio library or both", {
                    when (st.homeSource) { "nuvio" -> "Nuvio"; "stremio" -> "Stremio"; else -> "Nuvio and Stremio" }
                }, { st.homeSource = cycle(listOf("both", "nuvio", "stremio"), st.homeSource, it); app.shelf.rebuild() }, { listOf("Nuvio and Stremio", "Nuvio", "Stremio") }),
                Toggle("Today page", "Your matches, new episodes, recordings and what's set for today, with the weather: in Control Center, and at the front of At a glance in the morning", { st.todayPage }, { st.todayPage = it }),
                Toggle("Open Today in the morning", "The first time Home shows after 5 a.m., Today opens by itself", { st.todayMorning }, { st.todayMorning = it }),
                Toggle("Airing this week", "New episodes of the series in your library: out now, or when they come out", { st.homeAiring }, { st.homeAiring = it }),
                Toggle("Movies in your library", "", { st.homeMovies }, { st.homeMovies = it }),
                Toggle("Series in your library", "", { st.homeSeries }, { st.homeSeries = it }),
                Act("Home rows", "Put the rows in your order, turn them off or give them your own name", "") {
                    fun rows(): MenuDialog = MenuDialog("Home rows", com.glasslauncher.tv.data.HomeRows.order(st.homeOrder, st.homeFirst).filter { n ->
                        // Your collections: only those there are, by their own names.
                        com.glasslauncher.tv.data.Collections.slotOf(n)?.let { slot -> com.glasslauncher.tv.data.Collections.parse(st.myCollections).any { it.slot == slot } } ?: true
                    }.map { n ->
                        val off = n in st.homeHidden.split(',')
                        val slot = com.glasslauncher.tv.data.Collections.slotOf(n)
                        val own = if (slot != null) com.glasslauncher.tv.data.Collections.parse(st.myCollections).firstOrNull { it.slot == slot }?.name.orEmpty()
                        else com.glasslauncher.tv.data.HomeRows.name(st.homeNames, n)
                        (if (off) "○  " else "●  ") + own.ifEmpty { Lang.tr(com.glasslauncher.tv.data.HomeRows.title(n)) } to {
                            fun again() { scope.launch { kotlinx.coroutines.delay(80); dialog = rows() } }
                            scope.launch {
                                kotlinx.coroutines.delay(80)
                                dialog = MenuDialog(own.ifEmpty { Lang.tr(com.glasslauncher.tv.data.HomeRows.title(n)) }, buildList {
                                    if (n != com.glasslauncher.tv.data.HomeRows.pinned(st.homeFirst)) add("Move up" to { st.homeOrder = com.glasslauncher.tv.data.HomeRows.move(st.homeOrder, n, -1, st.homeFirst); again() })
                                    if (n != com.glasslauncher.tv.data.HomeRows.pinned(st.homeFirst)) add("Move down" to { st.homeOrder = com.glasslauncher.tv.data.HomeRows.move(st.homeOrder, n, 1, st.homeFirst); again() })
                                    if (n != "Apps") add((if (off) "Show" else "Hide") to {
                                        val l = st.homeHidden.split(',').filter { it.isNotEmpty() }
                                        st.homeHidden = (if (off) l - n else l + n).joinToString(",")
                                        again()
                                    })
                                    add("Rename" to {
                                        scope.launch {
                                            kotlinx.coroutines.delay(80)
                                            dialog = TextEntry("Row name", own, if (slot != null) "" else "Leave it empty for the usual name") { typed ->
                                                if (slot != null) st.myCollections = com.glasslauncher.tv.data.Collections.write(com.glasslauncher.tv.data.Collections.rename(com.glasslauncher.tv.data.Collections.parse(st.myCollections), slot, typed))
                                                else st.homeNames = com.glasslauncher.tv.data.HomeRows.rename(st.homeNames, n, typed)
                                                again()
                                            }
                                        }
                                        Unit
                                    })
                                    if (slot != null) add("Delete this collection" to {
                                        st.myCollections = com.glasslauncher.tv.data.Collections.write(com.glasslauncher.tv.data.Collections.delete(com.glasslauncher.tv.data.Collections.parse(st.myCollections), slot))
                                        again()
                                    })
                                })
                            }
                            Unit
                        }
                    })
                    dialog = rows()
                },
                Toggle("Collections", "Rows of Pixar, Studio Ghibli and Marvel Studios films", { st.homeCollections }, { st.homeCollections = it }),
                Toggle("Your collections", "Your own rows: hold OK on a title, or use its page, to add it to one", { st.homeMine }, { st.homeMine = it }),
                Toggle("For You", "A row picked on this TV from what you watch and save. It sends nothing anywhere", { st.homeForYou }, { st.homeForYou = it }),
                Adjust("For You cards", "Large: wide cards that say why each title is there. Posters: as the other rows",
                    { if (st.forYouCards == "posters") "Posters" else "Large" }, { st.forYouCards = cycle(listOf("large", "posters"), st.forYouCards, it) }, { listOf("Large", "Posters") }),
                Toggle("Live TV on Home", "On now on your favourite channels, and Starting soon (OK sets a reminder)", { st.homeLive }, { st.homeLive = it }),
                Toggle("Automatic rows", "Because you watched, and Quick watches from your library", { st.homeAuto }, { st.homeAuto = it }),
                Adjust("Posters on Home", "Upright, or wide with the title's own picture",
                    { if (st.homePosters == "wide") "Horizontal" else "Vertical" },
                    { st.homePosters = cycle(listOf("tall", "wide"), st.homePosters, it) }, { listOf("Vertical", "Horizontal") }),
                Toggle("Numbers on charts", "Trending and popular titles have their place on the poster", { st.posterRank }, { st.posterRank = it }),
                Toggle("Service logos on posters", "The logo of the service it streams on, above the title's (needs a TMDB token)", { st.posterService }, { st.posterService = it }),
                Toggle("Posters open up when selected", "Rest on a poster: it opens into a wide card with its picture, rating, year and genres", { st.homeExpand }, { st.homeExpand = it }),
                Toggle("Big picture follows the selection", "The title selected in a row fills the top of the page", { st.homeFollow }, { st.homeFollow = it }),
                Adjust("Open card", "Wide: the whole card is the picture with the title's logo, its details under the row. Classic: picture, buttons and details in the card",
                    { if (st.cardShape == "classic") "Classic" else "Wide" },
                    { st.cardShape = cycle(listOf("wide", "classic"), st.cardShape, it) }, { listOf("Wide", "Classic") }),
                Adjust("Trailer in the open card", "A poster opened up plays its trailer in its picture after this long on it",
                    { if (st.cardTrailerSec <= 0) "Off" else "After ${st.cardTrailerSec} s" },
                    { st.cardTrailerSec = cycle(listOf(0, 2, 3, 5, 8, 10), st.cardTrailerSec, it) }, { listOf("Off") + listOf(2, 3, 5, 8, 10).map { "After $it s" } }),
                Toggle("Trailer sound in the card", "With the wide card: its trailer plays with sound, fading in (off: muted)", { st.cardTrailerSound }, { st.cardTrailerSound = it }),
                Adjust("Card opens after", "How long on a poster before it opens up", { cardWait(st.cardOpenMs) },
                    { st.cardOpenMs = cycle(CARD_WAITS, st.cardOpenMs, it) }, { CARD_WAITS.map(::cardWait) }),
                Adjust("Card opening", "Together: it widens, its picture and details come in at once, quickly. Staggered: the picture first, then the details",
                    { if (st.cardOpen == "staggered") "Staggered" else "Together" },
                    { st.cardOpen = cycle(listOf("together", "staggered"), st.cardOpen, it) }, { listOf("Together", "Staggered") }),
                Toggle("Keep the row open", "With a card open, the next one along the row opens straight away while the last one closes", { st.cardKeepOpen }, { st.cardKeepOpen = it }),
                Adjust("Card style", "An opened poster: Lighter, the lighter grey of the streaming apps. Dark: as dark as the page",
                    { when (st.cardStyle) { "dark" -> "Dark"; "light" -> "Lighter"; else -> "Follow theme" } },
                    { st.cardStyle = cycle(listOf("theme", "light", "dark"), st.cardStyle, it) }, { listOf("Follow theme", "Lighter", "Dark") }),
                Toggle("Follow the TV's animation speed", "Off: pages, menus, the big picture's title change and the cards move at their own speed, as on the streaming apps. On: at the TV's speed (Developer options), faster on some TVs",
                    { st.homeTvSpeed }, { st.homeTvSpeed = it }),
                Adjust("Slow zoom", "The pictures slowly zoom in from the moment they come in: the big picture, an open card, or both",
                    { when (st.slowZoom) { "off" -> "Off"; "hero" -> "Big picture"; "cards" -> "Cards"; else -> "Both" } },
                    { st.slowZoom = cycle(listOf("off", "hero", "cards", "both"), st.slowZoom, it) }, { listOf("Off", "Big picture", "Cards", "Both") }),
                Note("The big picture: titles from your catalogs (Settings › My List and catalogs › Catalogs). Play opens one; My List saves it; ◀ on Play and ▶ on My List go to the previous and next title. Hold OK on Play: Not interested, or another picture."),
                Adjust("Big picture shows", "Everything: your catalogs' titles (and the recommendations when they're on). Recommendations only: trending and popular titles from TMDB",
                    { if (st.heroSource == "recs") "Recommendations only" else "Everything" },
                    { st.heroSource = cycle(listOf("all", "recs"), st.heroSource, it) }, { listOf("Everything", "Recommendations only") }),
                Adjust("Changing title", "Quick: the words fade out as the picture crossfades, and the new ones fade in as it ends (under a second). In steps: one after the other, slower. All at once: words and picture together",
                    { when (st.heroChange) { "fade" -> "All at once"; "steps" -> "In steps"; else -> "Quick" } },
                    { st.heroChange = cycle(listOf("quick", "steps", "fade"), st.heroChange, it) }, { listOf("Quick", "In steps", "All at once") }),
                Adjust("Motion", "Prime Video: Home moves as Prime Video does (the selected card stays at the left with an outline, the row slides under it, the words and the picture change in its steps). Apple TV: the selected card lifts and leans, with no outline. Glassio: cards lift, and the title change above",
                    { when (st.motion) { "smooth" -> "Glassio"; "apple" -> "Apple TV"; else -> "Prime Video" } },
                    { st.motion = cycle(listOf("prime", "apple", "smooth"), st.motion, it); com.glasslauncher.tv.live.LiveHome.setMotion(ctx, st.primeMotion, st.appleMotion) }, { listOf("Prime Video", "Apple TV", "Glassio") }),
                Adjust("Going down the page", "Softens: the big picture blurs behind the rows, as on Apple TV. Stays clear: it only darkens",
                    { if (st.heroScroll == "stay") "Stays clear" else "Softens" },
                    { st.heroScroll = cycle(listOf("away", "stay"), st.heroScroll, it) }, { listOf("Softens", "Stays clear") }),
                Adjust("Episodes", "A series' page. List: seasons down the left, a line for each episode. Stills: as on Apple TV, the seasons in a row and each episode as a picture",
                    { if (st.episodesLook == "stills") "Stills" else "List" },
                    { st.episodesLook = cycle(listOf("list", "stills"), st.episodesLook, it) }, { listOf("List", "Stills") }),
                Toggle("Top Shelf", "As on Apple TV: the app selected in the dock fills the screen with what you were watching in it", { st.topShelf }, { st.topShelf = it }),
                Toggle("Because you watched", "Every third title is one like what's in Continue watching (it says why)", { st.heroBecause }, { st.heroBecause = it }),
                Toggle("Seasonal picks first", "Horror in October, Christmas titles in December, romance in February", { st.heroSeasonal }, { st.heroSeasonal = it }),
                Adjust("Trailers", if (st.trailerMode == "auto" && TrailerGuard.tripped(ctx)) "Off for now: they kept failing on this TV. Choose On to try again"
                    else "After a few seconds on a title, its trailer plays behind it (Trailer mode: how). Auto turns them off if they keep failing",
                    { when (st.trailerMode) { "on" -> "On"; "off" -> "Off"; else -> "Auto" } },
                    { st.trailerMode = cycle(listOf("auto", "on", "off"), st.trailerMode, it); if (st.trailerMode == "on") TrailerGuard.playedWell(ctx) }, { listOf("Auto", "On", "Off") }),
                Adjust("  · Trailer mode", "Normal: muted, behind the title and the rows. Cinematic: with sound, and after a few seconds it takes over the screen; any button brings the page back",
                    { if (st.trailerLook == "cinematic") "Cinematic" else "Normal" },
                    { st.trailerLook = if (st.trailerLook == "cinematic") "normal" else "cinematic" }, { listOf("Normal", "Cinematic") }),
                Adjust("Trailer player", "Glassio's own player plays YouTube's video straight, light on memory (as NuvioTV does). Web: YouTube's page in a web view, as before",
                    { if (st.trailerEngine == "web") "Web" else "Glassio's own" },
                    { st.trailerEngine = if (st.trailerEngine == "web") "native" else "web" }, { listOf("Glassio's own", "Web") }),
                Toggle("Trailer on More info", "On a title's page its trailer plays with sound after a few seconds, then takes over the screen with Play at the bottom left; any button brings the page back",
                    { st.titleTrailer }, { st.titleTrailer = it }),
                Adjust("OK on a card", "Open its title page, or play straight away", { if (st.cardOk == "play") "Play straight away" else "Title page" },
                    { st.cardOk = cycle(listOf("title", "play"), st.cardOk, it) }, { listOf("Title page", "Play straight away") }),
                Adjust("OK on Continue watching", "Resume in its app: Stremio plays it where you left off; Nuvio opens on it (its links can't start a stream). As other cards: as OK on a card",
                    { if (st.cwOk == "card") "As other cards" else "Resume in its app" },
                    { st.cwOk = cycle(listOf("resume", "card"), st.cwOk, it) }, { listOf("Resume in its app", "As other cards") }),
                Toggle("Rich title pages", "Title pages show where to watch, Live TV and your recordings included, and the cast with their other titles", { st.titleRich }, { st.titleRich = it }),
                Toggle("  · Tell me when it's on", "A title that isn't on your channels offers a reminder for the first time it is", { st.titleTell }, { st.titleTell = it }),
                Adjust("Recommendations", "Trending and popular titles from TMDB. Auto: with no Nuvio or Stremio account signed in",
                    { when (st.recsMode) { "always" -> "Always"; "off" -> "Off"; else -> "Auto" } },
                    { st.recsMode = cycle(listOf("auto", "always", "off"), st.recsMode, it); scope.launch(Dispatchers.IO) { runCatching { app.recs.refresh() } } }, { listOf("Auto", "Always", "Off") }),
                Adjust("Match cards", "Live TV's cards for a match: in its teams' colours with their crests and the score, or the show's picture",
                    { if (st.matchCards) "Team colours" else "Show picture" },
                    { st.matchCards = !st.matchCards }, { listOf("Team colours", "Show picture") }),
                Toggle("Channel colours", "A channel's card without a picture is in its logo's own colour", { st.channelColors }, { st.channelColors = it }),
                Adjust("Live TV opens on", "The list the Live TV page shows first",
                    { LiveTabs.KEYS.firstOrNull { it.first == st.livePageTab }?.second ?: LiveTabs.RECENT },
                    { st.livePageTab = cycle(LiveTabs.KEYS.map { it.first }, st.livePageTab, it) }, { LiveTabs.KEYS.map { it.second } }),
                Act("Titles you're not interested in", if (st.heroHidden.isEmpty()) "None" else "${st.heroHidden.size} kept off the big picture", if (st.heroHidden.isEmpty()) "" else "Show them again") {
                    if (st.heroHidden.isNotEmpty()) { st.heroHidden = emptyList(); toast(ctx, "They're back on the big picture") }
                },
                Toggle("Auto-play", "Titles change on their own while the big picture is selected", { st.heroAutoplay }, { st.heroAutoplay = it }),
                Adjust("Title time", "Seconds before the next title", { "${st.heroIntervalSec} s" }, { st.heroIntervalSec += it }),
                transitionRow(st),
                Adjust("Title style", "Logo image, plain text, or nothing", {
                    when (st.titleMode) { "logo" -> "Logo"; "text" -> "Text"; else -> "Hidden" }
                }, { st.titleMode = cycle(listOf("logo", "text", "hidden"), st.titleMode, it) }, { listOf("Logo", "Text", "Hidden") }),
                Adjust("Logo / title size", "Logos are evened out so wide and tall ones look the same size", { pct(st.titleScale) }, { st.titleScale = tenth(st.titleScale, it) }),
                Adjust("Synopsis lines", "", { "${st.synopsisLines}" }, { st.synopsisLines += it }),
                Adjust("Titles per catalog", "Reload to apply", { "${st.perCatalog}" }, { st.perCatalog += it * 5 }),
                Adjust("Total titles", "0 = every title, endless loop", { if (st.maxItems == 0) "Unlimited" else "${st.maxItems}" }, { st.maxItems = (st.maxItems + it * 10).coerceAtLeast(0) }),
                Toggle("Shuffle all catalogs", "Random order across every catalog, a new mix each time the list loads", { st.shuffle }, { st.shuffle = it }),
                Adjust("Synopsis language", "Needs a TMDB token. English is used when a title has no text in this language", { com.glasslauncher.tv.data.LANG_NAMES[st.descLang] ?: "English" }, {
                    st.descLang = cycle(com.glasslauncher.tv.data.TMDB_LANGS.keys.toList(), st.descLang, it); app.catalogs.clearEnrichment()
                }, { com.glasslauncher.tv.data.TMDB_LANGS.keys.map { com.glasslauncher.tv.data.LANG_NAMES[it] ?: "English" } }),
                Adjust("Artwork", "Which picture each title uses", {
                    when (st.artChoice) { "second" -> "Second picture"; "best" -> "Highest resolution"; "addon" -> "Add-on picture"; else -> "Main (TMDB)" }
                }, { st.artChoice = cycle(listOf("main", "second", "best", "addon"), st.artChoice, it) }, { listOf("Main (TMDB)", "Second picture", "Highest resolution", "Add-on picture") }),
                Act("Reset pictures picked per title", "", "") { st.clearArtPicks(); toast(ctx, "Every title is back to the Artwork setting") },
                Act("Reload titles now", "") { io { app.catalogs.refresh(); app.catalogs.status.value } },
            ) + buildList {
                // The widgets row, under the apps.
                add(Note("At a glance: a row under your apps with the weather's next days, your calendars' next events and Home Assistant readings. Home Assistant is set up under Settings › Remote and devices › Home Assistant. Long links and tokens are easiest pasted from your phone (Settings › Remote and devices › Phone remote)."))
                add(Toggle("At a glance row", "Under the apps on Home", { st.widgetsRow }, { st.widgetsRow = it }))
                add(Toggle("Weather forecast", "Today and the next four days, for the weather's city (Look › Clock and weather)", { st.widgetWeather }, { st.widgetWeather = it }))
                add(Toggle("Prayer times", if (st.weatherCity.isBlank()) "Set the weather's city first (Look › Clock and weather)" else "Today's five and how long to the next, for ${st.weatherCity}: worked out on the TV",
                    { st.widgetPrayer }, { st.widgetPrayer = it }))
                if (st.widgetPrayer) {
                    val ways = listOf("auto") + com.glasslauncher.tv.data.Prayer.METHODS.map { it.key }
                    add(Adjust("  · Method", "How Fajr and Isha are worked out. Automatic: the one most used where the TV's time zone is",
                        { com.glasslauncher.tv.data.Prayer.method(st.prayerMethod).name.let { if (st.prayerMethod == "auto") Lang.tr("Automatic") + " · " + Lang.tr(it) else it } },
                        { st.prayerMethod = cycle(ways, st.prayerMethod, it) }, { listOf(Lang.tr("Automatic")) + com.glasslauncher.tv.data.Prayer.METHODS.map { it.name } }))
                    add(Adjust("  · Asr", "Standard: Shafi'i, Maliki and Hanbali. Hanafi: later", { if (st.prayerHanafi) "Hanafi" else "Standard" }, { st.prayerHanafi = !st.prayerHanafi }, { listOf("Standard", "Hanafi") }))
                }
                val wifi = com.glasslauncher.tv.data.GuestWifi
                val wifiName = remember(tvRev.intValue) { wifi.name(ctx) }
                add(Toggle("Guest Wi-Fi", "A card with a QR code that puts a guest's phone on your Wi-Fi. The password stays on this TV: never backed up or synced",
                    { st.widgetWifi }, { on ->
                        st.widgetWifi = on; tvRev.intValue++
                        if (on && wifi.code(ctx) == null) toast(ctx, "Now set its name and password below")
                    }))
                if (st.widgetWifi) {
                    add(Act("  · Network name", "The guest Wi-Fi's name, exactly as phones show it", wifiName.ifBlank { "Not set" }) {
                        dialog = TextEntry("Network name", wifiName, "Your Wi-Fi's name (capitals matter)") { wifi.setName(ctx, it.trim()); tvRev.intValue++ }
                    })
                    add(Toggle("  · No password", "The guest Wi-Fi is an open network", { tvRev.intValue; wifi.open(ctx) }, { wifi.setOpen(ctx, it); tvRev.intValue++ }))
                    if (!wifi.open(ctx)) add(Act("  · Password", "Your guest Wi-Fi's password, for the code", if (wifi.hasPassword(ctx)) "Saved" else "Not set", ok = if (wifi.hasPassword(ctx)) true else null) {
                        dialog = TextEntry("Wi-Fi password", "", "The guest network's password (empty: remove it)", secret = true) { wifi.setPassword(ctx, it); tvRev.intValue++ }
                    })
                    wifi.code(ctx)?.let { code -> add(Act("  · Show the code", "Your guest Wi-Fi's QR code", "") { dialog = WifiCodeDialog(wifiName, code) }) }
                }
                add(Act("Calendars", if (st.calLinks.isEmpty()) "iCal links, like Google Calendar's secret address" else "${st.calLinks.size} linked: the next 3 events show",
                    if (st.calLinks.isEmpty()) "Add" else "Add or remove") {
                    dialog = MenuDialog("Calendars", st.calLinks.map { l ->
                        "Remove " + (runCatching { java.net.URI(l.replaceFirst(Regex("^webcals?://"), "https://")).host }.getOrNull() ?: l).take(40) to {
                            st.calLinks = st.calLinks - l; toast(ctx, "Calendar removed")
                        }
                    } + ("Add an iCal link" to {
                        scope.launch {
                            kotlinx.coroutines.delay(80)
                            dialog = TextEntry("Calendar link", "", "Its iCal address (https://… or webcal://…, ending .ics)") { l ->
                                if (Regex("^(https?|webcals?)://.+", RegexOption.IGNORE_CASE).matches(l.trim())) { st.calLinks = st.calLinks + l.trim(); toast(ctx, "Calendar added") }
                                else toast(ctx, "That isn't a link (it starts with https:// or webcal://)")
                            }
                        }
                    }))
                })
                add(Act("Home Assistant readings", if (st.haBase.isBlank() || st.haToken.isBlank()) "Set its address and token first: Settings › Remote and devices › Home Assistant"
                    else "${st.haEntities.size} on Home: sensors, doors, locks, climate, people…", "Choose") {
                    scope.launch {
                        val all = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { com.glasslauncher.tv.data.HomeWidgets.all(st.haBase, st.haToken) } }
                        all.onFailure { toast(ctx, it.message ?: "Couldn't reach Home Assistant") }
                        val list = all.getOrNull() ?: return@launch
                        if (list.isEmpty()) { toast(ctx, "Home Assistant has nothing to show"); return@launch }
                        fun menu(): MenuDialog = MenuDialog("Home Assistant readings", list.map { r ->
                            val on = r.id in st.haEntities
                            (if (on) "✓  " else "     ") + r.name + "  ·  " + r.value + (if (r.unit == "°") r.unit else if (r.unit.isNotBlank()) " " + r.unit else "") to {
                                st.haEntities = if (on) st.haEntities - r.id else st.haEntities + r.id
                                scope.launch { kotlinx.coroutines.delay(80); dialog = menu() }
                            }
                        })
                        dialog = menu()
                    }
                })
                // Profiles: each person's own Home (these settings, Continue watching's sources, hidden titles).
                val profs = app.profiles
                val now = profs.current()
                add(Note("Profiles: each person's own Home settings. Switch with the top bar's profile button (the round letter). The Nuvio, Stremio and Trakt accounts are the TV's: each profile picks which of them its Continue watching reads (Settings › Home › Continue Watching)."))
                for (p in profs.all()) {
                    add(Act(p.name + if (p.kids) " (Kids)" else "", if (p.id == now.id) "In use now" else "", "Rename or remove") {
                        dialog = MenuDialog(p.name, listOfNotNull(
                            "Rename" to {
                                scope.launch { kotlinx.coroutines.delay(80); dialog = TextEntry("Rename", p.name, "A name") { profs.rename(p.id, it) } }
                            },
                            // Its row gone, the focus to the one now in its place.
                            if (p.id != now.id) "Remove" to {
                                if (profs.delete(p.id)) {
                                    toast(ctx, "${p.name} removed")
                                    scope.launch { kotlinx.coroutines.delay(80); ask.go(picked.intValue) }
                                }
                            } else null,
                        ))
                    })
                }
                add(Toggle("Ask who's watching", "When Glassio starts, with more than one profile", { st.askProfile }, { st.askProfile = it }))
                add(Act("Home PIN", if (st.homePin.isBlank()) "None: Kids mode can be left freely" else "Asked to leave Kids mode", if (st.homePin.isBlank()) "Set" else "Change") {
                    val entry = TextEntry("Home PIN (4 digits)", "", "Asked to leave Kids mode", secret = true, digits = 4) { pin ->
                        if (pin.trim().matches(Regex("\\d{4}"))) { st.homePin = pin.trim(); toast(ctx, "PIN saved") }
                        else toast(ctx, "The PIN must be 4 digits")
                    }
                    dialog = if (st.homePin.isBlank()) entry else MenuDialog("Home PIN", listOf(
                        "Change" to { scope.launch { kotlinx.coroutines.delay(80); dialog = entry }; Unit },
                        "Remove the PIN" to { st.homePin = ""; toast(ctx, "PIN removed: Kids mode can be left freely") },
                    ))
                })
                add(Toggle("Kids Home", "A kids profile's own Home: a hello, big Keep watching cards, cartoons and their apps, rounder and bigger. Off: Home with family titles only", { st.kidsHome }, { st.kidsHome = it }))
                // In Kids mode (here after the PIN): which apps it shows.
                if (st.kidsMode) add(Act("Apps in Kids mode", "${st.kidsApps.size} chosen", "Choose") {
                    fun menu(): MenuDialog = MenuDialog("Apps in Kids mode", app.apps.ordered(includeHidden = true).map { e ->
                        (if (e.pkg in st.kidsApps) "✓  " else "     ") + e.label to {
                            st.kidsApps = if (e.pkg in st.kidsApps) st.kidsApps - e.pkg else st.kidsApps + e.pkg
                            scope.launch { kotlinx.coroutines.delay(80); dialog = menu() }
                        }
                    })
                    dialog = menu()
                })
            }
        },
        Category("Clock & glass") {
            // Collected, not read once: the city it found shows as soon as the lookup is back.
            val weatherFound by app.weather.found.collectAsState()
            listOf(
                Toggle("Show clock", "", { st.showClock }, { st.showClock = it }),
                Toggle("24-hour clock", "", { st.clock24h }, { st.clock24h = it }),
                Toggle("Show date", "Under the clock, like Apple TV", { st.showDate }, { st.showDate = it }),
                Adjust("Clock position", "", { if (st.clockPos == "right") "Right, by Settings" else "Left, like Apple TV" },
                    { st.clockPos = cycle(listOf("left", "right"), st.clockPos, it) }, { listOf("Left, like Apple TV", "Right, by Settings") }),
                Adjust("Weather", "Top bar, next to the settings button", {
                    when (st.weatherMode) { "off" -> "Off"; "temp" -> "Temperature"; else -> "Temperature + sky" }
                }, { st.weatherMode = cycle(listOf("condition", "temp", "off"), st.weatherMode, it); app.weather.reload() }, { listOf("Temperature + sky", "Temperature", "Off") }),
                Act("Weather city", st.weatherCity + weatherFound.takeIf { it.isNotBlank() }?.let { "  →  $it" }.orEmpty(), "Change") {
                    dialog = TextEntry("Weather city", st.weatherCity, "Baghdad") { st.weatherCity = it; app.weather.reload() }
                },
                Toggle("Fahrenheit", "", { st.weatherF }, { st.weatherF = it }),
                Toggle("Button names", "The round buttons at the top right say what they are (Alerts, Control Center) while selected", { st.topNames }, { st.topNames = it }),
                Adjust("Corner radius", "The Apps folder and its tiles (0 = square)", { "${st.cornerRadius}" }, { st.cornerRadius += it * 2 }),
                Adjust("Glass blur", "0 turns blur off", { "${st.blurRadius}" }, { st.blurRadius += it * 4 }),
                refractionRow(st),
                Adjust("Glass brightness", "", { "${st.glassTint}" }, { st.glassTint += it * 2 }),
                Adjust("App tiles", "Your apps on Home with a glass theme. Glass: live glass with the picture through each tile, as the original Glassio's dock. Frosted: the theme's frosted plate, as the Apps folder (lighter for a slow TV)",
                    { if (st.appTiles == "frosted") "Frosted" else "Glass" }, { st.appTiles = cycle(listOf("glass", "frosted"), st.appTiles, it) }, { listOf("Glass", "Frosted") }),
                Toggle("Colour on focus", "Your apps on Home and in the Apps folder, like tvOS: icons stay white, the selected one shows its colours on the plate below", { st.focusColor }, { st.focusColor = it }),
                Adjust("Selected icon plate", "Your apps on Home and in the Apps folder, with Colour on focus", { PLATE_NAMES[st.focusPlate] ?: "Dark" },
                    { st.focusPlate = cycle(PLATES, st.focusPlate, it) }, { PLATES.map { PLATE_NAMES[it] ?: "Dark" } }),
                Toggle("Bounce at the edges", "In the Apps folder: pressing past the first or last icon nudges it, like tvOS", { st.edgeBounce }, { st.edgeBounce = it }),
                Toggle("Lift selected icon", "In the Apps folder: the selected icon rises a little, glass and all", { st.tileLift }, { st.tileLift = it }),
                Toggle("Show phone apps too", "Apps without a TV launcher entry", { st.showMobileApps }, { st.showMobileApps = it; app.apps.reload() }),
                Toggle("Inputs in their own row", "On Home, the TV's inputs (HDMI) in a row of their own under the apps", { st.inputsRow }, { st.inputsRow = it }),
                Toggle("Name what's plugged in", "An input shows its device (Apple TV, PlayStation 5) instead of only HDMI 2, when the device tells the TV its name (HDMI control, or CEC, on)", { st.inputNames }, { st.inputNames = it; com.glasslauncher.tv.data.Inputs.changed.trySend(Unit) }),
            )
        },
        Category("Apps & icons") {
            val imported = st.dockOrder.size // read for recomposition on reorder
            @Suppress("UNUSED_VARIABLE") val unused = imported + allApps.size
            buildList {
                add(Adjust("Icon pack", "Projectivy's, once it's on this TV; or any other Projectivy, Blueprint or Nova pack, or the apps' own icons",
                    { packName(st.iconPack) },
                    { st.iconPack = cycle(packList, st.iconPack, it) }, { packList.map(::packName) }))
                if (com.glasslauncher.tv.data.IconPacks.PROJECTIVY !in packLabels) add(Act("Get the Projectivy icon pack",
                    packStatus.ifBlank { "Over 800 icons by SicMundus86, free. A 17 MB app from its own GitHub page" }, "Install") { app.updater.installPack() })
                add(Adjust("Apps in the dock", "How many show at once, Live TV and All apps counted", { "${st.dockApps}" }, { st.dockApps += it }))
                add(Toggle("Live TV in the dock", "The first tile: what's on the channel you watched last, and OK goes to it", { st.dockLive }, { st.dockLive = it }))
                add(Toggle("Show Apps folder", "All apps (hidden ones too), as a tile among your apps. Hidden apps stay listed below", { st.showFolder }, { st.showFolder = it }))
                // App lock (from upstream Glassio): hold OK on an app, then Lock; it asks for this code to open it.
                add(Act("App lock code", "Locked apps ask for it before they open. Lock one: hold OK on the app, then Lock" +
                    (if (st.lockedApps.isNotEmpty()) " · ${st.lockedApps.size} locked" else ""),
                    if (st.lockCode == "0000") "0000 · change it" else "Set", ok = st.lockCode != "0000") { AppLock.change(app, ctx) })
                add(Adjust("Apps folder background", "Behind the apps in the Apps folder", { styleName(st.dockStyle) },
                    { st.dockStyle = cycle(listOf("liquid", "water", "water_still", "clear", "amoled", "bow"), st.dockStyle, it); st.theme = "" }, { listOf("liquid", "water", "water_still", "clear", "amoled", "bow").map(::styleName) }))
                add(Adjust("Settings background", "Behind the icon picker", { styleName(st.panelStyle) },
                    { st.panelStyle = cycle(listOf("theme", "liquid", "clear", "amoled", "bow"), st.panelStyle, it) }, { listOf("theme", "liquid", "clear", "amoled", "bow").map(::styleName) }))
                add(Adjust("Icon style in the Apps folder", "How the plate behind every icon looks there", {
                    styleName(st.tileStyle)
                }, { st.tileStyle = cycle(listOf("liquid", "water", "water_still", "clear", "amoled", "bow"), st.tileStyle, it); st.theme = "" }, { listOf("liquid", "water", "water_still", "clear", "amoled", "bow").map(::styleName) }))
                add(Note("Change one icon: on the home screen hold OK on the app, then Change icon. Pick from an icon pack, the Apple TV icons, a photo on the TV, a link to a PNG, or send one from your phone (Manage from phone)."))
                add(Note("Icon packs: install any Android TV / Projectivy icon pack from Google Play, then choose it above. Every app takes the pack's icon; you can still change single apps."))
                add(Act("Find icon packs on Google Play", "Projectivy / Android TV icon packs", "") { openPlay(ctx, null, "projectivy icon pack") })
                add(Note("Many icons at once: copy <package>.png files (e.g. com.netflix.ninja.png) into the icon folder below, then Import."))
                add(Note("On the home screen, hold OK on an app for App info, Move, Change icon and Hide."))
                add(Note("Here: OK picks an app up, ◀ ▶ moves it, OK puts it down. Hold OK (or Menu) for its options."))
                add(Act("Import icons from the icon folder", "", "") {
                    val n = app.icons.importDropFolder(app.apps.apps.value.map { it.pkg })
                    toast(ctx, if (n > 0) "Imported $n icons" else "No new icons. Folder: ${app.icons.dropFolder.absolutePath}")
                })
                add(Note("Folder for <package>.png files: ${app.icons.dropFolder.absolutePath}"))
                app.apps.ordered(includeHidden = true).forEach { add(AppItem(it)) }
            }
        },
        Category("Menu & themes") {
            val themes = listOf("bow", "amoled", "liquid", "clear", "water_still", "water")
            listOf(
                Adjust("Theme", "Styles the whole app, Live TV included: glass, black, or Black on white (a light look)",
                    { if (st.theme.isBlank()) "Custom" else lookName(st.theme) }, { st.applyTheme(cycle(themes, st.theme.ifBlank { "liquid" }, it)) }, { themes.map(::lookName) }),
                Toggle("Live TV tab and Following", "Your IPTV channels with a full guide, and the teams and shows you follow", { st.menuLive }, { st.menuLive = it }),
                Toggle("Following tab", "The teams and shows you follow, in the top bar. Off, it's in Control Center.", { st.menuFollowing }, { st.menuFollowing = it }),
                Toggle("Sport page", "The game that matters fills the screen, with the day under it and a schedule. Off: the tab opens on Following.", { st.sportPage }, { st.sportPage = it }),
                Toggle("Sport tab", "The Sport page in the top bar while you follow a team or a show", { st.sportTab }, { st.sportTab = it }),
                Toggle("On now first on Following", "Your teams and leagues playing now come first, then whoever plays soonest. Off: the order you followed them.", { st.followSoonest }, { st.followSoonest = it }),
                Toggle("My List tab", "", { st.menuLibrary }, { st.menuLibrary = it }),
                Adjust("Tabs while you're in the page", "Fold: they close to the page's name. Hide: they go, with the clock and the buttons, as on Apple TV. Stay: always there. Going up brings them all back",
                    { when (st.topBar) { "hide" -> "Hide"; "stay" -> "Stay"; else -> "Fold" } },
                    { st.topBar = cycle(listOf("fold", "hide", "stay"), st.topBar, it) }, { listOf("Fold", "Hide", "Stay") }),
                Adjust("Page changes", "From one tab to another. Carry: the pages slide to the side you go. Dissolve: one melts into the next. Open: the page grows out of its tab",
                    { when (st.tabMotion) { "dissolve" -> "Dissolve"; "open" -> "Open"; else -> "Carry" } },
                    { st.tabMotion = cycle(listOf("carry", "dissolve", "open"), st.tabMotion, it) }, { listOf("Carry", "Dissolve", "Open") }),
                Toggle("Preview under the tabs", "Rest on a tab to see one thing from its page: the last channel, the match on now. Down, then OK, plays it", { st.tabRest }, { st.tabRest = it }),
                Toggle("Live match on the tabs", "A red dot on Sport while a team you follow plays", { st.homeTicker }, { st.homeTicker = it }),
                Note("Control Center"),
                Toggle("Weather in Control Center", "At its top. Off: the date (the weather's city is under Look › Clock and weather)", { st.menuWeather }, { st.menuWeather = it; app.weather.reload() }),
                // Its tiles, one by one: All settings and Who's watching always show.
                *ControlCenterRules.CHOICES.map { (k, name) ->
                    Toggle(name, "A tile in Control Center, the profile's button at the top right", { k !in st.ccHidden }, { on -> st.ccHidden = if (on) st.ccHidden - k else st.ccHidden + k })
                }.toTypedArray(),
                Toggle("Search everything", "Search also looks through the TV guide, your recordings and your library", { st.searchEverything }, { st.searchEverything = it }),
                Toggle("Mood and time filters", "Search shows Adventure, Scary, Under 2 hours and more, across your library, catalogs and charts", { st.moodFilters }, { st.moodFilters = it }),
            )
        },
        Category("My List") {
            listOf(
                Toggle("Trakt watchlist in My List", "Needs Trakt (Continue Watching)", { st.libraryTrakt }, { st.libraryTrakt = it; scope.launch(Dispatchers.IO) { app.library.refreshWatchlist() } }),
                Toggle("Nuvio library", if (app.library.nuvio.connected) "From your Nuvio account" + (app.library.nuvio.email.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") + ": Nuvio Legacy, the official Nuvio app and forks that sync with it"
                    else "Connect your Nuvio account first: Settings › Accounts and system › Accounts", { st.libraryNuvio }, { st.libraryNuvio = it; scope.launch(Dispatchers.IO) { app.library.refreshNuvio() } }),
                nuvioAccountRow(),
                Toggle("Save to the Nuvio library too", "The + button saves the title to your Nuvio account (Legacy, official Nuvio and forks see it). The TV keeps a title itself only when no account has it", { st.libraryToNuvio }, { st.libraryToNuvio = it }),
                Toggle("Stremio library", if (app.library.stremio.connected) "From your Stremio account" + (app.library.stremio.email.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") + ": the library the Stremio apps show"
                    else "Connect your Stremio account first: Settings › Accounts and system › Accounts", { st.libraryStremio }, { st.libraryStremio = it; scope.launch(Dispatchers.IO) { app.library.refreshStremio() } }),
                stremioAccountRow(),
                Toggle("Save to the Stremio library too", "The + button saves the title to your Stremio account. The TV keeps a title itself only when no account has it", { st.libraryToStremio }, { st.libraryToStremio = it }),
                Toggle("Save to the Trakt watchlist too", "The + button also adds the title on Trakt", { st.libraryToTrakt }, { st.libraryToTrakt = it }),
                Adjust("Page look", "Every page: Home, My List, Live TV, Sport, Search, title pages and Settings. Apple TV: cards and rows lift with a soft shadow, no outlines or hint lines; filters in one bar; Settings explains the selected row at the bottom. Classic: as before",
                    { if (st.pageLook == "classic") "Classic" else "Apple TV" },
                    { st.pageLook = cycle(listOf("apple", "classic"), st.pageLook, it); com.glasslauncher.tv.live.LiveHome.setMotion(ctx, st.primeMotion, st.appleMotion) }, { listOf("Apple TV", "Classic") }),
                Toggle("Up next in My List", "It opens on new episodes, what's on your channels and what you've started, with the title's picture behind. Off: on your films and series", { st.listUpNext }, { st.listUpNext = it }),
                Note("In My List: OK opens the title like the carousel. Hold OK (or Menu) for more, Remove included."),
            )
        },
        Category("Catalogs") {
            buildList {
                add(Act("Add add-ons from my phone (QR)", "Scan the code, paste add-on manifest links (Nuvio or Stremio) and your TMDB token", "") { phoneDialog = true })
                add(tmdbRow())
                add(Act("Connect to Nuvio", "Open Nuvio > Add-ons > Manage from phone first", "") { io { app.catalogs.connectLocal() } })
                add(Toggle("Add-ons from my Nuvio account", if (app.library.nuvio.connected) "The add-ons on your Nuvio account (${app.library.nuvio.email.ifBlank { Lang.tr("signed in") }}) too. One that's already here isn't added twice"
                    else "Connect your Nuvio account first: Settings › Accounts and system › Accounts", { st.catalogsNuvio }, { on -> io { app.catalogs.useAccount(on) } }))
                add(Toggle("Add-ons from my Stremio account", if (app.library.stremio.connected) "The add-ons on your Stremio account (${app.library.stremio.email.ifBlank { Lang.tr("signed in") }}) too. One that's already here isn't added twice"
                    else "Connect your Stremio account first: Settings › Accounts and system › Accounts", { st.catalogsStremio }, { on -> io { app.catalogs.useStremio(on) } }))
                add(Act("Add add-on link", "Paste a manifest link", "") {
                    dialog = TextEntry("Add-on link", "", "https://…/manifest.json or stremio://…") { u -> io { app.catalogs.addAddon(u) } }
                })
                add(Act("Refresh catalogs", status, "") { io { app.catalogs.refresh(); app.catalogs.status.value } })
                add(Act("Select all catalogs", "", "") { app.catalogs.selectAll(true); io { app.catalogs.refresh(); "Done" } })
                add(Act("Select none", "", "") { app.catalogs.selectAll(false); io { app.catalogs.refresh(); "Done" } })
                addons.sorted().forEach { u ->
                    add(Act("Add-on · ${app.catalogs.addonName(u)}", hostOf(u), "Remove") {
                        dialog = MenuDialog("Remove ${app.catalogs.addonName(u)}?", listOf("Remove add-on" to { io { app.catalogs.removeAddon(u) } }))
                    })
                }
                (accountAddons.size + stremioAddons.size).let { _ -> app.catalogs.accountOnly() }.sorted().forEach { u ->
                    val from = app.catalogs.accountOf(u)
                    add(Act("Add-on · ${app.catalogs.addonName(u)}", "From your $from account · " + hostOf(u), "") { toast(ctx, "Add or remove it in $from; it updates here on the next refresh") })
                }
                if (catalogs.isEmpty()) add(Note("No catalogs yet. Connect to Nuvio or Stremio, or add an add-on link."))
                catalogs.forEach { c ->
                    add(Toggle(c.name, "${c.addonName} · ${c.type}", { c.key in selected }, {
                        app.catalogs.toggleCatalog(c.key)
                    }))
                }
            }
        },
        Category("Continue Watching") {
            val cwList by app.cw.entries.collectAsState()
            val cwVideos by com.glasslauncher.tv.data.AppsWatching.items.collectAsState()
            // The list's titles by name (its entries hold only IMDb ids): the row's cards first, then Cinemeta (kept a week).
            val cwNames by androidx.compose.runtime.produceState(emptyMap<String, String>(), cwList) {
                val known = app.cw.items.value.associate { it.key to it.name }.filterValues { it.isNotBlank() }
                value = known
                value = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    cwList.associate { e ->
                        e.key to (known[e.key] ?: titleName(app, e.type, e.imdb).orEmpty())
                    }.filterValues { it.isNotBlank() }
                }
            }
            buildList {
                add(Toggle("Continue watching on Home", "Its row under the big picture: OK opens a title in the app it came from; hold OK to open it in your other app, mark it watched or take it out. Live TV's cards stay either way",
                    { st.continueMode != "off" }, { st.continueMode = if (it) "row" else "off" }))
                add(Adjust("Keep", "Only what you watched within this time; older titles leave the row (they stay in the list below)", {
                    st.cwDays.let { if (it == 0) "Everything" else if (it % 7 == 0 && it < 28) "${it / 7} week" + (if (it > 7) "s" else "") else "$it days" }
                }, { st.cwDays = cycle(listOf(0, 7, 14, 30, 60, 90), st.cwDays, it); app.cw.rebuild(); scope.launch(Dispatchers.IO) { com.glasslauncher.tv.data.AppsWatching.refresh(app) } }, { listOf("Everything", "1 week", "2 weeks", "30 days", "60 days", "90 days") }))
                add(Toggle("New episodes first", "A series with an episode out since you watched goes to the front (NEW EPISODE)", { st.cwNewFirst }, { st.cwNewFirst = it }))
                add(Toggle("Up next", "When you finish an episode, the next one takes its place, whichever app you watched it in", { st.cwUpNext }, { st.cwUpNext = it; app.cw.rebuild() }))
                add(Toggle("Episode pictures", "A series' card shows the episode you're on (its own picture), not the show's", { st.cwStills }, { st.cwStills = it }))
                add(Toggle("Catch-up on Home", "Past shows you left partway in Live TV join the row, and OK carries on where you stopped", { st.cwCatchup }, { st.cwCatchup = it }))
                add(Note("Apps"))
                add(Toggle("Nuvio Legacy", if (app.cw.hasLogAccess()) "Reading what you watch in Nuvio Legacy" else "Allow USB debugging for Glassio when the TV asks", { st.cwLegacy }, { st.cwLegacy = it }))
                val nuvioAcct = app.library.nuvio
                val nStatus by app.cw.nuvioStatus.collectAsState()
                if (nuvioAcct.available) add(Toggle("Nuvio (official app)",
                    if (nuvioAcct.connected) "From your Nuvio account" + (nuvioAcct.email.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") +
                        ": what you're watching in the official Nuvio app" + (if (nStatus.isNotBlank()) " · $nStatus" else "")
                    else "Sign in to your Nuvio account (Settings › Accounts and system › Accounts) to see what you're watching in the official Nuvio app",
                    { st.cwNuvio }, { st.cwNuvio = it; app.cw.syncNuvioNow() }))
                val stremioAcct = app.library.stremio
                val sStatus by app.cw.stremioStatus.collectAsState()
                add(Toggle("Stremio",
                    if (stremioAcct.connected) "From your Stremio account" + (stremioAcct.email.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") +
                        ": what you're watching in Stremio" + (if (sStatus.isNotBlank()) " · $sStatus" else "")
                    else if (com.glasslauncher.tv.data.AppLists.allowed(ctx) && com.glasslauncher.tv.data.NuvioLaunch.installed(ctx, com.glasslauncher.tv.data.AppLists.STREMIO)) "From the Stremio app's own list on this TV. Signed in to your Stremio account here, it comes from there"
                    else "Sign in to your Stremio account (Settings › Accounts and system › Accounts) to see what you're watching in Stremio",
                    { st.cwStremio }, { st.cwStremio = it; app.cw.syncStremioNow(); scope.launch(Dispatchers.IO) { com.glasslauncher.tv.data.AppsWatching.refresh(app) } }))
                val trakt = app.cw.trakt
                val tStatus by app.cw.traktStatus.collectAsState()
                if (trakt.available) {
                    add(Toggle("Trakt", if (trakt.connected) "Signed in as ${trakt.user.ifBlank { Lang.tr("your account") }}. What you pause in any app that uses Trakt (official Nuvio, Nuvio Arc, Re-Shaped, Stremio…)" + (if (tStatus.isNotBlank()) " · $tStatus" else "")
                        else "Connect your account below to see what you paused in any app that uses Trakt", { st.cwTrakt }, { st.cwTrakt = it; app.cw.syncTraktNow() }))
                    if (!trakt.connected) add(Act("Connect Trakt account", traktCode?.let { "Enter $it at ${app.cw.traktUrl.removePrefix("https://")}" } ?: "Scan a QR code with your phone and enter a short code, no password on the TV", if (traktCode != null) "Waiting…" else "") {
                        val appCtx = ctx.applicationContext
                        app.cw.connectTrakt { msg -> toast(appCtx, msg) }
                        scope.launch {
                            // Wait for the code, then show it with a QR code of the sign-in page.
                            var n = 0
                            while (app.cw.traktCode.value == null && n++ < 50) kotlinx.coroutines.delay(100)
                            if (app.cw.traktCode.value != null) dialog = QrCodeDialog("Connect Trakt", app.cw.traktUrl, app.cw.traktCode,
                                "This closes by itself once you approve. The code works for about 10 minutes.")
                        }
                    })
                    else add(Act("Sign out of Trakt", trakt.user, "") {
                        dialog = MenuDialog("Sign out of Trakt?", listOf("Sign out" to { trakt.signOut(); st.cwTrakt = st.cwTrakt; toast(ctx, "Signed out of Trakt") }, "Cancel" to { }))
                    })
                }
                add(Note("Other video apps"))
                val seesPlaying = com.glasslauncher.tv.data.NowPlaying.hasAccess(ctx)
                com.glasslauncher.tv.data.AppsWatching.apps(ctx).forEach { (pkg, name) ->
                    add(Toggle(name, if (!seesPlaying) "Allow USB debugging for Glassio when the TV asks"
                        else if (com.glasslauncher.tv.data.AppsWatching.youtube(pkg)) "Videos you leave partway join the row, and OK opens the same video again"
                        else if (com.glasslauncher.tv.data.AppsWatching.hasList(ctx, pkg)) "The app's own list of what you're watching, and OK opens that very title" else "What you leave partway joins the row; OK opens the app",
                        { com.glasslauncher.tv.data.AppsWatching.isOn(st.cwApps, pkg) }, { on ->
                            st.cwApps = com.glasslauncher.tv.data.AppsWatching.choose(st.cwApps, pkg, on)
                            scope.launch(Dispatchers.IO) { if (!com.glasslauncher.tv.data.AppsWatching.turn(app, pkg, on)) toast(ctx, "Allow USB debugging for Glassio when the TV asks") }
                        }))
                }
                add(Note("How the other video apps work: some keep a list of what you're watching for the TV, and Glassio shows it. Any other is followed while it plays: Glassio sees the title and how far it is, as the TV's remote control does. An app that does neither (Netflix and some others) can't be shown. One that isn't here appears once it has something to show."))
                add(Note("How it works: Nuvio Legacy writes what you play to the TV's log (title, episode, how far). Glassio reads that log through the TV's own debugging connection (ADB), so this needs ADB once: Settings › Accounts and system › Home button and TV access. Nothing leaves the TV."))
                add(Note("The official Nuvio app saves what you watch to your Nuvio account, and Stremio to your Stremio account: signed in to the same account here, it shows up in Continue Watching (taking a title out here takes it out there too). Nuvio Arc and Re-Shaped: connect Trakt (and turn on Trakt in that app) and what you pause there shows up here through Trakt."))
                add(Act("Clear the list", "${cwList.size + cwVideos.size} titles", "") { app.cw.clear(); com.glasslauncher.tv.data.AppsWatching.clear(app) })
                cwVideos.forEach { v ->
                    add(Act(v.name + if (v.sub.isNotBlank() && com.glasslauncher.tv.data.HomeShelf.episodeOf(v.sub) != null) "  ·  ${v.sub}" else "", if (v.progress < 0f) v.source else "${v.source} · ${(v.progress * 100).toInt()}% watched", "Remove") {
                        com.glasslauncher.tv.data.AppsWatching.hide(app, v); toast(ctx, "${v.name} removed from Continue Watching")
                    })
                }
                cwList.forEach { e ->
                    val name = cwNames[e.key] ?: e.imdb
                    add(Act(name + if (e.season > 0) "  ·  S${e.season} · E${e.episode}" else "", "${e.app} · ${e.percent}% watched", "Remove") {
                        app.cw.remove(e.key); toast(ctx, "$name removed from Continue Watching")
                    })
                }
            }
        },
        Category("Nuvio, Stremio & Home Assistant") {
            listOf(
                nuvioAccountRow(),
                stremioAccountRow(),
                *simklRows().toTypedArray(),
                *jellyfinRows().toTypedArray(),
                Adjust("Open titles in", "Auto uses the first installed: Nuvio Legacy, Nuvio (official), Nuvio Arc, Nuvio Re-Shaped, Stremio", {
                    val n = NuvioLaunch.NAMES[st.nuvioTarget] ?: "Auto"
                    val r = NuvioLaunch.resolve(ctx, st)
                    when {
                        st.nuvioTarget == "auto" -> "Auto · " + (if (NuvioLaunch.TARGETS.values.any { NuvioLaunch.installed(ctx, it) }) NuvioLaunch.NAMES[r] else "none installed")
                        !NuvioLaunch.installed(ctx, NuvioLaunch.pkgOf(ctx, r)) -> "$n (not installed)"
                        else -> n
                    }
                }, {
                    st.nuvioTarget = cycle(listOf("auto") + NuvioLaunch.TARGETS.keys, st.nuvioTarget, it)
                }, { listOf("Auto") + NuvioLaunch.TARGETS.keys.map { NuvioLaunch.NAMES[it] ?: it } }),
                Act("Home Assistant webhook", "Full webhook URL from your Home Assistant", if (st.haWebhook.isBlank()) "Not set" else "Set",
                    ok = if (st.haWebhook.startsWith("http")) true else null) {
                    dialog = TextEntry("Home Assistant webhook", st.haWebhook, "http://homeassistant.local:8123/api/webhook/…") { st.haWebhook = it }
                },
                Toggle("Tell Home Assistant what's on", "Events to the webhook: something playing, back on Home, the screensaver", { st.haOnLaunch }, { st.haOnLaunch = it }),
                Adjust("Events to Home Assistant", "Basic: playing, back on Home, the screensaver. All: also paused and playing again, goals, kick-off and full time of the matches you follow, recordings, and Kids bedtime",
                    { if (st.haEventsAll) "All" else "Basic" }, { st.haEventsAll = !st.haEventsAll }, { listOf("Basic", "All") }),
                Act("Send a test event", "") { io { NuvioLaunch.testWebhook(st, app.http) } },
                Toggle("Control from Home Assistant", "Its automations can tune a channel, pause, play and show a notice: the commands to paste are on the phone page (Manage from phone), with Phone remote on",
                    { st.haControl }, { st.haControl = it }),
                Toggle("Pictures in alerts", "An alert from Home Assistant shows the picture it sends (image: a link, or an entity's own picture; Home Assistant's token goes only to Home Assistant)",
                    { st.haAlertPictures }, { st.haAlertPictures = it }),
                // Reading Home Assistant (the At a glance row's readings, chosen in Settings › Home).
                Act("Home Assistant address", st.haBase.ifBlank { "Not set: like http://homeassistant.local:8123" }, if (st.haUrl.isBlank()) "Set" else "Change") {
                    dialog = TextEntry("Home Assistant address", st.haBase, "Like http://homeassistant.local:8123 (empty: the webhook's)") { st.haUrl = it }
                },
                Act("Home Assistant token", if (st.haToken.isBlank()) "A long-lived access token (your HA profile › Security)" else "Saved",
                    if (st.haToken.isBlank()) "Set" else "Change", ok = if (st.haToken.isNotBlank()) true else null) {
                    dialog = TextEntry("Home Assistant token", "", "Long-lived access token (empty: remove it)", secret = true) { st.haToken = it; toast(ctx, if (it.isBlank()) "Token removed" else "Token saved") }
                },
                tmdbRow(),
            )
        },
        Category("Screensaver") {
            // Glassio's screensaver first, then the TV's own (Aerial Views).
            var tvs = 0
            buildList {
                val system = runCatching { AndroidSettings.Secure.getString(ctx.contentResolver, "screensaver_components") }.getOrNull().orEmpty()
                if (system.isNotBlank() && !system.contains(ctx.packageName)) {
                    add(Note("Your system screensaver is already ${system.substringBefore('/')}. Leave \"Start after\" on Off and it will keep working on this launcher."))
                }
                val aerialViews = "com.neilturner.aerialviews"
                val avInstalled = remember { runCatching { ctx.packageManager.getPackageInfo(aerialViews, 0) }.isSuccess }
                val avComponent = "$aerialViews/.ui.screensaver.DreamActivity"
                add(Note("Recommended: Aerial Views. The best screensaver with Glassio: Apple, Amazon and your own 4K videos, clock and info, free on Google Play."))
                // (From upstream Glassio.) Turned off by itself after an HEVC video wouldn't decode on this TV.
                add(Toggle("HEVC videos", if (st.hevcFailed) "Off since an HEVC video wouldn't play on this TV: the screensaver's videos are H.264 only. On: try them again"
                    else "The screensaver's 4K and HDR videos. Turned off by itself if this TV can't play them (a green or black screensaver)", { !st.hevcFailed }, { st.hevcFailed = !it }))
                if (!avInstalled) add(Act("Install Aerial Views", "Opens it on Google Play", "Google Play") { openPlay(ctx, aerialViews, null) })
                else {
                    add(Act("Open Aerial Views settings", "Choose videos, clock, overlays", "") {
                        ctx.packageManager.getLaunchIntentForPackage(aerialViews)?.let { runCatching { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                    })
                }
                // The TV's own screensaver, switched through the TV's debugging connection (ADB): on / off and when it starts.
                tvRev.intValue
                val cr = ctx.contentResolver
                val tvOn = runCatching { AndroidSettings.Secure.getInt(cr, "screensaver_enabled", 1) == 1 }.getOrDefault(true) &&
                    runCatching { AndroidSettings.Secure.getString(cr, "screensaver_components") }.getOrNull().orEmpty().startsWith(aerialViews)
                val tvAfter = runCatching { AndroidSettings.System.getInt(cr, "screen_off_timeout") }.getOrDefault(0)
                fun tv(cmd: String, done: String) = io {
                    val r = com.glasslauncher.tv.data.LocalShell.run(ctx, cmd)
                    tvRev.intValue++
                    if (r.isSuccess) done else "Allow USB debugging for Glassio when the TV asks (Always allow), then try again"
                }
                if (avInstalled) add(Toggle("Aerial Views as the TV screensaver (ADB)", if (tvOn) "On: the TV starts Aerial Views by itself when idle" else "Off: the TV doesn't start a screensaver",
                    { tvOn }, { on ->
                        if (on) tv("settings put secure screensaver_components $avComponent && settings put secure screensaver_enabled 1 && settings put secure screensaver_activate_on_sleep 1", "Aerial Views screensaver on").also { st.saverMode = "system" }
                        // Off: with no screensaver the TV goes to sleep at that idle time, so the screen then stays on
                        // until the TV's own sleep time (Energy settings, sleep_timeout) instead.
                        else tv("settings put secure screensaver_enabled 0 && s=\$(settings get secure sleep_timeout) && case \$s in ''|null|-1|0) s=1800000;; esac && settings put system screen_off_timeout \$s",
                            "TV screensaver off (the TV now sleeps at its own sleep time)")
                    }))
                // Off: the TV starts no screensaver of its own, so Glassio's ("Start after" below) is the one that comes on.
                val tvSaverOn = runCatching { AndroidSettings.Secure.getInt(cr, "screensaver_enabled", 1) == 1 }.getOrDefault(true)
                add(Adjust("TV screensaver starts after (ADB)",
                    if (tvSaverOn) "The TV's own screensaver and its idle time. Off lets Glassio's screensaver come on instead"
                    else "Off: the TV starts no screensaver of its own; Glassio's comes on (Start after)", {
                    when { !tvSaverOn -> "Off"; tvAfter <= 0 -> "Unknown"; tvAfter < 60_000 -> "${tvAfter / 1000} s"; tvAfter >= 3_600_000 -> "${tvAfter / 3_600_000} h"; else -> "${tvAfter / 60_000} min" + (if (tvAfter % 60_000 != 0) " ${tvAfter % 60_000 / 1000} s" else "") }
                }, { d ->
                    val opts = listOf(0, 20_000, 30_000, 60_000, 120_000, 300_000, 600_000, 900_000, 1_800_000)
                    val cur = if (!tvSaverOn) 0 else opts.drop(1).minByOrNull { kotlin.math.abs(it - tvAfter) } ?: 60_000
                    val next = cycle(opts, cur, if (!tvSaverOn || tvAfter in opts) d else 0)
                    if (next == 0) {
                        // As Aerial Views' switch off: the screen then stays on until the TV's own sleep time (Energy settings).
                        tv("settings put secure screensaver_enabled 0 && s=\$(settings get secure sleep_timeout) && case \$s in ''|null|-1|0) s=1800000;; esac && settings put system screen_off_timeout \$s",
                            "TV screensaver off: Glassio's screensaver comes on instead")
                    } else {
                        tv("settings put secure screensaver_enabled 1 && settings put system screen_off_timeout $next && settings put secure screensaver_activate_on_sleep 1",
                            "The TV screensaver now starts after " + (if (next < 60_000) "${next / 1000} s" else "${next / 60_000} min"))
                    }
                }))
                add(Note("Steps: 1. Install Aerial Views. 2. Turn on Aerial Views as the TV screensaver (the TV asks once to allow USB debugging for Glassio: Always allow). 3. Type: TV screensaver. 4. Start after / Back starts it."))
                tvs = size
                add(Adjust("Start after", "Idle time on the launcher", { st.idleSeconds.let { v -> if (v == 0) "Off" else if (v < 60) "$v s" else "${v / 60} min" } }, {
                    st.idleSeconds = cycle(listOf(0, 10, 30, 60, 120, 180, 300, 600, 900, 1800), st.idleSeconds, it)
                }, { listOf("Off") + listOf(10, 30, 60, 120, 180, 300, 600, 900, 1800).map(::secName) }))
                add(Adjust("Type", "What plays when the screensaver starts", {
                    when (st.saverMode) {
                        "aerial" -> "Apple aerial videos"
                        "photos" -> "Photos"
                        "system" -> "TV screensaver (" + (system.substringBefore('/').substringAfterLast('.').ifBlank { "system" }) + ")"
                        else -> "Posters with logos"
                    }
                }, { st.saverMode = cycle(listOf("aerial", "photos", "slideshow", "system"), st.saverMode, it) }, { listOf("Apple aerial videos", "Photos", "Posters with logos", "TV screensaver") }))
                if (st.saverMode == "photos") {
                    val n = com.glasslauncher.tv.ui.CustomBackground.files(ctx, false).size
                    add(Adjust("Photos from", if (st.saverPhotoSource != "mine") "Fetched online as they are shown" else if (n == 0) "None on this TV yet: send some from the phone page, Your TV › Screensaver. Bing's photos show until then" else "$n on this TV. Send more from the phone page, Your TV › Screensaver", {
                        when (st.saverPhotoSource) { "bing" -> "Bing's photos of the day"; "art" -> "Museum paintings"; else -> "Your photos" }
                    }, { st.saverPhotoSource = cycle(listOf("mine", "bing", "art"), st.saverPhotoSource, it) }, { listOf("Your photos", "Bing's photos of the day", "Museum paintings") }))
                    add(Adjust("Each photo stays", "◀ ▶ on the screensaver step through them", { if (st.saverPhotoSec < 60) "${st.saverPhotoSec} s" else "${st.saverPhotoSec / 60} min" },
                        { st.saverPhotoSec = cycle(listOf(10, 20, 30, 60, 120, 300), st.saverPhotoSec, it) }, { listOf(10, 20, 30, 60, 120, 300).map(::secName) }))
                    add(Toggle("Slow zoom", "Each photo grows a little while it shows", { st.saverPhotoZoom }, { st.saverPhotoZoom = it }))
                }
                if (st.saverMode == "slideshow") add(Adjust("Poster motion", "How each picture moves", {
                    if (st.saverMotion == "zoom") "Slow zoom" else "Pan, left then right"
                }, { st.saverMotion = cycle(listOf("pan", "zoom"), st.saverMotion, it) }, { listOf("Pan, left then right", "Slow zoom") }))
                if (st.saverMode == "slideshow") add(Toggle("Your titles first", "What you're watching and what's in your library, before what's trending", { st.saverMineFirst }, { st.saverMineFirst = it }))
                if (st.saverMode == "system") add(Note("Starts the screensaver chosen in Google TV settings (Aerial Views). The first time, the TV asks to allow USB debugging for Glassio: choose Always allow."))
                add(Toggle("Apple aerial videos", "Streams Apple's public aerial feed", { st.useAppleAerials }, { st.useAppleAerials = it }))
                add(Toggle("Show clock", "", { st.saverClock }, { st.saverClock = it }))
                add(Toggle("Followed matches", "Your team's next match from Following under the clock, with LIVE and the score", { st.saverMatch }, { st.saverMatch = it }))
                add(Toggle("Back on the home screen starts it", "Like Apple TV: press Back on the home screen", { st.backSaver }, { st.backSaver = it }))
                add(Act("Add video link", "A direct .mp4 / .mov link", "") {
                    dialog = TextEntry("Video link", "", "https://…/video.mp4") { u ->
                        if (u.startsWith("http")) st.aerialUrls = (st.aerialUrls + u.trim()).distinct() else toast(ctx, "The link must start with http")
                    }
                })
                st.aerialUrls.forEach { u ->
                    add(Act("Video link", hostOf(u), "Remove") { st.aerialUrls = st.aerialUrls - u })
                }
                add(Act("Preview now", "") { ctx.startActivity(Intent(ctx, ScreensaverActivity::class.java)) })
                add(Act("Use as system screensaver", "Pick Glassio Yahsun in the list", "") { openSystem(ctx, AndroidSettings.ACTION_DREAM_SETTINGS) })
            }.let { it.drop(tvs) + it.take(tvs) }
        },
        Category("System") {
            val devOn = runCatching { AndroidSettings.Global.getInt(ctx.contentResolver, AndroidSettings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1 }.getOrDefault(false)
            val adbOn = runCatching { AndroidSettings.Global.getInt(ctx.contentResolver, AndroidSettings.Global.ADB_ENABLED, 0) == 1 }.getOrDefault(false)
            listOf(
                Act("Save a problem report", "Glassio's version, settings and recent log for looking into a problem, with accounts, links and addresses taken out. Saved in Downloads") {
                    toast(ctx, "Making the report…")
                    scope.launch {
                        val done = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.glasslauncher.tv.data.ProblemReport.saveToDownloads(ctx, app.updater.current) } }
                        toast(ctx, if (done.isSuccess) "Saved in Downloads: Glassio-problem-report.txt" else "Couldn't save the report")
                    }
                },
                Toggle("Phone remote", "The phone page stays on, at an address that doesn't change: keep it on your phone's home screen and use it as a remote any time (Manage from phone shows its code)",
                    { st.phoneRemote }, { st.phoneRemote = it; com.glasslauncher.tv.net.PhoneRemote.apply(app) }),
                Toggle("Phone remote follows the TV", "The remote changes with what's on: the title you're on, the film's timeline, the channel's buttons, a keyboard when the TV asks for words. Off: the same buttons all the time",
                    { st.phoneFollow }, { st.phoneFollow = it }),
                Toggle("Live TV on the phone page", "What's on your channels, the guide, reminders, recordings and your schedule, from the phone; Watch on TV tunes it",
                    { st.phoneLive }, { st.phoneLive = it }),
                Toggle("Calendar on the phone page", "Add to calendar on a show, and a calendar your phone subscribes to: what you set and the matches you follow",
                    { st.phoneCalendar }, { st.phoneCalendar = it }),
                Toggle("Beta updates", "Also offer test builds: newer, and more likely to have problems", { st.betaUpdates }, { st.betaUpdates = it; scope.launch(Dispatchers.IO) { app.updater.check() } }),
                Act("Weekly backup", "Saves a backup in Downloads once a week, locked with your code", if (st.backupAutoCode.isEmpty()) Lang.tr("Off") else Lang.tr("On")) {
                    if (st.backupAutoCode.isNotEmpty()) {
                        st.backupAutoCode = ""
                        com.glasslauncher.tv.data.BackupJob.cancel(ctx)
                        toast(ctx, "Weekly backup off")
                    } else dialog = TextEntry("Backup code", "", "At least ${Backup.MIN_CODE} characters. You need it to restore: keep it somewhere safe", secret = true) { code ->
                        if (code.length < Backup.MIN_CODE) { toast(ctx, "The code needs at least ${Backup.MIN_CODE} characters"); return@TextEntry }
                        st.backupAutoCode = code
                        com.glasslauncher.tv.data.BackupJob.arm(ctx)
                        toast(ctx, "Weekly backup on")
                    }
                },
                Act("Backup to WebDAV", "Nextcloud, Synology, Koofr, pCloud…: the weekly backup goes there too, locked with your code; the last ${com.glasslauncher.tv.data.WebDav.KEEP} are kept",
                    if (st.davUrl.isBlank()) Lang.tr("Off") else runCatching { java.net.URI(st.davUrl).host }.getOrNull() ?: Lang.tr("On")) {
                    fun dav(): MenuDialog = MenuDialog("Backup to WebDAV", listOf(
                        Lang.tr("Folder address") + "  ·  " + (if (st.davUrl.isBlank()) Lang.tr("Not set") else runCatching { java.net.URI(st.davUrl).host }.getOrNull().orEmpty()) to {
                            dialog = TextEntry("Folder address", st.davUrl, "Like https://cloud.example.com/remote.php/dav/files/you/Glassio (the folder is made if it isn't there)") { st.davUrl = it }
                        },
                        Lang.tr("Username") + "  ·  " + st.davUser.ifBlank { Lang.tr("Not set") } to {
                            dialog = TextEntry("Username", st.davUser, "Your WebDAV username") { st.davUser = it }
                        },
                        Lang.tr("Password") + "  ·  " + (if (st.davPass.isEmpty()) Lang.tr("Not set") else Lang.tr("Saved")) to {
                            dialog = TextEntry("Password", "", "An app password (your service's security settings). Empty: remove it. Easier from the phone page", secret = true) { st.davPass = it }
                        },
                        Lang.tr("Back up now") to {
                            fun send(code: String) {
                                toast(ctx, "Backing up…")
                                scope.launch(Dispatchers.IO) {
                                    runCatching { com.glasslauncher.tv.data.WebDav.backUp(ctx, code) }.fold({ toast(ctx, "Backed up to WebDAV") }, { toast(ctx, "Couldn't back up: ${it.message}") })
                                }
                            }
                            if (st.backupAutoCode.isNotEmpty()) send(st.backupAutoCode)
                            else dialog = TextEntry("Backup code", "", "At least ${Backup.MIN_CODE} characters. You need it to restore: keep it somewhere safe", secret = true) { code ->
                                if (code.length < Backup.MIN_CODE) toast(ctx, "The code needs at least ${Backup.MIN_CODE} characters") else send(code)
                            }
                        },
                        Lang.tr("Restore from WebDAV") to {
                            scope.launch(Dispatchers.IO) {
                                val c = com.glasslauncher.tv.data.WebDav.conf(ctx)
                                val names = runCatching { com.glasslauncher.tv.data.WebDav.list(c) }
                                names.onFailure { toast(ctx, "Couldn't read the folder: ${it.message}") }
                                val list = names.getOrNull() ?: return@launch
                                if (list.isEmpty()) { toast(ctx, "No backups in that folder yet"); return@launch }
                                kotlinx.coroutines.withContext(Dispatchers.Main) {
                                    dialog = MenuDialog("Restore from WebDAV", list.map { name ->
                                        name.removePrefix("Glassio Yahsun backup ").removeSuffix(".json") to {
                                            dialog = TextEntry("Restore the backup from " + name.removePrefix("Glassio Yahsun backup ").removeSuffix(".json"), "",
                                                "Its code. Everything here now is replaced, then Glassio restarts", secret = true) { code ->
                                                toast(ctx, "Restoring…")
                                                scope.launch(Dispatchers.IO) {
                                                    runCatching { Backup.restore(ctx, com.glasslauncher.tv.data.WebDav.download(c, name), code) }.fold({
                                                        toast(ctx, "Restored ${it.settings} settings and ${it.files} files. Glassio restarts")
                                                        kotlinx.coroutines.delay(1500)
                                                        kotlinx.coroutines.withContext(Dispatchers.Main) { Backup.restart(ctx) }
                                                    }, { toast(ctx, "Couldn't restore: ${it.message}") })
                                                }
                                            }
                                        }
                                    })
                                }
                            }
                        },
                        Lang.tr("Turn off") to { st.davUrl = ""; st.davUser = ""; st.davPass = ""; toast(ctx, "Backup to WebDAV off") },
                    ))
                    dialog = dav()
                },
                Toggle("Sync with other TVs", "Live TV's favorites and profiles, followed teams and shows, channel names and numbers, reminders and where you left catch-up shows, the same on your TVs at home (same Wi-Fi). Recordings stay on their TV",
                    { st.syncOn }, { st.syncOn = it; scope.launch(Dispatchers.IO) { com.glasslauncher.tv.data.LanSync.apply(app) } }),
                Act("Pair a TV", if (st.syncOn) "One TV shows a code, the other types it" else "Turn on Sync with other TVs first", "") {
                    if (!st.syncOn) { toast(ctx, "Turn on Sync with other TVs first"); return@Act }
                    dialog = MenuDialog("Pair a TV", listOf(
                        Lang.tr("Show a code on this TV") to {
                            val code = com.glasslauncher.tv.data.LanSync.showCode()
                            dialog = MenuDialog(Lang.tr("Type this code on the other TV") + ":  " + code.substring(0, 3) + " " + code.substring(3) +
                                "  ·  " + Lang.tr("for 2 minutes"), listOf(Lang.tr("Done") to { }))
                        },
                        Lang.tr("Type another TV's code") to {
                            val near = com.glasslauncher.tv.data.LanSync.found.entries.filter { e -> com.glasslauncher.tv.data.LanSync.peers(ctx).none { it.id == e.key } }
                            if (near.isEmpty()) toast(ctx, "No other TV with Sync on found yet: turn it on there, wait a moment and try again")
                            else dialog = MenuDialog("Which TV?", near.map { e ->
                                e.value.first to {
                                    dialog = TextEntry("Code shown on " + e.value.first, "", "6 digits") { code ->
                                        scope.launch(Dispatchers.IO) {
                                            runCatching { com.glasslauncher.tv.data.LanSync.pairWith(ctx, e.value.second, e.value.third, code) }
                                                .fold({ toast(ctx, "Paired with $it"); com.glasslauncher.tv.data.LanSync.syncNow(ctx) }, { toast(ctx, "Couldn't pair: ${it.message}") })
                                        }
                                    }
                                }
                            })
                        },
                    ))
                },
                Act("Paired TVs", "", com.glasslauncher.tv.data.LanSync.peers(ctx).size.let { if (it == 0) Lang.tr("None") else it.toString() }) {
                    val list = com.glasslauncher.tv.data.LanSync.peers(ctx)
                    if (list.isEmpty()) { toast(ctx, "No TVs paired yet"); return@Act }
                    dialog = MenuDialog("Paired TVs", list.map { p ->
                        (p.name.ifBlank { "TV" } + "  ·  " + Lang.tr("Remove")) to { com.glasslauncher.tv.data.LanSync.forget(ctx, p.id); toast(ctx, "Removed") }
                    } + listOf(Lang.tr("Sync now") to {
                        scope.launch(Dispatchers.IO) { val n = com.glasslauncher.tv.data.LanSync.syncNow(ctx); toast(ctx, if (n > 0) "Synced" else "No paired TV answered: is it on?") }
                        Unit
                    }))
                },
                Act("Storage", "What Glassio keeps on this TV, and how full the TV is", "") {
                    // Counting every file takes a few seconds.
                    toast(ctx, "Loading…")
                    scope.launch {
                        val sizes = kotlinx.coroutines.withContext(Dispatchers.IO) {
                            val live = com.glasslauncher.tv.live.LiveHome.storage(app)
                            Triple(live[0], live[1], ctx.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() })
                        }
                        val tv = kotlinx.coroutines.withContext(Dispatchers.IO) { com.glasslauncher.tv.data.SystemInfo.read(app, false) }
                        fun size(b: Long) = android.text.format.Formatter.formatShortFileSize(ctx, b)
                        dialog = MenuDialog("Storage", listOf(
                            Lang.tr("Recordings") + "  ·  " + size(sizes.first) to { toast(ctx, "Delete them in Live TV: Settings, Recordings, Recorded shows") },
                            Lang.tr("TV guide") + "  ·  " + size(sizes.second) to { toast(ctx, "The guide is replaced each time it updates") },
                            Lang.tr("Pictures and other temporary files") + "  ·  " + size(sizes.third) + "  ·  " + Lang.tr("Clear") to {
                                scope.launch(Dispatchers.IO) {
                                    runCatching { coil3.SingletonImageLoader.get(ctx).diskCache?.clear() }
                                    ctx.cacheDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
                                    toast(ctx, "Cleared")
                                }
                                Unit
                            },
                        ), sub = "${Lang.tr("Storage")}: ${com.glasslauncher.tv.data.SystemInfo.gb(tv.storeUsed)} / ${com.glasslauncher.tv.data.SystemInfo.gb(tv.storeTotal)}\n${Lang.tr("Memory")}: ${com.glasslauncher.tv.data.SystemInfo.gb(tv.ramUsed)} / ${com.glasslauncher.tv.data.SystemInfo.gb(tv.ramTotal)}")
                    }
                },
                Act("Test the connection", "Whether the problem is your internet or your provider", "") {
                    toast(ctx, "Testing…")
                    scope.launch {
                        val r = kotlinx.coroutines.withContext(Dispatchers.IO) { com.glasslauncher.tv.data.ConnectionTest.run(ctx) }
                        val internet = if (r.internetMs < 0) Lang.tr("Internet") + ": " + Lang.tr("no connection") else Lang.tr("Internet") + ": " + r.internetMs + " ms"
                        val speed = if (r.mbps <= 0f) null else Lang.tr("Speed") + ": " + String.format(java.util.Locale.ROOT, "%.0f", r.mbps) + " Mb/s"
                        val provider = when {
                            r.providerMs == 0L -> null
                            r.providerMs < 0 -> Lang.tr("Provider") + ": " + Lang.tr("no answer")
                            else -> Lang.tr("Provider") + ": " + r.providerMs + " ms"
                        }
                        dialog = MenuDialog(Lang.tr(r.verdict), listOfNotNull(internet, speed, provider).map { it to {} })
                    }
                },
                // A backup: everything in one file locked with a code (Backup), in the TV's Downloads and via the phone page.
                Act("Back up settings", Backup.reminder(ctx), if (Backup.lastMade(ctx) <= 0L || System.currentTimeMillis() - Backup.lastMade(ctx) >= Backup.REMIND_AFTER_DAYS * 86_400_000L) "Due" else "") {
                    dialog = TextEntry("Backup code", "", "At least ${Backup.MIN_CODE} characters. You need it to restore: keep it somewhere safe", secret = true) { code ->
                        if (code.length < Backup.MIN_CODE) { toast(ctx, "The code needs at least ${Backup.MIN_CODE} characters"); return@TextEntry }
                        // (after this dialog has closed: it clears the dialog as it goes)
                        scope.launch {
                            kotlinx.coroutines.delay(60)
                            dialog = TextEntry("Type the code again", "", "The same code, to be sure", secret = true) { again ->
                                if (again != code) { toast(ctx, "The codes don't match: nothing was saved"); return@TextEntry }
                                toast(ctx, "Making the backup…")
                                scope.launch(Dispatchers.IO) {
                                    val r = runCatching { Backup.saveToDownloads(ctx, Backup.make(ctx, code)) }
                                    toast(ctx, r.fold({ "Backup saved: Downloads › ${Backup.NAME}" }, { "Backup failed: ${it.message}" }))
                                }
                            }
                        }
                    }
                },
                Act("What's new", "What this version brought, and every version before it", "") { WhatsNew.open(settings = true) },
                Act("Set up Glassio again", "The five steps of the first run, each with where it stands", "") { Landing.ask() },
                Act("Restore a backup", "From the phone page or Downloads (after a reinstall, Downloads needs TV access). Glassio restarts after", "") {
                    scope.launch(Dispatchers.IO) {
                        val file = runCatching { Backup.findOnTv(ctx) }.getOrNull()
                        if (file == null) { toast(ctx, "No backup on this TV: send one from Manage from phone, or allow TV access (below) to read Downloads"); return@launch }
                        val made = java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(Backup.madeAt(file)))
                        kotlinx.coroutines.withContext(Dispatchers.Main) {
                            dialog = TextEntry("Restore the backup from $made", "", "Its code. Everything here now is replaced, then Glassio restarts", secret = true) { code ->
                                toast(ctx, "Restoring…")
                                scope.launch(Dispatchers.IO) {
                                    runCatching { Backup.restore(ctx, file, code) }.fold({
                                        toast(ctx, "Restored ${it.settings} settings and ${it.files} files. Glassio restarts")
                                        kotlinx.coroutines.delay(1500)
                                        kotlinx.coroutines.withContext(Dispatchers.Main) { Backup.restart(ctx) }
                                    }, { toast(ctx, "Couldn't restore: ${it.message}") })
                                }
                            }
                        }
                    }
                },
                Toggle("Open Glassio when the TV starts", "After a restart, Glassio Yahsun instead of Google TV's home screen. Needs the accessibility service or TV access (ADB), below" +
                    (if (BootReceiver.TCL) ". TCL TVs: TV access lets Glassio start by itself" else ""), { st.bootGlassio }, {
                    st.bootGlassio = it
                    if (it && BootReceiver.TCL) scope.launch(Dispatchers.IO) {
                        toast(ctx, if (BootReceiver.allowAutoStart(ctx)) "Glassio may start by itself on this TCL TV" else "Allow TV access (ADB) first: steps below")
                    }
                }),
                Act("Replace Google TV's home", replaceBusy.ifEmpty {
                    when (replaceState.phase) {
                        com.glasslauncher.tv.data.HomeReplace.Phase.OFF -> "Off: Google TV's home opens first and Glassio covers it. Needs TV access (ADB), below"
                        com.glasslauncher.tv.data.HomeReplace.Phase.ON -> replaceState.attention.ifEmpty { "Glassio is this TV's home. Turn this off before uninstalling Glassio" }
                        else -> replaceState.attention.ifEmpty { "Not finished: OK puts Google TV's home back" }
                    }
                }, if (replaceState.phase == com.glasslauncher.tv.data.HomeReplace.Phase.OFF) "Off" else if (replaceState.attention.isEmpty()) "On" else "Needs attention") {
                    val rescue = com.glasslauncher.tv.HomeRescue
                    fun go(busy: String, done: String, work: () -> String?) {
                        if (replaceBusy.isNotEmpty()) return
                        replaceBusy = busy
                        scope.launch {
                            val why = kotlinx.coroutines.withContext(Dispatchers.IO) { work() }
                            replaceState = rescue.state(ctx)
                            replaceBusy = ""
                            toast(ctx, why ?: done)
                        }
                    }
                    fun off() = go("Putting Google TV's home back…", "Google TV's home is back") { rescue.turnOff(ctx) }
                    when {
                        replaceState.phase == com.glasslauncher.tv.data.HomeReplace.Phase.OFF -> dialog = MenuDialog("Replace Google TV's home?", listOf(
                            "Replace" to { go("Turning Google TV's home off…", "Glassio is this TV's home") { rescue.turnOn(ctx) } },
                            "Cancel" to { }),
                            sub = "The Home button will open Glassio directly. Google TV's home and its recovery screen are turned off, not removed. Google TV's home screen and its Google Home panel won't be available.")
                        replaceState.phase == com.glasslauncher.tv.data.HomeReplace.Phase.ON && replaceState.attention.isNotEmpty() ->
                            dialog = MenuDialog("Replace Google TV's home", listOf(
                                "Fix" to { go("Checking…", "Checked") { rescue.verify(ctx); rescue.state(ctx).attention.ifEmpty { null } } },
                                "Put Google TV's home back" to { off() }), sub = replaceState.attention)
                        else -> off()
                    }
                },
                Toggle("Home button opens Glassio", "Needs the accessibility service below", { st.interceptHome }, { st.interceptHome = it }),
                Toggle("Back from standby: Glassio", "After a long standby Google TV shows its own home screen: Glassio replaces it. Needs \"Home button opens Glassio\"",
                    { st.bootStart }, { st.bootStart = it }),
                Toggle("Guide button opens Live TV's guide", "Instead of the TV maker's own TV app, on TVs that pass the remote's buttons to apps (some TCL TVs don't). Needs the accessibility service below", { st.interceptGuide }, { st.interceptGuide = it }),
                Act("Turn on the accessibility service", "Find Glassio Yahsun and switch it on", "") { openSystem(ctx, AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS) },
                Act("Turn it on with ADB", if (homeKeyOn) "The accessibility service is on" else "When the TV doesn't let you (restricted setting / greyed out). Needs TV access (ADB), below", "") {
                    scope.launch(Dispatchers.IO) {
                        val svc = "${ctx.packageName}/com.glasslauncher.tv.HomeKeyService"
                        val cmd = "cur=\$(settings get secure enabled_accessibility_services); " +
                            "case \"\$cur\" in *$svc*) ;; null|'') settings put secure enabled_accessibility_services $svc ;; " +
                            "*) settings put secure enabled_accessibility_services \"\$cur:$svc\" ;; esac; " +
                            "settings put secure accessibility_enabled 1; appops set ${ctx.packageName} ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null; " +
                            // Lets Glassio switch the service back on by itself after every update.
                            "pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS 2>/dev/null; true"
                        val r = com.glasslauncher.tv.data.LocalShell.run(ctx, cmd)
                        homeKeyOn = isHomeKeyOn(ctx)
                        toast(ctx, if (r.isSuccess && homeKeyOn) "Accessibility service turned on" else if (r.isSuccess) "Done, but the TV didn't turn it on. Try the button above" else "Allow TV access (ADB) first: steps below")
                    }
                },
                Act("Unneeded apps", "Turn off the TV's own apps that only send reports, show ads or install other apps. Nothing is removed: each can be turned back on", "Choose") { unneeded(null) },
                Toggle("Mouse", "An air mouse or a USB mouse: click presses, the right button is Back, the wheel moves the selection. In Live TV a click is OK on what's selected",
                    { st.mouseOn }, { st.mouseOn = it; Mouse.look(ctx) }),
                Toggle("  · Pointer selects", "What the pointer moves onto is selected by itself, without a click", { st.mouseHover }, { st.mouseHover = it }),
                Act("Choose default home app", "", "") { openSystem(ctx, AndroidSettings.ACTION_HOME_SETTINGS) },
                Note("TV access (ADB): Continue Watching from Nuvio Legacy, setting Aerial Views as the screensaver, starting the screensaver and silent updates use the TV's own debugging connection. Turn it on once:"),
                Note("1. Developer options: open About below and press OK on \"Android TV OS build\" (or \"Build\") 7 times, until it says you are a developer."),
                Note("2. Open Developer options below and turn on USB debugging (on some TVs also \"Network debugging\" / \"ADB over network\")."),
                Note("3. Press \"Allow Glassio\" below. The TV asks \"Allow USB debugging?\": tick Always allow from this computer, then OK. It is asked only once."),
                Act("1 · Open About (enable Developer options)", if (devOn) "Developer options are on" else "Press OK on the build number 7 times", "") { openSystem(ctx, AndroidSettings.ACTION_DEVICE_INFO_SETTINGS) },
                Act("2 · Open Developer options", if (adbOn) "USB debugging is on" else "Turn on USB debugging", "") { openSystem(ctx, AndroidSettings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) },
                Act("3 · Allow Glassio", when (adbAccess) { true -> "Allowed: Glassio can use ADB"; false -> "Not allowed yet: press OK, then Always allow on the TV"; else -> "Press OK to check" }, "") {
                    scope.launch(Dispatchers.IO) {
                        val ok = com.glasslauncher.tv.data.LocalShell.run(ctx, "echo ok").isSuccess
                        adbAccess = ok
                        toast(ctx, if (ok) "Glassio can use ADB" else if (!adbOn) "Turn on USB debugging first (step 2)" else "Choose Always allow on the TV, then press OK here again")
                    }
                },
            )
        },
        Category("Cameras") {
            buildList {
                add(Note("Your cameras"))
                add(Act("Find cameras", "Searches your network (ONVIF: Hikvision, Dahua, Reolink, Tapo, Amcrest, Axis…)", "") {
                    io {
                        val found = com.glasslauncher.tv.data.Onvif.discover()
                        if (found.isEmpty()) return@io "No cameras answered. Add one with its RTSP link below"
                        dialog = MenuDialog("Cameras found", found.map { f -> "${f.name} · ${f.ip}" to {
                            dialog = TextEntry("Login for ${f.name}", "admin:", "user:password (the camera's own login)") { login ->
                                io {
                                    val chans = com.glasslauncher.tv.data.Onvif.streamUris(f, login.substringBefore(':'), login.substringAfter(':', ""))
                                    st.cameras = (st.cameras + chans.map { (n, uri) -> Cam(n, uri).line() }).distinct(); tvRev.intValue++
                                    if (chans.size > 1) "Added ${chans.size} cameras from ${f.name}" else "Added ${f.name}"
                                }
                            }
                        } })
                        "${found.size} found"
                    }
                })
                add(Act("Cameras from Home Assistant", "Aqara (through HomeKit), Frigate, Ring, Tapo… any camera Home Assistant shows. Uses the Home Assistant link and token (Doorbell, below)", "") {
                    io {
                        check(st.haUrl.startsWith("http") && st.haToken.isNotBlank()) { "Add the Home Assistant link and token first (Doorbell from Home Assistant, below)" }
                        val list = com.glasslauncher.tv.net.HaWatch.cameras(st.haUrl, st.haToken)
                        if (list.isEmpty()) return@io "Home Assistant has no cameras"
                        dialog = MenuDialog("Home Assistant cameras", list.map { (id, n) ->
                            (if (st.cameras.any { Cam.parse(it)?.url == "ha://$id" }) "✓ $n" else n) to {
                                st.cameras = (st.cameras + Cam(n, "ha://$id").line()).distinctBy { Cam.parse(it)?.url ?: it }; tvRev.intValue++
                                toast(ctx, "Added $n")
                            }
                        })
                        "${list.size} cameras"
                    }
                })
                add(Act("Add camera link", "rtsp://user:password@ip:554/… , an HLS (.m3u8) or video link", "") {
                    dialog = TextEntry("Camera link", "rtsp://", "rtsp://user:password@camera-ip:554/stream1") { u ->
                        if (!u.contains("://")) { toast(ctx, "That isn't a link"); return@TextEntry }
                        dialog = TextEntry("Camera name", "", "Door, Garden…") { n -> st.cameras = (st.cameras + Cam(n.ifBlank { "Camera" }, u.trim()).line()).distinct(); tvRev.intValue++ }
                    }
                })
                st.cameras.mapNotNull { Cam.parse(it) }.forEach { c ->
                    add(Act(c.name, runCatching { java.net.URI(c.url).host }.getOrNull() ?: "", "Remove") { st.cameras = st.cameras.filterNot { it == c.line() || Cam.parse(it)?.url == c.url } })
                }
                if (st.cameras.isEmpty()) add(Note("No cameras yet: find them on your network or add a link above. From the phone page you can also add, rename and remove them."))
                add(Note("Where they show"))
                add(Toggle("Cameras in Control Center", "A tile that opens the live view (◀ ▶ switches camera)", { st.menuCamera }, { st.menuCamera = it }))
                add(Toggle("  · Move cameras", "Hold OK on the camera: the arrows turn it, OK switches to zoom, Back is done. For cameras that can move (ONVIF, or through Home Assistant)", { st.cameraMove }, { st.cameraMove = it }))
                add(Toggle("Hold Home shows a camera", "In the corner, over any app (needs the Home button service: System)", { st.homeLong == "camera" },
                    { st.homeLong = if (it) "camera" else "off" }))
                val camList = st.cameras.mapNotNull { Cam.parse(it) }
                if (camList.size > 1) add(Adjust("  · Camera", "Which camera opens when you hold Home",
                    { (camList.firstOrNull { it.url == st.cornerCamera } ?: camList.first()).name },
                    { d ->
                        val i = camList.indexOfFirst { it.url == st.cornerCamera }.coerceAtLeast(0)
                        st.cornerCamera = camList[(i + d).mod(camList.size)].url
                    }, { camList.map { it.name } }))
                add(Adjust("  · Size", "", { pct(st.cameraScale) }, { st.cameraScale = ((st.cameraScale * 10).roundToInt() + it) / 10f }))
                if (camList.size > 1) add(Adjust("  · Switch cameras every", "Goes round your cameras on its own",
                    { if (st.cameraCycleSec == 0) "Off" else if (st.cameraCycleSec < 60) "${st.cameraCycleSec} s" else "${st.cameraCycleSec / 60} min" },
                    { st.cameraCycleSec = cycle(listOf(0, 5, 10, 15, 20, 30, 60), st.cameraCycleSec, it) }, { listOf("Off") + listOf(5, 10, 15, 20, 30, 60).map(::secName) }))
                add(Adjust("  · Corner camera closes after", "It goes away on its own after this (Back or holding Home again closes it sooner)",
                    { if (st.cameraCornerSec == 0) "Never" else if (st.cameraCornerSec < 60) "${st.cameraCornerSec} s" else "${st.cameraCornerSec / 60} min" },
                    { st.cameraCornerSec = cycle(listOf(10, 20, 30, 60, 120, 300, 0), st.cameraCornerSec, it) }, { listOf(10, 20, 30, 60, 120, 300).map(::secName) + "Never" }))
                add(Note("Multi-view: up to four cameras in a row"))
                add(Toggle("On the screensaver", "▼ on the screensaver brings them up from the bottom (Back or ▼ again closes them)", { st.saverMultiCam }, { st.saverMultiCam = it }))
                if (camList.isNotEmpty()) add(Act("  · Cameras", "Which ones, in this order (up to four). None chosen = the first four",
                    com.glasslauncher.tv.MultiCamOverlay.cams(app).joinToString(" · ") { it.name }) {
                    fun chooser() {
                        val cur = st.multiCams
                        dialog = MenuDialog("Multi-view cameras", camList.map { c ->
                            (if (c.url in cur) "✓ ${c.name}" else c.name) to {
                                st.multiCams = if (c.url in cur) cur - c.url else (cur + c.url).take(4)
                                scope.launch { kotlinx.coroutines.delay(150); chooser() }
                                Unit
                            }
                        } + listOf("Done" to {}))
                    }
                    chooser()
                })
                add(Adjust("  · Size", "", { pct(st.multiScale) }, { st.multiScale = ((st.multiScale * 10).roundToInt() + it) / 10f }))
                    add(Adjust("  · Picture", "Sharp: each camera's full stream. Light: its small stream (for small or older TVs). Automatic picks for this TV",
                        { when (st.multiQuality) { "high" -> "Sharp"; "light" -> "Light"; else -> "Automatic" } }, { st.multiQuality = cycle(listOf("auto", "high", "light"), st.multiQuality, it) }, { listOf("Automatic", "Sharp", "Light") }))
                add(Adjust("  · Shows for", "Then it goes away by itself", { if (st.multiSec == 0) "Until closed" else if (st.multiSec < 60) "${st.multiSec} s" else "${st.multiSec / 60} min" },
                    { st.multiSec = cycle(listOf(10, 20, 30, 60, 120, 300, 0), st.multiSec, it) }, { listOf(10, 20, 30, 60, 120, 300).map(::secName) + "Until closed" }))
                add(Act("  · Show it now", "In the middle of the screen (also: menu → Camera, then OK)", "") {
                    val svc = com.glasslauncher.tv.HomeKeyService.instance
                    if (svc == null) toast(ctx, "Needs the Home button service: Accounts and system › Home button and TV access") else svc.toggleMulti(bottom = false)
                })
                add(Note("Remote buttons (in any app)"))
                add(link("Buttons", "The multi-view and corner camera buttons"))
                add(Adjust("Camera video", "Software keeps the TV's own video playing while a camera shows (some TVs stopped it)", {
                    when (st.cameraDecoder) { "software" -> "Software"; "hardware" -> "Hardware"; else -> "Auto (" + (if (com.glasslauncher.tv.CamPlayer.software(ctx)) "software" else "hardware") + ")" }
                }, { st.cameraDecoder = cycle(listOf("auto", "software", "hardware"), st.cameraDecoder, it) }, { listOf("Auto", "Software", "Hardware") }))
                add(Note("Doorbell from Home Assistant"))
                add(Toggle("Doorbell pop-up", "Home Assistant sends to http://<this TV>:7979/notify (the same as PiPup): the camera shows in the corner over any app",
                    { st.doorbellOn }, { st.doorbellOn = it }))
                if (st.doorbellOn) {
                    add(Act("  · Token (optional)", if (st.doorbellToken.isBlank()) "Off: any device at home can show the pop-up. On: Home Assistant adds the header X-Glassio-Token (or ?token= in the link)"
                        else "On: only requests with X-Glassio-Token: ${st.doorbellToken}", if (st.doorbellToken.isBlank()) "Make one" else "Remove") {
                        st.doorbellToken = if (st.doorbellToken.isBlank()) com.glasslauncher.tv.net.Net.token() else ""; tvRev.intValue++
                    })
                    add(Adjust("  · Size", "", { pct(st.doorbellScale) }, { st.doorbellScale = ((st.doorbellScale * 10).roundToInt() + it) / 10f }))
                    add(Adjust("  · Camera", "From Home Assistant: the one its automation sends; or one of your cameras here",
                        { camList.firstOrNull { it.url == st.doorbellCamera }?.name ?: "From Home Assistant" },
                        { d ->
                            val opts = listOf("") + camList.map { it.url }
                            val i = opts.indexOf(st.doorbellCamera).coerceAtLeast(0)
                            st.doorbellCamera = opts[(i + d).mod(opts.size)]
                        }, { listOf("From Home Assistant") + camList.map { it.name } }))
                    if (camList.isNotEmpty()) add(Adjust("  · Switch cameras every", "Goes round your cameras on its own, starting with the doorbell's",
                        { if (st.doorbellCycleSec == 0) "Off" else if (st.doorbellCycleSec < 60) "${st.doorbellCycleSec} s" else "${st.doorbellCycleSec / 60} min" },
                        { st.doorbellCycleSec = cycle(listOf(0, 5, 10, 15, 20, 30), st.doorbellCycleSec, it) }, { listOf("Off") + listOf(5, 10, 15, 20, 30).map(::secName) }))
                    add(Adjust("  · Shows for", "Then it goes away on its own (Back closes it sooner)",
                        { if (st.doorbellSec < 60) "${st.doorbellSec} s" else "${st.doorbellSec / 60} min" + (if (st.doorbellSec % 60 != 0) " ${st.doorbellSec % 60} s" else "") },
                        { st.doorbellSec = cycle(listOf(5, 10, 15, 20, 30, 45, 60, 90, 120), st.doorbellSec, it) }))
                    add(Toggle("  · Words", "Where and what, at the bottom of the camera", { st.doorbellText }, { st.doorbellText = it }))
                    if (st.doorbellText) {
                        // Ready-made words, or your own.
                        val presets = listOf(
                            "العربية" to ("الباب الأمامي" to "يوجد شخص عند الباب"),
                            "English" to ("Front Door" to "Someone is at the door"),
                        )
                        val cur = presets.firstOrNull { it.second.first == st.doorbellTitle && it.second.second == st.doorbellMessage }?.first ?: "Custom"
                        add(Adjust("  · Language", "Ready-made words, or write your own below", { cur }, { d ->
                            val i = presets.indexOfFirst { it.first == cur }
                            val next = presets[((if (i < 0) -1 else i) + d).mod(presets.size)].second
                            st.doorbellTitle = next.first; st.doorbellMessage = next.second
                        }, { presets.map { it.first } }) { i -> st.doorbellTitle = presets[i].second.first; st.doorbellMessage = presets[i].second.second })
                        add(Act("  · Title", "", st.doorbellTitle) {
                            dialog = TextEntry("Doorbell title", st.doorbellTitle, "Front Door") { t -> st.doorbellTitle = t.trim() }
                        })
                        add(Act("  · Message", "", st.doorbellMessage) {
                            dialog = TextEntry("Doorbell message", st.doorbellMessage, "Someone is at the door") { t -> st.doorbellMessage = t.trim() }
                        })
                    }
                    add(Toggle("  · Chime", "A soft ding-dong when it shows", { st.doorbellChime }, { st.doorbellChime = it }))
                    add(Act("  · Try it", "Shows the pop-up now with your camera", "") {
                        io { runCatching { com.glasslauncher.tv.net.NotifyServer.show(app, org.json.JSONObject()); "Shown" }.getOrElse { it.message ?: "Couldn't show it" } }
                    })
                    // Glassio watches the doorbell sensor itself: works with no automation in Home Assistant.
                    val ha = com.glasslauncher.tv.net.HaWatch
                    add(Note("Straight from Home Assistant (no automation needed)"))
                    add(Act("  · Home Assistant link", "Now: ${Lang.tr(ha.status)}", st.haUrl.ifBlank { "Not set" }) {
                        dialog = TextEntry("Home Assistant link", st.haUrl.ifBlank { "http://" }, "http://homeassistant.local:8123") { u ->
                            st.haUrl = u; ha.restart(); tvRev.intValue++
                        }
                    })
                    add(Act("  · Token", "Home Assistant → your profile → Security → Long-lived access tokens. Easier to paste from your phone (Manage from phone)",
                        if (st.haToken.isBlank()) "Not set" else "Saved") {
                        dialog = TextEntry("Home Assistant token", "", "Long-lived access token") { t ->
                            if (t.isNotBlank()) { st.haToken = t; ha.restart(); tvRev.intValue++ }
                        }
                    })
                    add(Act("  · Doorbell sensor", "The one that turns on when the doorbell rings", st.haDoorbellEntity.ifBlank { "Pick" }) {
                        io {
                            check(st.haUrl.startsWith("http") && st.haToken.isNotBlank()) { "Add the Home Assistant link and token first" }
                            val list = ha.sensors(st.haUrl, st.haToken)
                            if (list.isEmpty()) return@io "No sensors found"
                            dialog = MenuDialog("Doorbell sensor", list.map { (id, n) -> "$n · $id" to { st.haDoorbellEntity = id; ha.restart(); tvRev.intValue++ } })
                            "${list.size} sensors"
                        }
                    })
                }
                add(link(SettingsPages.PHONE, "Add, rename and remove cameras from your phone"))
            }
        },
        Category("Music") {
            buildList {
                tvRev.intValue
                val access = com.glasslauncher.tv.data.NowPlaying.hasAccess(ctx)
                add(Toggle("Music", if (!st.musicOn) "Glassio follows what any music app plays (Spotify, YouTube Music, Apple Music, Anghami…)"
                    else if (access) "On: following your music apps" else "Needs TV access (ADB, System) to read the music apps: press to try again",
                    { st.musicOn }, { on ->
                        st.musicOn = on
                        if (on) io {
                            val ok = com.glasslauncher.tv.data.NowPlaying.grant(ctx)
                            com.glasslauncher.tv.data.NowPlaying.start(ctx); app.apps.reload(); tvRev.intValue++
                            if (ok) "Music on" else "Allow TV access (ADB) first: Glassio settings → System"
                        } else app.apps.reload()
                    }))
                if (st.musicOn) {
                    add(Note("Where it shows"))
                    add(Toggle("Music in Control Center", "The song that's on, with play and pause; OK on it opens the player", { st.musicMenu }, { st.musicMenu = it }))
                    add(Toggle("Music in the dock", "A Music icon (move, hide and change it like an app): opens the player", { st.musicDock }, { st.musicDock = it; app.apps.reload() }))
                    add(Adjust("  · Player buttons", "On the music page. White or black turn the other way round when selected", {
                        when (st.musicButtons) { "white" -> "White"; "black" -> "Black"; else -> "With the theme" }
                    }, { st.musicButtons = cycle(listOf("theme", "white", "black"), st.musicButtons, it) }, { listOf("With the theme", "White", "Black") }))
                    add(Toggle("Lyrics", "The song's words beside Now Playing, in time with it. Its name, artist and length are sent to lrclib.net to find them", { st.lyricsOn }, { st.lyricsOn = it }))
                    if (st.lyricsOn) add(Toggle("  · On the screensaver", "The line being sung, near the bottom", { st.lyricsSaver }, { st.lyricsSaver = it }))
                    add(Note("Island"))
                    add(Toggle("Island on the screensaver", "While music plays, a small island at the top of the screensaver (like the iPhone's). ▲ opens it with its buttons, ▼ closes it", { st.musicIsland }, { st.musicIsland = it }))
                    add(Toggle("Island on the home screen", "While music plays, a small island at the top of the home screen (like the iPhone's)", { st.islandHome }, { st.islandHome = it }))
                    if (st.musicIsland || st.islandHome) {
                        add(Adjust("  · Look", "", { when (st.islandStyle) { "glass" -> "Glass"; "black" -> "Black"; "none" -> "No background"; else -> "With the theme" } }, { st.islandStyle = cycle(listOf("none", "theme", "glass", "black"), st.islandStyle, it) }, { listOf("No background", "With the theme", "Glass", "Black") }))
                        add(Toggle("  · Joined to the top", "Like a MacBook's notch, instead of floating below the top", { st.islandAttached }, { st.islandAttached = it }))
                        add(Adjust("  · Size", "", { pct(st.islandScale) }, { st.islandScale = ((st.islandScale * 10).roundToInt() + it) / 10f }))
                        add(Adjust("  · Lower", "", { "${st.islandOffset.roundToInt()}" }, { st.islandOffset = st.islandOffset + it * 4f }))
                        add(Toggle("  · Artwork", "", { st.islandArt }, { st.islandArt = it }))
                        add(Toggle("  · Song and artist", "", { st.islandTitle }, { st.islandTitle = it }))
                        add(Toggle("  · Progress bar", "", { st.islandProgress }, { st.islandProgress = it }))
                        add(Adjust("  · Bars colour", "", { if (st.islandBars == "white") "White" else "From the artwork" }, { st.islandBars = cycle(listOf("art", "white"), st.islandBars, it) }, { listOf("From the artwork", "White") }))
                    }
                    add(Note("Music apps on this TV: " + installedMusicApps(ctx).joinToString { it.second }.ifBlank { "none yet" } +
                        ". The player follows and controls whatever those apps play. Signing in to Spotify, YouTube Music or Apple Music for their playlists isn't here yet."))
                }
            }
        },
        Category("Remote mapping") {
            tvRev.intValue
            val svcOn = com.glasslauncher.tv.HomeKeyService.instance != null
            // One button does one thing: taking it for something new frees it from what it did before.
            fun free(code: Int) {
                if (st.multiKey == code) st.multiKey = 0
                if (st.cornerKey == code) st.cornerKey = 0
                if (st.shuffleKey == code) st.shuffleKey = 0
                com.glasslauncher.tv.data.RemoteMap.remove(st, code)
            }
            fun mapTo(code: Int, action: String, label: String) {
                free(code); com.glasslauncher.tv.data.RemoteMap.set(st, code, action, label); tvRev.intValue++
                toast(ctx, "${keyName(code)}: " + com.glasslauncher.tv.data.RemoteMap.describe(com.glasslauncher.tv.data.RemoteMap.Map(code, action, label)).lowercase())
            }
            // What a button should open: an app (with its picture), the Apps folder, the recent apps or a TV input.
            fun choose(code: Int) {
                val opts = mutableListOf<ThumbItem>()
                opts += ThumbItem("The Apps folder", "Every app · press again to close it", HueArt.folder()) { mapTo(code, "folder", "Apps folder") }
                opts += ThumbItem("Recent apps", "The open apps, like holding Home", HueArt.recents()) { mapTo(code, "recents", "Recent apps") }
                com.glasslauncher.tv.data.Inputs.list.value.forEach { inp ->
                    val pic = app.apps.ordered(includeHidden = true).firstOrNull { it.pkg == com.glasslauncher.tv.data.Inputs.PREFIX + inp.id }?.let { app.apps.cachedArtwork(it)?.bmp }
                        ?: HueArt.input(inp.label)
                    opts += ThumbItem(inp.label, "TV input", pic) { mapTo(code, com.glasslauncher.tv.data.Inputs.PREFIX + inp.id, inp.label) }
                }
                app.apps.ordered(includeHidden = true).filter { !com.glasslauncher.tv.data.Inputs.isInput(it.pkg) && it.pkg != MusicUi.DOCK_PKG }.forEach { e ->
                    opts += ThumbItem(e.label, "App", app.apps.cachedArtwork(e)?.bmp) { mapTo(code, "app:" + e.pkg, e.label) }
                }
                dialog = ThumbDialog("${keyName(code)} opens…", opts)
            }
            // A set button asks first (a "Clear" row of its own was one OK away from losing it).
            fun keyRow(title: String, desc: String, get: () -> Int, set: (Int) -> Unit): List<SRow> = listOf(
                Act(title, desc, if (get() == 0) "Set" else keyName(get()), ok = if (get() != 0) true else null) {
                    val capture = { dialog = KeyCaptureDialog(title) { code -> free(code); set(code); tvRev.intValue++; toast(ctx, "${Lang.tr(title)}: ${keyName(code)}") } }
                    if (get() == 0) capture()
                    else dialog = MenuDialog("${Lang.tr(title)} · ${keyName(get())}", listOf("Choose another button" to { capture() }, "Clear this button" to { set(0); tvRev.intValue++ }))
                },
            )
            buildList {
                if (!svcOn) add(Note("Buttons in other apps need the Home button service: Accounts and system › Home button and TV access."))
                add(Note("Buttons that open something"))
                com.glasslauncher.tv.data.RemoteMap.all(st).forEach { m ->
                    add(Act(keyName(m.code), com.glasslauncher.tv.data.RemoteMap.describe(m), "Change") {
                        dialog = MenuDialog(keyName(m.code), listOf(
                            "Open something else" to { choose(m.code) },
                            "Remove this button" to { com.glasslauncher.tv.data.RemoteMap.remove(st, m.code); tvRev.intValue++ },
                        ))
                    })
                }
                add(Act("Add a button", "Press a remote button (Netflix, YouTube, a colour button…), then choose an app, the Apps folder, the recent apps or an input", "Add") {
                    dialog = KeyCaptureDialog("Press the button you want") { code -> choose(code) }
                })
                add(Note("Glassio's buttons"))
                addAll(keyRow("Shuffle button", "On the home screen: the catalog titles in a new random order", { st.shuffleKey }, { st.shuffleKey = it }))
                addAll(keyRow("Multi-view button", "Anywhere: the cameras in the middle (again closes them)", { st.multiKey }, { st.multiKey = it }))
                addAll(keyRow("Corner camera button", "Anywhere: the camera in the corner (again closes it)", { st.cornerKey }, { st.cornerKey = it }))
                add(Note("Home and Back"))
                add(Act("Hold Home", "What holding the Home button does, in any app", when (st.homeLong) {
                    "recents" -> "Recent apps"; "camera" -> "Corner camera"; "library" -> "My List"; "menu" -> "Control Center"; else -> "Nothing" }) {
                    dialog = ThumbDialog("Hold Home", listOf("recents" to ("Recent apps" to "The open apps, like the Apple TV app switcher"),
                        "camera" to ("Corner camera" to "A live camera in the corner, over any app"), "library" to ("My List" to ""),
                        "menu" to ("Control Center" to ""), "off" to ("Nothing" to "")).map { (k, v) -> ThumbItem(v.first, v.second, null, checked = st.homeLong == k) { st.homeLong = k; tvRev.intValue++ } })
                })
                add(Toggle("Recent apps use TV access (ADB)", "On: the exact open apps, while USB debugging is on. Off, or with USB debugging off: the apps used lately, no ADB needed",
                    { st.recentsAdb }, { st.recentsAdb = it }))
                add(Act("Usage access for Recent apps", "Optional: also lists apps opened before Glassio started",
                    if (com.glasslauncher.tv.data.AppHistory.usageAccess(ctx)) "On" else "Off", ok = if (com.glasslauncher.tv.data.AppHistory.usageAccess(ctx)) true else null) {
                    val i = android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (runCatching { ctx.startActivity(i) }.isFailure)
                        com.glasslauncher.tv.ui.toast(ctx, "This TV has no Usage access screen: Recent apps still works without it")
                })
                add(Toggle("Back on the home screen starts the screensaver", "Like Apple TV", { st.backSaver }, { st.backSaver = it }))
            }
        },
        Category("Hue lights") {
            val hue = com.glasslauncher.tv.data.Hue
            val sync = com.glasslauncher.tv.data.HueSync
            val hueRev = remember { androidx.compose.runtime.mutableIntStateOf(0) }
            // The bridge's rooms, zones and lights (read when this page opens, and after connecting).
            val found by androidx.compose.runtime.produceState<Pair<List<com.glasslauncher.tv.data.Hue.Group>, List<com.glasslauncher.tv.data.Hue.Light>>?>(null, st.hueUser, st.hueIp, hueRev.intValue) {
                value = if (st.hueUser.isBlank() || st.hueIp.isBlank()) null
                    else kotlinx.coroutines.withContext(Dispatchers.IO) { hue.groups(st.hueIp, st.hueUser) to hue.lights(st.hueIp, st.hueUser) }
            }
            buildList {
                add(Toggle("Hue Sync", "Philips Hue lights in the colours of what's on screen: the backdrop, the poster or the logo, videos and trailers, the music's artwork",
                    { st.hueOn }, { on -> st.hueOn = on; if (!on) sync.leave(st, "restore") }))
                if (st.hueOn) {
                    val paired = st.hueUser.isNotBlank()
                    add(Note("Bridge"))
                    if (!paired) {
                        add(Act("Find the bridge", if (st.hueIp.isBlank()) "Looks for the Hue bridge on this network" else "Found: ${st.hueIp}", "Find") {
                            io { val f = hue.discover(ctx); if (f.isEmpty()) "No bridge found: enter its address below" else { st.hueIp = f[0]; "Found ${f[0]}: press the round button on the bridge, then Connect" } }
                        })
                        add(Act("Bridge address", st.hueIp.ifBlank { "Not set (the Hue app shows it: Settings → Bridges)" }, "Change") {
                            dialog = TextEntry("Hue bridge address", st.hueIp, "The address the Hue app shows") { v -> st.hueIp = v.trim() }
                        })
                        if (st.hueIp.isNotBlank()) add(Act("Connect", "Press the round button on top of the bridge, then this (within 30 seconds)", "Connect") {
                            io {
                                repeat(30) {
                                    val r = hue.pair(st.hueIp)
                                    if (r.user != null) { st.hueUser = r.user; sync.refreshGroups(); hueRev.intValue++; return@io "Connected to the Hue bridge: now choose the lights" }
                                    if (!r.waiting) return@io "Hue: ${r.error}"
                                    kotlinx.coroutines.delay(1000)
                                }
                                "The bridge's button wasn't pressed: press it, then Connect again"
                            }
                        })
                    } else {
                        add(Act("Bridge", "Connected · ${st.hueIp}", "", ok = true) { hueRev.intValue++ })
                        val f = found
                        add(Note("Lights that follow the screen"))
                        if (f == null) add(Note("Reading the bridge…"))
                        else {
                            fun plural(n: Int) = "$n light${if (n == 1) "" else "s"}"
                            val areas = f.first.filter { it.type == "Entertainment" }
                            // Entertainment areas first: the Hue app knows where each of their lights stands, and
                            // each light then takes the colour of the part of the screen in front of it.
                            if (areas.isEmpty()) add(Note("No entertainment area on the bridge. Make one in the Hue app (Settings → Entertainment areas) and place the lights around the TV: each then takes the colour of its side of the screen by itself"))
                            areas.forEach { g ->
                                add(Toggle("Entertainment area · ${g.name}", plural(g.lights.size) + if (g.places.isNotEmpty()) " · placed around the TV" else "",
                                    { g.id in st.hueGroups }, { on -> st.hueGroups = if (on) st.hueGroups + g.id else st.hueGroups - g.id; sync.refreshGroups() }))
                            }
                            f.first.filter { it.type != "Entertainment" }.forEach { g ->
                                add(Toggle("${if (g.type == "Zone") "Zone" else "Room"} · ${g.name}", plural(g.lights.size),
                                    { g.id in st.hueGroups }, { on -> st.hueGroups = if (on) st.hueGroups + g.id else st.hueGroups - g.id; sync.refreshGroups() }))
                            }
                            f.second.forEach { l ->
                                add(Toggle("  · ${l.name}", if (l.color) "" else "White only (it follows the brightness)",
                                    { l.id in st.hueLights }, { on -> st.hueLights = if (on) st.hueLights + l.id else st.hueLights - l.id }))
                            }
                            // Each chosen light: which part of the screen it follows (a list to choose from), and
                            // (other makes) how it takes its colour.
                            val chosen = sync.targets(st, f.first)
                            val details = remember(st.hueIp, st.hueUser, hueRev.intValue, f) { f.second.associateBy { it.id } }
                            val placed = f.first.filter { it.id in st.hueGroups }.flatMap { it.places.keys }.toSet()
                            if (chosen.isNotEmpty()) add(Note("Each light · the part of the screen it follows"))
                            chosen.forEach { id ->
                                val l = details[id] ?: return@forEach
                                val zone = sync.zones(st)[id] ?: "auto"
                                val zones = if (l.gradient) hue.ZONES else hue.ZONES - "gradient"
                                val shown = if (zone == "auto" && id in placed) "Its place in the area" else hue.zoneName(zone)
                                add(Act(l.name, (if (l.kind == "ct") "White shades only: the nearest warm or cold white · " else if (l.kind == "dim") "Brightness only · " else "") +
                                    (l.maker.takeIf { !l.philips && it.isNotBlank() }?.let { "$it · " } ?: "") + "OK: choose", shown) {
                                    dialog = ThumbDialog(l.name, listOf(ThumbItem("Blink it", "To see which light this is", HueArt.blink()) { io { hue.identify(st.hueIp, st.hueUser, id); "${l.name} blinks" } }) +
                                        zones.map { z -> ThumbItem(hue.zoneName(z), hue.zoneHint(z), HueArt.zone(z), checked = z == zone) { sync.setZone(st, id, z) } })
                                })
                                if (l.kind == "color" && !l.philips) {
                                    val m = sync.methods(st)[id] ?: "auto"
                                    add(Act("  · Colour method", "Hue and saturation usually match other makes better than xy", if (m == "xy") "xy" else "Hue and saturation") {
                                        dialog = ThumbDialog("${l.name}: colour method", listOf(
                                            ThumbItem("Hue and saturation", "Recommended for this make", HueArt.method("hs"), checked = m != "xy") { sync.setMethod(st, id, "auto") },
                                            ThumbItem("xy", "Like Philips lights", HueArt.method("xy"), checked = m == "xy") { sync.setMethod(st, id, "xy") }))
                                    })
                                }
                            }
                        }
                        add(Note("Colours"))
                        // A list to choose from (OK), with what each choice means.
                        fun pick(title: String, desc: String, cur: String, opts: List<Triple<String, String, String>>, art: ((String) -> Any?)? = null, set: (String) -> Unit) =
                            add(Act(title, desc, opts.firstOrNull { it.first == cur }?.second ?: opts[0].second) {
                                dialog = ThumbDialog(title, opts.map { (k, name, hint) -> ThumbItem(name, hint, art?.invoke(k), checked = k == cur) { set(k) } })
                            })
                        pick("Colours from", "What the lights take their colours from", st.hueSource, listOf(
                            Triple("backdrop", "Backdrop", "What fills the screen: the title's picture, your photo, the music page"),
                            Triple("poster", "Poster", "The title's poster"), Triple("logo", "Logo", "The title's logo")), { HueArt.source(it) }) { st.hueSource = it }
                        add(Toggle("Follow videos", "Your video background and trailers, live", { st.hueVideo }, { st.hueVideo = it }))
                        if (st.hueVideo || st.hueSaver) add(Adjust("  · Every", "How often the lights follow a video", { if (st.hueVideoSec <= 0) "0.5 s" else "${st.hueVideoSec} s" }, { st.hueVideoSec = st.hueVideoSec + it }))
                        add(Adjust("Lights", "Each light a different colour of the picture, or all of them its main colour", {
                            if (st.hueSpread) "A colour each" else "One colour"
                        }, { st.hueSpread = !st.hueSpread }, { listOf("One colour", "A colour each") }))
                        add(Adjust("Intensity", "How colourful the lights are", {
                            listOf("Subtle", "Natural", "Vivid", "Maximum")[st.hueIntensity]
                        }, { st.hueIntensity = (st.hueIntensity + it).coerceIn(0, 3) }, { listOf("Subtle", "Natural", "Vivid", "Maximum") }))
                        add(Adjust("Brightness", "", { "${st.hueBri} %" }, { st.hueBri = st.hueBri + it * 5 }))
                        add(Toggle("Follow the picture's brightness", "Darker scenes, dimmer lights", { st.hueFollowBri }, { st.hueFollowBri = it }))
                        pick("Change speed", "How long the lights take to follow a video (a new title's colours come at once)", st.hueSpeedMs.toString(), listOf(
                            Triple("0", "Instant", ""), Triple("400", "Quick", "0.4 s"), Triple("1000", "Smooth", "1 s"),
                            Triple("2000", "Slow", "2 s"), Triple("4000", "Very slow", "4 s"))) { st.hueSpeedMs = it.toInt() }
                        add(Toggle("On the screensaver", "The lights follow its videos", { st.hueSaver }, { st.hueSaver = it }))
                        add(Note("Selection"))
                        add(Toggle("The selected app", "All the lights take the colour of the app selected in the dock (its glow's colour)", { st.hueApps }, { st.hueApps = it }))
                        if (st.hueApps) add(Adjust("  · Brightness", "How bright the lights are with the app's colour", { "${st.hueAppsBri} %" }, { st.hueAppsBri = st.hueAppsBri + it * 5 }))
                        add(Toggle("The selected poster in My List", "All the lights take the colour of the poster you're on", { st.huePosters }, { st.huePosters = it }))
                        if (st.huePosters) add(Adjust("  · Brightness", "How bright the lights are with the poster's colour", { "${st.huePostersBri} %" }, { st.huePostersBri = st.huePostersBri + it * 5 }))
                        add(Note("Afterwards"))
                        pick("When you open an app or a film", "", st.hueLeave, listOf(
                            Triple("restore", "Back as they were", "As before Hue Sync"), Triple("dim", "Dim them", "Their own colour, at 20 %"),
                            Triple("off", "Turn them off", ""), Triple("keep", "Leave them", "In the last colours"))) { st.hueLeave = it }
                        pick("When the TV turns off", "", st.hueOff, listOf(
                            Triple("restore", "Back as they were", "As before Hue Sync"), Triple("off", "Turn them off", ""),
                            Triple("keep", "Leave them", "In the last colours"))) { st.hueOff = it }
                        add(Act("Put the lights back now", "As they were before Hue Sync (they follow the screen again on the home screen)", "Restore") {
                            sync.leave(st, "restore"); sync.resume(); toast(ctx, "Lights back as they were")
                        })
                        add(Act("Forget the bridge", "", "Forget") { sync.leave(st, "restore"); st.hueUser = ""; st.hueGroups = emptyList(); st.hueLights = emptyList() })
                    }
                }
            }
        },
        Category("About") { aboutRows(app) },
    )
    // Live TV's settings, among Glassio's: its own rows, read and changed in its process (LiveRowsService).
    fun openLive(section: Int) {
        try { ctx.startActivity(com.glasslauncher.tv.live.LiveHome.openSettings(ctx, section)) }
        catch (_: Exception) { toast(ctx, "Live TV isn't set up yet") }
    }
    val liveLink = remember { com.glasslauncher.tv.live.LiveRowsLink(ctx) }
    // The channel's small window, when there's one, stays off the values at the top.
    DisposableEffect(Unit) { MiniLive.low.value = true; onDispose { liveLink.close(); MiniLive.low.value = false } }
    var live by remember { mutableStateOf<List<com.glasslauncher.tv.live.LiveRow>?>(null) }
    var liveFailed by remember { mutableStateOf(false) }
    // One change at a time, in the order they were made.
    val liveTurn = remember { kotlinx.coroutines.sync.Mutex() }
    // (Read again in another language, once that is picked.)
    LaunchedEffect(Lang.choice.value) {
        val got = kotlinx.coroutines.withContext(Dispatchers.IO) { liveTurn.withLock { liveLink.list() } }
        if (got != null) live = got else if (live == null) liveFailed = true
    }
    // Back from one opened in Live TV: read again.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && live != null) scope.launch {
                kotlinx.coroutines.withContext(Dispatchers.IO) { liveTurn.withLock { liveLink.list() } }?.let { live = it }
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    // The parents' PIN, asked for once while Settings is open.
    var pin by remember { mutableStateOf("") }
    fun withPin(r: com.glasslauncher.tv.live.LiveRow, go: (String) -> Unit) {
        when {
            r.pin.isEmpty() || r.pin == "ask" && pin.isNotEmpty() -> go(pin)
            r.pin == "ask" -> dialog = TextEntry("Parental PIN", "", "Live TV's PIN", secret = true, action = "OK") { typed -> if (typed.isNotBlank()) go(typed.trim()) }
            else -> dialog = TextEntry("New parental PIN", "", "4 to 8 digits. This setting needs one", secret = true, action = "Next") { one ->
                val first = one.trim()
                if (first.isEmpty()) return@TextEntry
                if (first.length !in 4..8 || !first.all { it.isDigit() }) { toast(ctx, "The PIN needs 4 to 8 digits"); return@TextEntry }
                scope.launch { delay150(); dialog = TextEntry("The same PIN again", "", "4 to 8 digits", secret = true) { two ->
                    if (two.trim() == first) go(first) else toast(ctx, "The PINs don't match")
                } }
            }
        }
    }
    /** Setting [r] changed: [by] says how many steps on, from how it is when its turn comes (null: none, it's there already). */
    fun liveChange(r: com.glasslauncher.tv.live.LiveRow, by: (com.glasslauncher.tv.live.LiveRow) -> Int?) = withPin(r) { typed ->
        scope.launch {
            val got = kotlinx.coroutines.withContext(Dispatchers.IO) { liveTurn.withLock {
                val steps = by(live?.firstOrNull { it.id == r.id && it.page == r.page } ?: r)
                if (steps == null) live else liveLink.step(r.id, steps, typed).also { if (it != null) live = it }
            } }
            if (got == null) toast(ctx, "Live TV didn't answer. Try again")
            if (liveLink.refused) { liveLink.refused = false; pin = ""; toast(ctx, "Wrong PIN") }
            else if (typed.isNotEmpty()) pin = typed
            if (liveLink.said.isNotEmpty()) { toast(ctx, liveLink.said); liveLink.said = "" }
        }
    }
    fun liveRow(r: com.glasslauncher.tv.live.LiveRow): SRow {
        fun now() = live?.firstOrNull { it.id == r.id && it.page == r.page } ?: r
        val row = when {
            // Glassio's own page of them.
            r.id == com.glasslauncher.tv.live.LiveRows.FOLLOW_ROW -> Act("Teams and shows you follow", r.help, r.value) { app.requestSettings.intValue = 103; app.requestSettingsRev.intValue++ }
            r.id == com.glasslauncher.tv.live.LiveRows.RESET_ROW -> SettingsPages.resets(r.page).let { what -> Act(r.name, what) {
                dialog = MenuDialog(r.name, listOf("Reset" to { liveChange(r) { r.page } }, "Cancel" to { }), sub = what)
            } }
            r.kind == com.glasslauncher.tv.live.LiveRowsService.SWITCH -> Toggle(r.name, r.help, { now().on }, { liveChange(r) { 1 } })
            r.kind == com.glasslauncher.tv.live.LiveRowsService.CHOICE -> Adjust(r.name, r.help, { now().value }, { d -> liveChange(r) { d } },
                if (r.choices.isEmpty()) null else ({ now().choices }), r.about) { target -> liveChange(r) { (target - it.at.coerceAtLeast(0)).takeIf { d -> d != 0 || it.at < 0 } } }
            else -> Act(r.name, r.help, r.value) { runCatching { ctx.startActivity(com.glasslauncher.tv.live.LiveHome.openSetting(ctx, r)) } }
        }
        row.key = "live:${r.id}"
        return row
    }
    fun liveNote() = Note(if (liveFailed) "Live TV's settings can't be read just now. Close Settings and open it again." else "Reading Live TV's settings…")
    val sources = (pages + listOf(
        Category("On demand") {
            val here by androidx.compose.runtime.produceState(true) { value = kotlinx.coroutines.withContext(Dispatchers.IO) { com.glasslauncher.tv.live.VodCatalog.has(ctx) } }
            val ways = listOf("button" to "Show a button", "auto" to "By itself", "off" to "Off")
            fun skip(name: String, about: String, which: String) = Adjust(name, about, { ways.firstOrNull { it.first == st.vodSkip(which) }?.second ?: ways[0].second },
                { st.setVodSkip(which, cycle(ways.map { w -> w.first }, st.vodSkip(which), it)) }, { ways.map { it.second } })
            if (!here) listOf(Note("No films or series from your IPTV provider here yet. They're looked for once a day, as Live TV opens."))
            else buildList {
                add(Toggle("On demand from your provider", "Films and series in your IPTV provider's library, beside Nuvio and Stremio on More info and in the TV guide", { st.onDemand }, { st.onDemand = it }))
                add(Toggle("Save progress to Stremio and Nuvio", "Where you stopped and what you finished on demand, in the accounts you're signed in to", { st.vodTrack }, { st.vodTrack = it }))
                add(Toggle("Play the next episode", "By itself as one ends. Off: it asks first", { st.vodAutoplay }, { st.vodAutoplay = it }))
                add(Toggle("Play collections", "A film's own series, Home's collections and yours, in order, with a Collection button in the player", { st.vodSets }, { st.vodSets = it }))
                add(Toggle("Play the next one", "By itself when the credits have ended, never over a scene after them. Off: it waits for you", { st.vodSetNext }, { st.vodSetNext = it }))
                add(Toggle("Pass over what I've watched", "When you're watching one again, it follows the order instead", { st.vodSetSkip }, { st.vodSetSkip = it }))
                add(Toggle("Preload the next one", "The beginning of the next episode, or of a collection's next film, loads once this file is all in, so it starts sooner", { st.vodPreload }, { st.vodPreload = it }))
                add(Toggle("OK to confirm a seek", "◀ ▶ move along the bar while it plays on; OK goes there, Back cancels. Off: it goes there by itself when you stop", { st.vodSeekOk }, { st.vodSeekOk = it }))
                add(Toggle("Pause screen", "Paused a few seconds: the story and the cast, ▼ to look through them. After two minutes only the time, dark, to spare the screen", { st.vodPause }, { st.vodPause = it }))
                add(Toggle("Preview pictures", "What's there, as you go along a film with ◀ ▶. It takes a second stream from your provider, so it's only for accounts with one to spare", { st.vodPeeks }, { st.vodPeeks = it }))
                add(Toggle("Stream badges", "The resolution, frame rate, video format and sound of what's playing, over its title", { st.vodBadges }, { st.vodBadges = it }))
                val counts = listOf(0, 2, 3, 4, 5)
                fun said(n: Int) = if (n == 0) "Never" else "$n episodes"
                add(Adjust("Are you still watching?", "Asked after this many episodes in a row with no button pressed. A film counts as two", { said(st.vodStill) }, { st.vodStill = cycle(counts, st.vodStill, it) }, { counts.map(::said) }))
                add(skip("Skip intros", "The opening of an episode or a film", "Intro"))
                add(skip("Skip recaps", "Previously on…", "Recap"))
                add(skip("Skip outros", "An episode's ending and its preview of the next", "Outro"))
                add(skip("Skip end credits", "A film's credits, on to any scene after them", "Credits"))
                add(Toggle("Anime skip times", "Openings and endings of anime, looked up in AniSkip too", { st.vodSkipAnime }, { st.vodSkipAnime = it }))
                add(Note("Skip times are made by the viewers of TheIntroDB, IntroDB and AniSkip: where they have none, no button shows."))
            }
        },
        Category("Alerts") {
            buildList {
                add(Toggle("New episodes of my series", "A card the day one comes out, for the series in your library", { st.alertEpisodes }, { st.alertEpisodes = it }))
                add(Toggle("Recordings and subscription", "A card when a recording goes wrong or your IPTV subscription is about to end. Off: only on the Alerts page", { st.alertTrouble }, { st.alertTrouble = it }))
                add(Head("How they come"))
                add(Adjust("While something plays", "Over a film, a channel or another app. The rest waits on the Alerts page, behind the bell",
                    { if (st.alertOver == "mine") "Only my reminders" else "A small card" }, { st.alertOver = if (st.alertOver == "mine") "card" else "mine" }, { listOf("A small card", "Only my reminders") }))
                add(Toggle("Hide scores in alerts", "Only when a match starts: no goals, close games or results", { st.alertNoScores }, { st.alertNoScores = it }))
                add(Toggle("Quiet hours", "No cards then, except reminders you set yourself. They wait on the Alerts page", { st.alertQuiet }, { st.alertQuiet = it }))
                fun hm(m: Int) = Dates.time(java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, m / 60); set(java.util.Calendar.MINUTE, m % 60) }.timeInMillis)
                add(Adjust("Quiet from", "", { hm(st.alertQuietFrom) }, { st.alertQuietFrom += it * 30 }))
                add(Adjust("Quiet until", "", { hm(st.alertQuietUntil) }, { st.alertQuietUntil += it * 30 }))
                add(Toggle("Sound", "A soft chime as an alert comes (its own sound, not the navigation sounds)", { st.alertChime }, { st.alertChime = it }))
                val teams = remember { com.glasslauncher.tv.live.AlertBridge.teams(ctx) }
                val off = com.glasslauncher.tv.live.AlertBridge.muted(app)
                if (teams.isNotEmpty() || off > 0) add(Head("Teams and shows"))
                val much = listOf("Everything", "Only when it starts", "Nothing")
                for (t in teams) add(Adjust(t, "What you're told about what you follow", { much[com.glasslauncher.tv.live.AlertBridge.team(app, t)] },
                    { com.glasslauncher.tv.live.AlertBridge.setTeam(app, t, (com.glasslauncher.tv.live.AlertBridge.team(app, t) + it).mod(3)) }, { much }))
                if (off > 0) add(Act("Shows you turned off", "OK: alerts about them again", off.toString()) { st.alertOff = st.alertOff.filter { it.startsWith("match:") }.toSet() })
            }
        },
        Category("Look & motion") {
            buildList {
                add(Adjust("Language", "Glassio and Live TV. Auto follows the TV's language",
                    { Lang.CHOICES.first { it.first == Lang.choice.value }.second },
                    { Lang.choose(ctx, cycle(Lang.CHOICES.map { c -> c.first }, Lang.choice.value, it)) }, { Lang.CHOICES.map { it.second } }))
                add(Adjust("Night mode", "Until 7 in the morning: dims Glassio and Live TV, and lowers Live TV's volume", {
                    st.nightRev; Lang.code.value     // read again when it or the language changes
                    val from = com.glasslauncher.tv.live.NightMode.from(ctx)
                    if (from <= 0) Lang.tr("Off") else java.text.SimpleDateFormat("h a", java.util.Locale.getDefault()).format(java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, from); set(java.util.Calendar.MINUTE, 0) }.time)
                }, { dir ->
                    val hours = listOf(0, 21, 22, 23)
                    val now = hours.indexOf(com.glasslauncher.tv.live.NightMode.from(ctx)).coerceAtLeast(0)
                    com.glasslauncher.tv.live.NightMode.setFrom(ctx, hours[(now + dir + hours.size) % hours.size])
                    st.nightRev++
                }))
                add(Act("Live TV's buttons", "What the remote's coloured and extra buttons do in Live TV") { openLive(7) })
                add(Act("Remote guide", "What the remote's buttons do", "") {
                    dialog = MenuDialog("Remote guide", listOf(
                        "OK" to "opens what's selected",
                        "Hold OK" to "its menu",
                        "Back" to "one step back; on Home, the first row, then the big picture",
                        "Home" to "Glassio's Home, then the first title",
                        "Live TV: OK" to "the player's controls",
                        "Live TV: Left" to "the channel list",
                        "Live TV: Right" to "the last channel",
                        "Live TV: Up / Down" to "other channels' shows",
                        "Live TV: hold OK" to "the menu",
                    ).map { (k, v) -> (Lang.tr(k) + "  ·  " + Lang.tr(v)) to {} })
                })
                add(Adjust("Light and dark", "As Apple TV's Automatic: Black on white by day, your own look at night. By sunrise: the sun where the weather's city is. By hours: the times below",
                    { when (st.autoLook) { "sun" -> "By sunrise"; "hours" -> "By hours"; else -> "Off" } },
                    { st.autoLook = cycle(listOf("off", "sun", "hours"), st.autoLook, it); if (st.autoLook != "off") st.presetAuto = false     // (one or the other: the presets' own hours)
                        if (st.autoLook == "off" && st.theme == com.glasslauncher.tv.data.AutoLook.LIGHT) st.applyThemeAuto(st.autoLookDark) }, { listOf("Off", "By sunrise", "By hours") }))
                if (st.autoLook == "hours") {
                    fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)
                    add(Adjust("  · Light from", "", { hm(st.autoLightFrom) }, { st.autoLightFrom = st.autoLightFrom + it * 30 }))
                    add(Adjust("  · Dark from", "", { hm(st.autoDarkFrom) }, { st.autoDarkFrom = st.autoDarkFrom + it * 30 }))
                }
                add(Toggle("Reduce motion", "No lift, slide or zoom; simple fades only", { st.reduceMotion }, { st.reduceMotion = it; com.glasslauncher.tv.live.LiveHome.setReduceMotion(ctx, it) }))
                add(Toggle("Live TV follows the theme", "Live TV in its Glassio theme design at every hour: the theme's look (glass, black or light), white selection, round corners, the same lettering. Off: the design it had",
                    { LiveLook.on.value ?: com.glasslauncher.tv.live.LiveHome.matchesGlassio(ctx).also { LiveLook.on.value = it } },
                    { com.glasslauncher.tv.live.LiveHome.setMatchGlassio(ctx, it); LiveLook.on.value = it }))
                add(Toggle("Landing page", "As Glassio starts: checks that everything works, then Home opens by itself. Off: straight to Home", { st.landingPage }, { st.landingPage = it }))
                add(Toggle("What's new after an update", "Its own page, once. Off: a line on the Alerts page for a week, the bell showing a dot", { st.whatsNewPage }, { st.whatsNewPage = it }))
                add(Toggle("Poster tilt", "The selected poster leans toward where you came from and settles, as on Apple TV", { st.posterTilt }, { st.posterTilt = it }))
                add(Toggle("Scroll long text", "A title or channel too long for its place scrolls across it when it's selected, in Live TV too. Off: it ends in …", { st.scrollText }, { st.scrollText = it; ScrollText.on.value = it; com.glasslauncher.tv.live.LiveHome.setScrollText(ctx, it) }))
                add(Toggle("Bounce at a row's end", "The card nudges and springs back when there's nothing further, as on Apple TV", { st.rowBounce }, { st.rowBounce = it }))
                add(Toggle("Hold Back for Home", "Holding Back goes to Home from anywhere, Live TV included", { st.holdBackHome }, { st.holdBackHome = it }))
                add(Toggle("No connection banner", "One banner at the top while the TV is offline, in Glassio and Live TV, instead of each page failing on its own", { st.offlineBanner }, { st.offlineBanner = it }))
                add(Toggle("Now playing in the top bar", "A small badge while Live TV's small window or music plays", { st.nowBadge }, { st.nowBadge = it }))
                add(Toggle("People's pages", "OK on someone in a title's cast or in Search opens their page (who they are, what they're known for). Off: their titles in a row", { st.personPages }, { st.personPages = it }))
                add(Adjust("Search keyboard", "What OK on the search line brings. Glassio's keys: the letters in order, with the results beside them. TV's keyboard: the one other apps use",
                    { if (st.searchKeyboard == "tv") "TV's keyboard" else "Glassio's keys" }, { st.searchKeyboard = if (st.searchKeyboard == "tv") "own" else "tv" }, { listOf("Glassio's keys", "TV's keyboard") }))
                add(Toggle("Glassio's listening screen", "Searching by voice shows the words as they're heard, over the whole screen. It asks for the microphone the first time. Off: the TV's own screen", { st.voiceScreen }, { st.voiceScreen = it }))
                add(Toggle("Browse by genre", "A row of genres in Search, each opening its own page of popular films and series and yours", { st.searchGenres }, { st.searchGenres = it }))
                add(Toggle("Keep the channel playing", "Leaving Live TV for Home or Search, the channel goes on in a small window. OK on it goes back to full screen, Back closes it", { st.keepPlaying }, { st.keepPlaying = it }))
                add(Adjust("Search from Live TV", "Live TV's Search key and its menu's Search open this Search, on Live TV's channels and shows or on everything. Back goes back to Live TV",
                    { if (st.liveSearchFrom == "all") "Everything" else "Live TV" },
                    { st.liveSearchFrom = cycle(listOf("live", "all"), st.liveSearchFrom, it) }, { listOf("Live TV", "Everything") }))
                add(Toggle("Mic opens Glassio's search", "The remote's microphone opens Search and listens, from anywhere in Glassio and from Live TV (\"watch\" and a channel still tunes it)", { st.micSearch }, { st.micSearch = it }))
                add(Toggle("Navigation sounds", "A soft tick as the selection moves, a click on OK, as on Apple TV (Live TV too)", { st.navSounds }, { st.navSounds = it; com.glasslauncher.tv.live.NavSound.set(ctx, it) }))
                add(Toggle("High contrast", "A stronger selection and solid backing behind text", { st.highContrast }, { st.highContrast = it }))
                add(Adjust("Dialog style", "Pop-ups, text boxes and notices, here and in Live TV. Modern: glass sheets, Glassio's own keyboard. Classic: as before",
                    { if (st.dialogStyle == "classic") "Classic" else "Modern" }, { st.dialogStyle = if (st.dialogStyle == "classic") "modern" else "classic" }, { listOf("Modern", "Classic") }))
                add(Toggle("Colour from the picture", "Home's dark background picks up a little colour from the selected title", { st.backdropTint }, { st.backdropTint = it }))
            }
        },
        // Watch history: what you're watching and the episodes finished, newest first; OK takes one out.
        Category("Watch history") {
            val going by app.cw.items.collectAsState()
            var rev by remember { mutableStateOf(0) }
            val finished = remember(rev, going) { app.cw.history() }
            val names = remember(going) {
                (going + app.library.saved.value + app.library.nuvioList.value + app.library.stremioList.value + app.shelf.series.value)
                    .associate { it.key to it.name }.filterValues { it.isNotBlank() }
            }
            // A series finished here but in none of those lists had only its IMDb number for a name.
            val looked by androidx.compose.runtime.produceState(emptyMap<String, String>(), finished, names) {
                value = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    finished.filter { it.key !in names }.distinctBy { it.key }
                        .mapNotNull { f -> titleName(app, "series", f.imdb)?.let { f.key to it } }.toMap()
                }
            }
            buildList<SRow> {
                add(Note("What you've watched on this TV, newest first, from Nuvio, Stremio, Trakt and Live TV. OK on one takes it out."))
                going.filter { it.progress >= 0f || it.upNext }.sortedByDescending { it.watchedAt }.forEach { e ->
                    val name = e.name + (e.sub.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                    val line = listOfNotNull(if (e.upNext) Lang.tr("Up next") else Lang.tr("Watching"), e.source.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() },
                        e.watchedAt.takeIf { it > 0 }?.let { Dates.shortDay(it) }).joinToString(" · ")
                    add(Act(name, line) {
                        dialog = MenuDialog(e.name, listOf("Remove from Continue Watching" to { app.cw.remove(e.key); toast(ctx, "Removed · ${e.name}") }))
                    })
                }
                finished.forEach { f ->
                    val title = names[f.key] ?: looked[f.key] ?: f.imdb
                    val name = title + " · S${f.season} · E${f.episode}"
                    val line = listOfNotNull(Lang.tr("Finished"), f.app.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() }, Dates.shortDay(f.at)).joinToString(" · ")
                    add(Act(name, line) {
                        dialog = MenuDialog(title, listOf("Remove from Watch history" to { app.cw.forgetFinished(f.key); rev++; toast(ctx, "Removed from Watch history") }))
                    })
                }
            }
        },
    )).associateBy { it.title }
    /** A source's rows as they are now, each once (the accounts' own are under Accounts, the glass's bend under Performance). */
    @Composable fun rowsOf(source: String): List<SRow> = androidx.compose.runtime.key(source) {
        sources.getValue(source).rows().filterNot {
            source == SettingsPages.MY_LIST && it is Act && (it.title == "Nuvio account" || it.title == "Stremio account") ||
                source == SettingsPages.GLASS && it is Adjust && it.title == "Glass refraction"
        }
    }
    fun placesOf(source: String, rows: List<SRow>) = SettingsPages.places(source, rows.map { nameOf(it) ?: (it as? Note)?.text })
    fun liveAt(place: String): List<SRow> = live?.filter { it.kind != com.glasslauncher.tv.live.LiveRowsService.HEAD && SettingsPages.livePlace(it.id, it.page) == place }?.map(::liveRow) ?: listOf(liveNote())
    /** Where a page's groups are among its rows, as they were last shown (leaving one goes back to its line). */
    val groupLine = remember { HashMap<String, Int>() }
    /** What's on a page: its lines, a setting with what's under it. */
    @Composable fun pageRows(p: SettingsPages.Page): List<SRow> {
        val own = p.lines.filterIsInstance<SettingsPages.One>().filter { it.live < 0 }.map { it.source }.distinct().associateWith { rowsOf(it) }
        val all = p.lines.flatMap { l ->
            when (l) {
                is SettingsPages.Group -> listOf(Open(l))
                is SettingsPages.One -> if (l.live >= 0) listOf(live?.firstOrNull { it.id == l.live }?.let(::liveRow) ?: Act(l.title, (liveNote()).text) {})
                    else own.getValue(l.source).let { rows ->
                        val i = rows.indexOfFirst { nameOf(it) == l.title }
                        if (i < 0) emptyList() else listOf(rows[i]) + rows.drop(i + 1).takeWhile { SettingsNest.marked(nameOf(it)) }
                    }
            }
        }
        return SettingsNest.arrange(p.name, all).also { shown -> shown.forEachIndexed { i, r -> if (r is Open) groupLine[r.group.name] = i } }
    }
    /** What's in a group: its settings, from every list that has some of them. */
    @Composable fun groupRows(g: SettingsPages.Group): List<SRow> {
        fun arranged(rows: List<SRow>) = SettingsNest.arrange(g.name, rows)
        // (All at once: rows coming in over the one selected would push it away.)
        if (live == null && !liveFailed && SettingsPages.LIVE in SettingsPages.sources(g.name)) return listOf(liveNote())
        val all = ArrayList<SRow>()
        for (source in SettingsPages.sources(g.name)) {
            val rows = if (source == SettingsPages.LIVE) liveAt(g.name) else {
                val every = rowsOf(source)
                val at = placesOf(source, every)
                every.filterIndexed { i, _ -> at[i] == g.name }
            }
            g.heads[source]?.let { if (rows.isNotEmpty()) all += Head(it) }
            all += rows
        }
        return arranged(all)
    }
    // Search: what you typed; every setting that matches, while there's something typed.
    var query by remember { mutableStateOf(SettingsAsk.take()) }
    /** The settings matching [q] (in English or the language on), each with where it is. */
    @Composable fun found(q: String): List<Pair<SRow, String>> {
        val all = ArrayList<Pair<SRow, String>>()
        for (p in SettingsPages.PAGES) for (l in p.lines) if (l is SettingsPages.Group) all += Open(l) to p.name
        for (source in SettingsPages.SOURCES) { val rows = rowsOf(source); val at = placesOf(source, rows); rows.forEachIndexed { i, r -> all += r to at[i] } }
        live?.forEach { if (it.kind != com.glasslauncher.tv.live.LiveRowsService.HEAD) all += liveRow(it) to SettingsPages.livePlace(it.id, it.page) }
        fun hits(text: String) = text.contains(q, ignoreCase = true) || Lang.tr(text).contains(q, ignoreCase = true)
        val found = all.filter { (r, _) -> nameOf(r)?.let { hits(it) || hits(aboutOf(r)) } == true }.distinctBy { (r, place) -> nameOf(r) + place }
            .sortedByDescending { (r, _) -> hits(nameOf(r)!!) }
        for ((r, place) in found) r.needs = SettingsNest.needs(place, r, all.filter { it.second == place }.map { it.first })
        return found
    }
    fun pathOf(place: String): String { val p = SettingsPages.pageOf(place); return if (p.name == place) Lang.tr(place) else Lang.tr(p.name) + "  ›  " + Lang.tr(place) }

    // Catalog choices made here are applied when the screen closes.
    DisposableEffect(Unit) { onDispose { app.scope.launch(Dispatchers.IO) { runCatching { app.catalogs.refresh() } } } }
    /** Out of the settings, to where they were opened from: the group's line, else the page in the list. */
    fun leaveRows() {
        if (query.isNotBlank()) { onRows[0] = true; query = "" }      // (The effect below puts the remote back on the page.)
        else if (group.isNotEmpty()) {
            val line = groupLine[group] ?: SettingsPages.PAGES[cat].lines.indexOfFirst { it is SettingsPages.Group && it.name == group }
            swap(line); group = ""; picked.intValue = line
        } else { onRows[0] = false; runCatching { pageFocus[cat].requestFocus() } }
    }
    // Opened from Live TV: Back out of it returns there (this time only).
    val fromLive = remember { (SettingsAsk.back == "live").also { SettingsAsk.back = "" } }
    val close = {
        onClose()
        if (fromLive) runCatching { ctx.startActivity(com.glasslauncher.tv.live.HomeApps.liveIntent(ctx, -1, false)) }
        Unit
    }
    BackHandler { if (inChoices) ask.go(picked.intValue) else if (inRows || query.isNotBlank()) leaveRows() else close() }
    var searched by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query.isNotBlank()) { searched = true; kotlinx.coroutines.delay(200); picked.intValue = 0; swap() }
        else if (searched) {
            searched = false
            delay150()
            picked.intValue = 0
            if (group.isNotEmpty()) swap() else { onRows[0] = false; runCatching { pageFocus[cat].requestFocus() } }
        }
    }
    LaunchedEffect(Unit) { delay150(); if (query.isBlank()) { if (group.isNotEmpty()) swap() else runCatching { pageFocus[cat].requestFocus() } }; ready = true }

    val th = LocalTheme.current
    ThemePage(Modifier.focusProperties { canFocus = !gallery }) {
        Text("Settings", color = th.ink, fontSize = (28 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = (EDGE * s).dp, top = (24 * s).dp))
        var searchOn by remember { mutableStateOf(false) }
        Row(Modifier.align(Alignment.TopEnd).padding(end = (EDGE * s).dp, top = (28 * s).dp).widthIn(min = (180 * s).dp, max = (300 * s).dp).height((32 * s).dp)
            .focusRequester(searchFocus).focusProperties { down = pageFocus[cat]; left = pageFocus[cat] }
            .onFocusChanged { searchOn = it.isFocused; if (it.isFocused) onRows[0] = false }
            .clip(Ds.Pill).background(if (searchOn) th.sel else th.surface)
            .tvPress(onClick = { dialog = TextEntry("Search settings", query, "A setting's name, or what it does", action = "Search") { onRows[0] = it.isNotBlank(); query = it.trim() } })
            .padding(horizontal = (14 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            val ink = if (searchOn) th.selInk else Text2
            PageIcon("M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM15.5 15.5L20 20", ink, s * 0.85f)
            Spacer(Modifier.width((8 * s).dp))
            Text(query.ifBlank { "Search all settings" }, color = ink, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Made anew for a search and after it: its results are another tree, and the panels kept the wrong places.
        androidx.compose.runtime.key(query.isBlank()) {
        Row(Modifier.fillMaxSize().padding(start = (28 * s).dp, end = (EDGE * s).dp, top = (86 * s).dp, bottom = (24 * s).dp)) {
            Column(Modifier.width((188 * s).dp)) {
                SettingsPages.PAGES.forEachIndexed { i, p ->
                    var f by remember { mutableStateOf(false) }
                    val on = cat == i && query.isBlank()
                    val ink = if (f) th.selInk else if (on) th.ink else th.ink.copy(alpha = 0.78f)
                    Row(Modifier.fillMaxWidth().height((49 * s).dp).padding(bottom = (3 * s).dp)
                        .focusRequester(pageFocus[i]).focusProperties { if (i == 0) up = searchFocus; right = FocusRequester.Cancel }
                        .onFocusChanged { f = it.isFocused; if (it.isFocused && onRows[0] && !Mouse.here.value) scope.launch { swap(picked.intValue) } else if (it.isFocused && ready) { onRows[0] = false; if (cat != i) { group = ""; picked.intValue = 0; cat = i }; query = "" } }
                        .clip(RoundedCornerShape((12 * s).dp)).background(if (f) th.sel else if (on) th.surfaceHi else Color.Transparent)
                        .tvPress(onKey = { ev ->
                            (ev.key == Key.DirectionRight).also { if (it && ev.type == KeyEventType.KeyDown) { shownCat = cat; swap(picked.intValue) } }
                        }, onClick = { shownCat = cat; swap(picked.intValue) })
                        .padding(horizontal = (12 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                        PageIcon(p.icon, ink, s)
                        Spacer(Modifier.width((9 * s).dp))
                        // (Large text, or a long name in another language: on two lines, never cut.)
                        Text(p.name, color = ink, fontSize = (13.5f * s).sp, lineHeight = (15.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.width((18 * s).dp))
            val page = SettingsPages.PAGES[shownCat]
            val open = if (group.isEmpty()) null else SettingsPages.group(group)
            val hits = if (query.isNotBlank()) found(query) else null
            val rows = hits?.map { it.first } ?: if (open != null) groupRows(open) else pageRows(page)
            val showing = if (hits != null) "?$query" else group.ifEmpty { page.name }
            // Each place from its top, not where the last one was scrolled to.
            val list = remember(showing) { androidx.compose.foundation.lazy.LazyListState() }
            Box(Modifier.width((371 * s).dp).fillMaxHeight().onFocusChanged { inRows = it.hasFocus; if (it.hasFocus) onRows[0] = true }
                .focusProperties { exit = { dir -> if (dir == androidx.compose.ui.focus.FocusDirection.Exit || dir == androidx.compose.ui.focus.FocusDirection.Enter) FocusRequester.Default else FocusRequester.Cancel } }
                .focusGroup()
                .onKeyEvent { ev ->
                    // (Only what the row itself didn't take: a number being changed keeps its ◀ ▶.)
                    val left = ev.key == Key.DirectionLeft; val right = ev.key == Key.DirectionRight
                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                        val row = rows.getOrNull(picked.intValue)
                        if (left) leaveRows()
                        else if (right && row is Adjust && row.options != null) runCatching { choices.requestFocus() }
                        else if (right && row is Open) openGroup(row.group.name)
                    }
                    left || right
                }) {
                Box(Modifier.size(1.dp).focusRequester(hold).focusProperties { canFocus = holding }.onFocusChanged { if (!it.isFocused) holding = false }.focusable())
                if (hits != null && hits.isEmpty()) {
                    // Nothing here to select: the remote goes back to the words, OK corrects them.
                    LaunchedEffect(query) { kotlinx.coroutines.delay(320); runCatching { searchFocus.requestFocus() } }
                    Text("No setting matches.", color = Text2, fontSize = (12.5f * s).sp, modifier = Modifier.padding((15 * s).dp))
                }
                else SettingsRows(rows, if (hits != null) Lang.tr("Results for “%s”").replace("%s", query) else open?.name.orEmpty(), open != null && hits == null, s, app, fill = open == null && hits == null,
                    list, picked, ask, onApp = { e -> appMenu(app, e, ctx, scope) { dialog = it } }, onOpen = { query = ""; openGroup(it.name) }, onChoices = { runCatching { choices.requestFocus() } },
                    modifier = Modifier.paneEnter(showing), held = inChoices)
            }
            Spacer(Modifier.width((20 * s).dp))
            Box(Modifier.weight(1f).fillMaxHeight().onFocusChanged { inChoices = it.hasFocus }.focusProperties { exit = { dir ->
                if (dir == androidx.compose.ui.focus.FocusDirection.Exit || dir == androidx.compose.ui.focus.FocusDirection.Enter) FocusRequester.Default else FocusRequester.Cancel } }.focusGroup()) {
                SettingBeside(rows, picked, hits, ::pathOf, if (open != null) open.preview else page.preview, s, app, live, choices, { ask.go(picked.intValue) },
                    if (hits != null) null else when (group) { SettingsPages.PHONE -> ({ PhonePane(app, s, short = true) }); "Updates and about" -> ({ ProjectCode(s) }); else -> null })
            }
        }
        }
    }
    DialogHost(dialog) { dialog = null }
    val plain = LocalReduceMotion.current
    Presence(if (gallery) true else null, if (plain) Motion.PLAIN_MS else 300, if (plain) Motion.PLAIN_MS else 200, Modifier.fillMaxSize(), transform = { k, _ -> alpha = k }) {
        PresetsPage(app, s, onHome = { gallery = false; onClose() }) { gallery = false; scope.launch { delay150(); ask.go(picked.intValue) } }
    }
    if (phoneDialog) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { phoneDialog = false }) {
            Box(
                Modifier.width((520 * s).dp).height((380 * s).dp).clip(RoundedCornerShape((18 * s).dp))
                    .sheetGlass().padding((18 * s).dp)
                    .focusable(),
            ) { PhonePane(app, s) }
        }
    }
}

private suspend fun delay150() = kotlinx.coroutines.delay(150)

private fun appMenu(app: GlassApp, e: AppEntry, ctx: Context, scope: kotlinx.coroutines.CoroutineScope, show: (DialogState) -> Unit) {
    val hidden = e.pkg in app.settings.hiddenApps
    val opts = mutableListOf<Pair<String, () -> Unit>>()
    opts += "Open app" to { com.glasslauncher.tv.ui.AppLock.open(app, ctx, e) }
    opts += (if (hidden) "Show in dock" else "Hide from dock") to { app.apps.toggleHidden(e.pkg) }
    opts += "Icon from a link" to {
        show(TextEntry("Icon link for ${e.label}", "", "https://…/icon.png") { u ->
            scope.launch(Dispatchers.IO) { toast(ctx, runCatching { app.icons.setFromUrl(e.pkg, u.trim()); "Icon updated" }.getOrElse { it.message ?: "Failed" }) }
        })
    }
    opts += "Icon from my phone (Manage from phone)" to { toast(ctx, "Open Settings › Remote and devices › Phone remote, scan the QR code, then Your TV › Apps on Home and pick ${e.label}") }
    if (app.icons.has(e.pkg)) opts += "Reset to the original icon" to { app.icons.reset(e.pkg) }
    show(MenuDialog(e.label, opts, card = true, head = { AppHead(app, e) }))
}

/** The panel beside the settings: only it is drawn again as the selection moves. */
@Composable
private fun SettingBeside(rows: List<SRow>, picked: androidx.compose.runtime.IntState, hits: List<Pair<SRow, String>>?, pathOf: (String) -> String, preview: SettingsPages.Preview, s: Float, app: GlassApp,
    live: List<com.glasslauncher.tv.live.LiveRow>?, choices: FocusRequester, onLeave: () -> Unit, foot: (@Composable () -> Unit)?) {
    val i = picked.intValue
    SettingDetail(rows.getOrNull(i), hits?.getOrNull(i)?.second?.let(pathOf).orEmpty(), hits?.getOrNull(i)?.second?.let { SettingsPages.group(it)?.preview ?: SettingsPages.pageOf(it).preview } ?: preview, s, app, live, choices, onLeave, foot)
}

@Composable
private fun PhonePane(app: GlassApp, s: Float, short: Boolean = false) {
    var url by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val remote = app.settings.phoneRemote
    // Keyed on the switch: turned on or off with this page open, the one page server gives way to the other.
    DisposableEffect(remote) {
        // Phone remote on: the page that's always running, at its fixed address.
        if (remote) {
            val job = app.scope.launch(Dispatchers.IO) {
                val u = com.glasslauncher.tv.net.PhoneRemote.start(app)
                val bmp = u?.let { Net.qr(it, 480).asImageBitmap() }
                kotlinx.coroutines.withContext(Dispatchers.Main) { if (u != null) { url = u; qr = bmp } else failed = true }
            }
            return@DisposableEffect onDispose { job.cancel() }
        }
        val token = Net.token()
        val server = PhoneServer(app, token)
        val job = app.scope.launch(Dispatchers.IO) {
            val port = server.start()
            val ip = Net.localIp()
            if (port != null && ip != null) {
                val u = "http://$ip:$port/?t=$token"
                val bmp = Net.qr(u, 480).asImageBitmap()
                kotlinx.coroutines.withContext(Dispatchers.Main) { url = u; qr = bmp }
            } else kotlinx.coroutines.withContext(Dispatchers.Main) { failed = true }
        }
        onDispose { job.cancel(); runCatching { server.stop() } }     // at once: the port is free for Phone remote
    }
    Column(Modifier.fillMaxSize().padding(start = (if (short) 0f else 6 * s).dp)) {
        if (!short) Text(
            "Scan the code with your phone (same Wi-Fi): a remote, typing and Live TV search from your phone, open and reorder apps, add-ons, app icons, tokens with a real keyboard, and backups.",
            color = LocalTheme.current.ink.copy(alpha = 0.7f), fontSize = (12.5f * s).sp,
        )
        if (!short) Spacer(Modifier.height((14 * s).dp))
        val code = qr
        if (code != null) {
            Image(code, "QR code", Modifier.size((190 * s).dp).clip(RoundedCornerShape((14 * s).dp)))
            Spacer(Modifier.height((8 * s).dp))
            Text(url ?: "", color = LocalTheme.current.ink.copy(alpha = 0.6f), fontSize = (11 * s).sp)
        } else if (failed) {
            Text("The TV is not on a network, so the phone page can't start.", color = Color(0xFFFF8F9B), fontSize = (13 * s).sp)
        }
        Spacer(Modifier.height((10 * s).dp))
        Text(if (remote) "Phone remote is on: this page keeps running at this address." else "The page stops when you leave this screen. For a remote that always works, turn on Phone remote.",
            color = LocalTheme.current.ink.copy(alpha = 0.45f), fontSize = (11 * s).sp)
    }
}


/** Version, updates from GitHub, credits and the last crash (if any). */
@Composable
private fun aboutRows(app: GlassApp): List<SRow> {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rel by app.updater.available.collectAsState()
    val status by app.updater.status.collectAsState()
    var crash by remember { mutableStateOf(java.io.File(ctx.filesDir, "last-crash.txt").takeIf { it.exists() }?.readText()?.lineSequence()?.take(2)?.joinToString(" · ").orEmpty()) }
    return buildList {
        add(Note("Glassio Yahsun ${app.updater.current}"))
        if (rel != null) {
            add(Act("Install update ${rel!!.version}", if (status.isNotBlank()) status else "Downloads from GitHub and restarts Glass", "Install") { app.updater.install() })
            rel!!.notes.lineSequence().map { it.trim().removePrefix("-").removePrefix("*").trim() }.filter { it.isNotBlank() && !it.startsWith("#") }
                .take(6).forEach { add(Note("• $it")) }
        } else add(Act("Check for updates", if (status.isNotBlank()) status else "Looks at the latest release on GitHub", "Check") {
            scope.launch(Dispatchers.IO) { toast(ctx, app.updater.check()) }
        })
        add(Note("A pill appears next to the clock when a new version is out."))
        add(Note("Glassio Yahsun by GizmoH2o, based on Glassio by Mohammad (mrh12) · Fonts: Inter (SIL OFL) · Weather: Open-Meteo · This product uses the TMDB API but is not endorsed or certified by TMDB."))
        if (crash.isNotBlank()) add(Act("Last crash", crash.take(120), "Clear") { java.io.File(ctx.filesDir, "last-crash.txt").delete(); crash = ""; toast(ctx, "Cleared") })
    }
}

/** The project's page as a code. */
@Composable
private fun ProjectCode(s: Float) {
    val qr = remember { com.glasslauncher.tv.net.Net.qr(com.glasslauncher.tv.data.Updater.REPO_URL, 420).asImageBitmap() }
    Column {
        Image(qr, "GitHub", Modifier.size((130 * s).dp).clip(RoundedCornerShape((12 * s).dp)))
        Spacer(Modifier.height((7 * s).dp))
        RawText("github.com/" + com.glasslauncher.tv.data.Updater.REPO, color = LocalTheme.current.ink.copy(alpha = 0.75f), fontSize = (10.5f * s).sp)
        Text("Scan with your phone", color = LocalTheme.current.ink.copy(alpha = 0.5f), fontSize = (10.5f * s).sp)
    }
}

private fun videoName(u: String): String = runCatching {
    java.net.URLDecoder.decode(u.substringBefore('?').trimEnd('/').substringAfterLast('/'), "UTF-8").substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
}.getOrNull().orEmpty().ifBlank { "Video link" }

/** Whether Live TV is in Glassio's design (read once from Live TV's file; a state, so the switch shows a change at once). */
private object LiveLook { val on = androidx.compose.runtime.mutableStateOf<Boolean?>(null) }

/** Words to open Settings searched for (Search's "Settings for …"), taken once. */
object SettingsAsk {
    @Volatile var query = ""
    /** Where Settings was last (SettingsPages.STOPS): opened without a place asked for, it opens there. */
    @Volatile var lastCat = 0
    /** "live": opened from Live TV, Back out of Settings goes back to it. */
    @Volatile var back = ""
    fun take(): String = query.also { query = "" }
}
