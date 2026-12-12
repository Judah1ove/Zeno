package app.opentv

import app.opentv.data.model.*
import app.opentv.data.repo.mergeEpgSchedules
import org.junit.Test
import org.junit.Assert.*

class EpgScheduleMergeTest {
    private val feeds=listOf(EpgFeed(id=1,name="Primary",priority=10),EpgFeed(id=2,name="Fallback",priority=100))
    private fun show(feed:Long,title:String,from:Long,to:Long,id:Long=0)=Programme(id=id,feedId=feed,epgChannelId="station",title=title,startUtcMillis=from,endUtcMillis=to)
    @Test fun `partial overlap fills both uncovered tails without duplicate cells`() {
        val merged=mergeEpgSchedules(listOf(show(2,"Fallback",0,100),show(1,"Primary",20,80)),feeds)
        assertEquals(listOf(0L to 20L,20L to 80L,80L to 100L),merged.map {it.startUtcMillis to it.endUtcMillis})
        assertEquals(listOf("Fallback","Primary","Fallback"),merged.map {it.title})
    }
    @Test fun `newer replacement within a feed wins shifted overlaps`() {
        val merged=mergeEpgSchedules(listOf(show(1,"Old",0,60,1),show(1,"New",0,90,2)),feeds)
        assertEquals(listOf("New"),merged.map {it.title})
    }
}
