package app.opentv.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class OverlayLevel { VIDEO, INFORMATION, OPTIONS }
internal enum class PlayerPanel { NONE, INFO, RECENT, FAVOURITES, SUBTITLES, AUDIO, QUALITY, ASPECT, PARENTAL, MORE }

/** Overlay transitions deliberately have no reference to a player or a navigation controller. */
internal class PlayerOverlayState {
    var level by mutableStateOf(OverlayLevel.VIDEO)
        private set
    var panel by mutableStateOf(PlayerPanel.NONE)
    val visible get() = level != OverlayLevel.VIDEO
    fun information() { level = OverlayLevel.INFORMATION; panel = PlayerPanel.NONE }
    fun expand() { level = OverlayLevel.OPTIONS; panel = PlayerPanel.NONE }
    fun hide() { level = OverlayLevel.VIDEO; panel = PlayerPanel.NONE }
    fun timeout() { if (level == OverlayLevel.INFORMATION && panel == PlayerPanel.NONE) hide() }
    /** False means no overlay remains, so the host may return to the guide. */
    fun back(): Boolean = when {
        panel != PlayerPanel.NONE -> { panel = PlayerPanel.NONE; true }
        level == OverlayLevel.OPTIONS -> { information(); true }
        level == OverlayLevel.INFORMATION -> { hide(); true }
        else -> false
    }
}

internal enum class OkAction { NONE, SHORT, LONG }

/** One physical press produces at most one action, including remotes that repeat key-down. */
internal class RemoteOkPress(private val holdMillis: Long = 500L) {
    private var started: Long? = null
    private var longDelivered = false
    val isDown get() = started != null
    fun down(timeMillis: Long) { if (started == null) { started = timeMillis; longDelivered = false } }
    fun hold(timeMillis: Long): OkAction {
        val start = started ?: return OkAction.NONE
        if (!longDelivered && timeMillis - start >= holdMillis) {
            longDelivered = true
            return OkAction.LONG
        }
        return OkAction.NONE
    }
    fun up(timeMillis: Long): OkAction {
        val start = started ?: return OkAction.NONE
        val action = when {
            longDelivered -> OkAction.NONE
            timeMillis - start >= holdMillis -> OkAction.LONG
            else -> OkAction.SHORT
        }
        cancel()
        return action
    }
    fun cancel() { started = null; longDelivered = false }
}
