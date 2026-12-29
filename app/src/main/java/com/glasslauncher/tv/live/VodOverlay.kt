package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.StaticLayout
import android.view.KeyEvent
import android.view.View

/**
 * What's over a film or an episode on demand: its logo or name, what it is, the time gone and left on a line that's cut
 * where the recap, the opening and the credits are, and under it buttons with their names; the button that skips an
 * opening, a recap or the credits; the next episode's page (VodUpNext); the subtitles. OK pauses and brings it all.
 * Paused and left alone it makes way for the pause screen (VodPause), and then the dark.
 * ◀ ▶ once: ten seconds; more, or held: along the film, with pictures of what's there (VodPeeks), till OK or a moment's
 * wait plays from there, and Back returns. ▼ ▲ go between the skip, the line and the buttons.
 * Measurements in a 1920×1080 space (k = width / 1920).
 */
internal class VodOverlay(private val live: VodPlayer) : View(live) {
    private companion object {
        const val STAY_MS = 5000L
        /** The skip button by itself: this long, then only with the bar. */
        const val SKIP_MS = 10_000L
        /** From the bottom up: the buttons' top, the line's middle, what it is (its middle), where the logo or name ends. */
        const val ROW_Y = 940f
        const val BUTTON = 76f
        const val GAP = 16f
        const val PAD = 32f
        const val BAR_Y = 880f
        const val SUB_Y = 802f
        const val NAME_Y = 764f
        const val NAME_W = 620f
        const val NAME_H = 150f
        const val SKIP_H = 88f
        const val SKIP_Y = 940f
        const val SKIP_HIGH = 764f
        /** Going along: the picture there and those beside it, their feet, and the space between. */
        const val PEEK_W = 560f
        const val SIDE_W = 300f
        const val PEEK_Y = 750f
        const val SIDE_Y = 774f
        const val PEEK_GAP = 24f
        const val HINT_Y = 976f
        /** One press goes there soon, a few a little later; further along the film there's time to look. */
        const val SOON_MS = 700L
        const val NEAR_MS = 1600L
        const val LOOK_MS = 3500L
        /** Waiting for OK this long (not while it's paused): it stays where it is. */
        const val WAIT_MS = 12_000L
        const val WHITE = 0xFFF5F5F7.toInt()
        const val INK = 0xFF1C1C1E.toInt()
        const val SKIP = 0
        const val BUTTONS = 1
        const val LINE = 2
        /** The opening's words stay this long over the picture. */
        const val WORDS_MS = 1800L
        const val FADE_MS = OpeningLook.FADE_MS
    }

    private enum class Button(val icon: String) { SET("collection"), EPISODES("list"), TRACKS("captions"), NEXT("next"), START("start_over"), PICTURE("tv"), VERSION("swap") }

    private fun name(b: Button): String = when (b) {
        Button.SET -> Ui.tr("Coleção", "Collection")
        Button.EPISODES -> Ui.tr("Episódios", "Episodes")
        Button.TRACKS -> Ui.tr("Áudio e legendas", "Audio and subtitles")
        Button.NEXT -> live.nextName()
        Button.START -> Ui.tr("Começar do início", "Start over")
        Button.PICTURE -> Ui.tr("Imagem", "Picture")
        Button.VERSION -> Ui.tr("Versão", "Version")
    }

    val page = VodUpNext(this)
    /** After a collection's last title. */
    val end = VodSetEnd(this)
    private val rest = VodPause(this, live)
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
    /** The focused button's sides, and how far the row has gone along when it's longer than the screen. */
    private val focusL = Spring.select()
    private val focusR = Spring.select()
    private val along = Spring.scroll()
    private val skipIn = Spring.enter()
    private val skipY = Spring.select(SKIP_Y)

    /** Over everything until its first picture: its own picture, and its logo, filling as it loads (OpeningLook, as Live TV opens). */
    private var curtain = true
    /** Going once the picture's there, 1..0. */
    private var veil = 1f
    private val look = OpeningLook()
    /** The words over the picture once it's there, 1..0, and when it came. */
    private var said = 0f
    private var hereAt = 0L
    private var tint = 0
    private var artAt = 0L
    private var strong = Paint()
    private var soft = Paint()
    private var artOf = ""
    private var back: Bitmap? = null
    private var backIn = 0f
    private var logo: Bitmap? = null
    private var logoIn = 0f
    private var logoDark = false
    private val white = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
    private var message = ""
    private var retry = false
    private var silent = false

    /** Skips on their way: from where, to where; -1 for none. */
    private var target = -1L
    private var from = 0L
    private var wentAt = 0L
    private var run = 0
    private var runDir = 0
    private var presses = 0
    /** It goes there with OK, not by itself. */
    private var asks = false
    private var stepBy = 10_000L
    /** Only the line is up, for a skip: not the name and the buttons. */
    private var lean = false
    /** How much of what's for going along is there, rather than the name and the buttons; the pictures' own way in, and along. */
    private val browse = Spring.enter()
    private val strip = Spring.enter()
    private val slide = Spring.select()

    private var skip: VodSkip? = null
    private var undo = false
    private var skipAt = 0L
    private var drawnSkip = ""
    private var skipPressed = false
    /** The next episode's button, near an end whose credits aren't marked: what it does, and what Back on it does. */
    private var nextGo: (() -> Unit)? = null
    private var nextNo: () -> Unit = {}
    /** A panel is up at the right: the subtitles keep clear of it. */
    var beside = false
        set(on) {
            field = on
            layout = null
            invalidate()
        }

    private var words = ""
    private var layout: StaticLayout? = null
    private var pictures: List<LiveSubtitles.Picture> = emptyList()

    private lateinit var title: Paint
    private lateinit var meta: Paint
    private lateinit var small: Paint
    private lateinit var hint: Paint
    private lateinit var label: Paint
    private lateinit var there: Paint
    private lateinit var times: Paint
    private lateinit var clock: Paint
    private lateinit var skipText: Paint
    private lateinit var center: Paint
    private lateinit var centerTitle: Paint
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var bottomShade: Shader
    private lateinit var topShade: Shader
    private val r = RectF()
    private val path = Path()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        k = w / 1920f
        LiveTheme.overVideo {
            title = shadowed(Ui.text(Ui.displaySemibold, 72 * k, WHITE), 10f, 0xB3000000.toInt())
            title.letterSpacing = 0.008f
            meta = shadowed(Ui.text(Ui.medium, 32 * k, -1), 7f)
            small = shadowed(Ui.text(Ui.medium, 26 * k, -1), 7f)
            small.textAlign = Paint.Align.CENTER
            times = shadowed(Ui.numbers(Ui.semibold, 28 * k, -1), 7f)
            clock = shadowed(Ui.numbers(Ui.displaySemibold, 36 * k, WHITE), 8f)
            clock.textAlign = Paint.Align.RIGHT
            hint = shadowed(Ui.text(Ui.medium, 26 * k, WHITE), 7f)
            label = Ui.text(Ui.semibold, 28 * k, WHITE)
            there = shadowed(Ui.numbers(Ui.displaySemibold, 44 * k, WHITE), 8f)
            skipText = Ui.text(Ui.semibold, 32 * k, WHITE)
            center = Ui.text(Ui.medium, 30 * k, 0xCCF5F5F7.toInt())
            center.textAlign = Paint.Align.CENTER
            centerTitle = Ui.text(Ui.displaySemibold, 56 * k, WHITE)
            centerTitle.textAlign = Paint.Align.CENTER
            strong = Ui.text(Ui.semibold, 32 * k, WHITE)
            soft = Ui.text(Ui.medium, 28 * k, 0xFFC9CED1.toInt())
            look.restyle()
            line.style = Paint.Style.STROKE
            line.strokeCap = Paint.Cap.ROUND
            line.strokeJoin = Paint.Join.ROUND
            topShade = LinearGradient(0f, 0f, 0f, 240 * k, 0xD9000000.toInt(), 0, Shader.TileMode.CLAMP)
            val base = LiveTheme.bg and 0x00FFFFFF
            bottomShade = LinearGradient(0f, 420 * k, 0f, h.toFloat(), intArrayOf(base, 0xD9000000.toInt() or base, 0xF5000000.toInt() or base),
                floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        }
        layout = null
        captions.changed()
        aim(true)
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
        said = 1f
        if (!again) look.full = 0f
        silent = false
        message = ""
        retry = false
        stop()
        captions("", emptyList())
        LiveSpeech.say(this, live.play.name + if (live.play.tv) ", " + VodPlay.label(live.play.season, live.play.episode, live.play.episodeTitle) else "")
        changed()
    }

    /** The next one, already loaded: no opening. */
    fun onward() {
        said = 0f
        silent = false
        message = ""
        retry = false
        stop()
        captions("", emptyList())
        LiveSpeech.say(this, VodPlay.label(live.play.season, live.play.episode, live.play.episodeTitle))
        changed()
    }

    /** Not going along any more, wherever it was. */
    private fun stop() {
        target = -1
        presses = 0
        lean = false
        removeCallbacks(go)
        removeCallbacks(giveUp)
        live.peeks()?.want(emptyList())
    }

    /** Its first picture's there: the logo fills up and it all goes. */
    fun picture() {
        if (curtain) hereAt = SystemClock.uptimeMillis()
        curtain = false
        if (Spring.still) veil = 0f
        invalidate()
    }

    /** What's shown behind it as it opens; the same title's (another episode) stays. */
    fun art(p: VodPlay) {
        val key = VodArt.backOf(p) + " " + VodArt.logoOf(p)
        if (key == artOf) return
        artOf = key
        artAt = SystemClock.uptimeMillis()
        back = null
        logo = null
        tint = 0
        backIn = 0f
        logoIn = 0f
        VodArt.load(context, p) { b, l, dark ->
            val t = if (b == null) null else com.glasslauncher.tv.ui.BackdropTint.of(b)
            post {
                if (artOf != key) return@post
                if (b != null) {
                    back = b
                    tint = t ?: 0
                }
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
        val at = if (row == BUTTONS && showing) buttons.getOrNull(focus) else null      // (not on them yet: the first, whatever comes to be there)
        val b = ArrayList<Button>()
        if (live.set() != null) b.add(Button.SET)
        if (live.episodes.size > 1) b.add(Button.EPISODES)
        b.add(Button.TRACKS)
        if (live.follows()) b.add(Button.NEXT)
        b.add(Button.START)
        b.add(Button.PICTURE)
        if (live.play.copies.size > 1) b.add(Button.VERSION)
        if (b != buttons) {
            buttons = b
            focus = maxOf(0, b.indexOf(at))
            aim(true)
        } else aim(false)      // (the next one may be a film now, where it was an episode)
        invalidate()
    }

    fun up(): Boolean = showing

    /** Nothing of its own takes the arrows: from the phone they go straight back and on. */
    private fun paged(): Boolean = page.showing() || end.showing()
    fun free(): Boolean = !paged() && !beside && !rest.up && target < 0 && (!showing || lean)

    /** Moved from the phone: the line shows where it is, for a moment. */
    fun moved() {
        if (showing && !lean || paged()) return
        show(LINE)
        lean = true
    }

    /** The subtitles' look was changed. */
    fun captionsChanged() {
        captions.changed()
        layout = null
        invalidate()
    }

    fun hideBar() {
        showing = false
        rest.leave()
        appear.target = 0f
        invalidate()
    }

    /** The next one's page or button goes. */
    fun away() {
        page.hide()
        end.hide()
        next(null)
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

    /** The next episode, as a button: `go` when it's pressed, `no` when Back puts it away; null: none. */
    fun next(go: (() -> Unit)?, no: () -> Unit = {}) {
        if (go == null && nextGo == null) return
        if (go != null) {
            undo = false
            skip = null
            drawnSkip = live.nextName()
            LiveSpeech.say(this, drawnSkip)
        } else if (row == SKIP) row = LINE
        nextGo = go
        nextNo = no
        invalidate()
    }

    private fun skipShown(): Boolean = !paged() && !curtain && target < 0 && !(lean && showing) && !rest.up && !rest.dark &&
        (nextGo != null || skip != null && (showing && !undo || SystemClock.uptimeMillis() - skipAt < SKIP_MS))

    /** How far along the button's line is: the stretch it skips, the seconds till it goes by itself. -1: no line. */
    private fun skipShare(): Float {
        if (nextGo != null) return live.nextShare()
        val s = skip ?: return -1f
        if (undo) return Ui.clamp((SystemClock.uptimeMillis() - skipAt) / SKIP_MS.toFloat())
        val end = s.end(live.length())
        return if (end <= s.from) -1f else Ui.clamp((live.position() - s.from) / (end - s.from).toFloat())
    }

    private fun pressSkip() {
        nextGo?.let {
            next(null)
            it()
            return
        }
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
            aim(true)
            browse.snap(0f)
        }
        lean = false
        showing = true
        rest.leave()
        live.peeks()?.warm()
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
        if (down && !showing) lastKey = SystemClock.uptimeMillis()      // (the dark waits from here too)
        if (rest.lit(e)) {
            lastKey = SystemClock.uptimeMillis()
            return true
        }
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down) {
                if (rest.cast) {
                    lastKey = SystemClock.uptimeMillis()
                    rest.closeCast()
                } else if (target >= 0) {      // back to where it was
                    val was = lean
                    stop()
                    if (was) hideBar() else show(LINE)
                } else if (lean && SystemClock.uptimeMillis() - wentAt < 2500) {      // it had just gone there
                    wentAt = 0
                    hideBar()
                    live.seek(from)
                } else if (showing) hideBar()
                else if (end.showing()) end.back()
                else if (page.showing()) page.back()
                else if (nextGo != null) {
                    val no = nextNo
                    next(null)
                    no()
                } else live.leave()
            }
            return true
        }
        if (paged() || !showing) if (end.key(e) || page.key(e)) return true
        val once = down && e.repeatCount == 0
        // Waiting for OK: the play button is one too.
        if (target >= 0 && asks && (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY || code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_HEADSETHOOK)) {
            if (once) there()
            return true
        }
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                if (once) toggle()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (once) { live.pause(false); show(LINE) }; return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (once) { live.pause(true); show(LINE) }; return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { if (once) live.leave(); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (once && live.follows()) live.goNext(false); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (once) live.seek(0); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> { if (down) step(-1, e.repeatCount); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> { if (down) step(1, e.repeatCount); return true }
            KeyEvent.KEYCODE_CAPTIONS -> { if (once) live.pickTracks(true); return true }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> { if (once) live.pickTracks(false); return true }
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
                code == KeyEvent.KEYCODE_DPAD_DOWN -> show(BUTTONS)
                else -> show(LINE)
            }
            return true
        }
        lastKey = SystemClock.uptimeMillis()
        if (ok && target >= 0) {
            if (once) there()
            return true
        }
        if (lean && !ok && code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (target < 0) show(LINE)
            return true
        }
        if (rest.up && !ok) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> if (rest.cast) rest.closeCast() else show(LINE)
                KeyEvent.KEYCODE_DPAD_DOWN -> if (!rest.openCast()) {      // no cast, or past it: the buttons
                    show(LINE)
                    toButtons()
                }
                else -> {
                    val dir = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                    if (rest.cast) rest.move(dir) else {
                        rest.leave()
                        step(dir, e.repeatCount)
                    }
                }
            }
            return true
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> if (target >= 0) {} else if (row == BUTTONS) row = LINE else if (row == LINE && skipShown()) { row = SKIP; LiveSpeech.say(this, drawnSkip) }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (target >= 0) {} else if (row == SKIP) row = LINE else if (row == LINE) toButtons()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val dir = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (row == LINE) step(dir, e.repeatCount)
                else if (row == BUTTONS) {
                    val to = (focus + dir).coerceIn(buttons.indices)
                    if (to != focus) {
                        focus = to
                        aim(false)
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

    /** OK: goes where the bar is, and plays. */
    private fun there() {
        removeCallbacks(go)
        go.run()
        live.pause(false)
    }

    private fun toButtons() {
        row = BUTTONS
        aim(true)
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
            Button.SET -> live.pickTitle()
            Button.EPISODES -> live.pickEpisode()
            Button.TRACKS -> live.pickTracks(true)
            Button.PICTURE -> live.pickPicture()
            Button.VERSION -> live.pickCopy()
        }
    }

    /**
     * ◀ ▶: presses add up along the bar. It goes there with OK, Back stays where it is (Settings › On demand › OK to
     * confirm a seek); without that, when they stop: soon after one, later along the film.
     */
    private fun step(dir: Int, repeat: Int) {
        if (!live.started()) return
        if (!showing || lean) {
            if (!showing) {
                browse.snap(1f)
                row = LINE
            }
            lean = true
            showing = true
            appear.target = 1f
        }
        row = LINE
        lastKey = SystemClock.uptimeMillis()
        run = if (repeat > 0 && dir == runDir) run + 1 else 0
        runDir = dir
        if (target < 0) {
            from = live.position()
            asks = VodCatalog.prefs(context).getBoolean("vodSeekOk", true)
            presses = if (live.loading()) 1 else 0      // still on its way there: these are more of the same
        }
        presses++
        stepBy = VodPlay.step(run)
        val was = if (target >= 0) target else from
        target = VodPlay.target(was, dir * stepBy, live.length())
        val moved = (target - was) / stepBy.toFloat()
        // (held down the pictures only follow: a slide begun anew at each repeat would lag behind)
        if (strip.value > 0.5f) slide.value = (slide.value + moved).coerceIn(-1.5f, 1.5f)
        removeCallbacks(go)
        removeCallbacks(giveUp)
        if (asks) postDelayed(giveUp, WAIT_MS)
        else postDelayed(go, if (presses < 2) SOON_MS else if (Math.abs(target - from) <= 60_000) NEAR_MS else LOOK_MS)
        if (looking()) ask() else live.peeks()?.warm()
        invalidate()
    }

    /** Along the film, not one skip: the pictures and what the buttons do. */
    private fun looking(): Boolean = target >= 0 && (presses > 1 || asks)

    /** The time `i` pictures from the one it's at; -1: before its beginning or past its end. */
    private fun time(i: Int): Long {
        val t = target + i * stepBy
        return if (t < 0 || t > live.length()) -1 else t
    }

    private fun ask() {
        live.peeks()?.want(intArrayOf(0, runDir, -runDir, 2 * runDir, -2 * runDir).map { time(it) }.filter { it >= 0 })
    }

    /** No OK came: as Back. Paused, it waits on. */
    private val giveUp: Runnable = object : Runnable {
        override fun run() {
            if (target < 0) return
            if (live.paused()) {
                postDelayed(this, WAIT_MS)
                return
            }
            stop()
            hideBar()
        }
    }

    private val go = Runnable {
        removeCallbacks(giveUp)
        val to = target
        target = -1
        presses = 0
        if (lean) lastKey = SystemClock.uptimeMillis() - STAY_MS + 1500      // the line stays a moment, then goes
        live.peeks()?.want(emptyList())
        if (to >= 0) {
            wentAt = SystemClock.uptimeMillis()
            live.seek(to)
        }
        invalidate()
    }

    // MARK: - Drawing

    private fun wide(i: Int): Float = label.measureText(name(buttons[i])) / k + 2 * PAD + 50
    /** Where button `i` begins, before the row has gone along. */
    private fun x(i: Int): Float {
        var x = LiveTheme.edge()
        for (n in 0 until i) x += wide(n) + GAP
        return x
    }

    private fun aim(snap: Boolean) {
        if (!::label.isInitialized || buttons.isEmpty()) return
        val l = x(focus)
        focusL.target = l
        focusR.target = l + wide(focus)
        val end = x(buttons.size) - GAP
        along.target = ((l + focusR.target) / 2 - 960).coerceIn(0f, maxOf(0f, end - LiveTheme.right()))
        if (snap) for (s in arrayOf(focusL, focusR, along)) s.snap(s.target)
    }

    override fun onDraw(c: Canvas) = LiveTheme.overVideo { drawAll(c) }

    private fun drawAll(c: Canvas) {
        val up = SystemClock.uptimeMillis()
        val dt = if (frame == 0L) 1 / 60f else Math.min(0.05f, (up - frame) / 1000f)
        frame = up
        // It goes by itself a while after the last key; paused, it stays.
        if (showing && !live.paused() && target < 0 && up - lastKey > STAY_MS && row != SKIP) hideBar()
        repose(up)
        val s = skipShown()
        if (undo && up - skipAt >= SKIP_MS) { undo = false; skip = null }
        if (row == SKIP && !s) row = LINE
        if (lean && target < 0 && live.paused()) lean = false      // paused it stays, all of it
        browse.target = if (target >= 0 || lean) 1f else 0f
        val pictures = looking() && live.peeks()?.over == false
        strip.target = if (pictures) 1f else 0f
        slide.target = 0f
        skipIn.target = if (s) 1f else 0f
        skipY.target = if (showing && !lean) SKIP_HIGH else SKIP_Y
        if (skipIn.value < 0.01f) skipY.snap(skipY.target)
        Marquee.moving = false
        Spring.aimed = false
        var moving = false
        for (n in arrayOf(appear, focusL, focusR, along, skipIn, skipY, browse, strip, slide)) moving = n.step(dt) || moving
        moving = rest.step(dt, up) || moving
        if (!curtain) {
            if (veil > 0f) veil = maxOf(0f, veil - dt * 1000 / FADE_MS)
            if (!paged() && !rest.up && !rest.dark) drawCaptions(c)
        }
        if (!curtain && said > 0f) {      // gone sooner with anything else to see there
            val other = showing || message.isNotEmpty() || silent || paged() || target >= 0 || words.isNotEmpty() || this.pictures.isNotEmpty() || skipShown()
            if (other || up - hereAt > WORDS_MS) said = if (Spring.still) 0f else maxOf(0f, said - dt / 0.3f)
        }
        val opens = veil > 0f
        if (opens || said > 0f) {
            drawOpening(c, dt)
            moving = true
        }
        if (message.isNotEmpty()) { if (!opens) drawMessage(c) }
        else if (live.loading() && !silent && !curtain && veil <= 0f && !looking()) {
            line.strokeWidth = 6 * k
            line.color = 0xE6FFFFFF.toInt()
            Ui.spinner(c, middle(), 540 * k, 34 * k, up % 1000 / 1000f, line)
            val slowly = live.slowly()
            if (slowly.isNotEmpty()) {
                small.color = -1
                c.drawText(slowly, middle(), 628 * k, small)
            }
            moving = true
        }
        val a = Ui.clamp(appear.value) * (1 - rest.darkness())
        if (page.draw(c, k, dt, back)) moving = true
        if (end.draw(c, k, dt, back)) moving = true
        if (a > 0.004f && !paged()) drawBar(c, a)
        if (skipIn.value > 0.004f) drawSkip(c, Ui.clamp(skipIn.value))
        rest.drawDark(c, k, up, logo, if (logoDark) white else null)
        if (flash.draw(c, k, width)) moving = true
        if (moving || Marquee.moving || Spring.aimed) postInvalidateOnAnimation()
        else {
            frame = 0
            if (showing) postInvalidateDelayed(if (live.paused()) 1000 else 250)
            else if (s) postInvalidateDelayed(100)      // its line goes on
            else if (live.paused()) postInvalidateDelayed(1000)      // the dark, in a while
        }
    }

    /** Paused with nothing asked of it: the pause screen in place of the bar, then the dark (Settings › On demand › Pause screen). */
    private fun repose(now: Long) {
        val free = live.paused() && live.started() && !live.failed() && message.isEmpty() && !silent && !beside && !paged() && hasWindowFocus() &&
            VodCatalog.prefs(context).getBoolean("vodPause", true)
        if (!free) {
            if (rest.up || rest.dark || !live.paused()) rest.over()
            if (live.paused()) lastKey = now
            return
        }
        rest.ready(live.play)
        if (target >= 0) return
        if (now - lastKey > VodPause.DARK_MS) rest.darken(now)
        else if (showing && !lean && !rest.up && row != SKIP && now - lastKey > VodPause.AFTER_MS) {
            row = LINE
            rest.enter()
        }
    }

    /** Its picture and on it, at the lower left, the logo filling from the left as far as it has loaded (no logo: its name); then over the video, smaller, for a moment. */
    private fun drawOpening(c: Canvas, dt: Float) {
        val p = live.play
        val w = width.toFloat()
        val h = height.toFloat()
        val still = Spring.still
        val cover = if (curtain) 1f else if (still) 0f else 1f - LiveView.pageEase(1f - Ui.clamp(veil))
        val small = 1f - cover
        if (cover > 0.004f) {
            val save = if (cover < 1f) c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * cover)) else c.save()
            val g = OpeningLook.ground(tint)
            c.drawColor(g)
            back?.let { b ->
                backIn = if (still) 1f else minOf(1f, backIn + dt / 0.45f)
                look.picture(c, b, g, w, h, backIn)
            }
            c.restoreToCount(save)
        }
        if (silent || said <= 0.004f || message.isNotEmpty() && !curtain) return
        if (!curtain) look.under(c, said * small, w, h)
        val save = if (said < 1f) c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * said)) else c.save()
        val ts = Ui.grown()
        val x = OpeningLook.X * k
        val room = w - 2 * x
        var y = h - OpeningLook.FOOT * k
        val wrong = message.isNotEmpty()
        if (wrong) {      // what's wrong, and the way on
            if (retry) {
                c.drawText(Ui.tr("OK tenta de novo  ·  Voltar sai", "OK tries again  ·  Back leaves"), x, y - 16 * k * ts + Ui.halfCap(soft), soft)
                y -= 44 * k * ts
            }
            Marquee.line(c, message, x, y - 20 * k * ts + Ui.halfCap(strong), room, strong, k, true, this)
            y -= 68 * k * ts
        } else {
            val under = if (p.tv) VodPlay.label(p.season, p.episode, p.episodeTitle) else if (p.year > 0) p.year.toString() else ""
            if (under.isNotEmpty() && !(p.tv && p.pick)) {
                Marquee.line(c, under, x, y - 18 * k * ts + Ui.halfCap(strong), room, strong, k, true, this)
                y -= 64 * k * ts
            }
            look.fill(if (!curtain) 1f else live.filled(), !curtain, dt)
        }
        val b = logo
        logoIn = if (b == null) 0f else if (still) 1f else minOf(1f, logoIn + dt / 0.3f)
        look.lettering(c, b, logoDark, logoIn, p.name, VodArt.logoOf(p).isNotEmpty() && SystemClock.uptimeMillis() - artAt < OpeningLook.COMING_MS, x, y, (if (wrong) 0.75f else 1f) * (1f - (1f - OpeningLook.SMALL) * small), k)
        c.restoreToCount(save)
    }

    private fun drawMessage(c: Canvas) {
        c.drawColor(0xCC000000.toInt())
        Marquee.line(c, live.play.name, width / 2f, 460 * k, 1500 * k, centerTitle, k, true, this)
        Marquee.line(c, message, width / 2f, 530 * k, 1700 * k, center, k, true, this)
        if (retry) c.drawText(Ui.tr("OK tenta de novo  ·  Voltar sai", "OK tries again  ·  Back leaves"), width / 2f, 600 * k, center)
    }

    /** The middle of what a panel leaves free. */
    private fun middle(): Float = if (beside) (1920 - VodPanel.EDGE - VodPanel.WIDE) / 2 * k else width / 2f

    private fun drawCaptions(c: Canvas) {
        val cx = middle()
        val floor = if (!showing) height - 64 * k else if (lean || target >= 0) (if (looking() && strip.target > 0) 400 else 770) * k else 570 * k
        if (pictures.isNotEmpty()) {
            val scale = LiveOptions.CC_SIZES[LiveOptions.ccSize(live)] / LiveOptions.CC_SIZES[1]
            val at = LiveSubtitlePlace.places(pictures.map { it.part }, live.videoPlace(), width.toFloat(), height.toFloat(), scale, if (showing) floor else height.toFloat())
            for (i in at.indices) {
                r.set(at[i][0], at[i][1], at[i][2], at[i][3])
                c.drawBitmap(pictures[i].bitmap, null, r, fill.also { it.color = -1 })
            }
        }
        if (words.isEmpty()) return
        val l = layout ?: captions.layout(words, k, if (beside) 1080f else 1400f).also { layout = it }
        captions.draw(c, l, cx, floor, k)
    }

    private fun drawBar(c: Canvas, a: Float) {
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), Math.round(255 * a)) else c.save()
        fill.color = 0xFF000000.toInt()
        fill.shader = topShade
        c.drawRect(0f, 0f, width.toFloat(), 240 * k, fill)
        fill.shader = bottomShade
        c.drawRect(0f, 420 * k, width.toFloat(), height.toFloat(), fill)
        fill.shader = null
        val b = Ui.clamp(browse.value)
        val g = Ui.clamp(strip.value)
        val q = rest.share()
        if (g > 0f) c.drawColor(Ui.alpha(0xFF000000.toInt(), 0.45f * g))
        val now = System.currentTimeMillis()
        val right = LiveTheme.right() * k
        val length = live.length()
        rest.draw(c, k, q * (1 - b), logo, if (logoDark) white else null, length)
        val at = if (target >= 0) from else live.position()
        val shown = if (target >= 0) target else at
        c.drawText(Ui.time(now), right, 92 * k, clock)
        if (length > 0) {
            small.textAlign = Paint.Align.RIGHT
            c.drawText(Ui.tr("Termina às ", "Ends at ") + Ui.time(now + length - shown), right, 130 * k, small)
            small.textAlign = Paint.Align.CENTER
        }
        c.translate(0f, (1 - a) * (1 - a) * 60 * k)
        if (b < 0.996f && q < 0.996f) {
            val own = c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), Math.round(255 * (1 - b) * (1 - q)))
            drawName(c)
            drawButtons(c)
            c.restoreToCount(own)
        }
        c.save()
        c.translate(0f, (VodPause.LINE_Y - BAR_Y) * q * k)
        drawLine(c, at, length)
        c.restore()
        if (g > 0.004f) drawStrip(c, g)
        if (looking()) drawHints(c)
        c.restoreToCount(save)
    }

    /** Its logo (its name, when it has none), and what it is with the file's badges. */
    private fun drawName(c: Canvas) {
        val p = live.play
        val x = LiveTheme.edge() * k
        val room = (if (skipShown()) 1180 else 1500) * k
        val b = logo
        if (b != null) {
            val z = minOf(NAME_W * k / b.width, NAME_H * k / b.height)
            r.set(x, NAME_Y * k - b.height * z, x + b.width * z, NAME_Y * k)
            fill.color = -1
            fill.colorFilter = if (logoDark) white else null
            c.drawBitmap(b, null, r, fill)
            fill.colorFilter = null
        } else Marquee.line(c, p.name, x, (NAME_Y - 12) * k, room, title, k, true, this)
        val sub = VodSetWords.join(if (p.tv) VodPlay.label(p.season, p.episode, p.episodeTitle) else if (p.year > 0) p.year.toString() else "", live.within())
        var bx = x
        if (sub.isNotEmpty()) bx += Marquee.line(c, sub, x, SUB_Y * k + Ui.halfCap(meta), room * 0.7f, meta, k, true, this) + 24 * k
        LiveBadge.row(c, live.badges(), bx, SUB_Y * k, x + room, 38 * k, WHITE, k)
    }

    /** Playing or paused, the time gone, the line and the time left. */
    private fun drawLine(c: Canvas, at: Long, length: Long) {
        val left = LiveTheme.edge() * k
        val right = LiveTheme.right() * k
        val y = BAR_Y * k
        fill.color = WHITE
        if (live.paused()) Symbols.draw(context, c, "play", left + 20 * k, y, 40 * k, WHITE)
        else for (i in 0..1) {
            r.set(left + (7 + 17 * i) * k, y - 16 * k, left + (16 + 17 * i) * k, y + 16 * k)
            c.drawRoundRect(r, 3 * k, 3 * k, fill)
        }
        val shown = if (target >= 0) target else at
        val side = times.measureText(if (length >= 3600_000L) "−0:00:00" else "−00:00")
        times.textAlign = Paint.Align.LEFT
        c.drawText(LiveView.clock(at), left + 64 * k, y + Ui.halfCap(times), times)
        times.textAlign = Paint.Align.RIGHT
        c.drawText("−" + LiveView.clock(maxOf(0, length - shown)), right, y + Ui.halfCap(times), times)
        val l = left + 64 * k + side + 28 * k
        val e = right - side - 36 * k
        fun px(ms: Long): Float = l + (e - l) * if (length > 0) Ui.clamp(ms / length.toFloat()) else 0f
        val on = row == LINE
        val half = (if (on) 6 else 5) * k
        val end = px(at)
        val to = px(shown)
        val parts = live.parts()
        for (i in 0 until maxOf(1, parts.size - 1)) {      // each stretch of it, a little apart
            val a = if (parts.size < 2) l else px(parts[i]) + if (i > 0) 3 * k else 0f
            val z = if (parts.size < 2) e else px(parts[i + 1]) - if (i < parts.size - 2) 3 * k else 0f
            r.set(a, y - half, z, y + half)
            fill.color = 0x4DF5F5F7
            c.drawRoundRect(r, half, half, fill)
            fun upTo(x: Float, color: Int, from: Float = a) {
                if (x <= maxOf(a, from) || from >= z) return
                c.save()
                c.clipRect(maxOf(a, from), y - half, minOf(x, z), y + half)
                fill.color = color
                c.drawRoundRect(r, half, half, fill)
                c.restore()
            }
            upTo(minOf(end, to), WHITE)
            if (target >= 0) upTo(maxOf(end, to), 0x8CF5F5F7.toInt(), minOf(end, to))
        }
        if (on) {
            fill.color = 0x4DF5F5F7
            c.drawCircle(to, y, 30 * k, fill)
        }
        fill.color = WHITE
        c.drawCircle(to, y, (if (on) 20 else 11) * k, fill)
        // Without pictures the time there is over the line, where it is.
        if (target >= 0 && strip.value < 0.5f && strip.target == 0f) drawThere(c, to, y - 56 * k, l, e)
    }

    /** "23:50 +3 min", its middle at `x`, kept between `l` and `e`. */
    private fun drawThere(c: Canvas, x: Float, base: Float, l: Float, e: Float) {
        val t = LiveView.clock(target)
        val by = LiveCatchup.skipLabel(target, from)
        val w = there.measureText(t) + 14 * k + hint.measureText(by)
        val at = (x - w / 2).coerceIn(l, maxOf(l, e - w))
        c.drawText(t, at, base, there)
        c.drawText(by, at + there.measureText(t) + 14 * k, base, hint)
    }

    /** What's there and beside it, a step apart; the one in the middle bigger, its time under it. */
    private fun drawStrip(c: Canvas, a: Float) {
        val peeks = live.peeks() ?: return
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), Math.round(255 * a)) else c.save()
        c.translate(0f, (1 - a) * 40 * k)
        for (i in intArrayOf(-3, 3, -2, 2, -1, 1, 0)) {
            val t = if (target >= 0) time(i) else -1
            if (t < 0) continue
            val f = i + slide.value
            val far = Math.abs(f)
            val near = Ui.clamp(1 - far)
            val w = SIDE_W + (PEEK_W - SIDE_W) * near
            val h = w * 9 / 16
            val first = (PEEK_W + SIDE_W) / 2 + PEEK_GAP
            val cx = 960 + Math.signum(f) * if (far <= 1) first * far else first + (SIDE_W + PEEK_GAP) * (far - 1)
            if (cx + w / 2 < 0 || cx - w / 2 > 1920) continue
            val foot = SIDE_Y + (PEEK_Y - SIDE_Y) * near
            r.set((cx - w / 2) * k, (foot - h) * k, (cx + w / 2) * k, foot * k)
            val round = LiveTheme.rowRound(k, 20f)
            if (near > 0.01f) SoftShadow.draw(c, r, round, 48 * k * near, 16 * k * near, Ui.alpha(0xFF000000.toInt(), 0.6f * near))
            val b = peeks.at(t)
            c.save()
            path.rewind()
            path.addRoundRect(r, round, round, Path.Direction.CW)
            c.clipPath(path)
            c.drawColor(0xFF26262A.toInt())
            if (b != null) {
                val z = minOf(r.width() / b.width, r.height() / b.height)      // all of it: a wide film keeps its bars
                val px = r.centerX()
                val py = r.centerY()
                fill.color = -1
                c.drawColor(0xFF000000.toInt())
                r.set(px - b.width * z / 2, py - b.height * z / 2, px + b.width * z / 2, py + b.height * z / 2)
                c.drawBitmap(b, null, r, fill)
                r.set((cx - w / 2) * k, (foot - h) * k, (cx + w / 2) * k, foot * k)
            }
            if (near < 1f) c.drawColor(Ui.alpha(0xFF000000.toInt(), 0.28f * (1 - near)))
            c.restore()
            if (near > 0.01f) {
                line.strokeWidth = 6 * k
                line.color = Ui.alpha(LiveTheme.tile, near)
                r.inset(-3 * k, -3 * k)
                c.drawRoundRect(r, round + 3 * k, round + 3 * k, line)
            }
            if (i != 0) {
                hint.textAlign = Paint.Align.CENTER
                c.drawText(LiveView.clock(t), cx * k, (SIDE_Y + 36) * k, hint)
                hint.textAlign = Paint.Align.LEFT
            }
        }
        if (target >= 0) drawThere(c, width / 2f, (PEEK_Y + 60) * k, 0f, width.toFloat())
        c.restoreToCount(save)
    }

    private fun drawHints(c: Canvas) {
        val y = HINT_Y * k
        c.drawText(Ui.tr("OK reproduz daqui", "OK plays from here"), LiveTheme.edge() * k, y, hint)
        hint.textAlign = Paint.Align.CENTER
        c.drawText(Ui.tr("Segure ◀ ▶ para ir mais rápido", "Hold ◀ ▶ to go faster"), width / 2f, y, hint)
        hint.textAlign = Paint.Align.RIGHT
        // (Waiting for OK it plays on where it is: there's no going back to where that began.)
        c.drawText(if (asks) Ui.tr("Voltar cancela", "Back cancels") else Ui.tr("Voltar retorna a ", "Back returns to ") + LiveView.clock(from), LiveTheme.right() * k, y, hint)
        hint.textAlign = Paint.Align.LEFT
    }

    private fun plate(c: Canvas, round: Float) {
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()      // solid enough to read over any picture
        c.drawRoundRect(r, round, round, fill)
        fill.color = 0x1FFFFFFF
        c.drawRoundRect(r, round, round, fill)
        LiveTheme.rim(c, r, round, 1.5f * k)
    }

    private fun drawButtons(c: Canvas) {
        val h = BUTTON * k
        val top = ROW_Y * k
        val round = LiveTheme.button(h, LiveTheme.panelRound(16 * k))
        c.save()
        c.translate(-along.value * k, 0f)
        for (i in buttons.indices) {
            r.set(x(i) * k, top, (x(i) + wide(i)) * k, top + h)
            if (!(row == BUTTONS && i == focus)) plate(c, round)
        }
        if (row == BUTTONS) {
            r.set(focusL.value * k, top, focusR.value * k, top + h)
            SoftShadow.draw(c, r, round, 24 * k, 8 * k, 0x80000000.toInt())
            fill.color = LiveTheme.tile
            c.drawRoundRect(r, round, round, fill)
        }
        for (i in buttons.indices) {
            val l = x(i)
            val on = row == BUTTONS && i == focus && Math.abs(focusL.value - l) < 60
            val ink = if (on) LiveTheme.ink else WHITE
            icon(c, buttons[i].icon, (l + PAD + 17) * k, top + h / 2, ink)
            label.color = ink
            c.drawText(name(buttons[i]), (l + PAD + 50) * k, top + h / 2 + Ui.halfCap(label), label)
        }
        c.restore()
    }

    /** "next" is a triangle and a bar, drawn here: the symbols have none. */
    private fun icon(c: Canvas, name: String, x: Float, y: Float, color: Int) {
        if (name == "collection") {      // posters, one behind the other: the symbols have none
            r.set(x - 14 * k, y - 7 * k, x + 14 * k, y + 15 * k)
            fill.color = color
            c.drawRoundRect(r, 4 * k, 4 * k, fill)
            r.set(x - 11 * k, y - 12.5f * k, x + 11 * k, y - 9.5f * k)
            c.drawRoundRect(r, 1.5f * k, 1.5f * k, fill)
            r.set(x - 7.5f * k, y - 17.5f * k, x + 7.5f * k, y - 14.5f * k)
            c.drawRoundRect(r, 1.5f * k, 1.5f * k, fill)
            return
        }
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

    /** The button at the right, how far along it is in a line at its foot: OK presses it while the bar's away; with the bar, ▲ goes to it. */
    private fun drawSkip(c: Canvas, a: Float) {
        val on = !showing || row == SKIP
        val pad = 40 * k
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
        val share = skipShare()
        if (share >= 0) {
            r.set(r.left + pad, r.bottom - 17 * k, r.right - pad, r.bottom - 11 * k)
            fill.color = Ui.alpha(if (on) LiveTheme.ink else WHITE, 0.24f)
            c.drawRoundRect(r, 3 * k, 3 * k, fill)
            fill.color = if (on) LiveTheme.ink else WHITE
            c.drawRoundRect(r.left, r.top, r.left + maxOf(6 * k, r.width() * share), r.bottom, 3 * k, 3 * k, fill)
        }
        val tx = right - w + pad
        c.drawText(drawnSkip, tx, cy + Ui.halfCap(skipText), skipText)
        val ink = skipText.color
        if (undo) Symbols.draw(context, c, "start_over", tx + tw + 30 * k, cy, 30 * k, ink) else icon(c, "next", tx + tw + 30 * k, cy, ink)
        c.restoreToCount(save)
    }
}
