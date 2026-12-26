package com.glasslauncher.tv.live

import java.util.Calendar
import java.util.TimeZone
import java.util.regex.Matcher
import java.util.regex.Pattern
import kotlin.math.max

/**
 * Voice beyond a channel's name (Live TV › Settings › Channels and categories › Voice commands): "Put the Arsenal game
 * on", "What's on tonight?", "Record this series", "Remind me about the Leeds game", in Live TV's languages. What was
 * said is read here (pure); LiveView finds the game in the guide and does it. Anything else stays a channel or a search.
 */
internal object LiveVoiceCommand {
    const val GAME = 1
    const val REMIND_GAME = 2
    const val RECORD_GAME = 3
    const val TONIGHT = 4
    const val TOMORROW = 5
    const val NOW = 6
    const val RECORD_THIS = 7
    const val RECORD_SERIES = 8

    class Command(
        @JvmField val kind: Int,
        /** For a game: the team said (folded), and the other one when both were ("" for none). */
        @JvmField val team: String,
        @JvmField val other: String,
    )

    private fun p(regex: String): Pattern = Pattern.compile(regex)

    // MARK: - What's on

    private const val ASK = "^(what s|whats|what is|is there anything|anything|o que|que|was|qu est ce|cosa|что)\\b.*"
    private val TONIGHT_P = p(ASK + "\\b(tonight|hoje a noite|hoje de noite|esta noche|heute abend|ce soir|stasera|сегодня вечером)\\b.*")
    private val TOMORROW_P = p(ASK + "\\b(tomorrow night|tomorrow evening|amanha a noite|manana por la noche|morgen abend|demain soir|domani sera|завтра вечером)\\b.*")
    private val NOW_P = p(ASK + "\\b(on now|on right now|right now|passando agora|agora|ahora|gerade|jetzt|maintenant|ora|adesso|сейчас)\\b.*")

    // MARK: - Recording

    private val SERIES = arrayOf(
        p("^(please )?record (this |the )?(whole )?(series|show s series)$"),
        p("^(please )?record (every|all|all the) episodes?$"),
        p("^(gravar|grava|grave) (esta|essa|a) serie$"),
        p("^(grabar|graba|graba me) (esta|la) serie$"),
        p("^(nimm )?(die|diese) serie auf(nehmen)?$"), p("^serie aufnehmen$"),
        p("^(enregistrer|enregistre) (cette|la) serie$"),
        p("^(registra|registrare) (questa|la) serie$"),
        p("^(запиши|записать|записывай) (этот |весь )?сериал$"))
    private val THIS = arrayOf(
        p("^(please )?(record|start recording)( this| it| this show| this programme| this program| now)?$"),
        p("^(gravar|grava|grave) (isso|isto|este programa|agora)$"),
        p("^(grabar|graba) (esto|este programa)$"),
        p("^nimm (das|es|diese sendung) auf$"),
        p("^(enregistrer|enregistre) (ca|cela|ce programme)$"),
        p("^(registra|registrare) (questo|questo programma)$"),
        p("^(запиши|записать) (это|эту передачу)$"))

    // MARK: - Games

    private val REMIND = p("^(remind me (about|of|when)|lembre me (do|da|dos|das|de)|lembrar (do|da|de)|recuerdame (el|del|de)?|erinnere mich an|rappelle moi|ricordami) (.+)$")
    private val RECORD = p("^(record|gravar|grava|grabar|graba|nimm|enregistre|enregistrer|registra|registrare|запиши|записать) (.+)$")
    /** Words before a game that mean "put it on", longest first. */
    private val LEAD = arrayOf("can you put on", "can you put", "i want to watch", "lets watch", "let s watch", "show me",
        "put on", "turn on", "switch to", "change to", "go to", "tune to", "put", "watch", "play", "coloca", "colocar",
        "bota", "assistir", "passa", "pon", "poner", "mira", "ver", "zeig mir", "zeige", "zeig", "schalte auf", "mets",
        "regarder", "montre", "metti", "guarda", "включи", "покажи")
    private val GAME_WORD = p("^(.+) (game|match|fight|race|fixture|matchup)$")
    private val GAME_FIRST = arrayOf(
        p("^(o )?jogo (do|da|dos|das|de) (.+)$"), p("^(el )?partido (del|de la|de) (.+)$"),
        p("^(das )?spiel (von|vom|der|des) (.+)$"), p("^(le )?match (de la|du|des|de) (.+)$"),
        p("^(la )?partita (del|della|dell|dello|di) (.+)$"), p("^матч (.+)$"))
    private val VERSUS = p("^(.+?) (v|vs|versus|against|x|contra|gegen|contre|contro|против) (.+)$")
    private val TRAIL = arrayOf(" on", " now", " today", " tonight", " live", " please", " for me", " again")

    /** What was said, as a command; null when it's none (a channel's name, a search). Pure. */
    @JvmStatic
    fun parse(said: String?): Command? {
        val f = Xtream.fold(said)
        if (f.isEmpty()) return null
        if (TOMORROW_P.matcher(f).matches()) return Command(TOMORROW, "", "")
        if (TONIGHT_P.matcher(f).matches()) return Command(TONIGHT, "", "")
        if (NOW_P.matcher(f).matches()) return Command(NOW, "", "")
        for (s in SERIES) if (s.matcher(f).matches()) return Command(RECORD_SERIES, "", "")
        for (s in THIS) if (s.matcher(f).matches()) return Command(RECORD_THIS, "", "")
        var m: Matcher = REMIND.matcher(f)
        if (m.matches()) return game(REMIND_GAME, m.group(m.groupCount())!!, true)
        m = RECORD.matcher(f)
        if (m.matches()) return game(RECORD_GAME, m.group(2)!!, true)
        for (lead in LEAD) {
            if (f.startsWith("$lead ")) return game(GAME, f.substring(lead.length + 1), true)
        }
        return game(GAME, f, false)
    }

    /** `rest` as a game of `kind`: "the Arsenal game", "Leeds v Spurs" (said after a word like "watch": `led`). */
    private fun game(kind: Int, rest: String, led: Boolean): Command? {
        val r = tidy(rest)
        var m: Matcher
        var named = false
        var teams: String? = null
        m = GAME_WORD.matcher(r)
        if (m.matches()) {
            teams = tidy(m.group(1)!!)
            named = true
        } else {
            for (g in GAME_FIRST) {
                m = g.matcher(r)
                if (m.matches()) {
                    teams = tidy(m.group(m.groupCount())!!)
                    named = true
                    break
                }
            }
        }
        if (teams == null) teams = r
        var team: String = teams
        var other = ""
        m = VERSUS.matcher(teams)
        if (m.matches()) {
            team = tidy(m.group(1)!!)
            other = tidy(m.group(3)!!)
        } else if (!named) {
            return null        // neither "game" nor "v": a channel or a show
        }
        if (!named && !led) return null
        if (team.isEmpty() || STOP.contains(team)) return null
        return Command(kind, team, other)
    }

    private val STOP: Set<String> = HashSet(listOf("the", "this", "that", "a", "it", "o", "el", "das", "le", "la"))

    private fun tidy(s: String): String {
        var t = s.jtrim()
        var again = true
        while (again) {
            again = false
            for (tr in TRAIL) {
                if (t.endsWith(tr) && t.length > tr.length) {
                    t = t.substring(0, t.length - tr.length).jtrim()
                    again = true
                }
            }
            for (lead in arrayOf("on ", "the ", "o ", "a ", "el ", "la ", "le ", "das ")) {
                if (t.startsWith(lead) && t.length > lead.length) {
                    t = t.substring(lead.length).jtrim()
                    again = true
                }
            }
        }
        return t
    }

    // MARK: - When

    /** The times {from, to} a "what's on" asks about: tonight 7 to 11 pm (what's left of it once begun), now. Pure. */
    @JvmStatic
    fun window(kind: Int, now: Long, tz: TimeZone): LongArray {
        if (kind == NOW) return longArrayOf(now, now + 1)
        val c = Calendar.getInstance(tz)
        c.timeInMillis = now
        val hour = c.get(Calendar.HOUR_OF_DAY)
        if (kind == TONIGHT && hour < 5) return longArrayOf(now, now + 3 * 3600_000L)     // after midnight: still tonight
        if (kind == TOMORROW) c.add(Calendar.DAY_OF_MONTH, 1)
        val from = at(c, 19)
        val to = at(c, 23)
        if (kind == TONIGHT && now >= to) {
            val n = Calendar.getInstance(tz)
            n.timeInMillis = now
            n.add(Calendar.DAY_OF_MONTH, 1)
            return longArrayOf(now, at(n, 2))
        }
        return longArrayOf(if (kind == TONIGHT) max(now, from) else from, to)
    }

    private fun at(day: Calendar, hour: Int): Long {
        val c = day.clone() as Calendar
        c.set(Calendar.HOUR_OF_DAY, hour)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    // MARK: - Which airing

    /** An airing of the game asked for: its title, times, and how good its channel is (favorite, country…). */
    class Candidate(@JvmField val title: String?, @JvmField val start: Long, @JvmField val end: Long, @JvmField val score: Int)

    private val MATCHY = p(".*\\b(v|vs|x|at|versus)\\b.*|.*@.*")

    /** Whether a title reads as a match ("Arsenal v Chelsea") rather than a show about a team. */
    @JvmStatic
    fun matchy(title: String?): Boolean =
        MATCHY.matcher(if (Xtream.fold(title).isEmpty()) "" else " " + Xtream.fold(title) + " ").matches() || title!!.contains("@")

    /**
     * The airing to use (its index; -1 for none not over): a classic or a replay last, one on now first, a match before a show about the team, then
     * the better channel; none on, the soonest. Pure.
     */
    @JvmStatic
    fun pick(list: List<Candidate>, now: Long): Int {
        var best = -1
        for (i in list.indices) {
            val c = list[i]
            if (c.end <= now) continue
            if (best < 0 || better(c, list[best], now)) best = i
        }
        return best
    }

    /** Longer than this, an airing is a block of several matches (or a whole day of a sport), not the game. */
    const val BLOCK_MS = 4 * 3600_000L

    /** A block: hours long, or several matches in one title ("Leeds v Spurs / Arsenal v Hull"). */
    @JvmStatic
    fun block(c: Candidate): Boolean = c.end - c.start > BLOCK_MS || c.title!!.contains(" / ") || c.title.contains(" | ")

    private val NOTICE = p("^(next game|next match|upcoming|coming up|no event|no events|off air|channel off air|event starts|starts at)\\b.*")

    /** A notice in a game's place ("Next Game: Hull City @ Arsenal on 2026-11-07", "NO EVENT"), not a broadcast. */
    @JvmStatic
    fun notice(c: Candidate): Boolean = NOTICE.matcher(Xtream.fold(c.title)).matches()

    private val OLD = p(".*\\b(classics?|replays?|rerun|rewind|highlights?|flashback|encore|best of|greatest)\\b.*")
    private val YEAR = Pattern.compile("\\b(19\\d\\d|20\\d\\d)\\b")

    /** A game from before ("LaLiga Classic : Real Madrid vs Barcelona - 2014/15", highlights, a replay): not the one asked for. */
    @JvmStatic
    fun old(c: Candidate, now: Long): Boolean {
        if (OLD.matcher(Xtream.fold(c.title)).matches()) return true
        val m = YEAR.matcher(c.title!!)
        val year = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)
        var newest = 0
        while (m.find()) newest = max(newest, m.group(1)!!.toInt())
        return newest in 1900 until year - 1       // last year's: a season still going ("2025/26")
    }

    private fun better(a: Candidate, b: Candidate, now: Long): Boolean {
        val aNotice = notice(a)
        val bNotice = notice(b)
        if (aNotice != bNotice) return !aNotice
        val aBlock = block(a)
        val bBlock = block(b)
        if (aBlock != bBlock) return !aBlock       // the team's own airing, even later, before a block
        val aOld = old(a, now)
        if (aOld != old(b, now)) return !aOld       // a game to come before one from years ago that's on now
        val aOn = a.start <= now
        val bOn = b.start <= now
        if (aOn != bOn) return aOn
        val am = matchy(a.title)
        val bm = matchy(b.title)
        if (!aOn && a.start != b.start) return a.start < b.start
        if (am != bm) return am
        if (a.score != b.score) return a.score > b.score
        return a.start < b.start
    }
}
