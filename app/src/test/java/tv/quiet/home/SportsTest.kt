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
