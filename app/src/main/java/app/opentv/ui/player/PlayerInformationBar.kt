package app.opentv.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.opentv.R
import app.opentv.data.model.Channel
import app.opentv.data.model.Programme
import app.opentv.data.model.shownName
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val PlayerBlue get() = app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFF18BFFF))
internal val PlayerMuted get() = app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFFB9CAE5))
internal val PlayerNavy get() = Brush.linearGradient(listOf(app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xF5082D62)), app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xF201101F)), app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xF5042451)), app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xF2021021))))

internal fun Modifier.playerFrame() = drawBehind {
    val radius = CornerRadius(11.dp.toPx())
    listOf(10f to .04f, 6f to .08f, 3f to .19f).forEach { (width, alpha) ->
        drawRoundRect(PlayerBlue.copy(alpha = alpha), cornerRadius = radius, style = Stroke(width.dp.toPx()))
    }
}.clip(RoundedCornerShape(11.dp)).background(PlayerNavy).border(.8.dp, PlayerBlue, RoundedCornerShape(11.dp))

/** Reference coordinates are proportional to the video viewport, not to an external bitmap. */
@Composable
internal fun PlayerInformationBar(channel: Channel?, programme: Programme?, category: String?, nowMillis: Long, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.testTag("player-information-bar").playerFrame()) {
        val compact = maxWidth < 700.dp
        val side = if (compact) 12.dp else 30.dp
        Canvas(Modifier.fillMaxSize()) {
            val swoosh = Path().apply {
                moveTo(size.width * .65f, size.height)
                cubicTo(size.width * .73f, size.height * .45f, size.width * .73f, size.height * .24f, size.width * .79f, 0f)
                lineTo(size.width * .91f, 0f)
                cubicTo(size.width * .77f, size.height * .12f, size.width * .76f, size.height * .7f, size.width * .65f, size.height)
                close()
            }
            drawPath(swoosh, Brush.horizontalGradient(listOf(Color.Transparent, app.opentv.ui.theme.ThemeRuntime.adapt(Color(0x44004FCB)), Color.Transparent)))
            val edge = Path().apply {
                moveTo(size.width * .65f, size.height)
                cubicTo(size.width * .73f, size.height * .45f, size.width * .73f, size.height * .24f, size.width * .79f, 0f)
            }
            drawPath(edge, app.opentv.ui.theme.ThemeRuntime.adapt(Color(0x440078FF)), style = Stroke(6.dp.toPx()))
            drawPath(edge, app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFF087DFC)), style = Stroke(.8.dp.toPx()))
        }
        Row(Modifier.fillMaxSize().padding(start = side, end = if (compact) side else 18.dp, top = 17.dp, bottom = 17.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.fillMaxHeight().width(this@BoxWithConstraints.maxWidth * .195f), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(channel?.logoUrl, contentDescription = null, modifier = Modifier.size(if (compact) 34.dp else 50.dp))
                Spacer(Modifier.width(if (compact) 10.dp else 16.dp))
                Column(Modifier.weight(1f)) {
                    Text(channel?.shownName.orEmpty(), color = app.opentv.ui.theme.ThemeRuntime.palette.text, fontSize = if (compact) 17.sp else 21.sp,
                        lineHeight = 25.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    category?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(3.dp))
                        Text(it.uppercase(Locale.getDefault()), color = PlayerMuted, fontSize = 10.sp, lineHeight = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Box(Modifier.width(.6.dp).fillMaxHeight().background(PlayerMuted.copy(alpha = .6f)))
            Spacer(Modifier.width(if (compact) 14.dp else 26.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(programme?.title ?: stringResource(R.string.zeno_player_no_guide), color = app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFFE6EEFF)),
                    fontSize = if (compact) 18.sp else 22.sp, letterSpacing = 0.sp, lineHeight = 28.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    channel?.qualityLabel?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = PlayerMuted, fontSize = 11.sp, lineHeight = 14.sp,
                            modifier = Modifier.border(.8.dp, PlayerMuted, RoundedCornerShape(2.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
                        Text("  |  ", color = PlayerMuted, fontSize = 13.sp)
                    }
                    val detail = if (programme == null) category.orEmpty().uppercase(Locale.getDefault()) else
                        listOfNotNull("${playerClock(programme.startUtcMillis)} – ${playerClock(programme.endUtcMillis)}",
                            programme.category?.takeIf { it.isNotBlank() }).joinToString("   |   ")
                    Text(detail, color = PlayerMuted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayerZenoMark(Modifier.size(if (compact) 24.dp else 30.dp))
                Text(" Zeno", color = app.opentv.ui.theme.ThemeRuntime.palette.text, fontSize = if (compact) 23.sp else 29.sp, letterSpacing = 0.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium)
                if (!compact) {
                    Spacer(Modifier.width(16.dp))
                    Box(Modifier.width(.7.dp).height(39.dp).background(PlayerMuted))
                    Column(Modifier.padding(start = 18.dp)) {
                        Text(playerClock(nowMillis), color = app.opentv.ui.theme.ThemeRuntime.palette.text, fontSize = 22.sp, lineHeight = 25.sp)
                        Text(SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(Date(nowMillis)),
                            color = app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFFE0E9FF)), fontSize = 14.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlayerZenoMark(modifier: Modifier) {
    Canvas(modifier) {
        drawPath(app.opentv.ui.startup.zenoCrescentPath(size.width / 60f),
            app.opentv.ui.channels.GuideStyle.logoBrush)
    }
}

internal data class PlayerMenuAction(val label: String, val onClick: () -> Unit)

/** Only OPTIONS renders buttons; INFORMATION has no transport controls or hidden focus targets. */
@Composable
internal fun PlayerOverlayChrome(
    overlay: PlayerOverlayState,
    channel: Channel?, programme: Programme?, category: String?, nowMillis: Long,
    actions: List<PlayerMenuAction>, menuFocus: FocusRequester, focusIndex: Int = 0,
    onActionFocus: (Int) -> Unit, onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!overlay.visible) return
    BoxWithConstraints(modifier.fillMaxSize()) {
        val margin = maxWidth * .022f
        Column(Modifier.fillMaxWidth().padding(start = margin, end = margin, top = maxHeight * .041f)) {
            PlayerInformationBar(channel, programme, category, nowMillis,
                Modifier.fillMaxWidth().height((this@BoxWithConstraints.maxHeight * .172f).coerceIn(84.dp, 145.dp)))
            if (overlay.level == OverlayLevel.OPTIONS) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.testTag("player-options-menu").fillMaxWidth().playerFrame().horizontalScroll(rememberScrollState()).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    actions.forEachIndexed { index, action ->
                        var focused by remember { mutableStateOf(false) }
                        Box(Modifier.then(if (index == focusIndex) Modifier.focusRequester(menuFocus) else Modifier)
                            .onFocusChanged { focused = it.isFocused; if (it.isFocused) { onActionFocus(index); onInteraction() } }
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (focused) Brush.verticalGradient(listOf(app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFF009FEA)), app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFF004E9D)))) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
                            .border(1.dp, if (focused) PlayerBlue else Color.Transparent, RoundedCornerShape(6.dp))
                            .clickable(onClick = action.onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(action.label, color = app.opentv.ui.theme.ThemeRuntime.palette.text, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1)
                        }
                    }
                }
            }
        }

    }
}

internal fun playerClock(millis: Long) = SimpleDateFormat("h:mma", Locale.getDefault()).format(Date(millis))
    .lowercase(Locale.getDefault()).replace(Regex("(am|pm)$")) { it.value.take(1) }
