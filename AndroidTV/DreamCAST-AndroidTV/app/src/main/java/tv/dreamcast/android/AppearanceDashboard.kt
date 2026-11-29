package tv.dreamcast.android

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun AppearanceDashboard(
    settings: TvSettings,
    channels: List<Channel>,
    guideContent: GuideContentSettings,
    onTabVisibility: (StartupPage) -> Unit,
    onGuideContent: ((GuideContentSettings) -> GuideContentSettings) -> Unit,
    themeControls: @Composable () -> Unit
) {
    var managingContent by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf<String?>(null) }
    AppBackHandler(enabled = managingContent) {
        if (category != null) category = null else managingContent = false
    }
    if (managingContent) {
        GuideContentOptions(channels, guideContent, category, { category = it }, onGuideContent)
    } else {
        Text(stringResource(R.string.appearance_summary), color = TextGrey, fontSize = 11.sp, lineHeight = 15.sp)
        AppearanceSection(R.string.appearance_tabs)
        for (tab in listOf(StartupPage.Movies, StartupPage.Series, StartupPage.Live, StartupPage.Sports)) {
            AppearanceOption(
                title = stringResource(tab.label),
                value = stringResource(if (tab in settings.hiddenTabs) R.string.settings_off else R.string.settings_on),
                onClick = { onTabVisibility(tab) }
            )
        }
        AppearanceSection(R.string.appearance_content)
        AppearanceOption(
            title = stringResource(R.string.appearance_categories_channels),
            arrow = true,
            enabled = channels.isNotEmpty(),
            onClick = { managingContent = true }
        )
        Text(stringResource(R.string.appearance_content_description), color = TextGrey, fontSize = 11.sp, lineHeight = 15.sp)
        AppearanceSection(R.string.appearance_search)
        AppearanceOption(
            title = stringResource(R.string.appearance_search_all),
            value = stringResource(R.string.settings_off),
            enabled = false,
            onClick = {}
        )
        Text(stringResource(R.string.appearance_search_single), color = TextGrey, fontSize = 11.sp, lineHeight = 15.sp)
        themeControls()
    }
}

@Composable
private fun GuideContentOptions(
    channels: List<Channel>,
    settings: GuideContentSettings,
    category: String?,
    onCategory: (String?) -> Unit,
    onUpdate: ((GuideContentSettings) -> GuideContentSettings) -> Unit
) {
    val categories = remember(channels, settings.groupOrder) {
        val groups = channels.map(Channel::group).distinct()
        settings.groupOrder.filter { it in groups } + groups.filterNot { it in settings.groupOrder }
    }

    AppearanceSection(R.string.appearance_categories_channels)
    LazyColumn(
        Modifier.fillMaxWidth().heightIn(max = 345.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (category == null) {
            items(categories, key = { it }) { group ->
                ContentOption(
                    title = group,
                    hidden = group in settings.hiddenGroups,
                    onTitle = { onCategory(group) },
                    onToggle = { onUpdate { it.copy(hiddenGroups = it.hiddenGroups.toggle(group)) } },
                    onMove = { onUpdate { it.copy(groupOrder = it.groupOrder.moveToTop(group)) } }
                )
            }
        } else {
            val matching = channels.filter { it.group == category }
            val ordered = if (settings.channelOrder.isEmpty()) matching else {
                val positions = settings.channelOrder.withIndex().associate { it.value to it.index }
                matching.sortedBy { positions[playbackId(it.url)] ?: Int.MAX_VALUE }
            }
            item {
                AppearanceOption(category, arrow = true, onClick = { onCategory(null) })
            }
            items(ordered, key = Channel::url) { channel ->
                val id = remember(channel.url) { playbackId(channel.url) }
                ContentOption(
                    title = channel.name,
                    hidden = id in settings.hiddenChannels,
                    onTitle = null,
                    onToggle = { onUpdate { it.copy(hiddenChannels = it.hiddenChannels.toggle(id)) } },
                    onMove = { onUpdate { it.copy(channelOrder = it.channelOrder.moveToTop(id)) } }
                )
            }
        }
    }
}

private fun Set<String>.toggle(value: String): Set<String> = if (value in this) this - value else this + value
private fun List<String>.moveToTop(value: String): List<String> = listOf(value) + (this - value)

@Composable
private fun ContentOption(
    title: String,
    hidden: Boolean,
    onTitle: (() -> Unit)?,
    onToggle: () -> Unit,
    onMove: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (onTitle != null) {
            TvNavigationItem(onTitle, Modifier.weight(1f).heightIn(min = 34.dp)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
            }
        } else {
            Text(title, Modifier.weight(1f).padding(top = 9.dp), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TvActionButton(onToggle, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(stringResource(if (hidden) R.string.appearance_show else R.string.appearance_hide), fontSize = 9.sp)
        }
        TvActionButton(onMove, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(stringResource(R.string.appearance_move_to_top), fontSize = 9.sp)
        }
    }
}

@Composable
private fun AppearanceSection(label: Int) {
    Text(
        stringResource(label).uppercase(), Modifier.padding(top = 10.dp, start = 5.dp),
        color = TextGrey, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun AppearanceOption(title: String, value: String? = null, arrow: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalTvPalette.current
    val shape = RoundedCornerShape(7.dp)
    TvNavigationItem(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp).border(1.dp, palette.outline, shape),
        restingFill = palette.panel.copy(alpha = .55f),
        shape = shape
    ) {
        Text(title, Modifier.weight(1f), fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (value != null) Text(value, color = LocalContentColor.current.copy(alpha = .72f), fontSize = 12.sp, lineHeight = 15.sp)
        if (arrow) Icon(Icons.Default.ChevronRight, contentDescription = null)
    }
}
