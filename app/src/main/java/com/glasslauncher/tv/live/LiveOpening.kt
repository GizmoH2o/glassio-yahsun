package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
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
    /** The picture came (uptime). */
    private var hereAt = 0L
    /** Its first frame came (uptime), the player still taking in the rest: a still picture until it plays. 0: not yet. */
    private var framedAt = 0L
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
    /** The colours found for pictures, by address: kept with the show. */
    private val tints = HashMap<String, Int>()
    private var logoIn = 0f
    private val look = OpeningLook()
    private var last = 0L
    /** How long it has been drawn (s): a stop while the app starts doesn't count. */
    private var shown = 0f
    private val waiting = Spring.enter()

    private class Button(@JvmField val icon: String, @JvmField val text: String, @JvmField val act: Runnable)
    private var buttons: List<Button> = emptyList()
    private var focus = 0
    private var pressed = false
    /** TestHook's: "slow", "fail", "first" or "hold" kept on screen. */
    private var test = ""

    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint()
    private val white = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
    private val to = RectF()
    private var sized = 0f
    private var channelLine = Paint()
    private var pill = Paint()
    private var strong = Paint()
    private var soft = Paint()
    private var says = Paint()
    private var label = Paint()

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
        since = SystemClock.uptimeMillis()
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
        if (phase == LOADING && test != "first") aim(System.currentTimeMillis())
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
        framedAt = 0
        backOf = ""
        back = null
        backIn = 0f
        tint = 0
        logoIn = 0f
        look.full = 0f
        last = 0
        shown = 0f
        waiting.snap(0f)
        buttons = emptyList()
        focus = 0
        pressed = false
        test = ""
    }

    /** A channel starts: with the picture already here, or another one picked, it's a change of channel. */
    fun tuning() {
        framedAt = 0
        if (phase == HERE) end()
    }

    /** The first picture is on screen: the words make way once it plays. */
    fun arrived() {
        if (phase == LOADING) framedAt = SystemClock.uptimeMillis()
    }

    private fun here() {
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
            here()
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
                tints[url] = tint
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
                shows.put(JSONObject().put("t", s.title).put("e", s.episode).put("s", s.start).put("z", s.end).put("b", s.back).put("l", s.logo).put("v", s.live).put("c", tints[s.back] ?: 0))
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
            tint = s.optInt("c")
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
        look.restyle()
    }

    /** The look changed: its letters again. */
    fun restyle() {
        sized = 0f
    }

    /** Draws it in place of the black over the video; true while it moves. */
    fun draw(c: Canvas): Boolean {
        if (phase == OFF) return false
        val menu = view.menus.open()
        if (view.mode != LiveView.WATCH || view.busyOver() || menu && phase == HERE) {
            end()
            return false
        }
        val up = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 1 / 60f else ((up - last) / 1000f).coerceIn(0f, 0.1f)
        last = up
        shown += dt
        if (phase == LOADING && test != "first") aim(System.currentTimeMillis())
        if (phase == LOADING && framedAt > 0 && test.isEmpty() && (!view.isBuffering() || up - framedAt > STILL_MS)) here()
        if (phase == OFF) return false
        size()
        findBack()
        val still = Spring.still
        var cover = 1f
        var words = 1f
        var small = 0f
        if (phase == HERE) {
            val t = up - hereAt
            cover = if (still) 0f else 1f - LiveView.pageEase(t / OpeningLook.FADE_MS)
            small = if (still) 1f else LiveView.pageEase(t / OpeningLook.FADE_MS)
            words = if (!LiveOptions.tuneCard(context)) cover else 1f - Ui.clamp((t - STAY_MS) / 350f)
            if (words <= 0.004f && cover <= 0.004f) {
                end()
                return false
            }
        }
        if (cover > 0.004f) LiveTheme.overVideo { drawGround(c, cover, dt) }
        if (menu) return true      // its words would show through it
        if (phase == HERE) look.under(c, words * (1f - cover), w.toFloat(), h.toFloat())
        LiveTheme.overVideo { drawWords(c, words, small, dt, up) }
        return true
    }

    private fun drawGround(c: Canvas, cover: Float, dt: Float) {
        val wide = w.toFloat()
        val high = h.toFloat()
        val save = if (cover < 1f) c.saveLayerAlpha(0f, 0f, wide, high, Math.round(255 * cover)) else c.save()
        val g = OpeningLook.ground(tint)
        c.drawColor(g)
        val now = System.currentTimeMillis()
        val b = back ?: match(now)
        if (b != null) {
            backIn = if (Spring.still) 1f else minOf(1f, backIn + dt / 0.45f)
            look.picture(c, b, g, wide, high, backIn)
        } else if (head != null && !(coming() && !show?.back.isNullOrEmpty())) bigLogo(c, g)
        else if (g != 0xFF000000.toInt() && tint == 0) {      // nothing known yet: a glow, so it isn't a blank screen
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

    /** Its picture and lettering, known, may still be on their way from the disk. */
    private fun coming(): Boolean = phase == LOADING && shown * 1000 < OpeningLook.COMING_MS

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

    private fun name(): String = show?.title?.ifEmpty { null } ?: head?.name?.ifEmpty { null } ?: Ui.tr("TV ao vivo", "Live TV")

    private fun drawWords(c: Canvas, alpha: Float, small: Float, dt: Float, up: Long) {
        if (alpha <= 0.004f) return
        val ts = Ui.grown()
        val x = OpeningLook.X * k
        val bottom = (1080 - OpeningLook.FOOT) * k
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

        look.fill(if (phase == HERE) 1f else live.openingFilled(if (on == null) 0 else up - since), phase == HERE, dt)
        val scale = (1f - 0.25f * wait) * (1f - (1f - OpeningLook.SMALL) * small)
        val b = show?.logo?.ifEmpty { null }?.let { LiveLogos.get(context, it, Runnable { view.postInvalidate() }) }?.takeIf { it.width > 0 && it.height > 0 }
        logoIn = if (b == null) 0f else if (still) 1f else minOf(1f, logoIn + dt / 0.3f)
        y = look.lettering(c, b, LiveLogos.isDark(b), logoIn, name(), coming() && !show?.logo.isNullOrEmpty(), x, y, scale, k)
        y -= 30 * k
        head?.let { drawHead(c, it, x, y - 20 * k * ts) }
        c.restoreToCount(save)
    }

    private inline fun alphaed(c: Canvas, a: Float, draw: () -> Unit) {
        val save = if (a < 1f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        draw()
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
        // The longest name gives way when they don't all fit, so every button is there.
        val longest = buttons.maxOf { label.measureText(it.text) }
        val over = buttons.sumOf { label.measureText(it.text).toDouble() }.toFloat() + buttons.size * 122 * k - 14 * k - (w - 2 * x)
        val most = longest - maxOf(0f, over)
        for (i in buttons.indices) {
            val b = buttons[i]
            val on = i == focus
            val tw = minOf(label.measureText(b.text), most)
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
        private const val BUTTON = 76f

        /** How long its words stay once the picture's there. */
        private const val STAY_MS = 3400L
        /** A first picture that still doesn't play after this long is shown as it is. */
        private const val STILL_MS = 4000L
        private const val SLOW_MS = 12_000L
        /** Another channel this soon is still the one being opened (a card on Home), not a change of channel. */
        private const val ADOPT_MS = 1500L

        /** Which show is on at `now`, of `times` (each one's start and end); -1: none. Pure. */
        fun showAt(times: LongArray, now: Long): Int {
            for (i in 0 until times.size / 2) if (times[2 * i] <= now && now < times[2 * i + 1]) return i
            return -1
        }

        /**
         * How full the lettering is: the list, then the channel asked for (its answer takes some seconds: `waited` ms so
         * far), then its first seconds coming in. Pure.
         */
        fun filled(listed: Boolean, asked: Boolean, ready: Boolean, waited: Long, inHand: Long, needs: Long): Float {
            if (ready) return 0.96f
            if (!listed) return 0.22f
            if (!asked) return 0.32f
            val answer = 0.4f + 0.35f * (1f - Math.exp(-maxOf(0L, waited) / 2500.0).toFloat())
            return answer + (0.94f - answer) * (maxOf(0L, inHand) / maxOf(1L, needs).toFloat()).coerceAtMost(1f)
        }
    }
}
