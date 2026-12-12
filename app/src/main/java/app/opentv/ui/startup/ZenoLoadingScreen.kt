package app.opentv.ui.startup

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.opentv.ui.channels.ZenoGuideTheme
import app.opentv.ui.theme.tvFocus

@Composable
internal fun ZenoStartupGate(
    milestone: StartupMilestone,
    error: String?,
    onRetry: () -> Unit,
    onExit: () -> Unit,
) = ZenoGuideTheme {
    ZenoLoadingScreen(100, showWordmark=false, detailLine=null, animateProgress=false, measuredProgress=false, logoColors=app.opentv.ui.channels.GuideStyle.logoGradient)
    // Error recovery is separate from the normal logo-only loading presentation.
    if (error != null) AlertDialog(
        onDismissRequest = onExit,
        title = { Text("Unable to finish startup") },
        text = { Text(error) },
        confirmButton = { TextButton(onClick = onRetry, modifier = Modifier.tvFocus()) { Text("Retry") } },
        dismissButton = { TextButton(onClick = onExit, modifier = Modifier.tvFocus()) { Text("Close") } },
    )
}

/** The same Guide MaterialTheme supplies all appearance; no local theme catalogue or palette. */
@Composable
internal fun ZenoLoadingScreen(progressPercent: Int, showWordmark: Boolean = true, milestoneDescription: String = "Loading progress",
    detailLine: String? = "$progressPercent%", animateProgress: Boolean = true, measuredProgress: Boolean = true, logoColors: List<Color>? = null) {
    val percent = progressPercent.coerceIn(0, 100)
    val colors = MaterialTheme.colorScheme
    val logoBrush=if(logoColors!=null && logoColors.size==3) Brush.verticalGradient(0f to logoColors[0], .6f to logoColors[1], 1f to logoColors[2]) else Brush.verticalGradient(logoColors ?: listOf(colors.primary,colors.primary))
    val animated by animateFloatAsState(percent / 100f, tween(140), label = "startup-crescent")
    val illumination=if(animateProgress) animated else percent/100f
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).testTag("zeno-startup-loading")
        .semantics {
            if(measuredProgress) progressBarRangeInfo = ProgressBarRangeInfo(illumination, 0f..1f)
            stateDescription = milestoneDescription
        }, contentAlignment = Alignment.Center) {
        LoadingBackdrop(colors.background, colors.primary)
        val markSize = (maxWidth * .135f).coerceAtMost(maxHeight * .25f)
        val density = LocalDensity.current
        val path = remember(markSize, density) { with(density) { zenoCrescentPath(markSize.toPx() / 60f) } }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("startup-logo")) {
                Canvas(Modifier.size(markSize).testTag("startup-crescent")) {
                    drawPath(path, lerp(colors.background, colors.primary, .15f))
                    if (illumination >= 1f) drawPath(path, logoBrush)
                    else if (illumination > 0f) clipPath(path) {
                        // Counter-clockwise around the crescent, from its upper tip to lower tip.
                        // Clipping preserves every original contour at all intermediate values.
                        val radius = size.maxDimension * 1.5f
                        val center = Offset(size.width / 2, size.width * 32f / 60f)
                        drawArc(logoBrush, -22f, -304f * illumination, true,
                            topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2))
                    }
                }
                if(showWordmark) Text(" Zeno", color = colors.onBackground, fontSize = (markSize.value * 29f / 34f).sp, lineHeight = (markSize.value * 72f / 68f).sp,
                    letterSpacing = 0.sp, fontWeight = FontWeight.Medium, modifier = Modifier.testTag("startup-lettering"))
            }
            if(detailLine!=null) { Spacer(Modifier.height(markSize * .04f))
            Text(if(measuredProgress) detailLine.replaceFirst("$percent%", "${kotlin.math.round(illumination*100).toInt()}%") else detailLine, color = colors.onSurfaceVariant, fontSize = (markSize.value * .18f).sp,
                modifier = Modifier.testTag("startup-percentage")) }
        }
    }
}

/** Static theme-tinted gradients and fine curves. No blur passes, bitmaps or looping effects. */
@Composable
private fun LoadingBackdrop(background: Color, accent: Color) {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.linearGradient(listOf(lerp(background, accent, .08f), background, lerp(background, accent, .025f)),
            start = Offset(size.width, 0f), end = Offset(0f, size.height)))
        drawRect(Brush.radialGradient(listOf(accent.copy(alpha = .055f), Color.Transparent),
            center = Offset(size.width * .92f, size.height * .08f), radius = size.width * .65f))
        val curves = listOf(
            Path().apply {moveTo(-size.width*.1f,size.height*.35f);cubicTo(size.width*.04f,size.height*.12f,size.width*.16f,size.height*.08f,size.width*.3f,-size.height*.08f)},
            Path().apply {moveTo(size.width*.43f,size.height*1.06f);cubicTo(size.width*.76f,size.height*.94f,size.width*.95f,size.height*.71f,size.width*1.04f,size.height*.4f)}
        )
        curves.forEach { curve ->
            drawPath(curve, accent.copy(alpha = .025f), style = Stroke(9.dp.toPx()))
            drawPath(curve, accent.copy(alpha = .14f), style = Stroke(.7.dp.toPx()))
        }
        // A flattened radial gradient gives a soft, stationary pool of light beneath the logo.
        val glow = Offset(size.width * .5f, size.height * .69f)
        withTransform({scale(1f, .08f, glow)}) {
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = .16f), accent.copy(alpha = .035f), Color.Transparent),
                center = glow, radius = size.width * .3f), radius = size.width * .3f, center = glow)
        }
    }
}

@Composable
internal fun ZenoChannelLoadingScreen(progress: app.opentv.core.ChannelLoadProgress?) {
    val percent=progress?.percent
    val count=progress?.channelCount
    val line=listOfNotNull(percent?.let {"$it%"},count?.let {"$it Channels"}).joinToString(" · ").takeIf {it.isNotEmpty()}
    ZenoGuideTheme { ZenoLoadingScreen(percent ?: 0, detailLine=line, measuredProgress=percent!=null, logoColors=app.opentv.ui.channels.GuideStyle.logoGradient) }
}
