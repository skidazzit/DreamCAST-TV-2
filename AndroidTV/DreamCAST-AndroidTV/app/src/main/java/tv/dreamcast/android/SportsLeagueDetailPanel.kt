package tv.dreamcast.android

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.json.JSONException

internal data class SportsLeagueRoute(val id: String, val name: String, val sport: String, val badge: String?)
internal data class SportsLeagueSummary(val season: String, val badge: String?)
internal data class SportsStanding(
    val team: String, val badge: String?, val group: String, val rank: String,
    val played: String, val wins: String, val draws: String, val losses: String,
    val difference: String, val points: String
)

internal fun validSharedLeagueId(id: String): Boolean = id.matches(Regex("[0-9]{1,12}"))

/** The current score feed wins over older schedule snapshots, except confirmed finals. */
internal fun mergedLeagueEvents(current: List<SportsEvent>, next: List<SportsEvent>, past: List<SportsEvent>): List<SportsEvent> =
    (current + next + past).groupBy { it.id }.values.map { copies ->
        copies.firstOrNull { it.final } ?: copies.first()
    }

internal fun leagueUpcoming(events: List<SportsEvent>, now: Instant): List<SportsEvent> =
    events.map { it.withKickoffStatus(now) }.filter {
        !it.final && (it.phase == SportsPhase.Live || it.phase == SportsPhase.Upcoming || it.phase == SportsPhase.AwaitingUpdate)
    }.sortedWith(compareBy({ it.kickoffInstant() ?: Instant.MAX }, { it.id })).take(10)

internal fun leagueResults(events: List<SportsEvent>, now: Instant = Instant.now()): List<SportsEvent> =
    events.map { it.withKickoffStatus(now) }.filter { it.completed }.sortedWith(compareByDescending<SportsEvent> { it.kickoffInstant() ?: Instant.MIN }.thenBy { it.id })
        .take(10)

private suspend fun <T> leagueRead(block: suspend () -> T): T? = try {
    block()
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: IOException) {
    null
} catch (_: JSONException) {
    null
}

@Composable
internal fun SportsLeagueDetailPanel(
    api: SportsSchedule,
    route: SportsLeagueRoute,
    currentEvents: List<SportsEvent>,
    preview: @Composable () -> Unit,
    onBack: () -> Unit,
    onEvent: (SportsEvent) -> Unit
) {
    val palette = LocalTvPalette.current
    val backFocus = remember { FocusRequester() }
    var summary by remember(route) { mutableStateOf<SportsLeagueSummary?>(null) }
    var next by remember(route) { mutableStateOf(emptyList<SportsEvent>()) }
    var past by remember(route) { mutableStateOf(emptyList<SportsEvent>()) }
    var sharedStandings by remember(route) { mutableStateOf(emptyList<SportsStanding>()) }
    var espnStandings by remember(route) { mutableStateOf(emptyList<SportsStanding>()) }
    var espnMatches by remember(route) { mutableStateOf(emptyList<EspnMatch>()) }
    val espnLeague = remember(route) { EspnLeague.map(route.name, route.sport) }
    val tableChoice = remember(sharedStandings, espnStandings) { chooseLeagueTable(sharedStandings, espnStandings) }
    val standings = tableChoice.rows
    var loading by remember(route) { mutableStateOf(true) }
    var unavailable by remember(route) { mutableStateOf(false) }
    var partial by remember(route) { mutableStateOf(false) }
    var retry by remember(route) { mutableIntStateOf(0) }
    var now by remember(route) { mutableStateOf(Instant.now()) }
    val merged = remember(currentEvents, next, past) { mergedLeagueEvents(currentEvents, next, past) }
    val upcoming = remember(merged, now, espnMatches) {
        val shared = leagueUpcoming(merged, now)
        val fallback = if (shared.size < 4) missingEspnFixtures(merged, espnMatches) else emptyList()
        leagueUpcoming(shared + fallback, now)
    }
    val latestEvents by rememberUpdatedState(currentEvents)
    val results = remember(merged, now) { leagueResults(merged, now) }
    val groups = remember(standings) { standings.groupBy { it.group } }
    val soccer = route.sport.equals("Soccer", ignoreCase = true)

    AppBackHandler(enabled = true, onBack = onBack)
    LaunchedEffect(route) { backFocus.requestFocus() }
    LaunchedEffect(route) {
        while (true) { now = Instant.now(); delay(60_000) }
    }
    LaunchedEffect(api, route, retry) {
        while (true) {
            loading = true
            val id = leagueRead { api.resolveLeagueId(route) }
            unavailable = id == null
            if (id != null) {
                coroutineScope {
                    val info = async { leagueRead { api.leagueSummary(id) } }
                    val future = async { leagueRead { api.leagueFixtures(id, false) } }
                    val previous = async { leagueRead { api.leagueFixtures(id, true) } }
                    val table = async { if (soccer) leagueRead { api.leagueStandings(id) } else emptyList() }
                    val a = info.await()
                    val b = future.await()
                    val c = previous.await()
                    val d = table.await()
                    if (a != null) summary = a
                    if (b != null) next = b
                    if (c != null) past = c
                    if (d != null) sharedStandings = d
                    partial = a == null || b == null || c == null || d == null
                }
            }
            if (espnLeague != null) {
                coroutineScope {
                    val fallbackTable = async {
                        if (sharedStandings.size < 8) AndroidEspnFallback.standings(espnLeague) else emptyList()
                    }
                    val fallbackMatches = async {
                        val shared = mergedLeagueEvents(latestEvents, next, past)
                        if (leagueUpcoming(shared, Instant.now()).size < 4) AndroidEspnFallback.matches(espnLeague, route)
                        else emptyList()
                    }
                    val newTable = fallbackTable.await()
                    val newMatches = fallbackMatches.await()
                    if (newTable.isNotEmpty() || sharedStandings.size >= 8) espnStandings = newTable
                    espnMatches = newMatches
                }
            }
            loading = false
            delay(300_000)
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().background(palette.midnight).padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 18.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ChannelLogo(summary?.badge ?: route.badge, Modifier.size(58.dp), showBackground = false)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(route.name, color = TextWhite, fontSize = 25.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    Text(
                        listOf(route.sport, summary?.season.orEmpty()).filter(String::isNotBlank).joinToString(" • "),
                        color = TextGrey, fontSize = 15.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvActionButton(onClick = { retry++ }, enabled = !loading) {
                            Text(stringResource(R.string.sports_feed_refresh))
                        }
                        TvActionButton(onClick = onBack, modifier = Modifier.focusRequester(backFocus)) {
                            Text(stringResource(R.string.sports_match_back))
                        }
                    }
                }
                Box(Modifier.width(sportsPreviewWidth)) { preview() }
            }
        }
        if (loading) item { Text(stringResource(R.string.sports_loading), color = TextGrey) }
        if (unavailable || partial) item {
            Text(stringResource(R.string.sports_league_partial), color = TextGrey, fontSize = 12.sp)
        }
        item { LeagueSectionTitle(stringResource(R.string.sports_league_upcoming)) }
        if (upcoming.isEmpty() && !loading) item { LeagueEmpty() }
        fixtureRows("upcoming", upcoming, onEvent)
        item { LeagueSectionTitle(stringResource(R.string.sports_league_results)) }
        if (results.isEmpty() && !loading) item { LeagueEmpty() }
        fixtureRows("result", results, onEvent)
        item { LeagueSectionTitle(stringResource(R.string.sports_league_standings)) }
        if (standings.isEmpty() && !loading) {
            if (!soccer && espnLeague == null) item {
                Text(stringResource(R.string.sports_league_table_unsupported), color = TextGrey, fontSize = 13.sp)
            } else item { LeagueEmpty() }
        }
        val recordColumns = tableChoice.source == "ESPN" && espnLeague?.recordColumns == true
        val drawLabel = when {
            tableChoice.source == "ESPN" && espnLeague?.sport == "hockey" -> "OTL"
            tableChoice.source == "ESPN" && espnLeague?.sport == "football" -> "T"
            else -> "D"
        }
        if (standings.isNotEmpty()) {
            item {
                Text(stringResource(R.string.sports_league_source, tableChoice.source) +
                    (if (tableChoice.source == "DreamCAST" && standings.size <= 5) " • " + stringResource(R.string.sports_league_table_partial) else ""),
                    color = TextGrey, fontSize = 12.sp)
            }
        }
        groups.forEach { (group, rows) ->
            val tableColor = lerp(palette.midnight, palette.raised, .55f)
            item(key = "header:" + group) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 10.dp)
                        .background(tableColor, RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (group.isNotBlank()) LeagueSectionTitle(group)
                    StandingColumns(
                        "#", "Team",
                        listOf("P", "W", drawLabel, "L", if (recordColumns) "PCT" else "GD", if (recordColumns) "GB" else "Pts"),
                        null, header = true
                    )
                }
            }
            items(rows, key = { "table:" + group + ":" + it.team }) { row ->
                Column(Modifier.fillMaxWidth().background(tableColor).padding(horizontal = 12.dp)) {
                    HorizontalDivider(color = palette.outline.copy(alpha = .4f))
                    Box(Modifier.fillMaxWidth().tvControlFocus().focusable().padding(vertical = 5.dp)) {
                        StandingColumns(row.rank, row.team, listOf(row.played, row.wins, row.draws, row.losses, row.difference, row.points), row.badge)
                    }
                }
            }
        }
        item { LeagueSectionTitle(stringResource(R.string.sports_league_highlights)) }
        if (results.isEmpty() && !loading) item { LeagueEmpty() }
        items(results, key = { "highlight:" + it.id }) { event ->
            TvNavigationItem(onClick = { onEvent(event) }, modifier = Modifier.fillMaxWidth(),
                restingFill = palette.raised, padding = PaddingValues(8.dp)) {
                ChannelLogo(event.homeBadge, Modifier.size(24.dp), showBackground = false)
                Text(event.name, Modifier.weight(1f), fontSize = 14.sp, maxLines = 2)
                Text(stringResource(R.string.sports_highlights_title), fontSize = 12.sp, color = TextGrey)
            }
        }
    }
}

@Composable
private fun LeagueSectionTitle(value: String) {
    Text(value, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))
}
@Composable
private fun LeagueEmpty() {
    Text(stringResource(R.string.sports_league_no_data), color = TextGrey, fontSize = 13.sp)
}

private fun LazyListScope.fixtureRows(section: String, events: List<SportsEvent>, onEvent: (SportsEvent) -> Unit) {
    items(events.chunked(2), key = { "$section:${it.first().id}" }) { matches ->
        Row(
            Modifier.fillMaxWidth().padding(top = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            matches.forEach { event ->
                key(event.id) {
                    val action = if (event.id.startsWith("espn:")) null else ({ onEvent(event) })
                    LeagueFixtureCard(event, Modifier.weight(1f), action)
                }
            }
            if (matches.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun LeagueFixtureCard(event: SportsEvent, modifier: Modifier, onClick: (() -> Unit)?) {
    val palette = LocalTvPalette.current
    val kickoff = event.kickoffInstant()?.atZone(ZoneId.systemDefault())?.let {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(it)
    } ?: event.time.ifBlank { event.date }.ifBlank { stringResource(R.string.sports_tbd) }
    val score = event.homeScore.takeIf { !event.completionOverdue && it.isNotBlank() && event.awayScore.isNotBlank() }
        ?.let { stringResource(R.string.sports_score, it, event.awayScore) }
    val content: @Composable RowScope.() -> Unit = {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (event.homeTeam.isBlank() && event.awayTeam.isBlank()) {
                Text(event.name, fontSize = 13.sp, color = TextWhite, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                LeagueFixtureTeam(event.homeTeam, event.homeBadge)
                LeagueFixtureTeam(event.awayTeam, event.awayBadge)
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(score ?: kickoff, color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                stringResource(event.phase.label),
                color = if (event.phase == SportsPhase.Live) palette.accent else TextGrey,
                fontSize = 11.sp, maxLines = 1
            )
        }
    }
    val card = modifier.heightIn(min = 62.dp)
    val shape = RoundedCornerShape(10.dp)
    val fill = lerp(palette.midnight, palette.raised, .9f)
    if (onClick != null) {
        TvNavigationItem(onClick = onClick, modifier = card, shape = shape, restingFill = fill, padding = PaddingValues(8.dp)) {
            content()
        }
    } else {
        Row(
            card.background(fill, shape).tvControlFocus(shape).focusable().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
private fun LeagueFixtureTeam(name: String, badge: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ChannelLogo(badge, Modifier.size(19.dp), showBackground = false)
        Text(name.ifBlank { "–" }, fontSize = 13.sp, color = TextWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StandingColumns(rank: String, team: String, values: List<String>, badge: String?, header: Boolean = false) {
    val color = if (header) TextGrey else TextWhite
    val weight = if (header) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth().heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(rank.ifBlank { "–" }, Modifier.width(25.dp), fontSize = 12.sp, color = color, fontWeight = weight,
            textAlign = TextAlign.Center)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!header) ChannelLogo(badge, Modifier.size(16.dp), showBackground = false)
            Text(team, fontSize = 13.sp, color = color, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        values.forEachIndexed { index, value ->
            Text(value.ifBlank { "–" }, Modifier.width(34.dp), fontSize = 12.sp, color = color,
                fontWeight = if (index == values.lastIndex) FontWeight.Bold else weight, textAlign = TextAlign.Center)
        }
    }
}
