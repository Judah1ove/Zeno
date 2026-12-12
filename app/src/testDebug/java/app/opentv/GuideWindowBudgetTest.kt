package app.opentv

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.opentv.data.db.OpenTvDatabase
import app.opentv.data.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
class GuideWindowBudgetTest {
    @Test fun scopedWindowKeepsManualOverridesAndExcludesUnrelatedSchedules()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(),OpenTvDatabase::class.java).allowMainThreadQueries().build()
        try {
            db.sources().insert(Source(id=1,name="Saved",kind=SourceKind.M3U,url="file:///saved"))
            db.epgFeeds().insert(EpgFeed(id=1,name="Cached",enabled=true))
            fun channel(id:Long,override:String?=null)=Channel(id=id,sourceId=1,streamId="$id",name="Station $id",number=id.toInt(),categoryId=null,logoUrl=null,epgChannelId="c$id",matchedEpgId="matched$id",epgOverrideId=override,streamUrl="file:///unused")
            db.channels().upsertAll(listOf(channel(1,"manual"),channel(2)))
            val start=1_800_000_000_000L
            val ids=listOf("manual","c1","matched1","c2","matched2")+(1..3000).map {"unrelated$it"}
            db.programmes().upsertAll(ids.flatMap { id -> (0..if(id.startsWith("unrelated")) 0 else 47).map { n -> Programme(feedId=1,epgChannelId=id,title="$id-$n",startUtcMillis=start+n*1_800_000L,endUtcMillis=start+(n+1)*1_800_000L) } })
            val scoped=db.programmes().observeGuideWindow(start,start+3*3_600_000L).first()
            assertEquals(setOf("manual","c2","matched2"),scoped.map {it.epgChannelId}.toSet())
            assertEquals(18,scoped.size)
            assertEquals(6,db.programmes().observeGuideWindow(start+20*3_600_000L,start+21*3_600_000L).first().size)
            assertTrue(scoped.all {it.startUtcMillis<start+3*3_600_000L})
        } finally {db.close()}
    }
}

