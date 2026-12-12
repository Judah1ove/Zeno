/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.ui.player


import app.opentv.ui.theme.tvFocus
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.window.Dialog
import app.opentv.data.model.StreamKind
import app.opentv.data.parser.ChannelNameNormalizer
import app.opentv.ui.settings.ParentalControlsScreen
import kotlinx.coroutines.Job
import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.opentv.R
import app.opentv.core.ServiceLocator
import app.opentv.core.SleepTimer
import app.opentv.core.findActivity
import app.opentv.core.requestIgnoreBatteryOptimizations
import app.opentv.data.model.Channel
import app.opentv.data.model.shownName
import app.opentv.player.PlaybackQueue
import app.opentv.player.PlayerController
import app.opentv.ui.RecordingBackgroundDialog
import app.opentv.ui.RecordingBackgroundPrompt
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import java.util.Locale

/**
 * Fullscreen live playback with independently layered information, options and pickers.
 * Overlay transitions never tune, stop or rebuild the retained Media3 player.
 * Existing subtitle/audio/quality/aspect and recording actions remain connected below.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(channelId: Long?, onBack: () -> Unit) =
    PlayerScreen(channelId, onBack, renderVideo = true)

@OptIn(UnstableApi::class)
@Composable
@kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun PlayerScreen(
    channelId: Long?,
    onBack: () -> Unit,
    renderVideo:Boolean,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val graph = remember { ServiceLocator.get(context) }
    val settings = remember { graph.settings }
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    val subtitlesDefault by settings.subtitlesEnabled.collectAsState()
    val liveSession: app.opentv.player.LivePlaybackSession = androidx.lifecycle.viewmodel.compose.viewModel(
        viewModelStoreOwner = context.findActivity() as androidx.lifecycle.ViewModelStoreOwner)
    val controller = liveSession.controller
    LaunchedEffect(controller) { liveSession.fullscreen = true; controller.player.volume = 1f; controller.player.playWhenReady = true }
    val state by controller.state.collectAsState()
    val tracks by controller.tracks.collectAsState()
    // What's recording right now, so the Record button can show as armed for this channel.
    val activeRecordings by remember { graph.recordingRepository.observeActive() }.collectAsState(initial = emptyList())

    // Hold the screen awake while the player is on screen. A view-level keepScreenOn flag isn't
    // reliable on every TV box, so we set the window flag on the Activity directly — that's what
    // actually stops the system screensaver from firing mid-programme. keepScreenOn stays on too,
    // as a belt-and-braces backstop.
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view.keepScreenOn = true
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            view.keepScreenOn = false
            scope.cancel()
        }
    }

    var variants by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var currentId by remember { mutableStateOf<Long?>(null) }
    // The channel we were on before this one — powers the "Last channel" recall in the list.
    var previousId by remember { mutableStateOf<Long?>(null) }
    // Digits typed on the remote accumulate here, then jump to that channel number after a beat.
    var numberEntry by remember { mutableStateOf("") }
    var paused by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableIntStateOf(settings.playerResizeMode.value) }

    val overlay = remember { PlayerOverlayState() }
    var focusedAction by remember { mutableIntStateOf(0) }
    val okPress = remember { RemoteOkPress(ViewConfiguration.getLongPressTimeout().toLong()) }
    var okHoldJob by remember { mutableStateOf<Job?>(null) }
    var backDown by remember { mutableStateOf(false) }
    var currentChannel by remember { mutableStateOf<Channel?>(null) }
    var recentChannels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val categories by remember { graph.catalogRepository.observeCategories(StreamKind.LIVE) }.collectAsState(initial = emptyList())
    val favourites by remember { graph.catalogRepository.observeFavouriteChannels() }.collectAsState(initial = emptyList())
    val hiddenCategories by settings.hiddenCategories.collectAsState()
    val hiddenUnlocked by settings.hiddenUnlocked.collectAsState()
    val programmes by remember(nowMillis / 60_000L) { graph.epgRepository.observeNow(nowMillis) }.collectAsState(initial = emptyList())
    val currentProgramme = currentChannel?.epgCandidates?.firstNotNullOfOrNull { id -> programmes.firstOrNull { it.epgChannelId == id } }
    val currentCategory = categories.firstOrNull { it.sourceId == currentChannel?.sourceId && it.id == currentChannel?.categoryId }?.name
    fun channelAllowed(channel: Channel): Boolean {
        if (channel.hidden) return false
        val cat = categories.firstOrNull { it.sourceId == channel.sourceId && it.id == channel.categoryId }
        val key = cat?.let { ChannelNameNormalizer.normalize(it.name).groupKey.ifEmpty { it.id } }
        return hiddenUnlocked || key !in hiddenCategories
    }
    LaunchedEffect(Unit) { while (true) { nowMillis = System.currentTimeMillis(); delay(1_000) } }
    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
    LaunchedEffect(Unit) { inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
    var channelListVisible by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    // Offered once per session the first time the user records here while OpenTV isn't exempt from
    // battery optimisation, so the capture survives the screen sleeping. Never blocks recording.
    var showBackgroundPrompt by remember { mutableStateOf(false) }

    // Picture-in-picture. While the player is on it is "eligible" to shrink to a floating window
    // (pressing Home does it, handled in MainActivity); [inPip] drives hiding all the chrome.
    val inPip by app.opentv.core.PipState.inPip.collectAsState()
    val pipSupported = remember {
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(
                android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE,
            )
    }
    DisposableEffect(Unit) {
        app.opentv.core.PipState.eligible = true
        onDispose {
            app.opentv.core.PipState.eligible = false
            app.opentv.core.PipState.isPlaying = false
        }
    }
    LaunchedEffect(paused) { app.opentv.core.PipState.isPlaying = !paused }
    val barFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }

    DisposableEffect(view) {
        val observer = android.view.ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (!hasFocus) { okHoldJob?.cancel(); okPress.cancel(); backDown = false }
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(observer)
        onDispose {
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(observer)
            okHoldJob?.cancel(); okPress.cancel()
        }
    }

    // The channel list you were browsing, for channel up/down and the in-player list. Snapshotted
    // on entry so it doesn't shift under you mid-session.
    var queue by remember { mutableStateOf(PlaybackQueue.items) }
    LaunchedEffect(Unit) {
        if(queue.isEmpty()) {
            try {
                // Cold startup can enter playback before the Guide has supplied a zap list.
                // Populate it from cached channels independently of tuning and EPG loading.
                val cached=withContext(Dispatchers.Default) {
                    val channels=graph.catalogRepository.observeChannels().first()
                    val categoryKeys=graph.catalogRepository.observeCategories(StreamKind.LIVE).first()
                        .associate { (it.sourceId to it.id) to ChannelNameNormalizer.normalize(it.name).groupKey.ifEmpty {it.id} }
                    val hidden=settings.hiddenCategories.value
                    channels.filter {settings.hiddenUnlocked.value || categoryKeys[it.sourceId to it.categoryId] !in hidden}
                        .groupBy {if(it.groupKey.isEmpty()) it.id else it.groupKey}.values
                        .map {it.maxBy {channel->channel.qualityRank}}
                        .map {PlaybackQueue.Item(it.id,it.shownName,it.logoUrl,it.number)}
                }
                queue=cached
                PlaybackQueue.items=cached
            } catch(cancelled:kotlinx.coroutines.CancellationException) {throw cancelled}
            catch(error:Exception) {
                android.util.Log.w("ZenoPlayback","Cached channel list could not load: ${error.javaClass.simpleName}")
            }
        }
    }

    fun reveal() { overlay.information(); interaction++ }

    var tuneJob by remember { mutableStateOf<Job?>(null) }
    var lookupJob by remember { mutableStateOf<Job?>(null) }
    var lookupError by remember { mutableStateOf<String?>(null) }
    fun tuneTo(channel: Channel) {
        currentId = channel.id
        currentChannel = channel
        paused = false
        tuneJob?.cancel()
        tuneJob=scope.launch { liveSession.tune(channel, debounce = false) }
    }

    fun playChannelId(id: Long) {
        // Remember where we came from so "Last channel" can bounce straight back. Quality switches
        // go through tuneTo directly, so they never count as a channel change here.
        currentId?.let {
            if (it != id) {
                previousId = it
                currentChannel?.let { channel -> recentChannels = (listOf(channel) + recentChannels).distinctBy { entry -> entry.id }.take(20) }
            }
        }
        lookupJob?.cancel();tuneJob?.cancel()
        lookupJob=scope.launch {
            lookupError=null
            try {
                val channel=graph.catalogRepository.channel(id)
                if(channel==null) { lookupError="The saved channel is no longer available. Retry or press Back to open the guide.";return@launch }
                // Tune first; quality metadata must never delay starting the stream.
                tuneTo(channel)
                variants=graph.catalogRepository.variants(channel)
            } catch(cancelled:kotlinx.coroutines.CancellationException) {throw cancelled}
            catch(error:Exception) {
                lookupError="Unable to load this channel. Please try again."
                android.util.Log.e("ZenoPlayback","Channel lookup failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun zapBy(delta: Int) {
        if (queue.isEmpty()) return
        val cur = queue.indexOfFirst { it.id == currentId }.let { if (it < 0) 0 else it }
        val next = (cur + delta).coerceIn(0, queue.size - 1)
        if (next != cur) playChannelId(queue[next].id)
    }

    fun toggleRecord() {
        val active = activeRecordings.firstOrNull { it.channelId == currentId }
        if (active != null) {
            graph.recordingEngine.stop(active.id)
        } else {
            val channel = variants.firstOrNull { it.id == currentId } ?: return
            scope.launch { graph.recordingEngine.startChannel(channel) }
            if (RecordingBackgroundPrompt.shouldShow(context)) {
                RecordingBackgroundPrompt.markShown()
                showBackgroundPrompt = true
            }
        }
        interaction++
    }

    LaunchedEffect(channelId) {
        val id = channelId ?: return@LaunchedEffect
        playChannelId(id)
    }

    // Sleep timer: when the armed deadline passes, stop and leave the player. Re-arming from
    // settings restarts this effect with the new deadline.
    val sleepDeadline by SleepTimer.deadline.collectAsState()
    LaunchedEffect(sleepDeadline) {
        val d = sleepDeadline ?: return@LaunchedEffect
        val wait = d - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        SleepTimer.clear()
        controller.stop()
        onBack()
    }

    // Apply the saved captions default once the stream's tracks arrive. Only auto-selects when
    // nothing is chosen yet, so it never overrides a track the user picked by hand.
    LaunchedEffect(tracks,subtitlesDefault,controller) {
        val hasText = tracks.groups.any { it.type == C.TRACK_TYPE_TEXT }
        val textChosen = tracks.groups.any { g ->
            g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.isTrackSelected(it) }
        }
        if (!subtitlesDefault) controller.setSubtitlesEnabled(false)
        else if (hasText && !textChosen) controller.setSubtitlesEnabled(true)
    }

    // Only INFORMATION times out. Expanded options and submenus have no inactivity timer.
    LaunchedEffect(overlay.level, overlay.panel, interaction) {
        if (overlay.level == OverlayLevel.INFORMATION && overlay.panel == PlayerPanel.NONE) {
            delay(CONTROLS_TIMEOUT_MILLIS)
            overlay.timeout()
        }
    }
    LaunchedEffect(overlay.level, overlay.panel, channelListVisible) {
        withFrameNanos { }
        runCatching {
            when {
                channelListVisible -> Unit
                overlay.panel != PlayerPanel.NONE -> panelFocus.requestFocus()
                overlay.level == OverlayLevel.OPTIONS -> barFocus.requestFocus()
                else -> rootFocus.requestFocus()
            }
        }
    }
    fun backOneLevel() {
        okHoldJob?.cancel(); okPress.cancel()
        when {
            channelListVisible -> channelListVisible = false
            overlay.back() -> interaction++
            else -> { liveSession.fullscreenBackAt=android.os.SystemClock.uptimeMillis(); liveSession.returnToGuide(); onBack() }
        }
    }
    BackHandler { backOneLevel() }

    // Number entry: once digits stop coming, jump to that channel number in the browsing list.
    LaunchedEffect(numberEntry) {
        if (numberEntry.isEmpty()) return@LaunchedEffect
        delay(NUMBER_ENTRY_TIMEOUT_MILLIS)
        val num = numberEntry.toIntOrNull()
        numberEntry = ""
        val target = num?.let { n -> queue.firstOrNull { it.number == n } }
        if (target != null) playChannelId(target.id)
    }

    // Focus the channel list when it opens; hand focus back to the video catcher when it closes.
    LaunchedEffect(channelListVisible) {
        if (channelListVisible) {
            delay(40)
            runCatching { listFocus.requestFocus() }
        } else if (overlay.level != OverlayLevel.OPTIONS) {
            runCatching { rootFocus.requestFocus() }
        }
    }

    val actions = buildList {
        add(PlayerMenuAction(stringResource(R.string.zeno_program_details)) { overlay.panel = PlayerPanel.INFO })
        add(PlayerMenuAction(stringResource(R.string.zeno_recent_channels)) { overlay.panel = PlayerPanel.RECENT })
        add(PlayerMenuAction(stringResource(R.string.guide_favourites)) { overlay.panel = PlayerPanel.FAVOURITES })
        add(PlayerMenuAction(stringResource(R.string.player_subtitles)) { overlay.panel = PlayerPanel.SUBTITLES })
        add(PlayerMenuAction(stringResource(R.string.player_audio)) { overlay.panel = PlayerPanel.AUDIO })
        if (variants.size > 1) add(PlayerMenuAction(stringResource(R.string.player_quality)) { overlay.panel = PlayerPanel.QUALITY })
        add(PlayerMenuAction(stringResource(R.string.player_aspect)) { overlay.panel = PlayerPanel.ASPECT })
        add(PlayerMenuAction(stringResource(if (activeRecordings.any { it.channelId == currentId }) R.string.rec_stop_recording else R.string.player_record)) { toggleRecord() })
        add(PlayerMenuAction(stringResource(R.string.zeno_parental_controls)) { overlay.panel = PlayerPanel.PARENTAL })
        add(PlayerMenuAction(stringResource(R.string.zeno_player_more_options)) { overlay.panel = PlayerPanel.MORE })
    }
    fun okAction(action: OkAction) {
        when (action) {
            OkAction.LONG -> { overlay.expand(); interaction++ }
            OkAction.SHORT -> {
                if (overlay.level == OverlayLevel.OPTIONS) actions.getOrNull(focusedAction)?.onClick?.invoke()
                else reveal()
                interaction++
            }
            OkAction.NONE -> Unit
        }
    }

    Box(
        Modifier
            .testTag("fullscreen-player")
            .fillMaxSize()
            .background(if(renderVideo) Color.Black else Color.Transparent)
            .onPreviewKeyEvent { event ->
                val down = event.type == KeyEventType.KeyDown
                val up = event.type == KeyEventType.KeyUp
                if (event.key == Key.Back || event.key == Key.Escape) {
                    if (down && !backDown) { backDown = true; backOneLevel() }
                    if (up) backDown = false
                    return@onPreviewKeyEvent true
                }
                val ok = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (ok && overlay.panel == PlayerPanel.NONE && !channelListVisible) {
                    if (down) {
                        if (!okPress.isDown) {
                            okPress.down(event.nativeKeyEvent.eventTime)
                            okHoldJob = scope.launch {
                                delay(ViewConfiguration.getLongPressTimeout().toLong())
                                okAction(okPress.hold(SystemClock.uptimeMillis()))
                            }
                        }
                        okAction(okPress.hold(event.nativeKeyEvent.eventTime))
                    }
                    if (up) { okHoldJob?.cancel(); okAction(okPress.up(event.nativeKeyEvent.eventTime)) }
                    return@onPreviewKeyEvent true
                }
                if (!down) return@onPreviewKeyEvent false
                if (overlay.panel != PlayerPanel.NONE || channelListVisible || overlay.level == OverlayLevel.OPTIONS) {
                    interaction++
                    return@onPreviewKeyEvent false
                }
                val digit = keyToDigit(event.key)
                when {
                    digit != null -> { numberEntry = (numberEntry + digit).take(4); reveal(); true }
                    event.key == Key.DirectionUp || event.key == Key.ChannelUp -> { zapBy(-1); reveal(); true }
                    event.key == Key.DirectionDown || event.key == Key.ChannelDown -> { zapBy(1); reveal(); true }
                    event.key == Key.DirectionLeft -> { if (queue.isNotEmpty()) channelListVisible = true; true }
                    event.key == Key.DirectionRight -> {
                        if (variants.size > 1) { overlay.expand(); overlay.panel = PlayerPanel.QUALITY }; true
                    }
                    else -> false
                }
            }
            .focusRequester(rootFocus)
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { overlay.expand(); interaction++ }, onTap = {
                    if (overlay.visible) overlay.hide() else reveal()
                })
            },
    ) {
        if(renderVideo) AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = controller.player
                    useController = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    subtitleView?.setUserDefaultStyle()
                    subtitleView?.setUserDefaultTextSize()
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { it.resizeMode = resizeMode },
        )

        // The channel number as you type it, top-right, until it resolves.
        if (numberEntry.isNotEmpty() && !inPip) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(32.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(horizontal = 28.dp, vertical = 16.dp),
            ) {
                Text(numberEntry, color = Color.White, style = MaterialTheme.typography.displaySmall)
            }
        }

        val preparationFailure=lookupError ?: liveSession.preparationError
        if(preparationFailure!=null) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.8f)),contentAlignment=Alignment.Center) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Text(preparationFailure,color=Color.White)
                Button(onClick={ (currentId ?: channelId)?.let(::playChannelId) },modifier=Modifier.tvFocus()) {Text("Try Again")}
            }
        }
        when (val current = state) {
            is PlayerController.State.Buffering -> ChannelBufferingIndicator()

            is PlayerController.State.Error -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(48.dp),
                    ) {
                        Text(current.title, style = MaterialTheme.typography.headlineSmall, color = Color.White)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            current.message,
                            color = Color.White.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(24.dp))
                        Button(onClick = { controller.retry() }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.common_try_again)) }
                    }
                }
            }

            else -> Unit
        }

        if (!inPip) {
            PlayerOverlayChrome(overlay, currentChannel, currentProgramme, currentCategory, nowMillis,
                actions, barFocus, focusIndex = focusedAction, onActionFocus = { focusedAction = it }, onInteraction = { interaction++ })
            if (overlay.panel != PlayerPanel.NONE && overlay.panel != PlayerPanel.PARENTAL) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    Box(Modifier.align(Alignment.TopStart).padding(start = maxWidth * .022f, top = maxHeight * .213f + 78.dp)) {
                        when (overlay.panel) {
                            PlayerPanel.SUBTITLES, PlayerPanel.AUDIO, PlayerPanel.QUALITY, PlayerPanel.ASPECT -> OptionPanel(
                                panel = overlay.panel, controller = controller, settings = settings, tracks = tracks,
                                variants = variants, currentId = currentId, resizeMode = resizeMode,
                                onResize = { resizeMode = it; settings.setPlayerResizeMode(it) }, onTune = { tuneTo(it) },
                                firstFocus = panelFocus, onDone = { overlay.panel = PlayerPanel.NONE; interaction++ })
                            else -> Column(Modifier.widthIn(max = 580.dp).playerFrame().padding(18.dp)
                                .heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                                when (overlay.panel) {
                                    PlayerPanel.INFO -> {
                                        Text(currentProgramme?.title ?: context.getString(R.string.zeno_player_no_guide), color = Color.White,
                                            style = MaterialTheme.typography.titleLarge)
                                        currentProgramme?.let {
                                            Text("${playerClock(it.startUtcMillis)} – ${playerClock(it.endUtcMillis)}", color = PlayerMuted)
                                            Text(it.description.orEmpty(), color = PlayerMuted, modifier = Modifier.padding(vertical = 12.dp))
                                        }
                                        OptionRow(stringResource(R.string.common_done), false, { overlay.panel = PlayerPanel.NONE }, panelFocus)
                                    }
                                    PlayerPanel.RECENT, PlayerPanel.FAVOURITES -> {
                                        val list = if (overlay.panel == PlayerPanel.RECENT) recentChannels.filter(::channelAllowed)
                                            .map { PlaybackQueue.Item(it.id, it.shownName, it.logoUrl, it.number) }
                                            else favourites.filter(::channelAllowed).map { PlaybackQueue.Item(it.id, it.shownName, it.logoUrl, it.number) }
                                        if (overlay.panel == PlayerPanel.FAVOURITES) {
                                            val channel = currentChannel
                                            val favourite = favourites.any { it.id == currentId }
                                            OptionRow(stringResource(if (favourite) R.string.common_remove_favourite else R.string.common_favourite), favourite, {
                                                channel?.let { scope.launch { graph.catalogRepository.setChannelFavourite(it.id, !favourite) } }
                                            }, panelFocus)
                                        }
                                        if (list.isEmpty()) {
                                            Text(stringResource(R.string.player_none_available), color = PlayerMuted, modifier = Modifier.padding(12.dp))
                                        }
                                        list.forEachIndexed { index, item -> ChannelListRow(item, item.id == currentId,
                                            if (index == 0 && overlay.panel == PlayerPanel.RECENT) panelFocus else null,
                                            onClick = { playChannelId(item.id); overlay.panel = PlayerPanel.NONE; interaction++ }) }
                                        if (list.isEmpty() && overlay.panel == PlayerPanel.RECENT) {
                                            OptionRow(stringResource(R.string.common_done), false, { overlay.panel = PlayerPanel.NONE }, panelFocus)
                                        }
                                    }
                                    PlayerPanel.MORE -> {
                                        OptionRow(stringResource(if (paused) R.string.common_play else R.string.player_pause), paused, {
                                            paused = !paused; controller.player.playWhenReady = !paused
                                        }, panelFocus)
                                        if (controller.isSeekable) {
                                            OptionRow(stringResource(R.string.player_rewind), false, { controller.seekBackward() }, null)
                                            OptionRow(stringResource(R.string.player_forward), false, { controller.seekForward() }, null)
                                        }
                                        if (pipSupported) OptionRow(stringResource(R.string.player_pop_out), false, {
                                            (context.findActivity() as? app.opentv.MainActivity)?.enterPipNow()
                                        }, null)
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
            }
            if (overlay.panel == PlayerPanel.PARENTAL) Dialog(onDismissRequest = { overlay.panel = PlayerPanel.NONE }) {
                Box(Modifier.width(620.dp).height(460.dp).playerFrame()) {
                    ParentalControlsScreen(onBack = { overlay.panel = PlayerPanel.NONE })
                }
            }
        }

        // Left-side transparent channel list — d-pad Left opens it, pick a channel to switch.
        AnimatedVisibility(
            visible = channelListVisible && !inPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            val currentIndex = queue.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
            val listState = rememberLazyListState()
            LaunchedEffect(Unit) { runCatching { listState.scrollToItem(currentIndex) } }
            Column(
                Modifier
                    .fillMaxHeight()
                    .width(380.dp)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(vertical = 16.dp),
            ) {
                Text(
                    stringResource(R.string.common_channels),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(8.dp))
                // A quick "jump back to the channel you just left" pin, TiviMate-style.
                val lastItem = previousId?.let { pid -> queue.firstOrNull { it.id == pid } }
                if (lastItem != null && lastItem.id != currentId) {
                    ChannelListRow(
                        item = lastItem,
                        playing = false,
                        focusRequester = null,
                        leadingLabel = stringResource(R.string.player_last),
                        onClick = {
                            playChannelId(lastItem.id)
                            channelListVisible = false
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                }
                LazyColumn(state = listState) {
                    itemsIndexed(queue, key = { _, item -> item.id }) { index, item ->
                        ChannelListRow(
                            item = item,
                            playing = item.id == currentId,
                            focusRequester = if (index == currentIndex) listFocus else null,
                            onClick = {
                                playChannelId(item.id)
                                channelListVisible = false
                            },
                        )
                    }
                }
            }
        }
    }

    if (showBackgroundPrompt) {
        RecordingBackgroundDialog(
            onAllow = {
                showBackgroundPrompt = false
                context.requestIgnoreBatteryOptimizations()
            },
            onDismiss = { showBackgroundPrompt = false },
        )
    }
}

@Composable
private fun ChannelListRow(
    item: PlaybackQueue.Item,
    playing: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    leadingLabel: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> MaterialTheme.colorScheme.primary
        playing -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        else -> Color.Transparent
    }
    val fg = Color.White
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A "Last" tag, or the channel number if the provider gives one — a fixed-width slot so
        // the logos and names line up down the list.
        Text(
            leadingLabel ?: item.number?.toString().orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            color = fg.copy(alpha = 0.7f),
            maxLines = 1,
            modifier = Modifier.width(40.dp),
        )
        AsyncImage(
            model = item.logoUrl,
            contentDescription = null,
            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(4.dp)),
        )
        Spacer(Modifier.width(12.dp))
        Text(item.name, style = MaterialTheme.typography.titleMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun OptionPanel(
    panel: PlayerPanel,
    controller: PlayerController,
    settings: app.opentv.core.AppSettings,
    tracks: Tracks,
    variants: List<Channel>,
    currentId: Long?,
    resizeMode: Int,
    onResize: (Int) -> Unit,
    onTune: (Channel) -> Unit,
    firstFocus: FocusRequester,
    onDone: () -> Unit,
) {
    val offLabel = stringResource(R.string.player_subtitles_off)
    val standardLabel = stringResource(R.string.player_quality_standard)
    val fitLabel = stringResource(R.string.player_aspect_fit)
    val fillLabel = stringResource(R.string.player_aspect_fill)
    val stretchLabel = stringResource(R.string.player_aspect_stretch)
    val options: List<Option> = when (panel) {
        PlayerPanel.SUBTITLES -> buildSubtitleOptions(controller, settings, tracks, offLabel, onDone)
        PlayerPanel.AUDIO -> buildAudioOptions(controller, tracks, onDone)
        PlayerPanel.QUALITY -> variants.map { v ->
            Option(v.qualityLabel.ifEmpty { standardLabel }, v.id == currentId) { onTune(v); onDone() }
        }
        PlayerPanel.ASPECT -> listOf(
            Option(fitLabel, resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT) {
                onResize(AspectRatioFrameLayout.RESIZE_MODE_FIT); onDone()
            },
            Option(fillLabel, resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
                onResize(AspectRatioFrameLayout.RESIZE_MODE_ZOOM); onDone()
            },
            Option(stretchLabel, resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FILL) {
                onResize(AspectRatioFrameLayout.RESIZE_MODE_FILL); onDone()
            },
        )
        else -> emptyList()
    }

    val title = when (panel) {
        PlayerPanel.SUBTITLES -> stringResource(R.string.player_subtitles)
        PlayerPanel.AUDIO -> stringResource(R.string.player_audio)
        PlayerPanel.QUALITY -> stringResource(R.string.player_quality)
        PlayerPanel.ASPECT -> stringResource(R.string.player_aspect_ratio_title)
        else -> ""
    }

    Column(
        Modifier
            .widthIn(max = 460.dp)
            .clip(RoundedCornerShape(14.dp))
            .playerFrame()
            .padding(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.7f))
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (options.isEmpty()) {
                Text(stringResource(R.string.player_none_available), color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(8.dp))
                OptionRow(stringResource(R.string.common_done), false, onDone, firstFocus)
            }
            options.forEachIndexed { index, option ->
                OptionRow(
                    label = option.label,
                    selected = option.selected,
                    onClick = option.onClick,
                    focusRequester = if (index == 0) firstFocus else null,
                )
            }
        }
    }
}

private data class Option(val label: String, val selected: Boolean, val onClick: () -> Unit)

@OptIn(UnstableApi::class)
private fun buildSubtitleOptions(
    controller: PlayerController,
    settings: app.opentv.core.AppSettings,
    tracks: Tracks,
    offLabel: String,
    onDone: () -> Unit,
): List<Option> {
    val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    val anySelected = textGroups.any { g -> (0 until g.length).any { g.isTrackSelected(it) } }
    val list = mutableListOf<Option>()
    list += Option(offLabel, !anySelected) {
        controller.disableText()
        settings.setSubtitlesEnabled(false)
        onDone()
    }
    textGroups.forEach { group ->
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val format = group.getTrackFormat(i)
            list += Option(trackLabel(format.label, format.language, list.size), group.isTrackSelected(i)) {
                controller.selectTrack(group, i)
                settings.setSubtitlesEnabled(true)
                onDone()
            }
        }
    }
    return list
}

@OptIn(UnstableApi::class)
private fun buildAudioOptions(
    controller: PlayerController,
    tracks: Tracks,
    onDone: () -> Unit,
): List<Option> {
    val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    val list = mutableListOf<Option>()
    audioGroups.forEach { group ->
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val format = group.getTrackFormat(i)
            list += Option(trackLabel(format.label, format.language, list.size), group.isTrackSelected(i)) {
                controller.selectTrack(group, i)
                onDone()
            }
        }
    }
    return list
}

private fun trackLabel(label: String?, language: String?, index: Int): String {
    if (!label.isNullOrBlank()) return label
    if (!language.isNullOrBlank() && language != "und") {
        return runCatching { Locale(language).displayLanguage.ifBlank { language } }.getOrDefault(language)
    }
    return "Track ${index + 1}"
}

@Composable
private fun OptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester?,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = if (focused) app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFF006CBA)) else Color.White.copy(alpha = 0.08f)
    val fg = Color.White
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = fg, modifier = Modifier.weight(1f))
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.common_selected), tint = fg)
        }
    }
}

@Composable
private fun BarChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    iconTint: Color? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val container = when {
        focused -> MaterialTheme.colorScheme.primary
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    val content = if (focused) MaterialTheme.colorScheme.onPrimary else Color.White

    Row(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(12.dp))
            .background(container)
            .then(
                if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = if (focused) content else (iconTint ?: content))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

private const val CONTROLS_TIMEOUT_MILLIS = 5_000L
private const val NUMBER_ENTRY_TIMEOUT_MILLIS = 2_000L

/** Maps a remote's number keys (top row and numeric keypad) to a digit, or null for other keys. */
private fun keyToDigit(key: Key): Char? = when (key) {
    Key.Zero, Key.NumPad0 -> '0'
    Key.One, Key.NumPad1 -> '1'
    Key.Two, Key.NumPad2 -> '2'
    Key.Three, Key.NumPad3 -> '3'
    Key.Four, Key.NumPad4 -> '4'
    Key.Five, Key.NumPad5 -> '5'
    Key.Six, Key.NumPad6 -> '6'
    Key.Seven, Key.NumPad7 -> '7'
    Key.Eight, Key.NumPad8 -> '8'
    Key.Nine, Key.NumPad9 -> '9'
    else -> null
}
