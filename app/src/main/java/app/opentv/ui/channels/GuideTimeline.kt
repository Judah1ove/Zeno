package app.opentv.ui.channels

import app.opentv.data.model.Programme

/** Absolute time, independent of cell width, scroll position and programme duration. */
@androidx.compose.runtime.Immutable
internal data class GuideSlot(val start: Long, val end: Long, val programme: Programme?,
    val startMinute: Float, val endMinute: Float) {
    fun contains(time: Long) = time >= start && time < end
}

internal fun guideSlots(programmes: List<Programme>, from: Long, until: Long): List<GuideSlot> {
    val result = ArrayList<GuideSlot>()
    fun slot(start: Long, end: Long, programme: Programme?) =
        GuideSlot(start, end, programme, (start-from)/60_000f, (end-from)/60_000f)
    var cursor = from
    fun gaps(end: Long) {
        while (cursor < end) {
            val next = minOf(end, (cursor / 1_800_000L + 1) * 1_800_000L)
            result += slot(cursor, next, null)
            cursor = next
        }
    }
    for (programme in programmes.sortedBy { it.startUtcMillis }) {
        val start = maxOf(cursor, programme.startUtcMillis)
        val end = minOf(until, programme.endUtcMillis)
        if (end <= start) continue
        gaps(start)
        result += slot(start, end, programme)
        cursor = end
        if (cursor == until) break
    }
    gaps(until)
    return result
}
