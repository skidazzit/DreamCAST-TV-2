package tv.dreamcast.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsBasketball
import androidx.compose.material.icons.filled.SportsFootball
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONException
import java.io.IOException
import java.time.LocalDate
import java.time.Instant
import androidx.compose.runtime.mutableStateMapOf

@Composable
internal fun SportsZonePanel(
    lifecycle: Lifecycle,
    channels: List<Channel>,
    programmes: Map<String, List<Programme>>,
    playingUrl: String?,
    preview: @Composable () -> Unit,
    onPlay: (Channel) -> Unit,
    onHighlightsPlayback: (Boolean) -> Unit
) {
    val feedState = rememberSaveableStateHolder()
    var today by remember { mutableStateOf(LocalDate.now()) }
    var chosenDate by remember { mutableStateOf<LocalDate?>(null) }
    val date = chosenDate ?: today
    val feeds = remember { mutableStateMapOf<LocalDate, SportsFeedSnapshot>() }
    val feed = feeds[date]
    val events = feed?.events
    var feedFailed by remember(date) { mutableStateOf(false) }
    var refreshing by remember(date) { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    val context = LocalContext.current
    val preferences = remember(context) { SportsZonePreferences(context) }
    val api = remember { SportsSchedule() }
    var manualRefreshPending by remember(date, api) { mutableStateOf(false) }
    val settings by preferences.settings.collectAsState(initial = SportsZoneSettings())
    var settingsOpen by remember { mutableStateOf(false) }
    var catalogSports by remember { mutableStateOf(emptyList<String>()) }
    var sport by remember { mutableStateOf<String?>(null) }
    var selected by remember(date) { mutableStateOf<SportsEvent?>(null) }
    var highlights by remember(date) { mutableStateOf<SportsEvent?>(null) }
    var openedLeague by remember { mutableStateOf<SportsLeagueRoute?>(null) }
    val event = selected?.let { selection -> events?.firstOrNull { it.id == selection.id } ?: selection }
    val sports = (defaultSports + catalogSports + events.orEmpty().map { it.sport } + settings.followed.sorted())
        .filter(String::isNotBlank).distinct()
    LaunchedEffect(settings.followed) {
        if (sport !in settings.followed) sport = null
    }

    val requestRefresh = {
        if (!refreshing && !manualRefreshPending) {
            manualRefreshPending = true
            retry++
        }
    }
    val refreshStatus = sportsFeedStatus(feed, refreshing, feedFailed)

    LaunchedEffect(lifecycle, api, date, retry) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                today = LocalDate.now()
                if (chosenDate == null && date != today) break
                refreshing = true
                val forceLiveRefresh = manualRefreshPending
                manualRefreshPending = false
                try {
                    val fetched = api.events(date, forceLiveRefresh = forceLiveRefresh)
                    val previous = feeds[date]?.events.orEmpty().associateBy { it.id }
                    val updated = fetched.map { fresh ->
                        previous[fresh.id]?.takeIf { it.final && !fresh.final } ?: fresh
                    }
                    feeds[date] = SportsFeedSnapshot(updated, Instant.now())
                    feedFailed = false
                } catch (_: IOException) {
                    feedFailed = true
                } catch (_: JSONException) {
                    feedFailed = true
                } finally {
                    refreshing = false
                }
                delay(if (date == LocalDate.now()) 60_000L else 300_000L)
            }
        }
    }
    AppBackHandler(enabled = settingsOpen) { settingsOpen = false }
    highlights?.let { fixture ->
        SportsHighlightsPanel(
            fixture, fixture.kickoffInstant()?.atZone(java.time.ZoneId.systemDefault())?.toLocalDate() ?: date, preferences,
            onBack = { highlights = null },
            onPlayback = onHighlightsPlayback
        )
        return
    }
    if (event != null) {
        SportsBroadcastChannels(
            api, event, channels, programmes, playingUrl,
            preview = preview,
            onBack = { selected = null },
            onPlay = onPlay
        )
        return
    }

    openedLeague?.let { league ->
        SportsLeagueDetailPanel(
            api = api, route = league,
            currentEvents = feeds.values.flatMap { it.events }.filter {
                if (validSharedLeagueId(league.id) && validSharedLeagueId(it.leagueId)) it.leagueId == league.id
                else it.league.equals(league.name, ignoreCase = true) && it.sport.equals(league.sport, ignoreCase = true)
            },
            preview = preview,
            onBack = { openedLeague = null },
            onEvent = { fixture -> if (fixture.completed) highlights = fixture else selected = fixture }
        )
        return
    }

    val palette = LocalTvPalette.current
    val sidebarShape = RoundedCornerShape(16.dp)
    val previewPane: @Composable () -> Unit = {
        Box(Modifier.width(sportsPreviewWidth)) {
            preview()
        }
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LazyColumn(
            Modifier.width(174.dp).fillMaxHeight()
                .background(palette.midnight.copy(alpha = .56f), sidebarShape)
                .border(1.dp, palette.outline, sidebarShape),
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item {
                Text(
                    stringResource(R.string.sports_categories), color = TextGrey, fontSize = 11.sp,
                    modifier = Modifier.padding(start = 9.dp, top = 5.dp)
                )
            }
            item {
                SportsSidebarItem(Icons.Default.Dashboard, stringResource(R.string.sports_all), !settingsOpen && sport == null) {
                    sport = null
                    settingsOpen = false
                    selected = null
                }
            }
            items(sports.filter { it in settings.followed }, key = { it }) { category ->
                val icon = when (category) {
                    "Soccer" -> Icons.Default.SportsSoccer
                    "Basketball" -> Icons.Default.SportsBasketball
                    "American Football" -> Icons.Default.SportsFootball
                    else -> Icons.Default.EmojiEvents
                }
                SportsSidebarItem(icon, category, !settingsOpen && sport == category) {
                    sport = category
                    selected = null
                    settingsOpen = false
                }
            }
            item {
                SportsSidebarItem(Icons.Default.Settings, stringResource(R.string.sports_settings), settingsOpen) {
                    selected = null
                    settingsOpen = true
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (settingsOpen) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.sports_settings), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 26.sp)
                        SportsZoneSettingsPanel(
                            api, preferences, settings, sports,
                            date = date,
                            refreshStatus = refreshStatus,
                            refreshing = refreshing,
                            onRefresh = requestRefresh,
                            onSportsLoaded = { if (it.isNotEmpty()) catalogSports = it }
                        )
                    }
                    previewPane()
                }
            } else {
                feedState.SaveableStateProvider("events") {
                    SportsEventFeed(
                        date = date,
                        feed = feed,
                        events = events.orEmpty().filter { settings.includes(it) && (sport == null || it.sport == sport) },
                        sport = sport,
                        refreshing = refreshing,
                        failed = feedFailed,
                        onDate = { chosenDate = it.takeUnless { it == today } },
                        onRefresh = requestRefresh,
                        preview = previewPane,
                        onEvent = { fixture ->
                            if (fixture.completed) highlights = fixture
                            else selected = fixture
                        },
                        onLeague = { openedLeague = it }
                    )
                }
            }
        }
    }
}

@Composable
private fun SportsSidebarItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    TvNavigationItem(
        onClick = onClick,
        selected = selected,
        modifier = Modifier.fillMaxWidth().heightIn(min = 39.dp),
        padding = PaddingValues(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(
            label,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}
