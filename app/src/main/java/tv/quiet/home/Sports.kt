package tv.quiet.home

import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val DAY_MS = 24L * 60L * 60L * 1000L
private const val TAG = "QuietSports"
private const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Google TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

data class SportLeague(
    val id: String,
    val label: String,
    val sport: String,
    val slug: String,
    val college: Boolean,
    val racing: Boolean = false,
)

val SPORT_LEAGUES = listOf(
    SportLeague("nba", "NBA", "basketball", "nba", false),
    SportLeague("wnba", "WNBA", "basketball", "wnba", false),
    SportLeague("ncaam", "NCAA Basketball", "basketball", "mens-college-basketball", true),
    SportLeague("ncaaw", "NCAA Women", "basketball", "womens-college-basketball", true),
    SportLeague("ncaaf", "NCAA Football", "football", "college-football", true),
    SportLeague("nhl", "NHL", "hockey", "nhl", false),
    SportLeague("nfl", "NFL", "football", "nfl", false),
    SportLeague("nascar", "NASCAR", "racing", "nascar", false, racing = true),
    SportLeague("f1", "F1", "racing", "f1", false, racing = true),
)

internal val RACING_SERIES = listOf(
    SportLeague("nascar-premier", "NASCAR Cup", "racing", "nascar-premier", false, racing = true),
    SportLeague("nascar-secondary", "Xfinity", "racing", "nascar-secondary", false, racing = true),
    SportLeague("nascar-truck", "Trucks", "racing", "nascar-truck", false, racing = true),
    SportLeague("f1", "F1", "racing", "f1", false, racing = true),
)

data class SportsTeam(
    val leagueId: String,
    val id: String,
    val abbreviation: String,
    val name: String,
) {
    val key: String get() = "$leagueId:$id"
}

data class SportsConference(
    val name: String,
    val teams: List<SportsTeam>,
)

enum class ScoreKind { Live, Final, Upcoming }

data class ScoreCard(
    val leagueId: String,
    val awayId: String,
    val homeId: String,
    val awayAbbr: String,
    val homeAbbr: String,
    val awayScore: String,
    val homeScore: String,
    val kind: ScoreKind,
    val line: String,
    val startMillis: Long,
)

internal data class SportsGame(
    val startMillis: Long,
    val state: String,
    val detail: String,
    val awayId: String,
    val awayAbbr: String,
    val awayScore: String,
    val homeId: String,
    val homeAbbr: String,
    val homeScore: String,
    val session: String = "",
    val winner: String = "",
    val calendar: Boolean = false,
    val endMillis: Long = 0L,
)

internal object SportsCatalog {
    private val cache = HashMap<String, List<SportsConference>>()

    fun conferences(league: SportLeague): List<SportsConference> {
        synchronized(cache) {
            cache[league.id]?.let { return it }
        }
        val loaded = fetchConferences(league)
        synchronized(cache) { cache[league.id] = loaded }
        return loaded
    }
}

internal fun refreshScoreCards(
    followed: List<String>,
    previous: List<ScoreCard>,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
    hour24: Boolean = false,
    locale: Locale = Locale.getDefault(),
): List<ScoreCard> {
    if (followed.isEmpty()) return emptyList()
    return try {
        loadScoreCards(followed, previous, nowMillis, zone, hour24, locale)
    } catch (error: Throwable) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        Log.w(TAG, "scores: ${error.javaClass.simpleName}: ${error.message}")
        previous
    }
}

private fun loadScoreCards(
    followed: List<String>,
    previous: List<ScoreCard>,
    nowMillis: Long,
    zone: ZoneId,
    hour24: Boolean,
    locale: Locale,
): List<ScoreCard> {
    val leagues = followed.mapNotNull { sportLeague(it.substringBefore(':')) }.distinct()
    val (start, end) = scoreboardWindow(nowMillis, zone)
    val games = HashMap<String, List<SportsGame>>()
    val failed = HashSet<String>()
    for (league in leagues) {
        try {
            games[league.id] = if (league.racing) {
                parseRaceBoard(httpGet(racingScoreboardUrl(league)))
            } else {
                val loaded = ArrayList<SportsGame>()
                var day = start
                while (!day.isAfter(end)) {
                    loaded += parseScoreboard(httpGet(scoreboardUrl(league, day)))
                    day = day.plusDays(1)
                }
                loaded
            }
        } catch (error: Exception) {
            Log.w(TAG, "${league.id} scoreboard: ${error.message}")
            failed += league.id
        }
    }
    val fresh = cardsFor(followed, games, nowMillis, zone, hour24, locale)
    val followedKeys = followed.toSet()
    val kept = previous.filter { card ->
        card.leagueId in failed && card.involves(followedKeys)
    }
    return orderCards(followed, fresh + kept)
}

internal fun cardsFor(
    followed: List<String>,
    games: Map<String, List<SportsGame>>,
    nowMillis: Long,
    zone: ZoneId,
    hour24: Boolean,
    locale: Locale,
): List<ScoreCard> {
    val seen = HashSet<String>()
    val cards = ArrayList<ScoreCard>()
    for (key in followed) {
        val leagueId = key.substringBefore(':')
        val teamId = key.substringAfter(':')
        if (sportLeague(leagueId) == null || teamId.isEmpty() || teamId == key) continue
        if (teamId == "series") {
            val race = chooseRace(games[leagueId].orEmpty(), nowMillis, zone) ?: continue
            val identity = "$leagueId:series:${race.startMillis}:${race.awayAbbr}"
            if (!seen.add(identity)) continue
            cards += race.toRaceCard(leagueId, nowMillis, zone, hour24, locale)
            continue
        }
        val game = chooseGame(games[leagueId].orEmpty(), teamId, nowMillis, zone) ?: continue
        val identity = "$leagueId:${game.awayId}:${game.homeId}:${game.startMillis}"
        if (!seen.add(identity)) continue
        cards += game.toCard(leagueId, nowMillis, zone, hour24, locale)
    }
    return cards
}

internal fun chooseGame(
    games: List<SportsGame>,
    teamId: String,
    nowMillis: Long,
    zone: ZoneId,
): SportsGame? {
    val mine = games.filter { it.awayId == teamId || it.homeId == teamId }
    mine.filter { it.state == "in" }.minByOrNull { it.startMillis }?.let { return it }
    val upcoming = mine.filter { it.state == "pre" && it.startMillis in nowMillis..(nowMillis + DAY_MS) }
    upcoming.minByOrNull { it.startMillis }?.let { return it }
    val today = localDate(nowMillis, zone)
    return mine
        .filter { it.state == "post" && localDate(it.startMillis, zone) == today }
        .maxByOrNull { it.startMillis }
}

internal fun chooseRace(games: List<SportsGame>, nowMillis: Long, zone: ZoneId): SportsGame? {
    val events = games.filter { !it.calendar }
    events.filter { it.state == "in" }.minByOrNull { it.startMillis }?.let { return it }
    val today = localDate(nowMillis, zone)
    events.filter { it.state == "post" && localDate(it.startMillis, zone) == today }
        .maxByOrNull { it.startMillis }
        ?.let { return it }
    val nextEvent = events
        .filter { it.state == "pre" && it.startMillis >= nowMillis }
        .minByOrNull { it.startMillis }
    val nextDate = games
        .filter { it.calendar && it.startMillis >= nowMillis }
        .minByOrNull { it.startMillis }
        ?: return nextEvent
    if (nextEvent == null) return nextDate
    val windowEnd = if (nextDate.endMillis > nextDate.startMillis) nextDate.endMillis else nextDate.startMillis + 3 * DAY_MS
    if (nextEvent.startMillis <= nextDate.startMillis || nextEvent.startMillis in nextDate.startMillis..windowEnd) {
        return nextEvent
    }
    return nextDate
}

internal fun trackFromName(name: String): String {
    val at = name.lastIndexOf(" at ", ignoreCase = true)
    if (at >= 0) {
        val track = name.substring(at + 4).trim()
        if (track.isNotEmpty()) return track
    }
    return name.trim()
}

internal fun sessionLabel(abbreviation: String): String {
    val text = abbreviation.trim()
    if (text.isEmpty() || text.length > 12) return ""
    if (text.equals("RACE", ignoreCase = true)) return ""
    return text
}

internal fun conferenceLabel(name: String, abbreviation: String?): String {
    val abbr = abbreviation?.trim().orEmpty()
    if (abbr.any { it.isUpperCase() } && abbr.length <= 16) return abbr
    if (abbr.length in 2..5) return abbr.uppercase(Locale.US)
    val trimmed = name.removeSuffix(" Conference").removeSuffix(" Association").trim()
    return trimmed.ifBlank { abbr.uppercase(Locale.US) }
}

internal fun parseRaceBoard(json: String): List<SportsGame> {
    val root = parseJson(json, RACE_SKIP).obj()
    val events = root["events"]?.arr().orEmpty().mapNotNull { parseRaceEvent(it) }
    val calendar = root["leagues"]?.arr()?.firstOrNull()
        ?.obj()?.get("calendar")?.arr().orEmpty()
        .mapNotNull { parseRaceDate(it) }
    return events + calendar
}

private fun parseRaceEvent(event: JsonValue): SportsGame? {
    val map = event.obj()
    val start = map["date"]?.str()?.let { parseInstant(it) } ?: return null
    val comp = map["competitions"]?.arr()?.firstOrNull()?.obj() ?: return null
    val type = (comp["status"] ?: map["status"])?.obj()?.get("type")?.obj() ?: return null
    val state = type["state"]?.str() ?: return null
    val detail = type["shortDetail"]?.str() ?: type["detail"]?.str().orEmpty()
    val session = sessionLabel(comp["type"]?.obj()?.get("abbreviation")?.str().orEmpty())
    val circuit = map["circuit"]?.obj()?.get("fullName")?.str().orEmpty()
    val named = map["shortName"]?.str()?.takeIf { it.isNotBlank() } ?: map["name"]?.str().orEmpty()
    val track = circuit.ifBlank { trackFromName(named) }
    if (track.isBlank()) return null
    val rows = comp["competitors"]?.arr().orEmpty().map { it.obj() }
    val winnerRow = rows.firstOrNull { it["winner"]?.bool() == true }
        ?: if (state == "post") rows.firstOrNull { it["order"]?.str() == "1" } else null
    val winner = winnerRow
        ?.get("athlete")?.obj()
        ?.let { it["shortName"]?.str()?.takeIf { name -> name.isNotBlank() } ?: it["displayName"]?.str() }
        .orEmpty()
    return SportsGame(
        startMillis = start,
        state = state,
        detail = detail,
        awayId = "series",
        awayAbbr = track,
        awayScore = "",
        homeId = "",
        homeAbbr = "",
        homeScore = "",
        session = session,
        winner = winner,
    )
}

private fun parseRaceDate(node: JsonValue): SportsGame? {
    val map = node.obj()
    val start = map["startDate"]?.str()?.let { parseInstant(it) } ?: return null
    val label = map["label"]?.str()?.trim().orEmpty()
    if (label.isEmpty()) return null
    val end = map["endDate"]?.str()?.let { parseInstant(it) } ?: 0L
    return SportsGame(
        startMillis = start,
        state = "pre",
        detail = "",
        awayId = "series",
        awayAbbr = trackFromName(label),
        awayScore = "",
        homeId = "",
        homeAbbr = "",
        homeScore = "",
        calendar = true,
        endMillis = end,
    )
}

internal fun parseScoreboard(json: String): List<SportsGame> {
    val events = parseJson(json).obj()["events"]?.arr().orEmpty()
    return events.mapNotNull { event ->
        val map = event.obj()
        val start = map["date"]?.str()?.let { parseInstant(it) } ?: return@mapNotNull null
        val comp = map["competitions"]?.arr()?.firstOrNull()?.obj() ?: return@mapNotNull null
        val type = (comp["status"] ?: map["status"])?.obj()?.get("type")?.obj() ?: return@mapNotNull null
        val state = type["state"]?.str() ?: return@mapNotNull null
        val detail = type["shortDetail"]?.str() ?: type["detail"]?.str().orEmpty()
        val competitors = comp["competitors"]?.arr().orEmpty()
        val away = competitors.firstOrNull { it.obj()["homeAway"]?.str() == "away" } ?: competitors.getOrNull(0)
        val home = competitors.firstOrNull { it.obj()["homeAway"]?.str() == "home" } ?: competitors.getOrNull(1)
        val awaySide = away?.let { side(it) } ?: return@mapNotNull null
        val homeSide = home?.let { side(it) } ?: return@mapNotNull null
        SportsGame(
            startMillis = start,
            state = state,
            detail = detail,
            awayId = awaySide.id,
            awayAbbr = awaySide.abbr,
            awayScore = awaySide.score,
            homeId = homeSide.id,
            homeAbbr = homeSide.abbr,
            homeScore = homeSide.score,
        )
    }
}

internal fun parseProTeams(json: String, leagueId: String): List<SportsTeam> {
    val teams = parseJson(json, HEAVY_KEYS)
        .obj()["sports"]?.arr()?.firstOrNull()
        ?.obj()?.get("leagues")?.arr()?.firstOrNull()
        ?.obj()?.get("teams")?.arr()
        .orEmpty()
    return teams.mapNotNull { teamFrom(it.obj()["team"] ?: it, leagueId) }
        .sortedBy { it.name.lowercase(Locale.US) }
}

internal fun parseGroups(json: String, leagueId: String): List<SportsConference> {
    val into = ArrayList<SportsConference>()
    for (group in parseJson(json, HEAVY_KEYS).obj()["groups"]?.arr().orEmpty()) {
        collectConferences(group, leagueId, into)
    }
    return into.filter { it.teams.isNotEmpty() }.sortedBy { it.name.lowercase(Locale.US) }
}

internal fun parseStandings(json: String, leagueId: String): List<SportsConference> {
    val into = ArrayList<SportsConference>()
    walkStandings(parseJson(json, HEAVY_KEYS), leagueId, into)
    return into.filter { it.teams.isNotEmpty() }.sortedBy { it.name.lowercase(Locale.US) }
}

private fun fetchConferences(league: SportLeague): List<SportsConference> {
    if (league.id == "nascar") return nascarSeries()
    if (league.racing) {
        return listOf(SportsConference("", listOf(SportsTeam(league.id, "series", "F1", "Formula 1"))))
    }
    if (!league.college) {
        val teams = parseProTeams(httpGet(teamsUrl(league)), league.id)
        return listOf(SportsConference("", teams))
    }
    if (league.id == "ncaaf") {
        val fbs = parseStandings(httpGet(standingsUrl(league, null)), league.id)
        val fcs = runCatching { parseStandings(httpGet(standingsUrl(league, "81")), league.id) }
            .getOrDefault(emptyList())
        return (fbs + fcs).filter { it.teams.isNotEmpty() }.sortedBy { it.name.lowercase(Locale.US) }
    }
    return parseGroups(httpGet(groupsUrl(league)), league.id)
}

private fun collectConferences(node: JsonValue, leagueId: String, into: MutableList<SportsConference>) {
    val map = node.obj()
    val children = map["children"]?.arr().orEmpty()
    if (children.isNotEmpty()) {
        children.forEach { collectConferences(it, leagueId, into) }
        return
    }
    val teams = map["teams"]?.arr().orEmpty().mapNotNull { teamFrom(it, leagueId) }
    if (teams.isEmpty()) return
    val label = conferenceLabel(map["name"]?.str().orEmpty(), map["abbreviation"]?.str())
    into += SportsConference(label, teams.sortedBy { it.name.lowercase(Locale.US) })
}

private fun walkStandings(node: JsonValue, leagueId: String, into: MutableList<SportsConference>) {
    val map = node.obj()
    val children = map["children"]?.arr().orEmpty()
    val entries = map["standings"]?.obj()?.get("entries")?.arr().orEmpty()
    val conference = map["isConference"]?.bool() == true || (entries.isNotEmpty() && children.isEmpty())
    if (conference && entries.isNotEmpty()) {
        val teams = entries.mapNotNull { teamFrom(it.obj()["team"] ?: return@mapNotNull null, leagueId) }
        if (teams.isNotEmpty()) {
            val label = conferenceLabel(
                map["name"]?.str().orEmpty(),
                map["abbreviation"]?.str() ?: map["shortName"]?.str(),
            )
            into += SportsConference(label, teams.sortedBy { it.name.lowercase(Locale.US) })
        }
    }
    children.forEach { walkStandings(it, leagueId, into) }
}

private fun teamFrom(node: JsonValue, leagueId: String): SportsTeam? {
    val map = node.obj()
    val id = map["id"]?.str()?.takeIf { it.isNotBlank() } ?: return null
    val abbr = map["abbreviation"]?.str()?.takeIf { it.isNotBlank() } ?: id.take(3).uppercase(Locale.US)
    val name = map["shortDisplayName"]?.str()?.takeIf { it.isNotBlank() }
        ?: map["displayName"]?.str()?.takeIf { it.isNotBlank() }
        ?: abbr
    return SportsTeam(leagueId, id, abbr, name)
}

private data class Side(val id: String, val abbr: String, val score: String)

private fun side(node: JsonValue): Side? {
    val map = node.obj()
    val team = map["team"]?.obj() ?: return null
    val id = team["id"]?.str()?.takeIf { it.isNotBlank() } ?: return null
    val abbr = team["abbreviation"]?.str()?.takeIf { it.isNotBlank() } ?: id
    return Side(id, abbr, map["score"]?.str().orEmpty())
}

private fun SportsGame.toRaceCard(
    leagueId: String,
    nowMillis: Long,
    zone: ZoneId,
    hour24: Boolean,
    locale: Locale,
): ScoreCard {
    val kind = when (state) {
        "in" -> ScoreKind.Live
        "post" -> ScoreKind.Final
        else -> ScoreKind.Upcoming
    }
    val time = formatTipTime(startMillis, nowMillis, zone, hour24, locale)
    val line = when (kind) {
        ScoreKind.Live -> detail.ifBlank { "Live" }
        ScoreKind.Final -> if (winner.isNotBlank()) "Winner $winner" else "Final"
        ScoreKind.Upcoming -> if (session.isNotBlank()) "$session, $time" else time
    }
    return ScoreCard(
        leagueId = leagueId,
        awayId = "series",
        homeId = "",
        awayAbbr = awayAbbr,
        homeAbbr = "",
        awayScore = "",
        homeScore = "",
        kind = kind,
        line = line,
        startMillis = startMillis,
    )
}

private fun SportsGame.toCard(
    leagueId: String,
    nowMillis: Long,
    zone: ZoneId,
    hour24: Boolean,
    locale: Locale,
): ScoreCard {
    val kind = when (state) {
        "in" -> ScoreKind.Live
        "pre" -> ScoreKind.Upcoming
        else -> ScoreKind.Final
    }
    val line = when (kind) {
        ScoreKind.Live -> detail.ifBlank { "Live" }
        ScoreKind.Final -> if (detail.startsWith("Final")) detail else "Final"
        ScoreKind.Upcoming -> formatTipTime(startMillis, nowMillis, zone, hour24, locale)
    }
    return ScoreCard(
        leagueId = leagueId,
        awayId = awayId,
        homeId = homeId,
        awayAbbr = awayAbbr,
        homeAbbr = homeAbbr,
        awayScore = awayScore,
        homeScore = homeScore,
        kind = kind,
        line = line,
        startMillis = startMillis,
    )
}

private fun ScoreCard.involves(followed: Set<String>): Boolean {
    return "$leagueId:$awayId" in followed || "$leagueId:$homeId" in followed
}

internal fun orderCards(followed: List<String>, cards: List<ScoreCard>): List<ScoreCard> {
    fun rank(card: ScoreCard): Int {
        val away = followed.indexOf("${card.leagueId}:${card.awayId}")
        val home = followed.indexOf("${card.leagueId}:${card.homeId}")
        return listOf(away, home).filter { it >= 0 }.minOrNull() ?: followed.size
    }
    return cards.distinctBy { "${it.leagueId}:${it.awayId}:${it.homeId}:${it.startMillis}" }
        .sortedWith(compareBy<ScoreCard> { it.startMillis }.thenBy { rank(it) })
}

private fun localDate(millis: Long, zone: ZoneId): LocalDate {
    return Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}

internal fun parseInstant(text: String): Long? {
    val zoneAt = when {
        text.endsWith("Z") -> text.lastIndex
        else -> text.indexOfAny(charArrayOf('+', '-'), startIndex = 11)
    }
    val clock = if (zoneAt > text.indexOf('T')) text.substring(text.indexOf('T') + 1, zoneAt) else ""
    val normalized = if (clock.count { it == ':' } == 1) {
        text.substring(0, zoneAt) + ":00" + text.substring(zoneAt)
    } else {
        text
    }
    return runCatching { Instant.parse(normalized).toEpochMilli() }.getOrNull()
}

internal fun formatTipTime(
    startMillis: Long,
    nowMillis: Long,
    zone: ZoneId,
    hour24: Boolean,
    locale: Locale,
): String {
    val time = Instant.ofEpochMilli(startMillis).atZone(zone)
    val clock = time.format(DateTimeFormatter.ofPattern(if (hour24) "H:mm" else "h:mm a", locale))
    if (time.toLocalDate() == localDate(nowMillis, zone)) return clock
    val date = time.format(DateTimeFormatter.ofPattern("EEE, MMM d", locale))
    return "$date, $clock"
}

internal fun scoreboardWindow(nowMillis: Long, zone: ZoneId): Pair<LocalDate, LocalDate> {
    val today = localDate(nowMillis, zone)
    return today.minusDays(1) to today.plusDays(1)
}

internal fun sportLabel(leagueId: String): String {
    return RACING_SERIES.firstOrNull { it.id == leagueId }?.label
        ?: SPORT_LEAGUES.firstOrNull { it.id == leagueId }?.label
        .orEmpty()
}

private fun sportLeague(id: String): SportLeague? {
    return RACING_SERIES.firstOrNull { it.id == id } ?: SPORT_LEAGUES.firstOrNull { it.id == id }
}

private fun nascarSeries(): List<SportsConference> = listOf(
    SportsConference("Cup", listOf(SportsTeam("nascar-premier", "series", "Cup", "Cup Series"))),
    SportsConference("Xfinity", listOf(SportsTeam("nascar-secondary", "series", "Xfinity", "Xfinity"))),
    SportsConference("Trucks", listOf(SportsTeam("nascar-truck", "series", "Trucks", "Trucks"))),
)

private fun teamsUrl(league: SportLeague): String {
    return "https://site.api.espn.com/apis/site/v2/sports/${league.sport}/${league.slug}/teams?limit=100"
}

private fun groupsUrl(league: SportLeague): String {
    return "https://site.api.espn.com/apis/site/v2/sports/${league.sport}/${league.slug}/groups"
}

private fun standingsUrl(league: SportLeague, group: String?): String {
    val base = "https://site.api.espn.com/apis/v2/sports/${league.sport}/${league.slug}/standings"
    return if (group == null) base else "$base?group=$group"
}

private fun racingScoreboardUrl(league: SportLeague): String {
    return "https://site.api.espn.com/apis/site/v2/sports/${league.sport}/${league.slug}/scoreboard"
}

private fun scoreboardUrl(league: SportLeague, day: LocalDate): String {
    val date = day.format(DateTimeFormatter.BASIC_ISO_DATE)
    return "https://site.api.espn.com/apis/site/v2/sports/${league.sport}/${league.slug}/scoreboard?dates=$date"
}

private fun httpGet(url: String): String {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", USER_AGENT)
        setRequestProperty("Accept", "application/json")
    }
    try {
        val code = connection.responseCode
        if (code !in 200..299) throw IOException("sports http $code")
        return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

private val HEAVY_KEYS = setOf("logos", "links", "stats")
private val RACE_SKIP = HEAVY_KEYS + "statistics"

private sealed class JsonValue {
    abstract fun obj(): Map<String, JsonValue>
    abstract fun arr(): List<JsonValue>
    abstract fun str(): String?
    abstract fun bool(): Boolean
}

private data class JsonObj(val map: Map<String, JsonValue>) : JsonValue() {
    override fun obj() = map
    override fun arr() = emptyList<JsonValue>()
    override fun str() = null
    override fun bool() = false
}

private data class JsonArr(val items: List<JsonValue>) : JsonValue() {
    override fun obj() = emptyMap<String, JsonValue>()
    override fun arr() = items
    override fun str() = null
    override fun bool() = false
}

private data class JsonStr(val value: String) : JsonValue() {
    override fun obj() = emptyMap<String, JsonValue>()
    override fun arr() = emptyList<JsonValue>()
    override fun str() = value
    override fun bool() = false
}

private data class JsonNum(val value: String) : JsonValue() {
    override fun obj() = emptyMap<String, JsonValue>()
    override fun arr() = emptyList<JsonValue>()
    override fun str() = value
    override fun bool() = false
}

private data class JsonBool(val value: Boolean) : JsonValue() {
    override fun obj() = emptyMap<String, JsonValue>()
    override fun arr() = emptyList<JsonValue>()
    override fun str() = null
    override fun bool() = value
}

private object JsonNull : JsonValue() {
    override fun obj() = emptyMap<String, JsonValue>()
    override fun arr() = emptyList<JsonValue>()
    override fun str() = null
    override fun bool() = false
}

private fun parseJson(text: String, skipKeys: Set<String> = emptySet()): JsonValue {
    return JsonCursor(text, skipKeys).parse()
}

private class JsonCursor(private val text: String, private val skipKeys: Set<String>) {
    private var index = 0

    fun parse(): JsonValue {
        val value = readValue()
        skip()
        return value
    }

    private fun readValue(): JsonValue {
        skip()
        return when (peek()) {
            '{' -> readObject(store = true)
            '[' -> readArray(store = true)
            '"' -> JsonStr(readString())
            't' -> { expect("true"); JsonBool(true) }
            'f' -> { expect("false"); JsonBool(false) }
            'n' -> { expect("null"); JsonNull }
            else -> JsonNum(readNumber())
        }
    }

    private fun skipValue() {
        skip()
        when (peek()) {
            '{' -> readObject(store = false)
            '[' -> readArray(store = false)
            '"' -> readString()
            't' -> expect("true")
            'f' -> expect("false")
            'n' -> expect("null")
            else -> readNumber()
        }
    }

    private fun readObject(store: Boolean): JsonValue {
        expect("{")
        val map = if (store) LinkedHashMap<String, JsonValue>() else null
        skip()
        if (peek() == '}') {
            index++
            return JsonObj(emptyMap())
        }
        while (true) {
            skip()
            val key = readString()
            skip()
            expect(":")
            if (store && key !in skipKeys) {
                map!![key] = readValue()
            } else {
                skipValue()
            }
            skip()
            when (peek()) {
                ',' -> index++
                '}' -> {
                    index++
                    return JsonObj(map ?: emptyMap())
                }
                else -> fail("object")
            }
        }
    }

    private fun readArray(store: Boolean): JsonValue {
        expect("[")
        val items = if (store) ArrayList<JsonValue>() else null
        skip()
        if (peek() == ']') {
            index++
            return JsonArr(emptyList())
        }
        while (true) {
            if (store) items!! += readValue() else skipValue()
            skip()
            when (peek()) {
                ',' -> index++
                ']' -> {
                    index++
                    return JsonArr(items ?: emptyList())
                }
                else -> fail("array")
            }
        }
    }

    private fun readString(): String {
        expect("\"")
        val out = StringBuilder()
        while (index < text.length) {
            val char = text[index++]
            when (char) {
                '"' -> return out.toString()
                '\\' -> out.append(escape())
                else -> out.append(char)
            }
        }
        fail("string")
    }

    private fun escape(): Char {
        if (index >= text.length) fail("escape")
        return when (val char = text[index++]) {
            '"', '\\', '/' -> char
            'b' -> '\b'
            'f' -> '\u000c'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> {
                if (index + 4 > text.length) fail("unicode")
                val hex = text.substring(index, index + 4)
                index += 4
                hex.toInt(16).toChar()
            }
            else -> char
        }
    }

    private fun readNumber(): String {
        val start = index
        while (index < text.length && text[index] in NUMBER) index++
        if (start == index) fail("number")
        return text.substring(start, index)
    }

    private fun expect(token: String) {
        if (!text.startsWith(token, index)) fail(token)
        index += token.length
    }

    private fun peek(): Char {
        skip()
        if (index >= text.length) fail("value")
        return text[index]
    }

    private fun skip() {
        while (index < text.length && text[index].isWhitespace()) index++
    }

    private fun fail(expected: String): Nothing {
        throw IllegalArgumentException("expected $expected at $index")
    }

    private companion object {
        val NUMBER = setOf('+', '-', '.', 'e', 'E') + ('0'..'9').toSet()
    }
}
