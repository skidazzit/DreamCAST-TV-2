package tv.dreamcast.android

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val allChoices = remember(first.url, channels) { channels.filterNot { it.url == first.url }.distinctBy(Channel::url) }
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

internal enum class MultiViewLayout(val label: Int, val slots: Int) {
    Two(R.string.multiview_layout_equal, 2),
    Three(R.string.multiview_layout_three, 3),
    Four(R.string.multiview_layout_four, 4),
    Spotlight(R.string.multiview_layout_spotlight, 4),
    PictureInPicture(R.string.multiview_layout_pip, 2);

    fun panes(corner: MultiViewCorner): List<Rect> = when (this) {
        Two, Three -> List(slots) { Rect(it.toFloat() / slots, 0f, (it + 1f) / slots, 1f) }
        Four -> List(4) { index ->
            val x = (index % 2) * .5f
            val y = (index / 2) * .5f
            Rect(x, y, x + .5f, y + .5f)
        }
        Spotlight -> listOf(Rect(0f, 0f, .73f, 1f)) +
            List(3) { Rect(.73f, it / 3f, 1f, (it + 1) / 3f) }
        PictureInPicture -> {
            val left = if (corner == MultiViewCorner.TopLeft || corner == MultiViewCorner.BottomLeft) .025f else .665f
            val top = if (corner == MultiViewCorner.TopLeft || corner == MultiViewCorner.TopRight) .025f else .665f
            listOf(Rect(0f, 0f, 1f, 1f), Rect(left, top, left + .31f, top + .31f))
        }
    }
}

internal enum class MultiViewCorner(val label: Int) {
    TopLeft(R.string.multiview_top_left),
    TopRight(R.string.multiview_top_right),
    BottomLeft(R.string.multiview_bottom_left),
    BottomRight(R.string.multiview_bottom_right);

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
    channels: List<Channel>,
    layout: MultiViewLayout,
    order: List<Int>,
    audioPane: Int,
    expanded: Boolean,
    corner: MultiViewCorner,
    canAdd: Boolean,
    onCornerChanged: (MultiViewCorner) -> Unit,
    onLayoutChanged: (MultiViewLayout) -> Unit,
    onSwapAndExpand: () -> Unit,
    onAudioChanged: (Int) -> Unit,
    onPromote: (Int) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
    video: @Composable (Int, Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    val focus = remember { FocusRequester() }
    val mainTileFocus = remember { FocusRequester() }
    val insetTileFocus = remember { FocusRequester() }
    val palette = LocalTvPalette.current
    val count = order.size
    val panes = layout.panes(corner)
    Column(
        modifier.fillMaxSize().padding(if (expanded) 0.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!expanded) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvActionButton(onClose, modifier = Modifier.focusRequester(focus)) {
                    Text(stringResource(R.string.multiview_close))
                }
                Spacer(Modifier.weight(1f))
                for (option in MultiViewLayout.entries) {
                    TvNavigationItem(
                        onClick = { onLayoutChanged(option) },
                        selected = option == layout,
                        padding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            BoxWithConstraints(Modifier.size(40.dp, 22.dp)) {
                                option.panes(MultiViewCorner.BottomRight).forEachIndexed { index, pane ->
                                    Box(
                                        Modifier.offset(maxWidth * pane.left, maxHeight * pane.top)
                                            .size(maxWidth * pane.width, maxHeight * pane.height)
                                            .padding(1.dp).background(
                                                if (index == 0) palette.accent else TextGrey,
                                                RoundedCornerShape(2.dp)
                                            )
                                    )
                                }
                            }
                            Text(stringResource(option.label), fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                TvActionButton(onAdd, enabled = canAdd) { Text(stringResource(R.string.multiview_add_channel)) }
                TvActionButton(onSwapAndExpand) { Text(stringResource(R.string.multiview_swap_expand)) }
                if (layout == MultiViewLayout.PictureInPicture) {
                    for (option in MultiViewCorner.entries) {
                        TvFilterChip(selected = option == corner, onClick = { onCornerChanged(option) },
                            label = { Text(stringResource(option.label), maxLines = 1) })
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val width = minOf(maxWidth, maxHeight * (16f / 9f))
            val height = width * (9f / 16f)
            Box(Modifier.size(width, height)) {
                fun placement(index: Int): Modifier {
                    val pane = panes[index]
                    val inset = layout == MultiViewLayout.PictureInPicture && index == 1
                    return Modifier.offset(width * pane.left, height * pane.top)
                        .size(width * pane.width, height * pane.height)
                        .zIndex(if (inset) 1f else 0f)
                        .padding(if (layout == MultiViewLayout.PictureInPicture) 0.dp else 2.dp)
                }
                // Keep stream identity independent of the pane it occupies.
                for (index in 0 until count) {
                    key(channels[index].url) {
                        val pane = order.indexOf(index)
                        val position = placement(pane)
                        video(index, position)
                        if (!expanded) {
                            val channelName = channels[index].name
                            val tileFocus = if (layout == MultiViewLayout.PictureInPicture) {
                                val main = pane == 0
                                val insetOnLeft = corner == MultiViewCorner.TopLeft || corner == MultiViewCorner.BottomLeft
                                Modifier.focusRequester(if (main) mainTileFocus else insetTileFocus)
                                    .focusProperties {
                                        if (main == insetOnLeft) left = if (main) insetTileFocus else mainTileFocus
                                        else right = if (main) insetTileFocus else mainTileFocus
                                    }
                            } else Modifier
                            Box(
                                position.zIndex(2f).then(tileFocus).tvControlFocus()
                                    .semantics { contentDescription = channelName }
                                    .clickable(role = Role.Button) { onPromote(index) }
                            )
                        }
                    }
                }
                if (!expanded) {
                    for (index in count until panes.size) {
                        Box(placement(index).background(palette.raised, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center) {
                            if (canAdd) TvActionButton(onAdd) { Text(stringResource(R.string.multiview_add_channel)) }
                        }
                    }
                }
            }
        }
        if (!expanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                order.forEach { index ->
                    MultiViewAudioChoice(channels[index], audioPane == index, { onAudioChanged(index) }, Modifier.weight(1f))
                }
            }
        }
    }
    LaunchedEffect(expanded) { if (!expanded) focus.requestFocus() }
}

@Composable
private fun MultiViewAudioChoice(channel: Channel, hasAudio: Boolean, onAudio: () -> Unit, modifier: Modifier) {
    TvNavigationItem(onClick = onAudio, selected = hasAudio, modifier = modifier.heightIn(min = 38.dp)) {
        Text(channel.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(stringResource(if (hasAudio) R.string.multiview_audio_on else R.string.multiview_select_audio), maxLines = 1)
    }
}
