package tv.quiet.home

import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsTest {
    private val zone = ZoneId.of("America/New_York")
    private val now = java.time.Instant.parse("2026-10-20T18:00:00Z").toEpochMilli()

    @Test
    fun showsLiveScoreUpcomingTimeAndTodaysFinal() {
        val games = parseScoreboard(scoreboard())
        val cards = cardsFor(
            followed = listOf("nba:2", "nba:1", "nba:4", "nba:6", "nba:9"),
            games = mapOf("nba" to games),
            nowMillis = now,
            zone = zone,
            hour24 = false,
            locale = Locale.US,
        )
        assertEquals(listOf("2", "1", "6"), cards.map { if (it.awayId in setOf("2", "1", "4", "6", "9")) it.awayId else it.homeId })
        val live = cards[0]
        assertEquals(ScoreKind.Live, live.kind)
        assertEquals("BOS", live.awayAbbr)
        assertEquals("DET", live.homeAbbr)
        assertEquals("15", live.awayScore)
        assertEquals("12", live.homeScore)
        assertEquals("4:58 - 1st", live.line)
        val upcoming = cards[1]
        assertEquals(ScoreKind.Upcoming, upcoming.kind)
        assertEquals("5:00 PM", upcoming.line)
        val final = cards[2]
        assertEquals(ScoreKind.Final, final.kind)
        assertEquals("102", final.awayScore)
        assertEquals("98", final.homeScore)
        assertEquals("Final", final.line)
    }

    @Test
    fun showsTheDateWhenTheGameIsNotToday() {
        val cards = cardsFor(
            followed = listOf("nba:11"),
            games = mapOf("nba" to parseScoreboard(scoreboard())),
            nowMillis = now,
            zone = zone,
            hour24 = false,
            locale = Locale.US,
        )
        assertEquals(1, cards.size)
        assertEquals(ScoreKind.Upcoming, cards[0].kind)
        assertEquals("Wed, Oct 21, 10:00 AM", cards[0].line)
    }

    @Test
    fun showsTheNextRaceInsteadOfAnEarlierFinal() {
        val cards = raceCards("nascar-premier", """
            {"events":[{"date":"2026-10-18T19:00Z","shortName":"NASCAR Cup Series at Phoenix","competitions":[{"status":{"type":{"state":"post","shortDetail":"Final"}},"competitors":[{"winner":true,"athlete":{"shortName":"T. Reddick"}}]}]}],
            "leagues":[{"calendar":[{"label":"NASCAR Cup Series at Talladega","startDate":"2026-10-25T18:00Z","endDate":"2026-10-25T22:00Z"}]}]}
        """)
        assertEquals(1, cards.size)
        assertEquals(ScoreKind.Upcoming, cards[0].kind)
        assertEquals("Talladega", cards[0].awayAbbr)
        assertEquals("Sun, Oct 25, 2:00 PM", cards[0].line)
        assertEquals("", cards[0].homeAbbr)
        assertEquals("NASCAR Cup", sportLabel("nascar-premier"))
    }

    @Test
    fun showsTodaysRaceWinner() {
        val cards = raceCards("nascar-premier", """
            {"events":[{"date":"2026-10-20T20:00:00Z","shortName":"NASCAR Cup Series at Phoenix","competitions":[{"status":{"type":{"state":"post","shortDetail":"Final"}},"competitors":[{"winner":true,"athlete":{"shortName":"T. Reddick"}}]}]}],
            "leagues":[{"calendar":[{"label":"NASCAR Cup Series at Talladega","startDate":"2026-10-25T18:00Z","endDate":"2026-10-25T22:00Z"}]}]}
        """)
        assertEquals(1, cards.size)
        assertEquals(ScoreKind.Final, cards[0].kind)
        assertEquals("Phoenix", cards[0].awayAbbr)
        assertEquals("Winner T. Reddick", cards[0].line)
    }

    @Test
    fun showsTheFinisherInFirstWhenTheWinnerFlagIsOff() {
        val cards = raceCards("nascar-premier", """
            {"events":[{"date":"2026-10-20T20:00:00Z","shortName":"NASCAR Cup Series at Talladega","competitions":[{"status":{"type":{"state":"post","shortDetail":"Final"}},"competitors":[
              {"winner":false,"order":1,"athlete":{"shortName":"K. Larson"}},
              {"winner":false,"order":2,"athlete":{"shortName":"W. Byron"}}
            ]}]}]}
        """)
        assertEquals(1, cards.size)
        assertEquals(ScoreKind.Final, cards[0].kind)
        assertEquals("Talladega", cards[0].awayAbbr)
        assertEquals("Winner K. Larson", cards[0].line)
    }

    @Test
    fun showsALiveRaceStatus() {
        val cards = raceCards("nascar-truck", """
            {"events":[{"date":"2026-10-20T17:00Z","shortName":"NASCAR Truck Series at Phoenix","competitions":[{"status":{"type":{"state":"in","shortDetail":"Lap 120"}}}]}]}
        """)
        assertEquals(ScoreKind.Live, cards[0].kind)
        assertEquals("Phoenix", cards[0].awayAbbr)
        assertEquals("Lap 120", cards[0].line)
        assertEquals("Trucks", sportLabel("nascar-truck"))
        assertEquals("Xfinity", sportLabel("nascar-secondary"))
    }

    @Test
    fun keepsTheSessionLabelForFormula1Practice() {
        val cards = raceCards("f1", """
            {"events":[{"date":"2026-10-23T17:30Z","shortName":"MSC Cruises United States GP","circuit":{"fullName":"Circuit of the Americas"},"competitions":[{"status":{"type":{"state":"pre","shortDetail":"10/23 - 1:30 PM EDT"}},"type":{"abbreviation":"FP1"}}]}],
            "leagues":[{"calendar":[{"label":"MSC Cruises United States Grand Prix","startDate":"2026-10-23T17:30Z","endDate":"2026-10-25T20:00Z"}]}]}
        """)
        assertEquals(1, cards.size)
        assertEquals(ScoreKind.Upcoming, cards[0].kind)
        assertEquals("Circuit of the Americas", cards[0].awayAbbr)
        assertEquals("FP1, Fri, Oct 23, 1:30 PM", cards[0].line)
        assertEquals("F1", sportLabel("f1"))
    }

    @Test
    fun hidesAGameTwoDaysAwayAndYesterdaysFinal() {
        val games = parseScoreboard(scoreboard())
        val cards = cardsFor(
            followed = listOf("nba:4", "nba:9"),
            games = mapOf("nba" to games),
            nowMillis = now,
            zone = zone,
            hour24 = false,
            locale = Locale.US,
        )
        assertTrue(cards.isEmpty())
    }

    @Test
    fun putsTheSoonestGameOnTheLeft() {
        val soon = ScoreCard("nba", "1", "2", "PHI", "IND", "", "", ScoreKind.Upcoming, "Wed, Oct 28, 7:00 PM", 1_000)
        val later = ScoreCard("f1", "", "", "Mexico City", "", "", "", ScoreKind.Upcoming, "Fri, Oct 30, 5:30 PM", 3_000)
        val furthest = ScoreCard("nascar-premier", "", "", "Martinsville", "", "", "", ScoreKind.Upcoming, "Sun, Nov 1, 5:00 PM", 5_000)
        val ordered = orderCards(listOf("nascar-premier:series", "f1:series", "nba:1"), listOf(furthest, soon, later))
        assertEquals(listOf("PHI", "Mexico City", "Martinsville"), ordered.map { it.awayAbbr })
    }

    @Test
    fun oneCardWhenBothTeamsAreFollowed() {
        val cards = cardsFor(
            followed = listOf("nba:2", "nba:8"),
            games = mapOf("nba" to parseScoreboard(scoreboard())),
            nowMillis = now,
            zone = zone,
            hour24 = false,
            locale = Locale.US,
        )
        assertEquals(1, cards.size)
        assertEquals(ScoreKind.Live, cards[0].kind)
    }

    @Test
    fun parsesConferenceTeams() {
        val groups = parseGroups(
            """
            {"groups":[{"name":"NCAA Division I","children":[
              {"name":"Atlantic Coast Conference","abbreviation":"acc","teams":[
                {"id":"150","abbreviation":"DUKE","shortDisplayName":"Duke"},
                {"id":"152","abbreviation":"UNC","shortDisplayName":"North Carolina"}
              ]},
              {"name":"Southeastern Conference","abbreviation":"sec","teams":[
                {"id":"2","abbreviation":"AUB","displayName":"Auburn Tigers","shortDisplayName":"Auburn"}
              ]}
            ]}]}
            """.trimIndent(),
            "ncaam",
        )
        assertEquals(listOf("ACC", "SEC"), groups.map { it.name })
        assertEquals(listOf("Duke", "North Carolina"), groups[0].teams.map { it.name })
        assertEquals("ncaam:150", groups[0].teams[0].key)
    }

    @Test
    fun parsesStandingsConferences() {
        val conferences = parseStandings(
            """
            {"name":"FBS","children":[
              {"name":"Southeastern Conference","abbreviation":"SEC","isConference":true,"standings":{"entries":[
                {"team":{"id":"2","abbreviation":"AUB","shortDisplayName":"Auburn"},"stats":[{"name":"skip"}]}
              ]}}
            ]}
            """.trimIndent(),
            "ncaaf",
        )
        assertEquals(1, conferences.size)
        assertEquals("SEC", conferences[0].name)
        assertEquals("Auburn", conferences[0].teams[0].name)
    }

    @Test
    fun showsUpcomingGamesInsideTheNextWeek() {
        val hour = 60L * 60L * 1000L
        val first = now + 2 * hour
        val games = listOf(
            eventGame(first, "pre", "A"),
            eventGame(first + 4 * hour, "pre", "B"),
            eventGame(first + 3 * 24 * hour, "pre", "C"),
            eventGame(java.time.Instant.parse("2026-10-27T23:00:00Z").toEpochMilli(), "pre", "D"),
            eventGame(java.time.Instant.parse("2026-10-28T15:00:00Z").toEpochMilli(), "pre", "E"),
        )
        val slate = chooseEventSlate(games, now, zone)
        assertEquals(listOf("A", "B", "C", "D"), slate.map { it.awayAbbr })
    }

    @Test
    fun hidesAGameMoreThanAWeekAway() {
        val kick = java.time.Instant.parse("2027-02-14T23:30:00Z").toEpochMilli()
        val slate = chooseEventSlate(listOf(eventGame(kick, "pre", "AFC", "NFC")), now, zone)
        assertTrue(slate.isEmpty())
    }

    @Test
    fun keepsTodaysFinalAndDropsYesterdays() {
        val todayFinal = eventGame(now - 2 * 60L * 60L * 1000L, "post", "TODAY")
        val yesterdayFinal = eventGame(now - 26 * 60L * 60L * 1000L, "post", "YDAY")
        val nextRound = eventGame(now + 5 * 24 * 60L * 60L * 1000L, "pre", "NEXT")
        val slate = chooseEventSlate(listOf(yesterdayFinal, nextRound, todayFinal), now, zone)
        assertEquals(listOf("TODAY", "NEXT"), slate.map { it.awayAbbr })
        assertTrue(chooseEventSlate(listOf(yesterdayFinal), now, zone).isEmpty())
        assertEquals(listOf("TODAY"), chooseEventSlate(listOf(todayFinal), now, zone).map { it.awayAbbr })
    }

    @Test
    fun parsesTbdGamesAndKeepsBothAtTheSameTime() {
        val games = parseScoreboard(
            """
            {"events":[
              {"id":"1","date":"2026-12-19T01:00Z","competitions":[{"status":{"type":{"state":"pre","shortDetail":"12/18"}},"competitors":[
                {"homeAway":"away","team":{"id":"-2","abbreviation":"TBD"}},
                {"homeAway":"home","team":{"id":"-1","abbreviation":"TBD"}}
              ]}]},
              {"id":"2","date":"2026-12-19T01:00Z","competitions":[{"status":{"type":{"state":"pre","shortDetail":"12/18"}},"competitors":[
                {"homeAway":"away","team":{"id":"-2","abbreviation":"TBD"}},
                {"homeAway":"home","team":{"id":"-1","abbreviation":"TBD"}}
              ]}]}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf("1", "2"), games.map { it.uid })
        assertEquals("TBD", games[0].awayAbbr)
        assertEquals("TBD", games[0].homeAbbr)
        val cards = games.map {
            ScoreCard("cfp", it.awayId, it.homeId, it.awayAbbr, it.homeAbbr, "", "", ScoreKind.Upcoming, "Fri", it.startMillis, it.uid)
        }
        assertEquals(listOf("1", "2"), orderCards(listOf("event:cfp"), cards).map { it.uid })
        assertEquals("College Football Playoff", sportLabel("cfp"))
        assertEquals("NFL Playoffs", sportLabel("nfl-playoffs"))
        assertEquals("March Madness", sportLabel("march-madness"))
    }

    @Test
    fun showsASharedGameOnceWhenATeamAndAnEventBothIncludeIt() {
        val kick = 5_000L
        val team = ScoreCard("nfl", "12", "22", "KC", "BUF", "21", "17", ScoreKind.Live, "Q4", kick, "401")
        val playoff = ScoreCard("nfl-playoffs", "22", "12", "BUF", "KC", "17", "21", ScoreKind.Live, "Q4", kick, "999")
        val other = ScoreCard("nfl-playoffs", "8", "15", "BAL", "HOU", "", "", ScoreKind.Upcoming, "Sun", kick + 10_000, "402")
        val ordered = orderCards(listOf("nfl:12", "event:nfl-playoffs"), listOf(playoff, other, team))
        assertEquals(2, ordered.size)
        assertEquals(setOf("12", "22"), setOf(ordered[0].awayId, ordered[0].homeId))
        assertEquals("BAL", ordered[1].awayAbbr)
        assertEquals("nfl-playoffs", followedEventId("event:super-bowl"))
    }

    @Test
    fun readsPostseasonWeeksByLabel() {
        val weeks = parseCalendarWeeks(nflCalendar())
        assertEquals("4", calendarWeek(weeks, "Super Bowl")?.value)
        assertEquals(null, calendarWeek(weeks, "CFP"))
        val december = java.time.Instant.parse("2026-12-04T18:00:00Z").toEpochMilli()
        assertEquals(listOf("Wild Card", "Divisional Round"), playoffWeeks(weeks, december).map { it.label })
        val divisional = java.time.Instant.parse("2027-01-22T18:00:00Z").toEpochMilli()
        assertEquals(listOf("Divisional Round", "Conference Championships"), playoffWeeks(weeks, divisional).map { it.label })
        val titleGame = java.time.Instant.parse("2027-01-28T18:00:00Z").toEpochMilli()
        assertEquals(listOf("Conference Championships", "Super Bowl"), playoffWeeks(weeks, titleGame).map { it.label })
        val superBowl = java.time.Instant.parse("2027-02-08T18:00:00Z").toEpochMilli()
        assertEquals(listOf("Super Bowl"), playoffWeeks(weeks, superBowl).map { it.label })
        val cfp = parseCalendarWeeks(
            """
            {"leagues":[{"calendar":[{"label":"Postseason","entries":[
              {"label":"Bowls","value":"1","startDate":"2026-12-13T08:00Z","endDate":"2027-01-28T07:59Z"},
              {"label":"CFP","value":"999","startDate":"2026-12-18T08:00Z","endDate":"2027-01-28T07:59Z"}
            ]}]}]}
            """.trimIndent(),
        )
        assertEquals("999", calendarWeek(cfp, "CFP")?.value)
    }

    @Test
    fun readsTheSeasonYearAndPostseasonWeekRefs() {
        assertEquals(2027, parseSeasonYear("""{"leagues":[{"season":{"year":2027}}]}"""))
        assertEquals(
            listOf("https://example.test/weeks/1"),
            parseWeekRefs("""{"count":1,"items":[{"${'$'}ref":"https://example.test/weeks/1"}]}"""),
        )
        val range = parseWeekRange(
            """{"startDate":"2026-03-23T07:00Z","endDate":"2026-03-30T06:59Z","text":"Week 1"}""",
        )
        assertEquals(
            java.time.Instant.parse("2026-03-23T07:00:00Z").toEpochMilli(),
            range?.first,
        )
        assertEquals(
            java.time.Instant.parse("2026-03-30T06:59:00Z").toEpochMilli(),
            range?.second,
        )
    }

    @Test
    fun parsesProTeamList() {
        val teams = parseProTeams(
            """
            {"sports":[{"leagues":[{"teams":[
              {"team":{"id":"2","abbreviation":"BOS","shortDisplayName":"Boston"}},
              {"team":{"id":"1","abbreviation":"ATL","shortDisplayName":"Atlanta"}}
            ]}]}]}
            """.trimIndent(),
            "nba",
        )
        assertEquals(listOf("Atlanta", "Boston"), teams.map { it.name })
    }

    private fun eventGame(startMillis: Long, state: String, away: String, home: String = "HOME"): SportsGame {
        return SportsGame(
            startMillis = startMillis,
            state = state,
            detail = state,
            awayId = away,
            awayAbbr = away,
            awayScore = if (state == "pre") "" else "10",
            homeId = home,
            homeAbbr = home,
            homeScore = if (state == "pre") "" else "7",
            uid = "$away-$startMillis",
        )
    }

    private fun nflCalendar(): String = """
        {"leagues":[{"season":{"year":2026},"calendar":[
          {"label":"Regular Season","entries":[
            {"label":"Week 1","value":"1","startDate":"2026-09-06T07:00Z","endDate":"2026-09-16T06:59Z"}
          ]},
          {"label":"Postseason","entries":[
            {"label":"Wild Card","value":"1","startDate":"2027-01-13T08:00Z","endDate":"2027-01-20T07:59Z"},
            {"label":"Divisional Round","value":"2","startDate":"2027-01-20T08:00Z","endDate":"2027-01-27T07:59Z"},
            {"label":"Conference Championships","value":"3","startDate":"2027-01-27T08:00Z","endDate":"2027-02-03T07:59Z"},
            {"label":"Super Bowl","value":"4","startDate":"2027-02-03T08:00Z","endDate":"2027-02-16T07:59Z"}
          ]}
        ]}]}
    """.trimIndent()

    private fun raceCards(leagueId: String, json: String): List<ScoreCard> {
        return cardsFor(
            followed = listOf("$leagueId:series"),
            games = mapOf(leagueId to parseRaceBoard(json.trimIndent())),
            nowMillis = now,
            zone = zone,
            hour24 = false,
            locale = Locale.US,
        )
    }

    private fun scoreboard(): String = """
        {"events":[
          {"date":"2026-10-20T17:00Z","competitions":[{"status":{"type":{"state":"in","shortDetail":"4:58 - 1st"}},"competitors":[
            {"homeAway":"away","score":"15","team":{"id":"2","abbreviation":"BOS"}},
            {"homeAway":"home","score":"12","team":{"id":"8","abbreviation":"DET"}}
          ]}]},
          {"date":"2026-10-20T21:00:00Z","competitions":[{"status":{"type":{"state":"pre","shortDetail":"7:00 PM EDT"}},"competitors":[
            {"homeAway":"away","score":"0","team":{"id":"1","abbreviation":"ATL"}},
            {"homeAway":"home","score":"0","team":{"id":"3","abbreviation":"BKN"}}
          ]}]},
          {"date":"2026-10-21T14:00:00Z","competitions":[{"status":{"type":{"state":"pre","shortDetail":"tomorrow"}},"competitors":[
            {"homeAway":"away","score":"0","team":{"id":"11","abbreviation":"MIL"}},
            {"homeAway":"home","score":"0","team":{"id":"12","abbreviation":"NY"}}
          ]}]},
          {"date":"2026-10-22T21:00:00Z","competitions":[{"status":{"type":{"state":"pre","shortDetail":"later"}},"competitors":[
            {"homeAway":"away","score":"0","team":{"id":"4","abbreviation":"CHA"}},
            {"homeAway":"home","score":"0","team":{"id":"5","abbreviation":"CHI"}}
          ]}]},
          {"date":"2026-10-20T16:00:00Z","competitions":[{"status":{"type":{"state":"post","shortDetail":"Final"}},"competitors":[
            {"homeAway":"away","score":"102","team":{"id":"6","abbreviation":"CLE"}},
            {"homeAway":"home","score":"98","team":{"id":"7","abbreviation":"DAL"}}
          ]}]},
          {"date":"2026-10-19T23:00:00Z","competitions":[{"status":{"type":{"state":"post","shortDetail":"Final"}},"competitors":[
            {"homeAway":"away","score":"1","team":{"id":"9","abbreviation":"DEN"}},
            {"homeAway":"home","score":"2","team":{"id":"10","abbreviation":"GSW"}}
          ]}]}
        ]}
    """.trimIndent()
}
