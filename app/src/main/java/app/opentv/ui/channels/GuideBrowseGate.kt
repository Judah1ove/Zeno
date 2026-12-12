package app.opentv.ui.channels

import android.os.SystemClock
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

internal const val GUIDE_SETTLE_MS = 140L

@Stable
internal class GuideBrowseGate {
    private val signal = Channel<Unit>(Channel.CONFLATED)
    private var lastInput = 0L
    private val browsing = mutableStateOf(false)
    val active: Boolean get() = browsing.value

    fun onMove() {
        lastInput = SystemClock.uptimeMillis()
        if (!active) {
            browsing.value = true
            signal.trySend(Unit)
        }
    }

    suspend fun observeIdle() {
        for (ignored in signal) {
            do {
                val remaining = lastInput + GUIDE_SETTLE_MS - SystemClock.uptimeMillis()
                if (remaining > 0) delay(remaining)
            } while (remaining > 0)
            browsing.value = false
        }
    }
}

@Composable
internal fun rememberGuideBrowseGate(): GuideBrowseGate = remember { GuideBrowseGate() }.also { gate ->
    LaunchedEffect(gate) { gate.observeIdle() }
}

/** Exact pixel request, and retain the painter's successful image during a navigation burst. */
@Composable
internal fun GuideChannelLogo(url: String?, size: Dp, paused: State<Boolean>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
    val request = remember(context, url, pixels) {
        url?.takeIf(String::isNotBlank)?.let {
            ImageRequest.Builder(context).data(it).size(pixels, pixels).precision(Precision.EXACT)
                .allowHardware(true).allowRgb565(false).crossfade(false).build()
        }
    }
    val loaded = remember(request) { mutableStateOf(false) }
    AsyncImage(
        model = if (loaded.value || !paused.value) request else null,
        contentDescription = null,
        modifier = modifier.size(size),
        onSuccess = { loaded.value = true },
    )
}
