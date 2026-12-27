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
            val pin = if (code == STEP) data.readString().orEmpty() else ""
            // On the process's own thread, as Live TV's screen would: its settings are kept in plain fields.
            val task = FutureTask {
                // Glassio's language may have changed since this process started; Live TV open behind is made again with it.
                val spoke = Ui.language
                Ui.applyLanguage()
                if (spoke != Ui.language) changedAway = true
                val r = rows ?: Unseen(applicationContext).also { rows = it }
                if (code == STEP) r.step(id, dir, pin)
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
        /** The PIN typed with this change, and whether it wasn't the right one. */
        private var pin = ""
        private var refused = false
        private var categories: List<Xtream.Category>? = null

        init {
            LiveTheme.load(app)
            opacity = LiveOptions.panelOpacity(app)
        }

        override val on = object : On {
            override val context: Context get() = app
            override fun favorites(): List<Xtream.Channel> = LiveHide.favorites(app)
            override fun providerCategories(): List<Xtream.Category> =
                categories ?: (Xtream.saved(app)?.categories?.drop(2) ?: emptyList()).also { categories = it }
            override fun flash(text: String?) { said = text }
            override fun askNewPin(done: Runnable) {
                if (pin.length !in 4..8 || !pin.all { it.isDigit() }) { refused = true; return }
                LiveOptions.setPin(app, pin)
                done.run()
            }
            override fun askPin(ok: Runnable, cancel: Runnable?) { if (LiveOptions.checkPin(app, pin)) ok.run() else refused = true }
            override fun clearAudioLanguage() = LiveOptions.setAudioLanguage(app, "")
            override fun setSubtitlesOn(on: Boolean) = LiveOptions.setSubtitles(app, on)
        }

        /** Setting [id] [dir] steps on (several: straight to one of its choices); a section's Reset: [dir] is which section. */
        fun step(id: Int, dir: Int, pin: String) {
            this.pin = pin
            refused = needsPin(id, dir) && LiveOptions.hasPin(app) && !LiveOptions.checkPin(app, pin)
            if (refused) return
            if (id == RESET_ROW) reset(app, dir)
            else if (kindOf(id) == SWITCH || kindOf(id) == CHOICE) change(id, dir)
            else return
            this.pin = ""
            LiveLineupFile.preparedFile(Xtream.listFile(app)).delete()      // the list as last shown may not hold with it
            changedAway = true
        }

        private fun needsPin(id: Int, section: Int) = behindPin(id) || id == RESET_ROW && section == PARENTAL_SECTION

        private fun kindOf(id: Int): String = when {
            head(id) -> HEAD
            opens(id) || !changesHere(id) -> PAGE
            switchState(id) != null -> SWITCH
            else -> CHOICE
        }

        fun list(): JSONObject {
            noSubscription = Xtream.kind(app) != Xtream.XTREAM
            val out = JSONArray()
            for (s in SECTION_ROWS.indices) {
                section = s
                for (id in rowsOf(s)) {
                    try {
                        val kind = kindOf(id)
                        val choices = if (kind == CHOICE) choices(id) else emptyList()
                        val value = if (kind == HEAD) "" else computeRowValue(id).replace("›", "").trim()
                        out.put(JSONObject().put("id", id).put("page", s).put("kind", kind)
                            .put("name", if (id == RESET_ROW) Ui.tr("Voltar ao padrão", "Reset") + "  ·  " + sectionName(s) else rowLabel(id))
                            .put("value", value)
                            .put("help", if (kind == HEAD) "" else plain(hintRow(id)))
                            .put("on", switchState(id) == true).put("can", switchUsable(id))
                            .put("choices", JSONArray(choices)).put("about", JSONArray(if (choices.isEmpty()) emptyList<String>() else details(id)?.toList().orEmpty()))
                            .put("at", choices.indexOf(value))
                            .put("pin", if (!needsPin(id, s)) "" else if (LiveOptions.hasPin(app)) "ask" else if (id == RESET_ROW) "" else "new"))
                    } catch (e: RuntimeException) {
                        AppLog.w("live: setting $id: $e")
                    }
                }
            }
            categories = null
            return JSONObject().put("rows", out).put("said", said ?: "").put("refused", refused).also { said = null; refused = false }
        }
    }

    companion object {
        internal const val LIST = IBinder.FIRST_CALL_TRANSACTION
        internal const val STEP = IBinder.FIRST_CALL_TRANSACTION + 1
        const val HEAD = "head"
        const val SWITCH = "switch"
        const val CHOICE = "choice"
        const val PAGE = "page"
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

/**
 * One of Live TV's settings, as Glassio's Settings lists it. [choices]: all its choices, the one on [at], what each does
 * [about] (none: its name says it). [pin]: "ask" changes with the parents' PIN, "new" with one set first, "" with neither.
 */
class LiveRow(val id: Int, val page: Int, val kind: String, val name: String, val value: String, val help: String, val on: Boolean,
    val can: Boolean, val choices: List<String> = emptyList(), val about: List<String> = emptyList(), val at: Int = -1, val pin: String = "")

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

    /** The last change wasn't made: the PIN typed isn't the parents'. */
    @Volatile var refused = false

    /** The rows, or null when Live TV's process doesn't answer. */
    fun list(): List<LiveRow>? = ask(LiveRowsService.LIST, 0, 0, "")

    /** Setting `id` `dir` steps on (minus: back); the rows as they are then. */
    fun step(id: Int, dir: Int, pin: String = ""): List<LiveRow>? = ask(LiveRowsService.STEP, id, dir, pin)

    private fun ask(code: Int, id: Int, dir: Int, pin: String): List<LiveRow>? {
        if (!bound || !ready.await(6, TimeUnit.SECONDS)) return null
        val r = remote ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInt(id)
            data.writeInt(dir)
            data.writeString(pin)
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
            refused = o.optBoolean("refused")
            fun words(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.getString(it) }
            val a = o.getJSONArray("rows")
            List(a.length()) { i ->
                val x = a.getJSONObject(i)
                LiveRow(x.getInt("id"), x.getInt("page"), x.getString("kind"), x.getString("name"), x.getString("value"), x.getString("help"),
                    x.getBoolean("on"), x.getBoolean("can"), words(x.optJSONArray("choices")), words(x.optJSONArray("about")), x.optInt("at", -1), x.optString("pin"))
            }
        } catch (e: JSONException) {
            null
        }
    }

    fun close() {
        if (bound) try { app.unbindService(this) } catch (ignored: IllegalArgumentException) {}
    }
}
