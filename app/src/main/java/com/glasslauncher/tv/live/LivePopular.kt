package com.glasslauncher.tv.live

/**
 * Following, by kind: what's followed sorted into Teams, Leagues & sports, and Shows; and the popular leagues and teams
 * offered to follow with one press (their logos and crests are ESPN's). Pure: no files, no network.
 */
object LivePopular {
    enum class Kind { TEAM, LEAGUE, SHOW }

    /** A team offered: [term] is what's followed (and matched in the guide), [name] what the tile says. */
    class Team(@JvmField val name: String, @JvmField val term: String, @JvmField val crest: String, /** For a small tile ("Man City", "Lakers"). */ @JvmField val short: String = name)

    /** A league or a sport offered: [also] its other names in the guide (set as Also called when it's followed). */
    class League(
        @JvmField val name: String, @JvmField val term: String, @JvmField val sport: String, @JvmField val logo: String,
        @JvmField val also: String = "", @JvmField val us: Boolean = false, @JvmField val teams: List<Team> = emptyList(),
        /** Its colour (ARGB: white words on it read), and its page at ESPN, for all its teams and its table ("": none). */
        @JvmField val color: Int = 0, @JvmField val espn: String = "",
    )

    private const val SOCCER = "https://a.espncdn.com/i/teamlogos/soccer/500/"
    private const val LEAGUE_LOGO = "https://a.espncdn.com/i/leaguelogos/soccer/500/"
    private const val US_LOGO = "https://a.espncdn.com/i/teamlogos/leagues/500/"

    private fun soccer(name: String, id: Int, term: String = name) = Team(name, term, "$SOCCER$id.png", name.replace("Manchester ", "Man ").replace("Paris Saint-Germain", "PSG"))
    private fun us(name: String, league: String, id: String) = Team(name, name, "https://a.espncdn.com/i/teamlogos/$league/500/$id.png", name.substringAfterLast(' '))

    /** In the order offered (UK first; on a US TV the US leagues come first: [ordered]). */
    @JvmField
    val LEAGUES: List<League> = listOf(
        League("Premier League", "Premier League", "Football", color = 0xFF4A1A5C.toInt(), espn = "soccer/eng.1", logo = LEAGUE_LOGO + "23.png", teams = listOf(
            soccer("Arsenal", 359), soccer("Liverpool", 364), soccer("Manchester City", 382), soccer("Manchester United", 360),
            soccer("Chelsea", 363), soccer("Tottenham", 367, "Tottenham Hotspur"), soccer("Newcastle", 361, "Newcastle United"),
            soccer("Aston Villa", 362))),
        League("Champions League", "Champions League", "Football", color = 0xFF14235C.toInt(), espn = "soccer/uefa.champions", logo = LEAGUE_LOGO + "2.png", also = "UCL"),
        League("LaLiga", "La Liga", "Football", color = 0xFF8E1B22.toInt(), espn = "soccer/esp.1", logo = LEAGUE_LOGO + "15.png", also = "LaLiga", teams = listOf(
            soccer("Real Madrid", 86), soccer("Barcelona", 83), soccer("Atlético Madrid", 1068, "Atletico Madrid"))),
        League("Serie A", "Serie A", "Football", color = 0xFF0B4A7A.toInt(), espn = "soccer/ita.1", logo = LEAGUE_LOGO + "12.png", teams = listOf(
            soccer("Inter", 110, "Inter Milan"), soccer("AC Milan", 103), soccer("Juventus", 111), soccer("Napoli", 114))),
        League("Bundesliga", "Bundesliga", "Football", color = 0xFFA3111B.toInt(), espn = "soccer/ger.1", logo = LEAGUE_LOGO + "10.png", teams = listOf(
            soccer("Bayern Munich", 132), soccer("Dortmund", 124, "Borussia Dortmund"), soccer("Leverkusen", 131, "Bayer Leverkusen"))),
        League("Ligue 1", "Ligue 1", "Football", color = 0xFF1C2B5E.toInt(), espn = "soccer/fra.1", logo = LEAGUE_LOGO + "9.png", teams = listOf(
            soccer("Paris Saint-Germain", 160), soccer("Marseille", 176))),
        League("Scottish Premiership", "Scottish Premiership", "Football", color = 0xFF2B2A6B.toInt(), espn = "soccer/sco.1", logo = LEAGUE_LOGO + "45.png", also = "SPFL", teams = listOf(
            soccer("Celtic", 256), soccer("Rangers", 257, "Glasgow Rangers"))),
        League("Europa League", "Europa League", "Football", color = 0xFF8A3A0C.toInt(), espn = "soccer/uefa.europa", logo = LEAGUE_LOGO + "2310.png"),
        League("FA Cup", "FA Cup", "Football", color = 0xFF9A1620.toInt(), logo = LEAGUE_LOGO + "40.png"),
        League("Formula 1", "Formula 1", "Motorsport", color = 0xFF8E1111.toInt(), logo = US_LOGO + "f1.png", also = "F1"),
        League("Six Nations", "Six Nations", "Rugby", color = 0xFF174A5C.toInt(), logo = ""),
        League("MotoGP", "MotoGP", "Motorsport", color = 0xFF7A1238.toInt(), logo = ""),
        League("NFL", "NFL", "American football", color = 0xFF12305C.toInt(), espn = "football/nfl", logo = US_LOGO + "nfl.png", us = true, teams = listOf(
            us("Kansas City Chiefs", "nfl", "kc"), us("Philadelphia Eagles", "nfl", "phi"), us("Dallas Cowboys", "nfl", "dal"),
            us("San Francisco 49ers", "nfl", "sf"), us("Green Bay Packers", "nfl", "gb"))),
        League("NBA", "NBA", "Basketball", color = 0xFF1B3F86.toInt(), espn = "basketball/nba", logo = US_LOGO + "nba.png", us = true, teams = listOf(
            us("Los Angeles Lakers", "nba", "lal"), us("Boston Celtics", "nba", "bos"), us("Golden State Warriors", "nba", "gs"),
            us("New York Knicks", "nba", "ny"), us("Chicago Bulls", "nba", "chi"))),
        League("NHL", "NHL", "Hockey", color = 0xFF2B3440.toInt(), espn = "hockey/nhl", logo = US_LOGO + "nhl.png", us = true),
        League("MLB", "MLB", "Baseball", color = 0xFF0F2C5C.toInt(), espn = "baseball/mlb", logo = US_LOGO + "mlb.png", us = true),
        League("UFC", "UFC", "MMA", color = 0xFF6E1414.toInt(), logo = US_LOGO + "ufc.png"),
    )

    /** The teams offered first of all, to someone who follows nothing yet (a US TV's own leagues' first). */
    @JvmStatic
    fun first(country: String): List<Team> {
        val names = listOf("Arsenal", "Liverpool", "Los Angeles Lakers", "Kansas City Chiefs", "Real Madrid", "Manchester United", "Golden State Warriors",
            "Barcelona", "Philadelphia Eagles", "Manchester City", "Boston Celtics", "Chelsea", "Dallas Cowboys", "Tottenham", "New York Knicks",
            "Green Bay Packers", "Newcastle", "Chicago Bulls", "Aston Villa", "San Francisco 49ers")
        val all = names.mapNotNull { n -> team(n)?.let { t -> t to LEAGUES.any { l -> l.us && t in l.teams } } }
        return (if (country.equals("US", ignoreCase = true)) all.sortedBy { !it.second } else all).map { it.first }
    }

    /** What a followed league or sport is coloured: its own, else its sport's. */
    @JvmStatic
    fun color(term: String?): Int = league(term)?.color ?: SportDay.sportColor(LiveSport.of(term))

    /**
     * The leagues in the order to offer them: the sports of what's followed first (a football team: football's
     * leagues), then, with nothing to go by, a US TV's own first.
     */
    @JvmStatic
    @JvmOverloads
    fun ordered(country: String, follows: Collection<String> = emptyList()): List<League> {
        val sports = LinkedHashSet<String>()
        for (f in follows) {
            val l = league(f) ?: LEAGUES.firstOrNull { l -> l.teams.any { Xtream.fold(it.term) == Xtream.fold(f) || Xtream.fold(it.name) == Xtream.fold(f) } }
            if (l != null) sports.add(l.sport)
        }
        val base = if (sports.isEmpty() && country.equals("US", ignoreCase = true)) LEAGUES.filter { it.us } + LEAGUES.filter { !it.us } else LEAGUES
        if (sports.isEmpty()) return base
        return base.sortedBy { l -> sports.indexOf(l.sport).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    /** The leagues with teams to offer, in that order. */
    @JvmStatic
    @JvmOverloads
    fun withTeams(country: String, follows: Collection<String> = emptyList()): List<League> = ordered(country, follows).filter { it.teams.isNotEmpty() }

    /** The popular team followed as `term` (folded alike), or null. */
    @JvmStatic
    fun team(term: String?): Team? {
        val k = Xtream.fold(term)
        if (k.isEmpty()) return null
        for (l in LEAGUES) for (t in l.teams) if (Xtream.fold(t.term) == k || Xtream.fold(t.name) == k) return t
        return null
    }

    /** The popular league followed as `term` (or one of its other names), or null. */
    @JvmStatic
    fun league(term: String?): League? {
        val k = Xtream.fold(term)
        if (k.isEmpty()) return null
        for (l in LEAGUES) {
            if (Xtream.fold(l.term) == k || Xtream.fold(l.name) == k) return l
            for (a in l.also.split(',')) if (a.isNotBlank() && Xtream.fold(a) == k) return l
        }
        return null
    }

    /** A logo or a crest for what's followed, from the popular ones ("": none). */
    @JvmStatic
    fun picture(term: String?): String = team(term)?.crest ?: league(term)?.logo.orEmpty()

    /** Words that make a followed name a competition or an event ("Carabao Cup", "World Darts Championship"). */
    private val EVENT_WORDS = arrayOf("league", "liga", "cup", "championship", "championships", "premiership", "bundesliga", "ligue",
        "serie a", "grand prix", "nations", "trophy", "olympics", "olympic games", "pga tour", "tour de france", "masters", "playoffs",
        "super bowl", "world series", "open championship", "eredivisie", "primeira liga", "mls")

    /** Sports followed by their name alone ("Darts", "Snooker"). */
    private val SPORT_WORDS = arrayOf("darts", "snooker", "cycling", "athletics", "horse racing", "racing", "boxing", "wrestling", "wwe",
        "nascar", "indycar", "motogp", "f1", "formula 1", "formula one", "rugby", "rugby union", "rugby league", "cricket", "tennis",
        "golf", "nfl", "nba", "nhl", "mlb", "ufc", "mma", "wnba", "ipl", "basketball", "baseball", "hockey", "ice hockey", "football",
        "soccer", "american football", "netball", "volleyball", "handball", "swimming", "skiing")

    /**
     * Which kind `term` is: a team (one Glassio knows by its names, a popular one, or one ESPN found: `found`), a league,
     * a competition or a sport, else a show.
     */
    @JvmStatic
    fun kind(term: String?, found: Boolean): Kind {
        val k = Xtream.fold(term)
        if (team(k) != null || LiveNames.known(k) != null) return Kind.TEAM
        if (league(k) != null) return Kind.LEAGUE
        val padded = " $k "
        for (w in SPORT_WORDS) if (k == w) return Kind.LEAGUE
        for (s in LiveSport.SPORTS) for (i in 1 until s.size) if (k == s[i]) return Kind.LEAGUE
        if (found) return Kind.TEAM
        for (w in EVENT_WORDS) if (padded.contains(" $w ")) return Kind.LEAGUE
        return Kind.SHOW
    }
}
