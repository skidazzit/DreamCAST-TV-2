package tv.dreamcast.android

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource

internal val LocalAppBack = staticCompositionLocalOf<(() -> Unit) -> Unit> { { action -> action() } }

@Composable
internal fun AppBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val handleBack = LocalAppBack.current
    BackHandler(enabled) { handleBack(onBack) }
}

@Composable
internal fun ExitConfirmation(onCancel: () -> Unit, onExit: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            DialogCenterShortcut()
            Text(stringResource(R.string.exit_app_title))
        },
        text = { Text(stringResource(R.string.exit_app_message)) },
        dismissButton = {
            val cancelFocus = remember { FocusRequester() }
            TvActionButton(onClick = onCancel, modifier = Modifier.focusRequester(cancelFocus)) {
                Text(stringResource(R.string.clock_cancel))
            }
            LaunchedEffect(cancelFocus) { cancelFocus.requestFocus() }
        },
        confirmButton = {
            TvActionButton(onClick = onExit) {
                Text(stringResource(R.string.exit_app_confirm))
            }
        }
    )
}
