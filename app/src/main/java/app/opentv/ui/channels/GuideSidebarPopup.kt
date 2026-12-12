package app.opentv.ui.channels

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.opentv.ui.theme.LocalUiSize
import app.opentv.ui.theme.ZenoUiDensity

/** Android popup windows install their own device density; restore the selected Guide scale. */
@Composable
internal fun GuideSidebarPopup(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val size=LocalUiSize.current
    Popup(alignment=Alignment.TopStart,onDismissRequest=onDismiss,properties=PopupProperties(focusable=true)) {
        ZenoUiDensity(size) { ZenoGuideTheme(content) }
    }
}
