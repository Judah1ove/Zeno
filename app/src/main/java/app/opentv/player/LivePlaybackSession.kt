package app.opentv.player

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.opentv.core.ServiceLocator
import app.opentv.data.model.Channel
import app.opentv.data.model.shownName
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** Activity-owned live decoder: guide/fullscreen transfer the surface, not the stream. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LivePlaybackSession(app: Application) : AndroidViewModel(app) {
    private val graph = ServiceLocator.get(app)
    private var dvrEnabled = graph.settings.livePauseEnabled.value

    private fun createController() =
        PlayerController(
            getApplication<Application>(),
            viewModelScope,
            graph.streamingHttpClient,
            subtitlesEnabled = graph.settings.subtitlesEnabled.value,
            dvr = dvrEnabled,
        ).also { controller -> controller.player.addListener(object:androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(state:Int) {
                if(state==androidx.media3.common.Player.STATE_READY) channelId?.let {
                    graph.settings.lastSuccessfulChannelId=it
                    if(recordedGeneration!=viewingGeneration) { recordedGeneration=viewingGeneration; graph.settings.recordChannelViewed(it) }
                }
            }
        }) }

    var controller by mutableStateOf(createController())
        private set

    var channelId: Long? = null
        private set
    var playingChannel: Channel? = null
        private set
    var preparationError by mutableStateOf<String?>(null)
        private set
    private var pendingTune: kotlinx.coroutines.Job? = null
    private var pendingChannel: Channel? = null
    private var backgroundTune: Channel? = null
    private var cleared = false
    private fun cancelPendingTune() {
        tuneGeneration++
        pendingTune?.cancel()
        pendingTune = null
        pendingChannel = null
        controller.cancelPendingPlayback()
    }
    private var tuneGeneration = 0L
    private var recordedGeneration = -1L
    private var viewingGeneration = 0L
    private var guideWasPlaying = false
    private var guideNeedsPrepare = false
    private var restoreOnHostStart = false
    var hostBackgrounded by mutableStateOf(false)
        private set

    var keepPlayingInSettings = false
    var fullscreenBackAt: Long? = null
    fun clearExitGesture() { fullscreenBackAt=null }
    fun consumeExitGesture(now:Long):Boolean {
        val previous=fullscreenBackAt;fullscreenBackAt=null
        return previous!=null && now-previous in 0..400
    }

    fun suspendGuide(force:Boolean=false) {
        if (cleared) return
        if ((force || !keepPlayingInSettings) && !fullscreen) {
            cancelPendingTune()
            if (controller.player.mediaItemCount == 0) return
            guideWasPlaying = guideWasPlaying || controller.player.playWhenReady
            guideNeedsPrepare = true
            // Release network loading when another screen/player opens; retain this selection.
            controller.player.stop()
        }
    }

    fun resumeGuide() {
        if (cleared || hostBackgrounded) return
        val interrupted = backgroundTune
        backgroundTune = null
        if (interrupted != null) {
            viewModelScope.launch { tune(interrupted, debounce = false) }
            return
        }
        if (guideNeedsPrepare) {
            controller.player.prepare()
            controller.player.playWhenReady = guideWasPlaying
            guideWasPlaying = false
            guideNeedsPrepare = false
        }
    }

    fun onHostStopped() {
        if (cleared || hostBackgrounded) return
        restoreOnHostStart = pendingTune?.isActive == true ||
            (!guideNeedsPrepare && controller.player.mediaItemCount > 0)
        hostBackgrounded = true
        suspendForBackground()
    }

    fun onHostStarted() {
        if (cleared || !hostBackgrounded) return
        hostBackgrounded = false
        if (restoreOnHostStart || backgroundTune != null) resumeGuide()
        restoreOnHostStart = false
    }

    fun suspendForBackground() {
        if (cleared) return
        if (pendingTune?.isActive == true) backgroundTune = pendingChannel
        cancelPendingTune()
        if(controller.player.mediaItemCount>0 && !guideNeedsPrepare) {
            guideWasPlaying=controller.player.playWhenReady
            guideNeedsPrepare=true
            controller.player.stop()
        }
    }

    private var guideSoundPreference: Boolean? = null

    /** Apply an actual preference change, not a fullscreen-to-guide surface handoff. */
    fun applyGuideSound(enabled: Boolean) {
        if (cleared) return
        if (guideSoundPreference == null || guideSoundPreference != enabled) {
            controller.player.volume = if (enabled) 1f else 0f
        }
        guideSoundPreference = enabled
    }

    var fullscreen = false
    var returnChannelId: Long? = null

    suspend fun tune(channel: Channel, debounce: Boolean) = kotlinx.coroutines.coroutineScope {
        if (cleared) return@coroutineScope
        if (hostBackgrounded) {
            backgroundTune = channel
            return@coroutineScope
        }
        val job = coroutineContext[kotlinx.coroutines.Job]!!
        pendingTune?.cancel()
        pendingTune = job
        pendingChannel = channel
        backgroundTune = null
        try { tuneLatest(channel, debounce) }
        catch (cancelled: kotlinx.coroutines.CancellationException) {
            app.opentv.core.StabilityDiagnostics.record("tune_canceled", channel.id)
            throw cancelled
        } finally {
            if (pendingTune === job) { pendingTune = null; pendingChannel = null }
        }
    }

    private suspend fun tuneLatest(channel: Channel, debounce: Boolean) {
        val generation=++tuneGeneration
        app.opentv.core.StabilityDiagnostics.record("tune_requested", channel.id, generation)
        preparationError=null
        val changedBuffer = graph.settings.livePauseEnabled.value != dvrEnabled
        if (!changedBuffer && channelId == channel.id && controller.player.mediaItemCount > 0) {
            if (guideNeedsPrepare) {
                controller.player.prepare()
                controller.player.playWhenReady = true
                guideNeedsPrepare = false
                guideWasPlaying = false
            }
            return
        }
        controller.cancelPendingPlayback()
        // Keep the original calm guide debounce. The guide coroutine cancels it as focus moves.
        if (debounce) delay(PREVIEW_DEBOUNCE_MILLIS)
        val resolved = try {
            withContext(Dispatchers.IO) {
                val source=graph.sourceRepository.byId(channel.sourceId)
                graph.catalogRepository.resolvePlaybackUrl(channel,source) to source?.userAgent
            }
        } catch(cancelled:kotlinx.coroutines.CancellationException) { throw cancelled }
        catch(error:Exception) {
            if(generation==tuneGeneration) preparationError="Unable to prepare this channel. Please try again."
            android.util.Log.e("ZenoPlayback","Channel preparation failed: ${error.javaClass.simpleName}")
            return
        }
        coroutineContext.ensureActive()
        if(cleared || generation!=tuneGeneration) return
        if (changedBuffer) {
            val volume = controller.player.volume
            controller.release()
            dvrEnabled = graph.settings.livePauseEnabled.value
            controller = createController().also { it.player.volume = volume }
            channelId = null
        }
        channelId = channel.id
        playingChannel = channel
        viewingGeneration++
        controller.play(
            PlayerController.Request(resolved.first, channel.shownName, resolved.second ?: ChannelUserAgent),
            false,
        )
        app.opentv.core.StabilityDiagnostics.record("tune_applied", channel.id, generation)
        graph.settings.lastChannelId = channel.id
        guideNeedsPrepare = false
        guideWasPlaying = false
    }

    fun returnToGuide() {
        if (guideSoundPreference == null) guideSoundPreference = graph.settings.guidePreviewSound.value
        returnChannelId = channelId
        fullscreen = false
    }

    fun stopPreview() {
        if (!cleared && !fullscreen) {
            backgroundTune = null
            cancelPendingTune()
            controller.stop()
            channelId = null
            playingChannel = null
            guideWasPlaying = false
            guideNeedsPrepare = false
        }
    }

    override fun onCleared() {
        cleared = true
        backgroundTune = null
        cancelPendingTune()
        controller.release()
        super.onCleared()
    }

    private companion object {
        const val PREVIEW_DEBOUNCE_MILLIS=700L
        const val ChannelUserAgent = "OpenTV/0.1 (Android)"
    }
}
