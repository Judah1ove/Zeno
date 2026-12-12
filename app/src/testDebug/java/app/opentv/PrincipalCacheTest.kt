package app.opentv

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.ServiceLocator
import app.opentv.data.model.*
import app.opentv.ui.ChannelsViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
class PrincipalCacheTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Test fun guideKeepsUpdatingItsBoundedCacheWhileFullscreenHasNoGuideSubscribers() {
        ServiceLocator::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)
        val app=ApplicationProvider.getApplicationContext<Application>()
        val graph=ServiceLocator.get(app)
        val start=System.currentTimeMillis().let {it-it%1800000}
        runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            graph.database.sources().insert(Source(id=1,name="Cache fixture",kind=SourceKind.M3U,url="file:///fixture"))
            graph.database.epgFeeds().insert(EpgFeed(id=1,name="Cache fixture",enabled=true))
            graph.database.channels().upsertAll((1..2100).map {id -> Channel(id=id.toLong(),sourceId=1,streamId="$id",name="Channel $id",number=id,categoryId=null,logoUrl=null,epgChannelId="c$id",streamUrl="file:///fixture")})
            graph.database.programmes().upsertAll(listOf(Programme(feedId=1,epgChannelId="c1",title="Before",startUtcMillis=start,endUtcMillis=start+3600000)))
        }
        val owner=ViewModelProvider(compose.activity)
        val vm=compose.runOnIdle {owner[ChannelsViewModel::class.java]}
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        try {
            val collecting=compose.runOnIdle {scope.launch {vm.rows.collect {}}}
            compose.waitUntil(20000) {compose.runOnIdle {vm.rows.value.size==2100 && vm.rows.value.first().programmes.firstOrNull()?.title=="Before"}}
            compose.runOnIdle {collecting.cancel()}
            // Exceeds the old WhileSubscribed timeout. A background update must reach the
            // already-built rows without waiting for a return-to-Guide subscription.
            compose.runOnIdle {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(6000))}
            runBlocking(Dispatchers.IO) {graph.database.programmes().upsertAll(listOf(Programme(feedId=1,epgChannelId="c1",title="After",startUtcMillis=start,endUtcMillis=start+3600000)))}
            compose.waitUntil(20000) {compose.runOnIdle {vm.rows.value.firstOrNull()?.programmes?.firstOrNull()?.title=="After"}}
            val cached=vm.rows.value
            val returned=compose.runOnIdle {scope.launch {vm.rows.collect {}}}
            compose.waitForIdle()
            assertSame("Return reuses the existing rows without a rebuild",cached,vm.rows.value)
            assertEquals(2100,cached.size)
            returned.cancel()
        } finally {
            scope.cancel()
            compose.runOnIdle {compose.activity.viewModelStore.clear()}
            ServiceLocator::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)
        }
    }
}
