package com.glasslauncher.tv.live

import android.content.Context
import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Reminders, a page of their own: by day, each with its show, its channel, where it comes from and how early it's told.
 * OK: its channel, its time, record it, switch by itself, cancel (▶ puts a cancelled one back for a moment). Back closes.
 */
internal class LiveRemindersPage(c: Context, private val view: LiveView) : LiveDialog(c) {
    private val page: Page
    private val items: MutableList<LiveSchedule.Item> = ArrayList()
    private var at = 0
    private var undo: LiveSchedule.Item? = null
    private var told = ""
    private var undoUntil = 0L

    init {
        page = Page(c)
        reload()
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
        LiveSpeech.say(page, Ui.tr("Lembretes", "Reminders"))
    }

    /** A word at the foot for a moment (Live TV's own is behind this page). */
    private fun tell(what: String) {
        undo = null
        told = what
        undoUntil = SystemClock.uptimeMillis() + 3_000
        page.postDelayed({ page.invalidate() }, 3_050)
        page.invalidate()
        LiveSpeech.say(page, what)
    }

    private fun reload() {
        items.clear()
        for (it in LiveSchedule.all(context)) {
            if (LiveSchedule.RECORD != it.kind) items.add(it)
        }
        at = Math.max(0, Math.min(at, items.size - 1))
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
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> at = Math.max(0, at - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> at = Math.max(0, Math.min(items.size - 1, at + 1))
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (undo != null && SystemClock.uptimeMillis() < undoUntil) putBack()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (e.repeatCount == 0 && at < items.size) choices(items[at])
            else -> {}
        }
        if ((code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) && at < items.size) {
            val it = items[at]
            LiveSpeech.say(page, LiveSpeech.join(it.title, dayOf(it.start) + " " + Ui.time(it.start), view.nameWithCountry(it.ch)))
        }
        page.invalidate()
        return true
    }

    private fun choices(item: LiveSchedule.Item) {
        val c = context
        val labels = ArrayList<String>()
        val icons = ArrayList<String>()
        val acts = ArrayList<Runnable>()
        if (LiveSchedule.REMIND == item.kind) {       // a switch about to come: cancelled, no more
            labels.add(Ui.tr("Canal", "Channel"))
            icons.add("list")
            acts.add(Runnable { channel(item) })
            labels.add(Ui.tr("Lembrar…", "Remind me…"))
            icons.add("bell")
            acts.add(Runnable { lead(item) })
            labels.add(Ui.tr("Gravar", "Record it"))
            icons.add("record")
            acts.add(Runnable {
                LiveSchedule.cancel(c, item.key())       // (its rule doesn't set it again)
                val rec = item.`as`(LiveSchedule.RECORD)
                rec.series = null
                LiveSchedule.add(c, rec)
                tell(Ui.tr("Grava às ", "Records at ") + Ui.time(item.start))
                reload()
            })
            labels.add(if (item.auto) Ui.tr("Perguntar antes", "Ask first") else Ui.tr("Mudar sozinho", "Switch by itself"))
            icons.add("play")
            acts.add(Runnable {
                item.auto = !item.auto
                LiveSchedule.add(c, item)
                reload()
            })
        }
        labels.add(Ui.tr("Cancelar", "Cancel"))
        icons.add("close")
        acts.add(Runnable {
            LiveSchedule.cancel(c, item.key())
            undo = item
            undoUntil = SystemClock.uptimeMillis() + UNDO_MS
            page.postDelayed({ page.invalidate() }, UNDO_MS + 50)
            reload()
        })
        LiveSheet.menu(c).setTitle(item.title).setMessage(dayOf(item.start) + ", " + Ui.time(item.start) + "  ·  " + view.nameWithCountry(item.ch))
            .setIcons(*icons.toTypedArray()).setItems(labels.toTypedArray(), DialogInterface.OnClickListener { _, w -> acts[w].run() }).show()
    }

    private fun putBack() {
        val c = context
        LiveSeries.unskip(c, undo!!)
        LiveFollow.unskip(c, undo)
        LiveSchedule.add(c, undo!!)
        undo = null
        tell(Ui.tr("Lembrete de volta", "Reminder back"))
        reload()
    }

    /** Every channel showing it then, the best first. */
    private fun channel(item: LiveSchedule.Item) {
        val c = context
        val app = c.applicationContext
        Thread({
            val found = LiveFollow.showing(app, item)
            page.post {
                if (!isShowing) return@post
                if (found.size < 2) {
                    tell(Ui.tr("Nenhum outro canal no guia", "No other channel in the guide"))
                    return@post
                }
                val names = Array(found.size) { i -> view.nameWithCountry(found[i][0] as Xtream.Channel) }
                LiveSheet.menu(c).asList().setTitle(item.title).setItems(names, DialogInterface.OnClickListener { _, which ->
                    // What's followed isn't set twice anyway, and mustn't be left out should the guide move it.
                    if (LiveFollow.isAlert(item)) LiveSchedule.remove(c, item.key())
                    else LiveSchedule.cancel(c, item.key())
                    item.mine = true
                    item.ch = found[which][0] as Xtream.Channel
                    LiveSchedule.add(c, item)
                    reload()
                }).show()
            }
        }, "reminder-channels").start()
    }

    private fun lead(item: LiveSchedule.Item) {
        val c = context
        val mins = LiveOptions.REMIND_LEAD
        val names = arrayOfNulls<String>(mins.size + 1)
        names[0] = Ui.tr("Como nos ajustes", "As in Settings")
        var now = 0
        for (i in mins.indices) {
            names[i + 1] = if (mins[i] == 0) Ui.tr("Na hora", "As it starts") else mins[i].toString() + Ui.tr(" min antes", " min before")
            if (item.lead == mins[i]) now = i + 1
        }
        LiveSheet.menu(c).setTitle(Ui.tr("Lembrar…", "Remind me…")).setSingleChoiceItems(names, now, DialogInterface.OnClickListener { d, which ->
            item.lead = if (which == 0) -1 else mins[which - 1]
            LiveSchedule.add(c, item)
            d.dismiss()
            reload()
        }).show()
    }

    private fun from(item: LiveSchedule.Item): String {
        if (item.was > 0 && item.was != item.start) return Ui.tr("mudou das ", "moved from ") + Ui.time(item.was)
        if (LiveFollow.isAlert(item)) return LiveFollow.named(context, item.series!!.substring(LiveFollow.SERIES.length))
        return if (item.series != null) Ui.tr("todos os episódios", "every episode") else ""
    }

    private fun lead(c: Context, item: LiveSchedule.Item): String {
        val m = if (item.lead >= 0) item.lead else LiveOptions.remindLead(c)
        return (if (item.auto || LiveOptions.remindAuto(c) && !LiveFollow.isAlert(item)) Ui.tr("Muda sozinho  ·  ", "Switches by itself  ·  ") else "") +
                (if (m == 0) Ui.tr("na hora", "as it starts") else m.toString() + Ui.tr(" min antes", " min before"))
    }

    private inner class Page(c: Context) : View(c) {
        private val r = RectF()
        private val fit = TextPaint()
        private val scroll = Spring.scroll()
        private var fill: Paint? = null
        private lateinit var title: Paint
        private lateinit var meta: Paint
        private lateinit var heading: Paint
        private lateinit var name: Paint
        private lateinit var sub: Paint
        private lateinit var time: Paint
        private lateinit var line: Paint
        private var k = 0f
        private var last = 0L

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            line = Paint(Paint.ANTI_ALIAS_FLAG)
            line.style = Paint.Style.STROKE
            line.strokeWidth = 3 * k
            title = Ui.text(Ui.displaySemibold, 54 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            meta = Ui.text(Ui.regular, 26 * k, LiveTheme.pg(0x8CFFFFFF.toInt()))
            heading = Ui.text(Ui.semibold, 28 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
            name = Ui.text(Ui.semibold, 28 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            sub = Ui.text(Ui.regular, 23 * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            time = Ui.numbers(Ui.medium, 27 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
        }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (now - last) / 1000f)
            last = now
            Spring.aimed = false
            val moving = scroll.step(dt)
            LiveTheme.background(c, width, height, 1f)
            c.drawText(Ui.tr("Lembretes", "Reminders"), PAGE_X * k, 132 * k, title)
            c.drawText(items.size.toString() + Ui.tr(" marcados", " set"), PAGE_X * k + title.measureText(Ui.tr("Lembretes", "Reminders")) + 28 * k, 132 * k, meta)
            if (items.isEmpty()) {
                val none = Ui.tr("Nada marcado: segure OK num programa do guia.", "Nothing set: hold OK on a show in the guide.")
                c.drawText(none, (width - name.measureText(none)) / 2, height * 0.45f, name)
            }
            // Where each row goes, its day's heading before the first of it.
            var y = 0f
            var focusTop = 0f
            val tops = FloatArray(items.size)
            var day = ""
            for (i in items.indices) {
                val d = dayOf(items[i].start)
                if (d != day) y += HEAD
                day = d
                tops[i] = y
                if (i == at) focusTop = y
                y += STEP
            }
            val bottom = y
            val room = 1080 - PAGE_TOP - 70
            scroll.target = Math.max(0f, Math.min(Math.max(0f, bottom - room), focusTop - room * 0.4f))
            c.save()
            c.clipRect(0f, (PAGE_TOP - 10) * k, width.toFloat(), (PAGE_TOP + room) * k)
            day = ""
            val soft = LiveTheme.cinema() && LiveOptions.guideSoft(context) && !LiveTheme.highContrast
            for (i in items.indices) {
                val it = items[i]
                val top = PAGE_TOP + tops[i] - scroll.value
                val d = dayOf(it.start)
                if (d != day) c.drawText(d, PAGE_X * k, (top - 18) * k, heading)
                day = d
                if (top > 1080 || top + ROW < PAGE_TOP - 80) continue
                val on = i == at
                val dark = on && !soft
                r.set(PAGE_X * k, top * k, PAGE_R * k, (top + ROW) * k)
                val rr = 16 * k * LiveTheme.round
                fill.color = if (on && soft) 0xFF3A3A40.toInt() else LiveTheme.cell(LiveTheme.cellLater)
                if (on && !soft) LiveFocus.plate(c, r, rr, k) else c.drawRoundRect(r, rr, rr, fill)
                if (on && soft) {
                    line.color = LiveTheme.edgeOn()
                    c.drawRoundRect(r, rr, rr, line)
                }
                name.color = if (dark) LiveTheme.ink else LiveTheme.pg(0xFFF5F5F7.toInt())
                time.color = if (dark) LiveTheme.ink else LiveTheme.pg(0xFFF5F5F7.toInt())
                sub.color = if (dark) LiveTheme.inkSoft() else LiveTheme.pg(0xFFB3B3B8.toInt())
                val mid = r.centerY()
                c.drawText(Ui.time(it.start), r.left + 28 * k, mid + Ui.halfCap(time), time)
                val early = lead(context, it)
                val tw = sub.measureText(early)
                val x = r.left + 210 * k
                val w = r.right - 30 * k - tw - 40 * k - x
                c.drawText(early, r.right - 30 * k - tw, mid + Ui.halfCap(sub), sub)
                Marquee.line(c, if (it.title.isEmpty()) it.ch!!.name else it.title, x, mid - 6 * k, w, name, k, on, this)
                val source = from(it)
                Marquee.line(c, (if (it.ch!!.num > 0) it.ch!!.num.toString() + "  " else "") + view.nameWithCountry(it.ch) + (if (source.isEmpty()) "" else "  ·  $source"), x, mid + 26 * k, w, sub, k, on, this)
            }
            c.restore()
            val undone = undo
            if ((undone != null || !told.isEmpty()) && now < undoUntil) {
                val t = if (undone == null) told else cut(Ui.tr("Cancelado: ", "Cancelled: ") + undone.title, name, 1100 * k) + "  ·  ▶ " + Ui.tr("desfaz", "undo")
                val tw = name.measureText(t)
                r.set((width - tw) / 2 - 36 * k, 968 * k, (width + tw) / 2 + 36 * k, 1036 * k)
                fill.color = LiveTheme.sheet()
                LiveGlass.card(c, r, 34 * k, fill)
                name.color = LiveTheme.pg(0xFFF5F5F7.toInt())
                c.drawText(t, r.left + 36 * k, r.centerY() + Ui.halfCap(name), name)
            }
            if (moving || Spring.aimed) postInvalidateOnAnimation() else last = 0
        }

        private fun cut(s: String?, p: Paint, w: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s, fit, Math.max(1f, w), TextUtils.TruncateAt.END).toString()
        }
    }

    companion object {
        private const val UNDO_MS = 8_000L
        private val PAGE_X: Float get() = LiveTheme.edge()
        private val PAGE_R: Float get() = LiveTheme.right()
        private const val PAGE_TOP = 226f
        private const val ROW = 92f
        private const val STEP = 100f
        private const val HEAD = 62f

        private fun dayOf(t: Long): String {
            val day = SimpleDateFormat("yyyyDDD", Locale.ROOT)
            val d = day.format(Date(t))
            val now = System.currentTimeMillis()
            if (d == day.format(Date(now))) return Ui.tr("Hoje", "Today")
            if (d == day.format(Date(now + 24 * 3600_000L))) return Ui.tr("Amanhã", "Tomorrow")
            return SimpleDateFormat("EEEE d MMMM", Ui.locale()).format(Date(t))
        }
    }
}
