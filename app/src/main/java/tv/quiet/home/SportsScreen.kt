@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package tv.quiet.home

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ScoreStrip(cards: List<ScoreCard>, modifier: Modifier = Modifier) {
    if (cards.isEmpty()) return
    BoxWithConstraints(modifier.padding(top = 18.dp)) {
        val columns = ((maxWidth + 14.dp) / 224.dp).toInt().coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            cards.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { card -> ScoreChip(card) }
                }
            }
        }
    }
}

@Composable
private fun ScoreChip(card: ScoreCard) {
    val sport = sportLabel(card.leagueId)
    val race = card.homeId.isEmpty() && card.homeAbbr.isEmpty()
    Column(Modifier.width(210.dp)) {
        if (sport.isNotEmpty()) {
            TextShadow(text = sport, size = 13, weight = FontWeight.Medium, color = InkMuted)
            Spacer(Modifier.height(2.dp))
        }
        if (race) {
            TextShadow(text = card.awayAbbr, size = 18, weight = FontWeight.Medium, color = Ink)
        } else {
            ScoreLine(card.awayAbbr, if (card.kind == ScoreKind.Upcoming) "" else card.awayScore)
            ScoreLine(card.homeAbbr, if (card.kind == ScoreKind.Upcoming) "" else card.homeScore)
        }
        TextShadow(
            text = card.line,
            size = 14,
            weight = FontWeight.Normal,
            color = InkMuted,
        )
    }
}

@Composable
private fun ScoreLine(abbr: String, score: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextShadow(text = abbr, size = 18, weight = FontWeight.Medium, color = Ink)
        if (score.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            TextShadow(text = score, size = 18, weight = FontWeight.Medium, color = Ink)
        }
    }
}

@Composable
fun SportsScreen(
    followed: List<String>,
    onFollowed: (List<String>) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    var leagueIndex by remember { mutableIntStateOf(0) }
    var eventIndex by remember { mutableIntStateOf(-1) }
    var conferenceIndex by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var conferences by remember { mutableStateOf<List<SportsConference>>(emptyList()) }
    var eventCards by remember { mutableStateOf<List<ScoreCard>>(emptyList()) }
    var eventLoading by remember { mutableStateOf(false) }
    var eventFailed by remember { mutableStateOf(false) }
    var eventAttempt by remember { mutableIntStateOf(0) }
    var loadedEvent by remember { mutableIntStateOf(-1) }
    val league = SPORT_LEAGUES[leagueIndex]
    val leagueFocus = remember { List(SPORT_LEAGUES.size) { FocusRequester() } }
    val eventFocus = remember { List(SPORT_EVENTS.size) { FocusRequester() } }
    var known by remember { mutableStateOf<Map<String, SportsTeam>>(emptyMap()) }
    val followedLeagues = remember(followed) {
        followed.filter { followedEventId(it) == null }.map { it.substringBefore(':') }.distinct()
    }
    val eventGameFocus = remember(eventCards.size, eventIndex) {
        List(eventCards.size) { FocusRequester() }
    }

    LaunchedEffect(Unit) {
        delay(40)
        runCatching { leagueFocus[0].requestFocus() }
    }
    LaunchedEffect(followedLeagues) {
        val loaded = withContext(Dispatchers.IO) {
            followedLeagues.mapNotNull { id ->
                val item = SPORT_LEAGUES.firstOrNull { it.id == id } ?: return@mapNotNull null
                runCatching { SportsCatalog.conferences(item) }.getOrNull()
            }.flatten()
        }
        val teams = loaded.flatMap { it.teams }.associateBy { it.key }
        if (teams.isNotEmpty()) known = known + teams
    }
    LaunchedEffect(leagueIndex, attempt) {
        conferenceIndex = 0
        loading = true
        failed = false
        conferences = emptyList()
        val loaded = withContext(Dispatchers.IO) {
            runCatching { SportsCatalog.conferences(league) }.getOrNull()
        }
        if (loaded == null) {
            failed = true
            conferences = emptyList()
        } else {
            conferences = loaded
        }
        loading = false
    }
    LaunchedEffect(conferences) {
        val teams = conferences.flatMap { it.teams }.associateBy { it.key }
        if (teams.isNotEmpty()) known = known + teams
    }
    LaunchedEffect(eventIndex, eventAttempt) {
        val event = SPORT_EVENTS.getOrNull(eventIndex)
        if (event == null) {
            eventCards = emptyList()
            eventLoading = false
            eventFailed = false
            loadedEvent = -1
            return@LaunchedEffect
        }
        eventCards = emptyList()
        eventLoading = true
        eventFailed = false
        val hour24 = DateFormat.is24HourFormat(context)
        val locale = Locale.getDefault()
        val loaded = withContext(Dispatchers.IO) {
            try {
                loadEventCards(event.id, hour24 = hour24, locale = locale)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
        }
        if (loaded == null) {
            eventFailed = true
            eventCards = emptyList()
        } else {
            eventFailed = false
            eventCards = loaded
        }
        loadedEvent = eventIndex
        eventLoading = false
    }

    val showConferences = conferences.any { it.name.isNotBlank() }
    val selectedConference = conferences.getOrNull(conferenceIndex.coerceAtMost(conferences.lastIndex.coerceAtLeast(0)))
    val teams = selectedConference?.teams.orEmpty().sortedWith(
        compareBy<SportsTeam> { if (it.key in followed) 0 else 1 }.thenBy { it.name.lowercase() },
    )
    val hasFollowed = followed.any { followedEventId(it) != null || known[it] != null }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(36.dp),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xD0101012))
                .padding(horizontal = 28.dp, vertical = 24.dp),
        ) {
            androidx.compose.foundation.text.BasicText(
                text = stringResource(R.string.sports_title),
                style = TextStyle(
                    color = Ink,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 28.sp,
                ),
            )
            if (hasFollowed) {
                Spacer(Modifier.height(16.dp))
                androidx.compose.foundation.text.BasicText(
                    text = stringResource(R.string.following),
                    style = TextStyle(
                        color = InkMuted,
                        fontFamily = Inter,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                    ),
                )
                Spacer(Modifier.height(8.dp))
                ChipRow {
                    val seenEvents = HashSet<String>()
                    followed.forEach { key ->
                        val eventId = followedEventId(key)
                        val event = eventId?.let { sportEvent(it) }
                        if (eventId != null && !seenEvents.add(eventId)) return@forEach
                        val team = if (event != null) {
                            SportsTeam("event", event.id, "", event.label)
                        } else {
                            known[key]
                        }
                        if (team == null) return@forEach
                        TeamChip(
                            team = team,
                            followed = true,
                            onClick = {
                                onFollowed(
                                    if (eventId != null) {
                                        followed.filter { followedEventId(it) != eventId }
                                    } else {
                                        followed.filterNot { it == key }
                                    },
                                )
                            },
                            modifier = Modifier.width(220.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            ChipRow {
                SPORT_EVENTS.forEachIndexed { index, item ->
                    val downGame = eventGameFocus.firstOrNull()
                    SportsChip(
                        text = item.label,
                        selected = followed.any { followedEventId(it) == item.id },
                        onClick = {
                            eventIndex = index
                            val key = eventKey(item.id)
                            val on = followed.any { followedEventId(it) == item.id }
                            onFollowed(
                                if (on) followed.filter { followedEventId(it) != item.id } else followed + key,
                            )
                        },
                        onFocus = { if (eventIndex != index) eventIndex = index },
                        modifier = Modifier
                            .focusRequester(eventFocus[index])
                            .focusProperties {
                                if (eventIndex == index && downGame != null) down = downGame
                            },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            ChipRow {
                SPORT_LEAGUES.forEachIndexed { index, item ->
                    SportsChip(
                        text = item.label,
                        selected = eventIndex < 0 && index == leagueIndex,
                        onClick = {
                            eventIndex = -1
                            leagueIndex = index
                        },
                        onFocus = {
                            if (eventIndex >= 0) eventIndex = -1
                            if (leagueIndex != index) leagueIndex = index
                        },
                        modifier = Modifier.focusRequester(leagueFocus[index]),
                    )
                }
            }
            if (eventIndex < 0 && showConferences) {
                Spacer(Modifier.height(12.dp))
                ChipRow {
                    conferences.forEachIndexed { index, conference ->
                        SportsChip(
                            text = conference.name,
                            selected = index == conferenceIndex,
                            onClick = { conferenceIndex = index },
                            onFocus = { if (conferenceIndex != index) conferenceIndex = index },
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            when {
                eventIndex >= 0 && (eventLoading || loadedEvent != eventIndex) -> androidx.compose.foundation.text.BasicText(
                    text = stringResource(R.string.sports_games_loading),
                    style = TextStyle(color = InkMuted, fontFamily = Inter, fontSize = 18.sp),
                )
                eventIndex >= 0 && eventFailed -> Column {
                    androidx.compose.foundation.text.BasicText(
                        text = stringResource(R.string.sports_games_failed),
                        style = TextStyle(color = Ink, fontFamily = Inter, fontSize = 18.sp),
                    )
                    Spacer(Modifier.height(12.dp))
                    SportsTextButton(stringResource(R.string.retry)) { eventAttempt++ }
                }
                eventIndex >= 0 && eventCards.isEmpty() -> androidx.compose.foundation.text.BasicText(
                    text = stringResource(R.string.sports_games_empty),
                    style = TextStyle(color = InkMuted, fontFamily = Inter, fontSize = 18.sp),
                )
                eventIndex >= 0 -> EventGameList(
                    cards = eventCards,
                    upTarget = eventFocus.getOrNull(eventIndex),
                    downTarget = leagueFocus.getOrNull(leagueIndex),
                    focus = eventGameFocus,
                    modifier = Modifier.weight(1f),
                )
                loading -> androidx.compose.foundation.text.BasicText(
                    text = stringResource(R.string.sports_loading),
                    style = TextStyle(color = InkMuted, fontFamily = Inter, fontSize = 18.sp),
                )
                failed -> Column {
                    androidx.compose.foundation.text.BasicText(
                        text = stringResource(R.string.sports_failed),
                        style = TextStyle(color = Ink, fontFamily = Inter, fontSize = 18.sp),
                    )
                    Spacer(Modifier.height(12.dp))
                    SportsTextButton(stringResource(R.string.retry)) { attempt++ }
                }
                teams.isEmpty() -> androidx.compose.foundation.text.BasicText(
                    text = stringResource(R.string.sports_empty),
                    style = TextStyle(color = InkMuted, fontFamily = Inter, fontSize = 18.sp),
                )
                else -> TeamGrid(
                    teams = teams,
                    followed = followed.toSet(),
                    onToggle = { team ->
                        val next = if (team.key in followed) {
                            followed.filterNot { it == team.key }
                        } else {
                            followed + team.key
                        }
                        onFollowed(next)
                    },
                )
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = { content() },
    )
}

@Composable
private fun EventGameList(
    cards: List<ScoreCard>,
    upTarget: FocusRequester?,
    downTarget: FocusRequester?,
    focus: List<FocusRequester>,
    modifier: Modifier = Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        cards.forEachIndexed { index, card ->
            val requester = focus.getOrNull(index)
            EventGameRow(
                card = card,
                modifier = Modifier
                    .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                    .focusProperties {
                        if (index == 0 && upTarget != null) up = upTarget
                        if (index == cards.lastIndex && downTarget != null) down = downTarget
                    },
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun EventGameRow(card: ScoreCard, modifier: Modifier = Modifier) {
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    val color = if (focused) Color.Black else Ink
    val muted = if (focused) Color.Black.copy(alpha = 0.7f) else InkMuted
    Column(
        modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoView)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) scope.launch { bringIntoView.bringIntoView() }
            }
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) Ink else Color.White.copy(alpha = 0.08f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        EventSide(card.awayAbbr, if (card.kind == ScoreKind.Upcoming) "" else card.awayScore, color)
        if (card.homeAbbr.isNotEmpty()) {
            EventSide(card.homeAbbr, if (card.kind == ScoreKind.Upcoming) "" else card.homeScore, color)
        }
        androidx.compose.foundation.text.BasicText(
            text = card.line,
            style = TextStyle(color = muted, fontFamily = Inter, fontSize = 14.sp),
        )
    }
}

@Composable
private fun EventSide(abbr: String, score: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.text.BasicText(
            text = abbr,
            style = TextStyle(
                color = color,
                fontFamily = Inter,
                fontWeight = FontWeight.Medium,
                fontSize = 18.sp,
            ),
        )
        if (score.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            androidx.compose.foundation.text.BasicText(
                text = score,
                style = TextStyle(
                    color = color,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 18.sp,
                ),
            )
        }
    }
}

@Composable
private fun TeamGrid(
    teams: List<SportsTeam>,
    followed: Set<String>,
    onToggle: (SportsTeam) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = (maxWidth / 210.dp).toInt().coerceIn(3, 6)
        val tileWidth = (maxWidth - 10.dp * (columns - 1)) / columns
        Column(Modifier.verticalScroll(rememberScrollState())) {
            teams.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { team ->
                        TeamChip(
                            team = team,
                            followed = team.key in followed,
                            onClick = { onToggle(team) },
                            modifier = Modifier.width(tileWidth),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun TeamChip(
    team: SportsTeam,
    followed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .bringIntoViewRequester(bringIntoView)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) scope.launch { bringIntoView.bringIntoView() }
            }
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    focused -> Ink
                    followed -> Color.White.copy(alpha = 0.16f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            androidx.compose.foundation.text.BasicText(
                text = team.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = if (focused) Color.Black else Ink,
                    fontFamily = Inter,
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp,
                ),
            )
            if (team.abbreviation.isNotEmpty()) {
                androidx.compose.foundation.text.BasicText(
                    text = team.abbreviation,
                    style = TextStyle(
                        color = if (focused) Color.Black.copy(alpha = 0.7f) else InkMuted,
                        fontFamily = Inter,
                        fontSize = 13.sp,
                    ),
                )
            }
        }
        if (followed) {
            MarkCheck(
                color = if (focused) Color.Black else Ink,
                modifier = Modifier.padding(start = 10.dp).size(16.dp),
            )
        }
    }
}

@Composable
private fun SportsChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit = {},
) {
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .bringIntoViewRequester(bringIntoView)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) {
                    onFocus()
                    scope.launch { bringIntoView.bringIntoView() }
                }
            }
            .clip(RoundedCornerShape(999.dp))
            .border(
                width = if (selected && !focused) 1.dp else 0.dp,
                color = Ink.copy(alpha = 0.7f),
                shape = RoundedCornerShape(999.dp),
            )
            .background(if (focused) Ink else Color.White.copy(alpha = 0.1f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        androidx.compose.foundation.text.BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(
                color = if (focused) Color.Black else Ink,
                fontFamily = Inter,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
            ),
        )
    }
}

@Composable
private fun SportsTextButton(text: String, onClick: () -> Unit) {
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .bringIntoViewRequester(bringIntoView)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) scope.launch { bringIntoView.bringIntoView() }
            }
            .clip(RoundedCornerShape(999.dp))
            .background(if (focused) Ink else Color.White.copy(alpha = 0.14f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        androidx.compose.foundation.text.BasicText(
            text = text,
            style = TextStyle(
                color = if (focused) Color.Black else Ink,
                fontFamily = Inter,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
            ),
        )
    }
}

@Composable
internal fun MarkCheck(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(
            width = 2.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val path = Path().apply {
            moveTo(size.width * 0.18f, size.height * 0.52f)
            lineTo(size.width * 0.42f, size.height * 0.78f)
            lineTo(size.width * 0.84f, size.height * 0.28f)
        }
        drawPath(path, color, style = stroke)
    }
}
