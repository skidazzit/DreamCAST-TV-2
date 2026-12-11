package tv.dreamcast.android

import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.FileNotFoundException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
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
    Hints(R.string.settings_hints, Icons.Default.HelpOutline),
    About(R.string.settings_about, Icons.Default.Info)
}

@Composable
internal fun DreamcastSettings(
    settings: TvSettings,
    preferences: TvSettingsPreferences,
    playlistCount: Int,
    playlistName: String?,
    busy: Boolean,
    onPlaylistSetup: () -> Unit,
    onRefresh: () -> Unit,
    onClearCache: suspend () -> Boolean,
    preview: @Composable () -> Unit,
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
    var transferringSettings by remember { mutableStateOf(false) }

    fun transferSettings(progress: Int, success: Int, missing: Int = R.string.settings_file_error, operation: suspend () -> Unit) {
        if (transferringSettings) return
        transferringSettings = true
        notice = progress
        scope.launch {
            try {
                notice = fileResult(success, missing, operation)
            } finally {
                transferringSettings = false
            }
        }
    }

    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) notice = R.string.settings_export_cancelled
        else transferSettings(R.string.settings_backup_progress, R.string.settings_saved) { preferences.backup(uri) }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) notice = R.string.settings_import_cancelled
        else transferSettings(R.string.settings_restore_progress, R.string.settings_restored) { preferences.restore(uri) }
    }
    fun backupDevice() {
        transferSettings(R.string.settings_backup_progress, R.string.settings_saved_device) { preferences.backupOnDevice() }
    }
    fun restoreDevice() {
        transferSettings(R.string.settings_restore_progress, R.string.settings_restored_device, R.string.settings_no_backup) {
            preferences.restoreOnDevice()
        }
    }
    val exportBackup = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            transferSettings(R.string.settings_backup_progress, R.string.settings_exported_downloads) {
                preferences.exportToDownloads()
            }
        } else {
            try {
                saveFile.launch("dreamcast-tv-settings.json")
            } catch (_: ActivityNotFoundException) {
                notice = R.string.settings_no_file_picker
            }
        }
    }
    fun restoreLatestExport() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            transferSettings(R.string.settings_restore_progress, R.string.settings_imported_downloads, R.string.settings_no_download_backup) {
                preferences.importFromDownloads()
            }
        } else {
            notice = R.string.settings_no_file_picker
        }
    }
    val importBackup = {
        try {
            openFile.launch(arrayOf("application/json", "text/plain"))
        } catch (_: ActivityNotFoundException) {
            restoreLatestExport()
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
            title = {
                DialogCenterShortcut()
                Text(stringResource(R.string.settings_cache_confirm))
            },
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
            title = {
                DialogCenterShortcut()
                Text(stringResource(choice.title))
            },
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
                val contentModifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                Column(
                    if (selected == SettingsSection.Hints) contentModifier.focusGroup() else contentModifier,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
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
                            val decodingLabels = VideoDecoding.entries.associateWith { stringResource(it.label) }
                            val engineLabels = PlaybackEngine.entries.associateWith { stringResource(it.label) }
                            SettingsRow(R.string.player_engine, Icons.Default.PlayArrow, engineLabels.getValue(settings.playbackEngine)) {
                                picker = SettingPicker(R.string.player_engine, PlaybackEngine.entries.map { engine ->
                                    SettingOption(engineLabels.getValue(engine), engine == settings.playbackEngine) {
                                        update { value -> value.copy(playbackEngine = engine) }
                                    }
                                })
                            }
                            SettingsRow(R.string.player_video_decoding, Icons.Default.PlayArrow, decodingLabels.getValue(settings.videoDecoding)) {
                                picker = SettingPicker(R.string.player_video_decoding, VideoDecoding.entries.map { decoding ->
                                    SettingOption(decodingLabels.getValue(decoding), decoding == settings.videoDecoding) {
                                        update { value -> value.copy(videoDecoding = decoding) }
                                    }
                                })
                            }
                            SettingsToggle(R.string.player_auto_reconnect, Icons.Default.Sync, settings.autoReconnect) {
                                update { value -> value.copy(autoReconnect = it) }
                            }
                            val bufferLabels = PlayerBufferSize.entries.associateWith { stringResource(it.label) }
                            SettingsRow(R.string.player_buffer_size, Icons.Default.Sync, bufferLabels.getValue(settings.bufferSize)) {
                                picker = SettingPicker(R.string.player_buffer_size, PlayerBufferSize.entries.map { size ->
                                    SettingOption(bufferLabels.getValue(size), size == settings.bufferSize) {
                                        update { value -> value.copy(bufferSize = size) }
                                    }
                                })
                            }
                            val sizingLabels = VideoFit.entries.associateWith { stringResource(it.label) }
                            SettingsRow(R.string.player_video_size, Icons.Default.AspectRatio, sizingLabels.getValue(settings.videoFit)) {
                                picker = SettingPicker(R.string.player_video_size, VideoFit.entries.map { fit ->
                                    SettingOption(sizingLabels.getValue(fit), fit == settings.videoFit) {
                                        update { value -> value.copy(videoFit = fit) }
                                    }
                                })
                            }
                            SettingsToggle(R.string.settings_subtitles, Icons.Default.Subtitles, settings.subtitles) { update { value -> value.copy(subtitles = it) } }
                            SettingsRow(R.string.settings_audio, Icons.Default.Language, audioLabel, action = ::chooseAudio)
                        }
                        SettingsSection.Guide -> {
                            SettingsRow(R.string.settings_epg_refresh, Icons.Default.Sync, refreshLabels.getValue(settings.guideRefresh), action = ::chooseRefresh)
                            Text(stringResource(R.string.settings_source_info), color = TextGrey, fontSize = 11.sp)
                            SettingsRow(R.string.settings_refresh_action, Icons.Default.Refresh, enabled = !busy && !clearing, action = onRefresh)
                        }
                        SettingsSection.Backup -> {
                            notice?.let { SettingsNotice(it) }
                            BackupQrButton(preferences, allowDownload = true, enabled = !transferringSettings)
                            SettingsRow(R.string.settings_backup_device, Icons.Default.Save, enabled = !transferringSettings, action = ::backupDevice)
                            SettingsRow(R.string.settings_restore_device, Icons.Default.Restore, enabled = !transferringSettings, action = ::restoreDevice)
                            SettingsRow(R.string.settings_export_backup, Icons.Default.UploadFile, enabled = !transferringSettings, action = exportBackup)
                            Text(stringResource(R.string.settings_backup_credentials), color = TextGrey, fontSize = 11.sp)
                            SettingsRow(R.string.settings_import_backup, Icons.Default.FileOpen, enabled = !transferringSettings, action = importBackup)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                SettingsRow(R.string.settings_import_downloads, Icons.Default.Download, enabled = !transferringSettings, action = ::restoreLatestExport)
                            }
                            SettingsRow(R.string.settings_clear_cache, Icons.Default.CleaningServices, enabled = !busy && !clearing) { confirmClear = true }
                        }
                        SettingsSection.Appearance -> appearanceSettings()
                        SettingsSection.Clock -> clockSettings()
                        SettingsSection.Sources -> {
                            SettingsValue(R.string.playlist_name, playlistName.orEmpty())
                            SettingsValue(R.string.settings_channel_count, playlistCount.toString())
                            SettingsRow(R.string.playlist_setup, Icons.AutoMirrored.Filled.ListAlt, enabled = !busy && !clearing, action = onPlaylistSetup)
                        }
                        SettingsSection.Hints -> {
                            SettingsHeading(R.string.hints_remote_shortcuts)
                            ShortcutHint(R.string.hints_select, R.string.hints_select_detail)
                            ShortcutHint(R.string.hints_double_select, R.string.hints_double_select_detail)
                            ShortcutHint(R.string.hints_hold_select, R.string.hints_hold_select_detail)
                            ShortcutHint(R.string.hints_left, R.string.hints_left_detail)
                            ShortcutHint(R.string.hints_up_info, R.string.hints_up_info_detail)
                            ShortcutHint(R.string.hints_double_back, R.string.hints_double_back_detail)
                            ShortcutHint(R.string.hints_home, R.string.hints_home_detail)
                            SettingsHeading(R.string.multiview_title)
                            ShortcutHint(R.string.hints_multiview_layout, R.string.hints_multiview_layout_detail)
                            ShortcutHint(R.string.hints_multiview_fullscreen, R.string.hints_multiview_fullscreen_detail)
                            ShortcutHint(R.string.hints_multiview_swap, R.string.hints_multiview_swap_detail)
                            ShortcutHint(R.string.hints_multiview_move, R.string.hints_multiview_move_detail)
                            ShortcutHint(R.string.hints_multiview_back, R.string.hints_multiview_back_detail)
                        }
                        SettingsSection.About -> {
                            SettingsHeading(R.string.app_name)
                            Text(
                                stringResource(R.string.about_app_summary),
                                color = TextWhite, fontSize = 13.sp, lineHeight = 18.sp
                            )
                            SettingsHeading(R.string.about_discord_label)
                            val discordInvite = stringResource(R.string.about_discord_invite)
                            Text(discordInvite, color = TextWhite, fontSize = 13.sp)
                            Image(
                                painter = painterResource(R.drawable.dreamcast_discord_qr),
                                contentDescription = stringResource(R.string.about_discord_qr),
                                modifier = Modifier.size(160.dp).tvControlFocus().focusable()
                            )
                            SettingsValue(R.string.settings_android_version, BuildConfig.VERSION_NAME)
                        }
                    }
                }
            }
        }

        Column(
            Modifier.weight(1.6f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            preview()
            SettingsHeading(R.string.settings_quick)
            if (selected != SettingsSection.Backup) notice?.let { SettingsNotice(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QuickAction(R.string.settings_backup_action, R.string.settings_backup_detail, Icons.Default.Save, Modifier.weight(1f), enabled = !transferringSettings, action = ::backupDevice)
                QuickAction(R.string.settings_restore_action, R.string.settings_restore_detail, Icons.Default.Restore, Modifier.weight(1f), enabled = !transferringSettings, action = ::restoreDevice)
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
        }
    }
}

private data class SettingPicker(val title: Int, val options: List<SettingOption>)
private data class SettingOption(val label: String, val selected: Boolean, val select: () -> Unit)

internal suspend fun fileResult(success: Int, missing: Int, operation: suspend () -> Unit): Int = try {
    operation()
    success
} catch (_: FileNotFoundException) {
    missing
} catch (_: IOException) {
    R.string.settings_file_error
} catch (_: JSONException) {
    R.string.settings_file_error
} catch (_: IllegalArgumentException) {
    R.string.settings_file_error
} catch (_: SecurityException) {
    R.string.settings_file_error
} catch (_: GeneralSecurityException) {
    R.string.settings_file_error
} catch (_: ProviderException) {
    R.string.settings_file_error
}

@Composable
internal fun SettingsNotice(message: Int) {
    val palette = LocalTvPalette.current
    val shape = RoundedCornerShape(8.dp)
    Text(
        stringResource(message),
        modifier = Modifier.fillMaxWidth().background(palette.raised, shape).border(1.dp, palette.outline, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 9.dp, vertical = 6.dp),
        color = TextWhite,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
}

@Composable
private fun SettingsHeading(label: Int) {
    Text(stringResource(label), color = TextGrey, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun ShortcutHint(button: Int, action: Int) {
    val palette = LocalTvPalette.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(palette.raised.copy(alpha = .6f))
            .border(1.dp, palette.outline, shape)
            .tvControlFocus(shape).focusable()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(button), Modifier.weight(1f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(action), Modifier.weight(2f), color = TextGrey, fontSize = 11.sp, lineHeight = 14.sp)
    }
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
