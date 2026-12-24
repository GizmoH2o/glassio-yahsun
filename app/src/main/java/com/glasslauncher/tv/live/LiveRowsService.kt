package com.glasslauncher.tv.live

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.RemoteException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * Live TV's settings for Glassio's own Settings: the same rows (LiveRows), read and changed in Live TV's process, which
 * stays the only one writing them. A change is only saved here: nothing plays or draws. Live TV, when it's open behind,
 * is made again as it next shows (Live.onStart), so everything a setting touches follows it.
 */
class LiveRowsService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var rows: Unseen? = null

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != LIST && code != STEP) return super.onTransact(code, data, reply, flags)
            val id = if (code == STEP) data.readInt() else 0
            val dir = if (code == STEP) data.readInt() else 0
            // On the process's own thread, as Live TV's screen would: its settings are kept in plain fields.
            val task = FutureTask {
                val r = rows ?: Unseen(applicationContext).also { rows = it }
                if (code == STEP) r.step(id, dir)
                r.list().toString()
            }
            main.post(task)
            reply?.writeString(try { task.get(8, TimeUnit.SECONDS) } catch (e: Exception) {
                AppLog.w("live: settings for Glassio: $e")
                ""
            })
            return true
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    /** The rows with no screen of their own. */
    private class Unseen(private val app: Context) : LiveRows() {
        private var said: String? = null
        private var categories: List<Xtream.Category>? = null

        init {
            LiveTheme.load(app)
            opacity = LiveOptions.panelOpacity(app)
        }

        override val on = object : On {
            override val context: Context get() = app
            override fun favorites(): List<Xtream.Channel> = Xtream.favorites(app)
            override fun providerCategories(): List<Xtream.Category> =
                categories ?: (Xtream.saved(app)?.categories?.drop(2) ?: emptyList()).also { categories = it }
            override fun flash(text: String?) { said = text }
            override fun askNewPin(done: Runnable) {}      // the ones behind the PIN open in Live TV
            override fun askPin(ok: Runnable, cancel: Runnable?) {}
            override fun clearAudioLanguage() = LiveOptions.setAudioLanguage(app, "")
            override fun setSubtitlesOn(on: Boolean) = LiveOptions.setSubtitles(app, on)
        }

        fun step(id: Int, dir: Int) {
            if (kindOf(id) != SWITCH && kindOf(id) != CHOICE) return
            change(id, if (dir < 0) -1 else 1)
            LiveLineupFile.preparedFile(Xtream.listFile(app)).delete()      // the list as last shown may not hold with it
            changedAway = true
        }

        private fun kindOf(id: Int): String = when {
            head(id) -> HEAD
            opens(id) || !changesHere(id) -> PAGE
            switchState(id) != null -> SWITCH
            else -> CHOICE
        }

        fun list(): JSONObject {
            noSubscription = Xtream.kind(app) != Xtream.XTREAM
            val moved = try { changed() } catch (e: RuntimeException) { emptySet() }
            val out = JSONArray()
            for (s in 0..LAST) {
                section = s
                val first = SHORT[s]
                for (id in rowsOf(s)) {
                    if (id == SHORT_ROW) continue        // Glassio's Settings has its own short lists
                    try {
                        val kind = kindOf(id)
                        out.put(JSONObject().put("id", id).put("page", s).put("kind", kind).put("name", rowLabel(id))
                            .put("value", if (kind == HEAD) "" else computeRowValue(id).replace("›", "").trim())
                            .put("help", if (kind == HEAD) "" else plain(hintRow(id)))
                            .put("on", switchState(id) == true).put("can", switchUsable(id))
                            .put("main", first == null || first.contains(id) || moved.contains(id)))
                    } catch (e: RuntimeException) {
                        AppLog.w("live: setting $id: $e")
                    }
                }
            }
            categories = null
            return JSONObject().put("rows", out).put("said", said ?: "").also { said = null }
        }
    }

    companion object {
        internal const val LIST = IBinder.FIRST_CALL_TRANSACTION
        internal const val STEP = IBinder.FIRST_CALL_TRANSACTION + 1
        const val HEAD = "head"
        const val SWITCH = "switch"
        const val CHOICE = "choice"
        const val PAGE = "page"
        /** Watching to Recordings; Family, the remote's buttons and the account open in Live TV (a PIN, lists, sign out). */
        private const val LAST = 5

        /** A setting changed from Glassio since Live TV was last made (Live.onStart). */
        @JvmField @Volatile internal var changedAway = false

        /** A row's words without the remote's keys Live TV names ("← → to change it; …"): Glassio's rows say their own. Pure. */
        @JvmStatic
        fun plain(hint: String): String {
            val t = hint.replace(Regex("\\s*\\([^)]*←[^)]*\\)"), "").replace(Regex("^←[^;.]*[;.]\\s*"), "").trim()
            return if (t.isEmpty()) "" else t.substring(0, 1).uppercase() + t.substring(1)
        }
    }
}

/** One of Live TV's settings, as Glassio's Settings lists it. */
class LiveRow(val id: Int, val page: Int, val kind: String, val name: String, val value: String, val help: String, val on: Boolean,
    val can: Boolean, val main: Boolean)

/** Glassio's end: Live TV's settings read and changed over the binder. Its calls block (never on the screen's thread). */
class LiveRowsLink(context: Context) : ServiceConnection {
    private val app = context.applicationContext
    private val ready = CountDownLatch(1)
    @Volatile private var remote: IBinder? = null
    private val bound = app.bindService(Intent(app, LiveRowsService::class.java), this, Context.BIND_AUTO_CREATE)

    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
        remote = service
        ready.countDown()
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        remote = null
    }

    /** What Live TV said of the last change ("No USB drive plugged in"), "" nothing. */
    @Volatile var said = ""

    /** The rows, or null when Live TV's process doesn't answer. */
    fun list(): List<LiveRow>? = ask(LiveRowsService.LIST, 0, 0)

    /** Setting `id` one step on (`dir` 1) or back (-1); the rows as they are then. */
    fun step(id: Int, dir: Int): List<LiveRow>? = ask(LiveRowsService.STEP, id, dir)

    private fun ask(code: Int, id: Int, dir: Int): List<LiveRow>? {
        if (!bound || !ready.await(6, TimeUnit.SECONDS)) return null
        val r = remote ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInt(id)
            data.writeInt(dir)
            r.transact(code, data, reply, 0)
            return read(reply.readString().orEmpty())
        } catch (e: RemoteException) {
            return null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun read(text: String): List<LiveRow>? {
        if (text.isEmpty()) return null
        return try {
            val o = JSONObject(text)
            said = o.optString("said")
            val a = o.getJSONArray("rows")
            List(a.length()) { i ->
                val x = a.getJSONObject(i)
                LiveRow(x.getInt("id"), x.getInt("page"), x.getString("kind"), x.getString("name"), x.getString("value"), x.getString("help"),
                    x.getBoolean("on"), x.getBoolean("can"), x.getBoolean("main"))
            }
        } catch (e: JSONException) {
            null
        }
    }

    fun close() {
        if (bound) try { app.unbindService(this) } catch (ignored: IllegalArgumentException) {}
    }
}
