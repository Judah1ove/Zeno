package app.opentv.ui.channels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal object GuideStyle {
    private val p get() = app.opentv.ui.theme.ThemeRuntime.palette
    val logoLettering get() = p.text
    val logoGradient get() = p.logo
    val logoBrush get() = Brush.verticalGradient(0f to p.logo[0], .6f to p.logo[1], 1f to p.logo[2])
    val background get() = p.background
    val panel get() = p.panel
    val line get() = p.line
    val muted get() = p.muted
    val cyan get() = p.accent
    val focus get() = Brush.verticalGradient(listOf(p.selection,p.selection))
    val backdrop get() = Brush.linearGradient(p.header)
    val gridText get() = p.gridText
    val channelText get() = p.channelText
    val selectionText get() = p.selectionText
    val selection get() = p.selection
    val grid get() = p.grid
    val channel get() = p.channel
    val timeline get() = Brush.verticalGradient(p.timeline)
}

/** Guide-specific Midnight surfaces; all new presets use the shared application palette. */
@Composable
internal fun ZenoGuideTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if(app.opentv.ui.theme.ThemeRuntime.palette.midnight) darkColorScheme(
            primary=GuideStyle.cyan,onPrimary=Color(0xFF001525),primaryContainer=Color(0xFF084A7A),onPrimaryContainer=Color.White,
            background=GuideStyle.background,onBackground=GuideStyle.logoLettering,surface=GuideStyle.panel,onSurface=Color.White,
            surfaceVariant=Color(0xFF10273B),onSurfaceVariant=GuideStyle.muted,outline=Color(0xFF2B6389),outlineVariant=GuideStyle.line,
            surfaceContainerLowest=GuideStyle.background,surfaceContainerLow=Color(0xFF071B2C),surfaceContainer=GuideStyle.panel,
            surfaceContainerHigh=Color(0xFF0D263C),surfaceContainerHighest=Color(0xFF123149))
            else app.opentv.ui.theme.appColorScheme(),
        typography = MaterialTheme.typography,
        content = {
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides GuideStyle.logoLettering) { content() }
        },
    )
}

@Composable
internal fun GuideAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(3.dp)
    Text(
        label,
        color = if (focused) GuideStyle.selectionText else GuideStyle.muted,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        modifier = modifier
            .background(if (focused) GuideStyle.selection else Color.Transparent, shape)
            .border(1.dp, if (focused) GuideStyle.cyan else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** Soft blue light in the same upper-right and lower-edge positions as the reference. */
@Composable
internal fun GuideAmbient(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        drawRect(Brush.radialGradient(
            listOf(if(app.opentv.ui.theme.ThemeRuntime.palette.midnight) Color(0x660041A9) else GuideStyle.cyan.copy(alpha=.12f), Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(size.width * 0.88f, -size.height * 0.12f),
            radius = size.width * 0.5f,
        ))
        drawRect(Brush.radialGradient(
            listOf(if(app.opentv.ui.theme.ThemeRuntime.palette.midnight) Color(0x66003B89) else GuideStyle.cyan.copy(alpha=.08f), Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(size.width * 0.65f, size.height * 1.12f),
            radius = size.width * 0.42f,
        ))
        drawArc(
            color = if(app.opentv.ui.theme.ThemeRuntime.palette.midnight) Color(0x440A8EFF) else GuideStyle.cyan.copy(alpha=.12f), startAngle = 194f, sweepAngle = 106f, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.72f, -size.height * 0.18f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.32f, size.height * 0.5f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
        )
    }
}
