@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.live

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The channel that goes on playing as you move between Live TV and the rest of Glassio (Settings › Keep the channel
 * playing). Live TV already plays a channel through the TV's own buffer (LiveTimeshift): leaving, it leaves that buffer
 * here, still filling from the one connection, and the home screen plays from it in its small window; coming back, Live
 * TV takes it on again. The provider never sees a second stream, or the first one closed and opened. In Live TV's
 * process; nobody coming for it, it's closed after GRACE_MS.
 */
internal object LiveKeep {
    /** How long a stream left here waits for the home screen, or for Live TV once the home screen let go. */
    const val GRACE_MS = 6_000L
    /** The one taking over starts this far behind the newest, so it plays at once and doesn't run out; and no further. */
    private const val NEAR_MS = 4_000L
    private const val FAR_MS = 60_000L
    /**
     * The one taking over starts from this far ahead of what's playing: by the time that comes it's ready, and the one
     * that had it plays until then, so nothing is missed or heard twice. And more, the more there is to run through.
     */
    private const val HOME_LEAD_MS = 760L
    private const val LIVE_LEAD_MS = 740L
    /** Told to go, a player is going this much later (measured): Live TV's, its picture tied to the sound, the longer. */
    private const val HOME_GO_MS = 10L
    private const val LIVE_GO_MS = 80L
    /** What more it needs to run unseen through `skip` ms of picture first. Pure. */
    @JvmStatic
    fun leadMore(skip: Long): Long = skip / 5
    /** The longest the one that had it plays on, should the other never start. */
    const val TRAIL_MS = 2_500L
    private const val FILE = "live_keep.json"
    /** A note older than this is another time's. */
    private const val NOTE_FRESH_MS = 4_000L

    /** `at`: the moment on screen when Live TV left it (the stream's clock), `since`: when that was (uptime). */
    private class Held(val shift: LiveTimeshift, val url: String, var at: Long, var since: Long, val overlap: Boolean) {
        /** The same moment in the sound's own time (LiveStamp); -1: not known. */
        var stamp = -1L
        /** The home screen plays it on until Live TV has it. */
        var handing = false
        /** Live TV still has it too (it's leaving): not this one's to close. */
        var lent = false
    }

    private val main = Handler(Looper.getMainLooper())
    private var held: Held? = null
    private var turn = 0
    /** Whether the home screen plays from it now (then it isn't timed). */
    private var used = false
    /** Several channels at once (Multiview) need the account's streams: nothing is kept. */
    @JvmField @Volatile var blocked = false

    /** Whether a channel left now can be kept. Pure. */
    @JvmStatic
    fun keepable(on: Boolean, screenOn: Boolean, throughBuffer: Boolean, atLive: Boolean, guarded: Boolean, blocked: Boolean): Boolean =
        on && screenOn && throughBuffer && atLive && !guarded && !blocked

    /** Live TV goes: its buffer `shift` of `url`, still filling, left here. */
    @JvmStatic
    fun hold(shift: LiveTimeshift, url: String, at: Long, stamp: Long, overlap: Boolean) {
        shift.onDrop = null       // Live TV's screen, which goes
        synchronized(this) {
            val h = held
            if (h != null && h.shift === shift) {
                h.lent = false       // lent already (the home screen may be playing it): its own now
            } else {
                close(h)
                held = Held(shift, url, at, SystemClock.uptimeMillis(), overlap).also { it.stamp = stamp }
                used = false
            }
            if (!used) expireSoon()
        }
        AppLog.w("live: the channel is kept playing for the home screen")
    }

    /**
     * Live TV is on its way out: its buffer can be read already, so the home screen has the channel ready as it shows
     * (both read the same files). Live TV's still, until hold() or unlend().
     */
    @JvmStatic
    fun lend(shift: LiveTimeshift, url: String, at: Long, stamp: Long, overlap: Boolean) = synchronized(this) {
        close(held)
        held = Held(shift, url, at, SystemClock.uptimeMillis(), overlap).also { it.lent = true; it.stamp = stamp }
        used = false
        turn++
        Unit
    }

    /** Live TV stays after all, or goes without keeping it: no longer read here. */
    @JvmStatic
    fun unlend() = synchronized(this) {
        if (held?.lent == true) { held = null; used = false; turn++ }
    }

    private fun close(h: Held?) {
        if (h != null && !h.lent) h.shift.stop()
    }

    /**
     * Where to go on from: the moment that would be on screen now had it never stopped, with a little in hand and never
     * far behind. Pure.
     */
    @JvmStatic
    fun goOnAt(at: Long, passed: Long, oldest: Long, newest: Long): Long =
        (at + passed).coerceIn(newest - FAR_MS, newest - NEAR_MS).coerceAtLeast(oldest)

    /**
     * Whether two players can have the channel for a moment: sound decoded here can come from both; sound sent on as it is
     * (Dolby) has only the one way out. Pure.
     */
    @JvmStatic
    fun overlaps(sound: String?): Boolean = (sound == null || sound in DECODED)
    private val DECODED = setOf("audio/mp4a-latm", "audio/mpeg", "audio/mpeg-L2", "audio/mpeg-L1")

    /**
     * Where the one taking over starts: byte `offset` of the buffer (moment `time`, `zero` in the sound's own time), shown
     * from `skip` ms into it, to be playing at `start` (uptime; 0: as soon as it can, from its beginning).
     */
    class Join(val shift: LiveTimeshift, val offset: Long, val time: Long, val zero: Long, val skip: Long, val start: Long)

    private fun joinOf(h: Held, overlap: Boolean, lead: Long, go: Long): Join {
        val now = SystemClock.uptimeMillis()
        val passed = now - h.since
        if (overlap && h.stamp >= 0) {
            // Exactly the moment that will be on by then, reached from the last whole picture before it.
            val stamp = h.stamp + passed + lead
            val at = h.at + passed + lead
            val entry = if (at + 1000 > h.shift.newest()) null else h.shift.entryBefore(at, stamp)
            if (entry != null) {
                val more = leadMore(stamp - entry[1])
                val start = now + lead + more - go
                return Join(h.shift, entry[0], h.shift.timeAt(entry[0]), entry[1], stamp - entry[1] + more, start)
            }
        }
        val offset = h.shift.offsetAt(goOnAt(h.at, passed, h.shift.oldest(), h.shift.newest()))
        return Join(h.shift, offset, h.shift.timeAt(offset), h.shift.entryAt(offset)?.zero ?: -1, 0, 0)
    }

    /** The home screen plays it, from moment `time`: Live TV's own player has nothing left to do. */
    fun playing(time: Long, stamp: Long) {
        synchronized(this) {
            val h = held ?: return
            h.at = time
            h.stamp = stamp
            h.since = SystemClock.uptimeMillis()
        }
        main.post { endTrail() }
    }

    /** Live TV is opening: the home screen plays it on until then. */
    fun handing() = synchronized(this) { held?.handing = true; Unit }

    /** Live TV's player, its screen gone, sounding until the home screen's has started (or for a moment at most). Main thread. */
    private var trail: androidx.media3.exoplayer.ExoPlayer? = null

    /** Live TV's screen goes: its player `p` is let go, once the home screen's is playing if that's on its way. Main thread. */
    @JvmStatic
    fun trail(p: androidx.media3.exoplayer.ExoPlayer) {
        endTrail()
        if (!synchronized(this) { used && held?.overlap == true } || !p.isPlaying) {
            p.release()
            return
        }
        p.clearVideoSurface()
        trail = p
        main.postDelayed({ if (trail === p) endTrail() }, TRAIL_MS)
    }

    private fun endTrail() {
        trail?.release()
        trail = null
    }

    /** Live TV's again: the buffer, when it's still `url`'s and running; anything else kept is closed. Main thread. */
    @JvmStatic
    fun take(url: String): Join? {
        endTrail()
        synchronized(this) {
            val h = held ?: return null
            val join = joinOf(h, h.overlap && h.handing, LIVE_LEAD_MS, LIVE_GO_MS)
            held = null
            used = false
            turn++
            if (h.lent) return null
            if (h.url == url && h.shift.failure() == null) return join
            h.shift.stop()
            return null
        }
    }

    @JvmStatic
    fun has(): Boolean = synchronized(this) { held != null }

    /** The kept stream, for the home screen to play from; null when there's none (yet). */
    fun use(again: Long): Join? = synchronized(this) {
        val h = held ?: return null
        if (!h.shift.started()) return null
        used = true
        turn++
        if (again >= 0) Join(h.shift, again, 0, -1, 0, 0) else joinOf(h, h.overlap, HOME_LEAD_MS, HOME_GO_MS)
    }

    /** The home screen let go: Live TV may be about to take it on; else it's closed. */
    fun left() {
        synchronized(this) { used = false; held?.handing = false; if (held != null) expireSoon() }
        main.post { endTrail() }
    }

    @JvmStatic
    fun drop() {
        synchronized(this) {
            val h = held ?: return
            held = null
            used = false
            turn++
            close(h)
        }
        main.post { endTrail() }
        AppLog.w("live: the kept channel is closed")
    }

    private fun expireSoon() {
        val mine = ++turn
        main.postDelayed({ if (synchronized(this) { mine == turn && !used }) drop() }, GRACE_MS)
    }

    // MARK: - Told to the home screen

    /** Live TV goes with `ch` kept: a note for the home screen, if that's what comes next. Any thread but the screen's. */
    @JvmStatic
    fun note(c: Context, ch: Xtream.Channel) {
        try {
            Xtream.write(File(c.filesDir, FILE), JSONObject().put("name", ch.name ?: "").put("logo", ch.logo ?: "")
                .put("channel", ch.id).put("at", SystemClock.elapsedRealtime()).toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't tell the home screen of the kept channel")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't tell the home screen of the kept channel")
        }
    }

    /** The home screen's side: the channel just left playing, or null. Read once. Blocking. */
    @JvmStatic
    fun takeNote(c: Context): LiveHome.Mini? {
        val f = File(c.filesDir, FILE)
        if (!f.exists()) return null
        try {
            FileInputStream(f).use { input ->
                val o = JSONObject(Xtream.read(input))
                if (!fresh(o.optLong("at"), SystemClock.elapsedRealtime())) return null
                val m = LiveHome.Mini()
                m.kept = true
                m.name = o.optString("name")
                m.logo = o.optString("logo")
                m.channel = o.optInt("channel", -1)
                return if (m.channel < 0) null else m
            }
        } catch (e: IOException) {
            return null
        } catch (e: JSONException) {
            return null
        } finally {
            f.delete()
        }
    }

    /** Whether a note written at `at` is about the screen just left. Pure. */
    @JvmStatic
    fun fresh(at: Long, now: Long): Boolean = now - at in 0..NOTE_FRESH_MS

    /** Settings › Keep the channel playing, as Live TV's process reads it. */
    @JvmStatic
    @Suppress("DEPRECATION")
    fun on(c: Context): Boolean = c.applicationContext.getSharedPreferences("glass", Context.MODE_MULTI_PROCESS).getBoolean("keepPlaying", true)
}

/**
 * Gives the home screen's process the kept stream (LiveKeep), as a pipe of its bytes; bound while the small window plays
 * it, which also keeps Live TV's process running. Not exported.
 */
class LiveKeepService : Service() {
    private val wanted = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!LiveKeep.has()) return
            if (i.getBooleanExtra(LiveStreams.EXTRA_ONLY, false)) {      // how many streams are in use
                resultCode = resultCode + 1
                return
            }
            AppLog.w("live: a recording needs the stream: the kept channel goes")
            LiveKeep.drop()
        }
    }

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                OPEN -> {
                    val again = data.readLong()       // the same place once more (the player reads it from its start again)
                    val join = LiveKeep.use(again)
                    val pipe = if (join == null) null else ParcelFileDescriptor.createPipe()
                    reply?.writeInt(if (pipe == null) 0 else 1)
                    if (pipe == null) return true
                    pump(join!!, pipe[1])
                    for (v in longArrayOf(join.offset, join.time, join.zero, join.skip, join.start)) reply!!.writeLong(v)
                    pipe[0].writeToParcel(reply!!, android.os.Parcelable.PARCELABLE_WRITE_RETURN_VALUE)
                    return true
                }
                PLAYING -> {
                    LiveKeep.playing(data.readLong(), data.readLong())
                    return true
                }
                HANDING -> {
                    LiveKeep.handing()
                    return true
                }
                CLOSE -> {
                    LiveKeep.drop()
                    return true
                }
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(wanted, IntentFilter(LiveStreams.WANTED), null, null, if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_NOT_EXPORTED else 0)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        LiveKeep.left()
        return false
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(wanted)
        } catch (ignored: IllegalArgumentException) {
        }
        super.onDestroy()
    }

    /** The stream's bytes from where the home screen joins, then as they come, until the other end closes (or the stream does). */
    private fun pump(join: LiveKeep.Join, end: ParcelFileDescriptor) {
        Thread({
            val source = join.shift.sources().createDataSource()
            val buffer = ByteArray(1 shl 16)
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(end).use { out ->
                    source.open(DataSpec(Uri.parse("timeshift:${join.offset}")))
                    while (true) {
                        val n = source.read(buffer, 0, buffer.size)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
            } catch (ignored: IOException) {      // the window closed
            } finally {
                try {
                    source.close()
                } catch (ignored: IOException) {
                }
            }
        }, "live-keep").start()
    }

    companion object {
        const val OPEN = IBinder.FIRST_CALL_TRANSACTION
        const val CLOSE = IBinder.FIRST_CALL_TRANSACTION + 1
        /** The home screen's player is going, from the moment given. */
        const val PLAYING = IBinder.FIRST_CALL_TRANSACTION + 2
        /** The home screen opens Live TV and plays on until it's there. */
        const val HANDING = IBinder.FIRST_CALL_TRANSACTION + 3
    }
}

/** The home screen's end of the kept stream: bound to LiveKeepService while its small window plays it. */
class KeptStream(context: Context) : ServiceConnection {
    /** Where it's joined: {offset, moment, the sound's own time there, how far into it, when to be playing (uptime; 0: at once)}. */
    @Volatile private var join: LongArray? = null
    /** Opened by join(), for the player's first read. */
    @Volatile private var first: ParcelFileDescriptor? = null

    /** Asks for the stream: {how far into it to start (ms), when to be playing (uptime; 0: at once)}. Blocking. */
    @Throws(IOException::class)
    fun join(): LongArray {
        if (join == null) first = open(-1)
        return joined!!
    }

    /** What join() said; null: not asked yet. */
    val joined: LongArray? get() = join?.let { longArrayOf(it[3], it[4]) }

    private val app = context.applicationContext
    private val ready = CountDownLatch(1)
    @Volatile private var remote: IBinder? = null
    @Volatile private var bound = false

    init {
        // Told off the screen's thread where it can be: that one is busy just then, the home screen coming up.
        val service = Intent(app, LiveKeepService::class.java)
        bound = if (Build.VERSION.SDK_INT >= 29) app.bindService(service, Context.BIND_AUTO_CREATE, { it.run() }, this)
            else app.bindService(service, this, Context.BIND_AUTO_CREATE)
    }

    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
        remote = service
        ready.countDown()
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        remote = null
    }

    /** The stream's bytes from now on (or from `again`, the same ones once more); Live TV may only just be leaving it, so asked again for a moment. Blocking. */
    @Throws(IOException::class)
    private fun open(again: Long): ParcelFileDescriptor {
        if (!bound || !ready.await(3, TimeUnit.SECONDS)) throw IOException("Live TV isn't there")
        val until = SystemClock.uptimeMillis() + 3_000
        while (true) {
            val r = remote ?: throw IOException("Live TV went")
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeLong(again)
                r.transact(LiveKeepService.OPEN, data, reply, 0)
                if (reply.readInt() == 1) {
                    val got = LongArray(5) { reply.readLong() }
                    if (again < 0) join = got
                    return ParcelFileDescriptor.CREATOR.createFromParcel(reply)
                }
            } catch (e: RemoteException) {
                throw IOException("Live TV went")
            } finally {
                data.recycle()
                reply.recycle()
            }
            if (SystemClock.uptimeMillis() > until) throw IOException("nothing kept")
            SystemClock.sleep(60)
        }
    }

    private fun tell(what: Int, moment: Long = 0, stamp: Long = -1) {
        val r = remote ?: return
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeLong(moment)
            data.writeLong(stamp)
            r.transact(what, data, reply, 0)
        } catch (ignored: RemoteException) {
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /** Its player is going, `played` ms from where the stream was opened. */
    fun playing(played: Long) {
        val j = join ?: return
        tell(LiveKeepService.PLAYING, j[1] + played, if (j[2] < 0) -1 else j[2] + played)
    }

    /** Live TV is opening on it: played on here until then. */
    fun handing() = tell(LiveKeepService.HANDING)

    /** Let go: Live TV may take it on (`close`: nobody will, closed now, before another channel is asked for). */
    fun release(close: Boolean) {
        if (close) tell(LiveKeepService.CLOSE)
        first?.close()
        first = null
        if (!bound) return
        bound = false
        try {
            app.unbindService(this)
        } catch (ignored: IllegalArgumentException) {
        }
    }

    /** The player's source. */
    fun source(): androidx.media3.datasource.DataSource = object : BaseDataSource(true) {
        private var input: ParcelFileDescriptor.AutoCloseInputStream? = null
        private var uri: Uri? = null

        override fun open(spec: DataSpec): Long {
            transferInitializing(spec)
            uri = spec.uri
            input = ParcelFileDescriptor.AutoCloseInputStream(first?.also { first = null } ?: this@KeptStream.open((join?.get(0) ?: -1) + spec.position))
            transferStarted(spec)
            return C.LENGTH_UNSET.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val n = input!!.read(buffer, offset, length)
            if (n < 0) return C.RESULT_END_OF_INPUT
            bytesTransferred(n)
            return n
        }

        override fun getUri(): Uri? = uri

        override fun close() {
            val i = input ?: return
            input = null
            try {
                i.close()
            } finally {
                transferEnded()
            }
        }
    }
}
