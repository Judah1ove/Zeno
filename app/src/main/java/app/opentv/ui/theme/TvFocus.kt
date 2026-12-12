package app.opentv.ui.theme

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Adds a visible remote cue to an existing focus target; never creates a second target. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tvFocus(): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val bring = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    this.focusProperties { canFocus = true }.bringIntoViewRequester(bring).onFocusChanged {
        focused = it.isFocused
        if (it.isFocused) scope.launch { bring.bringIntoView() }
    }.drawWithContent {
        drawContent()
        if (focused) {
            val inset = 1.dp.toPx()
            drawRoundRect(ThemeRuntime.palette.accent, Offset(inset, inset),
                Size((size.width - 2 * inset).coerceAtLeast(0f), (size.height - 2 * inset).coerceAtLeast(0f)),
                CornerRadius(6.dp.toPx()), style = Stroke(2.dp.toPx()))
        }
    }
}
