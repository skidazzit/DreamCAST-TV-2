package tv.dreamcast.android

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex

@Composable
internal fun GuideChannelActions(
    channel: Channel,
    favorite: Boolean,
    multiViewAvailable: Boolean,
    onFavorite: () -> Unit,
    onMultiView: () -> Unit,
    onDismiss: () -> Unit
) {
    val initialFocus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(channel.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            DialogCenterShortcut()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TvActionButton(onFavorite, modifier = Modifier.fillMaxWidth().focusRequester(initialFocus)) {
                    Text(stringResource(if (favorite) R.string.guide_remove_favorite_action else R.string.guide_add_favorite_action))
                }
                TvActionButton(onMultiView, enabled = multiViewAvailable, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.multiview_title))
                }
            }
            LaunchedEffect(initialFocus) { initialFocus.requestFocus() }
        },
        confirmButton = {
            TvActionButton(onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    )
}

@Composable
internal fun MultiViewChannelPicker(
    first: Channel,
    channels: List<Channel>,
    onChannel: (Channel) -> Unit,
    onDismiss: () -> Unit
) {
    val allChoices = remember(first.url, channels) { channels.filterNot { it.url == first.url } }
    val byGroup = remember(allChoices) { allChoices.groupBy(Channel::group) }
    val groups = remember(byGroup) { listOf(null) + byGroup.keys }
    val initialGroup = first.group.takeIf { it in byGroup }
    var selectedGroup by remember(first.url) { mutableStateOf(initialGroup) }
    val group = selectedGroup?.takeIf { it in byGroup }
    val choices = group?.let { byGroup.getValue(it) } ?: allChoices
    val initialFocus = remember { FocusRequester() }
    var initialFocusApplied by remember(first.url) { mutableStateOf(false) }
    val groupListState = rememberLazyListState(initialFirstVisibleItemIndex = groups.indexOf(initialGroup))
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(.92f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(stringResource(R.string.multiview_choose_channel)) },
        text = {
            DialogCenterShortcut()
            Row(Modifier.fillMaxWidth().heightIn(max = 280.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    state = groupListState,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(groups) { category ->
                        TvNavigationItem(
                            onClick = { selectedGroup = category },
                            selected = category == group,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp)
                                .then(if (category == initialGroup) Modifier.focusRequester(initialFocus) else Modifier)
                        ) {
                            Text(
                                category ?: stringResource(R.string.catalog_all_channels),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (category == initialGroup && !initialFocusApplied) {
                            LaunchedEffect(initialFocus) {
                                initialFocus.requestFocus()
                                initialFocusApplied = true
                            }
                        }
                    }
                }
                key(group) {
                    LazyColumn(
                        modifier = Modifier.weight(2f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(choices, key = Channel::url) { channel ->
                            TvNavigationItem(
                                onClick = { onChannel(channel) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp)
                            ) {
                                ChannelLogo(channel.logoUrl, Modifier.size(22.dp))
                                Text(channel.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TvActionButton(onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    )
}

internal enum class TwoChannelLayout(val label: Int) {
    Equal(R.string.multiview_layout_equal),
    PictureInPicture(R.string.multiview_layout_pip)
}

internal enum class MultiViewCorner(val label: Int, val alignment: Alignment) {
    TopLeft(R.string.multiview_top_left, Alignment.TopStart),
    TopRight(R.string.multiview_top_right, Alignment.TopEnd),
    BottomLeft(R.string.multiview_bottom_left, Alignment.BottomStart),
    BottomRight(R.string.multiview_bottom_right, Alignment.BottomEnd);

    fun move(keyCode: Int): MultiViewCorner? {
        val top = this == TopLeft || this == TopRight
        val left = this == TopLeft || this == BottomLeft
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (left) TopLeft else TopRight
            KeyEvent.KEYCODE_DPAD_DOWN -> if (left) BottomLeft else BottomRight
            KeyEvent.KEYCODE_DPAD_LEFT -> if (top) TopLeft else BottomLeft
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (top) TopRight else BottomRight
            else -> null
        }
    }
}

@Composable
internal fun MultiViewPanel(
    first: Channel,
    second: Channel,
    secondHasAudio: Boolean,
    layout: TwoChannelLayout,
    swapped: Boolean,
    expanded: Boolean,
    corner: MultiViewCorner,
    onCornerChanged: (MultiViewCorner) -> Unit,
    onLayoutChanged: (TwoChannelLayout) -> Unit,
    onSwap: () -> Unit,
    onAudioChanged: (Boolean) -> Unit,
    onClose: () -> Unit,
    primaryVideo: @Composable (Modifier) -> Unit,
    secondaryVideo: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    val initialFocus = remember { FocusRequester() }
    val pip = layout == TwoChannelLayout.PictureInPicture
    val gap = 10.dp
    Column(
        modifier.fillMaxSize().padding(if (!expanded) 16.dp else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        if (!expanded) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
            for (option in TwoChannelLayout.entries) {
                TvFilterChip(
                    selected = option == layout,
                    onClick = { onLayoutChanged(option) },
                    modifier = if (option == layout) Modifier.focusRequester(initialFocus) else Modifier,
                    label = { Text(stringResource(option.label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
            TvActionButton(onSwap) { Text(stringResource(R.string.multiview_swap), maxLines = 1) }
            TvActionButton(onClose) { Text(stringResource(R.string.multiview_close), maxLines = 1) }
        }
        if (pip && !expanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
                for (option in MultiViewCorner.entries) {
                    TvFilterChip(
                        selected = option == corner,
                        onClick = { onCornerChanged(option) },
                        label = { Text(stringResource(option.label), maxLines = 1) }
                    )
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ratio = 16f / 9f
            val availableWidth = if (pip) maxWidth else (maxWidth - gap) / 2
            val mainWidth = minOf(availableWidth, maxHeight * ratio).coerceAtLeast(1.dp)
            val stageWidth = if (pip) mainWidth else mainWidth * 2 + gap
            Box(Modifier.size(stageWidth, mainWidth / ratio)) {
                val insetWidth = mainWidth * .31f
                val main = Modifier.align(Alignment.Center).size(mainWidth, mainWidth / ratio)
                val inset = Modifier.align(corner.alignment).zIndex(1f).padding(8.dp)
                    .size(insetWidth, insetWidth / ratio)
                val left = Modifier.align(Alignment.CenterStart).size(mainWidth, mainWidth / ratio)
                val right = Modifier.align(Alignment.CenterEnd).size(mainWidth, mainWidth / ratio)
                val primaryPlacement = when {
                    pip -> if (swapped) inset else main
                    else -> if (swapped) right else left
                }
                val secondaryPlacement = when {
                    pip -> if (swapped) main else inset
                    else -> if (swapped) left else right
                }
                primaryVideo(primaryPlacement)
                secondaryVideo(secondaryPlacement)
            }
        }
        if (!expanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                MultiViewAudioChoice(
                    first, !secondHasAudio, { onAudioChanged(false) },
                    Modifier.weight(1f)
                )
                MultiViewAudioChoice(
                    second, secondHasAudio, { onAudioChanged(true) },
                    Modifier.weight(1f)
                )
            }
        }
    }
    LaunchedEffect(initialFocus, expanded) {
        if (!expanded) initialFocus.requestFocus()
    }
}

@Composable
private fun MultiViewAudioChoice(channel: Channel, hasAudio: Boolean, onAudio: () -> Unit, modifier: Modifier) {
    TvNavigationItem(onClick = onAudio, selected = hasAudio, modifier = modifier.heightIn(min = 38.dp)) {
        Text(channel.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(stringResource(if (hasAudio) R.string.multiview_audio_on else R.string.multiview_select_audio), maxLines = 1)
    }
}
