package app.opentv

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.*
import app.opentv.data.db.OpenTvDatabase
import app.opentv.data.model.*
import app.opentv.data.remote.*
import app.opentv.data.repo.CatalogRepository
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
class ChannelImportProgressTest {
    private val context get()=ApplicationProvider.getApplicationContext<Application>()
    @Test fun processingUsesEveryEntryIncludingInvalidAndSkippedRecords() {
        val progress=ChannelLoadProgress.processing(2000,4000,1500)
        assertEquals(50,progress.percent);assertEquals(2000,progress.processedEntries);assertEquals(4000,progress.totalEntries)
        val parsed=app.opentv.data.parser.M3uParser.parse("""
            #EXTM3U
            #EXTINF:-1 tvg-id="a",Accepted
            https://fixture.invalid/a
            #EXTINF:-1 tvg-id="a",Duplicate
            https://fixture.invalid/a2
            https://fixture.invalid/unlabelled
            #EXTINF:-1,Missing URL
            #EXTINF:-1,Accepted B
            https://fixture.invalid/b
            #EXTINF:-1,Unfinished
        """.trimIndent(),1)
        assertEquals(2,parsed.channels.size);assertEquals(4,parsed.skippedEntries);assertEquals(6,parsed.entryCount)
    }
    @Test fun m3uAndXtreamUseActualCountsAndOnlyCompleteAfterSavedCatalogueIsCommitted()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,OpenTvDatabase::class.java).allowMainThreadQueries().build()
        var fail=false
        val n=803
        val m3u="#EXTM3U\n"+(1..n).joinToString("\n") {"#EXTINF:-1 tvg-id=\"c$it\",Channel $it\nhttps://stream.invalid/$it.ts"}
        val streams="["+(1..n).joinToString(",") {"""{"stream_id":$it,"name":"Channel $it","category_id":"fixture"}"""}+"]"
        val http=OkHttpClient.Builder().addInterceptor {chain ->
            val request=chain.request()
            val body=if(request.url.encodedPath.endsWith(".m3u")) m3u else when(request.url.queryParameter("action")) {
                null -> """{"user_info":{"auth":1,"status":"Active"}}"""
                "get_live_categories" -> """[{"category_id":"fixture","category_name":"Fixture"}]"""
                "get_live_streams" -> streams.dropLast(1) + ",{},null,{\"stream_id\":1,\"name\":\"Last record\"}]"
                else -> "[]"
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if(fail) 404 else 200).message("Fixture")
                .body(body.toResponseBody("text/plain".toMediaType())).build()
        }.build()
        val settings=AppSettings.get(context)
        val repo=CatalogRepository(db.sources(),db.channels(),db.categories(),db.movies(),db.series(),db.episodes(),db.positions(),XtreamApi(http),StalkerApi(http),http,settings,TmdbClient(http,settings))
        try {
            for(kind in listOf(SourceKind.M3U,SourceKind.XTREAM)) {
                val source=Source(id=if(kind==SourceKind.M3U) 1 else 2,name="Fixture",kind=kind,url=if(kind==SourceKind.M3U) "https://provider.invalid/list.m3u" else "https://provider.invalid",username="fixture",password="fixture")
                db.sources().insert(source)
                val updates=mutableListOf<ChannelLoadProgress>()
                var committedAtCompletion=0
                val result=repo.syncLive(source,1_800_000_000_000) { progress ->
                    updates+=progress
                    if(progress.percent==100) db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM channels WHERE sourceId=${source.id}").use {cursor->cursor.moveToFirst();committedAtCompletion=cursor.getInt(0)}
                }
                assertTrue(result is CatalogRepository.SyncResult.Success)
                assertTrue(updates.isNotEmpty());assertTrue(updates.all {(it.channelCount ?: 0) in 0..n})
                assertTrue(updates.zipWithNext().all {(it.first.channelCount ?: 0)<=(it.second.channelCount ?: 0)})
                if(kind==SourceKind.M3U) assertTrue(updates.any {it.percent==null && it.channelCount==250})
                assertEquals(100,updates.last().percent);assertEquals(n,updates.last().channelCount);assertEquals(if(kind==SourceKind.XTREAM) n+3 else n,updates.last().processedEntries);assertEquals(if(kind==SourceKind.XTREAM) n+3 else n,updates.last().totalEntries);assertEquals(n,committedAtCompletion)
                assertTrue(updates.dropLast(1).all {(it.percent ?: 0)<100})
                assertTrue(updates.zipWithNext().all {(it.first.percent ?: 0)<=(it.second.percent ?: 0)})
                fail=true;updates.clear()
                assertTrue(repo.syncLive(source,1_800_000_000_001,updates::add) is CatalogRepository.SyncResult.Failed)
                assertFalse(updates.any {it.percent==100})
                assertEquals(n,db.channels().allForMatching().count {it.sourceId==source.id})
                fail=false
            }
        } finally {db.close()}
    }
}
