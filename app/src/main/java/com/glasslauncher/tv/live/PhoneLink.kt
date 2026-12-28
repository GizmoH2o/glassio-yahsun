package com.glasslauncher.tv.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.KeyEvent
import com.glasslauncher.tv.data.PhonePad
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The phone remote's line to what plays. Live TV and the on demand player are in a process of their own; the phone page
 * is served from Glassio's. The player listens only while it's on screen and only to Glassio itself, and answers what
 * it's asked: nothing runs, and nothing is sent, unless a phone is looking.
 */
internal object PhoneLink {
    private const val ASK = "com.glasslauncher.tv.live.PHONE"
    private const val WHAT = "what"
    private const val WITH = "with"
    private const val WAIT_MS = 1500L

    /** What plays: answers [what] ("now": how it is; else something to do) on the main thread. */
    fun interface Player {
        fun phone(what: String, with: JSONObject): JSONObject
    }

    /** The player's end: [open] as it comes on screen, [close] as it leaves. */
    class Line(private val c: Context, private val player: Player) : BroadcastReceiver() {
        private var on = false

        fun open() {
            if (on) return
            on = true
            val f = IntentFilter(ASK)
            if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(this, f, null, null, Context.RECEIVER_NOT_EXPORTED)
            else androidx.core.content.ContextCompat.registerReceiver(c, this, f, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }

        fun close() {
            if (!on) return
            on = false
            runCatching { c.unregisterReceiver(this) }
        }

        override fun onReceive(c: Context, i: Intent) {
            if (!isOrderedBroadcast) return
            val with = runCatching { JSONObject(i.getStringExtra(WITH).orEmpty()) }.getOrDefault(JSONObject())
            val said = runCatching { typed(i.getStringExtra(WHAT).orEmpty(), with) ?: player.phone(i.getStringExtra(WHAT).orEmpty(), with) }
                .getOrElse { AppLog.w("phone: " + it.javaClass.simpleName); JSONObject().put("error", it.message ?: "It didn’t work") }
            resultData = said.toString()
        }
    }

    /** The phone's keyboard, into the text box open here; null: it wasn't about that. */
    private fun typed(what: String, with: JSONObject): JSONObject? {
        if (what != "type") return null
        val pad = PhonePad.now() ?: return JSONObject().put("typed", false)
        pad.set(with.optString("text"))
        if (with.optBoolean("go")) pad.done()
        return JSONObject().put("typed", true)
    }

    private val hand by lazy { Handler(HandlerThread("glass-phone-link").apply { start() }.looper) }

    /** Asks the player on screen; null: none is. Blocking, never on the main thread. */
    fun ask(c: Context, what: String, with: JSONObject = JSONObject()): JSONObject? {
        val box = ArrayBlockingQueue<String>(1)
        val back = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { box.offer(resultData.orEmpty()) }
        }
        c.sendOrderedBroadcast(Intent(ASK).setPackage(c.packageName).putExtra(WHAT, what).putExtra(WITH, with.toString())
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND), null, back, hand, 0, null, null)
        val said = box.poll(WAIT_MS, TimeUnit.MILLISECONDS) ?: return null
        return if (said.isEmpty()) null else runCatching { JSONObject(said) }.getOrNull()
    }

    /** A button of the remote, as the screen itself would get it: its own rules (a lock, a page open) hold. */
    fun press(a: android.app.Activity, code: Int) {
        val at = android.os.SystemClock.uptimeMillis()
        a.dispatchKeyEvent(KeyEvent(at, at, KeyEvent.ACTION_DOWN, code, 0))
        a.dispatchKeyEvent(KeyEvent(at, at, KeyEvent.ACTION_UP, code, 0))
    }

    /** Tracks as the phone lists them: "English · 5.1" is a name with a line under it. Pure. */
    fun tracks(names: List<String>, on: Int): JSONArray {
        val out = JSONArray()
        names.forEachIndexed { i, n ->
            out.put(JSONObject().put("name", n.substringBefore(" · ")).put("sub", n.substringAfter(" · ", "")).put("on", i == on))
        }
        return out
    }
}
