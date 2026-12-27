package com.glasslauncher.tv.live

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import org.json.JSONException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * The streams the account may play at once, and what uses them: one more than that and the provider cuts one off, often
 * the recording. Only Glassio's own are known. Asked about in Live TV (Live.recordNow, Live.streamsFull); a recording
 * starting by itself asks whatever is playing first (wanted).
 */
internal object LiveStreams {
    /** A recording about to start by itself needs the stream that's playing. */
    const val WANTED = "com.glasslauncher.tv.live.action.STREAM_WANTED"
    const val EXTRA_ITEM = "item"
    const val EXTRA_ONLY = "only"
    /** The answer to how many streams play (EXTRA_ONLY): this and as many. */
    const val PLAYING = 1000
    /** How long the question stands before the recording starts; the stream is let go a little sooner. */
    const val ASK_MS = 20_000L
    const val LET_GO_MS = 17_000L

    /** Whether the account is known to allow one more stream than what's played on demand and what records. Not for the main thread. */
    @JvmStatic
    fun spare(c: Context): Boolean {
        val max = Xtream.knownMax(c)
        return max > 0 && !over(recording(c).size, 2, max)
    }

    /** Whether that many recordings and others at once are too many. `max` 0: the limit isn't known. Pure. */
    @JvmStatic
    fun over(recordings: Int, others: Int, max: Int): Boolean = max > 0 && recordings + others > max

    /** Where `at` ms in is in a recording of `elapsed` ms and `size` bytes so far: whole MPEG-TS packets. Pure. */
    @JvmStatic
    fun offset(size: Long, at: Long, elapsed: Long): Long {
        if (elapsed <= 0 || size <= 0 || at <= 0) return 0
        val b = (size * min(1.0, at / elapsed.toDouble())).toLong()
        return max(0L, min(b, size - 188L * 4096)) / 188 * 188
    }

    /** What's being recorded now. */
    @JvmStatic
    fun recording(c: Context): MutableList<LiveRecordings.Rec> {
        val out = ArrayList<LiveRecordings.Rec>()
        val now = System.currentTimeMillis()
        var list: String? = null
        for (r in LiveRecordings.all(c)) {
            if (LiveRecordings.RECORDING == r.state && !r.playlist.isEmpty()) {       // another account's streams
                if (list == null) list = java.lang.String.valueOf(LivePlaylists.active(c))
                if (list != r.playlist) continue
            }
            if (LiveRecordings.RECORDING == r.state && !r.waiting && !LiveRecordings.interrupted(r, now)) out.add(r)
        }
        return out
    }

    @JvmStatic
    fun name(r: LiveRecordings.Rec): String? = if (r.title.isEmpty()) r.ch!!.name else r.title

    /** "Your account plays 2 streams at once". */
    @JvmStatic
    fun allows(max: Int): String {
        return if (max == 1) Ui.tr("A sua conta toca um canal por vez", "Your account plays one stream at a time")
        else Ui.tr("A sua conta toca ", "Your account plays ") + max + Ui.tr(" canais ao mesmo tempo", " streams at once")
    }

    /** "2 of 2 streams in use". Pure. */
    @JvmStatic
    fun inUse(used: Int, max: Int): String = used.toString() + Ui.tr(" de ", " of ") + max + Ui.tr(" canais em uso", " streams in use")

    /** What uses them, in a line. */
    @JvmStatic
    fun uses(recs: List<LiveRecordings.Rec>, watching: String?): String {
        val s = StringBuilder()
        for (r in recs) {
            if (s.length > 0) s.append("  ·  ")
            if (r.fetch) s.append(Ui.tr("Da reprise: ", "From catch-up: ")).append(name(r))
            else s.append(Ui.tr("Gravando ", "Recording ")).append(name(r)).append(Ui.tr(" até ", " until ")).append(Ui.time(r.end))
        }
        if (watching != null) {
            if (s.length > 0) s.append("  ·  ")
            s.append(Ui.tr("Assistindo ", "Watching ")).append(watching)
        }
        return s.toString()
    }

    /** From the recorder: whether something plays that has to let its stream go for `it` (it was asked). Background thread. */
    @JvmStatic
    fun wanted(c: Context, it: LiveSchedule.Item): Boolean {
        val playing = booleanArrayOf(false)
        val answered = CountDownLatch(1)
        try {
            c.sendOrderedBroadcast(Intent(WANTED).setPackage(c.packageName).putExtra(EXTRA_ITEM, it.json().toString()), null,
                object : BroadcastReceiver() {
                    override fun onReceive(x: Context, i: Intent) {
                        playing[0] = resultCode == Activity.RESULT_FIRST_USER
                        answered.countDown()
                    }
                }, Handler(Looper.getMainLooper()), Activity.RESULT_CANCELED, null, null)
            if (!answered.await(3, TimeUnit.SECONDS)) return false
        } catch (e: JSONException) {
            AppLog.w("live: streams: " + e.message)
        } catch (e: RuntimeException) {
            AppLog.w("live: streams: " + e.message)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return playing[0]
    }

    /** How many streams play now (Live TV, Multiview); nothing is asked of anyone. Background thread. */
    @JvmStatic
    fun playing(c: Context): Int {
        val n = intArrayOf(0)
        val answered = CountDownLatch(1)
        try {
            c.sendOrderedBroadcast(Intent(WANTED).setPackage(c.packageName).putExtra(EXTRA_ONLY, true), null,
                object : BroadcastReceiver() {
                    override fun onReceive(x: Context, i: Intent) {
                        n[0] = max(0, resultCode - PLAYING)
                        answered.countDown()
                    }
                }, Handler(Looper.getMainLooper()), PLAYING, null, null)
            answered.await(3, TimeUnit.SECONDS)
        } catch (e: RuntimeException) {
            AppLog.w("live: streams: " + e.message)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return n[0]
    }

    /** "No stream to spare" for where nothing can be asked (the phone page, the home screen), or null: there's one. */
    @JvmStatic
    fun refusal(c: Context): String? {
        if (LiveOptions.streamLimit(c) != LiveOptions.LIMIT_ASKS) return null
        val recs = recording(c)
        val max = Xtream.knownMax(c)
        if (!over(recs.size + 1, 0, max)) return null
        return Ui.tr("Nenhum canal livre na conta: ", "No stream to spare: ") + uses(recs, null)
    }
}
