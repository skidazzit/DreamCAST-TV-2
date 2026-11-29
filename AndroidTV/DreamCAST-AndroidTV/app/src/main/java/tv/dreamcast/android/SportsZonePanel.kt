package tv.dreamcast.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun SportsZonePanel(
    lifecycle: Lifecycle,
    channels: List<Channel>,
    playingUrl: String?,
    onPlay: (Channel) -> Unit
) {
    val api = remember { SportsSchedule() }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var events by remember(date) { mutableStateOf<List<SportsEvent>?>(null) }
    var feedFailed by remember(date) { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var sport by remember(date) { mutableStateOf<String?>(null) }
    var selected by remember(date) { mutableStateOf<SportsEvent?>(null) }
    val event = selected?.let { selection -> events?.firstOrNull { it.id == selection.id } ?: selection }
    val categories = remember(events) { events.orEmpty().map { it.sport }.filter(String::isNotBlank).distinct().sorted() }

    LaunchedEffect(lifecycle, date, retry) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                try {
                    val fetched = api.events(date)
                    val previous = events.orEmpty().associateBy { it.id }
                    events = fetched.map { fresh ->
                        previous[fresh.id]?.takeIf { it.final && !fresh.final } ?: fresh
                    }
                    feedFailed = false
                } catch (_: IOException) {
                    feedFailed = true
                } catch (_: JSONException) {
                    feedFailed = true
                }
                delay(300_000L)
            }
        }
    }
    AppBackHandler(enabled = event != null) { selected = null }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(event?.name ?: stringResource(R.string.sports_zone), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 26.sp)
        if (event != null) {
            TvActionButton(onClick = { selected = null }) { Text(stringResource(R.string.sports_back_to_events)) }
            BroadcastChannels(api, event, channels, playingUrl, onPlay)
        } else {
            val locale = LocalConfiguration.current.locales[0]
            val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
            val today = LocalDate.now()
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(today.minusDays(1), today, today.plusDays(1))) { day ->
                    TvFilterChip(selected = date == day, onClick = { date = day }, label = { Text(formatter.format(day)) })
                }
            }
            if (categories.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        TvFilterChip(selected = sport == null, onClick = { sport = null }, label = { Text(stringResource(R.string.sports_all)) })
                    }
                    items(categories, key = { it }) { category ->
                        TvFilterChip(selected = sport == category, onClick = { sport = category }, label = { Text(category) })
                    }
                }
            }
            if (feedFailed) {
                Row(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.sports_unavailable), Modifier.weight(1f), color = TextGrey)
                    TvActionButton(onClick = { retry++ }) { Text(stringResource(R.string.sports_retry), maxLines = 1) }
                }
            }
            val visible = events.orEmpty().filter { sport == null || it.sport == sport }
            if (events == null && !feedFailed) {
                Text(stringResource(R.string.sports_loading), color = TextGrey)
            } else if (visible.isEmpty() && !feedFailed) {
                Text(stringResource(R.string.sports_empty), color = TextGrey)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                items(visible, key = { it.id }) { fixture ->
                    val score = if (fixture.homeScore.isNotBlank() && fixture.awayScore.isNotBlank()) {
                        stringResource(R.string.sports_score, fixture.homeScore, fixture.awayScore)
                    } else ""
                    CatalogRow(fixture.name, listOf(fixture.league, score, fixture.status)
                        .filter(String::isNotBlank).joinToString(" · "), false) { selected = fixture }
                }
            }
        }
    }
}

@Composable
private fun BroadcastChannels(
    api: SportsSchedule,
    event: SportsEvent,
    channels: List<Channel>,
    playingUrl: String?,
    onPlay: (Channel) -> Unit
) {
    var broadcasters by remember(event.id) { mutableStateOf<List<String>?>(null) }
    var failed by remember(event.id) { mutableStateOf(false) }
    var matches by remember(event.id, channels) { mutableStateOf<List<Channel>?>(null) }
    LaunchedEffect(event.id) {
        try {
            broadcasters = api.broadcasters(event.id)
        } catch (_: IOException) {
            failed = true
        } catch (_: JSONException) {
            failed = true
        }
    }
    LaunchedEffect(broadcasters, channels) {
        val networks = broadcasters ?: return@LaunchedEffect
        matches = withContext(Dispatchers.Default) { matchingBroadcastChannels(networks, channels) }
    }

    val names = broadcasters
    val entries = matches
    when {
        failed -> Text(stringResource(R.string.sports_broadcast_unavailable), color = TextGrey)
        names == null || entries == null -> Text(stringResource(R.string.sports_broadcast_loading), color = TextGrey)
        names.isEmpty() -> Text(stringResource(R.string.sports_broadcast_empty), color = TextGrey)
        else -> {
            Text(names.joinToString(" · "), color = TextGrey, maxLines = 2)
            if (entries.isEmpty()) Text(stringResource(R.string.sports_no_channel_match), color = TextGrey)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(entries, key = { it.url }) { channel ->
                    CatalogRow(channel.name, channel.group, channel.url == playingUrl) { onPlay(channel) }
                }
            }
        }
    }
}
