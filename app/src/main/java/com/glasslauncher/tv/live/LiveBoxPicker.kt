package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Bitmap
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
 * The channel for a Multiview box. The boxes stand small at the left meanwhile, still playing (Multiview.mini), with
 * what's on the selected channel under them; at the right the categories and their channels, each with its logo and
 * what's on now. Search's keys take the categories' place: a name, a number or what's on finds channels as it's typed.
 * ◀ ▶ go between the two, OK picks, Back leaves the boxes as they were.
 */
internal class LiveBoxPicker(
    c: Context, private val title: String, private val groups: List<Group>, private val all: List<Xtream.Channel>,
    /** Shown by Search until something is typed. */
    private val history: List<Xtream.Channel>,
    /** The box's channel now, or null; those in the boxes. */
    private val current: Xtream.Channel?, private val shown: Set<Int>,
    /** Where what's under the boxes starts (1920 space). */
    private val below: Float,
    private val locked: (Xtream.Channel) -> Boolean,
    private val moved: () -> Unit, private val picked: (Xtream.Channel) -> Unit,
) : LiveDialog(c) {
    /** A category (`id` null: History); `locked`: it asks for the PIN. */
    class Group(@JvmField val id: String?, @JvmField val name: String, @JvmField val channels: List<Xtream.Channel>, @JvmField val locked: Boolean)

    /** What's on a channel and what follows (null: not known), good until `until` (wall clock). */
    private class Shows(val now: Xtream.Program?, val next: Xtream.Program?, val until: Long)

    private enum class Side { GROUPS, KEYS, LIST }

    private val page = Page(c)
    private val io = LiveSave.worker()
    /** Asks the provider, which can take long: not in the way of the guide's own. */
    private val slow = LiveSave.worker()
    private val cats = LiveCountry.savedCategories(c)
    private val tags = LiveCountry.on(c)
    private val russian = Ui.locale().language == "ru"
    private val shows = HashMap<Int, Shows>()
    private var loading = false

    /** 0: Search, then the categories. */
    private var group = 1
    private var side = Side.LIST
    private var list: List<Xtream.Channel> = emptyList()
    private var at = 0
    private var query = ""
    private var latin = !russian
    private var key = 0

    init {
        val own = if (current == null) -1 else groups.indexOfFirst { it.id != null && it.id == current.category && it.channels.contains(current) }
        group = (if (own >= 0) own else groups.indexOfFirst { !it.locked }.coerceAtLeast(0)) + 1
        fill()
        page.settle()
    }

    /** The channel selected, to show in the empty box. */
    fun selected(): Xtream.Channel? = list.getOrNull(at)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(page)
        window?.run {
            setBackgroundDrawable(ColorDrawable(0))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        page.isFocusable = true
        page.requestFocus()
        LiveSpeech.say(page, title + ". " + spoken())
        changed()
    }

    /** Its threads end with it. */
    fun close() {
        io.shutdownNow()
        slow.shutdownNow()
        page.removeCallbacks(askGuide)
        page.removeCallbacks(askProvider)
    }

    private fun searching(): Boolean = group == 0

    /** The group's channels, on the box's own if it's there; for an empty box, on the first that isn't on screen. */
    private fun fill() {
        list = if (searching()) { if (query.isBlank()) history else LiveMultiRules.find(all, query) } else groups[group - 1].channels
        at = (if (searching()) 0 else if (current != null) list.indexOf(current) else list.indexOfFirst { it.id !in shown }).coerceAtLeast(0)
    }

    private fun name(ch: Xtream.Channel): String = LiveCountry.shownName(ch, cats)

    private fun spoken(): String {
        when (side) {
            Side.GROUPS -> return if (searching()) Ui.tr("Buscar canais", "Search channels") else groups[group - 1].name
            Side.KEYS -> return keySaid(keys()[key])
            Side.LIST -> {
                val ch = selected() ?: return ""
                val p = shows[ch.id]?.now
                return LiveSpeech.join(LiveSpeech.channel(ch.num, name(ch), if (tags) LiveCountry.of(ch, cats) else ""),
                    if (locked(ch)) Ui.tr("Bloqueado", "Locked") else p?.title, if (ch.id in shown) Ui.tr("Na tela", "On screen") else null)
            }
        }
    }

    // MARK: - The keys

    private fun keys(): List<String> {
        val out = ArrayList<String>()
        for (ch in if (latin) LATIN else CYRILLIC) out.add(ch.toString())
        out.add(SPACE)
        if (russian) out.add(ALPHABET)
        out.add(DELETE)
        out.add(CLEAR)
        return out
    }

    private fun keySaid(k: String): String = when (k) {
        SPACE -> Ui.tr("Espaço", "Space")
        DELETE -> Ui.tr("Apagar", "Delete")
        CLEAR -> Ui.tr("Limpar", "Clear")
        ALPHABET -> if (latin) "АБВ" else "ABC"
        else -> k
    }

    private fun press(k: String) {
        when (k) {
            SPACE -> type(" ")
            DELETE -> if (query.isNotEmpty()) words(query.dropLast(1))
            CLEAR -> if (query.isNotEmpty()) words("")
            ALPHABET -> {
                latin = !latin
                key = keys().indexOf(ALPHABET)
                page.invalidate()
            }
            else -> type(k)
        }
    }

    private fun type(k: String) {
        if (k == " " && (query.isEmpty() || query.endsWith(" ")) || query.length >= 40) return
        words(query + k)
    }

    /** The phone remote's keyboard, while its search is the group on. */
    private val phone = com.glasslauncher.tv.data.PhonePad.Pad(title, false, { query }, { words(it.take(40)) }, {})

    private fun phoneTypes() { if (searching() && isShowing) com.glasslauncher.tv.data.PhonePad.show(phone) else com.glasslauncher.tv.data.PhonePad.hide(phone) }

    override fun onStop() {
        com.glasslauncher.tv.data.PhonePad.hide(phone)
        super.onStop()
    }

    private fun words(q: String) {
        query = q
        fill()
        page.settle(false)
        page.removeCallbacks(askGuide)
        if (q.trim().length >= 3) page.postDelayed(askGuide, 300)
        changed()
    }

    /** The channels with it on now, after those with the name. */
    private val askGuide = Runnable {
        val q = query
        val app = context.applicationContext
        val words = Xtream.fold(q).split(' ').filter { it.isNotEmpty() }.toTypedArray()
        if (words.isEmpty()) return@Runnable
        io.execute {
            val now = System.currentTimeMillis()
            val on = XmltvStore.find(app, words, now, now + 1, 80).keys
            val more = if (on.isEmpty()) emptyList() else all.filter { val e = it.epg; !e.isNullOrEmpty() && e.lowercase(java.util.Locale.ROOT) in on }
            page.post {
                if (!searching() || query != q || more.isEmpty()) return@post
                val have = list.toHashSet()
                val none = list.isEmpty()
                list = list + more.filter { !locked(it) && it !in have }.take(100)
                if (none) page.settle(false)
                changed()
            }
        }
    }

    // MARK: - What's on

    /** What's on the channels on screen, those not known yet (called as they're drawn). */
    private fun need(from: Int, to: Int) {
        if (loading) return
        val now = System.currentTimeMillis()
        val want = ArrayList<Xtream.Channel>()
        for (i in maxOf(0, from)..minOf(to, list.size - 1)) {
            val ch = list[i]
            val s = shows[ch.id]
            if ((s == null || s.until <= now) && !locked(ch)) want.add(ch)
        }
        if (want.isEmpty()) return
        loading = true
        val app = context.applicationContext
        io.execute {
            val got = HashMap<Int, Shows>()
            for (ch in want) got[ch.id] = showsOf(XmltvStore.programs(app, ch.epg, now - 6 * HOUR, now + 12 * HOUR), now)
            page.post {
                for ((id, s) in got) {
                    // (What the provider said stays, when the guide has nothing.)
                    val old = shows[id]
                    if (s.now != null || old == null || old.until <= now) shows[id] = s
                }
                loading = false
                page.changed()
                moved()
            }
        }
    }

    private fun showsOf(l: List<Xtream.Program>?, now: Long): Shows {
        val on = l?.firstOrNull { it.start <= now && it.end > now }
        val next = l?.firstOrNull { it.start > now }
        return Shows(on, next, on?.end ?: minOf(now + 5 * 60_000L, next?.start ?: Long.MAX_VALUE))
    }

    /** The selected channel, when the guide doesn't have it: the provider's own. */
    private val askProvider = Runnable {
        val ch = selected() ?: return@Runnable
        val s = shows[ch.id]
        if (s?.now != null || locked(ch)) return@Runnable
        val app = context.applicationContext
        slow.execute {
            val l = try { Xtream.programs(app, ch.id, 4) } catch (ignored: Exception) { null }
            val now = System.currentTimeMillis()
            val got = showsOf(l, now)
            if (got.now != null) page.post {
                shows[ch.id] = got
                page.changed()
                moved()
            }
        }
    }

    // MARK: - Moving

    private fun changed() {
        phoneTypes()
        page.moved()
        page.removeCallbacks(askProvider)
        page.postDelayed(askProvider, 700)
        moved()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_HOME || leaving()) return super.dispatchKeyEvent(e)
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) {
                if (searching() && side != Side.GROUPS) go(Side.GROUPS) else cancel()
            }
            return true
        }
        if (e.action != KeyEvent.ACTION_DOWN || !isShowing) return true
        val fast = if (e.repeatCount > 40) 5 else if (e.repeatCount > 15) 2 else 1      // held: some lists have thousands
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> up(-fast)
            KeyEvent.KEYCODE_DPAD_DOWN -> up(fast)
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> if (side != Side.KEYS) up(-ROWS)
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> if (side != Side.KEYS) up(ROWS)
            KeyEvent.KEYCODE_DPAD_LEFT -> left()
            KeyEvent.KEYCODE_DPAD_RIGHT -> right()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> ok(e.repeatCount)
            KeyEvent.KEYCODE_SEARCH -> if (e.repeatCount == 0) search()
            KeyEvent.KEYCODE_DEL -> if (searching()) press(DELETE)
            else -> {       // a keyboard's letters, a remote's numbers
                val u = e.unicodeChar
                if (u > 0 && !Character.isISOControl(u)) {
                    if (!searching()) search()
                    type(u.toChar().lowercase())
                }
            }
        }
        return true
    }

    private fun search() {
        if (!searching()) {
            group = 0
            fill()
            page.settle()
        }
        go(Side.KEYS)
    }

    private fun go(to: Side) {
        side = to
        LiveSpeech.say(page, spoken())
        changed()
    }

    private fun up(by: Int) {
        when (side) {
            Side.GROUPS -> {
                val to = (group + by).coerceIn(0, groups.size)
                if (to == group) return
                group = to
                fill()
                page.settle()
            }
            Side.LIST -> {
                val to = (at + by).coerceIn(0, maxOf(0, list.size - 1))
                if (to == at) return
                at = to
            }
            Side.KEYS -> {
                val to = LiveMultiRules.keyBelow(key, keys().size, if (by > 0) 1 else -1)
                if (to == key) return
                key = to
            }
        }
        LiveSpeech.say(page, spoken())
        changed()
    }

    private fun left() {
        when (side) {
            Side.LIST -> go(if (searching()) Side.KEYS else Side.GROUPS)
            Side.KEYS -> if (LiveMultiRules.keyStarts(key)) go(Side.GROUPS) else { key--; go(Side.KEYS) }
            Side.GROUPS -> {}
        }
    }

    private fun right() {
        when (side) {
            Side.GROUPS -> if (searching()) go(Side.KEYS) else if (list.isNotEmpty()) go(Side.LIST)
            Side.KEYS -> if (!LiveMultiRules.keyEnds(key, keys().size)) { key++; go(Side.KEYS) } else if (list.isNotEmpty()) go(Side.LIST)
            Side.LIST -> {}
        }
    }

    private fun ok(repeats: Int) {
        val k = if (side == Side.KEYS) keys()[key] else ""
        if (repeats > 0 && (k != DELETE || repeats % 2 == 0)) return
        when (side) {
            Side.GROUPS -> right()
            Side.KEYS -> press(k)
            Side.LIST -> {
                val ch = selected() ?: return
                if (locked(ch)) {
                    LiveSpeech.say(page, askPin())
                    return
                }
                dismiss()
                picked(ch)
            }
        }
    }

    private fun askPin(): String = Ui.tr("Este canal pede o PIN: abra-o na TV ao vivo.", "This channel asks for the PIN: open it in Live TV.")

    // MARK: - The page (1920 × 1080, k = width / 1920)

    private inner class Page(c: Context) : View(c) {
        private var k = 0f
        private var last = 0L
        private val appear = Spring.enter().also { it.target = 1f }
        /** The rows the two plates are on, and how far the two columns have gone (px of 1920); which has the focus. */
        private val groupPlate = Spring.select()
        private val groupScroll = Spring.scroll()
        private val plate = Spring.select()
        private val scroll = Spring.scroll()
        private val onGroups = Spring.select()
        private val onList = Spring.select(1f)
        /** The keys in the categories' place. */
        private val typing = Spring.enter()
        private val swap = Spring.enter(1f)
        private val r = RectF()
        private val box = RectF()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG)
        private lateinit var head: Paint
        private lateinit var clock: Paint
        private lateinit var cat: Paint
        private lateinit var count: Paint
        private lateinit var title: Paint
        private lateinit var sub: Paint
        private lateinit var end: Paint
        private lateinit var big: Paint
        private lateinit var letter: Paint
        private lateinit var story: TextPaint
        private var storyFor = ""
        private var storyIs: StaticLayout? = null

        fun changed() = invalidate()

        /** Another list: as it is, not running there from the last one's; `fade`: it comes in. */
        fun settle(fade: Boolean = true) {
            aim()
            plate.snap(plate.target)
            scroll.snap(scroll.target)
            if (fade) swap.snap(0f)
            swap.target = 1f
            if (last == 0L) {
                groupPlate.snap(groupPlate.target)
                groupScroll.snap(groupScroll.target)
            }
            invalidate()
        }

        fun moved() {
            aim()
            invalidate()
        }

        private fun aim() {
            groupPlate.target = group.toFloat()
            groupScroll.target = LiveMultiRules.scrollTo(group, groups.size + 1, GROUP, BOTTOM - TOP)
            plate.target = at.toFloat()
            scroll.target = LiveMultiRules.scrollTo(at, list.size, ROW, BOTTOM - TOP)
            onGroups.target = if (side == Side.GROUPS) 1f else 0f
            onList.target = if (side == Side.LIST) 1f else 0f
            typing.target = if (searching() && side != Side.GROUPS) 1f else 0f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            head = Ui.text(Ui.displaySemibold, 48 * k, LiveTheme.fg())
            clock = Ui.numbers(Ui.displaySemibold, 36 * k, LiveTheme.fg())
            clock.textAlign = Paint.Align.RIGHT
            cat = Ui.text(Ui.semibold, 26 * k, -1)
            count = Ui.numbers(Ui.medium, 21 * k, -1)
            count.textAlign = Paint.Align.RIGHT
            title = Ui.text(Ui.semibold, 28 * k, -1)
            sub = Ui.text(Ui.medium, 23 * k, -1)
            end = Ui.numbers(Ui.medium, 21 * k, -1)
            end.textAlign = Paint.Align.RIGHT
            big = Ui.text(Ui.displaySemibold, 40 * k, LiveTheme.fg())
            letter = Ui.text(Ui.semibold, 30 * k, -1)
            letter.textAlign = Paint.Align.CENTER
            story = TextPaint(Ui.text(Ui.regular, 25 * k, LiveTheme.fg2()))
            storyFor = ""
        }

        override fun onDraw(c: Canvas) {
            if (k == 0f) return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L || now - last > 100) 1 / 60f else (now - last) / 1000f
            last = now
            var moving = false
            for (s in arrayOf(appear, groupPlate, groupScroll, plate, scroll, onGroups, onList, typing, swap)) moving = s.step(dt) || moving
            Marquee.moving = false
            Spring.aimed = false
            val a = Ui.clamp(appear.value)
            val whole = if (a < 1f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (a * 255).toInt()) else c.save()
            c.drawText(this@LiveBoxPicker.title, LiveTheme.edge() * k, HEAD * k + Ui.halfCap(head), head)
            c.drawText(Ui.time(System.currentTimeMillis()), LiveTheme.right() * k, HEAD * k + Ui.halfCap(clock), clock)
            drawDetails(c)
            c.translate((1 - a) * 40 * k, 0f)
            val t = Ui.clamp(typing.value)
            if (t < 1f) faded(c, 1 - t) { drawGroups(c) }
            if (t > 0f) faded(c, t) {
                drawWords(c)
                drawKeys(c)
            }
            faded(c, Ui.clamp(swap.value)) { drawList(c) }
            c.restoreToCount(whole)
            if (moving || Marquee.moving || Spring.aimed) postInvalidateOnAnimation()
        }

        private inline fun faded(c: Canvas, a: Float, draw: () -> Unit) {
            val s = if (a < 1f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (a * 255).toInt()) else c.save()
            draw()
            c.restoreToCount(s)
        }

        private fun left(): Float = LEFT + (KEYS - GROUPS) * Ui.clamp(typing.value) + GROUPS + SPACE_BETWEEN

        // The categories

        private fun drawGroups(c: Canvas) {
            c.save()
            c.clipRect((LEFT - 12) * k, (TOP - 12) * k, (LEFT + GROUPS + 12) * k, height.toFloat())
            val on = Ui.clamp(onGroups.value)
            val y0 = TOP - groupScroll.value
            r.set(LEFT * k, (y0 + groupPlate.value * GROUP) * k, (LEFT + GROUPS) * k, (y0 + groupPlate.value * GROUP + GROUP - 6) * k)
            val round = LiveTheme.button(r.height(), LiveTheme.panelRound(14 * k))
            fill.color = LiveTheme.surface
            c.drawRoundRect(r, round, round, fill)
            fill.color = Ui.alpha(LiveTheme.tile, on)
            if (on > 0f) c.drawRoundRect(r, round, round, fill)
            for (i in 0..groups.size) {
                val y = y0 + i * GROUP
                if (y > 1080 || y + GROUP < TOP - 12) continue
                val near = Ui.clamp(1 - Math.abs(groupPlate.value - i))
                val mid = (y + (GROUP - 6) / 2) * k
                val ink = LiveTheme.onTile(if (i == group) LiveTheme.fg() else LiveTheme.fg2(), near * on)
                cat.color = ink
                count.color = ink
                var x = (LEFT + 24) * k
                var room = (GROUPS - 48) * k
                val g = if (i == 0) null else groups[i - 1]
                if (g == null) {
                    Symbols.draw(context, c, "search", x + 13 * k, mid, 28 * k, ink)
                    x += 40 * k
                    room -= 40 * k
                } else if (g.locked) {
                    Symbols.draw(context, c, "lock", (LEFT + GROUPS - 34) * k, mid, 22 * k, ink)
                    room -= 36 * k
                } else {
                    val n = g.channels.size.toString()
                    c.drawText(n, (LEFT + GROUPS - 24) * k, mid + Ui.halfCap(count), count)
                    room -= count.measureText(n) + 16 * k
                }
                Marquee.line(c, g?.name ?: Ui.tr("Buscar", "Search"), x, mid + Ui.halfCap(cat), room, cat, k, i == group && side == Side.GROUPS, this)
            }
            c.restore()
        }

        // Search: what's typed, the keys

        private fun drawWords(c: Canvas) {
            val x = LEFT * k
            val base = HEAD * k + Ui.halfCap(big)
            val room = (LiveTheme.right() - LEFT - 180) * k
            val was = big.color
            fill.color = LiveTheme.accent
            if (query.isEmpty()) {
                c.drawRect(x, HEAD * k - 24 * k, x + 4 * k, HEAD * k + 24 * k, fill)
                big.color = LiveTheme.fg2()
                Marquee.line(c, Ui.tr("Nome, número ou o que está passando", "Name, number or what's on"), x + 12 * k, base, room, big, k, true, this)
                big.color = was
                return
            }
            // (The end of it, where it's being typed.)
            var s = query
            while (s.length > 1 && big.measureText(s) > room) s = s.substring(1)
            c.drawText(s, x, base, big)
            val w = big.measureText(s)
            c.drawRect(x + w + 6 * k, HEAD * k - 24 * k, x + w + 10 * k, HEAD * k + 24 * k, fill)
        }

        private fun drawKeys(c: Canvas) {
            val all = keys()
            val wide = all.size - LiveMultiRules.LETTERS
            val kw = (KEYS - 5 * KEY_GAP) / 6
            for (i in all.indices) {
                val last = i >= LiveMultiRules.LETTERS
                val w = if (last) (KEYS - (wide - 1) * KEY_GAP) / wide else kw
                val x = LEFT + (if (last) i - LiveMultiRules.LETTERS else i % 6) * (w + KEY_GAP)
                val y = TOP + (if (last) 6 else i / 6) * (KEY + KEY_GAP)
                r.set(x * k, y * k, (x + w) * k, (y + KEY) * k)
                val on = i == key && side == Side.KEYS
                fill.color = if (on) LiveTheme.tile else LiveTheme.surface
                c.drawRoundRect(r, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), fill)
                val ink = if (on) LiveTheme.ink else LiveTheme.fg()
                when (all[i]) {
                    SPACE -> {
                        fill.color = ink
                        val half = 18 * k
                        val foot = r.centerY() + 8 * k
                        c.drawRect(r.centerX() - half, foot - 3 * k, r.centerX() + half, foot, fill)
                        c.drawRect(r.centerX() - half, foot - 12 * k, r.centerX() - half + 3 * k, foot, fill)
                        c.drawRect(r.centerX() + half - 3 * k, foot - 12 * k, r.centerX() + half, foot, fill)
                    }
                    else -> {
                        val word = all[i].length > 1
                        letter.textSize = (if (word) 23f else if (on) 36f else 30f) * k
                        letter.color = ink
                        Marquee.line(c, keySaid(all[i]), r.centerX(), r.centerY() + Ui.halfCap(letter), r.width() - 20 * k, letter, k, on, this)
                    }
                }
            }
        }

        // The channels

        private fun drawList(c: Canvas) {
            val x0 = left()
            if (list.isEmpty()) {
                sub.color = LiveTheme.fg2()
                val t = if (query.isBlank() && searching()) "" else if (searching()) Ui.tr("Nenhum canal com esse nome.", "No channels match.") else Ui.tr("Nada aqui ainda.", "Nothing here yet.")
                c.drawText(t, x0 * k, (TOP + 40) * k, sub)
                return
            }
            c.save()
            c.clipRect((x0 - 12) * k, (TOP - 12) * k, width.toFloat(), height.toFloat())
            val on = Ui.clamp(onList.value)
            val y0 = TOP - scroll.value
            val right = LiveTheme.right()
            val round = LiveTheme.rowRound(k, 20f)
            val first = Math.floor((scroll.value / ROW).toDouble()).toInt() - 1
            val end = first + ((1080 - TOP) / ROW).toInt() + 3
            for (i in maxOf(0, first)..minOf(end, list.size - 1)) {
                r.set(x0 * k, (y0 + i * ROW) * k, right * k, (y0 + i * ROW + ROW - ROW_GAP) * k)
                fill.color = LiveTheme.surface
                c.drawRoundRect(r, round, round, fill)
                LiveTheme.rim(c, r, round, 1.5f * k)
            }
            if (on > 0f) {
                r.set(x0 * k, (y0 + plate.value * ROW) * k, right * k, (y0 + plate.value * ROW + ROW - ROW_GAP) * k)
                fill.color = Ui.alpha(LiveTheme.tile, on)
                c.drawRoundRect(r, round, round, fill)
            }
            val now = System.currentTimeMillis()
            for (i in maxOf(0, first)..minOf(end, list.size - 1))
                drawRow(c, list[i], x0, y0 + i * ROW, right, Ui.clamp(1 - Math.abs(plate.value - i)) * on, i == at && side == Side.LIST, now)
            c.restore()
            need(first, end)
        }

        private fun drawRow(c: Canvas, ch: Xtream.Channel, x0: Float, y: Float, right: Float, f: Float, reads: Boolean, now: Long) {
            val h = ROW - ROW_GAP
            box.set((x0 + 14) * k, (y + 14) * k, (x0 + 14 + LOGO) * k, (y + h - 14) * k)
            logo(context, c, ch, box, k, f > 0.5f && LiveTheme.plateOnFocus()) { postInvalidate() }
            val x = (x0 + 14 + LOGO + 20) * k
            val x1 = (right - 24) * k
            val fg = LiveTheme.onTile(LiveTheme.fg(), f)
            val quiet = if (f > 0.5f) LiveTheme.inkSoft() else LiveTheme.fg2()
            title.color = fg
            sub.color = quiet
            end.color = quiet
            nameLine(c, ch, x, (y + 42) * k, x1 - x, title, reads, typing.target == 0f)      // (beside the keys the name needs the room)
            val shut = locked(ch)
            val p = if (shut) null else shows[ch.id]?.now
            var room = x1 - x
            val say = if (ch.id in shown) Ui.tr("Na tela", "On screen") else if (p != null) left(p, now) else ""
            if (say.isNotEmpty()) {
                c.drawText(say, x1, (y + 76) * k, end)
                room -= end.measureText(say) + 20 * k
            }
            if (shut) {
                Symbols.draw(context, c, "lock", x + 10 * k, (y + 68) * k, 20 * k, quiet)
                c.drawText(Ui.tr("Bloqueado", "Locked"), x + 28 * k, (y + 76) * k, sub)
            } else if (p != null) {
                Marquee.line(c, p.title, x, (y + 76) * k, room, sub, k, reads, this)
                bar(c, x, (y + 90) * k, x1, 4 * k, p, now, fg)
            }
        }

        private fun left(p: Xtream.Program, now: Long): String = maxOf(1, (p.end - now + 59_999) / 60_000).toString() + Ui.tr(" min restantes", " min left")

        private fun bar(c: Canvas, x: Float, y: Float, x1: Float, h: Float, p: Xtream.Program, now: Long, ink: Int) {
            if (p.end <= p.start) return
            fill.color = Ui.alpha(ink, 0.2f)
            c.drawRoundRect(x, y, x1, y + h, h / 2, h / 2, fill)
            fill.color = Ui.alpha(ink, 0.85f)
            c.drawRoundRect(x, y, x + maxOf(h, (x1 - x) * Ui.clamp((now - p.start).toFloat() / (p.end - p.start))), y + h, h / 2, h / 2, fill)
        }

        /** "302  BBC One" and its country and resolution. */
        private fun nameLine(c: Canvas, ch: Xtream.Channel, x: Float, y: Float, room: Float, p: Paint, reads: Boolean, quality: Boolean = true) {
            LiveCountry.label(p, label)
            val code = if (tags) LiveCountry.of(ch, cats) else ""
            val badge = if (quality) LiveBadge.of(context, ch) else ""
            val words = (if (ch.num > 0) ch.num.toString() + "  " else "") + name(ch)
            var xe = x + Marquee.line(c, words, x, y, room - LiveCountry.tagWidth(code, p, label, k) - LiveBadge.width(badge, p, k), p, k, reads, this)
            if (!code.isNullOrEmpty()) xe = LiveCountry.drawTag(c, code, xe + 12 * k, y, p, label, k)
            LiveBadge.drawInline(c, badge, xe + 12 * k, y, p, k)
        }

        // What's on the selected one, under the boxes

        private fun drawDetails(c: Canvas) {
            val ch = selected() ?: return
            val x = LiveTheme.edge() * k
            val w = SMALL_W * k
            var y = below + 44
            title.color = LiveTheme.fg2()
            nameLine(c, ch, x, y * k, w, title, true)
            if (locked(ch)) {
                sub.color = LiveTheme.fg()
                Marquee.line(c, askPin(), x, (y + 48) * k, w, sub, k, true, this)
                return
            }
            val s = shows[ch.id] ?: return
            val p = s.now
            val now = System.currentTimeMillis()
            if (p != null) {
                y += 58
                big.color = LiveTheme.fg()
                Marquee.line(c, p.title, x, y * k, w, big, k, true, this)
                y += 28
                bar(c, x, y * k, x + w, 6 * k, p, now, LiveTheme.fg())
                y += 42
                sub.color = LiveTheme.fg2()
                end.color = LiveTheme.fg2()
                c.drawText(Ui.time(p.start) + " – " + Ui.time(p.end), x, y * k, sub)
                c.drawText(left(p, now), x + w, y * k, end)
                if (p.about.isNotBlank()) {
                    y += 24
                    // As many lines as there's room for, over what's next.
                    val lines = ((NEXT - 44 - y) / 34).toInt().coerceIn(0, 5)
                    if (lines > 0) {
                        val l = about(p.about, lines, Math.round(w))
                        c.save()
                        c.translate(x, y * k)
                        l.draw(c)
                        c.restore()
                    }
                }
            }
            val n = s.next ?: return
            sub.color = LiveTheme.fg2()
            Marquee.line(c, Ui.tr("A seguir", "Up next") + "  ·  " + Ui.time(n.start) + "  ·  " + n.title, x, NEXT * k, w, sub, k, true, this)
        }

        private fun about(t: String, lines: Int, w: Int): StaticLayout {
            val had = storyIs
            if (had != null && storyFor == "$lines $t") return had
            storyFor = "$lines $t"
            return StaticLayout.Builder.obtain(t, 0, t.length, story, w).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.12f).setIncludePad(false).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build().also { storyIs = it }
        }
    }

    companion object {
        private const val HOUR = 3600_000L
        private const val LATIN = "abcdefghijklmnopqrstuvwxyz1234567890"
        private const val CYRILLIC = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя-.'"
        private const val SPACE = "space"
        private const val DELETE = "delete"
        private const val CLEAR = "clear"
        private const val ALPHABET = "alphabet"

        /** In px of 1920: the headings' middle, where both columns start and end, how wide the boxes stand and how tall at most. */
        private const val HEAD = 92f
        const val TOP = 164f
        private const val BOTTOM = 1050f
        const val SMALL_W = 660f
        const val SMALL_H = 384f
        /** The categories, the keys instead of them, then the channels. */
        private const val LEFT = 800f
        private const val GROUPS = 320f
        private const val KEYS = 450f
        private const val SPACE_BETWEEN = 28f
        private const val GROUP = 70f
        private const val ROW = 116f
        private const val ROW_GAP = 10f
        private const val ROWS = 7
        private const val LOGO = 130f
        private const val KEY = 76f
        private const val KEY_GAP = 10f
        private const val NEXT = 1010f

        private val PEN = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val AT = RectF()

        /** `ch`'s logo fit in `box`; `plate`: on a light focus, a dark tile under a light one. Without one, its first letters. The screen's thread only. */
        fun logo(context: Context, c: Canvas, ch: Xtream.Channel, box: RectF, k: Float, plate: Boolean, came: Runnable) {
            var b: Bitmap? = LiveLogos.get(context, ch.logo, came)
            if (b == null && LiveLogos.failed(ch.logo) && !ch.providerLogo.isNullOrEmpty() && ch.providerLogo != ch.logo) b = LiveLogos.get(context, ch.providerLogo, came)
            val round = 12 * k * LiveTheme.round
            val dark = b != null && LiveLogos.isDark(b)
            if (b == null || plate && !dark) {
                PEN.color = if (plate) 0xFF2C2C2E.toInt() else LiveTheme.card
                c.drawRoundRect(box, round, round, PEN)
            } else if (dark != LiveTheme.lightPage() && !plate) {      // a dark logo on a dark page, a light one on the light page
                PEN.color = if (dark) 0xE6E8E8ED.toInt() else 0xFF2C2C2E.toInt()
                c.drawRoundRect(box, round, round, PEN)
            }
            if (b != null) {
                val pad = box.height() * 0.1f
                val s = minOf((box.width() - 2 * pad) / b.width, (box.height() - 2 * pad) / b.height)
                AT.set(box.centerX() - b.width * s / 2, box.centerY() - b.height * s / 2, box.centerX() + b.width * s / 2, box.centerY() + b.height * s / 2)
                PEN.color = -1
                c.drawBitmap(b, null, AT, PEN)
                return
            }
            val t = LiveView.initials(ch.name)
            PEN.typeface = Ui.semibold
            PEN.textSize = box.height() * 0.4f
            PEN.color = if (plate) 0xFFF5F5F7.toInt() else LiveTheme.fg2()
            c.drawText(t, box.centerX() - PEN.measureText(t) / 2, box.centerY() + Ui.halfCap(PEN), PEN)
        }
    }
}
