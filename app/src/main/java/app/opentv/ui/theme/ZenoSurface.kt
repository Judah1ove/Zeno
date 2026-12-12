package app.opentv.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Shared TV surface: restrained glass shading, a lit upper edge and a clear remote focus ring. */
internal fun Modifier.zenoSurface(focused: Boolean = false, selected: Boolean = false, radius: Dp = 8.dp, programme: Boolean = false) = drawWithCache {
    val p = ThemeRuntime.palette
    val r = CornerRadius(radius.toPx())
    val active = focused || selected
    val fill = if(p.midnight) Brush.verticalGradient(if (active) listOf(Color(0xFF068EDD), Color(0xFF0756A3), Color(0xFF042B60))
        else listOf(Color(0xF00D253D), Color(0xEE0A1D30), Color(0xF0061626)))
        else if(programme) Brush.verticalGradient(if(active) listOf(p.selection,p.selection) else listOf(p.grid,p.grid))
        else Brush.verticalGradient(if(active) listOf(p.selection,androidx.compose.ui.graphics.lerp(p.selection,p.background,.2f)) else listOf(p.panel,p.panel))
    val sheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = if (active) .055f else .018f), Color.Transparent))
    onDrawWithContent {
        drawRoundRect(fill, cornerRadius = r)
        drawRoundRect(sheen, cornerRadius = r)
        if (active) {
            drawRoundRect(if(p.midnight) Color(0x3322BDFF) else p.accent.copy(alpha=.12f), cornerRadius = r, style = Stroke(7.dp.toPx()))
            drawRoundRect(if(p.midnight) Color(0x5522BDFF) else p.accent.copy(alpha=.25f), cornerRadius = r, style = Stroke(3.dp.toPx()))
        }
        drawContent()
        drawRoundRect(if(active) {if(p.midnight) Color(0xFF39CEFF) else p.accent} else {if(p.midnight) Color(0xFF2B465E) else p.line},
            topLeft = Offset(.5.dp.toPx(), .5.dp.toPx()),
            size = Size((size.width - 1.dp.toPx()).coerceAtLeast(0f), (size.height - 1.dp.toPx()).coerceAtLeast(0f)),
            cornerRadius = r, style = Stroke((if (focused) 1.4.dp else .6.dp).toPx()))
    }
}

/** Secondary navigation stays flat; the approved guide retains its separate richer surface. */
internal fun Modifier.zenoMenuSurface(focused: Boolean = false, selected: Boolean = false, radius: Dp = 5.dp, channel: Boolean = false) = drawWithCache {
    val p=ThemeRuntime.palette
    val r=CornerRadius(radius.toPx())
    val color=if(focused || selected) p.selection else if(channel) p.channel else p.panel
    val fill=if(p.midnight) Brush.verticalGradient(if(focused) listOf(Color(0xFF075C9D),Color(0xFF063D70)) else if(selected) listOf(Color(0xFF0A3456),Color(0xFF082A48)) else listOf(Color(0xFA0B2034),Color(0xFA081A2B)))
        else Brush.verticalGradient(listOf(color,androidx.compose.ui.graphics.lerp(color,p.background,.18f)))
    onDrawWithContent {
        drawRoundRect(fill,cornerRadius=r);drawContent()
        drawRoundRect(if(p.midnight) {if(focused) Color(0xFF39CEFF) else Color(0xFF203B52)} else if(focused) p.accent else p.line,cornerRadius=r,style=Stroke((if(focused) 1.dp else .5.dp).toPx()))
    }
}
