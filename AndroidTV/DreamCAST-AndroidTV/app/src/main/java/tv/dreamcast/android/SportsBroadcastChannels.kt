package tv.dreamcast.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException

@Composable
internal fun SportsBroadcastChannels(
    api: SportsSchedule,
    event: SportsEvent,
    channels: List<Channel>,
    programmes: Map<String, List<Programme>>,
    playingUrl: String?,
    preview: @Composable () -> Unit,
    onBack: () -> Unit,
    onPlay: (Channel) -> Unit
) {
    var broadcasters by remember(event.id) { mutableStateOf<List<SportsBroadcaster>?>(null) }
    var broadcaster by remember(event.id) { mutableStateOf<String?>(null) }
    var failed by remember(event.id) { mutableStateOf(false) }
    var retry by remember(event.id) { mutableIntStateOf(0) }
    val selected = broadcaster
    var matches by remember(selected, channels) { mutableStateOf<List<Channel>?>(null) }
    var guideMatches by remember(event, channels, programmes) { mutableStateOf<List<SportsGuideMatch>?>(null) }

    LaunchedEffect(api, event.id, retry) {
        failed = false
        try {
            broadcasters = api.broadcasters(event.id)
        } catch (_: IOException) {
            failed = true
        } catch (_: JSONException) {
            failed = true
        }
    }
    LaunchedEffect(selected, channels) {
        if (selected != null) {
            matches = withContext(Dispatchers.Default) { matchingBroadcastChannels(listOf(selected), channels) }
        }
    }
    LaunchedEffect(event, channels, programmes) {
        guideMatches = withContext(Dispatchers.Default) { matchingSportsGuide(event, channels, programmes) }
    }

    val palette = LocalTvPalette.current
    val backFocus = remember { FocusRequester() }
    val handleBack = LocalAppBack.current
    val networkChannels = matches.orEmpty()
    val networkUrls = networkChannels.mapTo(mutableSetOf()) { it.url }
    val additional = guideMatches.orEmpty().filterNot { it.channel.url in networkUrls }

    Dialog(
        onDismissRequest = { handleBack(onBack) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        DialogCenterShortcut()
        val background = Brush.linearGradient(
            listOf(
                lerp(palette.midnight, palette.accent, .20f),
                lerp(palette.midnight, palette.accent, .48f),
                palette.midnight
            )
        )
        Column(
            Modifier.fillMaxSize().background(background).padding(horizontal = 56.dp, vertical = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(R.string.sports_match_channels), color = TextGrey, fontSize = 15.sp)
                    Text(
                        event.name, color = TextWhite, fontSize = 23.sp, lineHeight = 27.sp,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                TvNavigationItem(
                    onClick = onBack,
                    modifier = Modifier.focusRequester(backFocus).heightIn(min = 39.dp),
                    shape = RoundedCornerShape(50),
                    restingFill = palette.raised,
                    padding = PaddingValues(horizontal = 22.dp)
                ) { Text(stringResource(R.string.sports_match_back), maxLines = 1, fontWeight = FontWeight.SemiBold) }
            }
            LaunchedEffect(backFocus) { backFocus.requestFocus() }

            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LazyColumn(Modifier.weight(28f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    item {
                        MatchHeading(stringResource(R.string.sports_broadcasters))
                        Text(
                            stringResource(R.string.sports_broadcast_pick), color = TextGrey, fontSize = 11.sp,
                            lineHeight = 15.sp, modifier = Modifier.padding(top = 4.dp, bottom = 3.dp)
                        )
                    }
                    val names = broadcasters
                    when {
                        failed -> item {
                            Text(stringResource(R.string.sports_broadcast_unavailable), color = TextGrey)
                            TvActionButton(onClick = { retry++ }) { Text(stringResource(R.string.sports_retry)) }
                        }
                        names == null -> item { Text(stringResource(R.string.sports_broadcast_loading), color = TextGrey) }
                        names.isEmpty() -> item { Text(stringResource(R.string.sports_broadcast_empty), color = TextGrey) }
                        else -> items(names, key = { it.name }) { network ->
                            TvNavigationItem(
                                onClick = { broadcaster = network.name },
                                selected = selected == network.name,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp),
                                restingFill = palette.midnight.copy(alpha = .45f),
                                padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                ChannelLogo(network.logoUrl, Modifier.size(25.dp, 19.dp))
                                Text(network.name, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                key(selected) {
                    LazyColumn(
                        Modifier.weight(72f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        item {
                            if (selected == null) {
                                Text(
                                    stringResource(R.string.sports_broadcast_select_left), color = TextGrey,
                                    fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                MatchHeading(stringResource(R.string.sports_broadcast_matches, selected))
                                if (networkChannels.isEmpty()) {
                                    val message = if (matches == null) R.string.sports_broadcast_searching else R.string.sports_no_channel_match
                                    Text(stringResource(message), color = TextGrey)
                                }
                            }
                        }
                        items(networkChannels.distinctBy { it.url }, key = { "network:${it.url}" }) { channel ->
                            MatchChannelRow(channel, channel.url == playingUrl) { onPlay(channel) }
                        }
                        item {
                            HorizontalDivider(Modifier.padding(vertical = 5.dp), color = palette.outline)
                            MatchHeading(stringResource(R.string.sports_guide_matches))
                            if (additional.isEmpty()) {
                                val message = if (guideMatches == null) R.string.sports_guide_searching else R.string.sports_guide_no_matches
                                Text(stringResource(message), color = TextGrey)
                            }
                        }
                        items(additional.distinctBy { it.channel.url }, key = { "guide:${it.channel.url}" }) { match ->
                            val channel = match.channel
                            MatchChannelRow(channel, channel.url == playingUrl) { onPlay(channel) }
                        }
                    }
                }
                Box(Modifier.width(sportsPreviewWidth)) { preview() }
            }
        }
    }
}

@Composable
private fun MatchHeading(title: String) {
    Text(title, color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun MatchChannelRow(channel: Channel, playing: Boolean, onClick: () -> Unit) {
    val palette = LocalTvPalette.current
    val shape = RoundedCornerShape(9.dp)
    TvNavigationItem(
        onClick = onClick,
        selected = playing,
        modifier = Modifier.fillMaxWidth().heightIn(min = 45.dp).border(1.dp, palette.outline.copy(alpha = .28f), shape),
        shape = shape,
        restingFill = palette.midnight.copy(alpha = .27f),
        padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        ChannelLogo(channel.logoUrl, Modifier.size(29.dp, 21.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(channel.name, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (channel.group.isNotBlank()) {
                Text(
                    stringResource(R.string.sports_match_group, channel.group),
                    color = TextGrey, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
    }
}
