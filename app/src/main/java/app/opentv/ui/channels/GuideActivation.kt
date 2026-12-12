package app.opentv.ui.channels

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.*
import app.opentv.ui.player.OkAction
import app.opentv.ui.player.RemoteOkPress
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Uses the player's proven one-action-per-press tracker; pointer activation is retained. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.guideActivation(onClick: () -> Unit, onLongClick: (Boolean) -> Unit): Modifier = composed {
    val short by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLongClick)
    val press = remember { RemoteOkPress() }
    val focus = remember { GuidePressFocus() }
    val scope = rememberCoroutineScope()
    var timer by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) { onDispose { timer?.cancel(); press.cancel() } }
    this.focusProperties { canFocus = true }.onFocusChanged { focus.ownsFocus=it.isFocused; if (!it.isFocused) { timer?.cancel(); press.cancel() } }
        .onPreviewKeyEvent {
            if (!focus.ownsFocus || (it.key != Key.DirectionCenter && it.key != Key.Enter && it.key != Key.NumPadEnter)) false else {
                if (it.type == KeyEventType.KeyDown && !press.isDown) {
                    val started = it.nativeKeyEvent.eventTime
                    press.down(started)
                    timer = scope.launch {
                        delay(500)
                        if (press.hold(started + 500L) == OkAction.LONG) long(true)
                    }
                } else if (it.type == KeyEventType.KeyUp) {
                    timer?.cancel()
                    when (press.up(it.nativeKeyEvent.eventTime)) {
                        OkAction.SHORT -> short()
                        OkAction.LONG -> long(false)
                        else -> Unit
                    }
                }
                true
            }
        }.combinedClickable(onClick = { short() }, onLongClick = { long(false) })
}

private class GuidePressFocus { var ownsFocus = false }
