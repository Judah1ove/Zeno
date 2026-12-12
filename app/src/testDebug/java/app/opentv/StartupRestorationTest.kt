package app.opentv

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.ServiceLocator
import app.opentv.data.model.*
import app.opentv.player.LivePlaybackSession
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w960dp-h540dp-land-mdpi",application=Application::class)
@OptIn(ExperimentalTestApi::class)
class StartupRestorationTest {
    @get:Rule val compose=createEmptyComposeRule()
    private fun reset(){ServiceLocator::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)}
    @Before fun before(){reset()}
    @After fun after(){reset()}
    @Test fun savedSuccessfulChannelStartsWithoutEpgAndSurvivesRecreationAndRelaunch() {
        val graph=ServiceLocator.get(ApplicationProvider.getApplicationContext<Application>())
        graph.settings.setResumeLastChannel(true)
        graph.settings.lastSuccessfulChannelId=205
        graph.settings.lastChannelId=1 // A later failed tune must never win at startup.
        app.opentv.player.PlaybackQueue.items=emptyList()
        runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            graph.database.sources().insert(Source(id=1,name="Saved source",kind=SourceKind.M3U,url="file:///saved.m3u"))
            graph.database.channels().upsertAll(listOf(1L,205L).map {id -> Channel(id=id,sourceId=1,streamId="$id",name="Channel $id",number=id.toInt(),categoryId=null,logoUrl=null,epgChannelId="c$id",streamUrl="file:///no-host-decoder.ts")})
        }
        lateinit var session:LivePlaybackSession
        fun verify(scenario:ActivityScenario<MainActivity>) {
            scenario.onActivity {session=ViewModelProvider(it)[LivePlaybackSession::class.java]}
            compose.waitForIdle()
            try {compose.waitUntil(20000) {
                // Drain Android's main looper as well as the Compose frame clock;
                // Room continuations on a fresh Activity are posted to the former.
                compose.runOnIdle {session.channelId==205L}
            }}
            catch(error:Throwable) {
                var sourceState=""
                scenario.onActivity {sourceState=ViewModelProvider(it)[app.opentv.ui.SourcesViewModel::class.java].ui.value.toString()}
                val tree=runCatching {compose.onRoot(useUnmergedTree=true).printToString()}.getOrElse {it.toString()}
                val diagnostic="channel=${session.channelId}; successful=${graph.settings.lastSuccessfulChannelId}; resume=${graph.settings.resumeLastChannel.value}; sources=$sourceState\n$tree"
                System.getenv("ZENO_PERFORMANCE_DIR")?.let {java.io.File(it,"startup-diagnostic.txt").writeText(diagnostic)}
                throw AssertionError(diagnostic,error)
            }
            assertEquals(205L,graph.settings.lastSuccessfulChannelId)
            compose.onNodeWithTag("persistent-live-video").assertExists()
            compose.onNodeWithTag("zeno-settings").assertDoesNotExist()
        }
        ActivityScenario.launch(MainActivity::class.java).use {scenario ->
            verify(scenario)
            val original=session
            val originalController=session.controller
            scenario.onActivity {graph.settings.setZenoTheme(app.opentv.core.ThemePreset.BLACK_RED)}
            compose.waitForIdle()
            assertSame(originalController,session.controller)
            assertEquals("app.opentv.launcher.Red",graph.settings.let {ApplicationProvider.getApplicationContext<Application>().packageManager.getLaunchIntentForPackage(ApplicationProvider.getApplicationContext<Application>().packageName)?.component?.className})
            scenario.recreate();verify(scenario)
            assertSame(original,session)
            scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
            compose.waitUntil(20000) {compose.onAllNodesWithTag("guide-program-205-gap").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithTag("guide-program-205-gap").assertIsFocused()
            assertEquals(205L,session.channelId)
        }
        // Fresh Activity/ViewModel from persisted data, with no EPG schedules or provider refresh.
        app.opentv.player.PlaybackQueue.items=emptyList()
        val launchContext=ApplicationProvider.getApplicationContext<Application>()
        val reopen=launchContext.packageManager.getLaunchIntentForPackage(launchContext.packageName)!!
        ActivityScenario.launch<MainActivity>(reopen).use {
            verify(it)
            compose.waitUntil(10000) {compose.runOnIdle {app.opentv.player.PlaybackQueue.items.size==2}}
            compose.onNodeWithTag("fullscreen-player").performKeyInput {pressKey(androidx.compose.ui.input.key.Key.ChannelUp)}
            compose.waitUntil(10000) {compose.runOnIdle {session.channelId==1L}}
            // The fixture cannot reach READY: the previously successful channel stays saved.
            assertEquals(205L,graph.settings.lastSuccessfulChannelId)
        }
    }
}
