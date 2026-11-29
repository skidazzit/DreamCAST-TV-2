package tv.dreamcast.android

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

@Composable
internal fun FullScreenMiniGuide(
    channels: List<Channel>,
    programmes: Map<String, List<Programme>>,
    recentlyWatched: List<String>,
    playing: Channel?,
    initialGroup: String,
    onTune: (Channel) -> Unit
) {
    val groups = remember(channels) { guideGroups(channels) }
    var group by remember { mutableStateOf(initialGroup.takeIf { it in groups } ?: groups.first()) }
    val visibleChannels = remember(channels, group, recentlyWatched) {
        channelsInGuideGroup(channels, group, recentlyWatched)
    }
    var browsedChannelUrl by remember(group) {
        mutableStateOf(visibleChannels.firstOrNull { it.url == playing?.url }?.url ?: visibleChannels.firstOrNull()?.url)
    }
    val browsedChannel = visibleChannels.firstOrNull { it.url == browsedChannelUrl } ?: visibleChannels.firstOrNull()
    val currentTime by produceState(Instant.now()) {
        while (true) {
            value = Instant.now()
            delay(15_000)
        }
    }
    val configuration = LocalConfiguration.current
    val locale = configuration.locales[0]
    val use24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val zone = ZoneId.systemDefault()
    val timestamp = remember(locale, use24Hour, zone) {
        val pattern = DateFormat.getBestDateTimePattern(locale, if (use24Hour) "EEHm" else "EEhm")
        DateTimeFormatter.ofPattern(pattern, locale).withZone(zone)
    }

    val initialChannelUrl = remember { browsedChannel?.url }
    val initialCategory = remember { group }
    val initialFocus = remember { FocusRequester() }
    var needsInitialFocus by remember { mutableStateOf(true) }
    val categoryState = rememberLazyListState(groups.indexOf(initialCategory).coerceAtLeast(0))
    Row(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = .22f))
            .padding(start = 32.dp, end = configuration.screenWidthDp.dp * .12f, top = 20.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MiniGuideColumn(R.string.mini_guide_categories, Modifier.weight(.82f)) {
            LazyColumn(state = categoryState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(groups, key = { it }) { category ->
                    val request = needsInitialFocus && initialChannelUrl == null && category == initialCategory
                    TvNavigationItem(
                        onClick = { group = category },
                        selected = group == category,
                        modifier = Modifier.fillMaxWidth().height(29.dp)
                            .then(if (request) Modifier.focusRequester(initialFocus) else Modifier)
                    ) { MiniGuideText(category) }
                    if (request) LaunchedEffect(Unit) {
                        initialFocus.requestFocus()
                        needsInitialFocus = false
                    }
                }
            }
        }
        MiniGuideColumn(R.string.mini_guide_channels, Modifier.weight(1.08f)) {
            key(group) {
                val channelState = rememberLazyListState(
                    visibleChannels.indexOfFirst { it.url == browsedChannel?.url }.coerceAtLeast(0)
                )
                LazyColumn(state = channelState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(visibleChannels, key = Channel::url) { channel ->
                        val request = needsInitialFocus && channel.url == initialChannelUrl
                        val nowPlaying = programmes[channel.guideId]?.firstOrNull {
                            currentTime >= it.start && currentTime < it.end
                        }
                        TvNavigationItem(
                            onClick = { onTune(channel) },
                            selected = channel.url == playing?.url,
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                                .then(if (request) Modifier.focusRequester(initialFocus) else Modifier)
                                .onFocusChanged { if (it.isFocused) browsedChannelUrl = channel.url }
                        ) {
                            ChannelLogo(channel.logoUrl, Modifier.size(width = 36.dp, height = 28.dp))
                            Column(Modifier.weight(1f)) {
                                MiniGuideText(channel.name)
                                if (nowPlaying != null) MiniGuideText(nowPlaying.title, secondary = true)
                            }
                            if (channel.url == playing?.url) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                            }
                        }
                        if (request) LaunchedEffect(Unit) {
                            initialFocus.requestFocus()
                            needsInitialFocus = false
                        }
                    }
                }
            }
            if (visibleChannels.isEmpty()) {
                Text(stringResource(R.string.guide_empty_group), color = TextGrey, fontSize = 11.sp)
            }
        }
        MiniGuideColumn(R.string.mini_guide_schedule, Modifier.weight(1.25f)) {
            val schedule = remember(browsedChannel?.guideId, programmes, currentTime) {
                programmes[browsedChannel?.guideId].orEmpty().filter { it.end > currentTime }
            }
            if (schedule.isEmpty()) {
                Text(stringResource(R.string.guide_no_information), color = TextGrey, fontSize = 11.sp)
            } else {
                key(browsedChannel?.url) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(schedule) { programme ->
                            val live = currentTime >= programme.start && currentTime < programme.end
                            val shape = RoundedCornerShape(8.dp)
                            Column(
                                Modifier.fillMaxWidth().height(41.dp).clip(shape)
                                    .background(if (live) Color.White.copy(alpha = .19f) else Color.Transparent)
                                    .tvControlFocus(shape).focusable().padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                MiniGuideText(programme.title)
                                val startsAt = timestamp.format(programme.start)
                                MiniGuideText(
                                    if (live) stringResource(R.string.mini_guide_on_now, startsAt) else startsAt,
                                    secondary = true
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.MiniGuideColumn(title: Int, modifier: Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(17.dp)
    Column(
        modifier.fillMaxHeight().clip(shape)
            .background(Brush.verticalGradient(listOf(
                Color(0xC923262C), Color(0xD3111318)
            )))
            .border(1.dp, Color.White.copy(alpha = .22f), shape)
            .padding(PaddingValues(horizontal = 10.dp, vertical = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            stringResource(title), Modifier.padding(horizontal = 6.dp),
            color = TextWhite, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold
        )
        content()
    }
}

@Composable
private fun MiniGuideText(text: String, secondary: Boolean = false) {
    val color = LocalContentColor.current
    Text(
        text, color = if (secondary) color.copy(alpha = .7f) else color,
        fontSize = if (secondary) 10.sp else 12.sp,
        lineHeight = if (secondary) 13.sp else 15.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}
