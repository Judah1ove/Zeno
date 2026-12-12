package app.opentv.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.opentv.ui.theme.XenoOrbitIndicator

/** XENO TV buffering: the X stays still while its satellite orbits. No text, theme-matched. */
@Composable
internal fun ChannelBufferingIndicator() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        XenoOrbitIndicator(Modifier.size(112.dp).testTag("channel-buffering-crescent")
            .semantics { contentDescription = "Buffering" })
    }
}
