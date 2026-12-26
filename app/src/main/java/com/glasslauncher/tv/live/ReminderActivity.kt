package com.glasslauncher.tv.live

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import org.json.JSONException
import org.json.JSONObject

/**
 * A reminder, over whatever is on (another app too): a card at the bottom right sliding in, the channel's logo, when
 * it starts, the show and the channel, and Watch (focused) or Dismiss. It goes by itself after half a minute; Watch
 * opens Live TV on the channel. The window around it is see-through, so what's playing goes on behind.
 * Switching by itself (LiveOptions.remindAuto): the card comes again just before the start, counts down and switches,
 * unless dismissed (Dismiss on the first card cancels that too).
 * A match alert (a team followed) is a panel at the right instead: every channel showing the match now (the full
 * guide's), to pick one; it goes by itself after a minute and never switches by itself.
 */
internal open class ReminderActivity : Activity() {
    private var playlist: String? = null
    /** The channels showing it then (its own first), once found. */
    private var others: List<Array<out Any?>> = ArrayList()

    /** The card's buttons, in order. */
    private fun buttons(): IntArray {
        if (playlist != null) return intArrayOf(WATCH, DISMISS)
        val more = others.size > 1
        val later = LiveOptions.snooze(this) > 0 && !countdown
        return if (more && later) intArrayOf(WATCH, OTHERS, SNOOZE, DISMISS) else if (more) intArrayOf(WATCH, OTHERS, DISMISS)
            else if (later) intArrayOf(WATCH, SNOOZE, DISMISS) else intArrayOf(WATCH, DISMISS)
    }

    private fun buttonName(b: Int): String {
        return when (b) {
            WATCH -> if (playlist != null) Ui.tr("Mudar agora", "Switch now") else if (countdown) Ui.tr("Assistir já", "Watch now") else Ui.tr("Assistir", "Watch")
            OTHERS -> Ui.tr("Outros canais  ·  ", "Other channels  ·  ") + (others.size - 1)
            SNOOZE -> Ui.tr("Em ", "In ") + LiveOptions.snooze(this) + Ui.min()
            else -> Ui.tr("Dispensar", "Dismiss")
        }
    }

    /** It comes again in a few minutes. */
    private fun snooze() {
        LiveSchedule.remove(this, item!!.`as`(LiveSchedule.SWITCH).key())
        val it = item!!.`as`(LiveSchedule.REMIND)
        it.at = System.currentTimeMillis() + LiveOptions.snooze(this) * 60_000L
        LiveSchedule.add(this, it)
        finish()
    }

    /** The other channels, in the match alerts' panel. */
    private fun showOthers() {
        card!!.removeCallbacks(timeUp)
        countdown = false
        val p = Panel(this)
        panel = p
        setContentView(p)
        p.set(item!!)
        p.found(others)
        p.postDelayed(timeUp, PANEL_STAYS_MS)
    }

    private var item: LiveSchedule.Item? = null
    private var card: Card? = null
    private var panel: Panel? = null
    /** Counting down to switching (else the card leaves by itself). */
    private var countdown = false
    private val timeUp = Runnable {
        if (countdown) watch()
        else finish()
    }

    /** A soft two-note chime as a reminder or match alert comes (Settings › Look & motion › Alert chime), its own sound. */
    private fun chime() {
        @Suppress("DEPRECATION")
        if (!applicationContext.getSharedPreferences("glass", Context.MODE_MULTI_PROCESS).getBoolean("alertChime", true)) return
        try {
            val t = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 35)
            t.startTone(ToneGenerator.TONE_PROP_BEEP2, 260)
            Handler(Looper.getMainLooper()).postDelayed({ t.release() }, 600)
        } catch (ignored: RuntimeException) {
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        LiveTheme.load(this)
        show(intent)
    }

    /** Another reminder while this one is up: it takes the card. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        show(intent)
    }

    private fun show(intent: Intent) {
        if (RecordOff.on(this)) {       // black while a recording ends: nobody is watching
            AppLog.w("live: reminder skipped, the screen is black for a recording")
            if (item == null) finish()
            return
        }
        var it: LiveSchedule.Item?
        try {
            it = LiveSchedule.Item.of(JSONObject(intent.getStringExtra(EXTRA_ITEM)))
        } catch (e: JSONException) {
            it = null
        } catch (e: NullPointerException) {
            it = null
        }
        if (it == null) {
            if (item == null) finish()
            return
        }
        // Already watching that channel in Live TV: nothing to remind of (unless asked to, in Settings).
        if (intent.getStringExtra(EXTRA_PLAYLIST) == null && !LiveOptions.remindWatching(this) && Live.watching(this, it.ch!!.id)) {
            AppLog.w("live: reminder skipped, that channel is on")
            if (item == null) finish()
            return
        }
        playlist = intent.getStringExtra(EXTRA_PLAYLIST)
        if (playlist == null && LiveFollow.isAlert(it) && !LiveOptions.matchCard(this)) {
            showPanel(it)
            return
        }
        if (panel != null) return      // a match's panel is up: it stays
        chime()
        item = it
        val left = it.start - System.currentTimeMillis()
        // A match alert (something followed) always asks: it mustn't cut into what's on by itself.
        val auto = playlist == null && it.at == 0L && (it.auto || LiveOptions.remindAuto(this) && !LiveFollow.isAlert(it))
        countdown = auto && left <= COUNTDOWN_MS + 5_000
        // Ahead of time, switching by itself: the switch comes as the show starts (Dismiss takes it out).
        if (auto && !countdown) LiveSchedule.add(this, it.`as`(LiveSchedule.SWITCH))
        if (card == null) {
            card = Card(this)
            setContentView(card)
        }
        val card = card!!
        card.focus = 0
        others = ArrayList()
        if (playlist == null) {
            val app = applicationContext
            val shown = it
            Thread({
                val found = LiveFollow.showing(app, shown)
                card.post {
                    if (item !== shown || this.card == null || panel != null) return@post
                    others = found
                    card.invalidate()
                }
            }, "reminder-others").start()
        }
        card.removeCallbacks(timeUp)
        card.postDelayed(timeUp, if (countdown) Math.max(0L, left) else STAYS_MS)
        card.invalidate()
        LiveSpeech.say(card, (if (countdown) Ui.tr("Mudando para ", "Switching to ") + LiveCountry.named(this, it.ch) + ": "
            else Ui.tr("Lembrete: ", "Reminder: ")) + it.title + ", " + LiveCountry.named(this, it.ch))
    }

    /** A match alert: the panel, its own channel at once, the others as the full guide finds them. */
    private fun showPanel(alert: LiveSchedule.Item) {
        // The same match again (another channel's alert for it): the panel already has it.
        if (panel != null && item != null && alert.series!! == item!!.series && Math.abs(alert.start - item!!.start) < 15 * 60_000L) return
        chime()
        item = alert
        if (panel == null) {
            val made = Panel(this)
            panel = made
            setContentView(made)
        }
        val p = panel!!
        p.set(alert)
        if (LiveOptions.scores(this)) {
            LiveScores.get(this).watch(p)
            LiveScores.get(this).want(alert.series!!.substring(LiveFollow.SERIES.length))
        }
        p.removeCallbacks(timeUp)
        p.postDelayed(timeUp, PANEL_STAYS_MS)
        LiveSpeech.say(p, Ui.tr("Ao vivo agora: ", "On now: ") + LiveFollow.named(this, alert.series!!.substring(LiveFollow.SERIES.length)))
        val app = applicationContext
        Thread({
            val found = LiveFollow.airing(app, alert)
            p.post {
                if (item !== alert) return@post
                // Already watching one of them: nothing to point to.
                for (row in if (LiveOptions.remindWatching(app)) ArrayList<Array<Any?>>() else found) {
                    if (Live.watching(app, (row[0] as Xtream.Channel).id)) {
                        AppLog.w("live: match panel skipped, it's on")
                        finish()
                        return@post
                    }
                }
                p.found(found)
            }
        }, "match-panel").start()
    }

    /** Dismissed: no switching later either. */
    private fun dismiss() {
        if (playlist != null) {
            finish()
            return
        }
        LiveSchedule.remove(this, item!!.`as`(LiveSchedule.SWITCH).key())
        finish()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val panel = panel
        if (panel != null) return panel.key(e) || super.dispatchKeyEvent(e)
        val card = card ?: return super.dispatchKeyEvent(e)
        if (e.action != KeyEvent.ACTION_DOWN) return true
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                card.focus = Math.max(0, Math.min(buttons().size - 1, card.focus + (if (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)))
                if (!countdown) {       // still choosing: it stays
                    card.removeCallbacks(timeUp)
                    card.postDelayed(timeUp, STAYS_MS)
                }
                card.invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                when (buttons()[Math.min(card.focus, buttons().size - 1)]) {
                    WATCH -> watch()
                    OTHERS -> showOthers()
                    SNOOZE -> snooze()
                    else -> dismiss()
                }
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                dismiss()
                return true
            }
            else -> return super.dispatchKeyEvent(e)    // Home and the rest: as usual
        }
    }

    private fun watch() {
        watch(item!!.ch)
    }

    private fun watch(ch: Xtream.Channel?) {
        if (playlist != null) {
            try {
                startActivity(HomeApps.liveIntent(this, -1, false).putExtra(Live.EXTRA_PLAYLIST, playlist))
            } catch (e: RuntimeException) {
                AppLog.w("live: couldn't open the other playlist: " + e.message)
            }
            finish()
            return
        }
        LiveSchedule.remove(this, item!!.`as`(LiveSchedule.SWITCH).key())
        try {
            startActivity(HomeApps.liveIntent(this, ch!!.id, false))
        } catch (e: RuntimeException) {
            AppLog.w("live: couldn't open the reminded channel: " + e.message)
        }
        finish()
    }

    override fun onDestroy() {
        val panel = panel
        if (panel != null) LiveScores.get(this).unwatch(panel)
        super.onDestroy()
    }

    override fun finish() {
        card?.removeCallbacks(timeUp)
        val panel = panel
        if (panel != null) {
            panel.removeCallbacks(timeUp)
            LiveScores.get(this).unwatch(panel)
        }
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    /**
     * A match alert's panel at the right (1920 × 1080 space): ON NOW, the team, the match, then a row per channel showing
     * it (logo, number and name, its title there), the focus in Live TV's theme; ↑ ↓ choose, OK watches, Back closes.
     */
    private inner class Panel(c: Context) : View(c), LiveScores.Listener {
        private val appear = Spring.enter()
        private val r = RectF()
        private val b = RectF()
        private val fit = TextPaint()
        private val rows: MutableList<Array<out Any?>> = ArrayList()
        private lateinit var fill: Paint
        private lateinit var glow: Paint
        private lateinit var small: Paint
        private lateinit var title: Paint
        private lateinit var meta: Paint
        private lateinit var rowName: Paint
        private lateinit var rowMeta: Paint
        private lateinit var hint: Paint
        private var k = 0f
        private var last = 0L
        private var focus = 0
        private var scroll = 0
        private var loading = true
        private var team: String? = ""

        init {
            appear.target = 1f
        }

        fun set(it: LiveSchedule.Item) {
            team = if (LiveFollow.isAlert(it)) LiveFollow.named(context, it.series!!.substring(LiveFollow.SERIES.length)) else it.title
            rows.clear()
            val p = Xtream.Program()
            p.title = it.title
            p.start = it.start
            p.end = it.end
            rows.add(arrayOf(it.ch, p))
            scroll = 0
            focus = scroll
            loading = true
            invalidate()
        }

        override fun changed() {
            invalidate()
        }

        override fun goal(s: LiveScores.Score, forHome: Boolean) {
            invalidate()
        }

        fun found(list: List<Array<out Any?>>) {
            if (!list.isEmpty()) {
                rows.clear()
                rows.addAll(list)
            }
            focus = Math.min(focus, rows.size - 1)
            loading = false
            invalidate()
        }

        fun key(e: KeyEvent): Boolean {
            val code = e.keyCode
            if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN && code != KeyEvent.KEYCODE_DPAD_CENTER &&
                code != KeyEvent.KEYCODE_ENTER && code != KeyEvent.KEYCODE_NUMPAD_ENTER && code != KeyEvent.KEYCODE_BACK &&
                code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) {
                return false      // Home and the rest: as usual
            }
            if (e.action != KeyEvent.ACTION_DOWN) return true
            removeCallbacks(timeUp)
            postDelayed(timeUp, PANEL_STAYS_MS)       // still choosing: it stays
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val next = Math.max(0, Math.min(rows.size - 1, focus + (if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)))
                    if (next != focus) {
                        focus = next
                        val ch = rows[focus][0] as Xtream.Channel
                        LiveSpeech.say(this, LiveSpeech.join(if (ch.num > 0) ch.num.toString() else "", LiveCountry.named(context, ch)))
                        invalidate()
                    }
                    return true
                }
                KeyEvent.KEYCODE_BACK -> {
                    finish()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return true
                else -> {
                    watch(rows[focus][0] as Xtream.Channel)
                    return true
                }
            }
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            glow = Paint(Paint.ANTI_ALIAS_FLAG)
            small = Ui.text(Ui.semibold, 22 * k, LiveTheme.text)
            title = Ui.text(Ui.displaySemibold, 44 * k, 0xFFF5F5F7.toInt())
            meta = Ui.text(Ui.medium, 24 * k, 0xB3FFFFFF.toInt())
            rowName = Ui.text(Ui.semibold, 27 * k, 0xFFF5F5F7.toInt())
            rowMeta = Ui.text(Ui.medium, 21 * k, 0xB3FFFFFF.toInt())
            hint = Ui.text(Ui.medium, 21 * k, 0x8CFFFFFF.toInt())
        }

        /** Dark in the light look too: its card is, and its words are white. */
        override fun draw(canvas: Canvas) = LiveTheme.overVideo { super.draw(canvas) }

        override fun onDraw(c: Canvas) {
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (now - last) / 1000f)
            last = now
            val moving = appear.step(dt)
            small.color = LiveTheme.text
            val a = Ui.clamp(appear.value)
            val right = width - PANEL_MARGIN * k
            val left = right - PANEL_W * k
            val top = PANEL_MARGIN * k
            // The Apple TV look: the glass is as tall as its channels need (one channel in a panel the screen's height looked unfinished).
            val tall = height - PANEL_MARGIN * k
            val wants = top + (196 + Math.max(1, rows.size) * (PANEL_ROW_H + PANEL_GAP) - PANEL_GAP + 2 + 76) * k
            val bottom = if (LiveTheme.appleGlass()) Math.min(tall, wants) else tall
            c.translate((1 - a) * 120 * k, 0f)
            r.set(left, top, right, bottom)
            glow.color = Ui.alpha(0xF2161618.toInt(), a)
            SoftShadow.draw(c, r, 28 * k * LiveTheme.round, 40 * k, 14 * k, Ui.alpha(0x99000000.toInt(), a))
            c.drawRoundRect(r, 28 * k * LiveTheme.round, 28 * k * LiveTheme.round, glow)
            glassEdge(c, r, 28 * k * LiveTheme.round, k, a)
            val x = left + 36 * k
            val tw = PANEL_W * k - 72 * k
            c.drawText(Ui.tr("AO VIVO AGORA", "ON NOW"), x, top + 62 * k, small)
            val score = if (item == null || !LiveFollow.isAlert(item)) null else LiveScores.get(context).forTerm(item!!.series!!.substring(LiveFollow.SERIES.length))
            if (score != null) {        // the score, at the line's end
                val line = score.line()
                c.drawText(line, right - 36 * k - small.measureText(line), top + 62 * k, small)
            }
            Marquee.line(c, team, x, top + 118 * k, tw, title, k, true, this)
            Marquee.line(c, if (team!! == item!!.title) "" else item!!.title, x, top + 158 * k, tw, meta, k, true, this)
            // The channels, the focused one kept in view.
            val rowsTop = top + 196 * k
            val rowsBottom = bottom - 76 * k
            val step = (PANEL_ROW_H + PANEL_GAP) * k
            val fits = Math.max(1, ((rowsBottom - rowsTop + PANEL_GAP * k) / step).toInt())
            if (focus < scroll) scroll = focus
            if (focus >= scroll + fits) scroll = focus - fits + 1
            var i = scroll
            while (i < rows.size && i < scroll + fits) {
                val ch = rows[i][0] as Xtream.Channel
                val p = rows[i][1] as Xtream.Program
                val on = i == focus
                val y = rowsTop + (i - scroll) * step
                b.set(left + 20 * k, y, right - 20 * k, y + PANEL_ROW_H * k)
                fill.color = if (on) LiveTheme.tile else 0x14FFFFFF
                fill.alpha = Math.round(Color.alpha(fill.color) * a)
                val round = 18 * k * LiveTheme.round
                c.drawRoundRect(b, round, round, fill)
                val logo = LiveLogos.get(context, ch.logo, Runnable { postInvalidate() })
                val lw = 120 * k
                val lh = 64 * k
                val lx = b.left + 20 * k
                val ly = b.centerY() - lh / 2
                if (logo != null) {
                    val s = Math.min(lw / logo.width, lh / logo.height)
                    val dw = logo.width * s
                    val dh = logo.height * s
                    r.set(lx + (lw - dw) / 2, ly + (lh - dh) / 2, lx + (lw - dw) / 2 + dw, ly + (lh - dh) / 2 + dh)
                    fill.color = 0xFFFFFFFF.toInt()
                    fill.alpha = Math.round(255 * a)
                    c.drawBitmap(logo, null, r, fill)
                }
                val tx = lx + lw + 24 * k
                val rw = b.right - 20 * k - tx
                rowName.color = if (on) LiveTheme.ink else 0xFFF5F5F7.toInt()
                rowMeta.color = if (on) Ui.alpha(LiveTheme.ink, 0.75f) else 0xB3FFFFFF.toInt()
                Marquee.line(c, (if (ch.num > 0) ch.num.toString() + "  " else "") + LiveCountry.named(context, ch), tx, b.top + 44 * k, rw, rowName, k, on, this)
                Marquee.line(c, p.title, tx, b.top + 78 * k, rw, rowMeta, k, on, this)
                i++
            }
            val foot = if (loading) Ui.tr("Procurando outros canais…", "Looking for other channels…")
                else if (rows.size == 1) Ui.tr("OK para assistir · Voltar fecha", "OK to watch · Back to close")
                else rows.size.toString() + Ui.tr(" canais · OK para assistir · Voltar fecha", " channels · OK to watch · Back to close")
            Marquee.line(c, foot, x, bottom - 34 * k, tw, hint, k, true, this)
            if (moving) postInvalidateOnAnimation()
        }

        private fun ellipsize(s: String?, p: Paint, width: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
        }
    }

    /** The card, drawn by hand like the rest of Glassio (1920 × 1080 space, k = width / 1920). */
    private inner class Card(c: Context) : View(c) {
        var focus = 0
        private val appear = Spring.enter()
        private val r = RectF()
        private val b = RectF()
        private val show = Xtream.Program()
        private val artMatrix = Matrix()
        private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private var artBitmap: Bitmap? = null
        private var artShader: BitmapShader? = null
        private val fit = TextPaint()
        private lateinit var fill: Paint
        private lateinit var glow: Paint
        private lateinit var small: Paint
        private lateinit var title: Paint
        private lateinit var meta: Paint
        private lateinit var button: Paint
        private lateinit var buttonOn: Paint
        private var k = 0f
        private var last = 0L

        init {
            appear.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            glow = Paint(Paint.ANTI_ALIAS_FLAG)
            small = Ui.text(Ui.semibold, 22 * k, LiveTheme.text)     // Live TV's theme
            title = Ui.text(Ui.displaySemibold, 40 * k, 0xFFF5F5F7.toInt())
            meta = Ui.text(Ui.medium, 24 * k, 0xB3FFFFFF.toInt())
            button = Ui.text(Ui.semibold, 24 * k, 0xFFF5F5F7.toInt())
            button.textAlign = Paint.Align.CENTER
            buttonOn = Ui.text(Ui.semibold, 24 * k, LiveTheme.ink)     // the text on the focus, in Live TV's theme
            buttonOn.textAlign = Paint.Align.CENTER
        }

        /** Dark in the light look too: its card is, and its words are white. */
        override fun draw(canvas: Canvas) = LiveTheme.overVideo { super.draw(canvas) }

        override fun onDraw(c: Canvas) {
            val item = item!!
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (now - last) / 1000f)
            last = now
            val moving = appear.step(dt)
            small.color = LiveTheme.text        // (drawn dark in the light look: the colors as they are now)
            buttonOn.color = LiveTheme.ink
            val a = Ui.clamp(appear.value)
            val w = Math.max(760f, 120 + buttonsWidth() / k) * k
            val h = 274 * k
            val right = width - 64 * k
            val bottom = height - 64 * k
            c.translate((1 - a) * 80 * k, 0f)
            r.set(right - w, bottom - h, right, bottom)
            glow.color = Ui.alpha(0xF2161618.toInt(), a)
            SoftShadow.draw(c, r, 28 * k, 40 * k, 14 * k, Ui.alpha(0x99000000.toInt(), a))
            c.drawRoundRect(r, 28 * k, 28 * k, glow)
            glassEdge(c, r, 28 * k, k, a)
            // At the left, the show's picture (its name found on TMDB), else the channel's logo as it is.
            show.title = item.title
            val artUrl = LiveArt.of(context, show, Runnable { postInvalidate() })
            val art = if (artUrl.isEmpty()) null else LiveLogos.get(context, artUrl, Runnable { postInvalidate() })
            val logo = if (art != null) null else LiveLogos.get(context, item.ch!!.logo, Runnable { postInvalidate() })
            var x = r.left + 32 * k
            if (art != null) {
                val aw = 224 * k
                val ah = aw * 9 / 16
                b.set(x, r.top + 32 * k, x + aw, r.top + 32 * k + ah)
                if (art !== artBitmap) {
                    artBitmap = art
                    artShader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                }
                val s = Math.max(b.width() / art.width, b.height() / art.height)
                artMatrix.setScale(s, s)
                artMatrix.postTranslate(b.centerX() - art.width * s / 2, b.centerY() - art.height * s / 2)
                artShader!!.setLocalMatrix(artMatrix)
                artPaint.shader = artShader
                artPaint.alpha = Math.round(255 * a)
                c.drawRoundRect(b, 14 * k, 14 * k, artPaint)
                x += aw + 28 * k
            } else if (logo != null) {
                val lw = 150 * k
                val lh = 90 * k
                val s = Math.min(lw / logo.width, lh / logo.height)
                val dw = logo.width * s
                val dh = logo.height * s
                b.set(x + (lw - dw) / 2, r.top + 40 * k + (lh - dh) / 2, x + (lw - dw) / 2 + dw, r.top + 40 * k + (lh - dh) / 2 + dh)
                fill.alpha = Math.round(255 * a)
                c.drawBitmap(logo, null, b, fill)
                x += lw + 28 * k
            }
            val left = item.start - System.currentTimeMillis()
            val `when` = if (playlist != null) Ui.time(item.start) + "  ·  " + Ui.tr("Na sua lista ", "On your playlist ") + LivePlaylists.nameOf(context, playlist)
                else if (countdown) Ui.tr("Mudando de canal em ", "Switching in ") + Math.max(0L, (left + 999) / 1000) + " s"
                else if (left > 30_000) Ui.tr("Começa às ", "Starts at ") + Ui.time(item.start) else Ui.tr("Começando agora", "Starting now")
            val tw = r.right - 32 * k - x
            // In the accent (the profile's colour), as Glassio's Up next card has its line, the same over Home or anywhere.
            val was = small.color
            small.color = LiveTheme.accent
            Marquee.line(c, `when`.uppercase(Ui.locale()), x, r.top + 58 * k, tw, small, k, true, this)
            small.color = was
            Marquee.line(c, if (item.title.isEmpty()) item.ch!!.name else item.title, x, r.top + 106 * k, tw, title, k, true, this)
            Marquee.line(c, (if (item.ch!!.num > 0) item.ch!!.num.toString() + "  " else "") + LiveCountry.named(context, item.ch), x, r.top + 142 * k, tw, meta, k, true, this)
            // Watch, then Dismiss.
            val bh = 60 * k
            val by = r.bottom - 32 * k - bh
            var bx = r.right - 32 * k - buttonsWidth()
            val all = buttons()
            for (i in all.indices) {
                val t = buttonName(all[i])
                val bw = buttonWidth(t)
                drawButton(c, bx, by, bw, bh, t, i == Math.min(focus, all.size - 1))
                bx += bw + 16 * k
            }
            if (moving) postInvalidateOnAnimation()
            else if (countdown) postInvalidateDelayed(250)      // the seconds
        }

        private fun buttonWidth(t: String): Float {
            return Math.max(190 * k, button.measureText(t) + 60 * k)
        }

        private fun buttonsWidth(): Float {
            var w = 0f
            for (b in buttons()) w += buttonWidth(buttonName(b)) + 16 * k
            return w - 16 * k
        }

        private fun drawButton(c: Canvas, x: Float, y: Float, w: Float, h: Float, text: String, on: Boolean) {
            b.set(x, y, x + w, y + h)
            fill.color = if (on) LiveTheme.tile else 0x2EFFFFFF     // the focus: Live TV's theme
            c.drawRoundRect(b, h / 2, h / 2, fill)
            val p = if (on) buttonOn else button
            c.drawText(text, b.centerX(), b.centerY() + Ui.halfCap(p), p)
        }

        private fun ellipsize(s: String?, p: Paint, width: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s, fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
        }
    }

    companion object {
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        /** The Apple TV look: a card's fine light edge, as every other glass card has. */
        private fun glassEdge(c: Canvas, r: RectF, round: Float, k: Float, a: Float) {
            if (!LiveTheme.appleGlass()) return
            edge.strokeWidth = 1.5f * k
            edge.color = Ui.alpha(LiveTheme.sheetRim(), a)
            c.drawRoundRect(r, round, round, edge)
        }

        private const val EXTRA_ITEM = "com.glasslauncher.tv.live.extra.REMINDER"
        private const val STAYS_MS = 30_000L
        private const val PANEL_STAYS_MS = 60_000L
        /** How long before the start the switching card counts down. */
        const val COUNTDOWN_MS = 10_000L

        /** The playlist put aside it's set on (Switch now), else null. */
        const val EXTRA_PLAYLIST = "com.glasslauncher.tv.live.extra.REMINDER_PLAYLIST"
        private const val WATCH = 0
        private const val OTHERS = 1
        private const val SNOOZE = 2
        private const val DISMISS = 3
        private const val PANEL_W = 720f
        private const val PANEL_MARGIN = 48f
        private const val PANEL_ROW_H = 104f
        private const val PANEL_GAP = 8f

        @JvmStatic
        fun intent(c: Context, it: LiveSchedule.Item): Intent {
            val i = Intent(c, ReminderActivity::class.java)
            try {
                i.putExtra(EXTRA_ITEM, it.json().toString())
            } catch (ignored: JSONException) {
            }
            return i
        }
    }
}
