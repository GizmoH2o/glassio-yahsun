package com.glasslauncher.tv.live

import android.content.Context
import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.function.Consumer

/**
 * Guide… on a channel, as a panel (Settings › Guide panel): it slides in at the right over what's behind, dimmed, as
 * Apple TV's side panels. At the top the channel (its logo, number, name and country); under it a card with the guide
 * in use (its name, ID, how it was chosen, what's on now and next); then the suggestions, the focused one on the white
 * plate with what's on it now (as Netflix's rows); and at the bottom the pills: Search, Type an ID, and Automatic when
 * it was chosen by hand. ↑ ↓ move, ← → between the pills, OK chooses, Back closes.
 */
internal class LiveGuidePanel(c: Context, private val spec: Spec) : LiveDialog(c) {
    /** What the panel is for and what it does. */
    class Spec {
        @JvmField var number = ""
        @JvmField var name = ""
        @JvmField var country = ""
        @JvmField var logoUrl = ""
        /** The guide ID in use ("" none), its name in the guide (null unknown), and how it came ("" none). */
        @JvmField var nowId = ""
        @JvmField var nowName: String? = null
        @JvmField var how = ""
        @JvmField var byHand = false
        @JvmField var suggestions: MutableList<Array<String>> = ArrayList()
        @JvmField var onPick: Consumer<Array<String>>? = null
        @JvmField var onSearch: Runnable? = null
        @JvmField var onType: Runnable? = null
        @JvmField var onAuto: Runnable? = null
    }

    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val onNow: MutableMap<String, String> = HashMap()      // guide ID: what's on it now ("" none)
    private val rows: MutableList<Array<String>> = ArrayList()
    private val pills: MutableList<Int> = ArrayList()
    private var nowNext: String? = ""
    /** The focus: a suggestion (0…), or a pill (rows.size() + its index). */
    private var focus = 0
    private val page: Page

    init {
        for (g in spec.suggestions) if (g[0] != spec.nowId && rows.size < 5) rows.add(g)
        if (spec.onSearch != null) pills.add(SEARCH)
        pills.add(TYPE)
        if (spec.byHand) pills.add(AUTO)
        page = Page(c)
        setOnDismissListener(DialogInterface.OnDismissListener { io.shutdownNow() })
        lookUp()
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
        LiveSpeech.say(page, LiveSpeech.join(Ui.tr("Guia de ", "Guide for ") + spec.name, inUseSaid(), focusSaid()))
    }

    // MARK: - Looking up

    /** What's on the guide in use now and next, and on the focused suggestion now (off the screen's thread). */
    private fun lookUp() {
        val app = context.applicationContext
        val id = if (focus < rows.size) rows[focus][0] else null
        val card = nowNext!!.isEmpty() && !spec.nowId.isEmpty()
        if (id == null && !card || id != null && onNow.containsKey(id) && !card) return
        if (id != null) onNow[id] = ""
        try {
            io.execute {
                val now = System.currentTimeMillis()
                var cardText: String? = null
                var rowText: String? = null
                if (card) {
                    val ps = XmltvStore.programs(app, spec.nowId, now - 60_000, now + 6 * 3600_000L)
                    var on: Xtream.Program? = null
                    var next: Xtream.Program? = null
                    for (p in ps!!) {
                        if (p.start <= now && p.end > now) on = p
                        else if (p.start > now && next == null) next = p
                    }
                    cardText = if (on == null) Ui.tr("Nada no guia agora", "Nothing in the guide now")
                        else on.title + Ui.tr(" · até ", " · until ") + Ui.time(on.end) +
                            (if (next == null) "" else Ui.tr(" · depois ", " · then ") + next.title)
                }
                if (id != null) {
                    for (p in XmltvStore.programs(app, id, now - 60_000, now + 60_000)!!) {
                        if (p.start <= now && p.end > now) {
                            rowText = p.title
                            break
                        }
                    }
                }
                val ct = cardText
                val rt = rowText
                page.post {
                    if (ct != null) nowNext = ct
                    if (id != null && rt != null) onNow[id] = rt
                    page.invalidate()
                }
            }
        } catch (ignored: RejectedExecutionException) {     // closed
        }
    }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) close(null)
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (e.action != KeyEvent.ACTION_DOWN) return true
        val last = rows.size + pills.size - 1
        val onPills = focus >= rows.size
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (onPills) focus = if (rows.isEmpty()) focus else rows.size - 1
                else if (focus > 0) focus--
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (!onPills) focus = if (focus + 1 < rows.size) focus + 1 else rows.size
            KeyEvent.KEYCODE_DPAD_LEFT -> if (onPills && focus > rows.size) focus--
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (onPills && focus < last) focus++
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.repeatCount == 0) press()
                return true
            }
            else -> return true
        }
        LiveSpeech.say(page, focusSaid())
        lookUp()
        page.invalidate()
        return true
    }

    private fun press() {
        if (focus < rows.size) {
            val g = rows[focus]
            close(Runnable { spec.onPick!!.accept(g) })
            return
        }
        val pill = pills[focus - rows.size]
        close(if (pill == SEARCH) spec.onSearch else if (pill == TYPE) spec.onType else spec.onAuto)
    }

    /** Slides out, then does `then`. */
    private fun close(then: Runnable?) {
        page.out(Runnable {
            dismiss()
            then?.run()
        })
    }

    private fun pillLabel(pill: Int): String {
        return if (pill == SEARCH) Ui.tr("Buscar", "Search") else if (pill == TYPE) Ui.tr("Digitar um ID", "Type an ID") else Ui.tr("Automático", "Automatic")
    }

    private fun inUseSaid(): String {
        if (spec.nowId.isEmpty()) return Ui.tr("Sem guia agora", "No guide now")
        return LiveSpeech.join(Ui.tr("Em uso", "In use"), spec.nowName ?: spec.nowId, spec.how)
    }

    private fun focusSaid(): String {
        if (focus < rows.size) return LiveSpeech.join(rows[focus][1], rows[focus][0])
        return pillLabel(pills[focus - rows.size])
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Page(c: Context) : View(c) {
        private val r = RectF()
        private val fit = TextPaint()
        private val appear = Spring.enter()
        private val plate = Spring.select()
        private var fill: Paint? = null
        private lateinit var small: Paint
        private lateinit var title: Paint
        private lateinit var cardTitle: Paint
        private lateinit var cardSub: Paint
        private lateinit var name: Paint
        private lateinit var idPaint: Paint
        private lateinit var side: Paint
        private lateinit var label: Paint
        private lateinit var pill: Paint
        private lateinit var pillOn: Paint
        private lateinit var letter: Paint
        private var k = 0f
        private var last = 0L
        private var after: Runnable? = null

        init {
            appear.target = 1f
        }

        fun out(then: Runnable?) {
            after = then
            appear.target = 0f
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            small = Ui.text(Ui.medium, 24 * k, 0x8CFFFFFF.toInt())
            title = Ui.text(Ui.semibold, 40 * k, 0xFFF5F5F7.toInt())
            cardTitle = Ui.text(Ui.semibold, 34 * k, 0xFFF5F5F7.toInt())
            cardSub = Ui.text(Ui.regular, 26 * k, 0xBFFFFFFF.toInt())
            name = Ui.text(Ui.medium, 30 * k, 0xE6FFFFFF.toInt())
            idPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            idPaint.typeface = Typeface.MONOSPACE
            idPaint.textSize = Ui.step(21 * k)
            side = Ui.text(Ui.regular, 23 * k, 0x80FFFFFF.toInt())
            side.textAlign = Paint.Align.RIGHT
            label = Ui.text(Ui.semibold, 24 * k, 0x80FFFFFF.toInt())
            pill = Ui.text(Ui.medium, 26 * k, 0xE6FFFFFF.toInt())
            pillOn = Ui.text(Ui.semibold, 26 * k, LiveTheme.ink)
            letter = Ui.text(Ui.semibold, 20 * k, 0xB3FFFFFF.toInt())
            letter.textAlign = Paint.Align.CENTER
        }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (now - last) / 1000f)
            last = now
            plate.target = 1f
            val moving = appear.step(dt) or plate.step(dt)
            val a = Ui.clamp(appear.value)
            c.drawColor(Ui.alpha(0x99000000.toInt(), a))       // what's behind, dimmed
            val left = (1920 - PAGE_W - PAGE_M) * k + (1 - a) * (PAGE_W + PAGE_M) * k
            val right = left + PAGE_W * k
            r.set(left, PAGE_M * k, right, (1080 - PAGE_M) * k)
            fill.color = LiveTheme.sheet()
            c.drawRoundRect(r, LiveTheme.sheetRound(k, 40f), LiveTheme.sheetRound(k, 40f), fill)
            if (LiveTheme.sheetRim() != 0) {
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = 1.5f * k
                fill.color = LiveTheme.sheetRim()
                c.drawRoundRect(r, LiveTheme.sheetRound(k, 40f), LiveTheme.sheetRound(k, 40f), fill)
                fill.style = Paint.Style.FILL
            }
            val x = left + PAGE_PAD * k
            val x2 = right - PAGE_PAD * k
            var y = (PAGE_M + PAGE_PAD) * k
            y = drawHeader(c, fill, x, x2, y)
            y = drawCard(c, fill, x, x2, y + 28 * k)
            drawRows(c, fill, x, x2, y + 44 * k)
            drawPills(c, fill, x, (1080 - PAGE_M - PAGE_PAD) * k)
            if (moving) postInvalidateOnAnimation()
            else {
                last = 0
                if (appear.target == 0f && after != null) {
                    val then = after
                    after = null
                    then!!.run()
                }
            }
        }

        /** The channel: its logo on a plate, "Guide for", its number and name, its country. */
        private fun drawHeader(c: Canvas, fill: Paint, x: Float, x2: Float, y: Float): Float {
            val lw = 150 * k
            val lh = 90 * k
            r.set(x, y, x + lw, y + lh)
            fill.color = 0x1FFFFFFF
            c.drawRoundRect(r, 16 * k, 16 * k, fill)
            val logo = LiveLogos.get(context, spec.logoUrl, Runnable { postInvalidate() })
            if (logo != null) {
                val s = Math.min((lw - 20 * k) / logo.width, (lh - 16 * k) / logo.height)
                val w = logo.width * s
                val h = logo.height * s
                val dst = RectF(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2)
                c.drawBitmap(logo, null, dst, fill)
            } else {
                letter.textSize = Ui.step(34 * k)
                c.drawText(initialOf(spec.name), r.centerX(), r.centerY() + Ui.halfCap(letter), letter)
                letter.textSize = Ui.step(20 * k)
            }
            val tx = x + lw + 28 * k
            c.drawText(Ui.tr("Guia de", "Guide for"), tx, y + 30 * k, small)
            val head = (if (spec.number.isEmpty()) "" else spec.number + "  ") + spec.name
            val room = x2 - tx - (if (spec.country.isEmpty()) 0f else 90 * k)
            val shown = ellipsize(head, title, room)
            c.drawText(shown, tx, y + 78 * k, title)
            if (!spec.country.isEmpty()) {      // the country, as a pill
                val px = tx + title.measureText(shown) + 16 * k
                val pw = small.measureText(spec.country) + 24 * k
                r.set(px, y + 50 * k, px + pw, y + 84 * k)
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = 2 * k
                fill.color = 0x80FFFFFF.toInt()
                c.drawRoundRect(r, 10 * k, 10 * k, fill)
                fill.style = Paint.Style.FILL
                c.drawText(spec.country, px + 12 * k, r.centerY() + Ui.halfCap(small), small)
            }
            return y + lh
        }

        /** The guide in use: how it came, its name and ID, what's on now and next. */
        private fun drawCard(c: Canvas, fill: Paint, x: Float, x2: Float, y: Float): Float {
            val h = if (spec.nowId.isEmpty()) 112 * k else 168 * k
            r.set(x, y, x2, y + h)
            fill.color = 0x1AFFFFFF
            c.drawRoundRect(r, 24 * k * LiveTheme.round, 24 * k * LiveTheme.round, fill)
            val tx = x + 28 * k
            if (spec.nowId.isEmpty()) {
                c.drawText(Ui.tr("Sem guia agora", "No guide now"), tx, y + 50 * k, cardTitle)
                c.drawText(Ui.tr("Escolha um abaixo, ou busque.", "Choose one below, or search."), tx, y + 88 * k, cardSub)
                return y + h
            }
            Symbols.draw(context, c, "check", tx + 12 * k, y + 36 * k, 22 * k, 0xB3FFFFFF.toInt())
            c.drawText(Ui.tr("Em uso", "In use") + (if (spec.how.isEmpty()) "" else " · " + spec.how), tx + 34 * k, y + 36 * k + Ui.halfCap(small), small)
            val n = ellipsize(spec.nowName ?: spec.nowId, cardTitle, (x2 - tx) * 0.6f)
            c.drawText(n, tx, y + 92 * k, cardTitle)
            if (spec.nowName != null) {
                idPaint.color = 0x8CFFFFFF.toInt()
                c.drawText(ellipsize(spec.nowId, idPaint, x2 - 28 * k - tx - cardTitle.measureText(n) - 16 * k), tx + cardTitle.measureText(n) + 16 * k, y + 92 * k, idPaint)
            }
            c.drawText(ellipsize(if (nowNext!!.isEmpty()) "…" else nowNext, cardSub, x2 - 28 * k - tx), tx, y + 138 * k, cardSub)
            return y + h
        }

        private fun drawRows(c: Canvas, fill: Paint, x: Float, x2: Float, top: Float) {
            if (rows.isEmpty()) return
            c.drawText(Ui.tr("Sugestões", "Suggestions"), x + 4 * k, top, label)
            val y = top + 22 * k
            for (i in rows.indices) {
                val g = rows[i]
                val on = i == focus
                r.set(x, y + i * PAGE_ROW_STEP * k, x2, y + i * PAGE_ROW_STEP * k + PAGE_ROW_H * k)
                if (on) {
                    val grow = 8 * k * Ui.clamp(plate.value)
                    r.inset(-grow, -grow / 2)
                    fill.color = LiveTheme.tile
                    c.drawRoundRect(r, 18 * k * LiveTheme.round, 18 * k * LiveTheme.round, fill)
                }
                val ink = if (on) LiveTheme.ink else 0xE6FFFFFF.toInt()
                val soft = if (on) (LiveTheme.ink and 0x00FFFFFF) or 0x99000000.toInt() else 0x80FFFFFF.toInt()
                var tx = r.left + 24 * k
                val cy = r.centerY()
                fill.color = if (on) 0x22000000 else 0x1FFFFFFF
                c.drawRoundRect(tx, cy - 18 * k, tx + 36 * k, cy + 18 * k, 8 * k, 8 * k, fill)
                letter.color = soft
                c.drawText(initialOf(g[1]), tx + 18 * k, cy + Ui.halfCap(letter), letter)
                tx += 56 * k
                val end = r.right - 24 * k
                name.color = ink
                name.typeface = if (on) Ui.semibold else Ui.medium
                val n = ellipsize(g[1], name, (end - tx) * 0.5f)
                c.drawText(n, tx, cy + Ui.halfCap(name), name)
                tx += name.measureText(n) + 16 * k
                idPaint.color = soft
                val idText = ellipsize(g[0], idPaint, Math.min(240 * k, end - tx))
                c.drawText(idText, tx, cy + Ui.halfCap(idPaint), idPaint)
                tx += idPaint.measureText(idText) + 24 * k
                val now = onNow[g[0]]
                val right = if (on && now != null && !now.isEmpty()) Ui.tr("Agora: ", "On now: ") + now
                    else if (LiveGuideSources.isProvider(g[2])) Ui.tr("Provedor", "Provider") else g[2]
                side.color = soft
                if (end - tx > 60 * k) c.drawText(ellipsize(right, side, end - tx), end, cy + Ui.halfCap(side), side)
            }
        }

        /** The pills along the bottom. */
        private fun drawPills(c: Canvas, fill: Paint, x: Float, bottom: Float) {
            var px = x
            for (i in pills.indices) {
                val p = pills[i]
                val on = focus == rows.size + i
                val text = pillLabel(p)
                val t = if (on) pillOn else pill
                pillOn.color = LiveTheme.ink
                val w = t.measureText(text) + 112 * k
                r.set(px, bottom - PAGE_PILL_H * k, px + w, bottom)
                if (on) r.inset(-4 * k, -4 * k)
                fill.color = if (on) LiveTheme.tile else 0x1FFFFFFF
                c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill)
                Symbols.draw(context, c, if (p == SEARCH) "search" else if (p == TYPE) "edit" else "history", r.left + 46 * k, r.centerY(), 26 * k,
                    if (on) LiveTheme.ink else 0xD9FFFFFF.toInt())
                c.drawText(text, r.left + 76 * k, r.centerY() + Ui.halfCap(t), t)
                px += w + 16 * k
            }
        }

        /** The name's first letter, past its country and quality tags ("4K: Sky Sports" → S). */
        private fun initialOf(guideName: String?): String {
            var key = LiveMerge.nameKey(guideName ?: "")
            if (key.isEmpty()) key = (guideName ?: "").replace(Regex("^[^\\p{L}\\p{N}]+"), "")
            return if (key.isEmpty()) "?" else key.substring(0, 1).uppercase(Ui.locale())
        }

        private fun ellipsize(s: String?, p: Paint, width: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
        }
    }

    companion object {
        private const val SEARCH = 0
        private const val TYPE = 1
        private const val AUTO = 2
        private const val PAGE_W = 940f
        private const val PAGE_M = 40f
        private const val PAGE_PAD = 48f
        private const val PAGE_ROW_H = 84f
        private const val PAGE_ROW_STEP = 92f
        private const val PAGE_PILL_H = 76f
    }
}
