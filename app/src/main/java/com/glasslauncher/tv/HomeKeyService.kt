package com.glasslauncher.tv

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Home button → Glassio.
 *
 * Google TV sends Home to its own launcher no matter which app is the default home. This service
 * (switched on by the user under Settings > Accessibility) receives the Home key *before* the system
 * does and consumes it, so the stock launcher never appears and there is no flash.
 * The old window-change reaction is kept only as a fallback for devices that don't deliver key events.
 */
class HomeKeyService : AccessibilityService() {
    companion object {
        /** Bound by the system now: it can open Glassio (BootReceiver leaves the restart to it). */
        @Volatile var connected = false
        /**
         * On the intent that brings Glassio forward: true when the Home button was pressed, false when Google TV's own
         * launcher was seen coming up (the fallback below, or just after the TV started). MainActivity lets only the
         * latter give way to a page that was asked for a moment before.
         */
        const val EXTRA_BY_KEY = "com.glasslauncher.tv.extra.HOME_BY_KEY"
        /** The running service (the doorbell pop-up is drawn by it). */
        @Volatile var instance: HomeKeyService? = null
        /** The app in front, as last seen. */
        @Volatile var frontPkg = ""
    }

    private var lastLaunch = 0L
    private var homeDownAt = 0L
    private var longDone = false
    /** Home went down with an alert's card up: it opens it. */
    private var alertHome = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var camera: CameraOverlay? = null
    private var multi: MultiCamOverlay? = null

    /** Multi-view: at the bottom (sliding up, on the screensaver) or in the middle; again closes it. */
    fun toggleMulti(bottom: Boolean) {
        multi?.let { if (it.showing) { it.close(); multi = null; return } }
        val app = application as GlassApp
        val cams = MultiCamOverlay.cams(app)
        if (cams.isEmpty()) { com.glasslauncher.tv.ui.toast(this, "Add a camera first: Glassio settings → Cameras"); return }
        multi = MultiCamOverlay(this, cams, bottom, app.settings.multiSec, app.settings.multiScale).also { it.show() }
    }

    /** A camera has the top right corner. */
    val cameraUp: Boolean get() = camera?.showing == true

    fun closeMulti() { multi?.close(); multi = null }
    val multiShowing get() = multi?.showing == true

    /** The corner camera from a remote button (like holding Home with "Camera"). */
    fun toggleCorner() = toggleCamera()
    /** Hold Home: what Settings → System → "Hold Home" says. */
    private val longPress = Runnable {
        longDone = true
        when ((application as? GlassApp)?.settings?.homeLong) {
            "recents" -> runCatching { startActivity(Intent(this, RecentsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "library" -> openGlass("open_library")
            "menu" -> openGlass("open_menu")
            "camera" -> toggleCamera()
        }
    }

    private fun openGlass(extra: String) = runCatching {
        // As Home (the category): started by its name alone, the home screen stays behind the app in front on some TVs.
        startActivity(Intent(this, MainActivity::class.java).putExtra(extra, true)
            .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .putExtra(EXTRA_BY_KEY, false)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    /** A doorbell pop-up (Home Assistant → [com.glasslauncher.tv.net.NotifyServer]): the corner camera with its words. */
    fun showDoorbell(cam: com.glasslauncher.tv.ui.Cam, all: List<com.glasslauncher.tv.ui.Cam>, seconds: Int, caption: Pair<String, String>?) {
        val st = (application as GlassApp).settings
        camera?.close()
        val list = listOf(cam) + all.filterNot { it.url == cam.url }
        camera = CameraOverlay(this, list, seconds, 0, st.doorbellCycleSec, st.doorbellScale, caption).also { it.show() }
        if (st.doorbellChime) Chime.play()
    }

    fun closeDoorbell() { camera?.close(); camera = null }

    private fun toggleCamera() {
        camera?.let { if (it.showing) { it.close(); camera = null; return } }
        val cams = (application as GlassApp).settings.cameras.mapNotNull { com.glasslauncher.tv.ui.Cam.parse(it) }
        if (cams.isEmpty()) { com.glasslauncher.tv.ui.toast(this, "Add a camera first: Glassio settings → Cameras"); return }
        val st = (application as GlassApp).settings
        // The camera chosen in Settings → Cameras (the first one if none is chosen or it was removed).
        val start = cams.indexOfFirst { it.url == st.cornerCamera }.coerceAtLeast(0)
        camera = CameraOverlay(this, cams, st.cameraCornerSec, start, st.cameraCycleSec, st.cameraScale).also { it.show() }
    }

    private fun enabled(): Boolean = (application as? GlassApp)?.settings?.interceptHome == true

    private fun showGlass(byKey: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastLaunch < 1000) return
        lastLaunch = now
        openHome(byKey)
        lookAgain(HomeFront.AFTER_SHOW)
    }

    private fun openHome(byKey: Boolean) = runCatching {
        // Google TV's home was put back because Glassio kept crashing: not over it again by itself.
        if (!byKey && HomeRescue.state(this).note.isNotEmpty()) return@runCatching
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .putExtra(EXTRA_BY_KEY, byKey)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }.onFailure { com.glasslauncher.tv.data.Glog.w("Opening Glassio", it) }

    // ---- The takeover made sure of: a busy TV can lose it, and Google TV's home then stayed till Glassio was opened
    // by hand. Looked at again a few times, and tried again only while Google TV's home is still what's in front.
    private val front = HomeFront()
    private val again = Runnable {
        if (com.glasslauncher.tv.ui.Notice.front) { front.clear(); return@Runnable }
        val waking = screenOnAt > 0 && android.os.SystemClock.uptimeMillis() - screenOnAt < 25_000
        if (!(if (waking) wakeOn() else enabled()) || !front.retry(false, waking)) return@Runnable
        com.glasslauncher.tv.data.Glog.i("Google TV's home is still in front: opening Glassio again")
        openHome(byKey = false)
    }

    private fun lookAgain(times: LongArray) = times.forEach { handler.postDelayed(again, it) }
    private fun stopLooking() = handler.removeCallbacks(again)

    /** A screen of its own (an app's activity), not a pop-up; of an app that can't be looked up, taken as one (never jump over it). */
    private fun isScreen(pkg: String, cls: String): Boolean = try {
        packageManager.getPackageInfo(pkg, 0)
        runCatching { packageManager.getActivityInfo(android.content.ComponentName(pkg, cls), 0) }.isSuccess
    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
        pkg != "android" && pkg != "com.android.systemui" && !cls.startsWith("android.")
    }

    /** Home key events reach this service on this TV: the window-change fallback is then never needed. */
    private val sp by lazy { getSharedPreferences("glass_home_key", MODE_PRIVATE) }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // Something chosen on Google TV's home: it's being used, so Glassio doesn't come over what opens.
        if (event.action == KeyEvent.ACTION_DOWN && (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER)) {
            front.clear(); stopLooking()
        }
        // The remote's Guide button: Live TV's guide, not the TV maker's own app (a TCL remote's opens TCL's TV app).
        if (event.keyCode == KeyEvent.KEYCODE_GUIDE && (application as? GlassApp)?.settings?.interceptGuide == true) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) runCatching {
                startActivity(com.glasslauncher.tv.live.LiveHome.open(this, -1, true))
            }.onFailure { com.glasslauncher.tv.data.Glog.w("Guide button", it) }
            return true
        }
        // The camera in the corner: Back closes it (holding Home again too); every other key goes to the app as usual.
        multi?.takeIf { it.showing }?.let { m ->
            if (event.keyCode == KeyEvent.KEYCODE_BACK) { if (event.action == KeyEvent.ACTION_UP) { m.close(); multi = null }; return true }
        }
        camera?.takeIf { it.showing }?.let { c ->
            if (event.keyCode == KeyEvent.KEYCODE_BACK) { if (event.action == KeyEvent.ACTION_UP) { c.close(); camera = null }; return true }
        }
        // An alert's card: Back closes it, and once opened the arrows and OK are its own (Home, below, opens it).
        if (event.keyCode != KeyEvent.KEYCODE_HOME && com.glasslauncher.tv.live.AlertBridge.key(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount)) return true
        // An alert's small picture: Back closes it.
        if (event.keyCode == KeyEvent.KEYCODE_BACK && com.glasslauncher.tv.live.AlertBridge.pictureBack(event.action == KeyEvent.ACTION_DOWN, event.repeatCount)) return true
        // Glassio's own buttons (shuffle, "press the button you want"): every remote button reaches this service first.
        (application as? GlassApp)?.let { if (KeyHub.handle(it, event.keyCode, event.action == KeyEvent.ACTION_DOWN)) return true }
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return false
        val alert = com.glasslauncher.tv.live.AlertBridge.takesHome()
        // (Home left to the TV: only for the card, from the press down to its release.)
        if (!enabled()) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) alertHome = alert
            if (!alertHome) return false
            if (event.action == KeyEvent.ACTION_UP) { alertHome = false; com.glasslauncher.tv.live.AlertBridge.home() }
            return true
        }
        if (!sp.getBoolean("keys", false)) sp.edit().putBoolean("keys", true).apply()
        val recents = (application as? GlassApp)?.settings?.homeLong.let { it != null && it != "off" }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
                homeDownAt = System.currentTimeMillis(); longDone = false; alertHome = alert
                if (recents) handler.postDelayed(longPress, 600)
            } else if (recents && !longDone && (event.flags and KeyEvent.FLAG_LONG_PRESS != 0 || System.currentTimeMillis() - homeDownAt > 500)) {
                handler.removeCallbacks(longPress); longPress.run()
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                // Back from an input Glassio switched to: the TV comes back to this box first.
                if (!longDone && alertHome) com.glasslauncher.tv.live.AlertBridge.home()
                else if (!longDone) { com.glasslauncher.tv.data.Inputs.comeBack(this); showGlass(byKey = true) }
                longDone = false; alertHome = false
            }
        }
        return true
    }

    /**
     * The TV coming back from standby. After a short standby Google TV shows the app that was on screen, after a
     * longer one (minutes) it opens its own launcher instead, and nothing brought Glassio back until Home was
     * pressed. For a short while after the screen comes on, the Google TV launcher's home screen is replaced by
     * Glassio (System → "Open Glassio when the TV starts"); at any other time it is left alone (it also shows up
     * for a moment when Wi-Fi comes back, and Glassio must not jump in front of what you're watching then).
     */
    @Volatile private var screenOnAt = 0L
    @Volatile private var launcherHomeAt = 0L
    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) { stopLooking(); return }
            if (i.action != Intent.ACTION_SCREEN_ON) return
            if (com.glasslauncher.tv.live.RecordOff.on(c)) return      // on only for a recording's black screen
            screenOnAt = android.os.SystemClock.uptimeMillis()
            // The launcher may have come up just before this broadcast arrived.
            if (screenOnAt - launcherHomeAt < 3_000) wakeToGlass("screen on after the Google TV home")
            if (wakeOn()) lookAgain(HomeFront.AFTER_WAKE)
        }
    }

    private fun wakeOn(): Boolean = enabled() && (application as? GlassApp)?.settings?.bootStart == true

    private fun wakeToGlass(why: String) {
        if (!wakeOn()) return
        com.glasslauncher.tv.data.Glog.i("Back from standby on the Google TV home: opening Glassio ($why)")
        lastLaunch = 0L
        showGlass(byKey = false)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        // The window on screen, for Nuvio's playback sent to Home Assistant.
        event.packageName?.toString()?.let { p ->
            if (p != "android" && p != "com.android.systemui") frontPkg = p
            com.glasslauncher.tv.data.NuvioWatch.onWindow(p, event.className?.toString().orEmpty())
            // Recent apps without ADB: the app now on screen.
            (application as? GlassApp)?.let { a -> com.glasslauncher.tv.data.AppHistory.onFront(this, p) { k -> a.apps.apps.value.any { it.pkg == k } } }
        }
        if (!enabled()) return
        val pkg = event.packageName?.toString() ?: return
        val window = event.className?.toString().orEmpty()
        front.window(pkg, window, isScreen(pkg, window))
        if (pkg !in HomeFront.LAUNCHERS) return
        val launcherHome = HomeFront.isHome(window)
        if (launcherHome) {
            val now = android.os.SystemClock.uptimeMillis()
            launcherHomeAt = now
            if (now - screenOnAt < 20_000) { wakeToGlass("launcher home after screen on"); return }
        }
        // The fallback brought Glassio to the front whenever the Google TV launcher showed any window of its own
        // (for example when Wi-Fi dropped and came back), even while you were watching: only the launcher's main
        // screen counts. It always runs: a TV can stop passing the Home key to this service (a TCL one's system
        // takes it first), and switched off after one Home key had come through, Home went to Google TV for good.
        if (!launcherHome) return
        // Only reached when the Home key was not filtered above (e.g. Home from the Google TV remote app).
        if (System.currentTimeMillis() - homeDownAt < 1500) return
        showGlass(byKey = false)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = true
        // Just after the TV started, Google TV's launcher came up before this service did (it never saw it): Glassio now.
        val app = application as? GlassApp
        if (app != null && app.settings.bootGlassio && android.os.SystemClock.elapsedRealtime() < 5 * 60_000L) showGlass(byKey = false)
        instance = this
        runCatching { registerReceiver(screenReceiver, android.content.IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }) }
        // Ask for key events explicitly; some TV builds ignore the flag from the XML alone.
        serviceInfo = serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            // Every window change on its own: grouped (50 ms), another app's could take the place of Google TV's home coming up.
            notificationTimeout = 0
        }
        watchAllWindows(true)
    }

    /**
     * Window changes of every app (not only the Google TV launcher's): needed to know when Nuvio is on screen for
     * its playback sent to Home Assistant. Only while that is on (a window change is a rare, small event).
     */
    fun watchAllWindows(@Suppress("UNUSED_PARAMETER") wanted: Boolean) {
        // Always every app now: Recent apps uses the same window changes (no ADB needed).
        val all = true
        runCatching {
            serviceInfo = serviceInfo.apply {
                packageNames = if (all) null else arrayOf("com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher")
            }
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        connected = false
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        stopLooking()
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }
}
