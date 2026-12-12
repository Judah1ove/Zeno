/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.ui.channels

import app.opentv.ui.theme.tvFocus
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.opentv.R
import app.opentv.data.model.Programme
import app.opentv.data.model.shownName
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.theme.zenoSurface
import app.opentv.ui.theme.zenoMenuSurface
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.roundToInt

/** Shared scrolling timeline, with fixed channel identities and duration-accurate programme cells. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun GuideGrid(
    rows: List<ChannelsViewModel.Row>, windowStartMillis: Long, selectedKey: Any?,
    onSelectRow: (ChannelsViewModel.Row) -> Unit, onFocusRow: (ChannelsViewModel.Row) -> Unit,
    onProgramme: (ChannelsViewModel.Row, Programme) -> Unit = { _, _ -> },
    onLongSelectRow: (ChannelsViewModel.Row, Boolean) -> Unit = { _, _ -> },
    onLongProgramme: (ChannelsViewModel.Row, Programme, Boolean) -> Unit = { _, _, _ -> },
    onFocusProgramme: (ChannelsViewModel.Row, Programme?) -> Unit = { _, _ -> },
    onToggleFavourite: (ChannelsViewModel.Row) -> Unit = {},
    onExitLeftFromChannel: () -> Boolean = { false }, dayOffset: Int = 0,
    nowMillis: Long = System.currentTimeMillis(), selectedProgrammeStart: Long? = null,
    restoreChannelId: Long? = null, restoreProgrammeStart: Long? = null,
    programmeFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    restoreTimeMillis: Long? = null, onTimeAnchor: (Long) -> Unit = {},
    focusEpoch: Int = 0, onExitUp: () -> Boolean = { false }, modifier: Modifier = Modifier,
    presentation: GuidePresentation? = null,
) {
    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
    // Hidden under fullscreen playback counts as unfocused: never restore or steal focus then.
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused && LocalGuideVisible.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Standalone fixtures use this fallback; Home supplies the prepared worker snapshot.
    val model = presentation ?: remember(rows, windowStartMillis, nowMillis) {
        guidePresentation(rows, windowStartMillis, nowMillis)
    }
    val scroll = rememberScrollState()
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val textMeasurer = rememberTextMeasurer(cacheSize = 96)
    val browse = rememberGuideBrowseGate()
    val pauseLogos = remember(browse, list, scroll) {
        derivedStateOf { browse.active || list.isScrollInProgress || scroll.isScrollInProgress }
    }
    val localRestore = remember { androidx.compose.ui.focus.FocusRequester() }
    val restore = programmeFocusRequester ?: localRestore
    val requesters = remember { hashMapOf<Pair<Any,Long>, androidx.compose.ui.focus.FocusRequester>() }
    val moves = remember { kotlinx.coroutines.channels.Channel<GuideMove>(kotlinx.coroutines.channels.Channel.CONFLATED) }
    val latest by androidx.compose.runtime.rememberUpdatedState(model)
    val cursor = remember { GuideFocusCursor() }
    val focusedBeforeUpdate = cursor.focused
    val end = model.end
    var anchor by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableLongStateOf(restoreTimeMillis ?: restoreProgrammeStart ?: nowMillis)
    }
    val targetIndex = model.channelIndices[restoreChannelId] ?: model.rowIndices[selectedKey] ?: 0
    val target = rows.getOrNull(targetIndex)
    var activeKey by remember { mutableStateOf(target?.key) }
    val start = model.start
    val restoreLeaf = remember(model, target?.key) {
        derivedStateOf {
            val index = model.rowIndices[activeKey] ?: targetIndex
            model.rows.getOrNull(index)?.let { row ->
                val schedule = model.schedules[index]
                row.key to schedule.slots[schedule.indexAt(anchor.coerceIn(start, end - 1))].start
            }
        }
    }
    // Automatic bring-into-view of a six-hour programme centers its box at the wrong time.
    // Only the horizontal container uses this policy; the LazyColumn keeps normal relocation.
    val horizontalRelocation = remember { object:androidx.compose.foundation.gestures.BringIntoViewSpec {
        override fun calculateScrollDistance(offset:Float,size:Float,containerSize:Float)=0f
    } }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val uiScale=app.opentv.ui.theme.LocalUiSize.current.scale
        val channelWidth=(maxWidth*.214f*uiScale).coerceIn(150.dp,280.dp)
        val timelineViewportWidth = maxWidth - channelWidth
        val minuteWidth=(maxWidth-channelWidth).value/105f*uiScale
        val viewport=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
        val rowHeight=((viewport-(viewport*.39f).coerceAtLeast(160.dp)-50.dp-31.dp)/6f).coerceIn(38.dp,58.dp)
        val pixelsPerMinute = with(density) { minuteWidth.dp.toPx() }
        val viewportPx = with(density) { timelineViewportWidth.toPx() }
        val marginPx = with(density) { 18.dp.toPx() }
        val linePx = model.currentMinute * pixelsPerMinute
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val verticalRelocation = LocalBringIntoViewSpec.current
        val labelViewport = remember(scroll, pixelsPerMinute, viewportPx) {
            derivedStateOf {
                val first = ((scroll.value / (30 * pixelsPerMinute)).toInt() - 1).coerceIn(0, 47)
                first..(first + kotlin.math.ceil(viewportPx / (30 * pixelsPerMinute)).toInt() + 2).coerceAtMost(47)
            }
        }
        suspend fun revealMinute(minute: Float, viewportFraction: Float = .35f) {
            val x = minute * pixelsPerMinute
            val current = scroll.value
            if (x < current + marginPx || x > current + viewportPx - marginPx)
                scroll.scrollTo((x - viewportPx * viewportFraction).toInt().coerceAtLeast(0))
        }
        fun move(index: Int, time: Long, revealMinute: Float? = null, repeatDirection: Int = 0) {
            val row = rows.getOrNull(index) ?: return
            activeKey = row.key
            if (anchor != time) anchor = time
            if (cursor.reportedTime != time) {
                cursor.reportedTime = time
                onTimeAnchor(time)
            }
            cursor.moving = true
            moves.trySend(GuideMove(row.key, time, revealMinute, repeatDirection, ++cursor.sequence))
        }
        fun restoreTo(index: Int, time: Long) {
            val adjusted = time.coerceIn(start, end - 1)
            move(index, adjusted, (adjusted - start) / 60_000f)
        }
        LaunchedEffect(start, pixelsPerMinute) {
            for (move in moves) {
                val snapshot = latest
                val index = snapshot.rowIndices[move.key]
                if (index == null || move.sequence != cursor.sequence) {
                    if (move.sequence == cursor.sequence) cursor.moving = false
                    continue
                }
                move.revealMinute?.let {
                    val fraction = when (move.repeatDirection) {
                        -1 -> .82f
                        1 -> .14f
                        else -> .35f
                    }
                    revealMinute(it, fraction)
                }
                val schedule = snapshot.schedules[index]
                val slot = schedule.slots[schedule.indexAt(move.time)]
                val visible = list.layoutInfo.visibleItemsInfo
                if (visible.none { it.index == index && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }) {
                    val rowsVisible = (visible.count { it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset } - 1).coerceAtLeast(0)
                    val movingUp = index < (visible.firstOrNull()?.index ?: 0)
                    // A hold still advances one item per event. Moving the viewport ahead
                    // at its edge leaves room for the next repeats without re-laying out a row per key.
                    val alignAtTop = if (move.repeatDirection == 0) movingUp else !movingUp
                    list.scrollToItem(if (alignAtTop) index else (index - rowsVisible).coerceAtLeast(0))
                }
                val key = move.key to slot.start
                if (requesters[key] == null) androidx.compose.runtime.withFrameNanos { }
                if (move.sequence == cursor.sequence) {
                    // Lazy placement can detach a node when a newer listing replaces it.
                    try { requesters[key]?.requestFocus() }
                    catch (_: IllegalStateException) { app.opentv.core.StabilityDiagnostics.record("guide_focus_detached") }
                    cursor.moving = false
                }
            }
        }
        LaunchedEffect(rows.isNotEmpty(), focusEpoch, windowFocused) {
            if (target != null && windowFocused) {
                inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
                restoreTo(targetIndex, restoreTimeMillis ?: restoreProgrammeStart ?: nowMillis)
            }
        }
        val navigationBeforeUpdate = cursor.moving
        LaunchedEffect(rows) {
            val index = model.rowIndices[focusedBeforeUpdate?.first]
            if (!navigationBeforeUpdate && index != null && windowFocused) {
                val time = anchor.coerceIn(start, end - 1)
                val schedule = model.schedules[index]
                if (schedule.slots[schedule.indexAt(time)].start != focusedBeforeUpdate?.second || cursor.focused != focusedBeforeUpdate)
                    move(index, time)
            }
        }
        LaunchedEffect(start) {
            val adjusted = anchor.coerceIn(start, end - 1)
            if (adjusted != anchor) { anchor = adjusted; cursor.reportedTime = adjusted; onTimeAnchor(adjusted) }
            val index = latest.rowIndices[activeKey]
            if (focusedBeforeUpdate != null && index != null && windowFocused) restoreTo(index, adjusted)
            else revealMinute((adjusted - start) / 60_000f)
        }
        Column(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) false else {
                val index = model.rowIndices[activeKey] ?: targetIndex
                if (rows.getOrNull(index) == null) false else when (event.key) {
                    Key.DirectionUp -> {
                        browse.onMove()
                        if (index == 0) onExitUp() else move(index - 1, anchor,
                            repeatDirection = if (event.nativeKeyEvent.repeatCount > 0) -1 else 0)
                        true
                    }
                    Key.DirectionDown -> {
                        browse.onMove()
                        move(index + 1, anchor, repeatDirection = if (event.nativeKeyEvent.repeatCount > 0) 1 else 0)
                        true
                    }
                    Key.DirectionLeft, Key.DirectionRight -> {
                        browse.onMove()
                        val schedule = model.schedules[index]
                        val slotIndex = schedule.indexAt(anchor)
                        if (event.key == Key.DirectionLeft && slotIndex == 0) onExitLeftFromChannel()
                        else {
                            val direction = if (event.key == Key.DirectionLeft) -1 else 1
                            schedule.slots.getOrNull(slotIndex + direction)?.let {
                                move(index, it.start, it.startMinute,
                                    if (event.nativeKeyEvent.repeatCount > 0) direction else 0)
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
        }) {
            Row(Modifier.fillMaxWidth().height(31.dp).semantics { isTraversalGroup = true }.background(GuideStyle.timeline).border(.5.dp,GuideStyle.line),verticalAlignment=Alignment.CenterVertically) {
                Text(model.date,color=GuideStyle.channelText,fontSize=15.sp,modifier=Modifier.width(channelWidth).padding(start=38.dp))
                Box(Modifier.weight(1f).fillMaxHeight().clip(androidx.compose.ui.graphics.RectangleShape)) {
                    // Keep the full scroll extent, but avoid measuring and exposing 48
                    // offscreen labels to accessibility geometry traversal on every move.
                    val labels = labelViewport.value
                    val firstLabel = labels.first
                    val lastLabel = labels.last
                    Row(Modifier.fillMaxSize().horizontalScroll(scroll)) {
                        Spacer(Modifier.width((firstLabel * 30 * minuteWidth).dp))
                        for(i in firstLabel..lastLabel) {
                        Box(Modifier.width((30*minuteWidth).dp).fillMaxHeight().border(.5.dp,GuideStyle.line),contentAlignment=Alignment.CenterStart) {
                            Text(model.timeLabels[i],color=GuideStyle.channelText,fontSize=15.sp,modifier=Modifier.padding(start=14.dp).testTag("guide-time-$i"))
                        }
                        }
                        Spacer(Modifier.width(((47-lastLabel) * 30 * minuteWidth).dp))
                    }
                    Canvas(Modifier.fillMaxSize()) {
                        val x = (linePx - scroll.value).let { if (rtl) size.width - it else it }
                        if(x in 0f..size.width) drawPath(androidx.compose.ui.graphics.Path().apply {moveTo(x-3.dp.toPx(),size.height-5.dp.toPx());lineTo(x+3.dp.toPx(),size.height-5.dp.toPx());lineTo(x,size.height);close()},Color.White)
                    }
                }
            }
            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalRelocation) {
                Box(Modifier.fillMaxSize().scrollable(scroll, Orientation.Horizontal, reverseDirection = !rtl)) {
                    // Only this one container handles horizontal gestures. Each row places its
                    // viewport cells directly, without a nested ScrollNode or full-day spacers.
                    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalRelocation) {
                        LazyColumn(state = list) {
                            itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, _ -> "guide-row" }) { index, row ->
                                val schedule = model.schedules[index]
                                val label = model.labels[index]
                                val visible = remember(schedule, scroll, pixelsPerMinute, viewportPx) {
                                    derivedStateOf {
                                        val left = scroll.value / pixelsPerMinute
                                        schedule.visible(left - 12f, left + viewportPx / pixelsPerMinute + 12f)
                                    }
                                }
                                Row(Modifier.fillMaxWidth().height(rowHeight).semantics { isTraversalGroup = true }.testTag("guide-row-${row.primary.id}")) {
                                    // One accessibility node per channel identity instead of three. Accessibility
                                    // services (TCL launchers keep one enabled) re-sort every node on each frame.
                                    Row(Modifier.testTag("guide-channel-${row.primary.id}")
                                        .clearAndSetSemantics { text = AnnotatedString(label.name); contentDescription = label.number }
                                        .width(channelWidth).fillMaxHeight()
                                        .zenoMenuSurface(radius = 0.dp, channel = true).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(label.number, color = GuideStyle.channelText, fontSize = 14.sp, modifier = Modifier.width(40.dp), maxLines = 1)
                                        GuideChannelLogo(row.primary.logoUrl, 28.dp, pauseLogos)
                                        Spacer(Modifier.width(12.dp))
                                        Text(label.name, color = GuideStyle.channelText, fontSize = 14.sp, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        if (row.primary.favourite) Icon(Icons.Filled.Star, null, tint = GuideStyle.cyan, modifier = Modifier.padding(start = 3.dp).size(12.dp))
                                    }
                                    val range = visible.value
                                    val geometry = remember(schedule, range, pixelsPerMinute) {
                                        val lefts = IntArray(range.count())
                                        val widths = IntArray(lefts.size)
                                        range.forEachIndexed { n, i ->
                                            val slot = schedule.slots[i]
                                            lefts[n] = (slot.startMinute * pixelsPerMinute).roundToInt()
                                            widths[n] = ((slot.endMinute * pixelsPerMinute).roundToInt() - lefts[n]).coerceAtLeast(1)
                                        }
                                        lefts to widths
                                    }
                                    GuideStrip(scroll, geometry.first, geometry.second,
                                        Modifier.weight(1f).fillMaxHeight().clip(androidx.compose.ui.graphics.RectangleShape)) {
                                        for (i in range) {
                                            val slot = schedule.slots[i]
                                            androidx.compose.runtime.key(row.key, slot.start) {
                                                val leaf = remember(row.key, slot.start) { row.key to slot.start }
                                                val requester = remember { androidx.compose.ui.focus.FocusRequester() }
                                                androidx.compose.runtime.DisposableEffect(leaf) {
                                                    requesters[leaf] = requester
                                                    onDispose { requesters.remove(leaf) }
                                                }
                                                val isRestore by remember(restoreLeaf, leaf) { derivedStateOf { restoreLeaf.value == leaf } }
                                                val programme = slot.programme
                                                val tag = remember(row.primary.id, slot, i) {
                                                    programme?.let { "guide-program-${row.primary.id}-${it.startUtcMillis}" }
                                                        ?: if (i == 0) "guide-program-${row.primary.id}-gap" else "guide-program-${row.primary.id}-gap-${slot.start}"
                                                }
                                                val focusModifier = Modifier.testTag(tag).focusRequester(requester)
                                                    .then(if (isRestore) Modifier.focusRequester(restore) else Modifier)
                                                GuideProgrammeCell(programme?.title ?: "No guide information.", row.primary.qualityLabel,
                                                    programme == null, focusModifier, textMeasurer,
                                                    onFocus = { focused ->
                                                        if (focused) {
                                                            cursor.focused = leaf
                                                            if (!cursor.moving) activeKey = row.key
                                                            onFocusRow(row)
                                                            onFocusProgramme(row, programme)
                                                        } else if (cursor.focused == leaf) cursor.focused = null
                                                    }, onClick = { if (programme == null) onSelectRow(row) else onProgramme(row, programme) },
                                                    onLongClick = { held ->
                                                        if (programme == null) onLongSelectRow(row, held) else onLongProgramme(row, programme, held)
                                                    })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Canvas(Modifier.fillMaxSize()) {
                        val edge = if (rtl) 0f else size.width - viewportPx
                        val relative = linePx - scroll.value
                        val x = edge + if (rtl) viewportPx - relative else relative
                        if (relative in 0f..viewportPx) drawLine(GuideStyle.cyan.copy(alpha = .8f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    }
                }
            }
        }
    }
}

private data class GuideMove(val key: Any, val time: Long, val revealMinute: Float?, val repeatDirection: Int, val sequence: Long)
private class GuideFocusCursor {
    var focused: Pair<Any, Long>? = null
    var moving = false
    var sequence = 0L
    var reportedTime: Long? = null
}

@Composable
private fun GuideStrip(scroll: ScrollState, lefts: IntArray, widths: IntArray, modifier: Modifier,
    content: @Composable () -> Unit) {
    Layout(content, modifier) { children, constraints ->
        val height = constraints.maxHeight
        val items = children.mapIndexed { i, child -> child.measure(Constraints.fixed(widths[i], height)) }
        layout(constraints.maxWidth, height) {
            // Offset changes only placement. Children are remeasured when the slice changes.
            val offset = scroll.value
            items.forEachIndexed { i, item -> item.placeRelative(lefts[i] - offset, 0) }
        }
    }
}

/**
 * The live channels as a plain vertical list instead of the time-grid — one channel per row with
 * its logo, name, and now/next line. This is the "list mode instead of tiles" some users prefer on
 * a busy line-up. It keeps the exact same focus/key contract as [GuideGrid] so [HomeScreen] can
 * swap between the two with nothing else changing: focus follows the d-pad (updating the preview),
 * OK opens the channel menu, and LEFT from a row asks the host to reopen the category rail.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ChannelList(
    rows: List<ChannelsViewModel.Row>,
    selectedKey: Any?,
    onSelectRow: (ChannelsViewModel.Row) -> Unit,
    onFocusRow: (ChannelsViewModel.Row) -> Unit,
    onLongSelectRow: (ChannelsViewModel.Row, Boolean) -> Unit = { _, _ -> },
    onToggleFavourite: (ChannelsViewModel.Row) -> Unit = {},
    onExitLeftFromChannel: () -> Boolean = { false },
    restoreChannelId: Long? = null,
    programmeFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    focusEpoch: Int = 0,
    onExitUp: () -> Boolean = { false },
    modifier: Modifier = Modifier,
    presentation: GuidePresentation? = null,
) {
    val model = presentation ?: remember(rows) {
        val now = System.currentTimeMillis()
        guidePresentation(rows, now - now % 1_800_000L, now)
    }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val browse = rememberGuideBrowseGate()
    val pauseLogos = remember(browse, list) { derivedStateOf { browse.active || list.isScrollInProgress } }
    val internalRestore=remember { androidx.compose.ui.focus.FocusRequester() }
    val restore=programmeFocusRequester ?: internalRestore
    val inputMode=androidx.compose.ui.platform.LocalInputModeManager.current
    val windowFocused=androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused && LocalGuideVisible.current
    val targetIndex = model.channelIndices[restoreChannelId] ?: model.rowIndices[selectedKey] ?: 0
    val latest by androidx.compose.runtime.rememberUpdatedState(model)
    var selected by remember { mutableStateOf(rows.getOrNull(targetIndex)?.key) }
    val focus = remember { GuideFocusCursor() }
    val requests = remember { hashMapOf<Any, androidx.compose.ui.focus.FocusRequester>() }
    val moves = remember { kotlinx.coroutines.channels.Channel<Pair<Any, Long>>(kotlinx.coroutines.channels.Channel.CONFLATED) }
    fun move(index: Int) {
        val key = rows.getOrNull(index)?.key ?: return
        selected = key
        focus.moving = true
        moves.trySend(key to ++focus.sequence)
    }
    LaunchedEffect(rows.isNotEmpty(), focusEpoch, windowFocused) {
        if (rows.isNotEmpty() && windowFocused) {
            inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
            move(targetIndex)
        }
    }
    LaunchedEffect(rows) {
        if (windowFocused && selected !in model.rowIndices) move(targetIndex)
    }
    LaunchedEffect(list) {
        for ((key, sequence) in moves) {
            val index = latest.rowIndices[key]
            if (index != null && sequence == focus.sequence) {
                val info = list.layoutInfo
                if (info.visibleItemsInfo.none { it.index == index && it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset }) {
                    val last = (info.visibleItemsInfo.count { it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset } - 1).coerceAtLeast(0)
                    list.scrollToItem(if (index < list.firstVisibleItemIndex) index else (index - last).coerceAtLeast(0))
                }
                if (requests[key] == null) androidx.compose.runtime.withFrameNanos { }
                if (sequence == focus.sequence) {
                    try { requests[key]?.requestFocus() }
                    catch (_: IllegalStateException) { app.opentv.core.StabilityDiagnostics.record("guide_list_focus_detached") }
                }
            }
            if (sequence == focus.sequence) focus.moving = false
        }
    }
    LazyColumn(
        state = list,
        modifier = modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                Key.DirectionUp, Key.DirectionDown -> {
                    browse.onMove()
                    val index = model.rowIndices[selected] ?: targetIndex
                    if (focus.focused == null && !focus.moving) false // Favourite keeps native traversal.
                    else {
                        if (index == 0 && event.key == Key.DirectionUp) onExitUp()
                        else move(index + if (event.key == Key.DirectionUp) -1 else 1)
                        true
                    }
                }
                else -> false
            }
        },
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, _ -> "channel-list-row" }) { index, row ->
            val requester = remember { androidx.compose.ui.focus.FocusRequester() }
            androidx.compose.runtime.DisposableEffect(row.key) {
                requests[row.key] = requester
                onDispose { requests.remove(row.key) }
            }
            val isSelected = remember(row.key) { derivedStateOf { row.key == selected } }
            ChannelListRow(
                row = row, labels = model.labels[index], pauseLogos = pauseLogos, isSelected = isSelected,
                onSelect = { onSelectRow(row) }, onLongSelect = { onLongSelectRow(row, it) },
                onFocus = { focused ->
                    if (focused) {
                        focus.focused = row.key to 0L
                        if (!focus.moving) selected = row.key
                        onFocusRow(row)
                    } else if (focus.focused?.first == row.key) focus.focused = null
                },
                onToggleFavourite = { onToggleFavourite(row) }, onExitLeft = onExitLeftFromChannel,
                modifier = Modifier.testTag("guide-list-${row.primary.id}").focusRequester(requester)
                    .then(if (isSelected.value) Modifier.focusRequester(restore) else Modifier),
            )
        }
    }
}

@Composable
private fun ChannelListRow(
    row: ChannelsViewModel.Row,
    labels: GuideListLabels,
    pauseLogos: State<Boolean>,
    isSelected: State<Boolean>,
    onSelect: () -> Unit,
    onLongSelect: (Boolean) -> Unit,
    onFocus: (Boolean) -> Unit,
    onToggleFavourite: () -> Unit,
    onExitLeft: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val focused = remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val rowFocus=remember { androidx.compose.ui.focus.FocusRequester() }
    val favouriteFocus=remember { androidx.compose.ui.focus.FocusRequester() }
    Row(
        modifier.focusRequester(rowFocus).focusProperties {right=favouriteFocus}
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .drawWithCache {
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())
                val corner = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx())
                onDrawWithContent {
                    drawRoundRect(if (isSelected.value) colors.primaryContainer else colors.surface, cornerRadius = corner)
                    drawContent()
                    if (focused.value) drawRoundRect(colors.primary, cornerRadius = corner, style = stroke)
                }
            }
            // LEFT from a row reopens the collapsed rail, exactly like the grid's channel column.
            .onPreviewKeyEvent { e ->
                if (focused.value && e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) onExitLeft() else false
            }
            .onFocusChanged {
                focused.value = it.isFocused
                onFocus(it.isFocused)
            }
            .guideActivation(onSelect, onLongSelect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (labels.number.isNotEmpty()) {
            Text(
                labels.number,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.width(30.dp),
            )
        }
        GuideChannelLogo(row.primary.logoUrl, 40.dp, pauseLogos, Modifier.clip(RoundedCornerShape(4.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    labels.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (labels.qualityCount != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        labels.qualityCount,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = labels.now
                    ?: stringResource(R.string.guide_no_info),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (labels.now != null) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(labels.progress)
                            .height(3.dp)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
            labels.next?.let { next ->
                Spacer(Modifier.height(3.dp))
                Text(
                    next,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onToggleFavourite, modifier = Modifier.size(40.dp).focusRequester(favouriteFocus).focusProperties {left=rowFocus}.tvFocus()) {
            Icon(
                imageVector = if (row.primary.favourite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                contentDescription = if (row.primary.favourite) stringResource(R.string.common_remove_favourite)
                else stringResource(R.string.common_favourite),
                tint = if (row.primary.favourite) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
