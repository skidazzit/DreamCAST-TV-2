package tv.dreamcast.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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

internal fun leagueResults(events: List<SportsEvent>): List<SportsEvent> =
    events.filter { it.final }.sortedWith(compareByDescending<SportsEvent> { it.kickoffInstant() ?: Instant.MIN }.thenBy { it.id })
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
    val results = remember(merged) { leagueResults(merged) }
    val groups = remember(standings) { standings.groupBy { it.group } }
    val soccer = route.sport.equals("Soccer", ignoreCase = true)

    AppBackHandler(enabled = true, onBack = onBack)
    LaunchedEffect(route) { backFocus.requestFocus() }
    LaunchedEffect(route) {
        while (true) { now = Instant.now(); delay(15_000) }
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

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChannelLogo(summary?.badge ?: route.badge, Modifier.size(52.dp), showBackground = false)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(route.name, color = TextWhite, fontSize = 25.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Text(listOf(route.sport, summary?.season.orEmpty()).filter(String::isNotBlank).joinToString(" • "),
                    color = TextGrey, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvActionButton(onClick = onBack, modifier = Modifier.focusRequester(backFocus)) {
                        Text(stringResource(R.string.sports_match_back))
                    }
                    TvActionButton(onClick = { retry++ }, enabled = !loading) {
                        Text(stringResource(R.string.sports_feed_refresh))
                    }
                }
            }
            Box(Modifier.width(sportsPreviewWidth)) { preview() }
        }
        if (loading) Text(stringResource(R.string.sports_loading), color = TextGrey)
        if (unavailable || partial) Text(stringResource(R.string.sports_league_partial), color = TextGrey, fontSize = 12.sp)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { LeagueSectionTitle(stringResource(R.string.sports_league_upcoming)) }
            if (upcoming.isEmpty() && !loading) item { LeagueEmpty() }
            items(upcoming, key = { "upcoming:" + it.id }) { event ->
                if (event.id.startsWith("espn:")) EspnLeagueMatchRow(event)
                else LeagueMatchRow(event) { onEvent(event) }
            }
            item { LeagueSectionTitle(stringResource(R.string.sports_league_results)) }
            if (results.isEmpty() && !loading) item { LeagueEmpty() }
            items(results, key = { "result:" + it.id }) { event ->
                LeagueMatchRow(event) { onEvent(event) }
            }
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
                if (group.isNotBlank()) item(key = "group:" + group) { LeagueSectionTitle(group) }
                item(key = "header:" + group) {
                    StandingColumns("#", "Team", listOf("P", "W", drawLabel, "L", if (recordColumns) "PCT" else "GD", if (recordColumns) "GB" else "Pts"), null)
                }
                items(rows, key = { "table:" + group + ":" + it.team }) { row ->
                    var focused by remember { mutableStateOf(false) }
                    Box(Modifier.fillMaxWidth().background(palette.raised, RoundedCornerShape(6.dp))
                        .border(1.dp, if (focused) palette.accent else palette.outline, RoundedCornerShape(6.dp))
                        .onFocusChanged { focused = it.isFocused }.focusable().padding(6.dp)) {
                        StandingColumns(row.rank, row.team, listOf(row.played, row.wins, row.draws, row.losses, row.difference, row.points), row.badge)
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
}

@Composable
private fun LeagueSectionTitle(value: String) {
    Text(value, color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))
}
@Composable
private fun LeagueEmpty() {
    Text(stringResource(R.string.sports_league_no_data), color = TextGrey, fontSize = 13.sp)
}

@Composable
private fun LeagueMatchRow(event: SportsEvent, onClick: () -> Unit) {
    val palette = LocalTvPalette.current
    val kickoff = event.kickoffInstant()?.atZone(ZoneId.systemDefault())?.let {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(it)
    } ?: event.date
    TvNavigationItem(onClick = onClick, modifier = Modifier.fillMaxWidth(),
        restingFill = palette.raised, padding = PaddingValues(8.dp), arrangement = Arrangement.spacedBy(8.dp)) {
        ChannelLogo(event.homeBadge, Modifier.size(32.dp), showBackground = false)
        ChannelLogo(event.awayBadge, Modifier.size(32.dp), showBackground = false)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(event.name, fontSize = 14.sp, maxLines = 2)
            Text(kickoff, fontSize = 11.sp, color = TextGrey)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (event.homeScore.isNotBlank() && event.awayScore.isNotBlank()) {
                Text(event.homeScore + " – " + event.awayScore, fontWeight = FontWeight.Bold)
            }
            Text(stringResource(event.phase.label) + " • DreamCAST", color = if (event.phase == SportsPhase.Live) palette.accent else TextGrey, fontSize = 11.sp)
        }
    }
}

/** Read-only ESPN row, like tvOS. No ESPN ID is sent to DreamCAST channel matching. */
@Composable
private fun EspnLeagueMatchRow(event: SportsEvent) {
    val palette = LocalTvPalette.current
    var focused by remember(event.id) { mutableStateOf(false) }
    val kickoff = event.kickoffInstant()?.atZone(ZoneId.systemDefault())?.let {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(it)
    } ?: event.date
    Row(Modifier.fillMaxWidth().background(palette.raised, RoundedCornerShape(6.dp))
        .border(1.dp, if (focused) palette.accent else palette.outline, RoundedCornerShape(6.dp))
        .onFocusChanged { focused = it.isFocused }.focusable().padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChannelLogo(event.homeBadge, Modifier.size(32.dp), showBackground = false)
        ChannelLogo(event.awayBadge, Modifier.size(32.dp), showBackground = false)
        Column(Modifier.weight(1f)) {
            Text(event.name, fontSize = 14.sp, color = TextWhite, maxLines = 2)
            Text(kickoff, fontSize = 11.sp, color = TextGrey)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (event.homeScore.isNotBlank() && event.awayScore.isNotBlank()) {
                Text(event.homeScore + " – " + event.awayScore, color = TextWhite, fontWeight = FontWeight.Bold)
            }
            Text(stringResource(event.phase.label) + " • ESPN", fontSize = 11.sp,
                color = if (event.phase == SportsPhase.Live) palette.accent else TextGrey)
        }
    }
}

@Composable
private fun StandingColumns(rank: String, team: String, values: List<String>, badge: String?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(rank.ifBlank { "–" }, Modifier.width(30.dp), fontSize = 12.sp, color = TextGrey)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (badge != null) ChannelLogo(badge, Modifier.size(22.dp), showBackground = false)
            Text(team, fontSize = 13.sp, maxLines = 2)
        }
        values.forEachIndexed { index, value ->
            Text(value.ifBlank { "–" }, Modifier.width(35.dp), fontSize = 12.sp,
                color = TextWhite, fontWeight = if (index == 5) FontWeight.Bold else FontWeight.Normal,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
