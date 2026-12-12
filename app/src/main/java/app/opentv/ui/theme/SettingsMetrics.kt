package app.opentv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object SettingsMetrics {
    val inset = 16.dp
    val gap = 10.dp
    val smallGap = 6.dp
    val row = 40.dp
    val icon = 19.dp
    const val navigationFraction = .29f
}

/** Compact type hierarchy keeps Android font scaling intact. No density scaling. */
@Composable internal fun CompactSettingsTheme(content: @Composable () -> Unit) {
    val t = MaterialTheme.typography
    MaterialTheme(typography = t.copy(
        displaySmall = t.displaySmall.copy(fontSize = 22.sp, lineHeight = 27.sp),
        headlineMedium = t.headlineMedium.copy(fontSize = 20.sp, lineHeight = 25.sp),
        headlineSmall = t.headlineSmall.copy(fontSize = 18.sp, lineHeight = 23.sp),
        titleLarge = t.titleLarge.copy(fontSize = 16.sp, lineHeight = 21.sp),
        titleMedium = t.titleMedium.copy(fontSize = 14.sp, lineHeight = 19.sp),
        bodyLarge = t.bodyLarge.copy(fontSize = 13.sp, lineHeight = 18.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 12.sp, lineHeight = 17.sp),
        labelLarge = t.labelLarge.copy(fontSize = 12.sp, lineHeight = 17.sp),
    ), content = content)
}

@Composable internal fun ReadableSettingsTheme(content: @Composable () -> Unit) = ZenoUiDensity(app.opentv.core.AppSettings.UiSize.REGULAR) { app.opentv.ui.channels.ZenoGuideTheme(content) }
