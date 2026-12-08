package tv.dreamcast.android

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/** Gives a double press priority over the focused control's single click. */
internal class RemoteCenterShortcut(private val forward: (KeyEvent) -> Boolean) {
    private data class Press(val down: KeyEvent, val up: KeyEvent)

    var available: () -> Boolean = { false }
    var openFullScreen: () -> Unit = {}
    var holdAction: () -> (() -> Unit)? = { null }
    private val handler = Handler(Looper.getMainLooper())
    private var down: KeyEvent? = null
    private var pendingHold: (() -> Unit)? = null
    private var holdRecognized = false
    private var pending: Press? = null
    private val deliverPending = Runnable { flush() }

    fun dispatch(event: KeyEvent): Boolean {
        if (!event.isCenterPress()) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                cancelHold()
                flush()
            }
            return forward(event)
        }

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) {
                    if (pendingHold != null) {
                        holdRecognized = holdRecognized || event.isLongPress
                        return true
                    }
                    down?.let { initial ->
                        flush()
                        forward(initial)
                        down = null
                    }
                    return forward(event)
                }
                cancelHold()
                pendingHold = holdAction()
                if (available() || pendingHold != null) {
                    handler.removeCallbacks(deliverPending)
                    down = KeyEvent(event)
                    return true
                }
            }
            KeyEvent.ACTION_UP -> {
                val longPress = holdRecognized ||
                    event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
                val action = pendingHold.takeIf { longPress && !event.isCanceled }
                cancelHold()
                val initial = down ?: return forward(event)
                down = null
                if (action != null) {
                    // Open the menu after consuming Select-up so it cannot activate an option.
                    flush()
                    action()
                    return true
                }
                val first = pending
                if (event.isCanceled) {
                    flush()
                    return true
                }
                if (first != null && first.up.deviceId == event.deviceId &&
                    first.up.keyCode == event.keyCode &&
                    event.eventTime - first.up.eventTime in 0..doublePressMillis && available()
                ) {
                    pending = null
                    openFullScreen()
                } else {
                    flush()
                    if (available()) {
                        pending = Press(initial, KeyEvent(event))
                        handler.postDelayed(deliverPending, doublePressMillis)
                    } else {
                        forward(initial)
                        forward(event)
                    }
                }
                return true
            }
        }
        return forward(event)
    }

    fun reset() {
        handler.removeCallbacks(deliverPending)
        pending = null
        down = null
        cancelHold()
    }

    private fun cancelHold() {
        pendingHold = null
        holdRecognized = false
    }

    private fun flush() {
        handler.removeCallbacks(deliverPending)
        val first = pending ?: return
        pending = null
        forward(first.down)
        forward(first.up)
    }

    private companion object {
        const val doublePressMillis = 350L
    }
}

internal val LocalRemoteCenterShortcut = staticCompositionLocalOf<RemoteCenterShortcut?> { null }

/** Dialogs receive key events through their own window, independently of the Activity. */
@Composable
internal fun DialogCenterShortcut() {
    val activityShortcut = LocalRemoteCenterShortcut.current ?: return
    val view = LocalView.current
    val window = remember(view) {
        (view as? DialogWindowProvider)?.window
            ?: generateSequence(view.parent) { it.parent }
                .filterIsInstance<DialogWindowProvider>().firstOrNull()?.window
    } ?: return

    DisposableEffect(window, activityShortcut) {
        val original = window.callback
        val shortcut = RemoteCenterShortcut(original::dispatchKeyEvent).apply {
            available = { activityShortcut.available() }
            openFullScreen = { activityShortcut.openFullScreen() }
        }
        val callback = object : Window.Callback by original {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean = shortcut.dispatch(event)

            override fun onWindowFocusChanged(hasFocus: Boolean) {
                if (!hasFocus) shortcut.reset()
                original.onWindowFocusChanged(hasFocus)
            }
        }
        window.callback = callback
        onDispose {
            shortcut.reset()
            if (window.callback === callback) window.callback = original
        }
    }
}

@Composable
internal fun Modifier.popupCenterShortcut(): Modifier {
    val activityShortcut = LocalRemoteCenterShortcut.current ?: return this
    val view = LocalView.current
    val bridge = remember(view, activityShortcut) {
        object {
            var replaying = false
            val shortcut = RemoteCenterShortcut { event ->
                if (!event.isCenterPress()) return@RemoteCenterShortcut false
                replaying = true
                try {
                    view.dispatchKeyEvent(event)
                } finally {
                    replaying = false
                }
            }.apply {
                available = { activityShortcut.available() }
                openFullScreen = { activityShortcut.openFullScreen() }
            }
        }
    }
    DisposableEffect(bridge) { onDispose { bridge.shortcut.reset() } }
    return onPreviewKeyEvent { event ->
        !bridge.replaying && bridge.shortcut.dispatch(event.nativeKeyEvent)
    }
}

private fun KeyEvent.isCenterPress(): Boolean = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
    keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A
