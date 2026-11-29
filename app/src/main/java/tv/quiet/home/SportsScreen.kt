@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package tv.quiet.home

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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var leagueIndex by remember { mutableIntStateOf(0) }
    var conferenceIndex by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var conferences by remember { mutableStateOf<List<SportsConference>>(emptyList()) }
    val league = SPORT_LEAGUES[leagueIndex]
    val leagueFocus = remember { List(SPORT_LEAGUES.size) { FocusRequester() } }

    LaunchedEffect(Unit) {
        delay(40)
        runCatching { leagueFocus[0].requestFocus() }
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

    val showConferences = conferences.any { it.name.isNotBlank() }
    val selectedConference = conferences.getOrNull(conferenceIndex.coerceAtMost(conferences.lastIndex.coerceAtLeast(0)))
    val teams = selectedConference?.teams.orEmpty()

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 48.dp, vertical = 32.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    androidx.compose.foundation.text.BasicText(
                        text = stringResource(R.string.sports_title),
                        style = TextStyle(
                            color = Ink,
                            fontFamily = Inter,
                            fontWeight = FontWeight.Medium,
                            fontSize = 28.sp,
                        ),
                    )
                    Spacer(Modifier.height(4.dp))
                    androidx.compose.foundation.text.BasicText(
                        text = stringResource(R.string.sports_hint),
                        style = TextStyle(color = InkMuted, fontFamily = Inter, fontSize = 15.sp),
                    )
                }
                SportsTextButton(stringResource(R.string.done), onClose)
            }
            Spacer(Modifier.height(18.dp))
            ChipRow {
                SPORT_LEAGUES.forEachIndexed { index, item ->
                    SportsChip(
                        text = item.label,
                        selected = index == leagueIndex,
                        onClick = { leagueIndex = index },
                        onFocus = { if (leagueIndex != index) leagueIndex = index },
                        modifier = Modifier.focusRequester(leagueFocus[index]),
                    )
                }
            }
            if (showConferences) {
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
            androidx.compose.foundation.text.BasicText(
                text = team.abbreviation,
                style = TextStyle(
                    color = if (focused) Color.Black.copy(alpha = 0.7f) else InkMuted,
                    fontFamily = Inter,
                    fontSize = 13.sp,
                ),
            )
        }
        if (followed) {
            Box(
                Modifier
                    .padding(start = 8.dp)
                    .width(8.dp)
                    .height(8.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (focused) Color.Black else Ink),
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
