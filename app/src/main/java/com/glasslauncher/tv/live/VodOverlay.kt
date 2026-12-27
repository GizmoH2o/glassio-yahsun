package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.StaticLayout
import android.view.KeyEvent
import android.view.View

/**
 * What's over a film or an episode on demand, in the player's look (LiveOverlay): the title, its line and round buttons,
 * a bar with the time gone and left; the button that skips an opening, a recap or the credits; the next episode's card;
 * the subtitles. OK pauses and brings the bar, ◀ ▶ move along it, ▼ ▲ go between it, the buttons and the skip.
 * Measurements in a 1920×1080 space (k = width / 1920).
 */
internal class VodOverlay(private val live: VodPlayer) : View(live) {
    private companion object {
        const val STAY_MS = 5000L
        /** The skip button by itself: this long, then only with the bar. */
        const val SKIP_MS = 10_000L
        const val TITLE_Y = 780f
        const val SUB_Y = 832f
        /** What the file is, over the title (its middle). */
        const val TAGS_Y = 684f
        const val BAR_Y = 950f
        const val ROUND = 76f
        const val GAP = 16f
        const val SKIP_H = 76f
        const val SKIP_Y = 800f
        const val SKIP_HIGH = 640f
        const val WHITE = 0xFFF5F5F7.toInt()
        const val INK = 0xFF1C1C1E.toInt()
        const val SKIP = 0
        const val BUTTONS = 1
        const val LINE = 2
        /** The opening: how faint the logo is where it isn't full yet, and the soft edge of the full part. */
        /** How far the darker middle behind the logo reaches: past the sides, so no edge shows. */
        private const val POOL = 1250f
        const val FAINT = 0.28f
        const val EDGE = 70f
        const val LOGO_W = 760f
        const val LOGO_H = 260f
        const val LOGO_Y = 500f
        const val FADE_MS = 420f
    }

    private enum class Button(val icon: String) { START("start_over"), NEXT("next"), EPISODES("list"), AUDIO("volume"), SUBTITLES("captions"), PICTURE("tv"), VERSION("swap") }

    private fun name(b: Button): String = when (b) {
        Button.START -> Ui.tr("Começar do início", "Start over")
        Button.NEXT -> Ui.tr("Próximo episódio", "Next episode")
        Button.EPISODES -> Ui.tr("Episódios", "Episodes")
        Button.AUDIO -> Ui.tr("Áudio", "Audio")
        Button.SUBTITLES -> Ui.tr("Legendas", "Subtitles")
        Button.PICTURE -> Ui.tr("Imagem", "Picture")
        Button.VERSION -> Ui.tr("Versão", "Version")
    }

    val card = LiveNextCard(this)
    private val flash = LiveFlash(this)
    private val captions = LiveCaptions(live)
    private var buttons: List<Button> = emptyList()
    private var k = 1f
    private var showing = false
    private var row = LINE
    private var focus = 0
    private var lastKey = 0L
    private var frame = 0L
    private val appear = Spring.enter()
    private val focusX = Spring.select()
    private val skipIn = Spring.enter()
    private val skipY = Spring.select(SKIP_Y)

    /** Over everything until its first picture: its own picture, dimmed, and its logo, filling as it loads. */
    private var curtain = true
    /** Going once the picture's there, 1..0. */
    private var veil = 1f
    private var full = 0f
    private var artOf = ""
    private var back: Bitmap? = null
    private var backIn = 0f
    private var logo: Bitmap? = null
    private var logoIn = 0f
    private var logoDark = false
    private val white = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
    private val hide = Paint().also { it.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private var message = ""
    private var retry = false
    private var silent = false

    /** Skips on their way: from where, to where; -1 for none. */
    private var target = -1L
    private var from = 0L
    private var run = 0
    private var runDir = 0

    private var skip: VodSkip? = null
    private var undo = false
    private var skipAt = 0L
    private var drawnSkip = ""
    private var skipPressed = false

    private var words = ""
    private var layout: StaticLayout? = null
    private var pictures: List<LiveSubtitles.Picture> = emptyList()

    private lateinit var title: Paint
    private lateinit var meta: Paint
    private lateinit var small: Paint
    private lateinit var times: Paint
    private lateinit var clock: Paint
    private lateinit var bubble: Paint
    private lateinit var skipText: Paint
    private lateinit var center: Paint
    private lateinit var centerTitle: Paint
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var bottomShade: Shader
    private lateinit var topShade: Shader
    private lateinit var pool: Shader
    private val r = RectF()
    private val path = Path()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        k = w / 1920f
        pool = RadialGradient(0f, 0f, POOL * k, intArrayOf(0x80000000.toInt(), 0x6B000000, 0x42000000, 0x1A000000, 0), floatArrayOf(0f, 0.3f, 0.55f, 0.78f, 1f), Shader.TileMode.CLAMP)
        LiveTheme.overVideo {
            title = shadowed(Ui.text(Ui.displaySemibold, 72 * k, WHITE), 10f, 0xB3000000.toInt())
            title.letterSpacing = 0.008f
            meta = shadowed(Ui.text(Ui.medium, 30 * k, -1), 7f)
            small = shadowed(Ui.text(Ui.medium, 26 * k, -1), 7f)
            small.textAlign = Paint.Align.CENTER
            times = shadowed(Ui.numbers(Ui.semibold, 26 * k, -1), 7f)
            clock = shadowed(Ui.numbers(Ui.displaySemibold, 46 * k, WHITE), 8f)
            clock.textAlign = Paint.Align.RIGHT
            bubble = Ui.text(Ui.semibold, 26 * k, INK)
            skipText = Ui.text(Ui.semibold, 30 * k, WHITE)
            center = Ui.text(Ui.medium, 30 * k, 0xCCF5F5F7.toInt())
            center.textAlign = Paint.Align.CENTER
            centerTitle = Ui.text(Ui.displaySemibold, 56 * k, WHITE)
            centerTitle.textAlign = Paint.Align.CENTER
            line.style = Paint.Style.STROKE
            line.strokeCap = Paint.Cap.ROUND
            line.strokeJoin = Paint.Join.ROUND
            topShade = LinearGradient(0f, 0f, 0f, 240 * k, 0xD9000000.toInt(), 0, Shader.TileMode.CLAMP)
            val base = LiveTheme.bg and 0x00FFFFFF
            bottomShade = LinearGradient(0f, 540 * k, 0f, h.toFloat(), intArrayOf(base, 0xD9000000.toInt() or base, 0xF5000000.toInt() or base),
                floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        }
        layout = null
        captions.changed()
    }

    private fun shadowed(p: Paint, blur: Float, color: Int = 0xCC000000.toInt()): Paint {
        p.setShadowLayer(blur * k, 0f, 2 * k, color)
        return p
    }

    // MARK: - What the player tells

    /** Another one is on its way. */
    fun opening(again: Boolean) {
        curtain = true
        veil = 1f
        if (!again) full = 0f
        silent = false
        message = ""
        retry = false
        target = -1
        removeCallbacks(go)
        captions("", emptyList())
        LiveSpeech.say(this, live.play.name + if (live.play.tv) ", " + VodPlay.label(live.play.season, live.play.episode, live.play.episodeTitle) else "")
        changed()
    }

    /** The next one, already loaded: no opening. */
    fun onward() {
        silent = false
        message = ""
        retry = false
        target = -1
        removeCallbacks(go)
        captions("", emptyList())
        LiveSpeech.say(this, VodPlay.label(live.play.season, live.play.episode, live.play.episodeTitle))
        changed()
    }

    /** Its first picture's there: the logo fills up and it all goes. */
    fun picture() {
        curtain = false
        if (Spring.still) veil = 0f
        invalidate()
    }

    /** What's shown behind it as it opens; the same title's (another episode) stays. */
    fun art(p: VodPlay) {
        val key = VodArt.backOf(p) + " " + VodArt.logoOf(p)
        if (key == artOf) return
        artOf = key
        back = null
        logo = null
        backIn = 0f
        logoIn = 0f
        VodArt.load(context, p) { b, l, dark ->
            post {
                if (artOf != key) return@post
                if (b != null) back = b
                if (l != null) {
                    logo = l
                    logoDark = dark
                }
                invalidate()
            }
        }
    }

    /** Something's asked over it: black, nothing turning. */
    fun quiet() {
        silent = true
        invalidate()
    }

    /** Tried again in a moment: the ring goes on. */
    fun waiting() {
        message = ""
        retry = false
        invalidate()
    }

    /** `again`: OK tries again. */
    fun status(text: String, again: Boolean) {
        message = text
        retry = again
        showing = false
        appear.target = 0f
        skip(null)
        if (text.isNotEmpty()) LiveSpeech.say(this, text)
        invalidate()
    }

    fun flash(text: String) = flash.show(text, 84f)

    fun captions(text: String, pics: List<LiveSubtitles.Picture>) {
        if (text == words && pics.isEmpty() && pictures.isEmpty()) return
        words = text
        layout = null
        pictures = pics
        invalidate()
    }

    /** Something of what's shown is another now. */
    fun changed() {
        val at = buttons.getOrNull(focus)
        val b = ArrayList<Button>()
        b.add(Button.START)
        if (live.next() != null) b.add(Button.NEXT)
        if (live.episodes.size > 1) b.add(Button.EPISODES)
        b.add(Button.AUDIO)
        b.add(Button.SUBTITLES)
        b.add(Button.PICTURE)
        if (live.play.copies.size > 1) b.add(Button.VERSION)
        if (b != buttons) {
            buttons = b
            focus = maxOf(0, b.indexOf(at))
            focusX.snap(x(focus))
        }
        invalidate()
    }

    fun up(): Boolean = showing

    fun hideBar() {
        showing = false
        appear.target = 0f
        invalidate()
    }

    /** What can be skipped now, null for nothing. */
    fun skip(s: VodSkip?) {
        if (s == null && undo) return      // its own few seconds
        if (s === skip && !undo) return
        undo = false
        skip = s
        skipAt = SystemClock.uptimeMillis()
        if (s == null && row == SKIP) row = LINE
        if (s != null) {
            drawnSkip = skipLabel(s, false)
            LiveSpeech.say(this, drawnSkip)
        }
        invalidate()
    }

    /** It was skipped by itself: for a few seconds, back to it. */
    fun undo(s: VodSkip) {
        if (!live.started()) return
        skip = s
        undo = true
        skipAt = SystemClock.uptimeMillis()
        drawnSkip = skipLabel(s, true)
        LiveSpeech.say(this, drawnSkip)
        postInvalidate()
    }

    private fun skipLabel(s: VodSkip, back: Boolean): String = when (s.kind) {
        VodSkip.Kind.INTRO -> if (back) Ui.tr("Ver a abertura", "Watch intro") else Ui.tr("Pular abertura", "Skip intro")
        VodSkip.Kind.RECAP -> if (back) Ui.tr("Ver o resumo", "Watch recap") else Ui.tr("Pular resumo", "Skip recap")
        VodSkip.Kind.PREVIEW -> if (back) Ui.tr("Ver a prévia", "Watch preview") else Ui.tr("Pular prévia", "Skip preview")
        VodSkip.Kind.CREDITS -> if (back) Ui.tr("Ver os créditos", "Watch credits")
            else if (live.play.tv) Ui.tr("Pular encerramento", "Skip outro") else Ui.tr("Pular créditos", "Skip credits")
    }

    private fun skipShown(): Boolean = skip != null && !card.showing() && !curtain && (showing && !undo || SystemClock.uptimeMillis() - skipAt < SKIP_MS)

    private fun pressSkip() {
        val s = skip ?: return
        if (undo) {
            undo = false
            skip = null
            live.seek(s.from)
        } else live.skip(s)
        if (row == SKIP) row = LINE
    }

    // MARK: - Keys

    private fun show(on: Int) {
        if (!showing) {
            row = on
            if (on == BUTTONS) focus = 0
            focusX.snap(x(focus))
        }
        showing = true
        appear.target = 1f
        lastKey = SystemClock.uptimeMillis()
        invalidate()
    }

    fun key(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && skipPressed) {      // the press that skipped ends here
            if (!down) skipPressed = false
            return true
        }
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down) {
                if (showing) hideBar()
                else if (card.showing()) card.back()
                else live.leave()
            }
            return true
        }
        if (!showing && card.key(e)) return true
        val once = down && e.repeatCount == 0
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                if (once) toggle()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (once) { live.pause(false); show(LINE) }; return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (once) { live.pause(true); show(LINE) }; return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { if (once) live.leave(); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (once && live.next() != null) live.goNext(false); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (once) live.seek(0); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> { if (down) step(-1, e.repeatCount); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> { if (down) step(1, e.repeatCount); return true }
            KeyEvent.KEYCODE_CAPTIONS -> { if (once) live.pickSubtitles(); return true }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> { if (once) live.pickAudio(); return true }
        }
        if (!ok && code !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) return false
        if (!down) return true
        if (live.failed()) {
            if (ok && once) live.again()
            return true
        }
        if (!live.started()) return true
        if (!showing) {
            when {
                ok && !once -> {}
                ok && skipShown() -> { skipPressed = true; pressSkip() }
                ok -> toggle()
                code == KeyEvent.KEYCODE_DPAD_LEFT -> step(-1, e.repeatCount)
                code == KeyEvent.KEYCODE_DPAD_RIGHT -> step(1, e.repeatCount)
                else -> show(BUTTONS)
            }
            return true
        }
        lastKey = SystemClock.uptimeMillis()
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> if (row == LINE) toButtons() else if (row == BUTTONS && skipShown()) { row = SKIP; LiveSpeech.say(this, drawnSkip) }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (row == SKIP) toButtons() else row = LINE
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val dir = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (row == LINE) step(dir, e.repeatCount)
                else if (row == BUTTONS) {
                    val to = (focus + dir).coerceIn(buttons.indices)
                    if (to != focus) {
                        focus = to
                        focusX.target = x(to)
                        LiveSpeech.say(this, name(buttons[to]))
                    }
                }
            }
            else -> if (once) when (row) {
                LINE -> toggle()
                SKIP -> { skipPressed = true; pressSkip() }
                else -> press(buttons[focus])
            }
        }
        invalidate()
        return true
    }

    private fun toButtons() {
        row = BUTTONS
        focusX.snap(x(focus))
        LiveSpeech.say(this, name(buttons[focus]))
    }

    private fun toggle() {
        if (!live.started()) return
        if (target >= 0) {      // skips on their way: there first
            removeCallbacks(go)
            go.run()
        }
        live.togglePause()
        show(LINE)
        LiveSpeech.say(this, if (live.paused()) Ui.tr("Pausado", "Paused") else Ui.tr("Reproduzindo", "Playing"))
    }

    private fun press(b: Button) {
        when (b) {
            Button.START -> { live.seek(0); live.pause(false) }
            Button.NEXT -> live.goNext(false)
            Button.EPISODES -> live.pickEpisode()
            Button.AUDIO -> live.pickAudio()
            Button.SUBTITLES -> live.pickSubtitles()
            Button.PICTURE -> live.pickPicture()
            Button.VERSION -> live.pickCopy()
        }
    }

    /** ◀ ▶: presses add up, and it goes there when they stop. */
    private fun step(dir: Int, repeat: Int) {
        if (!live.started()) return
        show(LINE)
        row = LINE
        run = if (repeat > 0 && dir == runDir) run + 1 else 0
        runDir = dir
        if (target < 0) from = live.position()
        target = VodPlay.target(if (target >= 0) target else from, dir * VodPlay.step(run), live.length())
        removeCallbacks(go)
        postDelayed(go, 500)
        invalidate()
    }

    private val go = Runnable {
        val to = target
        target = -1
        if (to >= 0) live.seek(to)
    }

    // MARK: - Drawing

    private fun x(i: Int): Float = LiveTheme.right() - (buttons.size - i) * (ROUND + GAP) + GAP

    override fun onDraw(c: Canvas) = LiveTheme.overVideo { drawAll(c) }

    private fun drawAll(c: Canvas) {
        val up = SystemClock.uptimeMillis()
        val dt = if (frame == 0L) 1 / 60f else Math.min(0.05f, (up - frame) / 1000f)
        frame = up
        // It goes by itself a while after the last key; paused, it stays.
        if (showing && !live.paused() && target < 0 && up - lastKey > STAY_MS && row != SKIP) hideBar()
        val s = skipShown()
        if (undo && up - skipAt >= SKIP_MS) { undo = false; skip = null }
        if (row == SKIP && !s) row = LINE
        skipIn.target = if (s) 1f else 0f
        skipY.target = if (showing) SKIP_HIGH else SKIP_Y
        if (skipIn.value < 0.01f) skipY.snap(skipY.target)
        Marquee.moving = false
        var moving = appear.step(dt) or focusX.step(dt) or skipIn.step(dt) or skipY.step(dt)
        if (!curtain) {
            if (veil > 0f) veil = maxOf(0f, veil - dt * 1000 / FADE_MS)
            drawCaptions(c)
        }
        if (veil > 0f) {
            drawOpening(c, dt)
            moving = true
        }
        if (message.isNotEmpty()) drawMessage(c)
        else if (live.loading() && !silent && !curtain && veil <= 0f) {
            line.strokeWidth = 6 * k
            line.color = 0xE6FFFFFF.toInt()
            Ui.spinner(c, width / 2f, 540 * k, 34 * k, up % 1000 / 1000f, line)
            val slowly = live.slowly()
            if (slowly.isNotEmpty()) {
                small.color = -1
                c.drawText(slowly, width / 2f, 628 * k, small)
            }
            moving = true
        }
        val a = Ui.clamp(appear.value)
        if (a > 0.004f) drawBar(c, a)
        if (skipIn.value > 0.004f) drawSkip(c, Ui.clamp(skipIn.value))
        card.draw(c, k, showing)
        if (flash.draw(c, k, width)) moving = true
        if (moving || Marquee.moving) postInvalidateOnAnimation()
        else {
            frame = 0
            if (showing) postInvalidateDelayed(if (live.paused()) 1000 else 250)
            else if (s) postInvalidateDelayed(maxOf(50, SKIP_MS - (up - skipAt)))
        }
    }

    /** Its picture, dimmed; on it the logo, faint, filled from the left as far as it has loaded. No logo: its name, the same way. */
    private fun drawOpening(c: Canvas, dt: Float) {
        val p = live.play
        val w = width.toFloat()
        val h = height.toFloat()
        val still = Spring.still
        val a = Ui.clamp(veil)
        val save = if (a < 1f) c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * a)) else c.save()
        c.drawColor(0xFF000000.toInt())
        back?.let { b ->
            backIn = if (still) 1f else minOf(1f, backIn + dt / 0.5f)
            // Fills the screen, what's over cut off evenly.
            val z = maxOf(w / b.width, h / b.height)
            r.set((w - b.width * z) / 2, (h - b.height * z) / 2, (w + b.width * z) / 2, (h + b.height * z) / 2)
            fill.color = -1
            fill.alpha = Math.round(255 * backIn)
            c.drawBitmap(b, null, r, fill)
            c.drawColor(0x99000000.toInt())
            // Darker behind the logo, fading out all round: it reads over a face as over a sky.
            c.save()
            c.translate(w / 2, LOGO_Y * k)
            c.scale(1f, 0.55f)
            fill.shader = pool
            fill.color = -1
            c.drawCircle(0f, 0f, POOL * k, fill)
            fill.shader = null
            c.restore()
        }
        if (message.isEmpty() && !silent) {
            // It moves on a little by itself, so a slow answer doesn't look like a stop; it never goes back.
            val to = if (!curtain) 1f else live.filled()
            full = if (still) maxOf(full, to) else if (to > full) minOf(to, full + (to - full) * minOf(1f, dt * (if (curtain) 5f else 14f)) + dt * 0.02f) else minOf(maxOf(full, 0.92f), full + dt * 0.012f)
            val b = logo
            if (b != null) {
                logoIn = if (still) 1f else minOf(1f, logoIn + dt / 0.3f)
                val z = minOf(LOGO_W * k / b.width, LOGO_H * k / b.height)
                r.set(w / 2 - b.width * z / 2, LOGO_Y * k - b.height * z / 2, w / 2 + b.width * z / 2, LOGO_Y * k + b.height * z / 2)
                fill.color = -1
                fill.colorFilter = if (logoDark) white else null
                fill.alpha = Math.round(255 * FAINT * logoIn)
                c.drawBitmap(b, null, r, fill)
                fill.alpha = Math.round(255 * logoIn)
                filling(c, r.left, r.top, r.right, r.bottom) { c.drawBitmap(b, null, r, fill) }
                fill.colorFilter = null
            } else {
                val half = minOf(750 * k, centerTitle.measureText(p.name) / 2)
                val y = LOGO_Y * k + Ui.halfCap(centerTitle)
                centerTitle.alpha = Math.round(255 * FAINT)
                Marquee.line(c, p.name, w / 2, y, 1500 * k, centerTitle, k, true, this)
                centerTitle.alpha = 255
                filling(c, w / 2 - half, y - 70 * k, w / 2 + half, y + 30 * k) { Marquee.line(c, p.name, w / 2, y, 1500 * k, centerTitle, k, true, this) }
            }
            val under = if (p.tv) VodPlay.label(p.season, p.episode, p.episodeTitle) else if (p.year > 0) p.year.toString() else ""
            if (under.isNotEmpty() && !(p.tv && p.pick)) Marquee.line(c, under, w / 2, (LOGO_Y + LOGO_H / 2 + 70) * k, 1500 * k, center, k, true, this)
        }
        c.restoreToCount(save)
    }

    /** What `draw` draws in that box, as far as it's full, its edge soft. */
    private inline fun filling(c: Canvas, l: Float, t: Float, e: Float, b: Float, draw: () -> Unit) {
        if (full >= 0.999f) {
            draw()
            return
        }
        val soft = EDGE * k
        val x = l - soft + (e - l + soft) * full
        val save = c.saveLayer(l, t, e, b, null)
        draw()
        hide.shader = LinearGradient(x, 0f, x + soft, 0f, -1, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(l, t, e, b, hide)
        c.restoreToCount(save)
    }

    private fun drawMessage(c: Canvas) {
        c.drawColor(0xCC000000.toInt())
        Marquee.line(c, live.play.name, width / 2f, 460 * k, 1500 * k, centerTitle, k, true, this)
        Marquee.line(c, message, width / 2f, 530 * k, 1700 * k, center, k, true, this)
        if (retry) c.drawText(Ui.tr("OK tenta de novo  ·  Voltar sai", "OK tries again  ·  Back leaves"), width / 2f, 600 * k, center)
    }

    private fun drawCaptions(c: Canvas) {
        val floor = if (showing) (if (skipShown()) 580 else 660) * k else height - 64 * k
        if (pictures.isNotEmpty()) {
            val scale = LiveOptions.CC_SIZES[LiveOptions.ccSize(live)] / LiveOptions.CC_SIZES[1]
            val at = LiveSubtitlePlace.places(pictures.map { it.part }, live.videoPlace(), width.toFloat(), height.toFloat(), scale, if (showing) floor else height.toFloat())
            for (i in at.indices) {
                r.set(at[i][0], at[i][1], at[i][2], at[i][3])
                c.drawBitmap(pictures[i].bitmap, null, r, fill.also { it.color = -1 })
            }
        }
        if (words.isEmpty()) return
        val l = layout ?: captions.layout(words, k).also { layout = it }
        captions.draw(c, l, width / 2f, floor, k)
    }

    private fun drawBar(c: Canvas, a: Float) {
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), Math.round(255 * a)) else c.save()
        fill.color = 0xFF000000.toInt()
        fill.shader = topShade
        c.drawRect(0f, 0f, width.toFloat(), 240 * k, fill)
        fill.shader = bottomShade
        c.drawRect(0f, 540 * k, width.toFloat(), height.toFloat(), fill)
        fill.shader = null
        val now = System.currentTimeMillis()
        val left = LiveTheme.edge()
        val right = LiveTheme.right()
        c.drawText(Ui.time(now), right * k, 92 * k, clock)
        c.translate(0f, (1 - a) * (1 - a) * 60 * k)

        val p = live.play
        val length = live.length()
        val at = if (target >= 0) from else live.position()
        val shown = if (target >= 0) target else at
        val room = x(0) - 40 - left
        val tags = live.streamTags()
        if (LiveOptions.streamBadgePictures(live)) LiveBadgeArt.row(live, c, tags, left * k, TAGS_Y * k, x(0) * k, 36 * k, k) { postInvalidate() }
        else if (tags.isNotEmpty()) c.drawText(LiveBadgeArt.words(tags).joinToString("  ·  "), left * k, TAGS_Y * k + Ui.halfCap(meta), meta)
        Marquee.line(c, p.name, left * k, TITLE_Y * k, room * k, title, k, true, this)
        val sub = StringBuilder(if (p.tv) VodPlay.label(p.season, p.episode, p.episodeTitle) else if (p.year > 0) p.year.toString() else "")
        if (length > 0) {
            if (sub.isNotEmpty()) sub.append("  ·  ")
            if (live.paused()) sub.append(Ui.tr("Pausado", "Paused")).append("  ·  ")
            sub.append(Ui.tr("Termina às ", "Ends ")).append(Ui.time(now + length - shown))
        }
        Marquee.line(c, sub.toString(), left * k, SUB_Y * k, room * k, meta, k, true, this)
        drawButtons(c)

        // The time gone, the line, the time left.
        val side = times.measureText(if (length >= 3600_000L) "−0:00:00" else "−00:00") + 28 * k
        val y = BAR_Y * k
        times.textAlign = Paint.Align.LEFT
        c.drawText(LiveView.clock(shown), left * k, y + Ui.halfCap(times), times)
        times.textAlign = Paint.Align.RIGHT
        c.drawText("−" + LiveView.clock(maxOf(0, length - shown)), right * k, y + Ui.halfCap(times), times)
        val l = left * k + side
        val e = right * k - side
        fun px(ms: Long): Float = l + (e - l) * if (length > 0) Ui.clamp(ms / length.toFloat()) else 0f
        val on = row == LINE
        val half = (if (on) 6 else 5) * k
        fill.color = 0x42F5F5F7
        c.drawRoundRect(l, y - half, e, y + half, half, half, fill)
        val end = px(at)
        fill.color = LiveTheme.text
        c.drawRoundRect(l, y - half, maxOf(l + 2 * half, end), y + half, half, half, fill)
        if (target >= 0) {
            fill.color = 0x80F5F5F7.toInt()
            c.drawRect(minOf(end, px(target)), y - half, maxOf(end, px(target)), y + half, fill)
        }
        fill.color = WHITE
        val thumb = (if (on) 16 else 11) * k
        r.set(end - thumb, y - thumb, end + thumb, y + thumb)
        if (on) SoftShadow.draw(c, r, thumb, 24 * k, 8 * k, 0x80000000.toInt())
        c.drawCircle(end, y, thumb, fill)
        if (target >= 0) {
            val tx = px(target)
            fill.color = INK
            c.drawCircle(tx, y, 16 * k, fill)
            line.strokeWidth = 4 * k
            line.color = WHITE
            c.drawCircle(tx, y, 16 * k, line)
            val t = LiveView.clock(target) + "  ·  " + LiveCatchup.skipLabel(target, from)
            val w = bubble.measureText(t) + 40 * k
            val bx = maxOf(l, minOf(e - w, tx - w / 2))
            r.set(bx, y - 92 * k, bx + w, y - 40 * k)
            fill.color = LiveTheme.tile
            val rr = LiveTheme.button(r.height(), LiveTheme.panelRound(14 * k))
            c.drawRoundRect(r, rr, rr, fill)
            bubble.color = LiveTheme.ink
            c.drawText(t, bx + 20 * k, r.centerY() + Ui.halfCap(bubble), bubble)
        }
        c.restoreToCount(save)
    }

    private fun plate(c: Canvas, round: Float) {
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()      // solid enough to read over any picture
        c.drawRoundRect(r, round, round, fill)
        fill.color = 0x1FFFFFFF
        c.drawRoundRect(r, round, round, fill)
        LiveTheme.rim(c, r, round, 1.5f * k)
    }

    private fun drawButtons(c: Canvas) {
        val cy = (TITLE_Y - 18) * k
        val rad = ROUND / 2 * k
        if (row == BUTTONS) {
            val fx = focusX.value * k
            r.set(fx - 4 * k, cy - rad - 4 * k, fx + ROUND * k + 4 * k, cy + rad + 4 * k)
            fill.color = LiveTheme.tile
            SoftShadow.draw(c, r, rad + 4 * k, 24 * k, 8 * k, 0x80000000.toInt())
        }
        for (i in buttons.indices) {
            val bx = x(i) * k
            r.set(bx, cy - rad, bx + 2 * rad, cy + rad)
            if (!(row == BUTTONS && i == focus)) plate(c, rad)
        }
        if (row == BUTTONS) {
            val fx = focusX.value * k
            r.set(fx - 4 * k, cy - rad - 4 * k, fx + ROUND * k + 4 * k, cy + rad + 4 * k)
            fill.color = LiveTheme.tile
            c.drawRoundRect(r, rad + 4 * k, rad + 4 * k, fill)
        }
        for (i in buttons.indices) {
            val on = row == BUTTONS && i == focus && Math.abs(focusX.value - x(i)) < 40
            val mid = (x(i) + ROUND / 2) * k
            icon(c, buttons[i].icon, mid, cy, if (on) LiveTheme.ink else WHITE)
            if (on) {
                val label = name(buttons[i])
                val half = small.measureText(label) / 2
                c.drawText(label, minOf(mid, LiveTheme.right() * k - half), cy + rad + 40 * k, small)
            }
        }
    }

    /** "next" is a triangle and a bar, drawn here: the symbols have none. */
    private fun icon(c: Canvas, name: String, x: Float, y: Float, color: Int) {
        if (name != "next") {
            Symbols.draw(context, c, name, x, y, 34 * k, color)
            return
        }
        val u = 13 * k
        path.rewind()
        path.moveTo(x - u, y - u)
        path.lineTo(x + u * 0.55f, y)
        path.lineTo(x - u, y + u)
        path.close()
        fill.color = color
        fill.style = Paint.Style.FILL_AND_STROKE
        fill.strokeWidth = 3 * k
        fill.strokeJoin = Paint.Join.ROUND
        c.drawPath(path, fill)
        fill.style = Paint.Style.FILL
        r.set(x + u * 0.85f, y - u - 1.5f * k, x + u * 0.85f + 4.5f * k, y + u + 1.5f * k)
        c.drawRoundRect(r, 2 * k, 2 * k, fill)
    }

    /** The button at the right: OK presses it while the bar's away; with the bar, ▲ goes to it. */
    private fun drawSkip(c: Canvas, a: Float) {
        val on = !showing || row == SKIP
        val pad = 32 * k
        val tw = skipText.measureText(drawnSkip)
        val w = tw + 2 * pad + 44 * k
        val cy = skipY.value * k
        val right = LiveTheme.right() * k
        r.set(right - w, cy - SKIP_H / 2 * k, right, cy + SKIP_H / 2 * k)
        val save = if (a < 0.995f) c.saveLayerAlpha(r.left - 60 * k, r.top - 60 * k, width.toFloat(), r.bottom + 70 * k, Math.round(255 * a)) else c.save()
        c.translate((1 - a) * 40 * k, 0f)
        val round = LiveTheme.button(r.height(), LiveTheme.panelRound(14 * k))
        if (on) {
            SoftShadow.draw(c, r, round, 24 * k, 8 * k, 0x80000000.toInt())
            fill.color = LiveTheme.tile
            c.drawRoundRect(r, round, round, fill)
        } else plate(c, round)
        skipText.color = if (on) LiveTheme.ink else WHITE
        val tx = r.left + pad
        c.drawText(drawnSkip, tx, cy + Ui.halfCap(skipText), skipText)
        val ink = skipText.color
        if (undo) Symbols.draw(context, c, "start_over", tx + tw + 30 * k, cy, 30 * k, ink) else icon(c, "next", tx + tw + 30 * k, cy, ink)
        c.restoreToCount(save)
    }
}
