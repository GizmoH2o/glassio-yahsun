package com.glasslauncher.tv.live

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager

/**
 * Live TV's menus as Apple TV's bottom sheet: a card rising from the bottom over the dimmed video, a title and a line
 * of text, then the choices as tiles in a row (an icon in each, its name under it), the focused one bigger in the
 * theme's color. ← → choose, OK picks, Back closes. Built like an AlertDialog (title, message, items or two buttons),
 * so the menus moved over as they were; the dialogs that need typing stay AlertDialogs.
 */
internal class LiveSheet private constructor(c: Context, n: Int) : LiveDialog(c) {
    private var title: CharSequence = ""
    private var message: CharSequence = ""
    private var labels: Array<out CharSequence?> = arrayOf()
    private var checked = -1
    private var icons: Array<out String?>? = null
    private var onItem: DialogInterface.OnClickListener? = null
    private val which: IntArray = IntArray(n)        // what each tile reports (the item's index, or BUTTON_POSITIVE / NEGATIVE)
    private val sheet: Sheet = Sheet(c)

    /** As AlertDialog.Builder: setTitle, setMessage, setItems (or the two buttons), setIcons, show. */
    class Builder(private val c: Context) {
        private var title: CharSequence = ""
        private var message: CharSequence = ""
        private var items: Array<out CharSequence?>? = null
        private var icons: Array<out String?>? = null
        private var onItem: DialogInterface.OnClickListener? = null
        private var onPositive: DialogInterface.OnClickListener? = null
        private var onNegative: DialogInterface.OnClickListener? = null
        private var positive: CharSequence? = null
        private var negative: CharSequence? = null
        private var onCancel: DialogInterface.OnCancelListener? = null
        private var checked = -1

        private var list = false

        /** Long lines (a sentence each): the scrolling list, whatever how many. */
        fun asList(): Builder {
            list = true
            return this
        }

        fun setTitle(t: CharSequence?): Builder {
            title = t ?: ""
            return this
        }

        fun setMessage(m: CharSequence?): Builder {
            message = m ?: ""
            return this
        }

        fun setItems(items: Array<out CharSequence?>?, l: DialogInterface.OnClickListener?): Builder {
            this.items = items
            onItem = l
            return this
        }

        /** The items with the current one checked (and the focus on it first). */
        fun setSingleChoiceItems(items: Array<out CharSequence?>?, checked: Int, l: DialogInterface.OnClickListener?): Builder {
            this.checked = checked
            return setItems(items, l)
        }

        /** One symbol name per item (Symbols; null for none), or per button: positive first. */
        fun setIcons(vararg names: String?): Builder {
            icons = names
            return this
        }

        fun setPositiveButton(text: CharSequence?, l: DialogInterface.OnClickListener?): Builder {
            positive = text
            onPositive = l
            return this
        }

        fun setNegativeButton(text: CharSequence?, l: DialogInterface.OnClickListener?): Builder {
            negative = text
            onNegative = l
            return this
        }

        fun setOnCancelListener(l: DialogInterface.OnCancelListener?): Builder {
            onCancel = l
            return this
        }

        fun create(): LiveSheet {
            val items = items
            val n = items?.size ?: ((if (positive != null) 1 else 0) + (if (negative != null) 1 else 0))
            val s = LiveSheet(c, n)
            s.title = title
            s.message = message
            s.icons = icons
            s.checked = checked
            if (checked >= 0 && checked < n) {
                s.sheet.focus = checked
                s.sheet.at.snap(checked.toFloat())       // the highlight starts there too
            }
            if (items != null) {
                s.labels = items
                s.onItem = onItem
                for (i in 0 until n) s.which[i] = i
            } else {
                val labels = arrayOfNulls<CharSequence>(n)
                var i = 0
                if (positive != null) {
                    labels[i] = positive
                    s.which[i++] = DialogInterface.BUTTON_POSITIVE
                }
                if (negative != null) {
                    labels[i] = negative
                    s.which[i] = DialogInterface.BUTTON_NEGATIVE
                }
                s.labels = labels
                val pos = onPositive
                val neg = onNegative
                s.onItem = DialogInterface.OnClickListener { d, w ->
                    val l = if (w == DialogInterface.BUTTON_POSITIVE) pos else neg
                    l?.onClick(d, w)
                }
            }
            if (onCancel != null) s.setOnCancelListener(onCancel)
            return s
        }

        /** The list's title, the message smaller under it (a list has no other place for one). */
        private fun headed(): CharSequence {
            if (message.isEmpty() || !LiveTheme.modernDialogs(c)) return title
            val out = android.text.SpannableStringBuilder(title).append("\n")
            val from = out.length
            out.append(message)
            out.setSpan(android.text.style.RelativeSizeSpan(0.72f), from, out.length, 0)
            out.setSpan(android.text.style.ForegroundColorSpan(0xB3F5F5F7.toInt()), from, out.length, 0)
            return out
        }

        /** The sheet; a long list (more than a row of tiles) as the scrolling list instead. */
        fun show(): DialogInterface {
            val items = items
            if (items != null && (items.size > MAX_TILES || list)) {
                val b: AlertDialog.Builder = LiveTheme.dialog(c).setTitle(headed())
                if (checked >= 0) b.setSingleChoiceItems(items, checked, onItem)
                else b.setItems(items, onItem)
                if (onCancel != null) b.setOnCancelListener(onCancel)
                return b.show()
            }
            val s = create()
            s.show()
            return s
        }
    }

    private fun isChecked(i: Int): Boolean {
        return i == checked
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(sheet)
        val w = window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(0))
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        sheet.isFocusable = true
        sheet.requestFocus()
        LiveSpeech.say(sheet, title.toString() + (if (message.length > 0) ". $message" else "") +
                (if (labels.size > 0) ". " + labels[0] else ""))
    }

    /** The text under the title, again (a countdown). */
    fun setMessage(m: CharSequence?) {
        message = m ?: ""
        sheet.layout = null
        sheet.invalidate()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) cancel()
            return true
        }
        if (e.action != KeyEvent.ACTION_DOWN) return true
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                sheet.move(-1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                sheet.move(1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.repeatCount > 0 || labels.size == 0) return true
                val w = which[sheet.focus]
                dismiss()
                onItem?.onClick(this, w)
                return true
            }
            KeyEvent.KEYCODE_HOME -> return super.dispatchKeyEvent(e)
            else -> return true        // ↑ ↓ and the rest: nothing behind the sheet
        }
    }

    /** The card, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Sheet(c: Context) : View(c) {
        var focus = 0
        var layout: StaticLayout? = null
        private val appear = Spring.enter()
        val at = Spring.select()
        private val scroll = Spring.scroll()
        private val card = RectF()
        private val tile = RectF()
        private val fit = TextPaint()
        private var fill: Paint? = null
        private lateinit var shadow: Paint
        private lateinit var titlePaint: Paint
        private var label: Paint? = null
        private lateinit var labelOn: Paint
        private lateinit var inside: Paint
        private lateinit var insideOn: Paint
        private lateinit var messagePaint: TextPaint
        private var k = 0f
        private var last = 0L

        init {
            appear.target = 1f
        }

        fun move(dir: Int) {
            val n = labels.size
            if (n == 0) return
            val next = Math.max(0, Math.min(n - 1, focus + dir))
            if (next == focus) return
            focus = next
            at.target = focus.toFloat()
            LiveSpeech.say(this, labels[focus])
            invalidate()
        }

        private fun withIcons(): Boolean {
            return icons != null && icons!!.size >= labels.size
        }

        private fun tileW(): Float {
            return if (withIcons()) 210f else 0f
        }

        /** A tile's width: the icon tiles all alike; text-only ones fit their label. */
        private fun widthOf(i: Int): Float {
            if (withIcons()) return tileW()
            return Math.max(240f, Math.min(560f, inside.measureText(labels[i]!!.toString()) / k + 72))
        }

        private fun xOf(i: Int): Float {
            var x = 0f
            for (j in 0 until i) x += widthOf(j) + SHEET_GAP
            return x
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            shadow = Paint(Paint.ANTI_ALIAS_FLAG)
            titlePaint = Ui.text(Ui.displaySemibold, 40 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            messagePaint = TextPaint(Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xA6FFFFFF.toInt())))
            val label = Ui.text(Ui.medium, 24 * k, LiveTheme.pg(0x99FFFFFF.toInt()))
            label.textAlign = Paint.Align.CENTER
            this.label = label
            labelOn = Ui.text(Ui.semibold, 25 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            labelOn.textAlign = Paint.Align.CENTER
            inside = Ui.text(Ui.medium, 27 * k, LiveTheme.pg(0xD9FFFFFF.toInt()))
            inside.textAlign = Paint.Align.CENTER
            insideOn = Ui.text(Ui.semibold, 27 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            insideOn.textAlign = Paint.Align.CENTER
            layout = null
        }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (now - last) / 1000f)
            last = now
            Spring.aimed = false
            val moving = appear.step(dt) or at.step(dt) or scroll.step(dt)
            val a = Ui.clamp(appear.value)
            val h = height.toFloat()
            c.drawColor(Ui.alpha(0x99000000.toInt(), a))       // the video behind, dimmed
            val inner = (SHEET_RIGHT - SHEET_LEFT - 2 * SHEET_PAD) * k
            if (layout == null) {
                val m = message      // as it came: a country tag in it is a span (LiveCountry.Span)
                @Suppress("DEPRECATION")
                layout = if (m.length == 0) null else StaticLayout(m, messagePaint, Math.max(1, Math.round(inner)),
                    Layout.Alignment.ALIGN_NORMAL, 1.1f, 0f, false)
            }
            val layout = layout
            val iconTiles = withIcons()
            val tileH = (if (iconTiles) 150 else if (LiveTheme.pills()) 80 else 104) * k
            val labelH = if (iconTiles) (if (twoLines()) 86 else 52) * k else 0f
            val textH = (if (title.length > 0) 56 * k else 0f) + (if (layout != null) layout.height + 14 * k else 0f)
            val gapToTiles = if (textH > 0) 30 * k else 0f
            val cardH = SHEET_PAD * k + textH + (if (labels.size > 0) gapToTiles + tileH + labelH else 0f) + 52 * k
            val bottom = h - 48 * k
            val top = bottom - cardH
            c.save()
            c.translate(0f, (1 - a) * (cardH + 80 * k))
            card.set(SHEET_LEFT * k, top, SHEET_RIGHT * k, bottom)
            val cr = LiveTheme.sheetRound(k, 40f)
            shadow.color = LiveTheme.sheet()      // the style's card (Glassio's: dark glass)
            SoftShadow.draw(c, card, cr, 40 * k, 16 * k, 0x80000000.toInt())
            c.drawRoundRect(card, cr, cr, shadow)
            if (LiveTheme.sheetRim() != 0) {       // glass: its light edge all round
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = 1.5f * k
                fill.color = LiveTheme.sheetRim()
                c.drawRoundRect(card, cr, cr, fill)
                fill.style = Paint.Style.FILL
            } else {
                fill.color = LiveTheme.pg(0x14FFFFFF)      // a fine light edge along the top, as frosted glass has
                c.drawRect(card.left + cr, card.top, card.right - cr, card.top + 1.5f * k, fill)
            }
            val x0 = (SHEET_LEFT + SHEET_PAD) * k
            var y = top + SHEET_PAD * k
            if (title.length > 0) {
                Marquee.line(c, title.toString(), x0, y + 36 * k, inner, titlePaint, k, true, this)
                y += 56 * k
            }
            if (layout != null) {
                c.save()
                c.translate(x0, y)
                layout.draw(c)
                c.restore()
                y += layout.height + 14 * k
            }
            if (labels.size > 0) {
                y += gapToTiles
                // The row scrolls so the focused tile stays in the card.
                val total = xOf(labels.size - 1) + widthOf(labels.size - 1)
                val fx = xOf(focus)
                val fw = widthOf(focus)
                var target = scroll.target
                if ((fx - target) * k < 0) target = fx
                if ((fx + fw - target) * k > inner) target = fx + fw - inner / k
                target = Math.max(0f, Math.min(target, Math.max(0f, total - inner / k)))
                scroll.target = target
                c.save()
                c.clipRect(card.left + 8 * k, y - 30 * k, card.right - 8 * k, bottom)
                for (i in labels.indices) {
                    val tw = widthOf(i) * k
                    val tx = x0 + (xOf(i) - scroll.value) * k
                    val on = Math.max(0f, 1 - Math.abs(at.value - i))      // 1 on the focused one, gliding
                    val grow = on * 10 * k
                    tile.set(tx - grow, y - grow, tx + tw + grow, y + tileH + grow)
                    fill.color = if (on > 0.01f) mix(LiveTheme.surface, LiveTheme.tile, on) else LiveTheme.surface
                    // Only words: a button, a pill as everywhere in Glassio.
                    val own = 26 * k * Math.min(1.3f, LiveTheme.round)
                    val tr = if (iconTiles) own else LiveTheme.button(tile.height(), own)
                    c.drawRoundRect(tile, tr, tr, fill)
                    val text = labels[i]!!.toString()
                    if (isChecked(i)) {     // the current one: a check at the tile's corner
                        Symbols.draw(context, c, "check", tile.right - 26 * k, tile.top + 26 * k, 20 * k, LiveTheme.onTile(LiveTheme.pg(0xFFF5F5F7.toInt()), on))
                    }
                    if (iconTiles) {
                        if (icons_(i) != null) Symbols.draw(context, c, icons_(i), tile.centerX(), tile.centerY(), 46 * k,
                            LiveTheme.onTile(LiveTheme.pg(0xCCFFFFFF.toInt()), on))
                        val p = if (i == focus) labelOn else label!!
                        val lw = tw + 40 * k
                        val cut = if (p.measureText(text) > lw) splitAt(text) else -1
                        if (cut > 0) {      // too long for one line: two, split at the space nearest the middle
                            Marquee.line(c, text.substring(0, cut), tile.centerX(), y + tileH + 42 * k, lw, p, k, i == focus, this)
                            Marquee.line(c, text.substring(cut + 1), tile.centerX(), y + tileH + 76 * k, lw, p, k, i == focus, this)
                        } else {
                            Marquee.line(c, text, tile.centerX(), y + tileH + 42 * k, lw, p, k, i == focus, this)
                        }
                    } else {
                        val p = if (i == focus) insideOn else inside
                        insideOn.color = LiveTheme.ink      // on the focus
                        Marquee.line(c, text, tile.centerX(), tile.centerY() + Ui.halfCap(p), tw - 40 * k, p, k, i == focus, this)
                    }
                }
                c.restore()
            }
            c.restore()
            if (moving || Spring.aimed) postInvalidateOnAnimation()
            else last = 0
        }

        private fun icons_(i: Int): String? {
            return icons!![i]
        }

        private fun mix(from: Int, to: Int, t: Float): Int {
            val a = Math.round(((from ushr 24) and 0xFF) * (1 - t) + ((to ushr 24) and 0xFF) * t)
            val r = Math.round(((from shr 16) and 0xFF) * (1 - t) + ((to shr 16) and 0xFF) * t)
            val g = Math.round(((from shr 8) and 0xFF) * (1 - t) + ((to shr 8) and 0xFF) * t)
            val b = Math.round((from and 0xFF) * (1 - t) + (to and 0xFF) * t)
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        /** The space nearest the middle of `s` (-1: none). */
        private fun splitAt(s: String): Int {
            var best = -1
            for (i in 0 until s.length) {
                if (s[i] == ' ' && (best < 0 || Math.abs(i - s.length / 2) < Math.abs(best - s.length / 2))) best = i
            }
            return best
        }

        /** Whether a tile's name needs a second line (the card grows for it). */
        private fun twoLines(): Boolean {
            if (label == null) return false
            val lw = (tileW() + 40) * k
            for (l in labels) {
                val t = l!!.toString()
                if (labelOn.measureText(t) > lw && splitAt(t) > 0) return true
            }
            return false
        }

    }

    companion object {
        private const val MAX_TILES = 12
        private const val SHEET_LEFT = 96f
        private val SHEET_RIGHT: Float get() = LiveTheme.right()
        private const val SHEET_PAD = 64f
        private const val SHEET_GAP = 28f

        @JvmStatic
        fun menu(c: Context): Builder {
            return Builder(c)
        }
    }
}
