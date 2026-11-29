package tv.dreamcast.android

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/** Gives a double press priority over the focused control's single click. */
internal class RemoteCenterShortcut(private val forward: (KeyEvent) -> Boolean) {
    private data class Press(val down: KeyEvent, val up: KeyEvent)

    var available: () -> Boolean = { false }
    var openFullScreen: () -> Unit = {}
    private val handler = Handler(Looper.getMainLooper())
    private var down: KeyEvent? = null
    private var pending: Press? = null
    private val deliverPending = Runnable { flush() }

    fun dispatch(event: KeyEvent): Boolean {
        val center = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            event.keyCode == KeyEvent.KEYCODE_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_BUTTON_A
        if (!center) {
            if (event.action == KeyEvent.ACTION_DOWN) flush()
            return forward(event)
        }

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) {
                    down?.let { initial ->
                        flush()
                        forward(initial)
                        down = null
                    }
                    return forward(event)
                }
                if (available()) {
                    handler.removeCallbacks(deliverPending)
                    down = KeyEvent(event)
                    return true
                }
            }
            KeyEvent.ACTION_UP -> {
                val initial = down ?: return forward(event)
                down = null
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
                    pending = Press(initial, KeyEvent(event))
                    handler.postDelayed(deliverPending, doublePressMillis)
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
