package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.util.Locale
import java.util.regex.Matcher
import java.util.regex.Pattern
import kotlin.math.max

/**
 * A program's episode, read from the guide's episode line ("S05 E08 Terror Tales of the Park III", "S5E8 - …",
 * "Season 5 Episode 8: …", "5x08 …", "Ep. 12 …"): its season and number, shown as a small glass chip ("S5 · E8"),
 * then the episode's own title. A line without numbers is the title alone.
 */
internal class LiveEpisode private constructor(
    /** -1 when the line doesn't say. */
    @JvmField val season: Int,
    @JvmField val episode: Int,
    /** The episode's own title, "" when the line is only its numbers. */
    @JvmField val title: String,
) {
    /** The chip's words: "S5 · E8", "E12", "" without numbers. */
    fun label(): String {
        if (episode < 0) return ""
        return if (season >= 0) String.format(Locale.ROOT, "S%d · E%d", season, episode) else String.format(Locale.ROOT, "E%d", episode)
    }

    companion object {
        private val NUMBERED = Pattern.compile(
            "(?iu)^\\s*(?:(?:s|season|t|temporada|staffel)\\s*\\.?\\s*(\\d{1,4})\\s*[,.:/\\-–]?\\s*)?" +
                "(?:e|ep|episode|episódio|episodio|folge)\\s*\\.?\\s*(\\d{1,5})(?!\\d)")
        private val CROSS = Pattern.compile("^\\s*(\\d{1,2})x(\\d{1,3})(?!\\d)")
        private val LEAD = Pattern.compile("^[\\s:·|,.\\-–—]+")

        /** The episode in `line` (a program's sub), null when there's none. */
        @JvmStatic
        fun of(line: String?): LiveEpisode? {
            if (line == null || line.jtrim().isEmpty()) return null
            val l = line.jtrim()
            var m: Matcher = NUMBERED.matcher(l)
            var season = -1
            var episode = -1
            var end = 0
            if (m.find()) {
                if (m.group(1) != null) season = Integer.parseInt(m.group(1)!!)
                episode = Integer.parseInt(m.group(2)!!)
                end = m.end()
            } else {
                m = CROSS.matcher(l)
                if (m.find()) {
                    season = Integer.parseInt(m.group(1)!!)
                    episode = Integer.parseInt(m.group(2)!!)
                    end = m.end()
                }
            }
            val title = LEAD.matcher(l.substring(end)).replaceFirst("").jtrim()
            if (episode < 0 && title.isEmpty()) return null
            return LiveEpisode(season, episode, title)
        }

        private val NONE = LiveEpisode(-1, -1, "")
        private val SEEN = HashMap<String, LiveEpisode>()

        /** As `of`, remembered: the guide draws every cell's line each frame (drawing, on the main thread). */
        @JvmStatic
        fun cached(line: String?): LiveEpisode? {
            if (line == null || line.isEmpty()) return null
            var e = SEEN[line]
            if (e == null) {
                if (SEEN.size > 2000) SEEN.clear()
                e = of(line)
                SEEN[line] = e ?: NONE
            }
            return if (e === NONE) null else e
        }

        private val NUMBERED_BY_TMDB = HashMap<String, LiveEpisode>()
        /** Lines TMDB couldn't number, and what it knew then (asked again only once it knows more, or to ask). */
        private val UNNUMBERED = HashMap<String, Int>()

        /**
         * Program `p`'s episode: as its line says, with TMDB's season and number when the line is only a title (LiveTmdbEpisodes;
         * asked in the background with `ask`, the shows on screen in focus: `found` runs when the answer comes; without, only
         * what's known, as the guide's cells do every frame). Null without an episode line. Drawing, on the main thread.
         */
        @JvmStatic
        fun of(c: Context, p: Xtream.Program?, ask: Boolean, found: Runnable?): LiveEpisode? {
            if (p == null) return null
            val e = cached(p.sub)
            if (e == null || e.episode >= 0 || e.title.isEmpty()) return e
            val key = p.title + "\n" + p.sub
            var known = NUMBERED_BY_TMDB[key]
            if (known != null) return known
            val stamp = LiveTmdb.changes() * 31 + LiveTmdbEpisodes.changes()
            val missed = UNNUMBERED[key]
            if (!ask && missed != null && missed == stamp) return e
            val se = LiveTmdbEpisodes.find(c, p.title, e.title, ask, found)
            if (se == null) {
                if (UNNUMBERED.size > 2000) UNNUMBERED.clear()
                UNNUMBERED[key] = stamp
                return e
            }
            if (NUMBERED_BY_TMDB.size > 2000) NUMBERED_BY_TMDB.clear()
            known = LiveEpisode(se[0], se[1], e.title)
            NUMBERED_BY_TMDB[key] = known
            return known
        }

        /** `about` without its first line when that line is the episode's (the full guide puts it there too). */
        @JvmStatic
        fun aboutWithout(about: String?, line: String?): String {
            if (about == null) return ""
            if (line == null || line.isEmpty() || !about.startsWith(line)) return about
            val rest = about.substring(line.length)
            if (!rest.isEmpty() && rest[0] != '\n') return about
            return rest.jtrim()
        }

        /** The chip's pens, made as they're first needed (the reading is checked in tests, without Android). */
        private var chipText: Paint? = null
        private var chip: Paint? = null
        private var box: RectF? = null

        /**
         * The chip and the title on the line at `baseline` from `x`, within `room` (the title cut short, never the chip),
         * in `text`'s size and color (on a light focus, the chip goes dark as the lettering does). Returns where it ends.
         */
        @JvmStatic
        fun draw(c: Canvas, e: LiveEpisode, x: Float, baseline: Float, text: Paint, room: Float, k: Float): Float {
            var end = x
            val label = e.label()
            if (!label.isEmpty()) {
                val w = chipWidth(label, text, k)
                if (w > room) return x
                end = drawChip(c, label, x, baseline, text, k) + (if (e.title.isEmpty()) 0f else 12 * k)
            }
            if (!e.title.isEmpty()) {
                val left = room - (end - x)
                if (left < 20 * k) return end
                val t = ellipsize(e.title, text, left)
                c.drawText(t, end, baseline, text)
                end += text.measureText(t)
            }
            return end
        }

        /** How wide the chip of `label` is beside text in `text`. */
        @JvmStatic
        fun chipWidth(label: String, text: Paint, k: Float): Float {
            pens(text)
            val h = chipHeight(text, k)
            return chipText!!.measureText(label) + h * 0.9f
        }

        /** The chip alone (its season and number) on the line at `baseline` from `x`; returns where it ends. */
        @JvmStatic
        fun drawChip(c: Canvas, label: String, x: Float, baseline: Float, text: Paint, k: Float): Float {
            pens(text)
            val chipText = chipText!!
            val chip = chip!!
            val box = box!!
            val color = text.color
            val onLight = (((color shr 16) and 255) * 3 + ((color shr 8) and 255) * 6 + (color and 255)) / 10 < 128
            chipText.color = if (onLight) color or 0xFF000000.toInt() else 0xF2FFFFFF.toInt()
            val h = chipHeight(text, k)
            val tw = chipText.measureText(label)
            val w = tw + h * 0.9f
            val mid = baseline - Ui.halfCap(text)
            box.set(x, mid - h / 2, x + w, mid + h / 2)
            chip.color = if (onLight) 0x24000000 else 0x2EFFFFFF
            c.drawRoundRect(box, h * 0.32f, h * 0.32f, chip)
            c.drawText(label, x + (w - tw) / 2, mid + Ui.halfCap(chipText), chipText)
            return x + w
        }

        private fun chipHeight(text: Paint, k: Float): Float = max(text.textSize * 1.05f, 18 * k)

        /** The chip's lettering for text in `text`: smaller, semibold, spaced. */
        private fun pens(text: Paint) {
            if (chip == null) {
                chipText = Paint(Paint.ANTI_ALIAS_FLAG)
                chip = Paint(Paint.ANTI_ALIAS_FLAG)
                box = RectF()
            }
            val chipText = chipText!!
            chipText.typeface = Ui.semibold
            chipText.textSize = text.textSize * 0.74f
            chipText.letterSpacing = 0.06f
        }

        private fun ellipsize(s: String, p: Paint, room: Float): String {
            if (p.measureText(s) <= room) return s
            val n = p.breakText(s, true, max(0f, room - p.measureText("…")), null)
            return if (n <= 0) "" else s.substring(0, n).jtrim() + "…"
        }
    }
}
