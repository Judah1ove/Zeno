package app.opentv

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.opentv.data.db.OpenTvDatabase
import app.opentv.data.model.*
import app.opentv.data.remote.XtreamApi
import app.opentv.data.repo.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
class EpgStabilizationTest {
    private lateinit var db:OpenTvDatabase
    private val now=System.currentTimeMillis()
    @Before fun setup(){db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),OpenTvDatabase::class.java).allowMainThreadQueries().build()}
    @After fun close(){db.close()}
    private fun repo(client:OkHttpClient)=EpgRepository(db.programmes(),db.epgFeeds(),db.epgAliases(),db.channels(),db.sources(),XtreamApi(client),client)
    private fun stamp(t:Long)=SimpleDateFormat("yyyyMMddHHmmss Z",Locale.US).apply {timeZone=TimeZone.getTimeZone("UTC")}.format(Date(t))
    private fun xml(id:String="cnn.us")="""<tv><channel id="$id"><display-name>CNN</display-name></channel><programme channel="$id" start="${stamp(now-60000)}" stop="${stamp(now+3600000)}"><title>Realistic fixture</title></programme></tv>"""
    @Test fun `concurrent source enabling is capped at three and upgrade preserves saved data`()=runBlocking {
        val repository=repo(OkHttpClient())
        val ids=(1..6).map {db.epgFeeds().insert(EpgFeed(name="Fixture $it",url="https://fixture.invalid/$it",enabled=false))}
        ids.map {async(Dispatchers.IO){repository.setFeedEnabled(it,true)}}.awaitAll()
        assertEquals(3,db.epgFeeds().enabled().size)
        val disabled=ids.first {id->db.epgFeeds().enabled().none {it.id==id}}
        assertFalse(repository.setFeedEnabled(disabled,true))
        for(id in ids) {
            db.epgFeeds().setEnabled(id,true) // Simulate a pre-limit installation.
            db.programmes().upsertAll(listOf(Programme(feedId=id,epgChannelId="fixture",title="Saved",startUtcMillis=now,endUtcMillis=now+3600000)))
        }
        repository.ensureFeeds()
        assertEquals(3,db.epgFeeds().enabled().size)
        for(id in ids) {assertNotNull(db.epgFeeds().byId(id));assertEquals(1,db.programmes().countForFeed(id))}
        assertTrue(db.epgFeeds().all().any {!it.enabled && it.lastResult.contains("three-source limit")})
        assertFalse(repository.addCustomFeed("Seventh","https://fixture.invalid/7"))
        assertNotNull(db.epgFeeds().byUrl("https://fixture.invalid/7"))
    }
    @Test fun `source management stays responsive during download and edited source rejects stale data`()=runBlocking {
        val started=java.util.concurrent.CountDownLatch(1);val release=java.util.concurrent.CountDownLatch(1)
        val http=OkHttpClient.Builder().addInterceptor {chain->
            started.countDown();check(release.await(10,java.util.concurrent.TimeUnit.SECONDS))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Fixture").body(xml().toResponseBody("application/xml".toMediaType())).build()
        }.build()
        val first=db.epgFeeds().insert(EpgFeed(name="Active",url="https://fixture.invalid/old"))
        val other=db.epgFeeds().insert(EpgFeed(name="Other",url="https://fixture.invalid/other",enabled=false))
        db.programmes().upsertAll(listOf(Programme(feedId=first,epgChannelId="cached",title="Saved",startUtcMillis=now,endUtcMillis=now+3600000)))
        val repository=repo(http)
        val update=async(Dispatchers.IO){repository.syncAll(now,true,onlyFeedId=first)}
        try {
            withContext(Dispatchers.IO){assertTrue(started.await(10,java.util.concurrent.TimeUnit.SECONDS))}
            withTimeout(2000) {
                assertTrue(repository.setFeedEnabled(other,true))
                repository.setPriority(other,5)
                repository.replaceFeedUrl(db.epgFeeds().byId(first)!!,"https://fixture.invalid/new")
                repository.removeFeed(db.epgFeeds().byId(other)!!)
            }
        } finally {release.countDown()}
        assertEquals(1,update.await().feedsFailed)
        assertEquals("https://fixture.invalid/new",db.epgFeeds().byId(first)!!.url)
        assertEquals(1,db.programmes().countForFeed(first));assertNull(db.epgFeeds().byId(other))
        assertEquals(0L,db.epgFeeds().byId(first)!!.lastSyncMillis)
    }
    @Test fun `conditional request keeps cached programmes on 304 and failure`()=runBlocking {
        var code=200;val seen=mutableListOf<Request>()
        val http=OkHttpClient.Builder().addInterceptor {chain->seen+=chain.request();Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("Fixture").header("ETag","\"revision1\"").body((if(code==200)xml() else "").toResponseBody("application/xml".toMediaType())).build()}.build()
        val feed=db.epgFeeds().insert(EpgFeed(name="Custom",url="https://fixture.invalid/guide"));val repository=repo(http)
        assertEquals(1,repository.syncAll(now,true).feedsSucceeded)
        assertEquals("\"revision1\"",db.epgFeeds().all().first {it.id==feed}.etag)
        code=304;assertEquals(1,repository.syncAll(now+1,true).feedsSucceeded)
        assertEquals("\"revision1\"",seen.last().header("If-None-Match"))
        assertEquals(1,db.programmes().countForFeed(feed))
        code=404;assertEquals(1,repository.syncAll(now+2,true).feedsFailed)
        assertEquals(1,db.programmes().countForFeed(feed));assertEquals(now+1,db.epgFeeds().all().first {it.id==feed}.lastSyncMillis)
    }
    @Test fun `source priority removes duplicates while preserving independent schedules and is saved`()=runBlocking {
        val low=db.epgFeeds().insert(EpgFeed(name="Low",priority=100));val high=db.epgFeeds().insert(EpgFeed(name="High",priority=10))
        fun show(feed:Long,id:String,title:String,start:Long=now-1000,end:Long=now+3600000)=Programme(feedId=feed,epgChannelId=id,title=title,startUtcMillis=start,endUtcMillis=end)
        db.programmes().upsertAll(listOf(show(low,"cnn","Low"),show(high,"cnn","High"),show(low,"other","Other"),show(low,"cnn","Later",now+3600000,now+7200000)))
        assertEquals(listOf("High","Later"),repo(OkHttpClient()).upcoming("cnn",now,10).map {it.title})
        assertEquals(setOf("High","Other"),repo(OkHttpClient()).observeNow(now).first().map {it.title}.toSet())
        repo(OkHttpClient()).setPriority(low,0)
        assertEquals("Low",repo(OkHttpClient()).upcoming("cnn",now,10).first().title)
        db.epgFeeds().setEnabled(low,false)
        assertEquals("High",repo(OkHttpClient()).upcoming("cnn",now,10).first().title)
    }
    @Test fun `large imported catalogue retains complete disk cache but limits visible guide and preserves manual matches`()=runBlocking {
        db.sources().insert(Source(id=1,name="Fixture",kind=SourceKind.M3U,url="file:///fixture.m3u"))
        val channels=(1..5000).map {i->Channel(id=i.toLong(),sourceId=1,streamId="$i",name="Station $i",epgChannelId="s$i",epgOverrideId=if(i==1)"manual" else null,categoryId=null,logoUrl=null,number=i,streamUrl="file:///fixture.ts")}
        db.channels().upsertAll(channels)
        val body=buildString {append("<tv>");for(i in 1..6000)append("<channel id=\"s$i\"><display-name>Station $i</display-name></channel>");append("<channel id=\"manual\"><display-name>Manual</display-name></channel>");for(i in 1..6000)append("<programme channel=\"s$i\" start=\"${stamp(now)}\" stop=\"${stamp(now+3600000)}\"><title>Show $i</title></programme>");append("<programme channel=\"manual\" start=\"${stamp(now)}\" stop=\"${stamp(now+3600000)}\"><title>Chosen manually</title></programme></tv>")}
        val http=OkHttpClient.Builder().addInterceptor {chain->Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody("application/xml".toMediaType())).build()}.build()
        val feed=db.epgFeeds().insert(EpgFeed(name="Fixture",url="https://fixture.invalid/guide"))
        val summary=repo(http).syncAll(now,true,onlyFeedId=feed)
        assertEquals(5000,summary.channelsTotal);assertEquals(5000,summary.channelsMatched)
        assertEquals(6001,db.programmes().countForFeed(feed))
        assertEquals("manual",db.channels().byId(1)!!.epgOverrideId)
        assertEquals(1,db.programmes().upcoming("s6000",now,10).size)
        val visible=repo(http).observeGuideWindow(now,now+3600000).first()
        assertEquals(5000,visible.size)
        assertFalse(visible.any {it.epgChannelId=="s6000" || it.epgChannelId=="s1"})
    }
    @Test fun `USA feeds appear before Canada UK and other regions`()=runBlocking {
        val repository=repo(OkHttpClient());repository.ensureFeeds()
        val names=repository.observeFeeds().first().map {it.name}
        assertTrue(names.indexOfFirst {it.startsWith("USA")}<names.indexOfFirst {it.startsWith("Canada")})
        assertTrue(names.indexOfFirst {it.startsWith("Canada")}<names.indexOfFirst {it.startsWith("UK")})
        assertTrue(names.any {it.contains("Plex")})
    }
    @Test fun `decorated local callsigns never fall through to a different city or national network`() {
        val index=EpgAutoMatcher.buildIndex(listOf("wabc.us" to "WABC-DT", "kabc.us" to "KABC-DT", "abc.us" to "ABC", "wabc2.us" to "WABC-DT2"))
        assertEquals("wabc.us",index.match(EpgAutoMatcher.Input("US | ABC WABC New York HD"))?.epgId)
        assertEquals("wabc2.us",index.match(EpgAutoMatcher.Input("US | WABC-DT2 HD"))?.epgId)
        assertNull(index.match(EpgAutoMatcher.Input("US | ABC WXYZ Chicago HD")))
        assertNull(index.match(EpgAutoMatcher.Input("WABC KABC")))
    }
}
