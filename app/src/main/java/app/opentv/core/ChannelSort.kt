package app.opentv.core

import app.opentv.ui.ChannelsViewModel
import app.opentv.data.model.shownName
import java.util.Locale

enum class ChannelSort(val label: String) {
    PLAYLIST("Playlist Order"), AZ("A–Z"), ZA("Z–A"), NUMBER("Channel Number"),
    RECENT("Recently Watched"), FREQUENT("Most Watched")
}

/** Presentation only. Provider order, channel numbers and favourites are never written. */
internal fun sortGuideRows(rows: List<ChannelsViewModel.Row>, sort: ChannelSort,
    stats: Map<Long, AppSettings.ViewingStat>): List<ChannelsViewModel.Row> {
    if(sort==ChannelSort.PLAYLIST) return rows
    fun recent(row: ChannelsViewModel.Row)=row.variants.maxOfOrNull { stats[it.id]?.last ?: 0 } ?: 0
    fun count(row: ChannelsViewModel.Row)=row.variants.sumOf { stats[it.id]?.count ?: 0 }
    val comparator=when(sort) {
        ChannelSort.AZ -> compareBy<ChannelsViewModel.Row> { it.primary.shownName.lowercase(Locale.ROOT) }
        ChannelSort.ZA -> compareByDescending { it: ChannelsViewModel.Row -> it.primary.shownName.lowercase(Locale.ROOT) }
        ChannelSort.NUMBER -> compareBy { it: ChannelsViewModel.Row -> it.primary.number ?: Int.MAX_VALUE }
        ChannelSort.RECENT -> compareByDescending(::recent)
        ChannelSort.FREQUENT -> compareByDescending(::count).thenByDescending(::recent)
        ChannelSort.PLAYLIST -> return rows
    }
    // Stable sorting retains provider order for ties, including an empty viewing history.
    return rows.sortedWith(comparator)
}
