/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.ui.channels


import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.border
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import app.opentv.R
import app.opentv.data.model.shownName
import app.opentv.data.artwork.artworkQuery
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.theme.zenoSurface
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Locale
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.withContext

@kotlin.OptIn(FlowPreview::class)
@OptIn(UnstableApi::class)
@Composable
internal fun SettledGuidePreview(selection: StateFlow<GuideHighlight>, categoryLabel: String, nowMillis: Long,
    onWatch: () -> Unit, playingChannel: app.opentv.data.model.Channel?, previewPlayer: ExoPlayer?, modifier: Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val graph = remember(context) { app.opentv.core.ServiceLocator.get(context) }
    val showPoster by graph.settings.showProgramPoster.collectAsState()
    val ready by produceState<Pair<GuideHighlight, GuidePreviewLabels>?>(null,
        selection, nowMillis, categoryLabel, playingChannel?.id) {
        selection.debounce(GUIDE_SETTLE_MS).collect { highlight ->
            value = withContext(Dispatchers.Default) {
                highlight to guidePreviewLabels(highlight, nowMillis, playingChannel?.id, categoryLabel)
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(selection, showPoster) {
        if (!showPoster) return@LaunchedEffect
        selection.collectLatest { highlight ->
            kotlinx.coroutines.delay(500)
            val programmes = highlight.row?.programmes.orEmpty()
            val index = programmes.indexOfFirst { it.startUtcMillis == highlight.programme?.startUtcMillis }
            for (i in index + 1..minOf(index + 2, programmes.lastIndex)) {
                graph.artworkRepository.resolve(programmes[i].artworkQuery())
            }
        }
    }
    GuidePreviewContent(ready?.first?.row, ready?.first?.programme,
        ready?.second ?: GuidePreviewLabels("", "", null, "", false), onWatch,
        previewPlayer, playingChannel, categoryLabel, modifier)
}

/** Native, controller-free live video and focused programme details, arranged like a cable guide. */
@OptIn(UnstableApi::class)
@Composable
fun GuidePreview(
    row: ChannelsViewModel.Row?,
    programme: app.opentv.data.model.Programme?,
    nowMillis: Long,
    onWatch: () -> Unit,
    previewPlayer: ExoPlayer?,
    playingChannel: app.opentv.data.model.Channel? = row?.primary,
    categoryLabel: String = "",
    modifier: Modifier = Modifier,
) {
    val labels = remember(row, programme, nowMillis, playingChannel?.id, categoryLabel) {
        guidePreviewLabels(GuideHighlight(row, programme), nowMillis, playingChannel?.id, categoryLabel)
    }
    GuidePreviewContent(row, programme, labels, onWatch, previewPlayer, playingChannel, categoryLabel, modifier)
}

@OptIn(UnstableApi::class)
@Composable
private fun GuidePreviewContent(row: ChannelsViewModel.Row?, programme: app.opentv.data.model.Programme?,
    labels: GuidePreviewLabels, onWatch: () -> Unit, previewPlayer: ExoPlayer?,
    playingChannel: app.opentv.data.model.Channel?, categoryLabel: String, modifier: Modifier) {
    val uiScale=app.opentv.ui.theme.LocalUiSize.current.scale
    val settings=app.opentv.core.ServiceLocator.get(androidx.compose.ui.platform.LocalContext.current).settings
    val orientation by settings.posterOrientation.collectAsState()
    val showPoster by settings.showProgramPoster.collectAsState()
    val horizontal=orientation==app.opentv.core.AppSettings.PosterOrientation.HORIZONTAL
    val videoStage=app.opentv.ui.player.LocalLiveVideoStage.current
    val posterHeight=(androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * .39f - 90.dp).coerceIn(64.dp,160.dp)
    val artworkWidth=if(horizontal) 160.dp else posterHeight*(2f/3f)
    val artworkHeight=if(horizontal) 90.dp else posterHeight
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        val compact = maxWidth < 700.dp
        val inset = if (compact) 12.dp else 25.dp
        Row(Modifier.fillMaxSize().padding(start = inset, end = inset, top = 32.dp, bottom = 14.dp)) {
            Box(
                Modifier.testTag("guide-preview-video").width(this@BoxWithConstraints.maxWidth * 0.287f * uiScale)
                    .aspectRatio(16f / 9f)
                    .onGloballyPositioned {videoStage?.previewBounds=it.boundsInRoot()}
                    .zenoSurface(focused = focused, radius = 1.dp)
                    .border(1.dp, if (focused) GuideStyle.cyan else GuideStyle.line)
                    .onFocusChanged { focused = it.isFocused }
                    .clickable(onClick = onWatch)
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                playingChannel?.let {
                    AsyncImage(it.logoUrl, contentDescription = null, modifier = Modifier.fillMaxSize(0.6f))
                }
                if (previewPlayer != null && videoStage==null) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                subtitleView?.visibility = android.view.View.GONE
                                isFocusable = false
                                isFocusableInTouchMode = false
                                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                player = previewPlayer
                                layoutParams = ViewGroup.LayoutParams(-1, -1)
                            }
                        },
                        update = { it.player = previewPlayer; it.useController = false; it.subtitleView?.visibility = android.view.View.GONE },
                        onRelease = { it.player = null },
                    )
                }
            }
            Spacer(Modifier.width(if (compact) 14.dp else 21.dp))
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.align(Alignment.TopEnd), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Canvas(Modifier.size(34.dp)) {
                        drawPath(app.opentv.ui.startup.zenoCrescentPath(size.width / 60f),
                            GuideStyle.logoBrush)
                    }
                    Text(" Zeno", color = GuideStyle.logoLettering, fontSize = 29.sp, fontWeight = FontWeight.Medium)
                    if (!compact) {
                        Spacer(Modifier.width(18.dp))
                        Box(Modifier.width(1.dp).height(40.dp).background(GuideStyle.muted))
                        Column(Modifier.padding(start = 18.dp)) {
                            Text(labels.clock, color = GuideStyle.muted, fontSize = 20.sp)
                            Text(labels.date,
                                color = GuideStyle.muted, fontSize = 15.sp)
                        }
                    }
                }
                Column(Modifier.fillMaxSize().padding(top = if (compact) 46.dp else 8.dp)) {
                    Text(stringResource(if (labels.nowPlaying) R.string.zeno_now_playing else R.string.zeno_programme_details), color = GuideStyle.cyan,
                        fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 1.5.sp)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp, end = if (compact) 0.dp else 200.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(programme?.title ?: row?.primary?.shownName ?: stringResource(R.string.nav_live_tv),
                            color = app.opentv.ui.theme.ThemeRuntime.palette.text, fontSize = if (compact) 22.sp else 29.sp,
                            lineHeight = if (compact) 27.sp else 36.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        row?.primary?.qualityLabel?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = GuideStyle.muted, fontSize = 12.sp,
                                modifier = Modifier.padding(start = 10.dp).border(1.dp, GuideStyle.muted,
                                    RoundedCornerShape(2.dp)).padding(horizontal = 3.dp))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        labels.slot ?: stringResource(R.string.guide_no_info_channel),
                        color = GuideStyle.muted, fontSize = if (compact) 14.sp else 18.sp, lineHeight = 22.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(labels.description, color = GuideStyle.muted,
                        fontSize = if (compact) 13.sp else 17.sp, lineHeight = if (compact) 18.sp else 22.sp,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(end = if(compact || !showPoster) 0.dp else artworkWidth + 14.dp))
                }
                if(programme!=null && !compact && showPoster) {
                    app.opentv.ui.artwork.ProgrammeArtwork(programme.artworkQuery(),programme.iconUrl,
                        Modifier.align(Alignment.BottomEnd).width(artworkWidth).height(artworkHeight).testTag("guide-programme-artwork"), landscape=horizontal)
                }
            }
        }
        Text(categoryLabel, color = GuideStyle.muted.copy(alpha = 0.7f),
            fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = inset, bottom = 2.dp),
            overflow = TextOverflow.Ellipsis)
    }
}

internal fun guideClock(millis: Long): String = Locale.getDefault().let {
    SimpleDateFormat("h:mma", it).formatGuideTime(millis, it)
}
