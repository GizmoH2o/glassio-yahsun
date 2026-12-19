package com.glasslauncher.tv.live

/**
 * Following, by kind: what's followed sorted into Teams, Leagues & sports, and Shows; and the popular leagues and teams
 * offered to follow with one press (their logos and crests are ESPN's). Pure: no files, no network.
 */
object LivePopular {
    enum class Kind { TEAM, LEAGUE, SHOW }

    /** A team offered: [term] is what's followed (and matched in the guide), [name] what the tile says. */
    class Team(@JvmField val name: String, @JvmField val term: String, @JvmField val crest: String)

    /** A league or a sport offered: [also] its other names in the guide (set as Also called when it's followed). */
    class League(
        @JvmField val name: String, @JvmField val term: String, @JvmField val sport: String, @JvmField val logo: String,
        @JvmField val also: String = "", @JvmField val us: Boolean = false, @JvmField val teams: List<Team> = emptyList(),
    )

    private const val SOCCER = "https://a.espncdn.com/i/teamlogos/soccer/500/"
    private const val LEAGUE_LOGO = "https://a.espncdn.com/i/leaguelogos/soccer/500/"
    private const val US_LOGO = "https://a.espncdn.com/i/teamlogos/leagues/500/"

    private fun soccer(name: String, id: Int, term: String = name) = Team(name, term, "$SOCCER$id.png")
    private fun us(name: String, league: String, id: String) = Team(name, name, "https://a.espncdn.com/i/teamlogos/$league/500/$id.png")

    /** In the order offered (UK first; on a US TV the US leagues come first: [ordered]). */
    @JvmField
    val LEAGUES: List<League> = listOf(
        League("Premier League", "Premier League", "Football", LEAGUE_LOGO + "23.png", teams = listOf(
            soccer("Arsenal", 359), soccer("Liverpool", 364), soccer("Manchester City", 382), soccer("Manchester United", 360),
            soccer("Chelsea", 363), soccer("Tottenham", 367, "Tottenham Hotspur"), soccer("Newcastle", 361, "Newcastle United"),
            soccer("Aston Villa", 362))),
        League("Champions League", "Champions League", "Football", LEAGUE_LOGO + "2.png", also = "UCL"),
        League("LaLiga", "La Liga", "Football", LEAGUE_LOGO + "15.png", also = "LaLiga", teams = listOf(
            soccer("Real Madrid", 86), soccer("Barcelona", 83), soccer("Atlético Madrid", 1068, "Atletico Madrid"))),
        League("Serie A", "Serie A", "Football", LEAGUE_LOGO + "12.png", teams = listOf(
            soccer("Inter", 110, "Inter Milan"), soccer("AC Milan", 103), soccer("Juventus", 111), soccer("Napoli", 114))),
        League("Bundesliga", "Bundesliga", "Football", LEAGUE_LOGO + "10.png", teams = listOf(
            soccer("Bayern Munich", 132), soccer("Dortmund", 124, "Borussia Dortmund"), soccer("Leverkusen", 131, "Bayer Leverkusen"))),
        League("Ligue 1", "Ligue 1", "Football", LEAGUE_LOGO + "9.png", teams = listOf(
            soccer("Paris Saint-Germain", 160), soccer("Marseille", 176))),
        League("Scottish Premiership", "Scottish Premiership", "Football", LEAGUE_LOGO + "45.png", also = "SPFL", teams = listOf(
            soccer("Celtic", 256), soccer("Rangers", 257, "Glasgow Rangers"))),
        League("Europa League", "Europa League", "Football", LEAGUE_LOGO + "2310.png"),
        League("FA Cup", "FA Cup", "Football", LEAGUE_LOGO + "40.png"),
        League("Formula 1", "Formula 1", "Motorsport", US_LOGO + "f1.png", also = "F1"),
        League("Six Nations", "Six Nations", "Rugby", ""),
        League("MotoGP", "MotoGP", "Motorsport", ""),
        League("NFL", "NFL", "American football", US_LOGO + "nfl.png", us = true, teams = listOf(
            us("Kansas City Chiefs", "nfl", "kc"), us("Philadelphia Eagles", "nfl", "phi"), us("Dallas Cowboys", "nfl", "dal"),
            us("San Francisco 49ers", "nfl", "sf"), us("Green Bay Packers", "nfl", "gb"))),
        League("NBA", "NBA", "Basketball", US_LOGO + "nba.png", us = true, teams = listOf(
            us("Los Angeles Lakers", "nba", "lal"), us("Boston Celtics", "nba", "bos"), us("Golden State Warriors", "nba", "gs"),
            us("New York Knicks", "nba", "ny"), us("Chicago Bulls", "nba", "chi"))),
        League("NHL", "NHL", "Hockey", US_LOGO + "nhl.png", us = true),
        League("MLB", "MLB", "Baseball", US_LOGO + "mlb.png", us = true),
        League("UFC", "UFC", "MMA", US_LOGO + "ufc.png"),
    )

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
