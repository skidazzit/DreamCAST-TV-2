package tv.dreamcast.android

import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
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

    fun restore(success: Int, missing: Int = R.string.settings_file_error, operation: suspend () -> Boolean) {
        if (restoringBackup) return
        choosingBackup = false
        restoringBackup = true
        notice = R.string.settings_restore_progress
        scope.launch {
            try {
                var hasPlaylist = false
                val result = fileResult(success, missing) { hasPlaylist = operation() }
                notice = if (result == success && !hasPlaylist) R.string.backup_restored_settings_only else result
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
        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.size(6.dp))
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
                    BackupQrButton(preferences, allowDownload = false)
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
    backupPreferences: TvSettingsPreferences,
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

    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Color(0xFF0A1B34), Color(0xFF06355A), Color(0xFF06172F)))
        ).padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        if (restoring) {
            CircularProgressIndicator()
        } else {
            Column(
                Modifier.widthIn(max = 446.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.setup_add_playlist),
                            fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, color = TextWhite
                        )
                        Text(stringResource(R.string.setup_connect), color = TextGrey, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    Image(
                        painterResource(R.drawable.dreamcast_header_logo),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier.size(width = 100.dp, height = 48.dp)
                    )
                }
                SetupBackupRestore(backupPreferences, enabled = !loading, onRestored = onSettingsRestored)
                Row(
                    Modifier.fillMaxWidth().tvSurface(palette, CircleShape).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TvFilterChip(
                        selected = xtream,
                        onClick = { xtream = true; invalid = false },
                        label = { Text(stringResource(R.string.playlist_xtream)) },
                        enabled = !loading,
                        modifier = Modifier.weight(1f).focusRequester(initialFocus)
                    )
                    TvFilterChip(
                        selected = !xtream,
                        onClick = { xtream = false; invalid = false },
                        label = { Text(stringResource(R.string.playlist_m3u)) },
                        enabled = !loading,
                        modifier = Modifier.weight(1f)
                    )
                }
                PlaylistField(name, { name = it }, R.string.playlist_name, enabled = !loading, placeholder = R.string.setup_name_example)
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
                        loadingProviders -> Text(stringResource(R.string.setup_loading_providers), color = TextGrey, fontSize = 11.sp)
                        choices.isEmpty() -> {
                            Text(
                                stringResource(if (providers?.available == true) R.string.setup_provider_empty else R.string.setup_provider_unavailable),
                                color = TextGrey, fontSize = 11.sp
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
                if (invalid) Text(stringResource(R.string.playlist_invalid), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                Text(stringResource(R.string.setup_credentials_local), color = TextGrey, fontSize = 11.sp, lineHeight = 15.sp)
                if (status.isNotBlank() && status != stringResource(R.string.playlist_add_prompt)) {
                    Text(status, color = TextGrey, fontSize = 11.sp)
                }
                val fallback = stringResource(R.string.playlist_m3u)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvActionButton(
                        enabled = !loading && (!xtream || custom || provider != null),
                        onClick = {
                            val address = if (xtream) xtreamPlaylistAddress(provider?.server ?: server, user, password)
                                else httpPlaylistUri(m3u)?.toASCIIString()
                            if (address == null || (xtream && name.isBlank())) invalid = true
                            else onLoad(PlaylistSource(name.trim().ifEmpty { fallback }, address, provider?.id?.takeIf { xtream }))
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.setup_add_playlist), maxLines = 1)
                    }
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
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SetupFieldLabel(R.string.setup_provider)
        Box {
            TvNavigationItem(
                enabled = enabled,
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                restingFill = Color(0xFF103B5E),
                arrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Dns, contentDescription = null, modifier = Modifier.size(17.dp))
                Text(
                    selected?.name ?: stringResource(if (custom) R.string.setup_custom_provider else R.string.setup_choose_provider),
                    Modifier.weight(1f), maxLines = 1
                )
                Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(17.dp))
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
private fun SetupFieldLabel(label: Int) {
    Text(
        stringResource(label).uppercase(), Modifier.padding(start = 2.dp),
        color = TextGrey, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.7.sp
    )
}

@Composable
private fun PlaylistField(
    value: String,
    update: (String) -> Unit,
    label: Int,
    type: KeyboardType = KeyboardType.Text,
    masked: Boolean = type == KeyboardType.Password,
    enabled: Boolean = true,
    placeholder: Int = label
) {
    var editing by remember { mutableStateOf(false) }
    var returnFocus by remember { mutableStateOf(false) }
    val editorFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    fun finishEditing() {
        returnFocus = true
        editing = false
        keyboard?.hide()
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SetupFieldLabel(label)
        if (!editing || !enabled) {
            TvNavigationItem(
                onClick = { editing = true },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRequester(fieldFocus),
                restingFill = Color(0xFF103B5E),
                arrangement = Arrangement.Start
            ) {
                Text(
                    text = when {
                        value.isEmpty() -> stringResource(placeholder)
                        masked -> "••••••••"
                        else -> value
                    },
                    color = if (value.isEmpty()) TextGrey else TextWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LaunchedEffect(enabled) {
                editing = false
                if (enabled && returnFocus) {
                    returnFocus = false
                    fieldFocus.requestFocus()
                }
            }
            return@Column
        }
        var editorFocused by remember { mutableStateOf(false) }
        OutlinedTextField(
            value = value,
            enabled = enabled,
            onValueChange = update,
            modifier = Modifier.fillMaxWidth().focusRequester(editorFocus).onFocusChanged { focus ->
                if (focus.isFocused) editorFocused = true
                else if (editorFocused) editing = false
            }.tvControlFocus(),
            placeholder = { Text(stringResource(placeholder), fontSize = 13.sp) },
            textStyle = MaterialTheme.typography.bodyMedium,
            shape = RoundedCornerShape(9.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color(0xFF103B5E),
                unfocusedContainerColor = Color(0xFF103B5E)
            ),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { finishEditing() }),
            visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None
        )
        LaunchedEffect(editorFocus) {
            editorFocus.requestFocus()
            keyboard?.show()
            var wasVisible = false
            snapshotFlow { ime.getBottom(density) > 0 }.collect { visible ->
                if (wasVisible && !visible) finishEditing()
                wasVisible = visible
            }
        }
    }
}
