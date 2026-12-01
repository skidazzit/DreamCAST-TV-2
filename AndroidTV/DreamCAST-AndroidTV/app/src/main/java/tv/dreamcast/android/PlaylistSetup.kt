package tv.dreamcast.android

import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal fun httpPlaylistUri(address: String): URI? {
    val uri = try { URI(address.trim()) } catch (_: URISyntaxException) { return null }
    return uri.takeIf {
        (it.scheme.equals("https", ignoreCase = true) || it.scheme.equals("http", ignoreCase = true)) &&
            it.host != null && it.userInfo == null && it.fragment == null
    }
}

internal fun xtreamPlaylistAddress(server: String, username: String, password: String): String? {
    val base = httpPlaylistUri(server)?.takeIf { it.rawQuery == null } ?: return null
    if (username.isBlank() || password.isBlank()) return null
    val user = URLEncoder.encode(username.trim(), Charsets.UTF_8.name())
    val secret = URLEncoder.encode(password, Charsets.UTF_8.name())
    val endpoint = base.toASCIIString().trimEnd('/').removeSuffix("/get.php")
    return "$endpoint/get.php?username=$user&password=$secret&type=m3u_plus&output=ts"
}

internal fun xtreamGuideAddress(address: String): String? {
    val uri = httpPlaylistUri(address) ?: return null
    if (!uri.rawPath.endsWith("/get.php")) return null
    val query = uri.rawQuery?.split('&') ?: return null
    val user = query.firstOrNull { it.startsWith("username=") && it.length > "username=".length }
        ?: return null
    val password = query.firstOrNull { it.startsWith("password=") && it.length > "password=".length }
        ?: return null
    return uri.toASCIIString().substringBefore('?').removeSuffix("get.php") + "xmltv.php?$user&$password"
}

@Composable
private fun SetupBackupRestore(
    preferences: TvSettingsPreferences,
    enabled: Boolean,
    onRestored: (TvSettings) -> Unit
) {
    val scope = rememberCoroutineScope()
    val handleBack = LocalAppBack.current
    var choosingBackup by remember { mutableStateOf(false) }
    var restoringBackup by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Int?>(null) }

    fun restore(success: Int, missing: Int = R.string.settings_file_error, operation: suspend () -> Unit) {
        if (restoringBackup) return
        choosingBackup = false
        restoringBackup = true
        notice = R.string.settings_restore_progress
        scope.launch {
            try {
                val result = fileResult(success, missing, operation)
                notice = result
                if (result == success) onRestored(preferences.settings.first())
            } finally {
                restoringBackup = false
            }
        }
    }

    fun restoreDownloads() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            restore(R.string.settings_imported_downloads, R.string.settings_no_download_backup) {
                preferences.importFromDownloads()
            }
        } else {
            notice = R.string.settings_no_file_picker
        }
    }

    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) notice = R.string.settings_import_cancelled
        else restore(R.string.settings_restored) { preferences.restore(uri) }
    }

    TvActionButton(onClick = { choosingBackup = true }, enabled = enabled && !restoringBackup) {
        Text(stringResource(R.string.setup_restore_backup))
    }
    notice?.let { SettingsNotice(it) }

    if (choosingBackup) {
        val dismiss = { choosingBackup = false }
        AlertDialog(
            onDismissRequest = { handleBack(dismiss) },
            title = {
                DialogCenterShortcut()
                Text(stringResource(R.string.setup_restore_backup))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.setup_restore_backup_detail))
                    TvActionButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            dismiss()
                            try {
                                openBackup.launch(arrayOf("application/json", "text/plain"))
                            } catch (_: ActivityNotFoundException) {
                                restoreDownloads()
                            }
                        }
                    ) { Text(stringResource(R.string.settings_import_backup)) }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        TvActionButton(onClick = ::restoreDownloads, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.settings_import_downloads))
                        }
                    }
                    TvActionButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            restore(R.string.settings_restored_device, R.string.settings_no_backup) {
                                preferences.restoreOnDevice()
                            }
                        }
                    ) { Text(stringResource(R.string.settings_restore_device)) }
                }
            },
            confirmButton = {
                TvActionButton(onClick = dismiss) { Text(stringResource(R.string.clock_cancel)) }
            }
        )
    }
}

@Composable
internal fun PlaylistSetup(
    directory: XtreamProviders,
    restoring: Boolean,
    loading: Boolean,
    status: String,
    backupPreferences: TvSettingsPreferences?,
    onSettingsRestored: (TvSettings) -> Unit,
    onDismiss: (() -> Unit)?,
    onLoad: (PlaylistSource) -> Unit
) {
    val palette = LocalTvPalette.current
    val initialFocus = remember { FocusRequester() }
    var xtream by remember { mutableStateOf(true) }
    var name by remember { mutableStateOf("") }
    var m3u by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    var providerId by remember { mutableStateOf<String?>(null) }
    var custom by remember { mutableStateOf(false) }
    var providers by remember { mutableStateOf<ProviderDirectory?>(null) }
    var retry by remember { mutableStateOf(0) }
    var loadingProviders by remember { mutableStateOf(true) }
    val choices = providers?.providers.orEmpty().filter { it.enabled }
    val provider = choices.firstOrNull { it.id == providerId }

    LaunchedEffect(restoring) {
        if (!restoring) initialFocus.requestFocus()
    }
    LaunchedEffect(xtream, restoring, retry) {
        if (!xtream || restoring) return@LaunchedEffect
        loadingProviders = true
        providers = directory.list(force = retry > 0)
        loadingProviders = false
    }
    AppBackHandler(enabled = onDismiss != null && !loading) { onDismiss?.invoke() }

    Row(
        Modifier.fillMaxSize().tvWallpaper(palette, ambient = false).padding(horizontal = 48.dp, vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(48.dp)
    ) {
        Column(
            Modifier.weight(0.85f).tvSurface(palette, RoundedCornerShape(20.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Image(
                painterResource(R.drawable.dreamcast_header_logo),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.size(width = 146.dp, height = 86.dp),
                alignment = Alignment.CenterStart
            )
            Text(stringResource(R.string.setup_add_playlist), style = MaterialTheme.typography.headlineLarge)
            Text(stringResource(R.string.setup_connect), color = TextGrey)
            Text(if (restoring) stringResource(R.string.setup_restoring) else status, color = TextGrey)
            if (!restoring && backupPreferences != null) {
                SetupBackupRestore(backupPreferences, enabled = !loading, onRestored = onSettingsRestored)
            }
        }
        if (restoring) {
            Box(Modifier.weight(1.15f).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                Modifier.weight(1.15f).tvSurface(palette, RoundedCornerShape(20.dp))
                    .verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvFilterChip(
                        selected = xtream,
                        onClick = { xtream = true; invalid = false },
                        label = { Text(stringResource(R.string.playlist_xtream)) },
                        enabled = !loading,
                        modifier = Modifier.focusRequester(initialFocus)
                    )
                    TvFilterChip(!xtream, { xtream = false; invalid = false }, { Text(stringResource(R.string.playlist_m3u)) }, enabled = !loading)
                }
                PlaylistField(name, { name = it }, R.string.playlist_name, enabled = !loading)
                if (xtream) {
                    ProviderPicker(
                        choices = choices,
                        selected = provider,
                        custom = custom,
                        enabled = !loading,
                        onSelect = {
                            providerId = it?.id
                            custom = it == null
                            invalid = false
                        }
                    )
                    when {
                        loadingProviders -> Text(stringResource(R.string.setup_loading_providers), color = TextGrey)
                        choices.isEmpty() -> {
                            Text(
                                stringResource(if (providers?.available == true) R.string.setup_provider_empty else R.string.setup_provider_unavailable),
                                color = TextGrey
                            )
                            TvActionButton(enabled = !loading, onClick = { retry++ }) {
                                Text(stringResource(R.string.setup_retry_providers))
                            }
                        }
                    }
                    if (custom) PlaylistField(server, { server = it }, R.string.playlist_server, KeyboardType.Uri, enabled = !loading)
                    PlaylistField(user, { user = it }, R.string.playlist_username, enabled = !loading)
                    PlaylistField(password, { password = it }, R.string.playlist_password, KeyboardType.Password, enabled = !loading)
                } else {
                    PlaylistField(m3u, { m3u = it }, R.string.playlist_m3u, KeyboardType.Uri, masked = true, enabled = !loading)
                }
                if (invalid) Text(stringResource(R.string.playlist_invalid), color = MaterialTheme.colorScheme.error)
                val fallback = stringResource(R.string.playlist_m3u)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvActionButton(
                        enabled = !loading && (!xtream || custom || provider != null),
                        onClick = {
                            val address = if (xtream) xtreamPlaylistAddress(provider?.server ?: server, user, password)
                                else httpPlaylistUri(m3u)?.toASCIIString()
                            if (address == null || (xtream && name.isBlank())) invalid = true
                            else onLoad(PlaylistSource(name.trim().ifEmpty { fallback }, address, provider?.id?.takeIf { xtream }))
                        }
                    ) { Text(stringResource(R.string.playlist_save), maxLines = 1) }
                    if (onDismiss != null) {
                        TvActionButton(enabled = !loading, onClick = onDismiss) {
                            Text(stringResource(R.string.clock_cancel), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderPicker(
    choices: List<XtreamProvider>,
    selected: XtreamProvider?,
    custom: Boolean,
    enabled: Boolean,
    onSelect: (XtreamProvider?) -> Unit
) {
    val handleBack = LocalAppBack.current
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(stringResource(R.string.setup_provider), color = TextGrey)
        Box {
            TvActionButton(enabled = enabled, onClick = { expanded = true }) {
                Text(selected?.name ?: stringResource(if (custom) R.string.setup_custom_provider else R.string.setup_choose_provider))
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { handleBack { expanded = false } },
                properties = PopupProperties(focusable = true, dismissOnClickOutside = false)
            ) {
                Column(Modifier.popupCenterShortcut()) {
                    for (provider in choices) {
                        TvNavigationItem(
                            onClick = { expanded = false; onSelect(provider) },
                            selected = selected?.id == provider.id,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        ) { Text(provider.name) }
                    }
                    TvNavigationItem(
                        onClick = { expanded = false; onSelect(null) },
                        selected = custom,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    ) { Text(stringResource(R.string.setup_custom_provider)) }
                }
            }
        }
    }
}

@Composable
private fun PlaylistField(
    value: String,
    update: (String) -> Unit,
    label: Int,
    type: KeyboardType = KeyboardType.Text,
    masked: Boolean = type == KeyboardType.Password,
    enabled: Boolean = true
) {
    OutlinedTextField(
        value = value,
        enabled = enabled,
        onValueChange = update,
        modifier = Modifier.fillMaxWidth().tvControlFocus(),
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None
    )
}
