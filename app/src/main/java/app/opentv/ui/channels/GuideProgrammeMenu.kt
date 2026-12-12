package app.opentv.ui.channels

import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.opentv.R
import app.opentv.core.ServiceLocator
import app.opentv.data.model.*
import app.opentv.reminders.ReminderScheduler
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.theme.zenoMenuSurface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

/** Existing recording/reminder services, presented as one remote-operated contextual list. */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun GuideProgrammeMenu(
    row: ChannelsViewModel.Row, programme: Programme?, now: Long,
    activeRecordings: List<Recording>, sources: List<Source>, scope: CoroutineScope,
    openingOkHeld: Boolean, onDismiss: () -> Unit, onWatch: (Channel) -> Unit,
    onBackgroundRecording: () -> Unit,
    onCatchup: (String, String, String, String) -> Unit,
) {
    val context = LocalContext.current
    val graph = remember { ServiceLocator.get(context) }
    val channel = row.primary
    var chosen by remember(channel.id) { mutableStateOf(channel) }
    var variants by remember(channel.id) { mutableStateOf<List<Channel>>(emptyList()) }
    var reminder by remember(channel.id, programme?.startUtcMillis) { mutableStateOf<Reminder?>(null) }
    LaunchedEffect(channel.id, programme?.startUtcMillis) {
        variants = graph.catalogRepository.recordSourceOptions(channel)
        if (programme != null) reminder = graph.reminderRepository.forProgramme(channel.id, programme.startUtcMillis)
    }
    fun perform(message: String, recording: Boolean = false, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Toast.makeText(context, "This action could not complete. Check Settings and try again.", Toast.LENGTH_LONG).show()
            }
        }
        onDismiss()
        if (recording) onBackgroundRecording()
    }
    val live = programme == null || now in programme.startUtcMillis until programme.endUtcMillis
    val future = programme != null && programme.startUtcMillis > now
    val recording = activeRecordings.firstOrNull { it.channelId == channel.id }
    val seriesAvailable = programme != null && row.programmes.any {
        it.startUtcMillis > now && it.startUtcMillis != programme.startUtcMillis && it.title.equals(programme.title, true)
    }
    val actions = buildList<Pair<String, () -> Unit>> {
        if (live && recording != null) add(stringResource(R.string.rec_stop_recording) to {
            graph.recordingEngine.stop(recording.id); onDismiss()
        }) else if (live) add("Record Now" to {
            perform("Recording started.", true) { graph.recordingEngine.startChannel(chosen, programme) }
        }) else if (future) add("Record When It Starts" to {
            perform("Recording scheduled.", true) { graph.recordingEngine.scheduleProgramme(chosen, programme!!) }
        })
        add("Watch Channel" to { onDismiss(); onWatch(channel) })
        if (programme != null && programme.endUtcMillis <= now && channel.tvArchive) add("Watch From Start" to {
            scope.launch {
                val source = graph.sourceRepository.byId(channel.sourceId)
                if (source != null) {
                    val minutes = (programme.durationMillis / 60_000).toInt().coerceAtLeast(1)
                    onCatchup("catchup:${channel.id}:${programme.startUtcMillis}",
                        graph.xtreamApi.catchupUrl(source, channel.streamId, programme.startUtcMillis, minutes),
                        "${channel.shownName} — ${programme.title}", source.userAgent)
                }
            }
            onDismiss()
        })
        if (future && reminder == null) {
            add("Remind Me" to {
                perform("Reminder saved.") { setReminder(graph, context, channel, programme!!, false) }
            })
            add("Auto-Switch When It Starts" to {
                perform("Reminder saved.") { setReminder(graph, context, channel, programme!!, true) }
            })
        } else if (future && reminder != null) add("Cancel Reminder" to {
            perform("Reminder removed.") {
                ReminderScheduler.cancel(context, reminder!!.id)
                graph.reminderRepository.delete(reminder!!.id)
            }
        })
        if (seriesAvailable) add("Record Whole Series" to {
            perform("Series recording saved.", true) { graph.recordingEngine.recordSeries(chosen, programme!!, row.programmes) }
        })
        add(stringResource(R.string.common_cancel) to onDismiss)
    }
    var waitForRelease by remember { mutableStateOf(openingOkHeld) }
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        val inputMode = LocalInputModeManager.current
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(max = 450.dp)
            .clip(RoundedCornerShape(10.dp)).zenoMenuSurface(radius = 10.dp)
            .onPreviewKeyEvent {
                when {
                    it.key in listOf(Key.Back, Key.Escape) -> { if (it.type == KeyEventType.KeyUp) onDismiss(); true }
                    waitForRelease && it.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter) -> {
                        if (it.type == KeyEventType.KeyUp) waitForRelease = false
                        true
                    }
                    else -> false
                }
            }.verticalScroll(rememberScrollState()).padding(16.dp).testTag("guide-context-menu")) {
            Text(programme?.title ?: channel.shownName, style = MaterialTheme.typography.titleLarge, maxLines = 2)
            Text(if (programme == null) channel.shownName else {
                val format = SimpleDateFormat("h:mma", Locale.getDefault())
                "${channel.shownName} · ${format.format(Date(programme.startUtcMillis))}–${format.format(Date(programme.endUtcMillis))}"
            }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            actions.forEachIndexed { index, (label, action) ->
                var focused by remember(label) { mutableStateOf(false) }
                Text(label, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)
                        .focusProperties { canFocus = true }
                        .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { focused = it.isFocused }.zenoMenuSurface(focused)
                        .clickable(onClick = action).padding(horizontal = 14.dp, vertical = 10.dp))
            }
            val choices = if (variants.size > 1) variants else row.variants
            if (choices.size > 1) {
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.rec_record_from), style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    choices.forEach { item ->
                        QualityChip(if (variants.size > 1) sources.firstOrNull { it.id == item.sourceId }?.name.orEmpty()
                            else item.qualityLabel.ifBlank { "SD" }, chosen.id == item.id) { chosen = item }
                    }
                }
            }
        }
        LaunchedEffect(Unit) {
            inputMode.requestInputMode(InputMode.Keyboard)
            withFrameNanos { }
            first.requestFocus()
        }
    }
}
