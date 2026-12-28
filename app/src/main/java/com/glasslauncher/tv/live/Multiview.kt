@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.live

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import org.json.JSONException
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Multiview (TiviMate's): two to four channels at once, in a grid (two side by side, one large and two small, or
 * two by two), or picture-in-picture. The arrow keys move between the boxes; the focused one has the sound and a white
 * frame. OK opens a box full screen (or picks its channel, as set), the channel buttons change it, OK held (or Menu) offers
 * the rest: reconnecting, the sound kept there, changing places, the layout, saved views and a wall of your teams' live
 * matches; Back closes. A box that stops tries again a few times, then says why, with what can be done.
 * Never more boxes than the account may stream at once.
 * Measurements in a 1920×1080 space (k = width / 1920).
 */
internal class Multiview : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val io: ExecutorService = LiveSave.worker()
    private lateinit var root: FrameLayout
    private lateinit var grid: Grid
    private var lineup: Xtream.Lineup? = null
    private val boxes: MutableList<Box> = ArrayList()
    private var layout = 2
    private var focus = 0
    private var allowed = MAX_BOXES
    /** Picture-in-picture: two boxes, the second small over the first. */
    private var pip = false
    private var unlocked = false
    private var okDown = false
    private var okHeld = false

    /** One box: its channel (null: empty), its player and surface, what it says (loading, an error). */
    private class Box {
        var channel: Xtream.Channel? = null
        var player: ExoPlayer? = null
        /**
         * Where its picture goes: drawn with the page by the graphics chip (a TextureView), or on the TV's own video layer
         * (a SurfaceView, `layer`). Many TVs have only one of those (this one: "max layers: 1"): with every box on it, the
         * others decoded every frame and showed none. A 4K box has it, which the graphics chip can't keep up with.
         */
        var surface: View? = null
        var layer = false
        /** It turned out to be 4K (its name didn't say). */
        var wide = false
        /** Said that 4K can stutter here. */
        var told = false
        /** The picture's shape, width over height (0: not known). */
        var shape = 0f
        var status = ""
        var tried = false      // the other format, once
        /** Tries again after it dropped, and when it last began to play. */
        var again = 0
        var readyAt: Long = 0
        /** Its player decodes on the video chip; else in software. */
        var hw = false
        /** The chip refused this box: software from then on. */
        var refused = false
        var format: String? = null
        var onNow: Xtream.Program? = null
        /** When what's on was last asked; and whether it has come (the age lock waits for it). */
        var onNowAt = 0L
        var onNowKnown = false
        /** Why it stopped for good ("" while it plays or tries), over its buttons: the account's streams, the chip. */
        var problem = ""
        var limit = false
        var noRoom = false
        var waitFree = false
        var button = 0
        /** When it tries again (uptime), 0: not waiting to. */
        var retryAt: Long = 0
        /** The version of a merged channel picked here, or null: the best. */
        var version: Xtream.Channel? = null
        var source: Xtream.Channel? = null
        /** What it had drawn, when that last changed (the freeze check). */
        var drawn = 0
        var movedAt: Long = 0
        var score = ""
        var testFrozen = false
    }

    /** The box that keeps the sound while the focus moves, or null: the focused one. */
    private var soundOn: Box? = null
    private var freshenedAt: Long = 0

    override fun onCreate(state: Bundle?) {
        LiveKeep.blocked = true      // its channels need the account's streams
        LiveKeep.drop()
        super.onCreate(state)
        LiveTheme.load(this)
        Ui.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this)
        root.background = Ground()
        grid = Grid(this)
        root.addView(grid, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        TestHook.register(this, testHook)
        unlocked = intent.getBooleanExtra(EXTRA_UNLOCKED, false)
        val first = intent.getIntExtra(EXTRA_CHANNEL, -1)
        for (i in 0 until MAX_BOXES) boxes.add(Box())
        val app = applicationContext
        io.execute {
            var saved = Xtream.saved(app)
            if (saved != null) {        // as Live TV shows them: the edits and groups made by hand, a Kids profile's channels only
                LiveChannelEdits.apply(app, saved)
                LiveGroups.apply(app, saved)
                if (LiveProfiles.kids(app)) saved = LiveProfiles.kidsOnly(app, saved)
            }
            val l = saved
            val max = Xtream.maxConnections(app)
            val recs = LiveStreams.recording(app)
            main.post(Runnable {
                if (isFinishing) return@Runnable
                lineup = l
                allowed = Math.max(1, Math.min(MAX_BOXES, max))
                AppLog.w("multiview: the account allows $max streams at once")
                if (allowed < 2) {
                    grid.say(Ui.tr("Seu provedor permite só um canal por vez.", "Your provider allows only one stream at a time."))
                }
                // Glassio 3: the 2×2 grid, the empty boxes ready for a channel (they play nothing until one's chosen).
                layout = Math.max(1, Math.min(if (LiveTheme.cinema()) 4 else 2, allowed))
                reserve(recs)
                val ch = l?.find(first)
                if (ch != null) setChannel(0, ch)
                val second = intent.getIntExtra(EXTRA_SECOND, -1)     // the test broadcast's second box, by number
                if (second >= 0 && l != null) for (c in l.all()) if (c.num == second) setChannel(1, c)
                relayout()
            })
        }
    }

    /** What records, each using one of the account's streams: a box each at the end, in use. */
    private var reserved: List<LiveRecordings.Rec> = ArrayList()
    private var streams = 0

    private fun reserve(recs: List<LiveRecordings.Rec>) {
        if (LiveOptions.streamLimit(this) == LiveOptions.LIMIT_OFF) return
        if (streams == 0) streams = allowed
        reserved = recs
        allowed = Math.max(0, streams - recs.size)
        for (i in allowed until MAX_BOXES) {
            val b = boxes[i]
            stop(b)
            clear(b)
            b.channel = null
            b.score = ""
            b.status = b.score
            if (soundOn === b) soundOn = null
        }
        if (allowed == 0) grid.say(Ui.tr("Todos os canais estão gravando", "All your streams are recording"))
        grid.invalidate()
    }

    /** The recording using box `i`, or null. */
    private fun using(i: Int): LiveRecordings.Rec? {
        return if (i >= allowed && i - allowed < reserved.size) reserved[i - allowed] else null
    }

    /** A recording about to start by itself: the last box goes, a moment before. */
    private val streamWanted: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            var playing: Boolean
            var n = 0
            for (b in boxes) if (b.player != null) n++
            if (i.getBooleanExtra(LiveStreams.EXTRA_ONLY, false)) {
                resultCode = resultCode + n
                return
            }
            playing = n > 0
            if (!playing || LiveOptions.streamLimit(c) != LiveOptions.LIMIT_ASKS) return
            resultCode = Activity.RESULT_FIRST_USER
            var it: LiveSchedule.Item? = null
            try {
                it = LiveSchedule.Item.of(JSONObject(i.getStringExtra(LiveStreams.EXTRA_ITEM)!!))
            } catch (ignored: JSONException) {
            } catch (ignored: NullPointerException) {
            }
            val title = if (it == null) "" else if (it.title.isEmpty()) it.ch!!.name else it.title
            grid.say(Ui.tr("Gravação em 20 s: ", "Recording in 20 s: ") + title + Ui.tr(". O último quadro fecha.", ". The last box closes."))
            main.postDelayed({ if (!isFinishing) reserve(LiveStreams.recording(this@Multiview)) }, LiveStreams.LET_GO_MS)
        }
    }

    /** A Kids profile's watching counts here too; its time over (or bedtime), back to Live TV, which says so. */
    private var familyLast: Long = 0
    private val family: Runnable = object : Runnable {
        override fun run() {
            val c: Context = this@Multiview
            if (LiveFamily.on(c) && LiveProfiles.kids(c)) {
                val now = System.currentTimeMillis()
                val id = LiveProfiles.active(c).id
                var watching = false
                for (b in boxes) watching = watching or (b.player != null && b.player!!.isPlaying)
                if (watching) LiveFamily.add(c, id, now, LiveFamily.tick(familyLast, now))
                familyLast = if (watching) now else 0
                if (LiveFamily.stopNow(c, id, now) != LiveFamily.NONE) {
                    finish()
                    return
                }
            }
            main.postDelayed(this, 15_000)
        }
    }

    /** On the screen: nothing plays before or after that (a late answer or a retry would play unseen). */
    private var shown = false

    /** The phone remote: that it's on, and its search. */
    private val phone by lazy {
        PhoneLink.Line(this) { _, _ ->
            org.json.JSONObject().put("mode", "app").put("title", "Multiview").also { o ->
                com.glasslauncher.tv.data.PhonePad.now()?.let { o.put("typing", com.glasslauncher.tv.data.PhonePad.json(it)) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        phone.open()
        shown = true
        familyLast = 0
        main.removeCallbacks(family)
        main.post(family)
        main.removeCallbacks(watch)
        main.postDelayed(watch, 3000)
        LiveScores.get(this).watch(scores)
        registerReceiver(streamWanted, IntentFilter(LiveStreams.WANTED), null, null,
            if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_NOT_EXPORTED else 0)
    }

    /** Leaving: the streams go first, so Live TV finds one free (and the chip). */
    override fun finish() {
        shown = false
        for (b in boxes) stop(b)
        super.finish()
    }

    override fun onStop() {
        phone.close()
        shown = false
        try {
            unregisterReceiver(streamWanted)
        } catch (ignored: IllegalArgumentException) {
        }
        main.removeCallbacks(family)
        main.removeCallbacks(watch)
        LiveScores.get(this).unwatch(scores)
        for (b in boxes) {
            stop(b)
            clear(b)
        }
        super.onStop()
    }

    override fun onRestart() {
        super.onRestart()
        shown = true
        for (i in 0 until layout) if (boxes[i].channel != null) start(boxes[i])
    }

    override fun onDestroy() {
        LiveKeep.blocked = false
        picker?.dismiss()
        io.shutdownNow()
        try {
            unregisterReceiver(testHook)
        } catch (ignored: IllegalArgumentException) {
        }
        super.onDestroy()
    }

    // MARK: - When a box stops

    /** Nothing wrong with it (any more). */
    private fun clear(b: Box) {
        b.problem = ""
        b.waitFree = false
        b.noRoom = false
        b.limit = false
        b.button = 0
        b.retryAt = 0
        b.movedAt = 0
        b.drawn = 0
        b.testFrozen = false
    }

    /** It stopped for good: why, with what can be done about it. */
    private fun fail(b: Box, why: String) {
        stop(b)
        b.retryAt = 0
        b.status = ""
        b.problem = why
        b.button = 0
        AppLog.w("multiview: " + (if (b.channel == null) "" else b.channel!!.name + ": ") + why)
        if (boxes.indexOf(b) == focus) LiveSpeech.say(grid, why)
        grid.invalidate()
    }

    /** Its own stream closed, then opened again after a moment (the provider still counts the old one). */
    private fun freshen(b: Box, why: String) {
        AppLog.w("multiview: " + (if (b.channel == null) "" else b.channel!!.name + ": ") + why + ", again")
        freshenedAt = SystemClock.uptimeMillis()
        if (!tryAgain(b)) fail(b, Ui.tr("O canal não responde", "No answer from the channel"))
    }

    /** Pressed: from the first try again. */
    private fun reconnect(b: Box) {
        if (b.channel == null) return
        stop(b)
        clear(b)
        b.again = 0
        b.tried = false
        b.status = "…"
        main.postDelayed({
            if (b.channel != null && b.player == null && b.problem.isEmpty() && boxes.indexOf(b) < layout) start(b)
        }, 1500)
        grid.invalidate()
    }

    private fun versions(b: Box): MutableList<Xtream.Channel> {
        val all = if (b.channel == null) null else LiveMerge.inOrder(b.channel!!)
        return all ?: ArrayList()
    }

    /** The version after the one that stopped; or, with no room on the chip, a lighter one (null: none). */
    private fun otherVersion(b: Box): Xtream.Channel? {
        val all = versions(b)
        if (b.noRoom) {
            var best: Xtream.Channel? = null
            for (s in all) {
                if (b.source != null && LiveMerge.need(s) < LiveMerge.need(b.source!!) && (best == null || LiveMerge.need(s) > LiveMerge.need(best))) best = s
            }
            return best
        }
        if (all.size < 2) return null
        var at = -1
        for (i in all.indices) if (b.source != null && all[i].id == b.source!!.id) at = i
        return all[(at + 1) % all.size]
    }

    /** The buttons of a box that stopped: {text, what it does}. */
    private fun buttons(b: Box): MutableList<Array<Any>> {
        val out: MutableList<Array<Any>> = ArrayList()
        if (b.waitFree) out.add(arrayOf(Ui.tr("Esperando um canal livre", "Waiting for a stream"), Runnable { reconnect(b) }))
        else if (b.limit) {
            out.add(arrayOf(Ui.tr("Tentar quando houver", "Try when one is free"), Runnable {
                b.waitFree = true
                grid.invalidate()
            }))
        } else {
            out.add(arrayOf(Ui.tr("Reconectar", "Reconnect"), Runnable { reconnect(b) }))
        }
        val other = otherVersion(b)
        if (other != null) {
            out.add(arrayOf(if (b.noRoom) Ui.tr("Versão mais leve", "Lighter version") else Ui.tr("Outra versão", "Another version"), Runnable {
                b.version = other
                b.refused = false
                reconnect(b)
            }))
        }
        out.add(arrayOf(Ui.tr("Trocar o canal", "Change the channel"), Runnable { pick(boxes.indexOf(b)) }))
        return out
    }

    /** Every few seconds: the boxes standing still, those waiting for a stream, the scores. */
    private val watch: Runnable = object : Runnable {
        override fun run() {
            val up = SystemClock.uptimeMillis()
            val check = LiveOptions.multiFreeze(this@Multiview)
            var playing = 0
            for (b in boxes) if (b.player != null) playing++
            for (b in boxes) {
                val most = if (streams > 0) streams else allowed
                if (b.waitFree && playing + LiveStreams.recording(this@Multiview).size < most && up - freshenedAt > 15_000) {
                    freshenedAt = up
                    b.waitFree = false
                    reconnect(b)
                    continue
                }
                val show = b.onNow
                if (b.channel != null && show != null && show.end <= System.currentTimeMillis() && up - b.onNowAt > 60_000) loadOnNow(b, b.channel!!)      // over: the next one
                val player = b.player
                if (player == null || b.channel == null || !b.problem.isEmpty() || b.retryAt > 0) continue
                val state = player.playbackState
                val n = player.videoDecoderCounters
                val drawn = if (n == null) player.currentPosition.toInt() else n.renderedOutputBufferCount + n.skippedOutputBufferCount + n.droppedBufferCount
                if (!b.testFrozen && (drawn != b.drawn || b.movedAt == 0L)) {
                    b.drawn = drawn
                    b.movedAt = up
                }
                if (check && player.playWhenReady && up - freshenedAt > 8_000 &&
                    LiveMultiRules.frozen(state == Player.STATE_READY, b.readyAt > 0, b.movedAt, up)) freshen(b, "the picture stands still")
            }
            readScores()
            main.postDelayed(this, 3000)
        }
    }

    private val scores: LiveScores.Listener = object : LiveScores.Listener {
        override fun changed() {
            readScores()
        }

        override fun goal(s: LiveScores.Score, forHome: Boolean) {
            readScores()
        }
    }

    private fun readScores() {
        var new_ = false
        val all = LiveScores.get(this)
        for (b in boxes) {
            var t = ""
            if (b.channel != null && b.onNow != null && all.any()) {
                val s = all.forTitle(Xtream.fold(b.onNow!!.title))
                if (s != null && s.state != "pre") t = s.homeScore.toString() + " – " + s.awayScore + (if (s.state == "in") "  ·  " + s.clock else "  ·  FT")
            }
            if (t != b.score) {
                b.score = t
                new_ = true
            }
        }
        if (new_) grid.invalidate()
    }

    /** TestHook: box `multibox` dropped, failed, frozen or at the limit (`multitest`). */
    private val testHook: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val what = i.getStringExtra("multitest")
            val at = i.getIntExtra("multibox", 0)
            if (what == null || at >= boxes.size || boxes[at].channel == null) return
            val b = boxes[at]
            if (what == "drop") freshen(b, "test")
            else if (what == "fail") fail(b, Ui.tr("O canal não responde", "No answer from the channel"))
            else if (what == "freeze") b.testFrozen = true
            else if (what == "limit") {
                fail(b, atLimit())
                b.limit = true
            } else if (what == "room") {
                fail(b, Ui.tr("A TV não toca mais um ao mesmo tempo", "The TV can't play another one at once"))
                b.noRoom = true
            }
        }
    }

    private fun atLimit(): String {
        val recs = LiveStreams.recording(this)
        return Ui.tr("O limite de canais do provedor foi atingido", "Your provider's stream limit is reached") +
            (if (recs.isEmpty()) "" else "  ·  " + LiveStreams.uses(recs, null))
    }

    // MARK: - The grid

    /** Box `i`'s place on screen (1920 space) in the current layout, small while a channel is picked. */
    private fun place(layout: Int, i: Int, out: RectF) {
        full(layout, i, out)
        small?.shrink(out)
    }

    private fun full(layout: Int, i: Int, out: RectF) {
        if (pip) {
            val at = LiveMultiRules.placePip(i)
            out.set(at[0], at[1], at[2], at[3])
        } else if (layout <= 1) {
            out.set(160f, 90f, 1760f, 990f)
        } else if (layout == 2) {
            val w = 924f
            val h = 520f
            val y = 280f
            out.set(24 + i * (w + 24), y, 24 + i * (w + 24) + w, y + h)
        } else if (layout == 3) {
            if (i == 0) out.set(24f, 191f, 1264f, 889f)
            else out.set(1288f, (191 + (i - 1) * 354).toFloat(), 1896f, (191 + (i - 1) * 354 + 344).toFloat())
        } else {
            // 16:9 boxes above the line of help at the foot.
            val w = 805f
            val h = 453f
            val x0 = 143f
            val y0 = 36f
            val gap = 24f
            val col = i % 2
            val row = i / 2
            out.set(x0 + col * (w + gap), y0 + row * (h + gap), x0 + col * (w + gap) + w, y0 + row * (h + gap) + h)
        }
    }

    /** The surfaces where the layout puts them; boxes beyond it stop. */
    private fun relayout() {
        val sw = root.width
        if (sw <= 0) {
            root.post { relayout() }
            return
        }
        val k = sw / 1920f
        val r = RectF()
        for (i in 0 until MAX_BOXES) {
            val b = boxes[i]
            if (i >= layout) {
                stop(b)
                b.channel = null
                if (b.surface != null) {
                    root.removeView(b.surface)
                    b.surface = null
                }
                continue
            }
            if (b.surface == null) dress(b)
            b.surface!!.translationZ = i.toFloat()      // the small picture above the big one, and all under the frames
            place(layout, i, r)
            val lp = b.surface!!.layoutParams as FrameLayout.LayoutParams
            lp.width = Math.round(r.width() * k)
            lp.height = Math.round(r.height() * k)
            lp.leftMargin = Math.round(r.left * k)
            lp.topMargin = Math.round(r.top * k)
            b.surface!!.layoutParams = lp
            fit(b, lp.width, lp.height)
        }
        grid.translationZ = MAX_BOXES.toFloat()
        focus = Math.min(focus, layout - 1)
        sound()
        grid.invalidate()
    }

    /** The boxes' corners, on their pictures too. */
    private val rounded = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) {
            o.setRoundRect(0, 0, v.width, v.height, (if (small == null) 18f else 12f) * root.width / 1920f * LiveTheme.rounding())
            o.alpha = 0f      // (no shadow)
        }
    }

    /** The box's surface, of the kind it's to have, given to its player. */
    private fun dress(b: Box) {
        val old = b.surface
        val lp = old?.layoutParams ?: FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.START)
        val v: View = if (b.layer) SurfaceView(this) else TextureView(this).apply {
            clipToOutline = true
            outlineProvider = rounded
        }
        v.alpha = 0f      // (nothing to show until its first picture)
        if (old != null) {
            v.translationZ = old.translationZ
            root.removeView(old)
        }
        b.surface = v
        root.addView(v, 0, lp)
        show(b)
    }

    private fun show(b: Box) {
        val v = b.surface
        if (v is SurfaceView) b.player?.setVideoSurfaceView(v) else if (v is TextureView) b.player?.setVideoTextureView(v)
    }

    /** The picture in its own shape in a box `w` × `h` (an old 4:3 channel isn't stretched). */
    private fun fit(b: Box, w: Int, h: Int) {
        val v = b.surface as? TextureView ?: return
        val s = LiveMultiRules.fit(b.shape, w.toFloat() / Math.max(1, h))
        v.setTransform(android.graphics.Matrix().apply { setScale(s[0], s[1], w / 2f, h / 2f) })
        v.invalidateOutline()
    }

    // MARK: - Playing

    private fun setChannel(i: Int, ch: Xtream.Channel) {
        val b = boxes[i]
        if (using(i) != null) {
            grid.say(Ui.tr("Em uso por uma gravação: ", "In use by a recording: ") + LiveStreams.name(using(i)!!))
            return
        }
        if (!unlocked && locked(ch)) {
            grid.say(Ui.tr("Este canal pede o PIN: abra-o na TV ao vivo.", "This channel asks for the PIN: open it in Live TV."))
            return
        }
        stop(b)
        b.channel = ch
        clear(b)
        b.version = null
        b.score = ""
        b.tried = false
        b.again = 0
        b.refused = false
        b.wide = false
        b.told = false
        b.shape = 0f
        val f = LiveOptions.format(this)
        b.format = if (f != LiveOptions.AUTO) f else if (lineup == null) "ts" else lineup!!.format
        b.onNow = null
        b.onNowKnown = false
        b.status = "…"
        start(b)
        loadOnNow(b, ch)
        grid.invalidate()
    }

    private fun locked(ch: Xtream.Channel): Boolean {
        if (LiveOptions.isLocked(this, ch.category)) return true
        if (ch.sources != null) for (s in ch.sources) if (LiveOptions.isLocked(this, s.category)) return true
        return false
    }

    /**
     * The age lock, as in Live TV: what's on is rated at or over it, so the box says so and doesn't play. While what's on
     * (or its rating) isn't known yet it waits: the answer starts it.
     */
    private fun ageStops(b: Box): Boolean {
        val age = if (unlocked) 0 else LiveFamily.lockAge(this)
        if (age <= 0) return false
        if (!b.onNowKnown) return true
        val ch = b.channel
        val rated = LiveTmdb.rating(this, b.onNow, Runnable { main.post { if (b.channel === ch) ageAgain(b) } })
        if (LiveRating.waitFor(age, rated)) {
            main.postDelayed({ if (b.channel === ch && b.player == null) ageAgain(b) }, LiveRating.WAIT_MS)
            if (SystemClock.uptimeMillis() - b.onNowAt < 2 * LiveRating.WAIT_MS) return true      // (not for ever: TMDB may not answer)
        }
        if (b.onNow == null || !LiveRating.locked(age, rated, LiveOptions.unratedNeedsPin(this))) return false
        fail(b, Ui.tr("Este canal pede o PIN: abra-o na TV ao vivo.", "This channel asks for the PIN: open it in Live TV."))
        return true
    }

    /** What's on in the box is known (or another show began): it plays, goes on, or stops for the age lock. */
    private fun ageAgain(b: Box) {
        if (!shown || !b.problem.isEmpty() || b.retryAt > 0) return
        if (b.player == null) start(b) else ageStops(b)
    }

    private fun start(b: Box) {
        if (!shown || b.channel == null || b.surface == null && boxes.indexOf(b) >= layout) return
        if (ageStops(b)) return
        if (b.player == null) {
            // Every box on the video chip (two at 1080p60 are decoded and drawn at full speed here; in software a box manages 7 fps).
            // With the setting off, the focused box only, and it moves with the focus.
            val allChip = LiveOptions.multiviewHardware(this)
            b.hw = LiveMultiRules.hardware(allChip, b.refused, boxes.indexOf(b), focus)
            if (b.hw && !allChip) {
                for (o in boxes) {
                    if (o !== b && o.player != null && o.hw) {     // it moves here: that one goes to software
                        stop(o)
                        val other = o
                        main.postDelayed({ if (other.channel != null && other.player == null) start(other) }, 600)
                    }
                }
            }
            val http = DefaultHttpDataSource.Factory().setUserAgent(Live.USER_AGENT)
                .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(10_000).setReadTimeoutMs(20_000)
            // Sound decoded here (no passthrough: the TV takes one such output at a time, and a box without its
            // output never moves on); the muted boxes take no sound at all (setSound).
            val renderers = object : DefaultRenderersFactory(this) {
                override fun buildAudioSink(c: Context, floatOutput: Boolean, params: Boolean): AudioSink? {
                    return DefaultAudioSink.Builder(c)
                        .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .setEnableFloatOutput(floatOutput).setEnableAudioTrackPlaybackParams(params).build()
                }
            }.setEnableDecoderFallback(true)
            if (!b.hw) {
                renderers.setMediaCodecSelector(MediaCodecSelector { mime, secure, tunneling ->
                    val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                    if (!mime.startsWith("video/")) return@MediaCodecSelector all
                    val soft: MutableList<MediaCodecInfo> = ArrayList()
                    for (i in all) if (i.softwareOnly) soft.add(i)
                    if (soft.isEmpty()) all else soft
                })
            }
            // No "stuck" check: with two decoders at once it misfires, and each retry opens one more stream
            // the provider counts (it then refuses them, HTTP 509).
            val player = ExoPlayer.Builder(this, renderers)
                .setStuckPlayingDetectionTimeoutMs(Int.MAX_VALUE)
                .setMediaSourceFactory(DefaultMediaSourceFactory(Xtream.resolving(this, DefaultDataSource.Factory(this, http))))
                .setLoadControl(LiveOptions.loadControl(LiveOptions.buffer(this)))
                .build()
            b.player = player
            show(b)
            val box = b
            player.addAnalyticsListener(object : AnalyticsListener {
                override fun onVideoDecoderInitialized(t: AnalyticsListener.EventTime, decoder: String, at: Long, took: Long) {
                    AppLog.w("multiview: " + (if (box.channel == null) "" else box.channel!!.name) + " decodes with " + decoder)
                }
            })
            player.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    if (box.player === player) box.surface?.alpha = 1f
                }

                override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                    if (box.player !== player || size.width <= 0 || size.height <= 0) return
                    if (size.width > 2000 && box.hw && !box.layer && layerFree(box)) {      // 4K after all: again, on the layer
                        box.wide = true
                        main.post { if (box.player === player) reconnect(box) }
                        return
                    }
                    box.shape = size.width * size.pixelWidthHeightRatio / size.height
                    val lp = box.surface?.layoutParams ?: return
                    fit(box, lp.width, lp.height)
                }

                override fun onPlaybackStateChanged(s: Int) {
                    if (s == Player.STATE_BUFFERING) box.status = "…"
                    else if (s == Player.STATE_READY) {
                        box.status = ""      // (an error's message stays)
                        if (box.readyAt == 0L) box.readyAt = SystemClock.uptimeMillis()
                    } else if (s == Player.STATE_ENDED) freshen(box, "the stream ended")      // live has no end: the provider closed it
                    grid.invalidate()
                }

                override fun onPlayerError(e: PlaybackException) {
                    var http = 0
                    var t: Throwable? = e
                    while (t != null) {
                        if (t is HttpDataSource.InvalidResponseCodeException) {
                            http = t.responseCode
                        }
                        t = t.cause
                    }
                    val cause = e.cause
                    AppLog.w("multiview: " + e.errorCodeName + (if (http > 0) " (HTTP $http)" else "") +
                        (if (box.channel == null) "" else ", " + box.channel!!.name) +
                        (if (cause == null) "" else " — " + cause.javaClass.simpleName + ": " + cause.message))
                    val limit = http == 509 || http == 458 || http == 403 || http == 429
                    if (limit) {        // the account's streams are all in use: no retry (it'd only add one)
                        fail(box, atLimit())
                        box.limit = true
                        return
                    }
                    val dropped = box.readyAt > 0      // it was playing: the same again, its format is right
                    if (!box.tried && !dropped) {       // the other format, once (as Live TV does)
                        box.tried = true
                        box.format = if (box.format!! == "ts") "m3u8" else "ts"
                        start(box)
                        return
                    }
                    val decoder = e.errorCode >= PlaybackException.ERROR_CODE_DECODER_INIT_FAILED &&
                        e.errorCode < PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
                    if (decoder && box.hw && !box.refused) {      // the chip has no room for it: in software, then
                        box.refused = true
                        stop(box)
                        start(box)
                        return
                    }
                    if (!decoder && tryAgain(box)) return
                    fail(box, if (decoder) Ui.tr("A TV não toca mais um ao mesmo tempo", "The TV can't play another one at once")
                        else if (http > 0) Ui.tr("Não deu para tocar este canal", "Couldn't play this channel") + " (HTTP " + http + ")"
                        else Ui.tr("O canal não responde", "No answer from the channel"))
                    box.noRoom = decoder
                }
            })
        }
        val channel = b.channel!!
        // Not in 4K when there's another: a box is a quarter of that, and every box is drawn at once.
        val big = HashSet<Int>()
        channel.sources?.let { all -> for (o in all) if (LiveMerge.tier(o) >= LiveMerge.UHD) big.add(o.id); if (big.size == all.size) big.clear() }
        var src = LiveMerge.pick(this, channel, false, big)
        if (!b.hw && channel.sources != null) {      // in software: the lightest version (less to decode)
            for (s in channel.sources) if (src == null || LiveMerge.need(s) < LiveMerge.need(src)) src = s
        }
        if (b.version != null) src = b.version
        if (src == null) src = channel
        b.source = src
        val uhd = b.wide || LiveMerge.tier(src) >= LiveMerge.UHD
        val layer = b.hw && uhd && layerFree(b)
        if (uhd && !b.told && boxes.any { it !== b && it.channel != null }) {      // (4K at 50 is more than two at 1080p60, all this chip decodes)
            b.told = true
            grid.say(Ui.tr("4K pode travar ao lado de outro canal. A versão HD roda melhor.", "4K can stutter beside another channel. Its HD version plays better."))
        }
        if (layer != b.layer) {
            b.layer = layer
            if (b.surface != null) dress(b)
        }
        b.problem = ""
        b.retryAt = 0
        b.movedAt = 0
        b.status = "…"
        val url = Xtream.streamUrl(this, src, b.format)
        val player = b.player!!
        player.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(Xtream.mime(this, url, b.format)).build())
        player.prepare()
        player.play()
        sound()
    }

    /** No other box has the TV's video layer. */
    private fun layerFree(b: Box): Boolean = boxes.none { it !== b && it.layer && it.channel != null }

    /** The box's channel dropped: again after a moment, a few times (counted anew once it has played for a while). */
    private fun tryAgain(b: Box): Boolean {
        val up = SystemClock.uptimeMillis()
        if (b.readyAt > 0 && up - b.readyAt > 30_000) b.again = 0
        if (b.again >= LiveMultiRules.TRIES || b.channel == null) return false
        b.again++
        b.status = ""
        stop(b)        // its stream goes first: the provider counts it a moment longer
        val at = up + 3000L * b.again
        b.retryAt = at
        grid.invalidate()
        main.postDelayed({
            if (b.retryAt != at || b.channel == null || boxes.indexOf(b) >= layout) return@postDelayed
            b.retryAt = 0
            start(b)
        }, 3000L * b.again)
        return true
    }

    private fun stop(b: Box) {
        b.readyAt = 0
        b.movedAt = 0
        b.surface?.alpha = 0f      // (its last picture would stay)
        if (b.player == null) return
        b.player!!.release()
        b.player = null
    }

    /** The sound from the focused box only; the others without any (their audio tracks off). */
    private fun sound() {
        for (i in boxes.indices) {
            val p = boxes[i].player ?: continue
            val on = if (soundOn != null && soundOn!!.channel != null) boxes[i] === soundOn else i == focus
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !on).build()
            p.volume = if (on) 1f else 0f
        }
    }

    /** What's on now on `ch` (the box's line): the full guide, else the provider's short one. */
    private fun loadOnNow(b: Box, ch: Xtream.Channel) {
        val app = applicationContext
        b.onNowAt = SystemClock.uptimeMillis()
        io.execute {
            val now = System.currentTimeMillis()
            var found: Xtream.Program? = null
            try {
                var list = if (ch.epg == null || ch.epg!!.isEmpty()) null else XmltvStore.programs(app, ch.epg, now - 6 * 3600_000L, now + 6 * 3600_000L)
                if (list == null || list.isEmpty()) list = Xtream.programs(app, ch.id, 2)
                for (p in list!!) if (p.start <= now && p.end > now) found = p
            } catch (ignored: Exception) {
            }
            val p = found
            main.post {
                if (b.channel === ch) {
                    b.onNow = p
                    b.onNowAt = SystemClock.uptimeMillis()
                    b.onNowKnown = true
                    if (LiveFamily.lockAge(this) > 0) ageAgain(b)
                    readScores()
                    grid.invalidate()
                }
            }
        }
    }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (lineup == null && code != KeyEvent.KEYCODE_BACK) return true
        when (code) {
            KeyEvent.KEYCODE_BACK -> {
                if (!down) {
                    if (LiveOptions.multiOkFull(this)) finish()      // the channel it was opened from
                    else leave(focus)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {     // OK picks the channel; held, the box's options
                if (down) {
                    if (e.repeatCount == 0) {
                        okDown = true
                        okHeld = false
                    } else if (okDown && !okHeld) {
                        okHeld = true
                        options()
                    }
                } else {
                    val act = okDown && !okHeld && !e.isCanceled
                    okHeld = false
                    okDown = false
                    if (act) ok()
                }
                return true
            }
            KeyEvent.KEYCODE_MENU -> {
                if (down && e.repeatCount == 0) options()
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down && !onButtons(code)) move(code)
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                if (down) zap(if (code == KeyEvent.KEYCODE_CHANNEL_UP) 1 else -1)
                return true
            }
            else -> return super.dispatchKeyEvent(e)
        }
    }

    /** OK: a stopped box's button, an empty box's channel, else full screen (or the channel picked, as set). */
    private fun ok() {
        val b = boxes[focus]
        if (!b.problem.isEmpty()) {
            val all = buttons(b)
            (all[Math.min(b.button, all.size - 1)][1] as Runnable).run()
        } else if (b.channel == null || !LiveOptions.multiOkFull(this)) pick(focus)
        else leave(focus)
    }

    /** ◀ ▶ among a stopped box's buttons (past the last: the next box). */
    private fun onButtons(code: Int): Boolean {
        val b = boxes[focus]
        if (b.problem.isEmpty() || code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false
        val all = buttons(b)
        val to = LiveMultiRules.button(Math.min(b.button, all.size - 1), all.size, code == KeyEvent.KEYCODE_DPAD_RIGHT)
        if (to < 0) return false
        b.button = to
        LiveSpeech.say(grid, all[to][0] as String)
        grid.invalidate()
        return true
    }

    /** The focused box gets the hardware decoder (its player again), the one that had it goes to software. */
    private val rebalance = Runnable {
        if (isFinishing || focus >= boxes.size) return@Runnable
        val b = boxes[focus]
        if (b.channel == null || b.player != null && b.hw || !b.problem.isEmpty() || b.retryAt > 0) return@Runnable
        stop(b)
        start(b)
    }

    /** The nearest box that way (by their centers). */
    private fun move(code: Int) {
        val from = RectF()
        val to = RectF()
        place(layout, focus, from)
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in 0 until layout) {
            if (i == focus) continue
            place(layout, i, to)
            val dx = to.centerX() - from.centerX()
            val dy = to.centerY() - from.centerY()
            val ok = if (code == KeyEvent.KEYCODE_DPAD_LEFT) dx < -1 else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) dx > 1
                else if (code == KeyEvent.KEYCODE_DPAD_UP) dy < -1 else dy > 1
            if (!ok) continue
            val d = Math.abs(dx) + Math.abs(dy)
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        if (best < 0) return
        focus = best
        sound()
        main.removeCallbacks(rebalance)
        main.postDelayed(rebalance, 900)      // once the focus rests: the hardware decoder comes to it
        val b = boxes[focus]
        LiveSpeech.say(grid, if (b.channel == null) Ui.tr("Adicionar canal", "Add channel")
            else LiveSpeech.join(if (b.channel!!.num > 0) b.channel!!.num.toString() else "", LiveCountry.named(this, b.channel)))
        grid.invalidate()
    }

    /** The next (or previous) channel of the focused box's category. */
    private fun zap(dir: Int) {
        val b = boxes[focus]
        val channel = b.channel ?: return
        val lineup = lineup!!
        var list: List<Xtream.Channel> = lineup.all()
        for (cg in lineup.categories) {
            if (cg.id.equals(channel.category) && cg.channels.contains(channel)) list = cg.channels
        }
        val at = list.indexOf(channel)
        if (at < 0 || list.isEmpty()) return
        setChannel(focus, list[(at + dir + list.size) % list.size])
    }

    /** Leaves Multiview, box `i`'s channel full screen in Live TV. */
    private fun leave(i: Int) {
        val ch = if (i < boxes.size) boxes[i].channel else null
        if (ch != null) setResult(RESULT_OK, Intent().putExtra(RESULT_CHANNEL, ch.id))
        finish()
    }

    // MARK: - Picking channels

    /** Picking a channel: the boxes stand small at the left of its page, still playing. */
    private var picker: LiveBoxPicker? = null

    /** Box `i`'s channel, from the categories (Favorites, History, then the provider's) or a search. */
    private fun pick(i: Int) {
        val lineup = lineup ?: return
        if (picker != null) return
        if (using(i) != null) {
            grid.say(Ui.tr("Em uso por uma gravação: ", "In use by a recording: ") + LiveStreams.name(using(i)!!))
            return
        }
        val history: MutableList<Xtream.Channel> = ArrayList()
        for (r in Xtream.recent(this)) {
            val ch = lineup.find(r.id)
            if (ch != null && !lineup.away.contains(ch.id) && !history.contains(ch)) history.add(ch)
        }
        val groups: MutableList<LiveBoxPicker.Group> = ArrayList()
        val hidden = LiveOptions.hidden(this)
        for (c in lineup.categories.indices) {
            val cg = lineup.categories[c]
            if (c == 1 && !history.isEmpty()) groups.add(LiveBoxPicker.Group(null, Ui.tr("Histórico", "History"), history, false))
            if (cg.channels.isEmpty() || c >= 2 && hidden.contains(cg.id)) continue
            groups.add(LiveBoxPicker.Group(cg.id, cg.name ?: "", cg.channels, !unlocked && LiveOptions.isLocked(this, cg.id)))
        }
        if (groups.isEmpty()) return
        val b = boxes[i]
        val playing = HashSet<Int>()
        for (o in boxes) if (o.channel != null) playing.add(o.channel!!.id)
        small = Small(layout)
        val p = LiveBoxPicker(this, if (b.channel == null) Ui.tr("Adicionar canal", "Add channel") else Ui.tr("Trocar o canal", "Change the channel"),
            groups, lineup.all(), history, b.channel, playing, small!!.bottom, { !unlocked && locked(it) }, { grid.invalidate() }) { ch -> setChannel(i, ch) }
        picker = p
        p.setOnDismissListener {
            p.close()
            picker = null
            small = null
            root.invalidate()
            relayout()
        }
        root.invalidate()
        relayout()
        p.show()
    }

    /** The boxes' places made small, for the channel picker's page: all of them within its left part. */
    private inner class Small(layout: Int) {
        private val all = RectF()
        private val s: Float

        init {
            val r = RectF()
            for (i in 0 until layout) {
                full(layout, i, r)
                if (i == 0) all.set(r) else all.union(r)
            }
            s = LiveMultiRules.scale(all.width(), all.height(), LiveBoxPicker.SMALL_W, LiveBoxPicker.SMALL_H)
        }

        val bottom: Float get() = LiveBoxPicker.TOP + all.height() * s

        fun shrink(r: RectF) {
            val x = LiveTheme.edge()
            val y = LiveBoxPicker.TOP
            r.set(x + (r.left - all.left) * s, y + (r.top - all.top) * s, x + (r.right - all.left) * s, y + (r.bottom - all.top) * s)
        }
    }

    private var small: Small? = null

    /** Behind the boxes: plain, and the page's own background while a channel is picked. */
    private inner class Ground : android.graphics.drawable.Drawable() {
        override fun draw(c: Canvas) {
            c.drawColor(LiveTheme.bg)
            if (small != null) LiveTheme.background(c, bounds.width(), bounds.height(), 1f)
        }

        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
    }

    /** The focused box's options: full screen, its channel, removing it, the layout. */
    private fun options() {
        val b = boxes[focus]
        val labels: MutableList<String> = ArrayList()
        val actions: MutableList<Runnable> = ArrayList()
        if (b.channel != null) {
            labels.add(Ui.tr("Tela cheia", "Full screen"))
            actions.add(Runnable { leave(focus) })
            labels.add(Ui.tr("Trocar o canal", "Change the channel"))
            actions.add(Runnable { pick(focus) })
            labels.add(Ui.tr("Reconectar", "Reconnect"))
            actions.add(Runnable { reconnect(b) })
            labels.add(if (soundOn === b) Ui.tr("Som com o foco", "Sound follows the focus") else Ui.tr("Manter o som aqui", "Keep sound here"))
            actions.add(Runnable {
                soundOn = if (soundOn === b) null else b
                sound()
                grid.invalidate()
            })
            if (focus > 0 && (layout == 3 || pip)) {
                labels.add(Ui.tr("Tornar o grande", "Make it the big one"))
                actions.add(Runnable { swap(focus, 0) })
            }
            if (filled() > 1) {
                labels.add(Ui.tr("Trocar com…", "Swap with…"))
                actions.add(Runnable { swapWith() })
            }
            labels.add(Ui.tr("Tirar deste quadro", "Remove from this box"))
            actions.add(Runnable {
                stop(b)
                clear(b)
                b.channel = null
                b.score = ""
                b.status = b.score
                if (soundOn === b) soundOn = null
                sound()
                grid.invalidate()
            })
        } else {
            labels.add(Ui.tr("Adicionar canal", "Add channel"))
            actions.add(Runnable { pick(focus) })
        }
        labels.add(Ui.tr("Disposição", "Layout"))
        actions.add(Runnable { layouts() })
        LiveSheet.menu(this)
            .setTitle(if (b.channel == null) Ui.tr("Multivisão", "Multiview") else b.channel!!.name)
            .setItems(labels.toTypedArray()) { _, which -> actions[which].run() }
            .show()
    }

    /** Two boxes change places. */
    private fun swap(a: Int, b: Int) {
        Collections.swap(boxes, a, b)
        focus = b
        relayout()
        sound()
    }

    private fun swapWith() {
        val from = focus
        val names: MutableList<String> = ArrayList()
        val at: MutableList<Int> = ArrayList()
        for (i in 0 until layout) {
            if (i == from || boxes[i].channel == null) continue
            names.add(boxes[i].channel!!.name!!)
            at.add(i)
        }
        if (at.size == 1) {
            swap(from, at[0])
            return
        }
        LiveSheet.menu(this).setTitle(Ui.tr("Trocar com…", "Swap with…"))
            .setItems(names.toTypedArray()) { _, which -> swap(from, at[which]) }.show()
    }

    /** How the boxes stand, the saved views and the wall of matches. */
    private fun layouts() {
        val labels: MutableList<String> = ArrayList()
        val actions: MutableList<Runnable> = ArrayList()
        if (allowed >= 2 && !pip) {
            labels.add(Ui.tr("Picture-in-picture", "Picture in picture"))
            actions.add(Runnable {
                pip = true
                layout = 2
                relayout()
            })
        }
        labels.add(Ui.tr("Jogos ao vivo dos meus times", "My teams' live matches"))
        actions.add(Runnable { wall() })
        if (filled() > 0) {
            labels.add(Ui.tr("Salvar esta visão", "Save this view"))
            actions.add(Runnable { saveView() })
        }
        val saved = LiveMultiRules.parse(LiveOptions.multiViews(this))
        if (!saved.isEmpty()) {
            labels.add(Ui.tr("Visões salvas", "Saved views"))
            actions.add(Runnable { views(saved) })
        }
        for (n in 2..MAX_BOXES) {
            val count = n
            if (n == layout && !pip) continue
            labels.add(if (n == 2) Ui.tr("2 lado a lado", "2 side by side") else if (n == 3) Ui.tr("3: um grande, dois pequenos", "3: one large, two small")
                else Ui.tr("4 em grade", "4 in a grid"))
            actions.add(Runnable {
                if (count > allowed) {
                    grid.say(Ui.tr("Seu provedor permite ", "Your provider allows ") + allowed +
                        Ui.tr(" canais ao mesmo tempo.", " streams at a time."))
                    return@Runnable
                }
                pip = false
                layout = count
                relayout()
            })
        }
        LiveSheet.menu(this)
            .setTitle(Ui.tr("Disposição", "Layout"))
            .setItems(labels.toTypedArray()) { _, which -> actions[which].run() }
            .show()
    }

    private fun filled(): Int {
        var n = 0
        for (i in 0 until layout) if (boxes[i].channel != null) n++
        return n
    }

    /** The channels on now, in order, as a view worth keeping. */
    private fun saveView() {
        val v = LiveMultiRules.View()
        val names: MutableList<String?> = ArrayList()
        for (i in 0 until layout) {
            val ch = boxes[i].channel ?: continue
            v.channels.add(ch.id)
            names.add(ch.name)
        }
        v.pip = pip
        v.name = LiveMultiRules.name(names)
        LiveOptions.setMultiViews(this, LiveMultiRules.write(LiveMultiRules.add(LiveMultiRules.parse(LiveOptions.multiViews(this)), v)))
        grid.say(Ui.tr("Visão salva", "View saved"))
    }

    private fun views(saved: List<LiveMultiRules.View>) {
        val names = arrayOfNulls<String>(saved.size)
        for (i in names.indices) names[i] = saved[i].name
        LiveSheet.menu(this)
            .setTitle(Ui.tr("Visões salvas", "Saved views"))
            .setItems(names) { _, which -> viewMenu(saved, which) }
            .show()
    }

    private fun viewMenu(saved: List<LiveMultiRules.View>, at: Int) {
        val v = saved[at]
        LiveSheet.menu(this)
            .setTitle(v.name)
            .setItems(arrayOf(Ui.tr("Abrir", "Open"), Ui.tr("Apagar", "Delete"))) { _, which ->
                if (which == 0) {
                    open(v)
                } else {
                    LiveOptions.setMultiViews(this, LiveMultiRules.write(LiveMultiRules.remove(saved, at)))
                    grid.say(Ui.tr("Visão apagada", "View deleted"))
                }
            }
            .show()
    }

    private fun open(v: LiveMultiRules.View) {
        val list: MutableList<Xtream.Channel> = ArrayList()
        for (id in v.channels) {
            val ch = lineup!!.find(id)
            if (ch != null) list.add(ch)
        }
        if (list.isEmpty()) {
            grid.say(Ui.tr("Esses canais não estão mais na lista.", "Those channels aren't in your list any more."))
            return
        }
        fill(list, v.pip && list.size == 2)
    }

    /** `list` in the boxes, as many as the account allows. */
    private fun fill(list: List<Xtream.Channel>, asPip: Boolean) {
        val count = Math.min(list.size, allowed)
        for (b in boxes) {
            stop(b)
            clear(b)
            b.channel = null
            b.score = ""
            b.status = b.score
        }
        soundOn = null
        pip = asPip
        layout = Math.max(1, count)
        focus = 0
        relayout()
        for (i in 0 until count) setChannel(i, list[i])
        sound()
    }

    /** The boxes filled with the matches of the teams you follow that are on now. */
    private fun wall() {
        val app = applicationContext
        grid.say(Ui.tr("Procurando jogos…", "Looking for matches…"))
        io.execute {
            val now = System.currentTimeMillis()
            val on: MutableList<Int> = ArrayList()
            for (o in LiveHome.airings(app, LiveFollow.all(app), now, 60_000, 12)) {
                if ((o[1] as Xtream.Program).start <= now) on.add((o[0] as Xtream.Channel).id)
            }
            main.post(Runnable {
                if (isFinishing) return@Runnable
                val ids = LiveMultiRules.wall(on, allowed)
                val list: MutableList<Xtream.Channel> = ArrayList()
                for (id in ids) {
                    val ch = lineup!!.find(id)
                    if (ch != null && (unlocked || !locked(ch))) list.add(ch)
                }
                if (list.isEmpty()) {
                    grid.say(Ui.tr("Nenhum dos seus times está jogando agora.", "None of your teams are playing now."))
                    return@Runnable
                }
                fill(list, false)
                if (on.size > list.size) grid.say(Ui.tr("Mais jogos no ar do que seu provedor permite.", "More matches on than your provider allows."))
            })
        }
    }

    // MARK: - Drawing: the frames, the labels, the focus

    private inner class Grid(c: Context) : View(c) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val frame = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        private val logo = RectF()
        private var name: Paint? = null
        private lateinit var meta: Paint
        private lateinit var big: Paint
        private lateinit var hint: Paint
        private var k = 0f
        private var message = ""
        private lateinit var pill: Paint
        private lateinit var shade: Paint
        private var messageAt: Long = 0

        init {
            isFocusable = true
            frame.style = Paint.Style.STROKE
        }

        fun say(text: String) {
            message = text
            messageAt = SystemClock.uptimeMillis()
            LiveSpeech.say(this, text)
            invalidate()
            postDelayed({ invalidate() }, 3200)
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            name = Ui.text(Ui.semibold, 27 * k, 0xFFFFFFFF.toInt())
            meta = Ui.text(Ui.regular, 19.5f * k, 0xFFD0D0D4.toInt())
            big = Ui.text(Ui.medium, 27 * k, 0xCCFFFFFF.toInt())
            hint = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(0xFFD0D0D4.toInt()))
            pill = Ui.badge(Ui.semibold, 18 * k, LiveTheme.ink)
            shade = Paint()
            frame.strokeWidth = 4.5f * k
            relayout()
        }

        override fun onDraw(c: Canvas) {
            val name = name ?: return
            if (lineup == null) {
                big.color = LiveTheme.pg(0xCCFFFFFF.toInt())
                c.drawText(Ui.tr("Carregando…", "Loading…"), 80 * k, 120 * k, big)
                big.color = 0xCCFFFFFF.toInt()
                return
            }
            if (small != null) {
                drawSmall(c)
                return
            }
            for (i in 0 until layout) {
                val b = boxes[i]
                place(layout, i, r)
                r.set(r.left * k, r.top * k, r.right * k, r.bottom * k)
                val channel = b.channel
                if (channel == null) {        // an empty box: + Add channel
                    fill.color = LiveTheme.cellLater
                    c.drawRoundRect(r, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), fill)
                    // On the page's own colour: dark words in the white look.
                    big.color = LiveTheme.pg(0xCCFFFFFF.toInt())
                    meta.color = LiveTheme.pg(0xFFD0D0D4.toInt())
                    val rec = using(i)
                    val t = if (rec != null) Ui.tr("Em uso por uma gravação", "In use by a recording") else "+  " + Ui.tr("Adicionar canal", "Add channel")
                    c.drawText(t, r.centerX() - big.measureText(t) / 2, r.centerY() + Ui.halfCap(big) - (if (rec == null) 0f else 18 * k), big)
                    if (rec != null) {
                        val by = ellipsize(LiveStreams.name(rec) + Ui.tr(" até ", " until ") + Ui.time(rec.end), meta, r.width() - 48 * k)
                        c.drawText(by, r.centerX() - meta.measureText(by) / 2, r.centerY() + 34 * k, meta)
                    }
                    big.color = 0xCCFFFFFF.toInt()
                    meta.color = 0xFFD0D0D4.toInt()
                } else if (!b.problem.isEmpty()) {
                    drawStopped(c, b, i == focus)
                } else {
                    if (b.retryAt > 0) {        // dropped: when it tries again
                        fill.color = 0xFF16161A.toInt()
                        c.drawRoundRect(r, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), fill)
                        val t = Ui.tr("Reconectando em ", "Reconnecting in ") + LiveMultiRules.seconds(b.retryAt, SystemClock.uptimeMillis()) +
                            Ui.tr(" s  ·  tentativa ", " s  ·  try ") + b.again + Ui.tr(" de ", " of ") + LiveMultiRules.TRIES
                        c.drawText(t, r.centerX() - name.measureText(t) / 2, r.centerY() + Ui.halfCap(name), name)
                        postInvalidateDelayed(500)
                    }
                    // At the bottom, shaded: what's on now (or the box's state), then the channel.
                    val lh = 165 * k
                    shade.shader = shadeFor(r.bottom - lh, r.bottom)
                    c.drawRoundRect(r, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), shade)      // (nothing above it: it starts clear)
                    val x = r.left + 24 * k
                    val room = r.width() - 48 * k
                    val line2 = (if (channel.num > 0) channel.num.toString() + "  " else "") + LiveCountry.named(this@Multiview, channel)
                    val line1 = if (!b.status.isEmpty() && b.status != "…") b.status
                        else if (b.onNow == null) channel.name else b.onNow!!.title
                    Marquee.line(c, line1!!, x, r.bottom - 48 * k, room, name, k, true, this)
                    Marquee.line(c, line2, x, r.bottom - 20 * k, room, meta, k, true, this)
                    if (!b.score.isEmpty()) {
                        val pw = pill.measureText(b.score) + 30 * k
                        logo.set(r.right - 21 * k - pw, r.top + 21 * k, r.right - 21 * k, r.top + 63 * k)
                        fill.color = 0xE63A3A40.toInt()
                        c.drawRoundRect(logo, 12 * k, 12 * k, fill)
                        val was = pill.color
                        pill.color = 0xFFF5F5F7.toInt()
                        c.drawText(b.score, logo.left + 15 * k, logo.centerY() + Ui.halfCap(pill), pill)
                        pill.color = was
                    }
                    val heard = if (soundOn != null && soundOn!!.channel != null) b === soundOn else i == focus
                    if (heard && (soundOn != null || !(pip && i == 1))) {       // the box whose sound is playing
                        val on = Ui.tr("Com som", "Sound on")
                        val pw = pill.measureText(on) + 30 * k
                        logo.set(r.left + 21 * k, r.top + 21 * k, r.left + 21 * k + pw, r.top + 21 * k + 42 * k)
                        fill.color = LiveTheme.tile
                        c.drawRoundRect(logo, 12 * k, 12 * k, fill)
                        c.drawText(on, logo.left + 15 * k, logo.centerY() + Ui.halfCap(pill), pill)
                    }
                    if (b.status == "…") Ui.spinner(c, r.centerX(), r.centerY(), 24 * k,
                        SystemClock.uptimeMillis() / 1000f * 1.3f, frame)
                }
                if (i == focus) {       // the focus: a frame in the theme's color around it
                    frame.color = LiveTheme.tile
                    r.inset(-2 * k, -2 * k)
                    c.drawRoundRect(r, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), frame)
                }
            }
            val help = if (LiveOptions.multiOkFull(this@Multiview))
                Ui.tr("OK: tela cheia · segure OK: opções · Voltar: fechar", "OK: full screen · hold OK: options · Back: close")
                else Ui.tr("OK escolhe o canal · segure OK: opções · Voltar: tela cheia",
                    "OK picks the channel · hold OK: options · Back: full screen")
            // At the foot: moving, and what OK does (only where there's room under the boxes).
            if (layout >= 2 && !pip) {
                val moveHelp = Ui.tr("Mova para escolher  ·  O canal selecionado toca o som", "Move to choose  ·  The selected channel plays its sound")
                val hy = 1040 * k
                val inset = if (layout == 4) 143f else 24f       // in line with the boxes
                var playing = 0
                val max = if (streams > 0) streams else allowed
                for (b in boxes) if (b.player != null) playing++
                val used = LiveStreams.inUse(Math.min(max, playing + reserved.size), max) + "  ·  "
                val was = hint.color
                if (playing + reserved.size >= max) hint.color = 0xFFFFB340.toInt()
                c.drawText(used, inset * k, hy, hint)
                hint.color = was
                c.drawText(moveHelp, inset * k + hint.measureText(used), hy, hint)
                c.drawText(help, (1920 - inset) * k - hint.measureText(help), hy, hint)
            }
            if (!message.isEmpty() && SystemClock.uptimeMillis() - messageAt < 3000) {
                val tw = big.measureText(message)
                r.set(960 * k - tw / 2 - 30 * k, 520 * k, 960 * k + tw / 2 + 30 * k, 590 * k)
                fill.color = 0xF21C1C1F.toInt()
                c.drawRoundRect(r, 34 * k, 34 * k, fill)
                c.drawText(message, 960 * k - tw / 2, r.centerY() + Ui.halfCap(big), big)
            }
            var spinning = false
            for (i in 0 until layout) spinning = spinning or (boxes[i].channel != null && boxes[i].status == "…")
            if (spinning) postInvalidateOnAnimation()
        }

        /** The boxes while a channel is picked: the one it's for framed, with the channel selected in it when it's empty. */
        private fun drawSmall(c: Canvas) {
            val round = 12 * k * LiveTheme.rounding()
            var spinning = false
            for (i in 0 until layout) {
                val b = boxes[i]
                place(layout, i, r)
                r.set(r.left * k, r.top * k, r.right * k, r.bottom * k)
                val picking = i == focus
                val ch = b.channel ?: if (picking) picker?.selected() else null
                val plays = b.channel != null && b.problem.isEmpty() && b.retryAt == 0L
                if (!plays) {
                    fill.color = LiveTheme.surface
                    c.drawRoundRect(r, round, round, fill)
                    if (ch != null) {
                        val h = Math.min(r.height() * 0.5f, 110 * k)
                        logo.set(r.centerX() - h * 0.9f, r.centerY() - h / 2, r.centerX() + h * 0.9f, r.centerY() + h / 2)
                        LiveBoxPicker.logo(this@Multiview, c, ch, logo, k, false) { postInvalidate() }
                    } else {
                        Symbols.draw(this@Multiview, c, if (using(i) != null) "record" else "add", r.centerX(), r.centerY(), 34 * k, LiveTheme.fg2())
                    }
                } else if (b.status == "…") {
                    Ui.spinner(c, r.centerX(), r.centerY(), 16 * k, SystemClock.uptimeMillis() / 1000f * 1.3f, frame)
                    spinning = true
                }
                if (picking) {
                    frame.color = LiveTheme.tile
                    r.inset(-3 * k, -3 * k)
                    c.drawRoundRect(r, round, round, frame)
                }
            }
            // What there is to say (a recording about to start), over the boxes' foot.
            if (!message.isEmpty() && SystemClock.uptimeMillis() - messageAt < 3000) {
                val x = LiveTheme.edge() * k
                val w = LiveBoxPicker.SMALL_W * k
                val y = small!!.bottom * k
                r.set(x, y - 56 * k, x + w, y)
                fill.color = 0xF21C1C1F.toInt()
                c.drawRoundRect(r, round, round, fill)
                Marquee.line(c, message, x + 20 * k, r.centerY() + Ui.halfCap(big), w - 40 * k, big, k, true, this)
            }
            if (spinning) postInvalidateOnAnimation()
        }

        /** A box that stopped: its channel, why, and its buttons (the focused box's lit). */
        private fun drawStopped(c: Canvas, b: Box, focused: Boolean) {
            val rr = 18 * k * LiveTheme.rounding()
            val cx = r.centerX()
            val cy = r.centerY()
            val room = r.width() - 48 * k
            fill.color = 0xFF16161A.toInt()
            c.drawRoundRect(r, rr, rr, fill)
            val t = ellipsize((if (b.onNow == null) LiveCountry.named(this@Multiview, b.channel) else b.onNow!!.title) + Ui.tr(" parou", " stopped"), big, room)
            c.drawText(t, cx - big.measureText(t) / 2, cy - 64 * k, big)
            val why = ellipsize(b.problem, meta, room)
            c.drawText(why, cx - meta.measureText(why) / 2, cy - 20 * k, meta)
            val all = buttons(b)
            var n = all.size
            val at = Math.min(b.button, n - 1)
            var first = 0
            var total = 0f
            for (o in all) total += pill.measureText(o[0] as String) + 60 * k
            if (total - 12 * k > room) {        // a small box: the one in focus alone
                first = at
                n = at + 1
                total = pill.measureText(all[at][0] as String) + 60 * k
            }
            var x = cx - (total - 12 * k) / 2
            for (i in first until n) {
                val s = all[i][0] as String
                val bw = pill.measureText(s) + 48 * k
                val on = focused && i == at
                logo.set(x, cy + 18 * k, x + bw, cy + 74 * k)
                fill.color = if (on) LiveTheme.tile else 0xFF3A3A40.toInt()
                c.drawRoundRect(logo, 28 * k, 28 * k, fill)
                val was = pill.color
                pill.color = if (on) LiveTheme.ink else 0xFFF5F5F7.toInt()
                c.drawText(s, x + 24 * k, logo.centerY() + Ui.halfCap(pill), pill)
                pill.color = was
                x += bw + 12 * k
            }
        }

        private fun ellipsize(s: String, p: Paint, w: Float): String {
            val tp = TextPaint(p)
            return TextUtils.ellipsize(s, tp, Math.max(1f, w), TextUtils.TruncateAt.END).toString()
        }
    }

    /** The boxes' bottom shade, made once per place (a new gradient for every box on every frame added up). */
    private val shades = HashMap<Long, Shader>()

    private fun shadeFor(top: Float, bottom: Float): Shader {
        val key = (java.lang.Float.floatToIntBits(top).toLong() shl 32) or (java.lang.Float.floatToIntBits(bottom).toLong() and 0xFFFFFFFFL)
        var sh = shades[key]
        if (sh == null) {
            if (shades.size > 32) shades.clear()
            sh = LinearGradient(0f, top, 0f, bottom, intArrayOf(0x000B0B0D, 0xC00B0B0D.toInt(), 0xF20B0B0D.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            shades[key] = sh
        }
        return sh
    }

    companion object {
        const val EXTRA_CHANNEL = "com.glasslauncher.tv.live.extra.MULTI_CHANNEL"
        const val EXTRA_UNLOCKED = "com.glasslauncher.tv.live.extra.MULTI_UNLOCKED"
        const val EXTRA_SECOND = "com.glasslauncher.tv.live.extra.MULTI_SECOND"
        /** The channel to play full screen when Multiview leaves (in the result). */
        const val RESULT_CHANNEL = "com.glasslauncher.tv.live.extra.MULTI_RESULT"

        private const val MAX_BOXES = 4
    }
}
