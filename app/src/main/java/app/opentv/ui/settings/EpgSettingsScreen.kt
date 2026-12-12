/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.ui.settings

import app.opentv.ui.theme.tvFocus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material3.Icon
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import app.opentv.ui.theme.zenoMenuSurface
import app.opentv.ui.channels.GuideStyle
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.clickable
import app.opentv.data.model.Channel
import app.opentv.data.model.EpgChannelAlias
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import app.opentv.ui.components.TvOutlinedTextField as OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.opentv.ui.theme.SettingsMetrics
import androidx.lifecycle.viewmodel.compose.viewModel
import app.opentv.R
import app.opentv.data.model.EpgFeed
import app.opentv.ui.EpgViewModel

/**
 * Guide settings: where guide data comes from.
 *
 * Three kinds of feed share the list — the provider's own guide, the curated free sources
 * shipped with the app (off by default; enabling one is one click), and any XMLTV URL the
 * user adds. Every enabled feed merges into a single guide, and each row shows its last
 * sync outcome, because "the guide silently didn't update" is the failure this whole app
 * exists to avoid.
 */
@Composable
fun EpgSettingsScreen(
    onBack: () -> Unit,
    viewModel: EpgViewModel = viewModel(),
    embedded: Boolean = false,
) {
    val ui by viewModel.ui.collectAsState()
    var showAdd by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<EpgFeed?>(null) }
    var manual by remember { mutableStateOf(false) }
    var updateFocused by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = !embedded && showAdd && editing == null && !manual) { showAdd = false }

    Column(
        Modifier
            .fillMaxSize()
            .background(GuideStyle.backdrop)
            .padding(horizontal = SettingsMetrics.inset, vertical = SettingsMetrics.gap),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)).zenoMenuSurface(), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.LiveTv, null, tint = GuideStyle.cyan, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_guide_title), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.settings_guide_subtitle), color = GuideStyle.muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).zenoMenuSurface().padding(SettingsMetrics.gap)) {
            Text("${ui.total} scanned · ${ui.matched ?: 0} matched · ${(ui.total - (ui.matched ?: 0)).coerceAtLeast(0)} unmatched",
                color = GuideStyle.cyan, style = MaterialTheme.typography.bodyMedium)
            val last = ui.feeds.maxOfOrNull { it.lastSyncMillis } ?: 0L
            Text(if (last == 0L) stringResource(R.string.zeno_not_updated) else
                "Last success: " + java.text.SimpleDateFormat("EEE MMM d · h:mma", java.util.Locale.getDefault()).format(java.util.Date(last)),
                color = GuideStyle.muted, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { viewModel.refresh() }, enabled = !ui.syncing,
                    modifier = (Modifier.testTag("update-guide-now")).tvFocus()) {
                    Text(if (ui.syncing) stringResource(R.string.epg_updating) else stringResource(R.string.zeno_smart_epg_sync))
                }
                TextButton(onClick = { manual = true }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.zeno_manual_matching)) }
            }
        }
        Text("EPG Sources: ${ui.feeds.count { it.enabled }}/3 Enabled", color = GuideStyle.cyan, modifier = Modifier.testTag("epg-enabled-count"))
        ui.notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        ui.statusLine?.let { line ->
            Spacer(Modifier.height(8.dp))
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = GuideStyle.muted,
                modifier = Modifier.testTag("guide-sync-result"),
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "Enable the guides for your channels. Failed sources keep their saved listings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 720.dp),
        )
        Spacer(Modifier.height(SettingsMetrics.gap))

        LazyColumn(Modifier.weight(1f).testTag("epg-source-list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ui.feeds, key = { it.id }) { feed ->
                FeedRow(
                    feed = feed,
                    onToggle = { enabled -> viewModel.setEnabled(feed, enabled) },
                    onRemove = { viewModel.remove(feed) },
                    onRetry = { viewModel.refresh(feed.id) },
                    onEdit = { editing = feed },
                    busy = false, updating = ui.syncing,
                    onPriority = { delta -> viewModel.changePriority(feed,delta) },
                )
            }

            item {
                Spacer(Modifier.height(8.dp))
                if (!showAdd) {
                    OutlinedButton(onClick = { showAdd = true }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.epg_add_own)) }
                } else {
                    Card {
                        Column(Modifier.padding(SettingsMetrics.gap)) {
                            OutlinedTextField(
                                value = newName,
                                onValueChange = { newName = it },
                                label = { Text(stringResource(R.string.epg_name_optional)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = newUrl,
                                onValueChange = { newUrl = it },
                                label = { Text(stringResource(R.string.epg_xmltv_url)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (viewModel.addCustom(newName, newUrl)) {
                                            newName = ""; newUrl = ""; showAdd = false
                                        }
                                    },
                                    enabled = newUrl.isNotBlank(),
                                 modifier = Modifier.tvFocus()) { Text(stringResource(R.string.epg_add_guide)) }
                                TextButton(onClick = { showAdd = false }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.common_cancel)) }
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { feed ->
        var url by remember(feed.id) { mutableStateOf(feed.url.orEmpty()) }
        var loaded by remember(feed.id) { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(feed.id) { url = viewModel.feedUrl(feed).orEmpty(); loaded = true }
        // Explicit bounds avoid intrinsic-measure/focus feedback in a TV dialog window.
        Dialog(onDismissRequest = { editing = null }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
            androidx.compose.material3.Surface(modifier=Modifier.widthIn(max=560.dp).fillMaxWidth(),
                shape=MaterialTheme.shapes.extraLarge,tonalElevation=6.dp) {
                Column(Modifier.padding(24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    Text("Replace Guide URL",style=MaterialTheme.typography.headlineSmall)
                    OutlinedTextField(url, { url = it }, modifier=Modifier.fillMaxWidth(),label = { Text(stringResource(R.string.epg_xmltv_url)) }, singleLine = true, enabled = loaded)
                    Text("Use the XMLTV URL from your provider or an authorized guide publisher.", style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                        TextButton(onClick = { editing = null }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.common_cancel)) }
                        TextButton(onClick = { if (viewModel.replaceFeedUrl(feed, url)) editing = null }, enabled = loaded && url.isNotBlank(), modifier = Modifier.tvFocus()) { Text(if(ui.syncing) "Save" else "Save & Retry") }
                    }
                }
            }
        }
    }
    if (manual) ManualEpgDialog(viewModel) { manual = false }
}

@Composable
private fun FeedRow(
    feed: EpgFeed,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit,
    onRetry: () -> Unit,
    onEdit: () -> Unit,
    busy: Boolean,
    updating: Boolean = false,
    onPriority:(Int)->Unit={},
) {
    Card(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).zenoMenuSurface(),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent)) {
        Column(Modifier.padding(SettingsMetrics.smallGap)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsMetrics.gap, vertical = SettingsMetrics.smallGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).tvFocus().clickable(enabled = !busy) { onToggle(!feed.enabled) }) {
                Text(feed.name, style = MaterialTheme.typography.titleMedium)
                // The last sync outcome, verbatim — success counts or the actual error.
                // A guide that fails must say so where the user can see it.
                if (feed.lastResult.isNotEmpty()) {
                    Text(
                        feed.lastResult,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // User-added feeds can be removed; provider and built-in ones only toggled.
            if (!feed.builtIn && feed.providerSourceId == null) {
                TextButton(onClick = onRemove, enabled = !busy, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.common_remove)) }
                Spacer(Modifier.width(4.dp))
            }
            TextButton(onClick = onRetry, enabled = feed.enabled && !updating, modifier = Modifier.tvFocus()) { Text("Retry") }
            TextButton(onClick = onEdit, enabled = !busy, modifier = Modifier.tvFocus()) { Text("URL") }
            Switch(checked = feed.enabled, onCheckedChange = onToggle, enabled = !busy, modifier = Modifier.tvFocus())
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=SettingsMetrics.gap),verticalAlignment=Alignment.CenterVertically) {
            Text("Priority ${feed.priority}",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
            TextButton(onClick={onPriority(-10)},enabled=!busy && feed.priority>0,modifier=Modifier.tvFocus()){Text("Raise Priority")}
            TextButton(onClick={onPriority(10)},enabled=!busy && feed.priority<1000,modifier=Modifier.tvFocus()){Text("Lower Priority")}
        }
        }
    }
}

@Composable
private fun ManualEpgDialog(vm: EpgViewModel, onDismiss: () -> Unit) {
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var channel by remember { mutableStateOf<Channel?>(null) }
    var query by remember { mutableStateOf("") }
    val channels by androidx.compose.runtime.produceState(emptyList<Channel>(), query, channel) {
        if (channel == null) value = vm.matchingChannels(query)
    }
    val guides by androidx.compose.runtime.produceState(emptyList<EpgChannelAlias>(), query, channel) {
        if (channel != null) value = vm.matchingGuides(query)
    }
    Dialog(onDismissRequest = { if (channel != null) { channel = null; query = "" } else onDismiss() }) {
        androidx.compose.runtime.LaunchedEffect(channel?.id) {
            androidx.compose.runtime.withFrameNanos { }; searchFocus.requestFocus()
        }
        Column(Modifier.widthIn(max = 660.dp).fillMaxWidth().height(380.dp).clip(RoundedCornerShape(8.dp))
            .background(GuideStyle.panel).padding(SettingsMetrics.inset)) {
            Text(channel?.displayName ?: "Choose IPTV Channel", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(query, { query = it }, label = { Text(if (channel == null) "Find Channel" else "Find Guide Name or ID") }, singleLine = true, modifier = Modifier.fillMaxWidth().then(Modifier.focusRequester(searchFocus)))
            if (channel != null) TextButton(onClick = { vm.assignGuide(channel!!.id, null); onDismiss() }, modifier = Modifier.tvFocus()) { Text("Use Automatic Matching") }
            LazyColumn(Modifier.weight(1f)) {
                if (channel == null) items(channels, key = { it.id }) { item ->
                    Text(item.displayName, modifier = Modifier.fillMaxWidth().tvFocus().clickable { channel = item; query = item.displayName }.padding(10.dp))
                } else items(guides, key = { it.epgId }) { guide ->
                    Column(Modifier.fillMaxWidth().tvFocus().clickable { vm.assignGuide(channel!!.id, guide.epgId); onDismiss() }.padding(10.dp)) {
                        Text(guide.displayName)
                        Text(guide.epgId, color = GuideStyle.muted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if ((channel == null && channels.isEmpty()) || (channel != null && guides.isEmpty())) item {
                    Text("No results. Try a shorter name or enable the appropriate guide source.", color = GuideStyle.muted, modifier = Modifier.padding(10.dp))
                }
            }
            TextButton(onClick = { if (channel != null) { channel = null; query = "" } else onDismiss() }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.common_back)) }
        }
    }
}
