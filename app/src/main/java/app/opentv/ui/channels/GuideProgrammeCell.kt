package app.opentv.ui.channels

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.opentv.ui.theme.ThemeRuntime
import kotlin.math.roundToInt

/** One layout/accessibility node per programme. A focus change invalidates only its draw phase. */
@Composable
internal fun GuideProgrammeCell(title: String, quality: String, gap: Boolean, modifier: Modifier,
    textMeasurer: TextMeasurer, onFocus: (Boolean) -> Unit, onClick: () -> Unit, onLongClick: (Boolean) -> Unit) {
    val focused = remember { mutableStateOf(false) }
    val textStyle = LocalTextStyle.current
    val titleText = remember(title) { AnnotatedString(title) }
    Box(modifier.fillMaxSize().semantics {
        text = titleText
        if (!gap && quality.isNotBlank()) stateDescription = quality
    }.drawWithCache {
        val p = ThemeRuntime.palette
        val corner = CornerRadius(if (gap) 0f else 2.dp.toPx())
        val inset = (if (gap) 16.dp else 15.dp).toPx()
        val available = (size.width - inset * 2).roundToInt().coerceAtLeast(0)
        val badge = if (!gap && quality.isNotBlank() && size.width > 150.dp.toPx())
            textMeasurer.measure(quality, textStyle.copy(fontSize = 10.sp), maxLines = 1, softWrap = false,
                constraints = Constraints(maxWidth = available)) else null
        val badgeMargin = 10.dp.toPx()
        val badgePadding = 3.dp.toPx()
        val badgeSpace = if (badge == null) 0f else badge.size.width + badgeMargin + 2 * badgePadding
        val name = textMeasurer.measure(titleText, textStyle.copy(fontSize = if (gap) 14.sp else 15.sp),
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = (available - badgeSpace).roundToInt().coerceAtLeast(0)))
        val normalFill = if (p.midnight) Brush.verticalGradient(listOf(Color(0xF00D253D), Color(0xEE0A1D30), Color(0xF0061626))) else null
        val activeFill = if (p.midnight) Brush.verticalGradient(listOf(Color(0xFF068EDD), Color(0xFF0756A3), Color(0xFF042B60))) else null
        val normalSheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = .018f), Color.Transparent))
        val activeSheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = .055f), Color.Transparent))
        val wideGlow = Stroke(7.dp.toPx())
        val narrowGlow = Stroke(3.dp.toPx())
        val activeStroke = Stroke((if (gap) 1.5.dp else 1.4.dp).toPx())
        val normalStroke = Stroke((if (gap) .5.dp else .6.dp).toPx())
        val borderInset = .5.dp.toPx()
        val borderSize = Size((size.width - borderInset * 2).coerceAtLeast(0f), (size.height - borderInset * 2).coerceAtLeast(0f))
        val nameOffset = Offset(inset, (size.height - name.size.height) / 2)
        val badgeLeft = inset + name.size.width + badgeMargin
        val badgeTop = (size.height - (badge?.size?.height ?: 0)) / 2
        val badgeStroke = Stroke(1.dp.toPx())
        val badgeCorner = CornerRadius(2.dp.toPx())
        onDrawBehind {
            val active = focused.value
            val foreground = if (active) p.selectionText else p.gridText
            val fill = if (active) activeFill else normalFill
            if (!gap && fill != null) drawRoundRect(fill, cornerRadius = corner)
            else drawRoundRect(if (active) p.selection else if (gap && p.midnight) Color.Transparent else p.grid, cornerRadius = corner)
            if (!gap) {
                drawRoundRect(if (active) activeSheen else normalSheen, cornerRadius = corner)
                if (active) {
                    drawRoundRect(if (p.midnight) Color(0x3322BDFF) else p.accent.copy(alpha = .12f), cornerRadius = corner, style = wideGlow)
                    drawRoundRect(if (p.midnight) Color(0x5522BDFF) else p.accent.copy(alpha = .25f), cornerRadius = corner, style = narrowGlow)
                }
            }
            if (available > 0) drawText(name, color = foreground, topLeft = nameOffset)
            if (badge != null) {
                val badgeColor = if (p.midnight) p.muted else foreground.copy(alpha = .8f)
                drawText(badge, color = badgeColor, topLeft = Offset(badgeLeft + badgePadding, badgeTop))
                drawRoundRect(badgeColor, Offset(badgeLeft, badgeTop), Size(badge.size.width + 2 * badgePadding, badge.size.height.toFloat()),
                    badgeCorner, style = badgeStroke)
            }
            drawRoundRect(if (active) { if (p.midnight) Color(0xFF39CEFF) else p.accent }
                else if (p.midnight && !gap) Color(0xFF2B465E) else p.line,
                Offset(borderInset, borderInset), borderSize, corner, style = if (active) activeStroke else normalStroke)
        }
    }.onFocusChanged { focused.value = it.isFocused; onFocus(it.isFocused) }
        .guideActivation(onClick, onLongClick))
}
