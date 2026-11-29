package tv.dreamcast.android

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.launch
import org.json.JSONException

private enum class SettingsSection(val title: Int, val icon: ImageVector) {
    General(R.string.settings_general, Icons.Default.Settings),
    Playback(R.string.settings_playback, Icons.Default.PlayCircleOutline),
    Guide(R.string.settings_guide, Icons.AutoMirrored.Filled.ListAlt),
    Backup(R.string.settings_backup, Icons.Default.CloudUpload),
    Appearance(R.string.settings_appearance, Icons.Default.Tv),
    Clock(R.string.settings_clock, Icons.Default.Schedule),
    Sources(R.string.settings_sources, Icons.Default.Language),
    About(R.string.settings_about, Icons.Default.Info)
}

@Composable
internal fun DreamcastSettings(
    settings: TvSettings,
    preferences: TvSettingsPreferences,
    playlistCount: Int,
    playlistName: String?,
    busy: Boolean,
    playing: Boolean,
    onPlaylistSetup: () -> Unit,
    onRefresh: () -> Unit,
    onClearCache: suspend () -> Boolean,
    video: @Composable (Modifier) -> Unit,
    appearanceSettings: @Composable () -> Unit,
    clockSettings: @Composable () -> Unit
) {
    val palette = LocalTvPalette.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(SettingsSection.General) }
    var notice by remember { mutableStateOf<Int?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<SettingPicker?>(null) }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            notice = fileResult(R.string.settings_saved) { preferences.backup(uri) }
        }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            notice = fileResult(R.string.settings_restored) { preferences.restore(uri) }
        }
    }
    val backup = {
        try {
            saveFile.launch("dreamcast-tv-settings.json")
        } catch (_: ActivityNotFoundException) {
            notice = R.string.settings_file_error
        }
    }
    val restore = {
        try {
            openFile.launch(arrayOf("application/json", "text/plain"))
        } catch (_: ActivityNotFoundException) {
            notice = R.string.settings_file_error
        }
    }
    fun update(transform: (TvSettings) -> TvSettings) {
        scope.launch {
            try {
                preferences.update(transform)
            } catch (_: IOException) {
                notice = R.string.settings_file_error
            }
        }
    }

    val handleBack = LocalAppBack.current
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { handleBack { confirmClear = false } },
            title = { Text(stringResource(R.string.settings_cache_confirm)) },
            text = { Text(stringResource(R.string.settings_cache_confirm_detail)) },
            dismissButton = {
                TvActionButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.clock_cancel)) }
            },
            confirmButton = {
                TvActionButton(onClick = {
                    confirmClear = false
                    clearing = true
                    notice = R.string.settings_cache_status
                    scope.launch {
                        try {
                            notice = if (onClearCache()) R.string.settings_cache_cleared else R.string.settings_cache_error
                        } finally {
                            clearing = false
                        }
                    }
                }) { Text(stringResource(R.string.settings_clear_cache)) }
            }
        )
    }

    picker?.let { choice ->
        AlertDialog(
            onDismissRequest = { handleBack { picker = null } },
            title = { Text(stringResource(choice.title)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 232.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(choice.options, key = { it.label }) { option ->
                        TvNavigationItem(
                            onClick = {
                                picker = null
                                option.select()
                            },
                            selected = option.selected,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 37.dp),
                            restingFill = palette.raised
                        ) { Text(option.label, maxLines = 1) }
                    }
                }
            },
            confirmButton = { TvActionButton(onClick = { picker = null }) { Text(stringResource(R.string.clock_cancel)) } }
        )
    }

    val startupLabels = StartupPage.entries.associateWith { stringResource(it.label) }
    val refreshLabels = GuideRefresh.entries.associateWith { stringResource(it.label) }
    val default = stringResource(R.string.settings_default)
    val languages = remember(default) {
        listOf("" to default) + listOf("en", "es", "fr", "de", "it", "pt", "ar", "hi", "zh", "ja")
            .map { it to Locale.forLanguageTag(it).displayLanguage }
    }
    fun chooseStartup() {
        picker = SettingPicker(R.string.settings_startup, StartupPage.entries.map { page ->
            SettingOption(startupLabels.getValue(page), settings.startup == page) { update { it.copy(startup = page) } }
        })
    }
    fun chooseRefresh() {
        picker = SettingPicker(R.string.settings_epg_refresh, GuideRefresh.entries.map { refresh ->
            SettingOption(refreshLabels.getValue(refresh), settings.guideRefresh == refresh) {
                update { it.copy(guideRefresh = refresh) }
            }
        })
    }
    fun chooseAudio() {
        picker = SettingPicker(R.string.settings_audio, languages.map { (tag, name) ->
            SettingOption(name, settings.audioLanguage == tag) { update { it.copy(audioLanguage = tag) } }
        })
    }
    val audioLabel = languages.firstOrNull { it.first == settings.audioLanguage }?.second ?: default

    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(15.dp)) {
        LazyColumn(
            Modifier.weight(.86f).fillMaxHeight().clip(RoundedCornerShape(17.dp))
                .tvSurface(palette, RoundedCornerShape(17.dp)),
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            items(SettingsSection.entries, key = { it.name }) { section ->
                TvNavigationItem(
                    onClick = { selected = section },
                    selected = selected == section,
                    modifier = Modifier.fillMaxWidth().height(30.dp)
                ) {
                    Icon(section.icon, contentDescription = null, modifier = Modifier.size(14.dp))
                    SettingsText(stringResource(section.title), Modifier.weight(1f))
                }
            }
        }

        Column(
            Modifier.weight(1.65f).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                .background(palette.raised.copy(alpha = .58f)).padding(10.dp)
        ) {
            key(selected) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (selected == SettingsSection.Appearance) {
                        Text(
                            stringResource(selected.title), fontSize = 23.sp, lineHeight = 27.sp,
                            fontWeight = FontWeight.Bold, color = TextWhite
                        )
                    } else {
                        SettingsHeading(selected.title)
                    }
                    when (selected) {
                        SettingsSection.General -> {
                            SettingsRow(R.string.settings_startup, Icons.Default.LiveTv, startupLabels.getValue(settings.startup), action = ::chooseStartup)
                            SettingsToggle(R.string.settings_auto_resume, Icons.Default.History, settings.autoResume) { update { value -> value.copy(autoResume = it) } }
                            SettingsToggle(R.string.settings_confirm_exit, Icons.Default.PowerSettingsNew, settings.confirmExit) { update { value -> value.copy(confirmExit = it) } }
                            SettingsRow(R.string.settings_epg_refresh, Icons.Default.Sync, refreshLabels.getValue(settings.guideRefresh), action = ::chooseRefresh)
                            SettingsRow(R.string.settings_subtitles, Icons.Default.Subtitles,
                                stringResource(if (settings.subtitles) R.string.settings_on else R.string.settings_off)) {
                                selected = SettingsSection.Playback
                            }
                            SettingsRow(R.string.settings_audio, Icons.Default.Language, audioLabel, action = ::chooseAudio)
                            Spacer(Modifier.height(10.dp))
                            SettingsHeading(R.string.settings_more)
                            SettingsRow(R.string.settings_playlists, Icons.Default.Storage) { selected = SettingsSection.Sources }
                            SettingsRow(R.string.settings_guide_sources, Icons.AutoMirrored.Filled.ListAlt) { selected = SettingsSection.Guide }
                            SettingsRow(R.string.settings_backup, Icons.Default.CloudUpload) { selected = SettingsSection.Backup }
                            SettingsRow(R.string.settings_about, Icons.Default.Info) { selected = SettingsSection.About }
                        }
                        SettingsSection.Playback -> {
                            SettingsToggle(R.string.settings_subtitles, Icons.Default.Subtitles, settings.subtitles) { update { value -> value.copy(subtitles = it) } }
                            SettingsRow(R.string.settings_audio, Icons.Default.Language, audioLabel, action = ::chooseAudio)
                        }
                        SettingsSection.Guide -> {
                            SettingsRow(R.string.settings_epg_refresh, Icons.Default.Sync, refreshLabels.getValue(settings.guideRefresh), action = ::chooseRefresh)
                            Text(stringResource(R.string.settings_source_info), color = TextGrey, fontSize = 11.sp)
                            SettingsRow(R.string.settings_refresh_action, Icons.Default.Refresh, enabled = !busy && !clearing, action = onRefresh)
                        }
                        SettingsSection.Backup -> {
                            SettingsRow(R.string.settings_backup_action, Icons.Default.Save, action = backup)
                            SettingsRow(R.string.settings_restore_action, Icons.Default.Restore, action = restore)
                            SettingsRow(R.string.settings_clear_cache, Icons.Default.CleaningServices, enabled = !busy && !clearing) { confirmClear = true }
                        }
                        SettingsSection.Appearance -> appearanceSettings()
                        SettingsSection.Clock -> clockSettings()
                        SettingsSection.Sources -> {
                            SettingsValue(R.string.playlist_name, playlistName.orEmpty())
                            SettingsValue(R.string.settings_channel_count, playlistCount.toString())
                            SettingsRow(R.string.playlist_setup, Icons.AutoMirrored.Filled.ListAlt, enabled = !busy && !clearing, action = onPlaylistSetup)
                        }
                        SettingsSection.About -> {
                            SettingsHeading(R.string.app_name)
                            SettingsValue(R.string.settings_android_version, "0.1.0")
                        }
                    }
                }
            }
        }

        Column(
            Modifier.weight(1.6f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1.62f).clip(RoundedCornerShape(1.dp))
                    .background(palette.raised.copy(alpha = .65f))
                    .border(1.dp, palette.outline),
                contentAlignment = Alignment.Center
            ) {
                if (playing) {
                    video(Modifier.fillMaxSize())
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.LiveTv, contentDescription = null, tint = TextGrey, modifier = Modifier.size(32.dp))
                        SettingsText(stringResource(R.string.settings_preview_empty), color = TextGrey)
                    }
                }
            }
            SettingsHeading(R.string.settings_quick)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QuickAction(R.string.settings_backup_action, R.string.settings_backup_detail, Icons.Default.Save, Modifier.weight(1f), action = backup)
                QuickAction(R.string.settings_restore_action, R.string.settings_restore_detail, Icons.Default.Restore, Modifier.weight(1f), action = restore)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QuickAction(R.string.settings_refresh_action, R.string.settings_refresh_detail, Icons.Default.Refresh,
                    Modifier.weight(1f), enabled = !busy && !clearing) {
                    notice = R.string.settings_refresh_started
                    onRefresh()
                }
                QuickAction(R.string.settings_clear_cache, R.string.settings_cache_detail, Icons.Default.CleaningServices,
                    Modifier.weight(1f), enabled = !busy && !clearing) { confirmClear = true }
            }
            notice?.let { Text(stringResource(it), color = TextGrey, fontSize = 11.sp) }
        }
    }
}

private data class SettingPicker(val title: Int, val options: List<SettingOption>)
private data class SettingOption(val label: String, val selected: Boolean, val select: () -> Unit)

private suspend fun fileResult(success: Int, operation: suspend () -> Unit): Int = try {
    operation()
    success
} catch (_: IOException) {
    R.string.settings_file_error
} catch (_: JSONException) {
    R.string.settings_file_error
} catch (_: IllegalArgumentException) {
    R.string.settings_file_error
} catch (_: SecurityException) {
    R.string.settings_file_error
}

@Composable
private fun SettingsHeading(label: Int) {
    Text(stringResource(label), color = TextGrey, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun SettingsText(text: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    Text(text, modifier, color = color, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun SettingsValue(title: Int, value: String) {
    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SettingsText(stringResource(title), Modifier.weight(1f))
        SettingsText(value, color = TextGrey)
    }
}

@Composable
private fun SettingsRow(title: Int, icon: ImageVector, value: String? = null, enabled: Boolean = true, action: () -> Unit) {
    SettingsCard(icon, title, enabled, action) {
        if (value != null) SettingsText(value, color = LocalContentColor.current.copy(alpha = .72f))
        Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(13.dp))
    }
}

@Composable
private fun SettingsToggle(title: Int, icon: ImageVector, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingsCard(icon, title, true, { onChange(!checked) }) {
        Switch(checked = checked, onCheckedChange = null, modifier = Modifier.height(22.dp))
    }
}

@Composable
private fun SettingsCard(
    icon: ImageVector, title: Int, enabled: Boolean, action: () -> Unit,
    trailing: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    val palette = LocalTvPalette.current
    TvNavigationItem(
        onClick = action,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 31.dp).border(1.dp, palette.outline, shape),
        shape = shape,
        restingFill = palette.raised.copy(alpha = .6f),
        padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
        SettingsText(stringResource(title), Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun QuickAction(title: Int, subtitle: Int, icon: ImageVector, modifier: Modifier, enabled: Boolean = true, action: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val palette = LocalTvPalette.current
    TvNavigationItem(
        onClick = action,
        enabled = enabled,
        modifier = modifier.height(52.dp).border(1.dp, palette.outline, shape),
        shape = shape,
        restingFill = palette.raised.copy(alpha = .66f),
        padding = PaddingValues(horizontal = 7.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp))
        Column(Modifier.weight(1f)) {
            SettingsText(stringResource(title))
            Text(
                stringResource(subtitle), color = LocalContentColor.current.copy(alpha = .7f),
                fontSize = 9.sp, lineHeight = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    }
}
