package app.opentv.ui.player

import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.roundToInt

/** Activity-composition owned surface; never stored on a ViewModel or retained past the Activity. */
class LiveVideoStage {
    var previewBounds by mutableStateOf(Rect.Zero)
    var previewVisible by mutableStateOf(false)
}
val LocalLiveVideoStage=staticCompositionLocalOf<LiveVideoStage?> {null}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun LiveVideoSurface(stage:LiveVideoStage,player:ExoPlayer?,fullscreen:Boolean,home:Boolean,resizeMode:Int) {
    val density=LocalDensity.current
    // Snap between preview and fullscreen. Animating the bounds resized the SurfaceView on every
    // frame for 180 ms (a relayout plus a surface geometry transaction per frame), which stuttered on
    // low-end TV hardware exactly while the Guide was coming back. One resize per transition.
    val progress = if(fullscreen) 1f else 0f
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full=Rect(0f,0f,constraints.maxWidth.toFloat(),constraints.maxHeight.toFloat())
        val preview=stage.previewBounds.takeIf {it.width>0f} ?: full
        val bounds=lerp(preview,full,progress)
        // Keep the surface visible through the first Home composition on return.
        // A one-frame INVISIBLE handoff would destroy a SurfaceView on real TVs.
        val visible=player != null && (fullscreen || (home && (stage.previewVisible || progress>0f)))
        // The same SurfaceView changes bounds; no frame capture, stream reopen or decoder replacement.
        AndroidView(
            modifier=Modifier.offset {IntOffset(bounds.left.roundToInt(),bounds.top.roundToInt())}
                .size(with(density){bounds.width.toDp()},with(density){bounds.height.toDp()})
                .testTag("persistent-live-video"),
            factory={ context -> PlayerView(context).apply {
                useController=false
                isFocusable=false;isFocusableInTouchMode=false
                descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
                setKeepContentOnPlayerReset(true)
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                subtitleView?.setUserDefaultStyle();subtitleView?.setUserDefaultTextSize()
                this.player=player
            }},
            update={ view ->
                if(view.player!==player) view.player=player
                view.visibility=if(visible) View.VISIBLE else View.INVISIBLE
                view.resizeMode=if(fullscreen) resizeMode else AspectRatioFrameLayout.RESIZE_MODE_FIT
                view.subtitleView?.visibility=if(fullscreen) View.VISIBLE else View.GONE
            },
            onRelease={it.player=null},
        )
    }
}
