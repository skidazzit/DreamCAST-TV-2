package tv.dreamcast.android

import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay

private const val recentGroup = "Recently Watched"
private const val allGroup = "All Channels"
internal const val favoritesGroup = "Favorites"

internal fun guideGroups(channels: List<Channel>): List<String> =
    (listOf(recentGroup, allGroup) + channels.map(Channel::group)).distinct()

internal fun channelsInGuideGroup(
    channels: List<Channel>,
    group: String,
    recentlyWatched: List<String>
): List<Channel> = when (group) {
    allGroup -> channels
    recentGroup -> channels.associateBy(Channel::url).let { byUrl -> recentlyWatched.mapNotNull(byUrl::get) }
    else -> channels.filter { it.group == group }
}
private const val timelineMinutes = 120L
private val guideGap = 6.dp

@OptIn(ExperimentalFoundationApi::class)
private val keepFocusedRowVisible = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        when {
            offset >= 0f && offset + size <= containerSize -> 0f
            offset <= 0f && offset + size >= containerSize -> 0f
            offset < 0f -> offset
            else -> offset + size - containerSize
        }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LiveGuidePanel(
    channels: List<Channel>,
    programmes: Map<String, List<Programme>>,
    recentlyWatched: List<String>,
    favoriteIds: Set<String>,
    onToggleFavorite: (Channel) -> Unit,
    selectedGroup: String,
    selectedChannel: String?,
    playingChannel: Channel?,
    onGroup: (String) -> Unit,
    onChannel: (Channel) -> Unit,
    preview: @Composable () -> Unit
) {
    val palette = LocalTvPalette.current
    val now by produceState(Instant.now()) {
        while (true) {
            value = Instant.now()
            delay(15_000L - Math.floorMod(System.currentTimeMillis(), 15_000L))
        }
    }
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val use24Hour = DateFormat.is24HourFormat(context)
    val clock = remember(locale, use24Hour) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (use24Hour) "Hm" else "hm"), locale)
            .withZone(ZoneId.systemDefault())
    }
    val groups = remember(channels) { (listOf(favoritesGroup) + guideGroups(channels)).distinct() }
    val filtered = remember(channels, selectedGroup, recentlyWatched, favoriteIds) {
        if (selectedGroup == favoritesGroup) channels.filter { playbackId(it.url) in favoriteIds }
        else channelsInGuideGroup(channels, selectedGroup, recentlyWatched)
    }
    val hero = playingChannel?.takeIf { it.kind == MediaKind.Live } ?: filtered.firstOrNull { it.url == selectedChannel }
        ?: filtered.firstOrNull()
    val heroProgrammes = programmes[hero?.guideId].orEmpty()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val railWidth = (maxWidth * .192f).coerceIn(135.dp, 220.dp)
        val heroHeight = (maxHeight * .54f).coerceAtMost(260.dp)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val railShape = RoundedCornerShape(17.dp)
            CompositionLocalProvider(LocalBringIntoViewSpec provides keepFocusedRowVisible) {
                LazyColumn(
                    Modifier.width(railWidth).fillMaxHeight().clip(railShape).tvSurface(palette, railShape),
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(groups, key = { it }) { group ->
                        GuideChoice(selectedGroup == group, { onGroup(group) }, Modifier.fillMaxWidth().height(31.dp)) { highlighted ->
                            Icon(
                                when (group) {
                                    recentGroup -> Icons.Default.History
                                    favoritesGroup -> Icons.Default.Star
                                    else -> Icons.Default.Sensors
                                },
                                contentDescription = null, modifier = Modifier.size(14.dp)
                            )
                            GuideName(if (group == favoritesGroup) stringResource(R.string.guide_favorites) else group, highlighted, Modifier.weight(1f))
                        }
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().height(heroHeight), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(
                        Modifier.weight(1.15f).fillMaxHeight(),
                        verticalArrangement = Arrangement.Center
                    ) {
                        ProgrammeHero(hero, heroProgrammes, now, clock, hero?.url == playingChannel?.url && hero != null)
                    }
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopEnd) { preview() }
                }
                GuideTimeline(
                    channels = filtered,
                    programmes = programmes,
                    selectedChannel = selectedChannel,
                    now = now,
                    clock = clock,
                    date = DateTimeFormatter.ofPattern("EEE, MMM d", locale).withZone(ZoneId.systemDefault()).format(now),
                    onChannel = onChannel,
                    favoriteIds = favoriteIds,
                    onToggleFavorite = onToggleFavorite,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ProgrammeHero(
    channel: Channel?,
    events: List<Programme>,
    now: Instant,
    clock: DateTimeFormatter,
    playing: Boolean
) {
    val show = events.firstOrNull { now >= it.start && now < it.end }
    val next = events.firstOrNull { it.start >= (show?.end ?: now) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (channel != null) ChannelLogo(channel.logoUrl, Modifier.size(29.dp))
            Text(
                channel?.name ?: stringResource(R.string.guide_choose_channel),
                modifier = Modifier.weight(1f, fill = false),
                color = TextWhite, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (playing) {
                val red = Color(0xFFFF3855)
                Row(
                    Modifier.background(red.copy(alpha = .16f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(4.dp).background(red, CircleShape))
                    Text(stringResource(R.string.guide_live), color = red, fontSize = 9.sp, lineHeight = 12.sp, maxLines = 1)
                }
            }
        }
        Text(
            show?.title ?: stringResource(R.string.guide_no_information),
            color = TextWhite, fontSize = 20.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        if (show != null) {
            Text(
                stringResource(R.string.guide_time_range, clock.format(show.start), clock.format(show.end)),
                color = TextGrey, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1
            )
            val secondsLeft = Duration.between(now, show.end).seconds.coerceAtLeast(0)
            val minutesLeft = ((secondsLeft + 59) / 60).toInt()
            val duration = Duration.between(show.start, show.end).seconds.coerceAtLeast(1)
            val progress = (1f - secondsLeft.toFloat() / duration).coerceIn(0f, 1f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(180.dp).height(3.dp).background(TextWhite.copy(alpha = .22f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(TextGrey, CircleShape))
                }
                Text(pluralStringResource(R.plurals.guide_minutes_left, minutesLeft, minutesLeft), color = TextGrey, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
            }
        }
        if (next != null) Text(
            stringResource(R.string.guide_up_next, clock.format(next.start), next.title),
            color = TextGrey, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GuideTimeline(
    channels: List<Channel>,
    programmes: Map<String, List<Programme>>,
    selectedChannel: String?,
    now: Instant,
    clock: DateTimeFormatter,
    date: String,
    onChannel: (Channel) -> Unit,
    favoriteIds: Set<String>,
    onToggleFavorite: (Channel) -> Unit,
    modifier: Modifier
) {
    val palette = LocalTvPalette.current
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.systemDefault()
    val shortDate = remember(locale, zone) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).withZone(zone)
    }
    val start = now.atZone(zone).withSecond(0).withNano(0).let {
        it.minusMinutes((it.minute % 30 + 60).toLong()).toInstant()
    }
    val end = start.plusSeconds(timelineMinutes * 60)
    BoxWithConstraints(modifier.fillMaxWidth().clipToBounds()) {
        val channelWidth = (maxWidth * .245f).coerceIn(116.dp, 220.dp)
        val gridWidth = (maxWidth - channelWidth - guideGap).coerceAtLeast(1.dp)
        val nowX = channelWidth + guideGap + gridWidth * timelineFraction(start, now)
        Column {
            Row(Modifier.fillMaxWidth().height(23.dp), horizontalArrangement = Arrangement.spacedBy(guideGap)) {
                Box(Modifier.width(channelWidth).padding(start = 8.dp), contentAlignment = Alignment.CenterStart) {
                    Text(stringResource(R.string.guide_today, date), color = TextGrey, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    for (minutes in listOf(0L, 30L, 60L, 90L)) {
                        val tickX = gridWidth * (minutes.toFloat() / timelineMinutes.toFloat())
                        val markerX = nowX - channelWidth - guideGap
                        if (tickX + 43.dp > markerX - 23.dp && tickX < markerX + 23.dp) continue
                        Text(
                            clock.format(start.plusSeconds(minutes * 60)),
                            Modifier.offset(x = tickX)
                                .align(Alignment.CenterStart),
                            color = TextGrey, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1
                        )
                    }
                }
            }
            if (channels.isEmpty()) {
                Text(stringResource(R.string.guide_empty_group), color = TextGrey, modifier = Modifier.padding(8.dp))
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(channels, key = Channel::url) { channel ->
                        val selected = channel.url == selectedChannel
                        var focused by remember { mutableStateOf(false) }
                        val highlighted = selected || focused
                        val rowShape = RoundedCornerShape(9.dp)
                        Row(
                            Modifier.fillMaxWidth().height(36.dp).clip(rowShape)
                                .background(if (highlighted) palette.selectedFill else Color.Transparent)
                                .then(if (highlighted) Modifier.tvHighlightOutline(palette, rowShape, focused) else Modifier),
                            horizontalArrangement = Arrangement.spacedBy(guideGap)
                        ) {
                            Row(Modifier.width(channelWidth).fillMaxHeight()) {
                                GuideChoice(
                                    selected, { onChannel(channel) },
                                    Modifier.weight(1f).fillMaxHeight()
                                        .onFocusChanged { focused = it.isFocused }, card = true
                                ) { highlighted ->
                                    ChannelLogo(channel.logoUrl, Modifier.size(22.dp))
                                    GuideName(channel.name, highlighted, Modifier.weight(1f))
                                }
                                val favorite = remember(channel.url) { playbackId(channel.url) } in favoriteIds
                                TvNavigationItem(
                                    onClick = { onToggleFavorite(channel) },
                                    selected = favorite,
                                    modifier = Modifier.width(30.dp).fillMaxHeight(),
                                    padding = PaddingValues(0.dp),
                                    arrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        if (favorite) Icons.Default.Star else Icons.Default.StarBorder,
                                        contentDescription = stringResource(
                                            if (favorite) R.string.guide_remove_favorite else R.string.guide_add_favorite,
                                            channel.name
                                        ),
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                val cells = remember(programmes[channel.guideId], start) {
                                    programmeCells(programmes[channel.guideId].orEmpty(), start, end)
                                }
                                for (cell in cells) {
                                    val x = gridWidth * timelineFraction(start, cell.start)
                                    val width = gridWidth * timelineFraction(cell.start, cell.end)
                                    val active = cell.programme?.let { now >= it.start && now < it.end } == true
                                    if (width > 10.dp) {
                                        val shape = RoundedCornerShape(8.dp)
                                        val cellFill = when {
                                            highlighted -> Color.White.copy(alpha = if (active) .075f else .025f)
                                            active -> palette.panel
                                            else -> palette.raised.copy(alpha = .66f)
                                        }
                                        Column(
                                            Modifier.offset(x = x).width((width - 4.dp).coerceAtLeast(1.dp))
                                                .fillMaxHeight().clip(shape)
                                                .background(cellFill)
                                                .border(1.dp, if (highlighted) Color.White.copy(alpha = .12f) else palette.outline.copy(alpha = .27f), shape)
                                                .padding(horizontal = 8.dp),
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                cell.programme?.title ?: stringResource(R.string.guide_no_information),
                                                color = if (cell.programme == null) TextGrey else TextWhite,
                                                fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                            if (cell.programme != null) Text(
                                                programmeTimeRange(cell.programme, clock, shortDate, zone),
                                                color = TextGrey, fontSize = 9.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (channels.isNotEmpty()) {
            Box(Modifier.offset(x = nowX).padding(top = 23.dp).fillMaxHeight().width(1.dp).background(TextGrey.copy(alpha = .68f)))
            Text(
                clock.format(now), Modifier.offset(x = nowX - 23.dp, y = 1.dp)
                    .background(Color(0xFFACB8C8), CircleShape).padding(horizontal = 5.dp, vertical = 1.dp),
                color = Color(0xFF142333), fontSize = 9.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1
            )
        }
    }
}

@Composable
private fun programmeTimeRange(
    show: Programme,
    clock: DateTimeFormatter,
    shortDate: DateTimeFormatter,
    zone: ZoneId
): String {
    val first = clock.format(show.start)
    val last = clock.format(show.end)
    return if (show.start.atZone(zone).toLocalDate() == show.end.atZone(zone).toLocalDate()) {
        stringResource(R.string.guide_time_range, first, last)
    } else {
        stringResource(R.string.guide_date_time_range, shortDate.format(show.start), first, shortDate.format(show.end), last)
    }
}

internal data class ProgrammeCell(val programme: Programme?, val start: Instant, val end: Instant)

internal fun programmeCells(events: List<Programme>, start: Instant, end: Instant): List<ProgrammeCell> = buildList {
    var cursor = start
    for (event in events) {
        if (event.start >= end) break
        val left = maxOf(event.start, cursor)
        val right = minOf(event.end, end)
        if (left >= right) continue
        if (left > cursor) add(ProgrammeCell(null, cursor, left))
        add(ProgrammeCell(event, left, right))
        cursor = right
    }
    if (cursor < end) add(ProgrammeCell(null, cursor, end))
}

private fun timelineFraction(start: Instant, end: Instant): Float =
    (Duration.between(start, end).seconds.toFloat() / (timelineMinutes * 60).toFloat()).coerceIn(0f, 1f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GuideName(name: String, highlighted: Boolean, modifier: Modifier) {
    Text(
        name,
        modifier = modifier.then(if (highlighted) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier),
        color = LocalContentColor.current,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        maxLines = 1,
        softWrap = false,
        overflow = if (highlighted) TextOverflow.Clip else TextOverflow.Ellipsis
    )
}

@Composable
private fun GuideChoice(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    card: Boolean = false,
    content: @Composable RowScope.(Boolean) -> Unit
) {
    TvNavigationItem(
        onClick = onClick,
        selected = selected,
        modifier = modifier,
        restingFill = if (card) LocalTvPalette.current.raised.copy(alpha = .66f) else Color.Transparent,
        padding = PaddingValues(horizontal = 9.dp),
        content = content
    )
}
