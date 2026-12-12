package app.opentv.ui.channels

import androidx.compose.runtime.Immutable
import app.opentv.data.model.Programme
import app.opentv.data.model.shownName
import app.opentv.ui.ChannelsViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

private const val DAY = 86_400_000L
private const val HALF_HOUR = 1_800_000L

/** A fixed-size list whose items are computed on first access and then kept. */
internal class LazyRows<T : Any>(override val size: Int, private val compute: (Int) -> T) : AbstractList<T>() {
    private val items = arrayOfNulls<Any>(size)
    @Suppress("UNCHECKED_CAST")
    override fun get(index: Int): T {
        (items[index] as T?)?.let { return it }
        return compute(index).also { items[index] = it }
    }
}

@Immutable
internal class GuideSchedule(val slots: List<GuideSlot>) {
    fun indexAt(time: Long): Int = slots.firstEndingAfter(time).coerceAtMost(slots.lastIndex)

    fun visible(startMinute: Float, endMinute: Float): IntRange {
        val first = lowerBound { it.endMinute > startMinute }.coerceAtMost(slots.lastIndex)
        val last = lowerBound { it.startMinute >= endMinute } - 1
        return first..last.coerceAtLeast(first)
    }

    private fun List<GuideSlot>.firstEndingAfter(time: Long) = lowerBound { it.end > time }

    private inline fun lowerBound(predicate: (GuideSlot) -> Boolean): Int {
        var lo = 0
        var hi = slots.size
        while (lo < hi) {
            val middle = (lo + hi) ushr 1
            if (predicate(slots[middle])) hi = middle else lo = middle + 1
        }
        return lo
    }
}

@Immutable
internal data class GuideListLabels(
    val number: String,
    val name: String,
    val now: String?,
    val next: String?,
    val qualityCount: String?,
    val progress: Float,
)

@Immutable
internal class GuidePresentation(
    val rows: List<ChannelsViewModel.Row>,
    val start: Long,
    val end: Long,
    val now: Long,
    val date: String,
    val timeLabels: List<String>,
    val currentMinute: Float,
    val schedules: List<GuideSchedule>,
    val labels: List<GuideListLabels>,
    val rowIndices: Map<Any, Int>,
    val channelIndices: Map<Long, Int>,
)

/** Use only from the worker flow (or when explicitly building a standalone test fixture). */
internal fun guidePresentation(
    rows: List<ChannelsViewModel.Row>, start: Long, now: Long, previous: GuidePresentation? = null,
    nextLabel: (String, String) -> String = { time, title -> "Next: $time  $title" },
    qualityLabel: (Int) -> String = { "$it qualities" },
    checkCancelled: () -> Unit = {},
): GuidePresentation {
    val locale = Locale.getDefault()
    val clock = SimpleDateFormat("h:mma", locale)
    val listClock = SimpleDateFormat("HH:mm", locale)
    val end = start + DAY
    val sameWindow = previous?.takeIf { it.start == start }
    val sameRows = sameWindow?.takeIf { it.rows === rows }
    val empty = GuideSchedule(guideSlots(emptyList(), start, end))
    // Big providers have 20k+ channels. Building every row's day of slots and labels up front
    // held tens of MB per snapshot (two snapshots live during a rebuild) and pushed 192 MB TV
    // heaps into OutOfMemoryError. Rows are now built when first shown and then kept.
    // The lambdas must not capture [previous]: each snapshot would then pin the one before it.
    val schedules = sameRows?.schedules ?: LazyRows(rows.size) { i ->
        val row = rows[i]
        if (row.programmes.isEmpty()) empty else GuideSchedule(guideSlots(row.programmes, start, end))
    }
    val labels = LazyRows(rows.size) { i ->
        val row = rows[i]
        val current = row.now?.takeIf { it.isLiveAt(now) } ?: row.programmes.firstOrNull { it.isLiveAt(now) }
        val next = row.next?.takeIf { it.startUtcMillis > now } ?: row.programmes.firstOrNull { it.startUtcMillis > now }
        GuideListLabels(row.primary.number?.toString().orEmpty(), row.primary.shownName,
            current?.let { "${listClock.format(Date(it.startUtcMillis))}  ${it.title}" },
            next?.let { nextLabel(listClock.format(Date(it.startUtcMillis)), it.title) },
            if (row.variants.size > 1) qualityLabel(row.variants.size) else null,
            current?.progressAt(now) ?: 0f)
    }
    checkCancelled()
    return GuidePresentation(rows, start, end, now,
        sameWindow?.date ?: SimpleDateFormat("EEE MM/dd", locale).format(Date(start)),
        sameWindow?.timeLabels ?: List(48) { clock.formatGuideTime(start + it * HALF_HOUR, locale) },
        (now - start) / 60_000f, schedules, labels,
        sameRows?.rowIndices ?: buildMap { rows.forEachIndexed { i, row -> put(row.key, i) } },
        sameRows?.channelIndices ?: buildMap {
            rows.forEachIndexed { i, row ->
                put(row.primary.id, i)
                row.variants.forEach { put(it.id, i) }
            }
        })
}

internal suspend fun prepareGuidePresentation(rows: List<ChannelsViewModel.Row>, start: Long, now: Long,
    previous: GuidePresentation?, resources: android.content.res.Resources) : GuidePresentation {
    val ctx = coroutineContext
    return guidePresentation(rows, start, now, previous,
        nextLabel = { time, title -> resources.getString(app.opentv.R.string.guide_next_prefix, time, title) },
        qualityLabel = { resources.getString(app.opentv.R.string.guide_qualities_count, it) }) { ctx.ensureActive() }
}

private val meridiem = Regex("(am|pm)$")
internal fun SimpleDateFormat.formatGuideTime(millis: Long, locale: Locale): String =
    format(Date(millis)).lowercase(locale).replace(meridiem) { it.value.take(1) }

@Immutable
internal data class GuideHighlight(val row: ChannelsViewModel.Row?, val programme: Programme?)

@Immutable
internal data class GuidePreviewLabels(val clock: String, val date: String, val slot: String?,
    val description: String, val nowPlaying: Boolean)

internal fun guidePreviewLabels(highlight: GuideHighlight, now: Long, channelId: Long?, category: String): GuidePreviewLabels {
    val locale = Locale.getDefault()
    val clock = SimpleDateFormat("h:mma", locale)
    val programme = highlight.programme
    val row = highlight.row
    return GuidePreviewLabels(clock.formatGuideTime(now, locale),
        SimpleDateFormat("EEE MMM d", locale).format(Date(now)),
        programme?.let {
            val times = "${clock.formatGuideTime(it.startUtcMillis, locale)} – ${clock.formatGuideTime(it.endUtcMillis, locale)}"
            it.category?.takeIf(String::isNotBlank)?.let { category -> "$times   |   $category" } ?: times
        }, programme?.description?.takeIf(String::isNotBlank)
            ?: row?.primary?.shownName?.let { if (category.isNotBlank() && it != category) "$it  ·  $category" else it }.orEmpty(),
        programme?.isLiveAt(now) != false && row?.variants?.any { it.id == channelId } == true)
}
