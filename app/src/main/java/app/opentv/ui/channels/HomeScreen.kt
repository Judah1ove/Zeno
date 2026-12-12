/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.ui.channels


import app.opentv.ui.theme.tvFocus
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.focusProperties
import app.opentv.ui.theme.tvFocus
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import android.content.Intent
import android.view.WindowManager
import app.opentv.ui.theme.zenoMenuSurface
import androidx.compose.ui.platform.testTag
import android.widget.Toast
import androidx.compose.ui.window.Dialog
import app.opentv.R
import app.opentv.core.AppSettings
import app.opentv.core.ServiceLocator
import app.opentv.core.findActivity
import app.opentv.core.requestIgnoreBatteryOptimizations
import app.opentv.data.model.Channel
import app.opentv.data.model.Programme
import app.opentv.data.model.Reminder
import app.opentv.data.model.shownName
import app.opentv.data.artwork.artworkQuery
import app.opentv.reminders.ReminderScheduler
import app.opentv.player.PlaybackQueue
import app.opentv.player.PlayerController
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.RecordingBackgroundDialog
import app.opentv.ui.RecordingBackgroundPrompt
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Live TV: a controller-free preview above a full-width cable-style guide.
 *
 * Categories and app destinations live in a temporary, focus-capturing slide-in panel.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    isTelevision: Boolean,
    hasSources: Boolean,
    isSyncing: Boolean,
    onPlayChannel: (Channel) -> Unit,
    onAddSource: () -> Unit,
    onRefresh: () -> Unit,
    onPlayCatchup: (mediaKey: String, url: String, title: String, ua: String) -> Unit = { _, _, _, _ -> },
    appActions: List<Pair<String, () -> Unit>> = emptyList(),
    viewModel: ChannelsViewModel = viewModel(),
    onOpenSettings: () -> Unit = {},
    onRequestExit: () -> Unit = {},
) {
    val inputModeManager = androidx.compose.ui.platform.LocalInputModeManager.current
    LaunchedEffect(isTelevision) {
        if (isTelevision) inputModeManager.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
    }
    val context = LocalContext.current
    val graph = remember { ServiceLocator.get(context) }
    val settings = remember { graph.settings }
    val liveSession: app.opentv.player.LivePlaybackSession = viewModel(viewModelStoreOwner = context.findActivity() as androidx.lifecycle.ViewModelStoreOwner)
    LaunchedEffect(Unit) { liveSession.keepPlayingInSettings=false }
    var focusEpoch by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val previewEnabled by settings.guidePreviewVideo.collectAsState()
    val channelLayout by settings.channelLayout.collectAsState()

    val categories by viewModel.visibleCategoryGroups.collectAsState()
    val guideModel by viewModel.guidePresentation.collectAsState()
    val rows = guideModel?.rows.orEmpty()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val favouritesOnly by viewModel.favouritesOnly.collectAsState()
    val sources by viewModel.sources.collectAsState()
    val selectedSource by viewModel.selectedSource.collectAsState()
    val windowStart = guideModel?.start ?: viewModel.windowStartMillis.value
    // How many days ahead the guide is scrolled (0 = live now). Drives the ‹ Today › nav.
    val guideDayOffset by viewModel.guideDayOffset.collectAsState()
    val guideHourOffset by viewModel.guideHourOffset.collectAsState()
    // Tri-state: null = still checking the catalogue, true = channels on disk, false = confirmed
    // empty. Drives the choice between the loading spinner and a recoverable error below.
    val channelsPresent by viewModel.channelsPresent.collectAsState()

    // Browsing drives metadata only. LivePlaybackSession owns the selected playing channel.
    // Read this stream in the preview pane only. Grid focus never invalidates the Home screen.
    val highlight = remember { kotlinx.coroutines.flow.MutableStateFlow(GuideHighlight(null, null)) }
    val previewSound by settings.guidePreviewSound.collectAsState()
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Recording from the guide: what's capturing now, and a scope to kick a capture off.
    val activeRecordings by remember { graph.recordingRepository.observeActive() }.collectAsState(initial = emptyList())
    val recordScope = rememberCoroutineScope()
    // The programme the user pressed OK on in the grid — drives the per-programme record menu.
    var recordTarget by remember { mutableStateOf<Pair<ChannelsViewModel.Row, Programme>?>(null) }
    // The channel whose OK menu (Watch / Record / Schedule) is open.
    var channelMenu by remember { mutableStateOf<ChannelsViewModel.Row?>(null) }
    var contextOkHeld by remember { mutableStateOf(false) }

    // First time the user records or schedules while OpenTV isn't exempt from battery optimisation,
    // offer the exemption so the capture survives standby. Once per session; never blocks recording.
    var showBackgroundPrompt by remember { mutableStateOf(false) }
    fun promptBackgroundIfNeeded() {
        if (RecordingBackgroundPrompt.shouldShow(context)) {
            RecordingBackgroundPrompt.markShown()
            showBackgroundPrompt = true
        }
    }

    // The guide owns focus. The category popup temporarily captures it and restores it on close.
    var railExpanded by remember { mutableStateOf(false) }
    var showSort by remember { mutableStateOf(false) }
    val channelSort by viewModel.channelSort.collectAsState()
    val guideFocusRequester = remember { FocusRequester() }

    val previewFocus = remember { FocusRequester() }
    val emptyFocusRequester = remember { FocusRequester() }
    val railFocusRequester = remember { FocusRequester() }
    val railListState = rememberLazyListState()
    var restoreGuideFocus by remember { mutableStateOf(false) }
    val videoStage=app.opentv.ui.player.LocalLiveVideoStage.current
    androidx.compose.runtime.SideEffect {videoStage?.previewVisible=previewEnabled && activeRecordings.isEmpty() && !railExpanded}
    DisposableEffect(videoStage) {
        onDispose {
            // Keep the surface for the fullscreen handoff, but never leave it over VOD tabs.
            if(!liveSession.fullscreen) videoStage?.previewVisible=false
        }
    }
    fun closeCategories() { railExpanded = false; restoreGuideFocus = true }
    fun openCategories(): Boolean { railExpanded = true; return true }
    LaunchedEffect(restoreGuideFocus) {
        if (restoreGuideFocus) { focusEpoch++; restoreGuideFocus = false }
    }
    val guideVisible = LocalGuideVisible.current
    LaunchedEffect(rows.isNotEmpty(), guideVisible) {
        if (rows.isEmpty() && guideVisible) { withFrameNanos { }; runCatching { emptyFocusRequester.requestFocus() } }
    }

    // Re-evaluate "now" once a minute so progress bars advance without leaving the screen.
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            viewModel.tick()
            delay(60_000)
        }
    }

    // Keep both valid as the list changes (e.g. switching category): stay on the same channel if
    // it's still present, otherwise fall back to the top of the new list.
    var widenedForReturn by remember { mutableStateOf(false) }
    // Re-run on return from fullscreen: the Guide stays composed underneath playback now.
    LaunchedEffect(rows, windowStart, guideVisible) {
        if (rows.isEmpty() || !guideVisible) return@LaunchedEffect
        if(liveSession.returnChannelId!=null) {
            val liveNow=System.currentTimeMillis()
            viewModel.guideToNow()
            if(windowStart != liveNow-liveNow%1_800_000L) return@LaunchedEffect
            viewModel.rememberGuideTime(liveNow)
        }
        val wanted = liveSession.returnChannelId ?: viewModel.guideFocusedChannelId
        val returned = rows.firstOrNull { row -> row.variants.any { it.id == wanted } }
        if (liveSession.returnChannelId != null && returned == null) {
            if(!widenedForReturn && (viewModel.selectedCategory.value!=null || viewModel.selectedSource.value!=null || viewModel.favouritesOnly.value || viewModel.hasGuideSearch)) {
                widenedForReturn=true
                viewModel.selectCategory(null);viewModel.selectSource(null);viewModel.search("")
                return@LaunchedEffect
            }
            // Removed/hidden channels cannot be focused. Keep the actual stream and
            // show the first available guide row without silently tuning a substitute.
            liveSession.returnChannelId=null
            viewModel.guideFocusedChannelId=rows.first().primary.id
            highlight.value = GuideHighlight(rows.first(), rows.first().now)
            Toast.makeText(context,"The playing channel is unavailable in this guide. Playback is unchanged.",Toast.LENGTH_LONG).show()
            focusEpoch++
        }
        val previousKey = highlight.value.row?.key
        val highlighted = returned ?: rows.firstOrNull { it.key == previousKey } ?: rows.first()
        if (previousKey != null && rows.none { it.key == previousKey }) focusEpoch++
        val programme = highlighted.programmes.firstOrNull { it.startUtcMillis == viewModel.guideFocusedProgrammeStart }
            ?: highlighted.now
        highlight.value = GuideHighlight(highlighted, programme)
        if (returned != null && liveSession.returnChannelId != null) {
            viewModel.guideFocusedChannelId = wanted
            viewModel.guideFocusedProgrammeStart = returned.now?.startUtcMillis
            liveSession.returnChannelId = null
            focusEpoch++
        }
    }

    val previewController = liveSession.controller
    DisposableEffect(Unit) {
        onDispose { liveSession.suspendGuide() }
    }

    // Watching a live channel while a recording runs opens a second stream on the same line — which
    // cuts the recording and can get a single-connection account banned. So every jump to full-screen
    // live is funnelled through [requestLive]: with a recording active it asks first.
    var pendingLiveChannel by remember { mutableStateOf<Channel?>(null) }
    fun startLive(channel: Channel) {
        PlaybackQueue.items = rows.map {
            PlaybackQueue.Item(it.primary.id, it.primary.shownName, it.primary.logoUrl, it.primary.number)
        }
        liveSession.fullscreen = true
        liveSession.keepPlayingInSettings=false
        liveSession.clearExitGesture()
        onPlayChannel(channel)
    }
    fun requestLive(channel: Channel) {
        if (activeRecordings.isNotEmpty()) pendingLiveChannel = channel else startLive(channel)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var screenResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { screenResumed = true; focusEpoch++ }
                Lifecycle.Event.ON_PAUSE -> {
                    screenResumed = false
                    liveSession.suspendGuide()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Hold the screen awake while the guide's live preview is playing — otherwise the box's
    // screensaver fires while you're browsing with a channel running in the preview pane.
    DisposableEffect(previewEnabled, screenResumed) {
        val window = context.findActivity()?.window
        if (previewEnabled && screenResumed) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // Preview audio follows the setting; muted by default so browsing stays quiet.
    LaunchedEffect(previewSound,previewController) {
        if (!liveSession.fullscreen) liveSession.applyGuideSound(previewSound)
    }

    // Focus, category and EPG updates never tune or stop the selected stream.
    // Only an explicit Watch/OK action enters PlayerScreen and calls session.tune.
    val recordingActive = activeRecordings.isNotEmpty()
    LaunchedEffect(previewEnabled, screenResumed, recordingActive) {
        when {
            !previewEnabled || recordingActive -> liveSession.suspendGuide(force=true)
            !screenResumed -> liveSession.suspendGuide()
            else -> liveSession.resumeGuide()
        }
    }

    fun backToPlayback() {
        if(liveSession.consumeExitGesture(android.os.SystemClock.uptimeMillis())) onRequestExit()
        else liveSession.playingChannel?.let { requestLive(it) } ?: onRequestExit()
    }
    fun openGuideSettings() {
        liveSession.keepPlayingInSettings=true
        liveSession.returnToGuide()
        onOpenSettings()
    }
    androidx.activity.compose.BackHandler(enabled = guideVisible) { backToPlayback() }
    val backPress=remember { app.opentv.ui.player.RemoteOkPress() }
    var backTimer by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(Unit) {onDispose {backTimer?.cancel();backPress.cancel()}}
    BoxWithConstraints(Modifier.fillMaxSize().background(GuideStyle.backdrop)
        .onPreviewKeyEvent { event ->
            when {
                event.key==Key.Back -> {
                    if(event.type==KeyEventType.KeyDown && !backPress.isDown) {
                        val start=event.nativeKeyEvent.eventTime;backPress.down(start)
                        // Open on release so the popup cannot consume the held Back key-up.
                    } else if(event.type==KeyEventType.KeyUp) {
                        backTimer?.cancel()
                        when(backPress.up(event.nativeKeyEvent.eventTime)) {
                            app.opentv.ui.player.OkAction.SHORT -> backToPlayback()
                            app.opentv.ui.player.OkAction.LONG -> {liveSession.clearExitGesture();openCategories()}
                            else -> Unit
                        }
                    }
                    true
                }
                event.type==KeyEventType.KeyDown -> {
                    liveSession.clearExitGesture()
                    if(event.key==Key.Menu) openCategories() else false
                }
                else -> false
            }
        }) {
        GuideAmbient(Modifier.fillMaxSize())
        val previewHeight = app.opentv.ui.theme.guideHeaderHeight(constraints.maxHeight)
        // ---- Preview + guide ---------------------------------------------------------------
        Column(Modifier.fillMaxSize()) {
            if (rows.isEmpty()) {
                when {
                    favouritesOnly -> NoFavouritesState()
                    selectedCategory != null && !isSyncing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.zeno_empty_category), color = GuideStyle.muted)
                    }
                    // Work genuinely in progress: a sync is running, the catalogue check hasn't
                    // returned yet, or channels ARE on disk and the guide is still building. A
                    // large provider takes a while, and showing "No channels" during it reads as
                    // failure — which is how someone concludes an app is broken thirty seconds
                    // after installing it.
                    isSyncing || channelsPresent == null || channelsPresent == true -> LoadingState(isSyncing)
                    // Nothing is syncing and the catalogue is confirmed empty. With a provider
                    // configured, the last load failed or returned nothing — surface a clear error
                    // with Retry and a way back to setup instead of spinning forever.
                    hasSources -> ChannelsErrorState(onRetry = onRefresh, onEditProvider = onAddSource)
                    else -> EmptyState(onAddSource)
                }
            } else {
                // Hand the player the list you're browsing so it can zap channel up/down.
                fun goFullscreen(channel: Channel) = requestLive(channel)

                val categoryLabel = when {
                    favouritesOnly -> stringResource(R.string.guide_favourites)
                    selectedCategory != null -> categories.firstOrNull { it.key == selectedCategory }?.label.orEmpty()
                    else -> stringResource(R.string.guide_all_channels)
                }
                SettledGuidePreview(
                    selection = highlight,
                    categoryLabel = categoryLabel,
                    nowMillis = nowMillis,
                    onWatch = { (liveSession.playingChannel ?: highlight.value.row?.primary)?.let { goFullscreen(it) } },
                    playingChannel = liveSession.playingChannel,
                    previewPlayer = if (previewEnabled && !recordingActive) previewController.player else null,
                    modifier = Modifier.height(previewHeight).focusRequester(previewFocus)
                        .focusProperties { up = FocusRequester.Cancel; down = guideFocusRequester },
                )
                val onFocusChannel: (ChannelsViewModel.Row) -> Unit = {
                    viewModel.guideFocusedChannelId = it.primary.id
                    viewModel.guideFocusedProgrammeStart = null
                    highlight.value = GuideHighlight(it, it.now)
                }
                val onExitLeftChannel: () -> Boolean = { openCategories() }
                if (channelLayout == AppSettings.ChannelLayout.LIST) {
                    ChannelList(
                        rows = rows,
                        presentation = guideModel,
                        restoreChannelId = liveSession.returnChannelId ?: viewModel.guideFocusedChannelId,
                        programmeFocusRequester = guideFocusRequester,
                        focusEpoch = focusEpoch,
                        onExitUp = { previewFocus.requestFocus(); true },
                        selectedKey = highlight.value.row?.key,
                        onSelectRow = { row -> requestLive(row.primary) },
                        onLongSelectRow = { row, held -> contextOkHeld = held; channelMenu = row },
                        onFocusRow = onFocusChannel,
                        onToggleFavourite = { viewModel.toggleFavourite(it) },
                        onExitLeftFromChannel = onExitLeftChannel,
                        modifier = Modifier.weight(1f).focusGroup(),
                    )
                } else {
                    GuideGrid(
                        rows = rows,
                        presentation = guideModel,
                        windowStartMillis = windowStart,
                        dayOffset = guideDayOffset * 24 + guideHourOffset,
                        nowMillis = nowMillis,
                        restoreTimeMillis = viewModel.guideTimeAnchorMillis,
                        onTimeAnchor = viewModel::rememberGuideTime,
                        restoreChannelId = liveSession.returnChannelId ?: viewModel.guideFocusedChannelId,
                        restoreProgrammeStart = viewModel.guideFocusedProgrammeStart,
                        programmeFocusRequester = guideFocusRequester,
                        focusEpoch = focusEpoch,
                        onExitUp = { previewFocus.requestFocus(); true },
                        onFocusProgramme = { row, programme ->
                            highlight.value = GuideHighlight(row, programme)
                            viewModel.guideFocusedChannelId = row.primary.id
                            viewModel.guideFocusedProgrammeStart = programme?.startUtcMillis
                        },
                        selectedKey = highlight.value.row?.key,
                        // Short OK tunes immediately; held OK opens contextual actions.
                        onSelectRow = { row -> requestLive(row.primary) },
                        onLongSelectRow = { row, held -> contextOkHeld = held; channelMenu = row },
                        onFocusRow = {},
                        onProgramme = { row, _ -> requestLive(row.primary) },
                        onLongProgramme = { row, programme, held -> contextOkHeld = held; recordTarget = row to programme },
                        onToggleFavourite = { viewModel.toggleFavourite(it) },
                        onExitLeftFromChannel = onExitLeftChannel,
                        modifier = Modifier.weight(1f).focusGroup(),
                    )
                }

            }
        }
        // Also reachable with no channels, so empty filters never strand the user.
        if (rows.isEmpty()) GuideAction("Categories",
            { openCategories() }, Modifier.align(Alignment.TopStart).padding(start = 58.dp).focusRequester(emptyFocusRequester))
        if (railExpanded) {
            GuideSidebarPopup(onDismiss = { closeCategories() }) {
                var entered by remember { mutableStateOf(false) }
                var channelsExpanded by remember { mutableStateOf(false) }
                var toolsExpanded by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { entered = true }
                LaunchedEffect(entered) {
                    if (entered) {
                        railListState.scrollToItem(0)
                        withFrameNanos { }
                        runCatching { railFocusRequester.requestFocus() }
                    }
                }
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
                    .pointerInput(Unit) { detectTapGestures { closeCategories() } }) {
                    AnimatedVisibility(visible = entered,
                        enter = slideInHorizontally(initialOffsetX = { -it })) {
                        Column(
                            Modifier
                                .width(280.dp)
                                .onPreviewKeyEvent { event ->
                                    when {
                                        event.key == Key.Back -> { if(event.type == KeyEventType.KeyUp) closeCategories(); true }
                                        event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight -> { closeCategories(); true }
                                        else -> false
                                    }
                                }
                                .fillMaxHeight()
                                .zenoMenuSurface(radius = 0.dp)
                                .clipToBounds()
                                .padding(vertical = 16.dp),
                        ) {
                            app.opentv.ui.theme.XenoWordmark(Modifier.padding(horizontal = 20.dp).height(40.dp))
                            Spacer(Modifier.height(12.dp))
                            // Categories and app destinations share this temporary menu.

                            LazyColumn(
                                modifier = Modifier.testTag("guide-manager"),
                                state = railListState,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                item(key = "settings") { RailEntry("Settings", false, { closeCategories(); openGuideSettings() }, Modifier.testTag("guide-sidebar-settings")) }
                                item(key = "channels-folder") { RailEntry(if(channelsExpanded) "Channels ▴" else "Channels ▾", false,
                                    { channelsExpanded = !channelsExpanded }, Modifier.focusRequester(railFocusRequester).testTag("guide-folder-channels")) }
                                if(channelsExpanded) {
                                // Provider switch — only when there's more than one source. Lets the user keep
                                // several playlists and flip between them (cardiodoc's request); "All" folds them.
                                if (sources.size > 1) {
                                    item(key = "provider-header") {
                                        Text(
                                            stringResource(R.string.channels_manager_source_header),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        )
                                    }
                                    item(key = "provider-all") {
                                        RailEntry(
                                            label = stringResource(R.string.channels_manager_all_sources),
                                            selected = selectedSource == null,
                                            onClick = { viewModel.selectSource(null); closeCategories() },
                                        )
                                    }
                                    items(sources, key = { "src-${it.id}" }) { source ->
                                        RailEntry(
                                            label = source.name,
                                            selected = selectedSource == source.id,
                                            onClick = { viewModel.selectSource(source.id); closeCategories() },
                                        )
                                    }
                                    item(key = "provider-divider") { Spacer(Modifier.height(10.dp)) }
                                }
                                // The currently-selected entry carries the rail's FocusRequester, so reopening the
                                // rail (d-pad LEFT in the guide) lands focus straight back on the current category.
                                item {
                                    RailEntry(
                                        label = stringResource(R.string.guide_favourites),
                                        selected = favouritesOnly,
                                        onClick = { viewModel.selectFavourites(); closeCategories() },
                                        modifier = Modifier,
                                    )
                                }
                                item {
                                    val allSelected = !favouritesOnly && selectedCategory == null
                                    RailEntry(
                                        label = stringResource(R.string.guide_all_channels),
                                        selected = allSelected,
                                        onClick = { viewModel.selectCategory(null); closeCategories() },
                                        modifier = Modifier,
                                    )
                                }
                                items(categories, key = { it.key }) { group ->
                                    val groupSelected = !favouritesOnly && selectedCategory == group.key
                                    RailEntry(
                                        label = group.label,
                                        selected = groupSelected,
                                        onClick = { viewModel.selectCategory(group.key); closeCategories() },
                                        modifier = Modifier,
                                    )
                                }
                                item(key = "sort-channels") { RailEntry("Sort Channels", false, { showSort=true }, Modifier.testTag("guide-sort-channels")) }
                                }
                                item(key = "tools-folder") { RailEntry(if(toolsExpanded) "Library & Tools ▴" else "Library & Tools ▾", false,
                                    { toolsExpanded = !toolsExpanded }, Modifier.testTag("guide-folder-tools")) }
                                if(toolsExpanded) {
                                items(appActions.size) { index ->
                                    val action = appActions[index]
                                    RailEntry(action.first, false, onClick = { closeCategories(); action.second() })
                                }
                                }
                            }
                        }

                    }
                }
            }
        }
    }

    if(showSort) Dialog(onDismissRequest = { showSort=false }) {
        val sortFocus=remember { FocusRequester() }
        LaunchedEffect(Unit) { withFrameNanos {}; sortFocus.requestFocus() }
        ZenoGuideTheme {
            Column(Modifier.width(380.dp).zenoMenuSurface().padding(20.dp), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text("Sort Channels",style=MaterialTheme.typography.titleLarge)
                app.opentv.core.ChannelSort.entries.forEach { option ->
                    RailEntry(option.label,channelSort==option,{ viewModel.setChannelSort(option); showSort=false; closeCategories() },
                        Modifier.then(if(channelSort==option) Modifier.focusRequester(sortFocus) else Modifier).testTag("channel-sort-${option.name}"))
                }
                if(channelSort==app.opentv.core.ChannelSort.RECENT || channelSort==app.opentv.core.ChannelSort.FREQUENT)
                    Text("Channels without viewing history follow playlist order.",style=MaterialTheme.typography.bodySmall,color=GuideStyle.muted)
            }
        }
    }

    // A held OK opens one contextual list; short OK always goes through requestLive.
    val contextRow = recordTarget?.first ?: channelMenu
    if (contextRow != null) GuideProgrammeMenu(
        row = contextRow, programme = recordTarget?.second ?: contextRow.now, now = nowMillis,
        activeRecordings = activeRecordings, sources = sources, scope = recordScope,
        openingOkHeld = contextOkHeld,
        onDismiss = { recordTarget = null; channelMenu = null; restoreGuideFocus = true },
        onWatch = ::requestLive, onBackgroundRecording = ::promptBackgroundIfNeeded,
        onCatchup = onPlayCatchup,
    )

    // Single-connection guard: confirm before opening a live stream that would fight a recording.
    pendingLiveChannel?.let { liveChannel ->
        val recTitle = activeRecordings.firstOrNull()?.title.orEmpty()
        Dialog(onDismissRequest = { pendingLiveChannel = null }) {
            Column(
                Modifier
                    .width(480.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(20.dp),
            ) {
                Text(
                    stringResource(R.string.rec_live_warn_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.rec_live_warn_body, recTitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                RecordActionRow(stringResource(R.string.rec_live_warn_watch)) {
                    pendingLiveChannel = null
                    activeRecordings.forEach { graph.recordingEngine.stop(it.id) }
                    startLive(liveChannel)
                }
                RecordActionRow(stringResource(R.string.rec_live_warn_keep)) { pendingLiveChannel = null }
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

/** Inserts a reminder for a future programme and arms its alarm. No-op if one already exists. */
internal suspend fun setReminder(
    graph: ServiceLocator.Graph,
    context: android.content.Context,
    channel: Channel,
    programme: Programme,
    autoTune: Boolean,
) {
    if (graph.reminderRepository.forProgramme(channel.id, programme.startUtcMillis) != null) return
    val id = graph.reminderRepository.insert(
        Reminder(
            channelId = channel.id,
            channelName = channel.displayName,
            logoUrl = channel.logoUrl,
            title = programme.title,
            startUtcMillis = programme.startUtcMillis,
            endUtcMillis = programme.endUtcMillis,
            autoTune = autoTune,
            createdAtMillis = System.currentTimeMillis(),
        ),
    )
    ReminderScheduler.set(context, id, programme.startUtcMillis)
}

@Composable
private fun RecordActionRow(label: String, primary: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> MaterialTheme.colorScheme.primary
        primary -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        focused -> MaterialTheme.colorScheme.onPrimary
        primary -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Text(
        label,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal,
        color = fg,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

/** A small focusable quality pill (FHD / HD / SD…) for the record dialog's "record HD or SD" choice. */
@Composable
internal fun QualityChip(label: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> MaterialTheme.colorScheme.primary
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        focused -> MaterialTheme.colorScheme.onPrimary
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = fg,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun RailEntry(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Text(
        text = label,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (focused) GuideStyle.selectionText else if (selected) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .zenoMenuSurface(focused, selected)
            .focusProperties { canFocus = true }
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

@Composable
private fun ChannelRow(
    row: ChannelsViewModel.Row,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleFavourite: () -> Unit,
) {
    val now = System.currentTimeMillis()
    val background =
        if (isSelected) MaterialTheme.colorScheme.surfaceVariant
        else MaterialTheme.colorScheme.background

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = row.primary.logoUrl,
            contentDescription = null,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp)),
        )
        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f)) {
            // Logo, name, guide — and nothing else. Quality is a playback decision;
            // its switch lives in the player, not as clutter on every row.
            Text(
                row.primary.shownName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = row.now?.let { "${formatTime(it.startUtcMillis)}  ${it.title}" }
                    // Honest rather than blank. A user who sees this on every channel knows
                    // the guide is the problem, not their provider.
                    ?: stringResource(R.string.guide_no_info),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            row.now?.let { programme ->
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { programme.progressAt(now) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
            row.next?.let { next ->
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.guide_next_prefix, formatTime(next.startUtcMillis), next.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        IconButton(onClick = onToggleFavourite, modifier = Modifier.tvFocus()) {
            Icon(
                imageVector = if (row.primary.favourite) Icons.Default.Star
                else Icons.Outlined.StarOutline,
                contentDescription = if (row.primary.favourite) stringResource(R.string.common_remove_favourite) else stringResource(R.string.common_favourite),
            )
        }
    }
}

@Composable
private fun LoadingState(isSyncing: Boolean) {
    androidx.compose.runtime.DisposableEffect(Unit) {
        app.opentv.core.StatusBus.showChannelLoader(true)
        onDispose { app.opentv.core.StatusBus.showChannelLoader(false) }
    }
    val progress by app.opentv.core.StatusBus.channelLoad.collectAsState()
    app.opentv.ui.startup.ZenoChannelLoadingScreen(progress)
}

@Composable
private fun NoFavouritesState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.guide_no_favourites_title), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.guide_no_favourites_desc),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Shown when a provider is configured but there are no channels to display and nothing is
 * syncing — i.e. the last catalogue load failed or came back empty. Replaces the endless
 * "Loading your channels" spinner with something the user can act on.
 */
@Composable
private fun ChannelsErrorState(onRetry: () -> Unit, onEditProvider: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = 460.dp),
        ) {
            Text(
                stringResource(R.string.guide_load_failed_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.guide_load_failed_desc),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                androidx.compose.material3.Button(onClick = onRetry) {
                    Text(stringResource(R.string.common_try_again))
                }
                androidx.compose.material3.OutlinedButton(onClick = onEditProvider) {
                    Text(stringResource(R.string.guide_edit_provider))
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onAddSource: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.guide_no_channels_title), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.guide_add_provider_desc),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            androidx.compose.material3.Button(onClick = onAddSource) { Text(stringResource(R.string.guide_add_provider_button)) }
        }
    }
}

/** UTC in the database, device zone on screen. Converted here and nowhere else. */
private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

private fun formatTime(utcMillis: Long): String = timeFormat.format(Date(utcMillis))
