package app.opentv

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.work.*
import androidx.work.testing.TestListenableWorkerBuilder
import app.opentv.core.ServiceLocator
import app.opentv.data.model.*
import app.opentv.data.remote.XtreamApi
import app.opentv.data.repo.EpgRepository
import app.opentv.data.work.*
import app.opentv.ui.EpgViewModel
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
class EpgBackgroundTest {
    @Before fun reset(){ServiceLocator::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)}
    @After fun after(){reset()}
    @Test fun `worker survives settings ViewModel disposal and persists completed status`()=runBlocking {
        val app=ApplicationProvider.getApplicationContext<Application>();val graph=ServiceLocator.get(app)
        withContext(Dispatchers.IO){graph.database.clearAllTables()}
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        val now=System.currentTimeMillis()
        fun stamp(time:Long)=java.text.SimpleDateFormat("yyyyMMddHHmmss Z",java.util.Locale.US).format(java.util.Date(time))
        val xml="""<tv><channel id="cnn"><display-name>CNN</display-name></channel><programme channel="cnn" start="${stamp(now-1000)}" stop="${stamp(now+3600000)}"><title>Saved background show</title></programme></tv>"""
        val http=OkHttpClient.Builder().addInterceptor {chain->entered.countDown();check(release.await(20,TimeUnit.SECONDS));Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(xml.toResponseBody("application/xml".toMediaType())).build()}.build()
        graph.database.epgFeeds().insert(EpgFeed(name="Fixture",url="https://fixture.invalid/guide"))
        val repository=EpgRepository(graph.database.programmes(),graph.database.epgFeeds(),graph.database.epgAliases(),graph.database.channels(),graph.database.sources(),XtreamApi(http),http)
        val factory=object:WorkerFactory(){override fun createWorker(context:android.content.Context,workerClassName:String,params:WorkerParameters):ListenableWorker=EpgSyncWorker(context,params,repository)}
        val worker=TestListenableWorkerBuilder<EpgSyncWorker>(app).setWorkerFactory(factory).build()
        val running=async(Dispatchers.IO){worker.doWork()}
        try {
            assertTrue(withContext(Dispatchers.IO){entered.await(10,TimeUnit.SECONDS)})
            val store=ViewModelStore();store.put("settings",EpgViewModel(app));store.clear()
            assertFalse(running.isCompleted)
            assertTrue(EpgJobs(app).state.value.message.isNotBlank())
        } finally {release.countDown()}
        assertEquals(ListenableWorker.Result.success(),running.await())
        assertEquals("Saved background show",graph.database.programmes().upcoming("cnn",now,10).single().title)
        val restored=EpgJobs(app).state.value
        assertFalse(restored.running);assertTrue(restored.lastSuccess>0);assertTrue(restored.message.contains("updated"))
        val periodic=EpgJobs.manager(app).getWorkInfosForUniqueWork(EpgJobs.PERIODIC).get(10,TimeUnit.SECONDS)
        assertEquals(1,periodic.count { !it.state.isFinished })
    }
}
