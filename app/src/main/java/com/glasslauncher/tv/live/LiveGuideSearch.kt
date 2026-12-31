package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
 * Guide… › Search, full screen (Settings › Guide search): as Live TV's search, Apple TV's and Netflix's. Which channel
 * it's for at the top, the search bar under it with the microphone at its end, the keyboard at the left and the
 * guide's channels at the right, narrowed with every letter (no OK to search). Each row: its name, its ID and where it
 * comes from; the one in use has a check. The focused row takes the white plate, a little bigger, with what's on it
 * now. Typed nothing: the suggestions. OK on a row chooses it; Back closes. Searching runs off the screen's thread.
 *
 * `header`: the channel, as shown ("2094  Cinemax Hits US"). `all`: the guide's channels ({id, name, source}).
 * `suggestions`: shown while nothing's typed. `nowId`: the guide ID in use ("" none). `start`: typed already.
 */
internal class LiveGuideSearch(
    c: Context, private val header: String?, start: String?, nowId: String?, private val all: List<Array<String>>,
    private val suggestions: List<Array<String>>, private val voice: Voice?, private val onPick: Consumer<Array<String>>
) : LiveDialog(c) {
    /** Voice input: what was said, to `done` (null for nothing). */
    fun interface Voice {
        fun listen(done: Consumer<String?>)
    }

    private val nowId: String = nowId ?: ""
    private val page: Page
    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val onNow: MutableMap<String, String> = HashMap()      // guide ID: what's on it now ("" none)
    private var query: String
    private var results: List<Array<String>> = ArrayList()
    private var gen = 0
    private var searching = false

    private var symbols = false
    private var zone = KEYS
    private var key = 0
    private var at = 0

    init {
        page = Page(c)
        query = start ?: ""
        search()
        setOnDismissListener { io.shutdownNow() }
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
        LiveSpeech.say(page, LiveSpeech.join(Ui.tr("Buscar no guia", "Search the guide"), header))
    }

    // MARK: - Searching

    /** The phone remote's keyboard types here too. */
    private val phone = com.glasslauncher.tv.data.PhonePad.Pad(header.orEmpty(), false, { query }, { setQuery(it.take(60)) }, {})

    override fun onStart() {
        super.onStart()
        com.glasslauncher.tv.data.PhonePad.show(phone)
    }

    override fun onStop() {
        com.glasslauncher.tv.data.PhonePad.hide(phone)
        super.onStop()
    }

    private fun setQuery(q: String?) {
        query = q ?: ""
        at = 0
        page.list.snap(0f)
        search()
        page.invalidate()
    }

    /** The rows for what's typed: the suggestions for nothing, else every name or ID with it (in the background). */
    private fun search() {
        val mine = ++gen
        if (query.jtrim().isEmpty()) {
            results = withNowFirst(suggestions)
            searching = false
            lookUpOnNow()
            return
        }
        searching = true
        val q = query
        try {
            io.execute {
                val found = LiveView.guideSearch(q, all, MAX_RESULTS)
                page.post(Runnable {
                    if (mine != gen) return@Runnable        // typed more since
                    results = found
                    searching = false
                    if (zone == LIST && results.isEmpty()) zone = KEYS
                    at = Math.min(at, Math.max(0, results.size - 1))
                    lookUpOnNow()
                    page.invalidate()
                })
            }
        } catch (ignored: RejectedExecutionException) {     // closed
        }
    }

    /** The guide in use first (when it's among them), then the rest. */
    private fun withNowFirst(list: List<Array<String>>): List<Array<String>> {
        val out = ArrayList<Array<String>>()
        var current: Array<String>? = null
        for (g in all) {
            if (g[0] == nowId) {
                current = g
                break
            }
        }
        if (current != null) out.add(current)
        for (g in list) if (g[0] != nowId) out.add(g)
        return out
    }

    /** What's on now on the focused row's guide channel, looked up once (shown when it comes). */
    private fun lookUpOnNow() {
        if (zone != LIST || at >= results.size) return
        val id = results[at][0]
        if (onNow.containsKey(id)) return
        onNow[id] = ""
        val app = context.applicationContext
        try {
            io.execute {
                val now = System.currentTimeMillis()
                var title = ""
                val ps = XmltvStore.programs(app, id, now - 60_000, now + 60_000)
                for (p in ps ?: emptyList()) {
                    if (p.start <= now && p.end > now) {
                        title = p.title
                        break
                    }
                }
                val t = title
                page.post {
                    onNow[id] = t
                    page.invalidate()
                }
            }
        } catch (ignored: RejectedExecutionException) {
        }
    }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) dismiss()
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (code == KeyEvent.KEYCODE_SEARCH || code == KeyEvent.KEYCODE_VOICE_ASSIST) {
            listen()
            return true
        }
        if (code == KeyEvent.KEYCODE_DEL) {
            backspace()
            return true
        }
        val ch = e.unicodeChar
        if (ch > 0 && !Character.isISOControl(ch) && code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) {
            setQuery(query + ch.toChar())      // a remote's numbers, a keyboard's letters
            return true
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> up()
            KeyEvent.KEYCODE_DPAD_DOWN -> down()
            KeyEvent.KEYCODE_DPAD_LEFT -> left()
            KeyEvent.KEYCODE_DPAD_RIGHT -> right()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.repeatCount == 0) press()
                page.invalidate()
                return true
            }
            else -> return true
        }
        LiveSpeech.say(page, focusSaid())
        lookUpOnNow()
        page.invalidate()
        return true
    }

    private fun focusSaid(): String {
        if (zone == BAR) return Ui.tr("Busca por voz", "Voice search")
        if (zone == KEYS) {
            if (key < CHARS) return chars()[key].toString()
            if (key == PAGE_KEY) return if (symbols) Ui.tr("Letras", "Letters") else Ui.tr("Símbolos", "Symbols")
            if (key == SPACE_KEY) return Ui.tr("Espaço", "Space")
            if (key == DELETE_KEY) return Ui.tr("Apagar", "Delete")
            return Ui.tr("Limpar", "Clear")
        }
        if (at < results.size) {
            val g = results[at]
            return LiveSpeech.join(g[1], g[0], if (g[0] == nowId) Ui.tr("Agora", "Now") else "")
        }
        return ""
    }

    private fun chars(): String {
        return if (symbols) SYMBOLS else LETTERS
    }

    private fun row(): Int {
        return if (key < CHARS) key / COLS else ROWS - 1
    }

    private fun col(): Int {
        return if (key < CHARS) key % COLS else BOTTOM_COL[key - CHARS]
    }

    private fun keyAt(row: Int, col: Int) {
        if (row < ROWS - 1) {
            key = row * COLS + col
            return
        }
        var i = BOTTOM_COL.size - 1
        while (i > 0 && BOTTOM_COL[i] > col) i--
        key = CHARS + i
    }

    private fun up() {
        if (zone == KEYS) {
            if (row() == 0) zone = BAR else keyAt(row() - 1, col())
        } else if (zone == LIST) {
            if (at > 0) at-- else zone = BAR
        }
    }

    private fun down() {
        if (zone == BAR) zone = KEYS
        else if (zone == KEYS) {
            if (row() < ROWS - 1) keyAt(row() + 1, col())
        } else if (zone == LIST && at + 1 < results.size) at++
    }

    private fun left() {
        if (zone == KEYS) {
            if (key >= CHARS) {
                if (key > CHARS) key--
            } else if (col() > 0) keyAt(row(), col() - 1)
        } else if (zone == LIST) {
            zone = KEYS
            keyAt(Math.min(row(), ROWS - 2), COLS - 1)
        }
    }

    private fun right() {
        if (zone == KEYS) {
            if (if (key >= CHARS) key < CLEAR_KEY else col() < COLS - 1) {
                if (key >= CHARS) key++ else keyAt(row(), col() + 1)
            } else if (!results.isEmpty()) zone = LIST
        }
    }

    private fun press() {
        if (zone == BAR) {
            listen()
        } else if (zone == KEYS) {
            if (key < CHARS) setQuery(query + chars()[key])
            else if (key == PAGE_KEY) symbols = !symbols
            else if (key == SPACE_KEY) {
                if (!query.isEmpty() && !query.endsWith(" ")) setQuery("$query ")
            } else if (key == DELETE_KEY) backspace()
            else setQuery("")
        } else if (at < results.size) {
            val g = results[at]
            dismiss()
            onPick.accept(g)
        }
    }

    private fun backspace() {
        if (!query.isEmpty()) setQuery(query.substring(0, query.length - 1))
    }

    private fun listen() {
        if (voice == null) return
        voice.listen { said ->
            if (said == null || said.jtrim().isEmpty()) return@listen
            setQuery(said.jtrim())
            zone = KEYS
            page.invalidate()
        }
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Page(c: Context) : View(c) {
        private val r = RectF()
        private val fit = TextPaint()
        private val appear = Spring.enter()
        val list = Spring.scroll()
        private val plate = Spring.select()
        private var fill: Paint? = null
        private lateinit var stroke: Paint
        private lateinit var headP: Paint
        private lateinit var headName: Paint
        private lateinit var barText: Paint
        private lateinit var barHint: Paint
        private lateinit var keyText: Paint
        private lateinit var keyTextOn: Paint
        private lateinit var count: Paint
        private lateinit var name: Paint
        private lateinit var idPaint: Paint
        private lateinit var side: Paint
        private val path = Path()
        private var k = 0f
        private var last: Long = 0

        init {
            appear.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            stroke = Paint(Paint.ANTI_ALIAS_FLAG)
            stroke.style = Paint.Style.STROKE
            stroke.strokeWidth = 3 * k
            stroke.strokeJoin = Paint.Join.ROUND
            headP = Ui.text(Ui.regular, 26 * k, 0x99FFFFFF.toInt())
            headName = Ui.text(Ui.semibold, 26 * k, 0xFFF5F5F7.toInt())
            barText = Ui.text(Ui.medium, 38 * k, 0xFFF5F5F7.toInt())
            barHint = Ui.text(Ui.regular, 36 * k, 0x80FFFFFF.toInt())
            keyText = Ui.text(Ui.medium, 32 * k, 0xD9FFFFFF.toInt())
            keyText.textAlign = Paint.Align.CENTER
            keyTextOn = Ui.text(Ui.semibold, 34 * k, 0xFFFFFFFF.toInt())
            keyTextOn.textAlign = Paint.Align.CENTER
            count = Ui.text(Ui.medium, 24 * k, 0x80FFFFFF.toInt())
            name = Ui.text(Ui.medium, 32 * k, 0xE6FFFFFF.toInt())
            idPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            idPaint.typeface = Typeface.MONOSPACE
            idPaint.textSize = Ui.step(22 * k)
            idPaint.color = 0x80FFFFFF.toInt()
            side = Ui.text(Ui.regular, 24 * k, 0x80FFFFFF.toInt())
            side.textAlign = Paint.Align.RIGHT
        }

        override fun onDraw(c: Canvas) {
            if (fill == null) return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (now - last) / 1000f)
            last = now
            // The list keeps the focused row in view: it glides once the focus nears the bottom.
            val visible = ((PAGE_RES_BOTTOM - PAGE_RES_TOP) / PAGE_ROW_STEP).toInt()
            list.target = Math.max(0, Math.min(at - visible / 2, results.size - visible)) * PAGE_ROW_STEP
            if (list.target < 0) list.target = 0f
            plate.target = if (zone == LIST) 1f else 0f
            val moving = appear.step(dt) or list.step(dt) or plate.step(dt)
            val a = Ui.clamp(appear.value)
            LiveTheme.background(c, width, height, a)
            c.save()
            c.translate(0f, (1 - a) * 40 * k)
            drawHead(c)
            drawBar(c, now)
            drawKeys(c)
            drawResults(c)
            c.restore()
            if (moving) postInvalidateOnAnimation() else last = 0
        }

        /** "Guide for 2094  Cinemax Hits US". */
        private fun drawHead(c: Canvas) {
            val lead = Ui.tr("Guia para ", "Guide for ")
            c.drawText(lead, PAGE_X * k, PAGE_HEAD_Y * k, headP)
            Marquee.line(c, header, PAGE_X * k + headP.measureText(lead), PAGE_HEAD_Y * k, (PAGE_R - PAGE_X) * k - headP.measureText(lead), headName, k, true, this)
        }

        private fun drawBar(c: Canvas, now: Long) {
            val fill = fill!!
            val micW = PAGE_BAR_H
            val barR = PAGE_R - micW - 20
            r.set(PAGE_X * k, PAGE_BAR_TOP * k, barR * k, (PAGE_BAR_TOP + PAGE_BAR_H) * k)
            fill.color = 0x1FFFFFFF
            c.drawRoundRect(r, PAGE_BAR_H / 2 * k, PAGE_BAR_H / 2 * k, fill)
            Symbols.draw(context, c, "search", r.left + 52 * k, r.centerY(), 34 * k, 0xB3FFFFFF.toInt())
            val tx = r.left + 96 * k
            val room = r.width() - 130 * k
            if (query.isEmpty()) {
                c.drawText(Ui.tr("Nome ou ID do canal no guia", "A guide channel's name or ID"), tx, r.centerY() + Ui.halfCap(barHint), barHint)
            } else {
                val shown = ellipsizeStart(query, barText, room)
                c.drawText(shown, tx, r.centerY() + Ui.halfCap(barText), barText)
                if ((now / 530) % 2 == 0L && zone != LIST) {
                    val cx = tx + barText.measureText(shown) + 6 * k
                    fill.color = LiveTheme.text
                    c.drawRect(cx, r.centerY() - 22 * k, cx + 3 * k, r.centerY() + 22 * k, fill)
                }
                postInvalidateDelayed(530)
            }
            if (voice == null) return
            val mx = (PAGE_R - micW / 2) * k
            val my = r.centerY()
            val on = zone == BAR
            fill.color = LiveTheme.surface
            if (on) LiveFocus.circle(c, mx, my, (PAGE_BAR_H / 2 + 6) * k, k) else c.drawCircle(mx, my, PAGE_BAR_H / 2 * k, fill)
            Symbols.draw(context, c, "mic", mx, my, 36 * k, if (on) LiveTheme.ink else 0xCCFFFFFF.toInt())
        }

        private fun drawKeys(c: Canvas) {
            val fill = fill!!
            val keys = chars()
            val left = PAGE_X * k
            for (row in 0 until ROWS) {
                val cols = if (row < ROWS - 1) COLS else BOTTOM_COL.size
                for (i in 0 until cols) {
                    val startCol = if (row < ROWS - 1) i else BOTTOM_COL[i]
                    val span = if (row < ROWS - 1) 1 else BOTTOM_SPAN[i]
                    val x = left + startCol * (PAGE_KEY_W + PAGE_GAP) * k
                    val y = (PAGE_KEYS_TOP + row * (PAGE_KEY_H + PAGE_GAP)) * k
                    r.set(x, y, x + (span * PAGE_KEY_W + (span - 1) * PAGE_GAP) * k, y + PAGE_KEY_H * k)
                    val index = if (row < ROWS - 1) row * COLS + i else CHARS + i
                    val on = zone == KEYS && key == index
                    if (on) r.inset(-4 * k, -4 * k)
                    if (on) LiveFocus.plate(c, r, 16 * k * LiveTheme.round, k)
                    else {
                        fill.color = if (row == ROWS - 1) LiveTheme.surface else 0x0DFFFFFF
                        c.drawRoundRect(r, 16 * k * LiveTheme.round, 16 * k * LiveTheme.round, fill)
                    }
                    val color = if (on) LiveTheme.ink else 0xD9FFFFFF.toInt()
                    val p = if (on) keyTextOn else keyText
                    keyTextOn.color = LiveTheme.ink
                    if (index < CHARS) {
                        val s = keys.substring(index, index + 1)
                        c.drawText(s, r.centerX(), r.centerY() + Ui.halfCap(p), p)
                    } else if (index == SPACE_KEY) {
                        fill.color = color
                        c.drawRoundRect(r.centerX() - 36 * k, r.centerY() + 6 * k, r.centerX() + 36 * k, r.centerY() + 11 * k, 3 * k, 3 * k, fill)
                    } else if (index == DELETE_KEY) {
                        drawDelete(c, r.centerX(), r.centerY(), color)
                    } else {
                        val ts = p.textSize
                        p.textSize = Ui.step(24 * k)
                        p.color = color
                        val label = if (index == PAGE_KEY) (if (symbols) "abc" else "&?#") else Ui.tr("Limpar", "Clear")
                        c.drawText(label, r.centerX(), r.centerY() + Ui.halfCap(p), p)
                        p.textSize = ts
                        keyText.color = 0xD9FFFFFF.toInt()
                    }
                }
            }
        }

        private fun drawResults(c: Canvas) {
            val fill = fill!!
            val left = PAGE_RES_X * k
            val right = PAGE_R * k
            val what = if (searching) Ui.tr("Buscando…", "Searching…")
                else if (query.jtrim().isEmpty()) Ui.tr("Sugestões", "Suggestions")
                else if (results.isEmpty()) Ui.tr("Nenhum canal do guia com isso", "No guide channel has that")
                else if (results.size >= MAX_RESULTS) Ui.tr("Os primeiros ", "The first ") + MAX_RESULTS + Ui.tr(": digite mais", ": type more")
                else results.size.toString() + (if (results.size == 1) Ui.tr(" canal do guia", " guide channel") else Ui.tr(" canais do guia", " guide channels"))
            c.drawText(what, left + 24 * k, (PAGE_RES_TOP - 28) * k, count)
            c.save()
            c.clipRect(left - 20 * k, (PAGE_RES_TOP - 8) * k, right + 20 * k, PAGE_RES_BOTTOM * k)
            val scroll = list.value * k
            for (i in results.indices) {
                val y = PAGE_RES_TOP * k + i * PAGE_ROW_STEP * k - scroll
                if (y + PAGE_ROW_H * k < (PAGE_RES_TOP - 8) * k) continue
                if (y > PAGE_RES_BOTTOM * k) break
                val g = results[i]
                val focused = zone == LIST && i == at
                val current = g[0] == nowId
                r.set(left, y, right, y + PAGE_ROW_H * k)
                if (focused) {
                    val grow = 8 * k * Ui.clamp(plate.value)
                    r.inset(-grow, -grow / 2)
                    LiveFocus.plate(c, r, 18 * k * LiveTheme.round, k)
                } else if (current) {
                    fill.color = LiveTheme.surface
                    c.drawRoundRect(r, 18 * k * LiveTheme.round, 18 * k * LiveTheme.round, fill)
                }
                val ink = if (focused) LiveTheme.ink else 0xE6FFFFFF.toInt()
                val soft = if (focused) (LiveTheme.ink and 0x00FFFFFF) or 0x99000000.toInt() else 0x80FFFFFF.toInt()
                var x = r.left + 28 * k
                val cy = r.centerY()
                if (current) {
                    Symbols.draw(context, c, "check", x + 14 * k, cy, 28 * k, ink)
                } else {
                    // Its initial, in a small rounded square (as a logo would sit).
                    fill.color = if (focused) 0x22000000 else 0x1FFFFFFF
                    c.drawRoundRect(x, cy - 18 * k, x + 36 * k, cy + 18 * k, 8 * k, 8 * k, fill)
                    keyText.color = soft
                    val ts = keyText.textSize
                    keyText.textSize = Ui.step(20 * k)
                    val initial = initialOf(g[1])
                    c.drawText(initial, x + 18 * k, cy + Ui.halfCap(keyText), keyText)
                    keyText.textSize = ts
                    keyText.color = 0xD9FFFFFF.toInt()
                }
                x += 60 * k
                // On the right: what's on now (the focused row), "Now" (the one in use) or where it comes from.
                val right1 = if (focused && !onNowOf(g[0]).isEmpty()) Ui.tr("Agora: ", "On now: ") + onNowOf(g[0])
                    else if (current) Ui.tr("Em uso", "Now")
                    else if (LiveGuideSources.isProvider(g[2])) Ui.tr("Provedor", "Provider") else g[2]
                // The name first (up to over half the row), then its ID, and what's left for the right side.
                val end = r.right - 28 * k
                name.color = ink
                name.typeface = if (focused) Ui.semibold else Ui.medium
                x += Marquee.line(c, g[1], x, cy + Ui.halfCap(name), (end - x) * 0.55f, name, k, focused, this) + 18 * k
                idPaint.color = soft
                x += Marquee.line(c, g[0], x, cy + Ui.halfCap(idPaint), Math.min(320 * k, end - x), idPaint, k, focused, this) + 32 * k
                side.color = soft
                if (end - x > 60 * k) Marquee.line(c, right1, end, cy + Ui.halfCap(side), end - x, side, k, focused, this)
            }
            c.restore()
        }

        /** The name's first letter, past its country and quality tags ("4K: Sky Sports" → S). */
        private fun initialOf(guideName: String?): String {
            var key = LiveMerge.nameKey(guideName ?: "")
            if (key.isEmpty()) key = (guideName ?: "").replace(Regex("^[^\\p{L}\\p{N}]+"), "")
            return if (key.isEmpty()) "?" else key.substring(0, 1).uppercase(Ui.locale())
        }

        private fun onNowOf(guideId: String): String {
            val t = onNow[guideId]
            return t ?: ""
        }

        /** ⌫: a key shape with an ×. */
        private fun drawDelete(c: Canvas, x: Float, y: Float, color: Int) {
            stroke.color = color
            val s = 15 * k
            path.reset()
            path.moveTo(x - s * 1.4f, y)
            path.lineTo(x - s * 0.6f, y - s)
            path.lineTo(x + s * 1.3f, y - s)
            path.lineTo(x + s * 1.3f, y + s)
            path.lineTo(x - s * 0.6f, y + s)
            path.close()
            c.drawPath(path, stroke)
            c.drawLine(x - s * 0.1f, y - s * 0.4f, x + s * 0.7f, y + s * 0.4f, stroke)
            c.drawLine(x + s * 0.7f, y - s * 0.4f, x - s * 0.1f, y + s * 0.4f, stroke)
        }


        private fun ellipsizeStart(s: String, p: Paint, width: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s, fit, Math.max(1f, width), TextUtils.TruncateAt.START).toString()
        }
    }

    companion object {
        // The focus: the microphone, the keyboard, the results.
        private const val BAR = 0
        private const val KEYS = 1
        private const val LIST = 2
        private const val LETTERS = "abcdefghijklmnopqrstuvwxyz1234567890"
        private const val SYMBOLS = "&'-.,:!?#+()/@*\"_;=%$€£~[]<>|^{}\\`°§"
        private const val COLS = 6
        private const val ROWS = 7
        private const val CHARS = 36
        private const val MAX_RESULTS = 200
        private const val PAGE_KEY = CHARS
        private const val SPACE_KEY = CHARS + 1
        private const val DELETE_KEY = CHARS + 2
        private const val CLEAR_KEY = CHARS + 3
        private val BOTTOM_COL = intArrayOf(0, 1, 3, 4)
        private val BOTTOM_SPAN = intArrayOf(1, 2, 1, 2)

        // The page's layout, in 1920 × 1080 space.
        private const val PAGE_X = 80f
        private const val PAGE_R = 1840f
        private const val PAGE_HEAD_Y = 84f
        private const val PAGE_BAR_TOP = 116f
        private const val PAGE_BAR_H = 96f
        private const val PAGE_KEY_W = 96f
        private const val PAGE_KEY_H = 76f
        private const val PAGE_GAP = 10f
        private const val PAGE_KEYS_TOP = 264f
        private const val PAGE_RES_X = 780f
        private const val PAGE_RES_TOP = 300f
        private const val PAGE_ROW_H = 88f
        private const val PAGE_ROW_STEP = 96f
        private const val PAGE_RES_BOTTOM = 1040f
    }
}
