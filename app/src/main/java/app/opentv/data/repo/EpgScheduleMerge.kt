package app.opentv.data.repo

import app.opentv.data.model.EpgFeed
import app.opentv.data.model.Programme
import java.util.TreeMap

/** Prefer an authoritative source while filling uncovered intervals from other feeds. */
internal fun mergeEpgSchedules(programmes:List<Programme>,feeds:List<EpgFeed>):List<Programme> {
    val priorities=feeds.associate {it.id to it.priority}
    return programmes.groupBy {it.epgChannelId}.values.flatMap { channel ->
        val accepted=TreeMap<Long,Programme>()
        for(programme in channel.sortedWith(compareBy<Programme>{priorities[it.feedId] ?: 100}.thenBy {it.feedId}.thenByDescending {it.id})) {
            if(programme.endUtcMillis<=programme.startUtcMillis) continue
            var fragments=listOf(programme.startUtcMillis to programme.endUtcMillis)
            var entry=accepted.floorEntry(programme.startUtcMillis)?.takeIf {it.value.endUtcMillis>programme.startUtcMillis}
                ?: accepted.ceilingEntry(programme.startUtcMillis)
            while(entry!=null && entry.key<programme.endUtcMillis && fragments.isNotEmpty()) {
                val blocked=entry.value
                fragments=fragments.flatMap {(start,end)->
                    if(blocked.startUtcMillis>=end || blocked.endUtcMillis<=start) listOf(start to end)
                    else listOfNotNull((start to minOf(end,blocked.startUtcMillis)).takeIf {it.second>it.first},
                        (maxOf(start,blocked.endUtcMillis) to end).takeIf {it.second>it.first})
                }
                entry=accepted.higherEntry(entry.key)
            }
            for((start,end) in fragments) accepted[start]=programme.copy(startUtcMillis=start,endUtcMillis=end)
        }
        accepted.values.toList()
    }
}
