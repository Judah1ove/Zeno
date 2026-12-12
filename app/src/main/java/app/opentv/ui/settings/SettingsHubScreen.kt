package app.opentv.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.opentv.R
import app.opentv.ui.channels.GuideAmbient
import app.opentv.ui.channels.GuideStyle
import app.opentv.ui.channels.ZenoGuideTheme
import app.opentv.ui.channels.guideClock
import app.opentv.ui.theme.zenoMenuSurface
import app.opentv.ui.theme.ReadableSettingsTheme
import app.opentv.ui.theme.SettingsMetrics
import app.opentv.ui.theme.CompactSettingsTheme
import app.opentv.ui.player.PlayerZenoMark
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

enum class SettingsSection(val title: Int, val subtitle: Int, val icon: ImageVector) {
    PROVIDERS(R.string.settings_providers_title, R.string.settings_providers_subtitle, Icons.Filled.Dns),
    ADDONS(R.string.settings_addons_title, R.string.settings_addons_subtitle, Icons.Filled.Extension),
    GUIDE(R.string.settings_guide_title, R.string.settings_guide_subtitle, Icons.Filled.LiveTv),
    CHANNELS(R.string.common_channels, R.string.settings_channels_subtitle, Icons.Filled.GridView),
    WEB(R.string.settings_webmanager_title, R.string.settings_webmanager_subtitle, Icons.Filled.PhoneAndroid),
    DISPLAY(R.string.settings_display_title, R.string.settings_display_subtitle, Icons.Filled.Tune),
    RECORDING(R.string.settings_recording_title, R.string.settings_recording_subtitle, Icons.Filled.Storage),
    PARENTAL(R.string.settings_parental_title, R.string.settings_parental_subtitle, Icons.Filled.Lock),
    SYNC(R.string.settings_sync_title, R.string.settings_sync_subtitle, Icons.Filled.Sync),
    TMDB(R.string.settings_tmdb_title, R.string.settings_tmdb_description, Icons.Filled.Movie),
    ABOUT(R.string.settings_about_title, R.string.settings_about_subtitle, Icons.Filled.Info),
    PROFILES(R.string.zeno_profiles, R.string.zeno_profiles_description, Icons.Filled.Person),
}

// Keep legacy sections and their data intact, but remove their normal navigation targets.
internal val visibleSettingsSections = SettingsSection.entries.filterNot {
    it == SettingsSection.WEB || it == SettingsSection.PROFILES || it == SettingsSection.SYNC
}

/** Two real panes: category selection stays visible while existing controls remain usable. */
@Composable
fun SettingsHubScreen(onBack: () -> Unit, content: @Composable (SettingsSection, () -> Unit) -> Unit) = ReadableSettingsTheme {
    var selection by rememberSaveable { mutableStateOf(SettingsSection.GUIDE) }
    val selected = selection.takeIf { it in visibleSettingsSections } ?: SettingsSection.GUIDE
    var controlsFocused by remember { mutableStateOf(false) }
    var inControls by rememberSaveable { mutableStateOf(false) }
    var returningHome by remember { mutableStateOf(false) }
    val categoryList=androidx.compose.foundation.lazy.rememberLazyListState()
    val scope=rememberCoroutineScope()
    val categoryFocus = remember { FocusRequester() }
    val controlsFocus = remember { FocusRequester() }
    var enterControls by remember { mutableStateOf(false) }
    LaunchedEffect(selected, enterControls) {
        if (enterControls) { withFrameNanos { }; controlsFocus.requestFocus(); enterControls = false }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    fun focusCategory() {
        inControls=false
        returningHome=true
        scope.launch {
            categoryList.scrollToItem(visibleSettingsSections.indexOf(selected))
            withFrameNanos { }
            categoryFocus.requestFocus()
            returningHome=false
        }
    }

    LaunchedEffect(Unit) { withFrameNanos { }; categoryFocus.requestFocus() }
    Box(Modifier.fillMaxSize().background(GuideStyle.backdrop).testTag("zeno-settings")) {
        GuideAmbient(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().padding(horizontal = SettingsMetrics.inset, vertical = SettingsMetrics.gap)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).testTag("settings-header"), verticalAlignment = Alignment.CenterVertically) {
                PlayerZenoMark(Modifier.size(26.dp))
                Text(" Zeno", color = app.opentv.ui.theme.ThemeRuntime.palette.text, fontSize = 23.sp, fontWeight = FontWeight.Medium)
                Box(Modifier.padding(horizontal = 20.dp).width(1.dp).height(34.dp).background(GuideStyle.muted))
                Text(stringResource(R.string.nav_settings), color = GuideStyle.muted, fontSize = 18.sp)
                Spacer(Modifier.weight(1f))
                Column {
                    Text(guideClock(now), fontSize = 18.sp, lineHeight = 21.sp)
                    Text(SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(Date(now)), color = GuideStyle.muted,
                        fontSize = 12.sp, lineHeight = 15.sp, modifier = Modifier.testTag("settings-date"))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                LazyColumn(state=categoryList,modifier=Modifier.fillMaxWidth(SettingsMetrics.navigationFraction).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                    .zenoMenuSurface(radius = 10.dp).testTag("settings-categories")) {
                    items(visibleSettingsSections, key = { it.name }) { section ->
                        var focused by remember { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth().heightIn(min = SettingsMetrics.row)
                            .then(if (section == selected) Modifier.focusRequester(categoryFocus) else Modifier)
                            .zenoMenuSurface(focused = focused, selected = section == selected, radius = 4.dp)
                            .focusProperties { canFocus = true }
                            .onFocusChanged { focused = it.isFocused; if(it.isFocused) inControls=false }
                            .onPreviewKeyEvent {
                                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                                    selection = section; inControls=true; enterControls = true; true
                                } else false
                            }
                            .clickable { selection = section; inControls=true; enterControls=true }
                            .padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(stringResource(section.title), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp)).zenoMenuSurface(radius = 10.dp)
                    .focusRequester(controlsFocus).onFocusChanged { controlsFocused = it.hasFocus; if(it.hasFocus && !returningHome) inControls=true }.focusGroup()
                    .testTag("settings-controls")) {
                    CompactSettingsTheme { key(selected) { content(selected, ::focusCategory) } }
                }
            }
        }
    }
    // Registered after detail content, so every normal detail shares the same Back policy.
    BackHandler { if (inControls) focusCategory() else onBack() }
}

@Composable
internal fun HubTextButton(label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(label, color = app.opentv.ui.theme.ThemeRuntime.palette.text, style = MaterialTheme.typography.titleMedium, fontSize = 14.sp, lineHeight = 18.sp,
        modifier = Modifier.onFocusChanged { focused = it.isFocused }.clip(RoundedCornerShape(8.dp))
            .zenoMenuSurface(focused).focusProperties { canFocus = true }.clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp))
}
