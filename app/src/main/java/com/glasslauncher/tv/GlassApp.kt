package com.glasslauncher.tv

import android.app.Application
import com.glasslauncher.tv.data.AppRepository
import com.glasslauncher.tv.data.CatalogRepository
import com.glasslauncher.tv.data.Http
import com.glasslauncher.tv.data.IconPacks
import com.glasslauncher.tv.data.IconStore
import com.glasslauncher.tv.data.Settings
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GlassApp : Application(), coil3.SingletonImageLoader.Factory {
    /** Bigger caches than Coil's defaults: backdrops and logos come back instantly when you browse back. */
    override fun newImageLoader(context: coil3.PlatformContext): coil3.ImageLoader =
        coil3.ImageLoader.Builder(context)
            // Thumbnails of your videos (backgrounds folder, screensaver).
            .components {
                add(coil3.video.VideoFrameDecoder.Factory())
                // More downloads at once from one picture site (OkHttp allows 5): logos no longer wait behind backdrops.
                // Glassio's name to the picture hosts: Wikimedia (most public channel logos) refuses OkHttp's own (403).
                // (One components block: a second one takes the first one's place.)
                add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = {
                    okhttp3.OkHttpClient.Builder().dispatcher(okhttp3.Dispatcher().apply { maxRequests = 32; maxRequestsPerHost = 12 })
                        .addInterceptor { chain ->
                            chain.proceed(chain.request().newBuilder()
                                .header("User-Agent", com.glasslauncher.tv.live.LiveHome.userAgent()).build())
                        }
                        .build()
                }))
            }
            // Pictures decoded two at a time: decoding on every core at once (the titles around, their glass copies,
            // the logos, the Library) took the whole processor for seconds after start-up, and the home screen
            // stuttered meanwhile. The one on screen still comes first (the others wait behind it).
            .decoderCoroutineContext(kotlinx.coroutines.Dispatchers.Default.limitedParallelism(2))
            // A fixed size by memory tier: a percentage of the (large) heap gave Coil over 100 MB on 2 GB TVs,
            // and Android then closed Glassio while you browsed.
            .memoryCache { coil3.memory.MemoryCache.Builder().maxSizeBytes(when (if (::settings.isInitialized) settings.memTier else 1) { 0 -> 40L; 2 -> 120L; else -> 72L } * 1024 * 1024).build() }
            .diskCache {
                coil3.disk.DiskCache.Builder()
                    .directory(java.io.File(cacheDir, "images").absolutePath.let { okio.Path.Companion.run { it.toPath() } })
                    .maxSizeBytes(com.glasslauncher.tv.data.Storage.pictureCacheLimit(java.io.File(cacheDir, "images"), settings.cacheMb.toLong() * 1024 * 1024))
                    .build()
            }
            .build()

    /**
     * The TV is short of memory: drop pictures that can be made again, so Android doesn't have to close Glassio
     * (coming back to a closed launcher rebuilds the whole page).
     * Only when memory is really short: "UI hidden" (level 20) just means another app is in front, and clearing
     * everything then made every return to the home screen decode its pictures again.
     */
    /** Activities of Glassio on screen; when 0 another app is in front. */
    @Volatile private var shown = 0
    /** When the TV last turned its screen off (the lights then follow "When the TV turns off", not "When you leave"). */
    @Volatile private var screenOffAt = -60_000L
    @Volatile private var hiddenAt = 0L
    private val smallTv by lazy {
        val mi = android.app.ActivityManager.MemoryInfo().also { (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }
        mi.totalMem < 3L * 1024 * 1024 * 1024
    }
    private fun releasePictures(why: String) {
        com.glasslauncher.tv.data.Glog.w("Freeing picture caches ($why)")
        runCatching { coil3.SingletonImageLoader.get(this).memoryCache?.clear() }
        com.glasslauncher.tv.ui.GlassCache.trim()
        com.glasslauncher.tv.ui.trimPageCaches()
        releaseIcons()
    }

    /** The apps' icons are out of memory while another app is in front; made again shortly after coming back. */
    @Volatile private var iconsOut = false
    private fun releaseIcons() {
        if (shown > 0 || !::apps.isInitialized) return
        iconsOut = true
        apps.release()
    }
    private fun iconsBack() {
        if (!iconsOut) return
        iconsOut = false
        scope.launch {
            kotlinx.coroutines.delay(1_000)       // the page first
            for (e in apps.apps.value) { if (iconsOut) break; runCatching { apps.artwork(e) } }
        }
    }

    /**
     * Another app, or Live TV, in front. Glassio's home-key service keeps it running, so Android never asks it for
     * memory the way it asks a closed app, nor tells it that it's hidden (it holds that back while the service counts):
     * on a small TV (2 GB) its pictures stayed while you watched, and the TV swapped and stuttered. There they go after
     * a minute away (a quick trip out and back keeps them).
     */
    private fun leftHome() {
        if (settings.memTier != 0 && !smallTv) return
        val at = android.os.SystemClock.elapsedRealtime()
        hiddenAt = at
        scope.launch {
            kotlinx.coroutines.delay(60_000)
            if (shown == 0 && hiddenAt == at) releasePictures("in the background")
        }
    }

    /** The TV's own language changed: "auto" follows it, Live TV's texts on Home and in Settings too. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::settings.isInitialized) com.glasslauncher.tv.ui.Lang.follow(this)      // (Home's process)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!::settings.isInitialized) return     // Live TV's processes keep no Glassio pictures
        @Suppress("DEPRECATION") when {
            // In the background and Android is looking for memory: everything that can be made again goes.
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> {
                com.glasslauncher.tv.data.Glog.w("Low memory in the background (level $level): clearing picture caches")
                runCatching { coil3.SingletonImageLoader.get(this).memoryCache?.clear() }
                com.glasslauncher.tv.ui.GlassCache.trim()
                com.glasslauncher.tv.ui.trimPageCaches()
                releaseIcons()
            }
            // Another app in front: its own screens closing say so (leftHome), this doesn't always come.
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {}
            // In front and memory is getting short (older Android): half the decoded pictures, the screen stays.
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                com.glasslauncher.tv.data.Glog.w("Low memory (level $level): halving the picture cache")
                runCatching { coil3.SingletonImageLoader.get(this).memoryCache?.let { it.trimToSize(it.maxSize / 2) } }
                // Critical: a trailer playing ends (its web view is about 200 MB), before Android closes Glassio itself.
                if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (com.glasslauncher.tv.ui.TrailerMemory.endAll()) com.glasslauncher.tv.data.Glog.w("Memory critical: trailer stopped")
                }
            }
        }
    }

    /** Bumped when Home is pressed while Glass is already in front: the carousel goes back to its start. */
    val homeRev = androidx.compose.runtime.mutableIntStateOf(0)
    /** Bumped by the shuffle button: the carousel's catalog titles in a new random order. */
    val shuffleRev = androidx.compose.runtime.mutableIntStateOf(0)
    /** Last Left/Right in the carousel: while browsing, slides switch at once and fades are short. */
    @Volatile var navAt = 0L
    fun browsing() = System.currentTimeMillis() - navAt < 1200

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: Settings; private set
    lateinit var http: Http; private set
    lateinit var icons: IconStore; private set
    lateinit var packs: IconPacks; private set
    lateinit var apps: AppRepository; private set
    /** Bumped on user input (throttled) so the clock / settings button can auto-hide. */
    val interaction = mutableLongStateOf(0L)
    /** Set by `am start ... --ez open_folder true`: opens the Apps folder (testing without the remote). */
    val requestFolder = androidx.compose.runtime.mutableStateOf(false)
    /** A remote button set to the Apps folder, pressed on the home screen: opens it, or closes it when open. */
    val folderToggle = androidx.compose.runtime.mutableIntStateOf(0)
    /** Set by `am start ... --ei open_settings <tab>`: opens Settings on that tab. */
    val requestSettings = androidx.compose.runtime.mutableIntStateOf(-1)
    /** "live": Back from the title asked for goes back to Live TV. */
    @Volatile var requestTitleBack = ""
    /** A title to open on Home (OK on the Posters screensaver): its More info page, then cleared. */
    val requestTitle = androidx.compose.runtime.mutableStateOf<com.glasslauncher.tv.data.HeroItem?>(null)
    /** Words to look for in Search (on Titles): Live TV's More info on a programme with no title page of its own. */
    val requestSearch = androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Bumped by the remote's microphone: Search opens, listening. */
    val requestVoice = androidx.compose.runtime.mutableIntStateOf(0)
    /** When a remote key was last pressed in Glassio (uptime ms): the big picture doesn't move on under a press. */
    @Volatile var lastKeyAt = 0L
    /** The filter [requestSearch] opens Search on ("titles" from More info, "all" from Live TV's microphone). */
    @Volatile var requestSearchFilter = "titles"
    /** The home screen (its activity's identity hash) [requestSearch] is for; 0: whichever ([AskFor.takes]). */
    @Volatile var requestSearchFor = 0
    /** Where Back from the Search [requestSearch] opens goes: "live" (Live TV, which opened it), "" (Home, as usual). */
    @Volatile var requestSearchBack = ""
    /** The home screen last in front (its activity's identity hash; 0: none yet): requests no launch named go to it. */
    @Volatile var frontHome = 0
    /** Bumped with every request, so asking for the same tab twice (or while the screen was asleep) still works. */
    val requestSettingsRev = androidx.compose.runtime.mutableIntStateOf(0)
    fun touch() {
        val n = System.currentTimeMillis()
        if (n - interaction.longValue > 400) interaction.longValue = n
    }
    lateinit var catalogs: CatalogRepository; private set
    lateinit var cw: com.glasslauncher.tv.data.ContinueWatching; private set
    lateinit var weather: com.glasslauncher.tv.data.Weather; private set
    lateinit var updater: com.glasslauncher.tv.data.Updater; private set
    lateinit var library: com.glasslauncher.tv.data.Library; private set
    /** What's played on demand, to Continue Watching and the accounts. */
    val vodSync by lazy { com.glasslauncher.tv.data.VodSync(this) }
    /** The home screen's library rows: Airing this week, Movies, Series, and Continue Watching's new episodes. */
    lateinit var shelf: com.glasslauncher.tv.data.HomeShelf; private set
    lateinit var recs: com.glasslauncher.tv.data.Recs
    lateinit var profiles: com.glasslauncher.tv.data.HomeProfiles; private set
    lateinit var sync: com.glasslauncher.tv.data.Sync; private set

    companion object {
        @Volatile private var self: GlassApp? = null
        /** The home screen's process: its app; null in the others. */
        fun of(): GlassApp? = self
    }

    override fun onCreate() {
        super.onCreate()
        // The safety net's own process needs nothing of Glassio's; and the home screen's crashes are looked at before anything can crash.
        if (getProcessName() == "$packageName:rescue") return
        val homeProcess = getProcessName() == packageName
        if (homeProcess) com.glasslauncher.tv.data.StartLog.mark("app")
        if (homeProcess) HomeRescue.look(this, crashing = false)
        // (From upstream Glassio 5.2.4.) Glassio's font read at once, off the main thread, into Compose's shared cache:
        // read the first time a screen drew with it, it held the main thread for seconds at the start on a slow TV.
        if (homeProcess) scope.launch(Dispatchers.IO) {
            runCatching { androidx.compose.ui.text.font.createFontFamilyResolver(this@GlassApp).preload(com.glasslauncher.tv.ui.Inter) }
                .onFailure { com.glasslauncher.tv.data.Glog.w("Fonts read ahead", it) }
        }
        // Online or not, watched once for the whole app (the No connection banner); Back online said as a notice.
        com.glasslauncher.tv.data.Online.watch(this) { on ->
            if (on && ::weather.isInitialized) weather.wake()
            if (on && settings.offlineBanner && com.glasslauncher.tv.ui.Notice.front) com.glasslauncher.tv.ui.Notice.show(com.glasslauncher.tv.ui.Lang.tr("Back online"))
        }
        // A launcher must never vanish silently: keep the last crash for Settings → About.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                java.io.File(filesDir, "last-crash.txt").writeText(
                    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()) + "\n" + e.stackTraceToString().take(4000))
            }
            if (homeProcess) HomeRescue.look(this, crashing = true)
            previous?.uncaughtException(t, e)
        }
        com.glasslauncher.tv.live.LiveHome.init(this)
        // Live TV (:live) and its recordings (:rec) run in their own processes: none of the home screen's work there.
        if (getProcessName() != packageName) return
        self = this
        settings = Settings(this)
        settings.writeDialogFile()
        settings.migrateThemeEverywhere(); settings.migrateHomeOrder()
        settings.migrateTopBar()
        settings.writeThemeFile()
        profiles = com.glasslauncher.tv.data.HomeProfiles(this, settings)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: android.app.Activity) { if (shown++ == 0) { com.glasslauncher.tv.data.HueSync.resume(); iconsBack() } }
            override fun onActivityStopped(a: android.app.Activity) {
                shown = (shown - 1).coerceAtLeast(0)
                if (shown == 0) leftHome()
                // Glassio left for an app or a film: the Hue lights go back as they were (or as chosen).
                if (shown == 0 && android.os.SystemClock.uptimeMillis() - screenOffAt > 5000) com.glasslauncher.tv.data.HueSync.leave(settings, settings.hueLeave)
            }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
        com.glasslauncher.tv.data.I18n.lang = settings.lang
        settings.firstRun()
        com.glasslauncher.tv.data.NuvioWatch.episodeOf = { id ->
            if (this::cw.isInitialized) cw.entries.value.firstOrNull { it.imdb == id }?.let { it.season to it.episode } ?: (0 to 0) else (0 to 0)
        }
        com.glasslauncher.tv.data.NuvioWatch.start(this)
        com.glasslauncher.tv.net.NuvioControl.start(this)
        // The TV turning off: the Hue lights go back as they were (or as chosen).
        runCatching {
            val f = android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF)
            val r = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                    screenOffAt = android.os.SystemClock.uptimeMillis()
                    com.glasslauncher.tv.data.HueSync.leave(settings, settings.hueOff)
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, android.content.Context.RECEIVER_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(r, f)
        }
        // The menu's TV numbers are ready before it first opens.
        if (settings.perfMode == "auto") settings.applyMode("auto")
        com.glasslauncher.tv.ui.GlassCache.res = settings.glassRes
        http = Http(this)
        // The picture cache opened now, in the background (it reads its journal and looks over its files): the first
        // picture asked for no longer waits for that.
        if (homeProcess) Thread({ runCatching { coil3.SingletonImageLoader.get(this).diskCache?.openSnapshot("warm")?.close() }
            com.glasslauncher.tv.data.StartLog.mark("picture cache open") }, "picture-cache").apply { isDaemon = true }.start()
        icons = IconStore(this)
        packs = IconPacks(this)
        // The TV's inputs known from last time, before the dock is built (so an input's icon is there at once).
        if (settings.inputsDock) com.glasslauncher.tv.data.Inputs.load(this)
        apps = AppRepository(this, settings, packs, icons).also { it.start() }
        catalogs = CatalogRepository(this, settings, http).also { it.start(scope) }
        cw = com.glasslauncher.tv.data.ContinueWatching(this, settings, http, scope).also { it.start() }
        weather = com.glasslauncher.tv.data.Weather(settings, http, scope).also { it.start() }
        library = com.glasslauncher.tv.data.Library(this, settings, http, cw.trakt, scope, cw.simkl, cw.jellyfin)
        catalogs.jellyfin = cw.jellyfin
        com.glasslauncher.tv.data.NuvioLaunch.cw = cw
        catalogs.account = { library.nuvio.addons() }
        catalogs.stremioAccount = { library.stremio.addons() }
        cw.nuvio = library.nuvio
        cw.stremio = library.stremio
        cw.vod = vodSync
        library.onNuvioConnected = { cw.syncNuvioNow() }
        library.onStremioConnected = { cw.syncStremioNow() }
        shelf = com.glasslauncher.tv.data.HomeShelf(settings, http, library, cw, scope).also { it.start() }
        sync = com.glasslauncher.tv.data.Sync(this, settings, library, cw, scope).also { it.start() }
        com.glasslauncher.tv.net.NotifyServer.start(this)
        com.glasslauncher.tv.net.HaWatch.start(this)
        // Music: follows what any music app plays (its listener is switched on when Music is turned on).
        if (settings.musicOn) Thread { runCatching { com.glasslauncher.tv.data.NowPlaying.grant(this); com.glasslauncher.tv.data.NowPlaying.start(this) } }.apply { isDaemon = true }.start()
        // Other video apps in Continue Watching: what they play is followed.
        com.glasslauncher.tv.data.AppsWatching.start(this)
        // The TV's inputs (HDMI, CEC devices): read now and every few minutes.
        scope.launch {
            while (true) {
                if (settings.inputsDock) {
                    val before = com.glasslauncher.tv.data.Inputs.list.value
                    val now = runCatching { com.glasslauncher.tv.data.Inputs.refresh(this@GlassApp) }.getOrDefault(before)
                    if (now != before && settings.inputsDock) apps.reload()
                }
                val woke = kotlinx.coroutines.withTimeoutOrNull(if (com.glasslauncher.tv.data.Inputs.list.value.isEmpty()) 20_000L else 180_000L) { com.glasslauncher.tv.data.Inputs.changed.receive() }
                if (woke != null) kotlinx.coroutines.delay(4_000)     // it takes a moment to say its name
            }
        }
        updater = com.glasslauncher.tv.data.Updater(this, scope).also { it.start() }
        com.glasslauncher.tv.ui.Lang.load(this)
        com.glasslauncher.tv.live.LiveHome.setReduceMotion(this, settings.reduceMotion)
        com.glasslauncher.tv.ui.ScrollText.on.value = settings.scrollText
        com.glasslauncher.tv.live.LiveHome.setScrollText(this, settings.scrollText)
        com.glasslauncher.tv.live.LiveHome.setMotion(this, settings.primeMotion, settings.appleMotion)
        recs = com.glasslauncher.tv.data.Recs(settings, http).also { r -> r.start(scope) { library.nuvio.connected || library.stremio.connected } }
        // If Glass was closed while the TV screensaver was being started, put the screen timeout back.
        Thread { com.glasslauncher.tv.saver.SystemDream.restoreIfPending(this) }.apply { isDaemon = true }.start()
        icons.importDropFolder(apps.apps.value.map { it.pkg })
        com.glasslauncher.tv.net.PhoneRemote.apply(this)     // the phone remote, when it's on
        Thread({ com.glasslauncher.tv.data.LanSync.apply(this) }, "sync-start").apply { isDaemon = true; start() }     // Sync with other TVs, when it's on
        ensureHomeService()
        if (homeProcess) watchHomeService()
        if (homeProcess) followTheDay()
        if (homeProcess) com.glasslauncher.tv.live.AlertBridge.start(this)
        if (homeProcess) compileAfterUpdate()
        HomeRescue.started(this)
        com.glasslauncher.tv.ui.TrailerGuard.started(this)
        // TCL: a restart (Open Glassio when the TV starts) and Live TV's alarms reach Glassio only once it may auto-start.
        if (BootReceiver.TCL && (settings.bootGlassio || com.glasslauncher.tv.live.LiveHome.ready(this)))
            Thread({ runCatching { Thread.sleep(15_000); BootReceiver.allowAutoStart(this) } }, "tcl-autostart").apply { isDaemon = true }.start()
        // Decode dock artwork once, off the main thread, so the first frames are instant.
        scope.launch { apps.apps.value.forEach { runCatching { apps.artwork(it) } } }
        if (homeProcess) com.glasslauncher.tv.data.StartLog.mark("app ready")
    }

    /**
     * Light and dark by themselves (Settings › Look & motion): once a minute, the light look by day and your own at
     * night, from the sun where the weather's city is (hours 7 to 19 until it's known) or from the hours set.
     */
    private fun followTheDay() {
        scope.launch {
            while (true) {
                val st = settings
                if (st.autoLook != "off") {
                    val z = java.time.ZonedDateTime.now()
                    val now = z.hour * 60 + z.minute
                    val off = z.offset.totalSeconds / 60
                    val sun = if (st.autoLook == "sun") weather.coords?.let { (lat, lon) ->
                        com.glasslauncher.tv.data.AutoLook.sunTimesUtc(lat, lon, z.year, z.monthValue, z.dayOfMonth)
                    }?.let { (r, s) -> ((r + off) % 1440 + 1440) % 1440 to ((s + off) % 1440 + 1440) % 1440 } else null
                    val (light, dark) = sun ?: if (st.autoLook == "hours") st.autoLightFrom to st.autoDarkFrom else 7 * 60 to 19 * 60
                    val want = com.glasslauncher.tv.data.AutoLook.wanted(com.glasslauncher.tv.data.AutoLook.isDay(now, light, dark), st.autoLookDark)
                    if (st.theme != want) kotlinx.coroutines.withContext(Dispatchers.Main) { st.applyThemeAuto(want) }
                }
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    val t = java.time.LocalTime.now()
                    com.glasslauncher.tv.ui.Presets.follow(this@GlassApp, st, t.hour * 60 + t.minute)
                }
                kotlinx.coroutines.delay(60_000)
            }
        }
    }

    /**
     * The first start of a new version: Glassio asks the TV (its TV access) to compile it with its profile, a few minutes
     * in. Android does it by itself only when the TV is idle, sometimes days later, and until then the home screen runs
     * interpreted (on the TCL: 13-18% of Home's frames late at a fresh start, 9% compiled). Once per version.
     */
    private fun compileAfterUpdate() {
        val v = runCatching { packageManager.getPackageInfo(packageName, 0).longVersionCode }.getOrDefault(0L)
        val sp = getSharedPreferences("glass_compile", 0)
        if (v == 0L || sp.getLong("done", 0L) == v) return
        scope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(150_000)     // after the start's own work, not against it
            val r = com.glasslauncher.tv.data.LocalShell.run(this@GlassApp, "cmd package compile -m speed-profile -f $packageName")
            com.glasslauncher.tv.data.Glog.i("Compile after update: " + (r.getOrNull()?.trim()?.take(80) ?: r.exceptionOrNull()?.message))
            if (r.getOrNull()?.contains("Success") == true) sp.edit().putLong("done", v).apply()
        }
    }

    /** Glassio was stopped (by Android's settings, an installer) or updated in the last minute. */
    private fun justStopped(): Boolean = runCatching {
        val now = System.currentTimeMillis()
        val updated = packageManager.getPackageInfo(packageName, 0).lastUpdateTime
        if (now - updated in 0..HomeServiceSetting.SUSPECT_MS) return@runCatching true
        if (android.os.Build.VERSION.SDK_INT < 30) return@runCatching false
        getSystemService(android.app.ActivityManager::class.java).getHistoricalProcessExitReasons(packageName, 0, 5).any {
            it.processName == packageName && now - it.timestamp in 0..HomeServiceSetting.SUSPECT_MS && it.reason == android.app.ApplicationExitInfo.REASON_USER_REQUESTED
        }
    }.getOrDefault(false)

    /**
     * The Home-button service, looked after for the first minute: put back when Android takes it off the list again
     * (after an update, seconds after Glassio's own start), and switched off and on when it's on but not connected, or
     * when Glassio was stopped or updated just before (HomeServiceSetting.repair). Android had kept it "crashed": Home
     * went to Google TV, or every remote press waited 500 ms for it and came through repeated.
     */
    private fun watchHomeService() {
        if (checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var changedAt = android.os.SystemClock.uptimeMillis()
        var rebinds = 0
        var off = false      // switched off by us, on again in a moment: a look that comes then (a busy start bunches them) leaves it
        val suspect = justStopped()
        val look = Runnable {
            if (off || !settings.interceptHome) return@Runnable
            val cr = contentResolver
            val key = android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            val cls = HomeKeyService::class.java.name
            val cur = runCatching { android.provider.Settings.Secure.getString(cr, key).orEmpty() }.getOrNull() ?: return@Runnable
            val now = android.os.SystemClock.uptimeMillis()
            when (HomeServiceSetting.repair(HomeServiceSetting.isListed(cur, packageName, cls), HomeKeyService.connected, suspect, now - changedAt, rebinds)) {
                HomeServiceSetting.Repair.NONE -> {}
                HomeServiceSetting.Repair.PUT_BACK -> {
                    com.glasslauncher.tv.data.Glog.i("Home-button service switched off by the TV: put back")
                    changedAt = now
                    ensureHomeService()
                }
                HomeServiceSetting.Repair.REBIND -> {
                    com.glasslauncher.tv.data.Glog.i("Home-button service on but ${if (HomeKeyService.connected) "just after a stop or an update" else "not connected"}: switching it off and on")
                    changedAt = now
                    rebinds++
                    off = true
                    runCatching { android.provider.Settings.Secure.putString(cr, key, HomeServiceSetting.without(cur, packageName, cls)) }
                    main.postDelayed({ off = false; ensureHomeService() }, 600)
                }
            }
        }
        for (at in HomeServiceSetting.LOOKS) main.postDelayed(look, at)
    }

    /**
     * Android drops a sideloaded app from the enabled accessibility services whenever it is updated.
     * With WRITE_SECURE_SETTINGS (granted once over adb) Glass puts its Home-button service back.
     */
    fun ensureHomeService() {
        if (!settings.interceptHome) return
        if (checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        runCatching {
            val me = "$packageName/${HomeKeyService::class.java.name}"
            val cr = contentResolver
            val cur = android.provider.Settings.Secure.getString(cr, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val parts = cur.split(':').filter { it.isNotBlank() }
            // The class's full name: the app's id isn't the code's package, so "<app>/.HomeKeyService" isn't it.
            val mine = parts.any { android.content.ComponentName.unflattenFromString(it)?.let { c -> c.packageName == packageName && c.className == HomeKeyService::class.java.name } == true }
            if (!mine) android.provider.Settings.Secure.putString(cr, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (parts + me).joinToString(":"))
            android.provider.Settings.Secure.putString(cr, android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, "1")
        }
    }
}
