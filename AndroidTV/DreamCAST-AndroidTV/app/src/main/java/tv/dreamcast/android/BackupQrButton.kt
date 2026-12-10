package tv.dreamcast.android

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

@Composable
internal fun BackupQrButton(
    preferences: TvSettingsPreferences,
    allowDownload: Boolean,
    enabled: Boolean = true
) {
    var open by remember { mutableStateOf(false) }
    TvActionButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
        Text(stringResource(R.string.backup_qr_title))
    }
    if (open) BackupQrDialog(preferences, allowDownload) { open = false }
}

@Composable
private fun BackupQrDialog(preferences: TvSettingsPreferences, allowDownload: Boolean, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val handleBack = LocalAppBack.current
    var transfer by remember { mutableStateOf<BackupLanTransfer?>(null) }
    var password by remember { mutableStateOf("") }
    var editingPassword by remember { mutableStateOf(false) }
    val finishPasswordEntry = { editingPassword = false }
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    var options by remember { mutableStateOf<List<PortableRestore>>(emptyList()) }
    var selected by remember { mutableStateOf<PortableRestore?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Int?>(null) }
    val staged = remember { AtomicReference<ByteArray?>() }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) close()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun runTransferAction(action: suspend () -> Unit) {
        finishPasswordEntry()
        busy = true
        notice = null
        scope.launch {
            try {
                action()
            } catch (failure: GeneralSecurityException) {
                android.util.Log.w("DreamcastBackup", "Backup operation failed: ${failure.javaClass.simpleName}")
                notice = R.string.backup_qr_security_error
            } catch (_: JSONException) {
                notice = R.string.settings_file_error
            } catch (_: IllegalArgumentException) {
                notice = R.string.settings_file_error
            } catch (_: IOException) {
                notice = R.string.settings_file_error
            } catch (failure: java.security.ProviderException) {
                android.util.Log.w("DreamcastBackup", "Backup security provider failed: ${failure.javaClass.simpleName}")
                notice = R.string.backup_qr_security_error
            } finally {
                busy = false
            }
        }
    }

    val session = transfer
    if (session != null) {
        DisposableEffect(session) {
            onDispose { session.close() }
        }
        LaunchedEffect(session) {
            try {
                session.serve()
            } catch (_: IOException) {
                notice = R.string.settings_file_error
                transfer = null
            }
        }
        LaunchedEffect(session) {
            delay(600_000)
            close()
        }
        LaunchedEffect(session, pending) {
            while (pending == null) {
                val upload = staged.get()
                if (upload != null) pending = upload else delay(200)
            }
        }
    }

    val passwordField: @Composable () -> Unit = {
        BackupPassword(password, editingPassword, !busy, { editingPassword = true }, finishPasswordEntry) { password = it }
    }
    AlertDialog(
        onDismissRequest = { if (editingPassword) finishPasswordEntry() else handleBack(close) },
        title = {
            DialogCenterShortcut()
            Text(stringResource(R.string.backup_qr_title))
        },
        text = {
            Column(Modifier.heightIn(max = 370.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    selected != null -> {
                        Text(stringResource(
                            if (selected?.playlistName == null) R.string.backup_confirm_settings_only
                            else R.string.backup_qr_confirm
                        ))
                        selected?.playlistName?.let { Text(it) }
                        if (selected?.skippedAppleFavorites == true) {
                            Text(stringResource(R.string.backup_qr_unmatched_favorites))
                        }
                    }
                    options.isNotEmpty() -> {
                        Text(stringResource(R.string.backup_qr_choose_playlist))
                        options.forEach { choice ->
                            TvActionButton(onClick = { selected = choice }, modifier = Modifier.fillMaxWidth()) {
                                Text(choice.playlistName.orEmpty())
                            }
                        }
                    }
                    pending != null -> {
                        Text(stringResource(R.string.backup_qr_received))
                        passwordField()
                    }
                    session != null -> {
                        val image = remember(session.url) { qrCodeBitmap(session.url) }
                        Image(image, contentDescription = stringResource(R.string.backup_qr_title), modifier = Modifier.size(150.dp))
                        Text(session.url)
                        Text(stringResource(R.string.backup_qr_scan))
                    }
                    else -> {
                        Text(stringResource(if (allowDownload) R.string.backup_qr_start_detail else R.string.backup_qr_restore_detail))
                        if (allowDownload) passwordField()
                    }
                }
                notice?.let { SettingsNotice(it) }
            }
        },
        dismissButton = {
            TvActionButton(onClick = close, enabled = !busy) { Text(stringResource(R.string.clock_cancel)) }
        },
        confirmButton = {
            val keyboard = LocalSoftwareKeyboardController.current
            val focus = LocalFocusManager.current
            fun submit(action: suspend () -> Unit) {
                keyboard?.hide()
                focus.clearFocus(force = true)
                runTransferAction(action)
            }
            when {
                selected != null -> TvActionButton(enabled = !busy, onClick = {
                    val choice = selected ?: return@TvActionButton
                    submit {
                        val restoredPlaylist = preferences.restoreJson(choice.json, choice.appleFavorites)
                        val message = if (!restoredPlaylist && !allowDownload) R.string.backup_restored_settings_only
                            else R.string.settings_restored
                        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                        close()
                    }
                }) { Text(stringResource(R.string.settings_restore_action)) }
                pending != null && options.isEmpty() -> TvActionButton(enabled = !busy, onClick = {
                    val data = pending ?: return@TvActionButton
                    submit {
                        val current = preferences.backupJson(includeSportsKey = true, includePlaylist = false)
                        val decoded = try {
                            withContext(Dispatchers.Default) { PortableBackup.decrypt(data, password, current) }
                        } catch (_: javax.crypto.BadPaddingException) {
                            notice = R.string.backup_qr_password_error
                            return@submit
                        }
                        password = ""
                        if (decoded.isEmpty()) notice = R.string.backup_qr_no_playlist
                        else if (decoded.size == 1) selected = decoded.single()
                        else options = decoded
                    }
                }) { Text(stringResource(R.string.backup_qr_unlock)) }
                session == null -> TvActionButton(
                    enabled = !busy && (!allowDownload || password.codePointCount(0, password.length) >= 8),
                    onClick = {
                        submit {
                            val settings = if (allowDownload) preferences.backupJson(includeSportsKey = true) else null
                            val secret = password
                            var created: BackupLanTransfer? = null
                            try {
                                withContext(Dispatchers.IO) {
                                    val address = privateBackupAddress() ?: return@withContext
                                    val encrypted = settings?.let { PortableBackup.encrypt(it, secret) }
                                    created = BackupLanTransfer(address, encrypted) { staged.compareAndSet(null, it) }
                                }
                                password = ""
                                transfer = created
                                if (created == null) notice = R.string.backup_qr_no_network
                            } finally {
                                if (transfer !== created) created?.close()
                            }
                        }
                    }
                ) { Text(stringResource(R.string.backup_qr_start)) }
            }
        }
    )
}

@Composable
private fun BackupPassword(
    password: String,
    editing: Boolean,
    enabled: Boolean,
    onEdit: () -> Unit,
    onDone: () -> Unit,
    change: (String) -> Unit
) {
    val fieldFocus = remember { FocusRequester() }
    val buttonFocus = remember { FocusRequester() }
    var restoreButtonFocus by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val finishEditing = {
        keyboard?.hide()
        focus.clearFocus(force = true)
        onDone()
    }

    if (editing) {
        OutlinedTextField(
            value = password,
            onValueChange = change,
            singleLine = true,
            label = { Text(stringResource(R.string.backup_qr_password)) },
            modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus).tvControlFocus(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { finishEditing() })
        )
        val density = LocalDensity.current
        val ime = WindowInsets.ime
        LaunchedEffect(fieldFocus) {
            restoreButtonFocus = true
            fieldFocus.requestFocus()
            keyboard?.show()
            var wasVisible = false
            snapshotFlow { ime.getBottom(density) > 0 }.collect { visible ->
                if (wasVisible && !visible) finishEditing()
                wasVisible = visible
            }
        }
    } else {
        TvActionButton(
            onClick = onEdit,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().focusRequester(buttonFocus)
        ) {
            Text(stringResource(R.string.backup_qr_password))
            if (password.isNotEmpty()) Text("  ••••••••")
        }
        LaunchedEffect(enabled) {
            if (enabled && restoreButtonFocus) {
                restoreButtonFocus = false
                buttonFocus.requestFocus()
            }
        }
    }
}

internal fun qrCodeBitmap(url: String): androidx.compose.ui.graphics.ImageBitmap {
    val side = 256
    val matrix = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, side, side)
    val pixels = IntArray(side * side) {
        if (matrix[it % side, it / side]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
}
