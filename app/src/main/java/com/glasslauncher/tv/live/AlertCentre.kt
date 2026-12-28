package com.glasslauncher.tv.live

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.KeyEvent
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.HomeKeyService
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Every alert, from every one of Glassio's processes, goes through here (the home screen's process): whether to show it,
 * one card at a time over whatever is on, what waits for the next, and the day's list for the bell's page.
 *
 * The card never takes the remote: the Home button service hands it Home (opens it) and Back (closes it), and everything
 * else goes on to what's playing. Once opened, the arrows and OK are its own. Without that service there's no way to
 * leave the remote alone, so the card comes opened, in a see-through window of its own (AlertActivity).
 */
internal object AlertCentre {
    private val main = Handler(Looper.getMainLooper())
    private val io: ExecutorService = Executors.newSingleThreadExecutor()

    // ---- Told, from any process

    fun tell(c: Context, a: LiveAlert) {
        val app = c.applicationContext
        if (a.at == 0L) a.at = System.currentTimeMillis()
        if (Application.getProcessName() == app.packageName) take(app, a)
        else app.sendBroadcast(Intent(app, AlertReceiver::class.java).putExtra(AlertReceiver.ALERT, a.json().toString()))
    }

    private fun take(c: Context, a: LiveAlert) {
        val app = c as? GlassApp ?: return
        io.execute {
            try {
                val list = read(app)
                // (Asked for by hand, it comes even when the match was told of.)
                if (!LiveAlertRules.mine(a.kind) && list.any { LiveAlertRules.same(it, a) }) return@execute
                var go = LiveAlertRules.go(a.kind, now(app, a))
                if (go == LiveAlertRules.Go.DROP) {
                    AppLog.w("alert left out: " + a.kind)
                    return@execute
                }
                if (go == LiveAlertRules.Go.SHOW && !app.settings.alertTrouble && (a.kind == LiveAlert.RECORDING || a.kind == LiveAlert.SUBSCRIPTION)) go = LiveAlertRules.Go.KEEP
                // With the service off the card would take the remote: only for what you asked to be told of the start of.
                if (go == LiveAlertRules.Go.SHOW && !HomeKeyService.connected && !com.glasslauncher.tv.ui.Notice.front && LiveAlertRules.scored(a.kind)) go = LiveAlertRules.Go.KEEP
                a.seen = go == LiveAlertRules.Go.SHOW
                if (a.kind != LiveAlert.WORDS && !a.changes) save(app, LiveAlertRules.with(list, a, System.currentTimeMillis()))
                AppLog.w("alert: " + a.kind + ", " + go)
                com.glasslauncher.tv.ui.Inbox.again(app)
                if (go == LiveAlertRules.Go.SHOW) main.post {
                    if (a.changes) {       // its show starts in seconds: ahead of the others
                        waiting.add(0, a)
                        host?.card?.leave()
                    } else waiting.add(a)
                    main.removeCallbacks(next)
                    main.postDelayed(next, if (a.changes) 0 else GATHER)
                }
            } catch (e: RuntimeException) {
                AppLog.w("alert: $e")
            }
        }
    }

    private fun now(app: GlassApp, a: LiveAlert): LiveAlertRules.Now {
        LiveOptions.reread(app)
        val st = app.settings
        val kids = st.kidsMode || LiveProfiles.kids(app)
        val cal = Calendar.getInstance()
        return LiveAlertRules.Now(
            kids = kids,
            theirs = kids && a.channel >= 0 && a.playlist.isEmpty() && Xtream.saved(app)?.let { l ->
                LiveProfiles.kidsOnly(app, l).find(a.channel)?.let { !LiveOptions.isLockedAnyProcess(app, it.category) } } == true,
            quiet = st.alertQuiet && LiveAlertRules.quiet(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE), st.alertQuietFrom, st.alertQuietUntil),
            onlyMine = st.alertOver == "mine", playing = !com.glasslauncher.tv.ui.Notice.front,
            scoresHidden = st.alertNoScores,
            muted = AlertMutes.muted(app, a),
            team = if (a.term.isEmpty() || a.kind == LiveAlert.REMINDER) LiveAlertRules.ALL else AlertMutes.team(app, a.term),
            watching = a.playlist.isEmpty() && !LiveOptions.remindWatching(app) && AlertWatch.watching(app, a),
            dark = (app.getSystemService(Context.POWER_SERVICE) as PowerManager?)?.isInteractive == false || RecordOff.on(app),
        )
    }

    // ---- One card at a time (main thread)

    private const val GATHER = 700L
    private const val STALE = 5 * 60_000L
    private val waiting = ArrayList<LiveAlert>()
    private var host: Host? = null

    /** Where a card is drawn: over everything (the service), or in a window of its own. */
    interface Host {
        val card: AlertCard
        fun gone()
    }

    private val next: Runnable = Runnable { showNext() }

    private fun showNext() {
        if (host != null || waiting.isEmpty()) return
        val service = HomeKeyService.instance
        if (service?.cameraUp == true) {       // a doorbell's picture has that corner
            main.postDelayed(next, 5_000)
            return
        }
        val now = System.currentTimeMillis()
        waiting.removeAll { now - it.at > STALE }
        val go = LiveAlertRules.together(waiting)
        if (go.isEmpty()) return
        waiting.removeAll(go.toSet())
        val app = GlassApp.of() ?: return
        if (service != null && HomeKeyService.connected) {
            val made = AlertOverlay(service, go)
            if (made.show()) {
                host = made
                chime(app)
                return
            }
        }
        AlertActivity.show(app, go)
    }

    /** The see-through window is up with its card (AlertActivity). */
    fun hosted(h: Host) {
        host = h
        GlassApp.of()?.let { chime(it) }
    }

    /** The card has gone (its host tells): the next one's turn. */
    fun ended(h: Host) {
        if (host !== h) return
        host = null
        main.removeCallbacks(next)
        main.postDelayed(next, 400)
    }

    private fun chime(app: GlassApp) {
        if (!app.settings.alertChime) return
        try {
            val t = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 35)
            t.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 260)
            main.postDelayed({ t.release() }, 600)
        } catch (ignored: RuntimeException) {
        }
    }

    // ---- The remote (the service's onKeyEvent, the home screen, the phone)

    /** The buttons that went down on the card: they come up on it too, even when it has gone. */
    private val held = HashSet<Int>()

    /** Whether Home is the card's now: up, and not opened yet. */
    fun takesHome(): Boolean = host?.card?.takesHome() == true

    /** Home let go with the card up. */
    fun home() {
        host?.card?.home()
    }

    /** A button with a card up; true: it was the card's. (Home comes through takesHome and home, for its long press.) */
    fun key(code: Int, down: Boolean, repeat: Int): Boolean {
        if (!down) return held.remove(code).also { if (it) host?.card?.key(code, false, repeat) }
        val card = host?.card ?: return false
        if (repeat > 0 && code !in held) return false      // held as the card came: it's the app's
        if (!card.key(code, true, repeat)) return false
        held.add(code)
        return true
    }

    /** The phone's buttons, by the names it sends: they're pressed through the shell, which passes the service by. */
    fun phone(name: String): Boolean {
        val code = when (name) {
            "home" -> {
                if (!takesHome()) return false
                main.post { home() }
                return true
            }
            "back" -> KeyEvent.KEYCODE_BACK
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "ok" -> KeyEvent.KEYCODE_DPAD_CENTER
            else -> return false
        }
        if (host?.card?.takes(code) != true) return false
        main.post {
            key(code, true, 0)
            key(code, false, 0)
        }
        return true
    }

    fun up(): Boolean = host != null

    // ---- The day's list

    fun list(c: Context): List<LiveAlert> = LiveAlertRules.kept(read(c), System.currentTimeMillis())

    private fun file(c: Context): File = File(c.applicationContext.filesDir, "alerts.json")

    private fun read(c: Context): List<LiveAlert> = synchronized(this) {
        val f = file(c)
        if (!f.exists()) return emptyList()
        try {
            val a = JSONArray(FileInputStream(f).use { Xtream.read(it) })
            (0 until a.length()).mapNotNull { LiveAlert.of(a.optString(it)) }
        } catch (e: IOException) {
            emptyList()
        } catch (e: JSONException) {
            emptyList()
        }
    }

    private fun save(c: Context, list: List<LiveAlert>) = synchronized(this) {
        try {
            // (A set reminder has its channel's stream in it: only while its card is up.)
            Xtream.write(file(c), JSONArray(list.map { a -> a.json().also { it.put("set", "") } }).toString())
        } catch (e: IOException) {
            AppLog.w("alerts: couldn't save the list")
        }
    }
}

/** Matches and shows not to be told of any more, and how much each followed team tells. Kept in Glassio's settings. */
internal object AlertMutes {
    private const val DAY = 24 * 3600_000L

    /** What an alert is known by when it's turned off: its match (that day), or its show. Pure. */
    fun keys(a: LiveAlert): List<String> {
        val day = (a.start.takeIf { it > 0 } ?: a.at) / DAY
        if (a.kind == LiveAlert.EPISODE) return listOf("title:" + a.item)
        if (a.kind == LiveAlert.SHOW) return listOf("show:" + Xtream.fold(a.title))
        val out = ArrayList<String>()
        LiveMatchGroup.of(a.title, a.start)?.let { out.add("match:$day:" + it.pair) }
        // Its goals come under the names the scores use.
        if (a.term.isNotEmpty()) out.add("match:$day:term:" + a.term)
        return out
    }

    /** The ones of `all` still worth keeping: a match only for its day (and the night after). Pure. */
    fun fresh(all: Collection<String>, now: Long): Set<String> =
        all.filter { !it.startsWith("match:") || now / DAY - (it.split(':').getOrNull(1)?.toLongOrNull() ?: 0L) <= 1 }.toSet()

    fun muted(app: GlassApp, a: LiveAlert): Boolean {
        if (LiveAlertRules.mine(a.kind)) return false
        val off = app.settings.alertOff
        return off.isNotEmpty() && keys(a).any { it in off }
    }

    fun mute(app: GlassApp, a: LiveAlert) {
        app.settings.alertOff = fresh(app.settings.alertOff + keys(a), System.currentTimeMillis())
    }

    /** The shows turned off for good (their matches come and go by themselves). */
    fun shows(all: Set<String>): Int = all.count { !it.startsWith("match:") }

    fun team(app: GlassApp, term: String): Int = levels(app.settings.alertTeams).optInt(LiveNames.key(term), LiveAlertRules.ALL)

    fun setTeam(app: GlassApp, term: String, level: Int) {
        val o = levels(app.settings.alertTeams)
        if (level == LiveAlertRules.ALL) o.remove(LiveNames.key(term)) else o.put(LiveNames.key(term), level)
        app.settings.alertTeams = o.toString()
    }

    private fun levels(json: String): JSONObject = try { JSONObject(json) } catch (e: JSONException) { JSONObject() }
}

/**
 * Alerts from Glassio's other processes (the player's, the recorder's). Open to the TV's own command line too (DUMP: only
 * the system and the shell have it), to look at a card: `--es alert '{"kind":"match","title":"…"}'`, `--es press home`.
 */
class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val a = LiveAlert.of(i.getStringExtra(ALERT))
        if (a != null) AlertCentre.tell(c, a)
        i.getStringExtra("press")?.let { AppLog.w("alert: press " + it + ": " + AlertCentre.phone(it)) }
    }

    internal companion object {
        const val ALERT = "alert"
    }
}
