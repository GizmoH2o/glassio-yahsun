package com.glasslauncher.tv.live

import android.content.Context
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * A team's other names in the guide: "Manchester United" is "Man Utd" on some channels. The names here, and those added
 * by hand on the team's page (Also called). A known team's names are whole phrases, so following Manchester United
 * doesn't catch "Manchester City v West Ham United"; anything else followed keeps matching by its words.
 */
internal object LiveNames {
    /**
     * One team per line, folded, its main name first. "name~a,b": a name other teams or sports share, so following
     * those words alone stays as typed (Spurs may be San Antonio), and a title with phrase a or b isn't this team.
     */
    private val TEAMS = arrayOf(

            // England
            "manchester united|manchester utd|man united|man utd|man u|mufc",
            "manchester city|man city|mcfc",
            "tottenham hotspur|tottenham|thfc|spurs~san antonio,sa spurs",
            "newcastle united|newcastle utd|newcastle~newcastle jets,newcastle knights,newcastle falcons,newcastle thunder",
            "west ham united|west ham utd|west ham",
            "wolverhampton wanderers|wolverhampton|wolves~warrington,minnesota",
            "leeds united|leeds utd|leeds~leeds rhinos",
            "brighton and hove albion|brighton hove albion|brighton and hove|brighton",
            "nottingham forest|nottm forest|nott m forest|notts forest",
            "sheffield united|sheffield utd|sheff utd|sheff united",
            "sheffield wednesday|sheffield wed|sheff wed|sheff wednesday",
            "west bromwich albion|west bromwich|west brom|wba",
            "leicester city|leicester~leicester tigers,leicester riders",
            "bournemouth|afc bournemouth",
            "crystal palace|c palace",
            "aston villa|a villa",
            "ipswich town|ipswich",
            "norwich city|norwich",
            "stoke city|stoke",
            "swansea city|swansea",
            "queens park rangers|qpr",
            // Scotland
            "glasgow rangers|rangers~new york,ny rangers,texas,queens park,qpr,tranmere",
            "glasgow celtic|celtic",
            // Spain
            "barcelona|fc barcelona|barca",
            "real madrid|r madrid",
            "atletico madrid|atletico de madrid|atl madrid|atleti" +
                    "|atletico~atletico mineiro,atletico nacional,atletico paranaense,atletico san luis,atletico tucuman,atletico goianiense",
            "athletic bilbao|athletic club|bilbao",
            "real sociedad|sociedad",
            "real betis|betis",
            // Germany
            "bayern munich|bayern munchen|bayern muenchen|fc bayern|bayern",
            "borussia dortmund|dortmund|bvb",
            "borussia monchengladbach|borussia moenchengladbach|monchengladbach|moenchengladbach|gladbach|b monchengladbach",
            "bayer leverkusen|bayer 04 leverkusen|leverkusen",
            "rb leipzig|leipzig|rb lipsia|lipsia",
            "eintracht frankfurt|e frankfurt|frankfurt",
            // France
            "paris saint germain|paris st germain|paris sg|psg",
            "olympique marseille|marseille",
            "olympique lyonnais|olympique lyon|lyon",
            "as monaco|monaco~grand prix,formula,f1,gp,e prix",
            // Italy
            "inter milan|internazionale|fc internazionale|inter~inter miami,inter turku,inter baku",
            "ac milan|milan~inter milan",
            "juventus|juve",
            "as roma|roma",
            "ss lazio|lazio",
            "ssc napoli|napoli",
            "acf fiorentina|fiorentina",
            // Portugal, the Netherlands
            "fc porto|porto~",
            "sl benfica|benfica",
            "sporting cp|sporting lisbon|sporting lisbona|sporting lissabon|sporting clube de portugal" +
                    "|sporting~sporting kansas city,sporting kc,sporting gijon,sporting cristal,sporting charleroi",
            "afc ajax|ajax",
            "psv eindhoven|psv",
            // The NBA and the NFL
            "atlanta hawks|hawks~",
            "boston celtics|celtics",
            "brooklyn nets|nets~",
            "charlotte hornets|hornets~watford",
            "chicago bulls|bulls~bradford bulls,bradford",
            "cleveland cavaliers|cavaliers~|cavs",
            "dallas mavericks|mavericks~|mavs",
            "denver nuggets|nuggets",
            "detroit pistons|pistons",
            "golden state warriors|warriors~wigan,warrington,glasgow,worcester",
            "houston rockets|rockets~",
            "indiana pacers|pacers",
            "los angeles clippers|la clippers|clippers",
            "los angeles lakers|la lakers|lakers",
            "memphis grizzlies|grizzlies",
            "milwaukee bucks|bucks~",
            "minnesota timberwolves|timberwolves",
            "new orleans pelicans|pelicans",
            "new york knicks|ny knicks|knicks",
            "oklahoma city thunder|okc thunder|okc",
            "philadelphia 76ers|76ers|sixers",
            "phoenix suns|suns~gold coast",
            "portland trail blazers|trail blazers|blazers",
            "sacramento kings|kings~los angeles kings,la kings",
            "san antonio spurs|sa spurs",
            "toronto raptors|raptors~",
            "washington wizards|wizards~",
            "miami heat|mia heat",
            "orlando magic|orl magic",
            "utah jazz|uta jazz",
            "arizona cardinals|cardinals~st louis",
            "atlanta falcons|falcons~newcastle falcons",
            "baltimore ravens|ravens~",
            "buffalo bills|bills~",
            "carolina panthers|panthers~florida,penrith",
            "chicago bears|bears~birmingham,boston",
            "cincinnati bengals|bengals",
            "cleveland browns|browns~",
            "dallas cowboys|cowboys~",
            "denver broncos|broncos~brisbane",
            "detroit lions|lions~british,irish,brisbane",
            "green bay packers|packers",
            "houston texans|texans",
            "indianapolis colts|colts~",
            "jacksonville jaguars|jaguars~",
            "kansas city chiefs|chiefs~exeter,gold coast",
            "las vegas raiders|raiders~canberra",
            "los angeles chargers|la chargers|chargers",
            "los angeles rams|la rams|rams~parramatta,leeds",
            "miami dolphins|dolphins~",
            "minnesota vikings|vikings~widnes",
            "new england patriots|patriots~",
            "new orleans saints|saints~st helens,northampton,southampton",
            "new york giants|ny giants|giants~san francisco,huddersfield",
            "new york jets|ny jets|jets~winnipeg,newcastle",
            "philadelphia eagles|eagles~crystal palace,sydney",
            "pittsburgh steelers|steelers",
            "san francisco 49ers|49ers|niners",
            "seattle seahawks|seahawks",
            "tampa bay buccaneers|buccaneers~|bucs",
            "tennessee titans|titans~",
            "washington commanders|commanders",
            // MLS
            "inter miami|inter miami cf",
            "la galaxy|los angeles galaxy",
            "lafc|los angeles fc",
            "new york city fc|nycfc"
    )

    // Left out of a name when looking it up: "FC Barcelona" and "Manchester United FC" are known teams.
    private val CLUB_WORDS: Set<String> = HashSet(listOf("fc", "afc", "cf", "sc", "the"))

    private val MAIN: MutableMap<String, String> = HashMap()        // any name → the team's main name
    private val NAMES: MutableMap<String, List<String>> = HashMap() // main name → all its names
    private val NOT: MutableMap<String, Array<String>> = HashMap()       // a shared name → the titles it isn't in
    private val REPEATED: MutableList<String> = ArrayList()

    init {
        for (line in TEAMS) {
            val parts = line.jsplit("\\|")
            val main = parts[0]
            val names = ArrayList<String>()
            for (part in parts) {
                val tilde = part.indexOf('~')
                val name = if (tilde < 0) part else part.substring(0, tilde)
                if (tilde >= 0) NOT[name] = part.substring(tilde + 1).jsplit(",")
                if (MAIN.put(name, main) != null) REPEATED.add(name)
                names.add(name)
            }
            NAMES[main] = Collections.unmodifiableList(names)
        }
    }

    /** Names in the table twice (a test keeps this empty). */
    @JvmStatic
    fun repeated(): List<String> {
        return REPEATED
    }

    // MARK: - One followed name's names

    /** What's looked for when `term` is followed. */
    class Names internal constructor(private val term: String, mine: Collection<String>) {
        private val known: Boolean
        private val phrases: MutableList<String> = ArrayList()

        init {
            val main = known(term)
            known = main != null
            if (known) {
                phrases.addAll(NAMES[main]!!)
                if (!phrases.contains(term)) phrases.add(term)
            }
            for (name in mine) if (!phrases.contains(name) && name != term) phrases.add(name)
        }

        /** Whether a title (folded) is about it. */
        fun `in`(title: String): Boolean {
            if (!known && LiveFollow.matches(term, title)) return true
            val t = " $title "
            for (p in phrases) if (t.contains(" $p ") && !blocked(p, t)) return true
            return false
        }

        /** Whether a team on a scoreboard is this one: `name`, one of its names, of the team called `full` (both folded). */
        fun isTeam(name: String, full: String): Boolean {
            val n = " $name "
            if (!known) {
                val t = " $term "
                if (name == term || t.contains(n) || n.contains(t)) return true
            }
            val f = " $full "
            for (p in phrases) if (n.contains(" $p ") && !blocked(p, f)) return true
            return false
        }

        /** Whether it's a team of the table (else a followed term by its words). */
        fun isKnown(): Boolean {
            return known
        }

        /** What to ask the guide: each name as one phrase; a term of no known team by its words. */
        fun search(): List<Array<String>> {
            val out = ArrayList<Array<String>>()
            if (!known && !term.isEmpty()) out.add(term.jsplit(" "))
            // A name with another inside it ("man utd" has "man u") would find nothing more.
            for (p in phrases) {
                var covered = false
                for (q in phrases) covered = covered or (q != p && p.contains(q))
                if (!covered) out.add(arrayOf(p))
            }
            return out
        }
    }

    private fun blocked(phrase: String, paddedTitle: String): Boolean {
        val not = NOT[phrase] ?: return false
        for (b in not) if (!b.isEmpty() && paddedTitle.contains(" $b ")) return true
        return false
    }

    @JvmStatic
    fun of(term: String, mine: Collection<String>): Names {
        return Names(term, mine)
    }

    /** `term` (folded) with the names added to it by hand. */
    @JvmStatic
    fun of(c: Context, term: String?): Names {
        refresh(c)
        var n = CACHE[term!!]
        if (n == null) {
            val mine = byHand[term]
            n = Names(term, mine ?: Collections.emptyList())
            CACHE[term] = n
        }
        return n
    }

    /** The guide's airings of `names` between the times. Background thread. */
    @JvmStatic
    fun find(c: Context, names: Names, from: Long, to: Long, limit: Int): MutableList<XmltvStore.Found> {
        val out = ArrayList<XmltvStore.Found>()
        for (f in XmltvStore.findAny(c, names.search(), from, to, limit)) {
            if (names.`in`(Xtream.fold(f.title))) out.add(f)
        }
        return out
    }

    // MARK: - One team, whatever it's called

    /** The team a followed name is, by its main name, else null. A name other teams share is none. */
    @JvmStatic
    fun known(term: String): String? {
        val main = if (NOT.containsKey(term)) null else MAIN[term]
        if (main != null) return main
        val bare = withoutClubWords(term)
        return if (NOT.containsKey(bare)) null else MAIN[bare]
    }

    private fun withoutClubWords(term: String): String {
        val b = StringBuilder()
        for (w in term.jsplit(" ")) {
            if (w.isEmpty() || CLUB_WORDS.contains(w)) continue
            if (b.length > 0) b.append(' ')
            b.append(w)
        }
        return b.toString()
    }

    /** One key per team: following "Man Utd" and "Manchester United" is following one team. */
    @JvmStatic
    fun key(term: String?): String {
        val folded = Xtream.fold(term)
        val main = known(folded)
        return main ?: folded
    }

    /** One side of a match (folded, without club words) by its team's main name: both listings of a match are one. */
    @JvmStatic
    fun side(name: String): String {
        var main = MAIN[name]
        if (main != null) return main
        main = sides[name]
        return main ?: name
    }

    // MARK: - Spoiler-free

    /** Whether a title (folded) is about a team kept spoiler-free. */
    @JvmStatic
    fun spoiled(c: Context, title: String?): Boolean {
        val teams = LiveOptions.spoilerFree(c)
        if (teams.isEmpty() || title == null) return false
        val folded = Xtream.fold(title)
        for (team in teams) if (of(c, team).`in`(folded)) return true
        return false
    }

    /** A show's description, unless it's about a team kept spoiler-free: descriptions often give the result. */
    @JvmStatic
    fun about(c: Context, title: String?, about: String?): String? {
        return if (about == null || about.isEmpty() || !spoiled(c, title)) about else ""
    }

    private val RESULT = Pattern.compile("(?<![\\d:.])(\\d{1,2})\\s*[-–:]\\s*(\\d{1,2})(?![\\d:.])")

    /** A title without the result in it ("Man Utd 2-1 Roma" reads "Man Utd v Roma"); a time like 20:30 stays. Pure. */
    @JvmStatic
    fun withoutResult(title: String): String {
        val m = RESULT.matcher(title)
        val out = StringBuffer()
        while (m.find()) {
            val goals = Integer.parseInt(m.group(1)!!) < 20 && Integer.parseInt(m.group(2)!!) < 20
            m.appendReplacement(out, if (goals) "v" else Matcher.quoteReplacement(m.group()))
        }
        m.appendTail(out)
        return out.toString()
    }

    // MARK: - Names added by hand

    /** A typed list ("Man U, MUFC") as names: folded, at least 2 letters, each once. */
    @JvmStatic
    fun parse(typed: String?): List<String> {
        val out = ArrayList<String>()
        if (typed == null) return out
        for (part in typed.jsplit(",")) {
            val name = Xtream.fold(part)
            if (name.length >= 2 && !out.contains(name)) out.add(name)
        }
        return out
    }

    private const val FRESH = 3000L     // the file is written from another process too
    private val CACHE: MutableMap<String, Names> = ConcurrentHashMap()
    @Volatile
    private var byHand: Map<String, List<String>> = Collections.emptyMap()
    @Volatile
    private var sides: Map<String, String> = Collections.emptyMap()
    private var lastRead: Map<String, String>? = null
    private var readAt = 0L

    private fun refresh(c: Context) {
        synchronized(this) {
            val now = System.currentTimeMillis()
            if (now - readAt < FRESH && lastRead != null) return
            readAt = now
            val read = LiveFollow.alsoAll(c)
            if (read == lastRead) return
            lastRead = read
            val names = HashMap<String, List<String>>()
            val s = HashMap<String, String>()
            for ((key1, value) in read) {
                val list = parse(value)
                names[key1] = list
                for (name in list) s[name] = key(key1)
            }
            byHand = names
            sides = s
            CACHE.clear()
        }
    }

    /** The names just changed here: read again. */
    @JvmStatic
    fun changed() {
        synchronized(this) {
            readAt = 0
        }
    }
}
