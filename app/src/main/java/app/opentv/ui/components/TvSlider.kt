package app.opentv.ui.components

import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import app.opentv.ui.theme.tvFocus

/** Explicit D-pad adjustment; touch scrubbing and the existing commit callback are retained. */
@Composable
fun TvSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0, onValueChangeFinished: (() -> Unit)? = null) {
    Slider(value = value, onValueChange = onValueChange, enabled = enabled,
        valueRange = valueRange, steps = steps, onValueChangeFinished = onValueChangeFinished,
        modifier = modifier.tvFocus().onPreviewKeyEvent {
            if (enabled && it.key in listOf(Key.DirectionLeft, Key.DirectionRight)) {
                if (it.type == KeyEventType.KeyDown) {
                    val span = valueRange.endInclusive - valueRange.start
                    val step = if (steps > 0) span / (steps + 1) else (span / 100f).coerceAtMost(10_000f)
                    onValueChange((value + if (it.key == Key.DirectionRight) step else -step).coerceIn(valueRange))
                } else if (it.type == KeyEventType.KeyUp) onValueChangeFinished?.invoke()
                true
            } else false
        })
}
