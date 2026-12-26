package com.glasslauncher.tv.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

/**
 * Records shows to the TV's storage: the channel's stream (MPEG-TS, which plays back as it is) saved from now (or
 * the show's start) to its end and two minutes more, in its own process (:rec), a foreground service so it goes on
 * with Live TV closed. A dropped stream is opened again (the file goes on); it stops early when storage runs low. Each
 * recording is a thread; the service stops when none is left.
 */
internal class RecordService : Service() {
    private val running: MutableMap<String?, Thread> = HashMap()
    /** Those waiting for a stream (from the catch-up): nothing is recording in them. */
    private val waiting: MutableSet<String?> = HashSet()
    /** The playlist each of those running is from: each account has its own streams. */
    private val account: MutableMap<String?, String?> = HashMap()

    /** How many streams of playlist `list` record now (with `running` held). */
    private fun streamsOf(list: String): Int {
        var n = 0
        for (id in running.keys) if (!waiting.contains(id) && list == account[id]) n++
        return n
    }

    /** How many streams playlist `list`'s account plays (0: not known, or the limit isn't minded). */
    private fun maxOf(list: String?): Int {
        if (LiveOptions.streamLimit(this) == LiveOptions.LIMIT_OFF) return 0
        return try {
            Xtream.`as`(LivePlaylists.loginOf(this, list), Xtream.Ask { Xtream.knownMax(this) })
        } catch (e: IOException) {
            0
        }
    }
    /** Stopped by hand (Stop recording): not a problem to tell. */
    private val stopping: MutableSet<String?> = HashSet()

    private var awake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    /** While anything records: the TV's chip and its Wi-Fi stay on, also with the screen off. */
    @Synchronized
    private fun hold(on: Boolean) {
        try {
            if (on && awake == null) {
                val a = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "glassio:recording")
                awake = a
                a.setReferenceCounted(false)
                a.acquire(12 * 3600_000L)      // an end to it, whatever happens
                val w = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "glassio:recording")
                wifi = w
                w.setReferenceCounted(false)
                w.acquire()
            } else if (on) {
                awake!!.acquire(12 * 3600_000L)      // another recording begun: twelve hours from now again
            } else if (awake != null) {
                if (awake!!.isHeld) awake!!.release()
                if (wifi != null && wifi!!.isHeld) wifi!!.release()
                awake = null
                wifi = null
            }
        } catch (e: RuntimeException) {
            AppLog.w("live: recording awake: " + e.message)
        }
    }

    private var screen: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        RecordOff.letGo = false
        screen = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (Intent.ACTION_SCREEN_ON == i.action) RecordOff.letGo = false
                else screenOff()
            }
        }
        val f = IntentFilter(Intent.ACTION_SCREEN_OFF)
        f.addAction(Intent.ACTION_SCREEN_ON)
        registerReceiver(screen, f)
    }

    /** The TV turned off while something records: RecordOff's say. */
    private fun screenOff() {
        val recording: Boolean
        synchronized(running) {
            recording = running.size > waiting.size
        }
        val up = RecordOff.shown
        val what = RecordOff.screenOff(LiveOptions.recordOff(this), recording, up != null, RecordOff.letGo)
        if (what == RecordOff.LET_GO) {
            RecordOff.letGo = true
            up!!.gone()
        } else if (what == RecordOff.WAKE) {
            Handler(Looper.getMainLooper()).postDelayed({
                synchronized(running) {
                    if (running.isEmpty()) return@postDelayed
                }
                if (!getSystemService(PowerManager::class.java).isInteractive) RecordOff.wake(applicationContext)
            }, 2500)
        }
    }

    override fun onDestroy() {
        unregisterReceiver(screen)
        hold(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private fun orphan(r: LiveRecordings.Rec): Boolean {
        synchronized(running) {
            return LiveRecordings.RECORDING == r.state && !running.containsKey(r.id)
        }
    }

    /** The last start it was given: one that came after keeps it going. */
    @Volatile private var last = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        last = startId
        try {
            startForeground(1, notification())     // first, always (the system expects it right away)
        } catch (e: RuntimeException) {      // started again by the system at a time it doesn't allow it
            AppLog.w("live: recorder: " + e.message)
            if (intent == null) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val action = intent?.action
        if (intent == null) {       // the system had to stop it: on with what was recording
            recover(this, this, false)
            finishIfIdle()
            return START_STICKY
        }
        if (STOP == action) {
            val t: Thread?
            val id = intent.getStringExtra(EXTRA_ID)
            synchronized(running) {
                t = running[id]
            }
            if (t != null) {
                synchronized(stopping) {
                    stopping.add(id)
                }
                t.interrupt()
            } else {        // its recorder was stopped from outside: what there is of it is kept
                val r = if (id == null) null else LiveRecordings.find(this, id)
                if (r != null && LiveRecordings.RECORDING == r.state) {
                    r.size = if (r.file == null || r.file!!.isEmpty()) 0 else File(r.file).length()
                    r.state = if (r.size > 1_000_000) LiveRecordings.DONE else LiveRecordings.FAILED
                    if (r.state == LiveRecordings.FAILED) r.why = Ui.tr("a gravação foi interrompida", "the recording was interrupted")
                    if (r.beat > r.start && r.beat < r.end) r.end = r.beat
                    LiveRecordings.update(this, r)
                }
            }
        } else if (TEST_DROP == action) {
            val open = testConn
            Thread({ open?.disconnect() }, "test-drop").start()
        } else if (START == action) {
            try {
                val it = LiveSchedule.Item.of(JSONObject(intent.getStringExtra(EXTRA_ITEM)!!))
                if (it != null && intent.getBooleanExtra(EXTRA_FETCH, false)) fetchNow(it)
                else if (it != null) record(it, intent.getBooleanExtra(EXTRA_ASKS, false))
            } catch (e: JSONException) {
                AppLog.w("live: a recording without its show")
            } catch (e: NullPointerException) {
                AppLog.w("live: a recording without its show")
            }
        }
        finishIfIdle()
        return START_STICKY
    }

    /** TestHook: the connection of the recording going on. */
    @Volatile private var testConn: HttpURLConnection? = null

    private fun record(it: LiveSchedule.Item, asks: Boolean) {
        val id = LiveRecordings.idOf(it.ch!!.id, it.start)
        synchronized(running) {
            if (running.containsKey(id)) return    // already on
        }
        val r = LiveRecordings.Rec()
        r.id = id
        r.ch = it.ch
        r.title = it.title
        r.about = it.about
        r.start = System.currentTimeMillis()    // from now: a show on now, or one started early (Start recordings)
        r.end = it.end
        r.showEnd = it.end
        r.file = File(LiveRecordings.folder(this), it.ch!!.id.toString() + "-" + it.start + ".ts").path
        val before = LiveRecordings.find(this, id)
        r.playlist = if (before != null && LiveRecordings.RECORDING == before.state && !before.playlist.isEmpty()) before.playlist
            else LivePlaylists.active(this).toString()
        if (before != null && before.file != null && !before.file!!.isEmpty() && File(before.file).length() > 0) {
            r.file = before.file       // on with one that was stopped (or recorded before, by hand): the same file, from its start
            val had = before.end
            if (LiveRecordings.RECORDING != before.state) r.hadUntil = had
            r.start = before.start
            r.size = File(r.file).length()
            r.gaps = before.gaps
            r.from = before.from
            r.gapFrom = if (LiveRecordings.RECORDING == before.state) before.beat else before.end
        }
        r.beat = System.currentTimeMillis()
        hold(true)
        LiveRecordings.put(this, r)
        com.glasslauncher.tv.data.HaEvents.recording(this, true, r.title, LiveCountry.named(this, r.ch))
        val t = Thread({
            try {
                if (asks) askForStream(it, r.playlist)
                save(r)
            } finally {
                synchronized(running) {
                    running.remove(id)
                }
                finishIfIdle()
            }
        }, "record " + it.ch!!.id)
        synchronized(running) {
            running[id] = t
            account[id] = r.playlist
        }
        updateNotification()
        t.start()
        AppLog.w("live: recording " + it.ch!!.name + " until " + Ui.time(it.end))
    }

    private fun fetchNow(it: LiveSchedule.Item) {
        val id = LiveRecordings.fetchId(it.ch!!.id, it.start)
        synchronized(running) {
            if (running.containsKey(id)) return
        }
        val before = LiveRecordings.find(this, id)
        val r = LiveRecordings.Rec()
        r.id = id
        r.ch = it.ch
        r.title = it.title
        r.about = it.about
        r.start = it.start
        r.showEnd = it.end
        r.end = r.showEnd
        r.waiting = true
        r.fetch = r.waiting
        val first = LiveRecordings.find(this, LiveRecordings.idOf(it.ch!!.id, it.start))       // the one it makes up for
        r.playlist = if (before != null && !before.playlist.isEmpty()) before.playlist else if (first != null && !first.playlist.isEmpty()) first.playlist
            else LivePlaylists.active(this).toString()
        r.tries = if (before != null && LiveRecordings.RECORDING == before.state) before.tries + 1 else 1
        r.file = File(LiveRecordings.folder(this), it.ch!!.id.toString() + "-" + it.start + "-catchup.ts").path
        r.beat = System.currentTimeMillis()
        hold(true)
        LiveRecordings.put(this, r)
        val t = Thread({
            try {
                fetch(r)
            } finally {
                synchronized(running) {
                    running.remove(id)
                    waiting.remove(id)
                }
                finishIfIdle()
            }
        }, "fetch " + it.ch!!.id)
        synchronized(running) {
            running[id] = t
            account[id] = r.playlist
            waiting.add(id)
        }
        updateNotification()
        t.start()
    }

    /** The show from the catch-up into the file, by the stream's own clock (the provider's doesn't end with the show). */
    private fun fetch(r: LiveRecordings.Rec) {
        // A stream of its own: what plays and records goes first.
        val max = maxOf(r.playlist)
        while (!Thread.currentThread().isInterrupted) {
            var n: Int
            synchronized(running) {
                n = streamsOf(r.playlist)
            }
            val inUse = LivePlaylists.loginOf(this, r.playlist) == null       // what plays is from the one in use
            if (!LiveStreams.over(n + 1, if (inUse) LiveStreams.playing(this) else 0, max)) break
            r.beat = System.currentTimeMillis()
            if (!LiveRecordings.update(this, r)) return
            try {
                Thread.sleep(20_000)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        synchronized(running) {
            waiting.remove(r.id)
        }
        r.waiting = false
        LiveRecordings.update(this, r)
        var source: Xtream.Channel? = r.ch
        for (v in versions(r)) if (v.archive > 0) {
            source = v
            break
        }
        val p = Xtream.Program()
        p.title = r.title
        p.start = r.start
        p.end = r.end
        val want = r.end - r.start + 60_000L
        var lastSaved = 0L
        val clock = TsClock()
        val buffer = ByteArray(1 shl 16)
        var tries = 0
        var full = false
        var deleted = false
        var unwritable = false
        val f = File(r.file)
        AppLog.w("live: from the catch-up of " + source!!.name + ": " + r.title)
        try {
            FileOutputStream(f, false).use { out ->
                while (clock.ms() < want && tries < 8 && !Thread.currentThread().isInterrupted) {
                    var conn: HttpURLConnection? = null
                    val before = clock.ms()
                    try {
                        val base = LiveCatchup.minute(r.start, clock.ms())
                        clock.at(base)
                        val src = source
                        conn = open(Xtream.`as`(LivePlaylists.loginOf(this, r.playlist), Xtream.Ask { Xtream.catchupUrl(this, src, p, r.start + base, "ts") }), 30_000)
                        val code = conn.responseCode
                        if (code != 200) throw IOException("HTTP $code")
                        conn.inputStream.use { input ->
                            while (clock.ms() < want) {
                                val n = input.read(buffer)
                                if (n <= 0) break
                                try {
                                    out.write(buffer, 0, n)
                                } catch (e: IOException) {
                                    throw Unwritable(e)
                                }
                                r.size += n
                                clock.feed(buffer, 0, n)
                                if (Thread.currentThread().isInterrupted) break
                                val now = SystemClock.uptimeMillis()
                                if (now - lastSaved > 10_000) {
                                    lastSaved = now
                                    r.got = clock.ms()
                                    r.beat = System.currentTimeMillis()
                                    if (!LiveRecordings.update(this, r)) {
                                        deleted = true
                                        break
                                    }
                                    if (f.parentFile!!.usableSpace < MIN_FREE) {
                                        full = true
                                        break
                                    }
                                }
                            }
                        }
                        if (deleted || full) break
                        if (clock.ms() >= want - 90_000) break       // all but the last of it: the provider ends there
                        if (!Thread.currentThread().isInterrupted) throw IOException("the stream ended")
                    } catch (e: Unwritable) {
                        throw e
                    } catch (e: IOException) {
                        tries = if (clock.ms() - before > 60_000) 1 else tries + 1
                        AppLog.w("live: catch-up interrupted at " + clock.ms() / 1000 + " s (" + e.message + "), again")
                        r.beat = System.currentTimeMillis()
                        if (!LiveRecordings.update(this, r)) {
                            deleted = true
                            break
                        }
                        try {
                            Thread.sleep(Math.min(20_000L, 4000L * tries))
                        } catch (stop: InterruptedException) {
                            Thread.currentThread().interrupt()
                        }
                    } finally {
                        conn?.disconnect()
                    }
                }
            }
        } catch (e: IOException) {
            AppLog.w("live: couldn't write from the catch-up: " + e.message)
            unwritable = true
        }
        val byHand: Boolean
        synchronized(stopping) {
            byHand = stopping.remove(r.id)
        }
        if (deleted || r.size < 1_000_000 && byHand) {
            Thread.interrupted()
            LiveRecordings.delete(this, r.id)
            f.delete()
            return
        }
        r.got = clock.ms()
        val whole = r.got >= r.end - r.start - 60_000L && r.got > (r.end - r.start) / 2
        r.state = if (r.size > 1_000_000) LiveRecordings.DONE else LiveRecordings.FAILED
        if (!whole && !byHand) {
            r.why = if (full) Ui.tr("o armazenamento da TV está cheio", "the TV's storage is full")
                else if (unwritable) Ui.tr("não deu para salvar na TV", "it couldn't be saved on the TV")
                else if (r.size == 0L) Ui.tr("a reprise não abriu", "the catch-up didn't play") else Ui.tr("a reprise parou antes", "the catch-up stopped early")
        }
        if (!whole && r.got > 0) r.end = Math.min(r.end, r.start + r.got)
        val first = LiveRecordings.find(this, LiveRecordings.idOf(r.ch!!.id, r.start))
        if (r.state == LiveRecordings.FAILED && first != null) {      // nothing came: said on the show it was for
            LiveRecordings.delete(this, r.id)
            first.why = r.why
            first.tries++
            LiveRecordings.update(this, first)
            AppLog.w("live: nothing from the catch-up: " + r.why)
            return
        }
        LiveRecordings.update(this, r)
        AppLog.w("live: from the catch-up " + r.state + ", " + r.got / 1000 + " s of " + want / 1000 + ", " + r.size / 1_000_000 + " MB")
        if (whole) LiveRecordings.dismiss(this, LiveRecordings.idOf(r.ch!!.id, r.start))       // the one it makes up for
    }

    /** Too many streams with this one: what's playing is asked, and has a moment to let its own go. */
    private fun askForStream(it: LiveSchedule.Item, list: String) {
        val how = LiveOptions.streamLimit(this)
        val n: Int
        synchronized(running) {
            n = streamsOf(list)
        }
        if (how == LiveOptions.LIMIT_OFF || LivePlaylists.loginOf(this, list) != null || !LiveStreams.over(n, 1, maxOf(list))) return
        if (!LiveStreams.wanted(this, it) || how != LiveOptions.LIMIT_ASKS) return
        AppLog.w("live: recording " + it.ch!!.name + " waits for a stream")
        try {
            Thread.sleep(LiveStreams.ASK_MS)
        } catch (e: InterruptedException) {      // Skip it
            Thread.currentThread().interrupt()
        }
    }

    /** The stream into the file until the end (or stopped, or no room); then done or failed, and why. */
    private fun save(r: LiveRecordings.Rec) {
        val until = r.end + LiveOptions.recordLate(this) * 60_000L
        var lastSaved = 0L     // Keep recording
        // Tries in a row that got nowhere (or not for long): one that then held starts the count again.
        var tries = 0
        var full = false
        var unwritable = false
        var deleted = false
        val f = File(r.file)
        val had = r.size
        val buffer = ByteArray(1 shl 16)
        var source: Xtream.Channel? = r.ch
        var others: MutableList<Xtream.Channel>? = null
        var moves = 0
        val stitch = if (LiveOptions.bridgeDrops(this)) LiveStitch().apply { this.until = Long.MAX_VALUE } else null      // a dropped stream goes on where it broke off
        val tried: MutableSet<Int> = HashSet()        // sources left since one last came in well
        var judgeFrom = 0L
        // Its own one when that's been failing (or another is what it came from): the best of the channel's versions.
        if (if (r.from != 0) r.from != r.ch!!.id else LiveOptions.avoidBadSources(this) && LiveReliability.badNow(this, r.ch!!.id)) {
            others = versions(r)
            source = others[0]
            if (source.id != r.ch!!.id) AppLog.w("live: recording " + r.ch!!.name + " from another of its sources")
        }
        try {
            FileOutputStream(f, true).use { out ->
                while (System.currentTimeMillis() < until && !Thread.currentThread().isInterrupted && tries < 30) {
                    var conn: HttpURLConnection? = null
                    val began = SystemClock.uptimeMillis()
                    var got = 0L
                    var slow = false
                    val clock = TsClock()
                    val trickle = Trickle()
                    try {
                        val src = source
                        conn = open(Xtream.`as`(LivePlaylists.loginOf(this, r.playlist), Xtream.Ask { Xtream.resolve(this, Xtream.streamUrl(this, src!!, "ts"))!! }), 20_000)
                        testConn = conn
                        val code = conn.responseCode
                        if (code != 200) throw IOException("HTTP $code")
                        conn.inputStream.use { input ->
                            while (true) {
                                val n = input.read(buffer)
                                if (n <= 0) break
                                try {
                                    if (stitch == null) {
                                        out.write(buffer, 0, n)
                                        r.size += n
                                    } else if (stitch.feed(buffer, n, SystemClock.uptimeMillis()) { b, off, len ->
                                            out.write(b, off, len)
                                            r.size += len
                                        }) AppLog.w("live: recording joined on " + LiveStitch.name(stitch.how) + ", " + stitch.skipped / 1000 + " KB passed over")
                                } catch (e: IOException) {
                                    throw Unwritable(e)
                                }
                                got += n
                                clock.feed(buffer, 0, n)
                                val how = trickle.add(SystemClock.uptimeMillis(), clock.ms(), n)
                                if (how == Trickle.FINE) {
                                    moves = 0
                                    tried.clear()
                                    r.from = source!!.id
                                } else if (how == Trickle.SLOW && SystemClock.uptimeMillis() >= judgeFrom) {
                                    // Far slower than it plays: another source (the same again when there's one), but not
                                    // round and round when they're all like that.
                                    if (others == null) others = versions(r)
                                    if (moves++ < Math.max(2, others!!.size)) {
                                        slow = true
                                        r.gapFrom = System.currentTimeMillis() - Trickle.WINDOW_MS     // most of it is missing
                                        throw IOException("too slow")
                                    }
                                    moves = 0
                                    judgeFrom = SystemClock.uptimeMillis() + 5 * 60_000L
                                }
                                val wall = System.currentTimeMillis()
                                LiveRecordings.gap(r, r.gapFrom, wall)     // since it last came in
                                r.gapFrom = wall
                                if (System.currentTimeMillis() >= until || Thread.currentThread().isInterrupted) break
                                val now = SystemClock.uptimeMillis()
                                if (now - lastSaved > 30_000) {      // the list shows how far it is
                                    lastSaved = now
                                    r.beat = System.currentTimeMillis()
                                    if (!LiveRecordings.update(this, r)) {
                                        deleted = true
                                        Thread.currentThread().interrupt()
                                    } else if (f.parentFile!!.usableSpace < MIN_FREE) {
                                        AppLog.w("live: recording stopped: the TV's storage is almost full")
                                        full = true
                                        Thread.currentThread().interrupt()
                                    }
                                }
                            }
                        }
                        if (System.currentTimeMillis() < until && !Thread.currentThread().isInterrupted) throw IOException("the stream ended")
                    } catch (e: Unwritable) {
                        throw e
                    } catch (e: IOException) {
                        tries = if (got > 0 && SystemClock.uptimeMillis() - began > 30_000) 1 else tries + 1
                        AppLog.w("live: recording interrupted (" + e.message + "), again")
                        stitch?.dropped()
                        // A merged channel's other versions, when this one doesn't open (or keeps dropping).
                        if (slow || tries >= (if (r.size == 0L) 2 else 4)) {
                            if (others == null) others = versions(r)
                            if (others!!.size > 1) {
                                val ids: MutableList<Int> = ArrayList()
                                for (o in others!!) ids.add(o.id)
                                tried.add(source!!.id)
                                source = others!![nextSource(ids, source!!.id, tried)]
                            }
                        }
                        r.beat = System.currentTimeMillis()
                        if (!LiveRecordings.update(this, r)) {
                            deleted = true
                            break
                        }
                        lastSaved = SystemClock.uptimeMillis()
                        try {
                            // One that held: again at once, so there's nothing missing.
                            Thread.sleep(if (stitch != null && tries == 1 && got > 0 && !slow) 200L else Math.min(20_000L, 3000L * tries))
                        } catch (stop: InterruptedException) {       // Stop recording: at once
                            Thread.currentThread().interrupt()
                        }
                    } finally {
                        conn?.disconnect()
                    }
                }
            }
        } catch (e: IOException) {
            AppLog.w("live: couldn't write the recording: " + e.message)
            if (f.parentFile != null && f.parentFile!!.usableSpace < MIN_FREE) full = true
            else unwritable = true
        }
        if (deleted) {      // taken out while it recorded: nothing to keep
            f.delete()
            synchronized(stopping) {
                stopping.remove(r.id)
            }
            return
        }
        val now = System.currentTimeMillis()
        val byHand: Boolean
        synchronized(stopping) {
            byHand = stopping.remove(r.id)
        }
        if (byHand && r.size == had && (had == 0L || r.hadUntil > 0)) {        // stopped before anything (new) came
            Thread.interrupted()
            if (had == 0L) {
                LiveRecordings.delete(this, r.id)
            } else {        // what there was of it from before, as it was
                r.state = LiveRecordings.DONE
                r.end = r.hadUntil
                LiveRecordings.update(this, r)
            }
            return
        }
        r.state = if (r.size > 1_000_000) LiveRecordings.DONE else LiveRecordings.FAILED
        val early = !byHand && now < r.end - 60_000     // stopped well before the show's end, not by hand
        if (r.state == LiveRecordings.FAILED || early) {
            r.why = if (full) Ui.tr("o armazenamento da TV está cheio", "the TV's storage is full")
                else if (unwritable) Ui.tr("não deu para salvar na TV", "it couldn't be saved on the TV")
                else if (r.size == 0L) Ui.tr("o canal não abriu", "the channel didn't play")
                else Ui.tr("o canal caiu várias vezes", "the channel kept dropping")
        }
        r.end = Math.min(r.end, now)    // stopped early: as long as it really is
        LiveRecordings.update(this, r)
        LiveRecordings.fetchMissed(this)
        if (r.state == LiveRecordings.DONE) com.glasslauncher.tv.data.HaEvents.recording(this, false, r.title, LiveCountry.named(this, r.ch))
        AppLog.w("live: recording " + r.state + ", " + r.size / 1_000_000 + " MB" + (if (r.why.isEmpty()) "" else " (" + r.why + ")"))
        if (r.state == LiveRecordings.DONE && LiveOptions.adBreaks(this)) {     // its ad breaks, while it's fresh
            val file = r.file
            val t = Thread({
                try {
                    LiveBreaks.analyze(file!!)
                } catch (e: Exception) {
                    AppLog.w("breaks: " + e.message)
                }
            }, "live-breaks")
            t.priority = Thread.MIN_PRIORITY
            t.start()
        }
        if (!r.why.isEmpty()) {
            LiveRecordings.tell(this, r, if (r.state == LiveRecordings.FAILED) Ui.tr("Gravação falhou", "Recording failed")
                else Ui.tr("Gravação parou antes", "Recording stopped early"))
        }
    }

    /** The TV's storage (or the drive) didn't take it: not the channel's doing. */
    private class Unwritable(e: IOException) : IOException(e.message)

    /** The channel's versions as Live TV merges them (its own first), else just itself. */
    private fun versions(rec: LiveRecordings.Rec): MutableList<Xtream.Channel> {
        val ch = rec.ch
        val out: MutableList<Xtream.Channel> = ArrayList()
        try {
            // Its own playlist's list, though another may be in use.
            val l = Xtream.`as`(LivePlaylists.loginOf(this, rec.playlist), Xtream.Ask { Xtream.saved(this) })
            val merged = if (l == null) null else l.find(ch!!.id)
            val all = if (merged == null) null else LiveMerge.inOrder(merged)
            if (all != null) {
                val ids: MutableList<Int> = ArrayList()
                val bad: MutableSet<Int> = HashSet()
                for (s in all) {
                    ids.add(s.id)
                    if (LiveOptions.avoidBadSources(this) && LiveReliability.badNow(this, s.id)) bad.add(s.id)
                }
                for (id in order(ids, ch!!.id, rec.from, bad)) {
                    for (s in all) {
                        if (s.id != id) continue
                        out.add(s)
                        break
                    }
                }
            } else if (merged != null) {
                out.add(merged)
            }
        } catch (e: IOException) {
            AppLog.w("live: recording: " + e.message)
        } catch (e: RuntimeException) {
            AppLog.w("live: recording: " + e.message)
        }
        if (out.isEmpty()) out.add(ch!!)
        return out
    }

    private fun finishIfIdle() {
        synchronized(running) {
            if (!running.isEmpty()) {
                updateNotification()
                return
            }
        }
        hold(false)
        @Suppress("DEPRECATION")
        stopForeground(true)
        stopSelf(last)
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(1, notification())
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, Ui.tr("Gravações", "Recordings"), NotificationManager.IMPORTANCE_LOW))
        }
        val n: Int
        synchronized(running) {
            n = running.size
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(com.glasslauncher.tv.R.drawable.ic_launcher_glass)
            .setContentTitle(Ui.tr("Gravando", "Recording"))
            .setContentText(if (n <= 1) Ui.tr("Um programa", "One show") else n.toString() + Ui.tr(" programas", " shows"))
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val START = "com.glasslauncher.tv.live.action.RECORD"
        private const val TEST_DROP = "com.glasslauncher.tv.live.action.TEST_DROP"

        /** TestHook: the recording's connection drops. */
        @JvmStatic
        fun testDrop(c: Context) {
            c.startService(Intent(c, RecordService::class.java).setAction(TEST_DROP))
        }

        private const val STOP = "com.glasslauncher.tv.live.action.STOP_RECORDING"
        private const val EXTRA_ITEM = "com.glasslauncher.tv.live.extra.RECORD_ITEM"
        private const val EXTRA_ID = "com.glasslauncher.tv.live.extra.RECORD_ID"
        private const val EXTRA_FETCH = "com.glasslauncher.tv.live.extra.RECORD_FETCH"
        private const val EXTRA_ASKS = "com.glasslauncher.tv.live.extra.RECORD_ASKS"
        private const val CHANNEL = "recordings"
        private const val MIN_FREE = 500L * 1024 * 1024

        /** Records `it` (its show) from now; false when Android didn't let it. */
        @JvmStatic
        fun start(c: Context, it: LiveSchedule.Item): Boolean {
            return start(c, it, false)
        }

        /** `asks`: not started from what's playing (an alarm, the phone): that gets to let its stream go first (LiveStreams). */
        @JvmStatic
        fun start(c: Context, it: LiveSchedule.Item, asks: Boolean): Boolean {
            try {
                c.startForegroundService(Intent(c, RecordService::class.java).setAction(START).putExtra(EXTRA_ITEM, it.json().toString())
                    .putExtra(EXTRA_ASKS, asks))
                return true
            } catch (e: JSONException) {
                AppLog.w("live: couldn't start a recording: " + e.message)
                return false
            } catch (e: RuntimeException) {
                AppLog.w("live: couldn't start a recording: " + e.message)
                return false
            }
        }

        /** The show `it`, over, recorded from its channel's catch-up (when there's a stream for it). */
        @JvmStatic
        fun fetch(c: Context, it: LiveSchedule.Item): Boolean {
            try {
                c.startForegroundService(Intent(c, RecordService::class.java).setAction(START).putExtra(EXTRA_ITEM, it.json().toString())
                    .putExtra(EXTRA_FETCH, true))
                return true
            } catch (e: JSONException) {
                AppLog.w("live: couldn't start a fetch: " + e.message)
                return false
            } catch (e: RuntimeException) {
                AppLog.w("live: couldn't start a fetch: " + e.message)
                return false
            }
        }

        /** The TV kept awake for `ms` (an alarm's moment in standby). */
        @JvmStatic
        fun awake(c: Context, ms: Long) {
            try {
                val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
                pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "glassio:recording-start").acquire(ms)
            } catch (e: RuntimeException) {
                AppLog.w("live: awake: " + e.message)
            }
        }

        /**
         * Recordings whose recorder was stopped from outside (a restart, an update, the TV short of memory): the show still
         * on, the rest of it into the same file; over, what there is of it is kept, and said.
         */
        @JvmStatic
        fun recover(c: Context) {
            recover(c, null, false)
        }

        /** Just after a restart or an update: whatever was recording was stopped, however recent (one on again by now goes on). */
        @JvmStatic
        fun recoverAll(c: Context) {
            recover(c, null, true)
        }

        /** `here`: the recorder itself, just started again, so what isn't in its hands is nobody's, however recent. */
        private fun recover(c: Context, here: RecordService?, restarted: Boolean) {
            val now = System.currentTimeMillis()
            for (r in LiveRecordings.all(c)) {
                if (!(if (here != null) here.orphan(r) else if (restarted) LiveRecordings.RECORDING == r.state else LiveRecordings.interrupted(r, now))) continue
                if (r.fetch) {      // from its start again, not for ever
                    if (r.tries < 3) {
                        here?.fetchNow(LiveRecordings.itemOf(r))
                        if (here != null || fetch(c, LiveRecordings.itemOf(r))) continue
                    }
                    r.state = LiveRecordings.FAILED
                    r.waiting = false
                    r.why = Ui.tr("a reprise foi interrompida", "the catch-up was interrupted")
                    LiveRecordings.update(c, r)
                    continue
                }
                if (now < r.end - 30_000) {
                    val it = LiveSchedule.Item()
                    it.kind = LiveSchedule.RECORD
                    it.ch = r.ch
                    it.start = r.showStart()
                    it.end = r.end
                    it.title = r.title
                    it.about = r.about
                    AppLog.w("live: a recording was stopped, on with it")
                    if (here != null) {     // directly: another start of itself could find it already stopping
                        here.record(it, false)
                        continue
                    }
                    if (start(c, it)) continue
                }
                r.size = if (r.file == null || r.file!!.isEmpty()) 0 else File(r.file).length()
                r.state = if (r.size > 1_000_000) LiveRecordings.DONE else LiveRecordings.FAILED
                r.why = Ui.tr("a gravação foi interrompida", "the recording was interrupted")
                if (r.beat > r.start && r.beat < r.end) r.end = r.beat
                if (!LiveRecordings.update(c, r)) continue
                LiveRecordings.tell(c, r, if (r.state == LiveRecordings.FAILED) Ui.tr("Gravação falhou", "Recording failed")
                    else Ui.tr("Gravação parou antes", "Recording stopped early"))
            }
        }

        /** Stops recording `id` (what's recorded so far stays). */
        @JvmStatic
        fun stop(c: Context, id: String?) {
            try {
                c.startService(Intent(c, RecordService::class.java).setAction(STOP).putExtra(EXTRA_ID, id))
            } catch (e: RuntimeException) {
                AppLog.w("live: couldn't stop a recording: " + e.message)
            }
        }

        /** `address` opened, sent on as often as the provider says (from http to https too, which Android doesn't do by itself). */
        @Throws(IOException::class)
        private fun open(address: String, readMs: Int): HttpURLConnection {
            var url = URL(address)
            var hops = 0
            while (true) {
                val conn = url.openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 10_000
                conn.readTimeout = readMs
                conn.setRequestProperty("User-Agent", Live.USER_AGENT)
                val code = conn.responseCode
                val to = if (code >= 301 && code <= 308 && code != 304) conn.getHeaderField("Location") else null
                if (to == null || hops >= 5) return conn
                conn.disconnect()
                url = URL(url, to)
                hops++
            }
        }

        /** Which of `ids` (the best first) after `now`: the best not tried yet; all tried, the one after it. Pure. */
        @JvmStatic
        fun nextSource(ids: List<Int>, now: Int, tried: MutableSet<Int>): Int {
            for (i in ids.indices) if (!tried.contains(ids[i])) return i
            tried.clear()
            tried.add(now)
            return (ids.indexOf(now) + 1) % ids.size
        }

        /** Versions `ids` as a recording tries them: the one it came from well, its own, the rest; the failing ones last. Pure. */
        @JvmStatic
        fun order(ids: List<Int>, own: Int, from: Int, bad: Set<Int>): MutableList<Int> {
            val out: MutableList<Int> = ArrayList(ids)
            Collections.sort(out) { a, b -> Integer.compare(rank(a, own, from, bad), rank(b, own, from, bad)) }
            return out
        }

        private fun rank(id: Int, own: Int, from: Int, bad: Set<Int>): Int {
            return if (id == from && from != 0) 0 else (if (bad.contains(id)) 10 else 0) + (if (id == own) 1 else 2)
        }
    }
}
