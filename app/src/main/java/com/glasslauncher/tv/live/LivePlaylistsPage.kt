package com.glasslauncher.tv.live

import android.content.Context
import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import java.text.NumberFormat
import kotlin.math.max
import kotlin.math.min

/**
 * Playlists, a page of cards: each with its name, whether it's in use, the days it has left, its streams, channels, guide
 * and what's set on it. OK: use it, rename it, remove it. The last card adds one. Back closes.
 */
internal class LivePlaylistsPage(c: Context, private val view: LiveView, private val live: Live) : LiveDialog(c) {
    private var list: List<LivePlaylists.Playlist> = ArrayList()
    private val infos = ArrayList<LivePlaylists.Info>()
    private var active: String? = ""
    private var pending: String? = ""
    private var at = 0
    private val page: Page = Page(c)

    init {
        reload()
        for (i in list.indices) if (list[i].id.equals(active)) at = i
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(page)
        val w = window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(0))
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        page.isFocusable = true
        page.requestFocus()
        LiveSpeech.say(page, Ui.tr("Listas", "Playlists"))
    }

    private fun reload() {
        val c = context
        list = LivePlaylists.all(c)
        active = LivePlaylists.active(c)
        pending = LivePlaylists.pending(c)
        infos.clear()
        for (p in list) infos.add(LivePlaylists.info(c, p))
        at = max(0, min(at, list.size))
        page.invalidate()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down && !e.isCanceled) dismiss()
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (!down) return true
        val was = at
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> at = max(0, at - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> at = min(list.size, at + 1)
            KeyEvent.KEYCODE_DPAD_UP -> if (at >= COLUMNS) at -= COLUMNS
            KeyEvent.KEYCODE_DPAD_DOWN -> if (at / COLUMNS < list.size / COLUMNS) at = min(list.size, at + COLUMNS)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (e.repeatCount == 0) pick()
            else -> {}
        }
        if (at != was) LiveSpeech.say(page, if (at < list.size) list[at].name() else Ui.tr("Adicionar uma lista", "Add a playlist"))
        page.invalidate()
        return true
    }

    private fun pick() {
        val c = context
        if (at >= list.size) {
            dismiss()
            view.leaveSettings()
            live.addPlaylist()
            return
        }
        val p = list[at]
        val on = p.id.equals(active)
        val labels = ArrayList<String>()
        val icons = ArrayList<String>()
        val acts = ArrayList<Runnable>()
        if (!on && p.id.equals(pending)) {
            labels.add(Ui.tr("Não mudar mais", "Don't switch after all"))
            icons.add("close")
            acts.add(Runnable {
                LivePlaylists.setPending(c, "")
                reload()
            })
        }
        if (!on) {
            labels.add(Ui.tr("Usar esta lista", "Use this playlist"))
            icons.add("play")
            acts.add(Runnable {
                dismiss()
                view.leaveSettings()
                live.switchPlaylist(p.id!!)
            })
        }
        labels.add(Ui.tr("Renomear", "Rename"))
        icons.add("list")
        acts.add(Runnable {
            LiveNamePad.ask(c, Ui.tr("Nome da lista", "Playlist name"), p.label) { name ->
                LivePlaylists.rename(c, p.id, name)
                reload()
            }
        })
        labels.add(if (on) Ui.tr("Sair da conta", "Sign out") else Ui.tr("Tirar esta lista", "Remove this playlist"))
        icons.add("delete")
        acts.add(Runnable {
            if (on) {
                dismiss()
                view.confirmSignOut()
                return@Runnable
            }
            LiveSheet.menu(c).setTitle(Ui.tr("Tirar esta lista?", "Remove this playlist?"))
                .setMessage(p.name() + ": " + Ui.tr("os favoritos, o Histórico e os lembretes dela somem.", "its favorites, History and reminders go."))
                .setIcons("delete", "close")
                .setItems(arrayOf<CharSequence>(Ui.tr("Tirar", "Remove"), Ui.tr("Cancelar", "Cancel")), DialogInterface.OnClickListener { _, w ->
                    if (w != 0) return@OnClickListener
                    LivePlaylists.remove(c, p.id)
                    view.notices.flash(Ui.tr("Lista tirada", "Playlist removed"))
                    reload()
                }).show()
        })
        LiveSheet.menu(c).setTitle(p.name()).setMessage(p.host())
            .setIcons(*icons.toTypedArray()).setItems(labels.toTypedArray<CharSequence>(), DialogInterface.OnClickListener { _, w -> acts[w].run() }).show()
    }

    private inner class Page(c: Context) : View(c) {
        private val r = RectF()
        private val fit = TextPaint()
        private var fill: Paint? = null
        private lateinit var title: Paint
        private lateinit var name: Paint
        private lateinit var sub: Paint
        private lateinit var line: Paint
        private lateinit var state: Paint
        private var k = 0f

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            line = Paint(Paint.ANTI_ALIAS_FLAG)
            line.style = Paint.Style.STROKE
            title = Ui.text(Ui.displaySemibold, 54 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            name = Ui.text(Ui.semibold, 34 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            sub = Ui.text(Ui.regular, 24 * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            state = Ui.text(Ui.medium, 26 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
        }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            LiveTheme.background(c, width, height, 1f)
            c.drawText(Ui.tr("Listas", "Playlists"), PAGE_X * k, 132 * k, title)
            val soft = LiveTheme.cinema() && LiveOptions.guideSoft(context) && !LiveTheme.highContrast
            // Two rows and a bit fit: further down, the row in focus is the second.
            val up = max(0, at / COLUMNS - 1) * (H + GAP)
            c.clipRect(0f, 190 * k, width.toFloat(), height.toFloat())
            for (i in 0..list.size) {
                val x = PAGE_X + (i % COLUMNS) * (W + GAP)
                val y = TOP + (i / COLUMNS) * (H + GAP) - up
                r.set(x * k, y * k, (x + W) * k, (y + H) * k)
                val on = i == at
                val dark = on && !soft
                val rr = 22 * k * LiveTheme.round
                fill.color = if (on && soft) 0xFF3A3A40.toInt() else LiveTheme.cell(LiveTheme.cellLater)
                if (on && !soft) LiveFocus.plate(c, r, rr, k) else c.drawRoundRect(r, rr, rr, fill)
                if (on && soft) {
                    line.strokeWidth = 3 * k
                    line.color = LiveTheme.edgeOn()
                    c.drawRoundRect(r, rr, rr, line)
                }
                name.color = if (dark) LiveTheme.ink else LiveTheme.pg(0xFFF5F5F7.toInt())
                state.color = if (dark) LiveTheme.ink else LiveTheme.pg(0xFFF5F5F7.toInt())
                sub.color = if (dark) LiveTheme.inkSoft() else LiveTheme.pg(0xFFB3B3B8.toInt())
                if (i == list.size) {
                    val t = "+  " + Ui.tr("Adicionar uma lista", "Add a playlist")
                    c.drawText(t, r.centerX() - state.measureText(t) / 2, r.centerY() + Ui.halfCap(state), state)
                    continue
                }
                val p = list[i]
                val n = infos[i]
                val tx = r.left + 34 * k
                val w = r.width() - 68 * k
                Marquee.line(c, p.name(), tx, r.top + 64 * k, w, name, k, on, this)
                Marquee.line(c, if (p.label.isEmpty()) "" else p.host(), tx, r.top + 100 * k, w, sub, k, on, this)
                val used = p.id.equals(active)
                val soon = n.daysLeft >= 0 && n.daysLeft <= 14
                val dot = if (n.daysLeft >= 0 && n.daysLeft <= 3) LiveTheme.REC else if (soon) 0xFFFFB340.toInt()
                else if (used) 0xFF4CD07D.toInt() else 0xFF8E8E93.toInt()
                fill.color = dot
                c.drawCircle(tx + 8 * k, r.top + 151 * k, 8 * k, fill)
                val st = if (soon && n.daysLeft < 2) (if (n.daysLeft == 0L) Ui.tr("Termina hoje", "Ends today") else Ui.tr("Termina amanhã", "Ends tomorrow"))
                else if (soon) Ui.tr("Termina em ", "Ends in ") + n.daysLeft + Ui.tr(" dias", " days")
                else if (used) Ui.tr("Em uso", "In use")
                else if (p.id.equals(pending)) Ui.tr("Muda quando a gravação terminar", "Switches when the recording ends")
                else Ui.tr("Guardada", "Put aside")
                Marquee.line(c, st, tx + 30 * k, r.top + 160 * k, w - 30 * k, state, k, on, this)
                val a = StringBuilder()
                if (n.channels > 0) a.append(NumberFormat.getInstance(Ui.locale()).format(n.channels.toLong())).append(Ui.tr(" canais", " channels"))
                if (n.daysLeft >= 0 && !soon) a.append(if (a.length > 0) "  ·  " else "").append(n.daysLeft).append(Ui.tr(" dias restantes", " days left"))
                Marquee.line(c, a.toString(), tx, r.top + 208 * k, w, sub, k, on, this)
                val b = StringBuilder()
                if (n.max > 0) b.append(n.max).append(if (n.max == 1) Ui.tr(" canal por vez", " stream at once") else Ui.tr(" canais ao mesmo tempo", " streams at once"))
                if (n.guideAt > 0) b.append(if (b.length > 0) "  ·  " else "").append(Ui.tr("guia ", "guide ")).append(LiveCatchup.lastTime(n.guideAt, System.currentTimeMillis()))
                Marquee.line(c, b.toString(), tx, r.top + 240 * k, w, sub, k, on, this)
                val d = StringBuilder()
                if (n.recordings > 0) d.append(n.recordings).append(if (n.recordings == 1) Ui.tr(" gravação", " recording") else Ui.tr(" gravações", " recordings"))
                if (n.reminders > 0) d.append(if (d.length > 0) ", " else "").append(n.reminders).append(if (n.reminders == 1) Ui.tr(" lembrete", " reminder") else Ui.tr(" lembretes", " reminders"))
                if (d.length > 0) Marquee.line(c, d.toString() + Ui.tr(" marcados", " set"), tx, r.top + 272 * k, w, sub, k, on, this)
            }
        }

    }

    companion object {
        private const val COLUMNS = 3
        private val PAGE_X: Float get() = LiveTheme.edge()
        private const val TOP = 226f
        private const val W = 560f
        private const val H = 300f
        private const val GAP = 24f
    }
}
