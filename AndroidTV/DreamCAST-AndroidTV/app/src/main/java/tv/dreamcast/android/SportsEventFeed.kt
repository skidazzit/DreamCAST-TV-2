package tv.dreamcast.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.key.*
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val sportsPreviewWidth = 290.dp

internal data class SportsFeedSnapshot(val events: List<SportsEvent>, val updated: Instant)

@Composable
internal fun sportsFeedStatus(feed: SportsFeedSnapshot?, refreshing: Boolean, failed: Boolean): String {
    val locale = LocalConfiguration.current.locales[0]
    val timeFormat = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM).withLocale(locale) }
    return when {
        refreshing -> stringResource(R.string.sports_feed_refreshing)
        failed && feed != null -> stringResource(R.string.sports_feed_stale)
        failed -> stringResource(R.string.sports_unavailable)
        feed != null -> stringResource(R.string.sports_feed_updated, timeFormat.format(feed.updated.atZone(ZoneId.systemDefault())))
        else -> stringResource(R.string.sports_loading)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SportsEventFeed(
    date: LocalDate,
    feed: SportsFeedSnapshot?,
    events: List<SportsEvent>,
    sport: String?,
    refreshing: Boolean,
    failed: Boolean,
    onDate: (LocalDate) -> Unit,
    onRefresh: () -> Unit,
    preview: @Composable () -> Unit,
    onEvent: (SportsEvent) -> Unit,
    onLeague: (SportsLeagueRoute) -> Unit
) {
    val today = LocalDate.now()
    var league by rememberSaveable(date, sport) { mutableStateOf<String?>(null) }
    var choosingLeague by remember { mutableStateOf(false) }
    val leagues = events.map { it.league }.filter(String::isNotBlank).distinct().sorted()
    val now by produceState(Instant.now()) {
        while (true) {
            delay(60_000)
            value = Instant.now()
        }
    }
    val leagueEvents = remember(events, league, now) {
        events.filter { league == null || it.league == league }.map { it.withKickoffStatus(now) }
    }
    val groups = leagueEvents.groupBy { it.phase }
    val locale = LocalConfiguration.current.locales[0]
    val timeFormat = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val dateFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    if (choosingLeague) {
        val dismiss = { choosingLeague = false }
        val handleBack = LocalAppBack.current
        AlertDialog(
            onDismissRequest = { handleBack(dismiss) },
            title = {
                DialogCenterShortcut()
                Text(stringResource(R.string.sports_filter_league))
            },
            text = {
                LazyColumn(Modifier.heightIn(max = 245.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        TvFilterChip(league == null, { league = null; dismiss() }, {
                            Text(stringResource(R.string.sports_all_leagues))
                        }, Modifier.fillMaxWidth())
                    }
                    items(leagues, key = { it }) { name ->
                        TvFilterChip(league == name, { league = name; dismiss() }, {
                            Text(name, maxLines = 2)
                        }, Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = { TvActionButton(onClick = dismiss) { Text(stringResource(R.string.clock_cancel)) } }
        )
    }

    val status = sportsFeedStatus(feed, refreshing, failed)
    val orderedPhases = SportsPhase.entries.filter { !groups[it].isNullOrEmpty() }
    val scoreboards = remember(leagueEvents) {
        leagueEvents.filter { it.league.isNotBlank() }
            .groupBy { it.sport to it.league }
            .entries.sortedWith(compareByDescending<Map.Entry<Pair<String, String>, List<SportsEvent>>> {
                it.value.count { event -> event.phase == SportsPhase.Live }
            }.thenBy { it.key.first }.thenBy { it.key.second })
            .groupBy { it.key.first }
    }

    val topShelves = orderedPhases.filter { it == SportsPhase.Live || it == SportsPhase.AwaitingUpdate || it == SportsPhase.Upcoming }
    val bottomShelves = orderedPhases.filter { it == SportsPhase.Finished || it == SportsPhase.Other }
    val sections = listOf("dashboard") + topShelves.map { it.name } +
        scoreboards.keys.map { "scoreboards:$it" } + bottomShelves.map { it.name }
    key(date, sport, league) {
        val scroll = rememberLazyListState()
        val scope = rememberCoroutineScope()
        var pendingSection by remember { mutableStateOf<String?>(null) }
        val lastFocus = remember { mutableMapOf<String, Any>() }
        var moving by remember { mutableStateOf(false) }
        val move: (String, Int) -> Boolean = { section, direction ->
            val index = sections.indexOf(section) + direction
            val destination = sections.getOrNull(index)
            if (destination == null) {
                direction > 0
            } else {
                if (!moving) {
                    moving = true
                    scope.launch {
                        try {
                            val layout = scroll.layoutInfo
                            val item = layout.visibleItemsInfo.firstOrNull { it.key == destination }
                            if (item == null || item.offset < layout.viewportStartOffset ||
                                item.offset + item.size > layout.viewportEndOffset
                            ) {
                                scroll.scrollToItem(index)
                            }
                            pendingSection = destination
                        } finally {
                            moving = false
                        }
                    }
                }
                true
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = scroll,
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "dashboard") {
                SportsFocusSection("dashboard", pendingSection, move, lastFocus, { pendingSection = null }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                sport ?: stringResource(R.string.sports_all),
                                color = TextWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold
                            )
                            Text(
                                stringResource(R.string.sports_feed_date_status, dateFormat.format(date), status),
                                color = TextGrey, fontSize = 11.sp, lineHeight = 15.sp
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                SportsFeedPill(league ?: stringResource(R.string.sports_all_leagues), Icons.Default.ExpandMore,
                                    enabled = leagues.isNotEmpty() || league != null) { choosingLeague = true }
                                SportsFeedPill(stringResource(R.string.sports_feed_refresh), Icons.Default.Refresh,
                                    enabled = !refreshing, onClick = onRefresh)
                                listOf(
                                    today.minusDays(1) to R.string.sports_yesterday,
                                    today to R.string.sports_today,
                                    today.plusDays(1) to R.string.sports_tomorrow
                                ).forEach { (day, label) ->
                                    SportsFeedPill(stringResource(label), if (day < today) Icons.Default.History else Icons.Default.CalendarMonth,
                                        selected = date == day) { onDate(day) }
                                }
                            }
                            if (orderedPhases.isEmpty() && feed != null) {
                                val message = when {
                                    feed.events.isEmpty() -> R.string.sports_empty
                                    events.isEmpty() -> R.string.sports_filtered_empty
                                    else -> R.string.sports_feed_filter_empty
                                }
                                Text(stringResource(message), color = TextGrey, fontSize = 13.sp)
                            }
                        }
                        preview()
                    }
                }
            }
            topShelves.forEach { phase ->
                item(key = phase.name) {
                    SportsFocusSection(phase.name, pendingSection, move, lastFocus, { pendingSection = null }) {
                        SportsMatchShelf(phase, groups.getValue(phase), timeFormat, onEvent)
                    }
                }
            }
            scoreboards.forEach { (category, competitions) ->
                val section = "scoreboards:$category"
                item(key = section) {
                    SportsFocusSection(section, pendingSection, move, lastFocus, { pendingSection = null }, interceptVertical = false) {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            SportsShelfTitle(stringResource(R.string.sports_scoreboards, category))
                            SportsHorizontalShelf {
                                items(competitions, key = { it.key.second }) { (leagueKey, matches) ->
                                    SportsLeagueCard(leagueKey.second, matches, timeFormat, { move(section, it) }, onEvent) {
                                        onLeague(SportsLeagueRoute(matches.firstNotNullOfOrNull { it.leagueId.takeIf(::validSharedLeagueId) }.orEmpty(), leagueKey.second, category, matches.firstNotNullOfOrNull { it.leagueBadge }))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            bottomShelves.forEach { phase ->
                item(key = phase.name) {
                    SportsFocusSection(phase.name, pendingSection, move, lastFocus, { pendingSection = null }) {
                        SportsMatchShelf(phase, groups.getValue(phase), timeFormat, onEvent)
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsFocusSection(
    section: String,
    pendingSection: String?,
    move: (String, Int) -> Boolean,
    lastFocus: MutableMap<String, Any>,
    onEntered: () -> Unit,
    interceptVertical: Boolean = true,
    content: @Composable () -> Unit
) {
    val focus = remember { FocusRequester() }
    val targets = remember { SportsSectionTargets { lastFocus[section] = it } }
    Box(
        Modifier.fillMaxWidth()
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (!interceptVertical || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> move(section, -1)
                    Key.DirectionDown -> move(section, 1)
                    else -> false
                }
            }
            .focusGroup()
    ) {
        CompositionLocalProvider(LocalSportsSectionTargets provides targets, content = content)
    }
    LaunchedEffect(pendingSection) {
        if (pendingSection == section) {
            withFrameNanos { }
            val visible = targets.entries.values.filter { it.isVisible() }
            val target = visible.firstOrNull { it.id == lastFocus[section] } ?: visible.firstOrNull()
            (target?.requester ?: focus).requestFocus()
            onEntered()
        }
    }
}

private class SportsFocusTarget(val id: Any) {
    val requester = FocusRequester()
    var coordinates: LayoutCoordinates? = null

    fun isVisible(): Boolean {
        val layout = coordinates?.takeIf { it.isAttached } ?: return false
        val bounds = layout.boundsInWindow()
        return bounds.width >= layout.size.width - 1 && bounds.height > 0
    }
}

private class SportsSectionTargets(val recordFocus: (Any) -> Unit) {
    val entries = linkedMapOf<Any, SportsFocusTarget>()
}

private val LocalSportsSectionTargets = staticCompositionLocalOf<SportsSectionTargets?> { null }

@Composable
private fun Modifier.sportsFocusTarget(id: Any, enabled: Boolean = true): Modifier {
    val section = LocalSportsSectionTargets.current ?: return this
    if (!enabled) return this
    val target = remember(section, id) { SportsFocusTarget(id) }
    DisposableEffect(target) {
        section.entries[id] = target
        onDispose { section.entries.remove(id) }
    }
    return focusRequester(target.requester)
        .onGloballyPositioned { target.coordinates = it }
        .onFocusChanged { if (it.isFocused) section.recordFocus(id) }
}

@OptIn(ExperimentalFoundationApi::class)
private object SportsShelfScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < 0f -> offset
        offset + size > containerSize -> offset + size - containerSize
        else -> 0f
    }
}

private val sportsShelfGap = 8.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SportsHorizontalShelf(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides SportsShelfScroll) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(sportsShelfGap), content = content)
    }
}

@Composable
private fun SportsFeedPill(
    label: String,
    icon: ImageVector,
    selected: Boolean? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val palette = LocalTvPalette.current
    val shape = RoundedCornerShape(50)
    TvNavigationItem(
        onClick = onClick,
        modifier = Modifier.sportsFocusTarget(label, enabled).widthIn(max = 180.dp).heightIn(min = 32.dp)
            .border(1.dp, palette.outline.copy(alpha = .58f), shape),
        enabled = enabled,
        selected = selected,
        shape = shape,
        restingFill = lerp(palette.midnight, palette.accent, .16f),
        padding = PaddingValues(horizontal = 6.dp),
        arrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
    }
}

@Composable
private fun SportsMatchShelf(
    phase: SportsPhase,
    matches: List<SportsEvent>,
    timeFormat: DateTimeFormatter,
    onEvent: (SportsEvent) -> Unit
) {
    val heading = when (phase) {
        SportsPhase.Live -> R.string.sports_happening_now
        SportsPhase.Upcoming -> R.string.sports_coming_up
        else -> phase.label
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        SportsShelfTitle(stringResource(heading))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val cardWidth = with(density) {
                val gaps = 3 * sportsShelfGap.roundToPx()
                ((constraints.maxWidth - gaps).coerceAtLeast(4) / 4).toDp()
            }
            SportsHorizontalShelf {
                items(matches, key = { it.id }) { event ->
                    SportsMatchCard(event, timeFormat, cardWidth) { onEvent(event) }
                }
            }
        }
    }
}

@Composable
private fun SportsShelfTitle(title: String) {
    Text(title, color = TextWhite, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun SportsMatchCard(event: SportsEvent, timeFormat: DateTimeFormatter, width: Dp, onClick: () -> Unit) {
    val palette = LocalTvPalette.current
    val corner = RoundedCornerShape(11.dp)
    val phase = event.phase
    var homeSwatch by remember(event.homeBadge) { mutableStateOf<Color?>(null) }
    var awaySwatch by remember(event.awayBadge) { mutableStateOf<Color?>(null) }
    val homeColor = lerp(palette.midnight, homeSwatch ?: palette.accent, .57f)
    val awayColor = lerp(palette.midnight, awaySwatch ?: palette.outline.copy(alpha = 1f), .44f)
    val score = sportsScore(event)
    val badgeSize = (width.value * .25f).toInt().coerceIn(34, 46)
    TvNavigationItem(
        onClick = onClick,
        modifier = Modifier.sportsFocusTarget(event.id).width(width).heightIn(min = 133.dp),
        shape = corner,
        restingFill = palette.midnight.copy(alpha = .72f),
        padding = PaddingValues(4.dp)
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(8.dp))) {
                Canvas(Modifier.matchParentSize()) {
                    drawRect(homeColor)
                    val diagonal = Path().apply {
                        moveTo(size.width * .59f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width, size.height)
                        lineTo(size.width * .37f, size.height)
                        close()
                    }
                    drawPath(diagonal, awayColor)
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .32f))))
                }
                Text(
                    stringResource(phase.label), Modifier.align(Alignment.TopEnd).padding(4.dp)
                        .background(if (phase == SportsPhase.Live) Color(0xFFB91D3A) else palette.midnight, RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    color = TextWhite, fontSize = 9.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1
                )
                Row(
                    Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 8.dp).padding(top = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SportsTeamBadge(event.homeBadge, badgeSize) { homeSwatch = it }
                    Text(
                        score ?: kickoffText(event, timeFormat) ?: stringResource(R.string.sports_tbd),
                        Modifier.weight(1f), color = TextWhite, fontSize = 14.sp, maxLines = 1,
                        fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    SportsTeamBadge(event.awayBadge, badgeSize) { awaySwatch = it }
                }
            }
            Text(event.name, Modifier.padding(horizontal = 3.dp), color = TextWhite, fontSize = 12.sp,
                lineHeight = 15.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold)
            if (event.league.isNotBlank()) {
                Text(event.league, Modifier.padding(horizontal = 3.dp), color = TextGrey, fontSize = 10.sp,
                    lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SportsLeagueCard(
    league: String,
    events: List<SportsEvent>,
    timeFormat: DateTimeFormatter,
    moveSection: (Int) -> Boolean,
    onEvent: (SportsEvent) -> Unit,
    onLeague: () -> Unit
) {
    val palette = LocalTvPalette.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.width(324.dp).background(palette.raised, shape).border(1.dp, palette.outline.copy(alpha = .55f), shape)
            .padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        TvNavigationItem(
            onClick = onLeague,
            modifier = Modifier.sportsFocusTarget("league:" + league).fillMaxWidth().heightIn(min = 32.dp)
                .onPreviewKeyEvent { event ->
                    event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp && moveSection(-1)
                },
            padding = PaddingValues(horizontal = 3.dp, vertical = 2.dp),
            arrangement = Arrangement.spacedBy(6.dp)
        ) {
            val badge = events.firstNotNullOfOrNull { it.leagueBadge }
            if (badge != null) ChannelLogo(badge, Modifier.size(17.dp), showBackground = false)
            else Icon(Icons.Default.SportsScore, contentDescription = null, tint = palette.accent, modifier = Modifier.size(17.dp))
            Text(league, Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = TextWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val fixtures = events.sortedBy { it.phase }.take(4)
        fixtures.forEachIndexed { index, event ->
            TvNavigationItem(
                onClick = { onEvent(event) },
                modifier = Modifier.sportsFocusTarget(event.id).fillMaxWidth().heightIn(min = 29.dp).onPreviewKeyEvent { keyEvent ->
                    keyEvent.type == KeyEventType.KeyDown && when (keyEvent.key) {
                        Key.DirectionUp -> false
                        Key.DirectionDown -> index == fixtures.lastIndex && moveSection(1)
                        else -> false
                    }
                },
                padding = PaddingValues(horizontal = 3.dp),
                arrangement = Arrangement.spacedBy(5.dp)
            ) {
                SportsTeamBadge(event.homeBadge, 17)
                SportsTeamBadge(event.awayBadge, 17)
                Text(event.name, Modifier.weight(1f), fontSize = 10.sp, lineHeight = 14.sp)
                Text(
                    sportsScore(event) ?: kickoffText(event, timeFormat) ?: stringResource(R.string.sports_tbd),
                    color = if (event.phase == SportsPhase.Live) palette.accent else TextGrey,
                    fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SportsTeamBadge(url: String?, size: Int, onSwatch: ((Color?) -> Unit)? = null) {
    ChannelLogo(url, Modifier.size(size.dp), showBackground = false, fallbackIcon = Icons.Default.Shield, onSwatch = onSwatch)
}

@Composable
private fun sportsScore(event: SportsEvent): String? =
    if ((event.phase == SportsPhase.Live || event.final) && event.homeScore.isNotBlank() && event.awayScore.isNotBlank()) {
        stringResource(R.string.sports_score, event.homeScore, event.awayScore)
    } else null

private fun kickoffText(event: SportsEvent, format: DateTimeFormatter): String? =
    event.kickoffInstant()?.let { format.format(it.atZone(ZoneId.systemDefault())) }
