package app.opentv.ui.player

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.opentv.R

/** Original launcher vector includes the full silhouette (the legacy 60-unit icon clips its tail).
 * Its transparent adaptive-icon padding leaves a small crescent; only layer opacity animates. */
@Composable
internal fun ChannelBufferingIndicator() {
    val transition = rememberInfiniteTransition(label = "buffering-crescent")
    val opacity by transition.animateFloat(.28f, .50f,
        infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "opacity")
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.launcher_purple_foreground), contentDescription = "Buffering",
            colorFilter = ColorFilter.tint(Color(0xFFB0B0B0)),
            modifier = Modifier.size(112.dp).graphicsLayer { alpha = opacity }.testTag("channel-buffering-crescent"))
    }
}
