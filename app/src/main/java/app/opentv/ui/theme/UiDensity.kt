package app.opentv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.opentv.core.AppSettings

private val LocalUiBaseDensity = staticCompositionLocalOf<Density?> { null }

val LocalUiSize = staticCompositionLocalOf { AppSettings.UiSize.REGULAR }

@Composable
internal fun unscaledUiDensity(): Density = LocalUiBaseDensity.current ?: LocalDensity.current

/** Real layout density: dp/sp occupy fewer pixels and constraints expose more usable space.
 * Never keys/disposes content or scales a rendered layer. Pixel-based video bounds remain intact.
 * Font accessibility scaling is retained; Regular uses the original Density instance. */
@Composable
fun ZenoUiDensity(size: AppSettings.UiSize, content: @Composable () -> Unit) {
    val original = LocalUiBaseDensity.current ?: LocalDensity.current
    val density = if (size == AppSettings.UiSize.REGULAR) original
        else Density(original.density * size.scale, original.fontScale)
    CompositionLocalProvider(LocalUiBaseDensity provides original, LocalUiSize provides size,
        LocalDensity provides density, content = content)
}

/** Size a proportional header in the original dp space, then let layout density scale it once.
 * Use physical constraints so a density update cannot reuse a subcomposition's previous dp size. */
@Composable
fun guideHeaderHeight(availablePixels: Int): Dp {
    val base = LocalUiBaseDensity.current ?: LocalDensity.current
    return (with(base) { availablePixels.toDp() } * .39f).coerceAtLeast(160.dp)
}
