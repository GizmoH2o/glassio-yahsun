package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import com.glasslauncher.tv.ui.BackdropTint
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Going into Live TV, until the first picture: what's on fills the screen, its own lettering filling up as the channel
 * comes in. The picture arrives under it, the lettering shrinks where it stands and goes. What was on the last channels
 * is kept (`keep`), so it's there at once, before the list and the guide are read. Changing channels doesn't bring it.
 */
internal class LiveOpening(view: LiveView) : LivePart(view) {
    /** A show as it stands here: from the guide, or kept from last time. */
    private class Show(@JvmField val title: String, @JvmField val episode: String, @JvmField val start: Long, @JvmField val end: Long,
        @JvmField val back: String, @JvmField val logo: String, @JvmField val live: Boolean)

    /** A channel's line. */
    private class Head(@JvmField val id: Int, @JvmField val num: Int, @JvmField val name: String, @JvmField val tag: String, @JvmField val badge: String, @JvmField val logo: String)

    private var phase = OFF
    private var beganAt = 0L
    /** The picture came (uptime). */
    private var hereAt = 0L
    /** Waiting for this channel since. */
    private var since = 0L
    private var head: Head? = null
    private var show: Show? = null
    /** The programme `show` was made from, and what TMDB knew then. */
    private var of: Xtream.Program? = null
    private var info: LiveTmdb.Info? = null
    private var on: Xtream.Channel? = null
    private var past = false
    /** No list on this TV yet: what's being read is said. */
    private var first = false

    private var backOf = ""
    private var back: Bitmap? = null
    private var backIn = 0f
    private var tint = 0
    private var logoIn = 0f
    private var full = 0f
    private var last = 0L
    private val waiting = Spring.enter()

    private class Button(@JvmField val icon: String, @JvmField val text: String, @JvmField val act: Runnable)
    private var buttons: List<Button> = emptyList()
    private var focus = 0
    private var pressed = false
    /** TestHook's: "slow", "fail", "first" or "hold" kept on screen. */
    private var test = ""

    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint()
    private val hide = Paint().also { it.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val white = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
    private val to = RectF()
    private var sized = 0f
    private var channelLine = Paint()
    private var pill = Paint()
    private var strong = Paint()
    private var soft = Paint()
    private var says = Paint()
    private var label = Paint()
    private var titlePaint = TextPaint()
    private var titleOf = ""
    private var title: StaticLayout? = null

    /** On screen, until the picture and its words have settled. */
    fun on(): Boolean = phase != OFF

    /** Still waiting for the picture. */
    fun loading(): Boolean = phase == LOADING

    // MARK: - Coming and going

    /** Live TV opens; `channel`: the one asked for (-1: the last one), `resume`: the past show asked for. */
    fun begin(channel: Int, resume: Xtream.Program?, listed: Boolean) {
        if (!LiveOptions.openingScreen(context)) return
        clear()
        phase = LOADING
        beganAt = SystemClock.uptimeMillis()
        since = beganAt
        first = !listed
        past = resume != null
        if (resume != null) {
            show = made(resume, null)
        } else if (listed && channel >= 0) kept(channel)
        invalidate()
    }

    /** Another playlist or its first one: its channels are being read. */
    fun beginList() = begin(-1, null, false)

    /** Back in Live TV, on what was playing. */
    fun again() {
        begin(-1, null, true)
        if (phase == LOADING) aim(System.currentTimeMillis())
    }

    /** Something else has the screen (a menu, the guide, a PIN): gone at once. */
    fun end() {
        if (phase == OFF) return
        clear()
        invalidate()
    }

    private fun clear() {
        phase = OFF
        head = null
        show = null
        of = null
        info = null
        on = null
        past = false
        first = false
        backOf = ""
        back = null
        backIn = 0f
        tint = 0
        logoIn = 0f
        full = 0f
        last = 0
        waiting.snap(0f)
        buttons = emptyList()
        focus = 0
        pressed = false
        test = ""
        title = null
        titleOf = ""
    }

    /** A channel starts: with the picture already here, or another one picked, it's a change of channel. */
    fun tuning() {
        if (phase == HERE) end()
    }

    /** The first picture is on screen. */
    fun arrived() {
        if (phase != LOADING || test.isNotEmpty()) return
        phase = HERE
        hereAt = SystemClock.uptimeMillis()
        buttons = emptyList()
    }

    /** For a check from the computer: that state kept up ("off": as it goes by itself). */
    fun test(state: String) {
        if (state == "off") return end()
        if (state == "first") begin(-1, null, false) else again()
        test = state
        if (state == "arrive") {
            test = ""
            arrived()
        }
    }

    // MARK: - What it shows

    /** The channel and show playing, once known. */
    private fun aim(now: Long) {
        val ch = live.playing() ?: return
        if (ch !== on) {
            // Another channel than the one opening: ▲ ▼ or a number, which has its own quick way.
            if (on != null && on!!.id != ch.id && SystemClock.uptimeMillis() - since > ADOPT_MS) return end()
            if (on == null) since = SystemClock.uptimeMillis()
            on = ch
            first = false
            if (head?.id != ch.id && !past) {
                show = null
                of = null
            }
            head = Head(ch.id, ch.num, view.nameOf(ch), view.tagOf(ch), view.badgeOf(ch) ?: "", ch.logo ?: "")
        }
        past = live.catchup() != null
        val p = view.playingShow() ?: return
        if (p.end <= now && !past) return
        val known = LiveTmdb.of(context, p, Runnable { view.postInvalidate() })
        if (p === of && known === info) return
        of = p
        info = known
        show = made(p, known)
    }

    private fun made(p: Xtream.Program, known: LiveTmdb.Info?): Show {
        val ep = LiveEpisode.of(context, p, false, null)
        val was = show?.takeIf { known == null && it.title == p.title }      // kept with its pictures, TMDB not asked yet
        return Show(p.title, if (ep == null) "" else LiveShowRules.episode(ep.season, ep.episode, ep.title), p.start, p.end,
            known?.backdrop?.ifEmpty { p.icon } ?: was?.back ?: p.icon, known?.logo ?: was?.logo ?: "", LiveTags.tag(p, LiveOptions.guideTags(context)) == LiveTags.LIVE_TAG)
    }

    /** The show's picture, over the whole screen; a small one or a poster isn't used. */
    private fun findBack() {
        val url = show?.back ?: ""
        if (url == backOf || url.isEmpty()) return
        backOf = url
        VodArt.still(context, url) { b ->
            if (b.width < 600 || b.width < b.height * 1.2f) return@still
            val t = BackdropTint.of(b)
            view.post {
                if (url != backOf || phase == OFF) return@post
                back = b
                backIn = 0f
                tint = t ?: 0
                invalidate()
            }
        }
    }

    // MARK: - Kept for next time

    /** What's on the channel playing and what follows, with their pictures: Live TV opens on it. Not for a locked one. */
    fun keep() {
        val ch = live.playing() ?: return
        if (live.catchup() != null || !LiveOptions.openingScreen(context)) return
        val list = view.guideShows.programsOf(ch)
        val now = System.currentTimeMillis()
        try {
            val shows = JSONArray()
            val open = live.openingKept(ch)
            if (open && list != null) for (p in list) {
                if (p.end <= now) continue
                if (shows.length() >= KEEP_SHOWS) break
                val i = if (shows.length() < 2) LiveTmdb.of(context, p, null) else LiveTmdb.known(context, p.title)
                val s = made(p, i)
                if (shows.length() < 2) {      // on the TV before they're needed
                    if (s.back.isNotEmpty()) VodArt.ahead(context, s.back)
                    if (s.logo.isNotEmpty()) LiveLogos.get(context, s.logo, null)
                }
                shows.put(JSONObject().put("t", s.title).put("e", s.episode).put("s", s.start).put("z", s.end).put("b", s.back).put("l", s.logo).put("v", s.live))
            }
            val out = JSONArray()
            val place = LivePlaylists.active(context)
            if (open) out.put(JSONObject().put("id", ch.id).put("p", place).put("num", ch.num).put("name", view.nameOf(ch)).put("tag", view.tagOf(ch))
                .put("badge", view.badgeOf(ch) ?: "").put("logo", ch.logo ?: "").put("shows", shows))
            val had = read()
            for (n in 0 until had.length()) {
                val o = had.optJSONObject(n) ?: continue
                if (out.length() < KEEP_CHANNELS && !(o.optInt("id") == ch.id && o.optString("p") == place)) out.put(o)
            }
            prefs().edit().putString(KEPT, out.toString()).apply()
        } catch (ignored: JSONException) {
        }
    }

    private fun prefs() = context.getSharedPreferences("live-opening", android.content.Context.MODE_PRIVATE)

    private fun read(): JSONArray = try {
        JSONArray(prefs().getString(KEPT, "[]"))
    } catch (e: JSONException) {
        JSONArray()
    }

    private fun kept(channel: Int) {
        val all = read()
        val place = LivePlaylists.active(context)
        for (n in 0 until all.length()) {
            val o = all.optJSONObject(n) ?: continue
            if (o.optInt("id", -1) != channel || o.optString("p") != place) continue
            head = Head(channel, o.optInt("num"), o.optString("name"), o.optString("tag"), o.optString("badge"), o.optString("logo"))
            val shows = o.optJSONArray("shows") ?: return
            val times = LongArray(shows.length() * 2) { shows.optJSONObject(it / 2)?.optLong(if (it % 2 == 0) "s" else "z") ?: 0 }
            val at = showAt(times, System.currentTimeMillis())
            if (at < 0) return
            val s = shows.optJSONObject(at)
            show = Show(s.optString("t"), s.optString("e"), s.optLong("s"), s.optLong("z"), s.optString("b"), s.optString("l"), s.optBoolean("v"))
            return
        }
    }

    // MARK: - Keys

    /** ◀ ▶ and OK on its buttons, when it has them; ▲ ▼ change the channel as always. */
    fun key(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        val ok = e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER || e.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && pressed) {
            if (!down) pressed = false
            return true
        }
        if (phase != LOADING || buttons.isEmpty()) return false
        if (ok) {
            if (!down) return false      // pressed before they came
            if (e.repeatCount > 0) return true
            pressed = true
            buttons[focus.coerceIn(buttons.indices)].act.run()
            invalidate()
            return true
        }
        if (e.keyCode != KeyEvent.KEYCODE_DPAD_LEFT && e.keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) return false
        if (down) {
            val next = (focus + if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1).coerceIn(buttons.indices)
            if (next != focus) LiveSpeech.say(view, buttons[next].text)
            focus = next
            invalidate()
        }
        return true
    }

    private fun offer(): List<Button> {
        val out = ArrayList<Button>()
        val again = Ui.tr("Tentar de novo", "Try again")
        if (live.playing() == null) {
            out.add(Button("sync", again) { live.loadAgain() })
            return out
        }
        out.add(Button("sync", again) {
            since = SystemClock.uptimeMillis()
            test = ""
            live.retryNow()
        })
        if (live.catchup() == null) view.zapTarget(1)?.let { n ->
            out.add(Button("chevron_right", Ui.tr("Próximo: ", "Next: ") + view.numberAndName(n, " ")) {
                end()
                live.play(n)
            })
        }
        out.add(Button("list", Ui.tr("Todos os canais", "All channels")) {
            end()
            view.listPage.openList()
        })
        return out
    }

    // MARK: - Drawing

    private fun size() {
        if (sized == k) return
        sized = k
        channelLine = Ui.text(Ui.semibold, 28 * k, WHITE)
        pill = Ui.text(Ui.semibold, 24 * k, WHITE)
        strong = Ui.text(Ui.semibold, 32 * k, WHITE)
        soft = Ui.text(Ui.medium, 32 * k, DIM)
        says = Ui.text(Ui.regular, 28 * k, DIM)
        label = Ui.text(Ui.semibold, 28 * k, WHITE)
        titlePaint = TextPaint(Ui.text(Ui.displaySemibold, TITLE * k, WHITE))
        titleOf = ""
    }

    /** The look changed: its letters again. */
    fun restyle() {
        sized = 0f
    }

    /** Draws it in place of the black over the video; true while it moves. */
    fun draw(c: Canvas): Boolean {
        if (phase == OFF) return false
        if (view.mode != LiveView.WATCH || view.busyOver()) {
            end()
            return false
        }
        val up = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 1 / 60f else ((up - last) / 1000f).coerceIn(0f, 0.1f)
        last = up
        if (phase == LOADING) aim(System.currentTimeMillis())
        if (phase == OFF) return false
        size()
        findBack()
        val still = Spring.still
        var cover = 1f
        var words = 1f
        var small = 0f
        if (phase == HERE) {
            val t = up - hereAt
            cover = if (still) 0f else 1f - LiveView.pageEase(t / FADE_MS)
            small = if (still) 1f else LiveView.pageEase(t / FADE_MS)
            words = if (!LiveOptions.tuneCard(context)) cover else 1f - Ui.clamp((t - STAY_MS) / 350f)
            if (words <= 0.004f && cover <= 0.004f) {
                end()
                return false
            }
        }
        if (cover > 0.004f) drawGround(c, cover, dt)
        if (phase == HERE) drawShade(c, words * (1f - cover))
        drawWords(c, words, small, dt, up)
        return true
    }

    private fun ground(): Int {
        val bg = LiveTheme.bg
        val black = bg and 0x00FFFFFF == 0
        return if (black) 0xFF000000.toInt() else if (tint != 0) tint else if (LiveTheme.lightPage()) 0xFF0E0E11.toInt() else bg or 0xFF000000.toInt()
    }

    private fun drawGround(c: Canvas, cover: Float, dt: Float) {
        val wide = w.toFloat()
        val high = h.toFloat()
        val save = if (cover < 1f) c.saveLayerAlpha(0f, 0f, wide, high, Math.round(255 * cover)) else c.save()
        val g = ground()
        c.drawColor(g)
        val now = System.currentTimeMillis()
        val b = back ?: match(now)
        if (b != null) {
            backIn = if (Spring.still) 1f else minOf(1f, backIn + dt / 0.45f)
            val z = maxOf(wide / b.width, high / b.height)
            to.set((wide - b.width * z) / 2, (high - b.height * z) / 2, (wide + b.width * z) / 2, (high + b.height * z) / 2)
            image.colorFilter = null
            image.alpha = Math.round(255 * backIn)
            c.drawBitmap(b, null, to, image)
            shades(c, g, wide, high)
        } else if (head != null) bigLogo(c, g)
        else if (g != 0xFF000000.toInt()) {      // nothing known yet: a glow, so it isn't a blank screen
            shade.shader = RadialGradient(1500 * k, 260 * k, 1300 * k, GLOW, GLOW and 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, wide, high, shade)
        }
        c.restoreToCount(save)
    }

    /** A match without a picture of its own: its teams. */
    private fun match(now: Long): Bitmap? {
        val s = show ?: return null
        if (!LiveMatchArt.on(context)) return null
        return LiveMatchArt.of(context, LiveMatchCards.find(s.title, s.start), !past && s.start <= now && now < s.end, Runnable { view.postInvalidate() })
    }

    /** No picture for the show: its channel's logo, large and faint. */
    private fun bigLogo(c: Canvas, g: Int) {
        val b = LiveLogos.get(context, head!!.logo, Runnable { view.postInvalidate() }) ?: return
        if (b.width <= 0 || b.height <= 0) return
        if (tint == 0 && g != 0xFF000000.toInt()) tint = BackdropTint.of(b) ?: g
        val z = minOf(1050 * k / b.width, 520 * k / b.height)
        to.set((1920 - 96) * k - b.width * z, 110 * k, (1920 - 96) * k, 110 * k + b.height * z)
        image.colorFilter = if (LiveLogos.isDark(b)) white else null
        image.alpha = 56
        c.drawBitmap(b, null, to, image)
        image.colorFilter = null
    }

    private fun shades(c: Canvas, g: Int, wide: Float, high: Float) {
        val rgb = g and 0x00FFFFFF
        fun a(v: Float) = (Math.round(255 * v) shl 24) or rgb
        shade.shader = LinearGradient(0f, 0f, 0f, high, intArrayOf(a(0.18f), a(0.2f), a(0.9f), a(1f)), floatArrayOf(0f, 0.34f, 0.82f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, wide, high, shade)
        shade.shader = LinearGradient(0f, 0f, wide, 0f, intArrayOf(a(0.82f), a(0.5f), a(0f)), floatArrayOf(0f, 0.38f, 0.72f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, wide, high, shade)
    }

    /** Behind the words once they're over the video. */
    private fun drawShade(c: Canvas, a: Float) {
        if (a <= 0.004f) return
        val wide = w.toFloat()
        val high = h.toFloat()
        shade.shader = LinearGradient(0f, 0.45f * high, 0f, high, 0, Math.round(222 * a) shl 24, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0.45f * high, wide, high, shade)
    }

    private fun name(): String = show?.title?.ifEmpty { null } ?: head?.name?.ifEmpty { null } ?: Ui.tr("TV ao vivo", "Live TV")

    private fun titleLines(): StaticLayout {
        val t = name()
        val was = title
        if (was != null && t == titleOf) return was
        titleOf = t
        titlePaint.letterSpacing = -0.02f
        val room = Math.round(1400 * k)
        fun lines() = StaticLayout.Builder.obtain(t, 0, t.length, titlePaint, room).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(0f, 0.95f).build()
        var size = TITLE * k * Ui.grown()
        titlePaint.textSize = size
        while (size > 72 * k && titlePaint.measureText(t) > room * (if (size > 104 * k) 1f else 1.8f)) {      // one line, else two smaller ones
            size *= 0.92f
            titlePaint.textSize = size
        }
        return lines().also { title = it }
    }

    private fun drawWords(c: Canvas, alpha: Float, small: Float, dt: Float, up: Long) {
        if (alpha <= 0.004f) return
        val ts = Ui.grown()
        val x = 96 * k
        val bottom = 1080 * k - 88 * k
        val still = Spring.still
        val save = if (alpha < 1f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * alpha)) else c.save()

        // What's wrong, if anything, and the ways out.
        val status = if (view.status == view.loadingWords()) "" else view.status
        val slow = phase == LOADING && (test == "slow" || on != null && up - since > SLOW_MS)
        val failed = phase == LOADING && (test == "fail" || status.isNotEmpty() && !view.isBuffering() && !live.loadingList())
        val trouble = phase == LOADING && (slow || failed || status.isNotEmpty())
        if (slow || failed) {
            if (buttons.isEmpty()) {
                buttons = offer()
                focus = 0
                LiveSpeech.say(view, headline(status) + ". " + buttons[0].text)
            }
        } else buttons = emptyList()
        waiting.target = if (trouble) 1f else 0f
        waiting.step(dt)
        val wait = Ui.clamp(waiting.value)

        // From the bottom up: the show's line (or what's wrong), its lettering, the channel.
        val steps = first && !trouble
        val lineH = (if (steps) 80 else if (show == null && !past) 0 else 36) * k * ts
        val waitH = (44 + 8 + 34) * k * ts + (if (slow || failed) 26 * k + BUTTON * k * ts else 0f)
        var y = bottom - (lineH + (waitH - lineH) * wait)
        if (wait < 0.98f) alphaed(c, 1f - wait) { if (steps) drawSteps(c, x, bottom - lineH) else if (lineH > 0) drawLine(c, x, bottom - lineH / 2) }
        if (wait > 0.02f) alphaed(c, wait) { drawTrouble(c, x, bottom - waitH, headline(status), slow || failed) }
        y -= 28 * k

        // It never goes back, and goes on a little by itself: a slow answer doesn't look like a stop.
        val reach = if (phase == HERE) 1f else live.openingFilled()
        full = if (still) maxOf(full, reach) else if (reach > full) minOf(reach, full + (reach - full) * minOf(1f, dt * (if (phase == HERE) 16f else 4f)) + dt * 0.02f) else minOf(maxOf(full, 0.92f), full + dt * 0.01f)
        val scale = (1f - 0.25f * wait) * (1f - 0.45f * small)
        val b = show?.logo?.ifEmpty { null }?.let { LiveLogos.get(context, it, Runnable { view.postInvalidate() }) }?.takeIf { it.width > 0 && it.height > 0 }
        if (b != null) {
            logoIn = if (still) 1f else minOf(1f, logoIn + dt / 0.3f)
            val z = minOf(LOGO_W * k / b.width, LOGO_H * k / b.height) * scale
            to.set(x, y - b.height * z, x + b.width * z, y)
            image.colorFilter = if (LiveLogos.isDark(b)) white else null
            image.alpha = Math.round(255 * FAINT * logoIn)
            if (full < 0.999f) c.drawBitmap(b, null, to, image)
            image.alpha = Math.round(255 * logoIn)
            filling(c, to.left, to.top, to.right, to.bottom) { c.drawBitmap(b, null, to, image) }
            image.colorFilter = null
            y = to.top
        } else {
            logoIn = 0f
            val t = titleLines()
            var wide = 1f
            for (i in 0 until t.lineCount) wide = maxOf(wide, t.getLineWidth(i))
            val high = t.height.toFloat()
            c.save()
            c.translate(x, y - high * scale)
            c.scale(scale, scale)
            if (full < 0.999f) {
                titlePaint.alpha = Math.round(255 * FAINT)
                t.draw(c)
                titlePaint.alpha = 255
            }
            filling(c, 0f, 0f, wide, high + 12 * k) { t.draw(c) }
            c.restore()
            y -= high * scale
        }
        y -= 30 * k
        head?.let { drawHead(c, it, x, y - 20 * k * ts) }
        c.restoreToCount(save)
    }

    private inline fun alphaed(c: Canvas, a: Float, draw: () -> Unit) {
        val save = if (a < 1f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        draw()
        c.restoreToCount(save)
    }

    /** What `draw` draws in that box, as far as it's full, its edge soft. */
    private inline fun filling(c: Canvas, l: Float, t: Float, e: Float, b: Float, draw: () -> Unit) {
        if (full >= 0.999f) return draw()
        val edge = EDGE * k
        val x = l - edge + (e - l + edge) * full
        val save = c.saveLayer(l, t, e, b, null)
        draw()
        hide.shader = LinearGradient(x, 0f, x + edge, 0f, -1, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(l, t, e, b, hide)
        c.restoreToCount(save)
    }

    /** ON NOW (LIVE), the channel's number and name, its country and resolution. */
    private fun drawHead(c: Canvas, h: Head, x0: Float, mid: Float) {
        var x = x0
        val s = show
        if (!past && s != null) {
            val words = if (s.live) LiveTags.text(LiveTags.LIVE_TAG)!! else Ui.tr("AGORA", "ON NOW")
            val ph = 40 * k * Ui.grown()
            val pw = pill.measureText(words) + 28 * k
            fill.shader = null
            fill.color = LiveTheme.accent
            pill.color = if (LiveTheme.strong(LiveTheme.accent)) WHITE else 0xFF1C1C1E.toInt()
            c.drawRoundRect(x, mid - ph / 2, x + pw, mid + ph / 2, 9 * k, 9 * k, fill)
            c.drawText(words, x + 14 * k, mid + Ui.halfCap(pill), pill)
            x += pw + 18 * k
        }
        view.textTagBadge(c, (if (h.num > 0) h.num.toString() + "  " else "") + h.name, h.tag, h.badge, x, mid + Ui.halfCap(channelLine), channelLine, 1100 * k)
    }

    /** "S1 E6 · Halden   42 min left"; a past show, when it was on. */
    private fun drawLine(c: Canvas, x: Float, mid: Float) {
        val s = show ?: return
        val now = System.currentTimeMillis()
        val left = if (past) Ui.time(s.start) + " – " + Ui.time(s.end)
            else LiveView.minutesLeft(maxOf(1L, Math.round((s.end - now) / 60_000.0)).toInt())
        val leftW = soft.measureText(left)
        val base = mid + Ui.halfCap(strong)
        var at = x
        if (s.episode.isNotEmpty()) at += Marquee.line(c, s.episode, x, base, 1300 * k - leftW, strong, k, true) + 24 * k
        c.drawText(left, at, base, soft)
    }

    private fun headline(status: String): String = status.ifEmpty { Ui.tr("Este canal está demorando para responder", "This channel is slow to answer") }

    private fun drawTrouble(c: Canvas, x: Float, top: Float, says1: String, ways: Boolean) {
        val ts = Ui.grown()
        var y = top + 22 * k * ts
        Marquee.line(c, says1, x, y + Ui.halfCap(strong), 1500 * k, strong, k, true)
        y += 47 * k * ts
        val more = if (!ways) Ui.tr("Um momento.", "One moment.") else if (live.playing() == null) Ui.tr("Os canais não chegaram.", "The channels didn't come.")
            else if (view.isBuffering() && test != "fail") Ui.tr("Ainda tentando. Você pode esperar ou ver outra coisa.", "Still trying. You can wait, or watch something else.")
            else Ui.tr("Você pode tentar de novo ou ver outra coisa.", "You can try again, or watch something else.")
        c.drawText(more, x, y + Ui.halfCap(says), says)
        if (buttons.isEmpty()) return
        y += 17 * k * ts + 26 * k
        val bh = BUTTON * k * ts
        var bx = x
        // Long names give way, so every button is there.
        val most = (w - 2 * x - (buttons.size - 1) * 14 * k) / buttons.size
        for (i in buttons.indices) {
            val b = buttons[i]
            val on = i == focus
            val tw = minOf(label.measureText(b.text), most - 108 * k)
            val bw = tw + 108 * k
            to.set(bx, y, bx + bw, y + bh)
            fill.shader = null
            fill.color = if (on) LiveTheme.tile else 0x29F5F5F7
            val r = LiveTheme.button(bh, 18 * k * LiveTheme.rounding())
            c.drawRoundRect(to, r, r, fill)
            val ink = if (on) LiveTheme.ink else WHITE
            Symbols.draw(context, c, b.icon, bx + 47 * k, y + bh / 2, 28 * k, ink)
            label.color = ink
            Marquee.line(c, b.text, bx + 74 * k, y + bh / 2 + Ui.halfCap(label), tw + 1, label, k, on)
            bx += bw + 14 * k
        }
    }

    /** The first time (or another playlist): what's being read. */
    private fun drawSteps(c: Canvas, x: Float, top: Float) {
        val one = drawStep(c, x, top, Ui.tr("Canais", "Channels"), Ui.tr("Vindo do seu provedor", "Coming from your provider"))
        drawStep(c, one + 72 * k, top, Ui.tr("Guia de TV", "TV guide"), Ui.tr("Vai se completando enquanto você assiste", "Fills in while you watch"))
    }

    private fun drawStep(c: Canvas, x: Float, top: Float, what: String, more: String): Float {
        val ts = Ui.grown()
        c.drawText(what, x, top + 20 * k * ts + Ui.halfCap(strong), strong)
        c.drawText(more, x, top + 62 * k * ts + Ui.halfCap(says), says)
        return x + maxOf(strong.measureText(what), says.measureText(more))
    }

    companion object {
        private const val OFF = 0
        private const val LOADING = 1
        private const val HERE = 2
        private const val KEPT = "kept"
        private const val KEEP_CHANNELS = 8
        private const val KEEP_SHOWS = 12

        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val DIM = 0xFFC9CED1.toInt()
        private const val GLOW = 0x662B6470
        private const val TITLE = 150f
        private const val LOGO_W = 820f
        private const val LOGO_H = 300f
        private const val BUTTON = 76f
        private const val FAINT = 0.3f
        private const val EDGE = 26f

        private const val FADE_MS = 600f
        /** How long its words stay once the picture's there. */
        private const val STAY_MS = 3400L
        private const val SLOW_MS = 12_000L
        /** Another channel this soon is still the one being opened (a card on Home), not a change of channel. */
        private const val ADOPT_MS = 1500L

        /** Which show is on at `now`, of `times` (each one's start and end); -1: none. Pure. */
        fun showAt(times: LongArray, now: Long): Int {
            for (i in 0 until times.size / 2) if (times[2 * i] <= now && now < times[2 * i + 1]) return i
            return -1
        }

        /** How full the lettering is: the list, then the channel asked for, then its first seconds coming in. Pure. */
        fun filled(listed: Boolean, asked: Boolean, ready: Boolean, inHand: Long, needs: Long): Float =
            if (ready) 0.96f else if (!listed) 0.22f else if (!asked) 0.32f else 0.42f + 0.5f * (maxOf(0L, inHand) / maxOf(1L, needs).toFloat()).coerceAtMost(1f)
    }
}
