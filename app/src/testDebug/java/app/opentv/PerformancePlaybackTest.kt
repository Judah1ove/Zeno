package app.opentv

import android.app.Application
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.ServiceLocator
import app.opentv.data.model.*
import app.opentv.player.LivePlaybackSession
import app.opentv.ui.player.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w960dp-h540dp-land-mdpi",application=Application::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PerformancePlaybackTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private fun reset(){ServiceLocator::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)}
    @Before fun before(){reset()}
    @After fun after(){reset()}
    @Test fun guideSurfaceSurvivesFullscreenDisposalButDoesNotCoverVod() {
        val graph=ServiceLocator.get(ApplicationProvider.getApplicationContext<Application>())
        graph.settings.setGuidePreviewVideo(true)
        graph.settings.setChannelLayout(app.opentv.core.AppSettings.ChannelLayout.GRID)
        runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            graph.database.sources().insert(Source(id=1,name="Fixture",kind=SourceKind.M3U,url="file:///fixture"))
            graph.database.channels().upsertAll(listOf(Channel(id=1,sourceId=1,streamId="1",name="Fixture",number=1,categoryId=null,logoUrl=null,epgChannelId=null,streamUrl="file:///unused")))
        }
        val session=compose.runOnIdle {ViewModelProvider(compose.activity)[LivePlaybackSession::class.java]}
        val stage=LiveVideoStage()
        var guide by mutableStateOf(true)
        compose.setContent {CompositionLocalProvider(LocalLiveVideoStage provides stage) {
            if(guide) app.opentv.ui.channels.HomeScreen(true,true,false,{},{},{})
        }}
        compose.waitUntil(10000) {compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
        compose.runOnIdle {assertTrue(stage.previewVisible);session.fullscreen=true;guide=false}
        compose.runOnIdle {assertTrue(stage.previewVisible);session.fullscreen=false;guide=true}
        compose.waitUntil(10000) {compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
        compose.runOnIdle {guide=false}
        compose.runOnIdle {assertFalse("Disposed guide preview must not cover VOD",stage.previewVisible);assertNull(session.channelId)}
    }
    @Test fun fiftyTransitionsKeepOnePlayerViewAndMediaItem() {
        val graph=ServiceLocator.get(ApplicationProvider.getApplicationContext<Application>())
        val channel=Channel(id=1,sourceId=1,streamId="1",name="Fixture",number=1,categoryId=null,logoUrl=null,epgChannelId=null,streamUrl="file:///not-decoded-in-host-test.ts")
        runBlocking(Dispatchers.IO){graph.database.clearAllTables();graph.database.sources().insert(Source(id=1,name="Fixture",kind=SourceKind.M3U,url="file:///fixture"));graph.database.channels().upsertAll(listOf(channel))}
        val session=compose.runOnIdle {ViewModelProvider(compose.activity)[LivePlaybackSession::class.java]}
        compose.runOnIdle {runBlocking {session.tune(channel,false)}}
        val player=session.controller.player
        // No decoder is available in this host test. Hold a prepared identity without
        // networking, so an intentionally absent fixture cannot trigger recovery retunes.
        compose.runOnIdle {
            session.controller.stop()
            player.setMediaItem(androidx.media3.common.MediaItem.fromUri(channel.streamUrl))
        }
        val media=player.currentMediaItem
        val stage=LiveVideoStage().apply {previewBounds=Rect(25f,32f,301f,187f);previewVisible=true}
        var full by mutableStateOf(false)
        var size by mutableStateOf(app.opentv.core.AppSettings.UiSize.REGULAR)
        compose.setContent {app.opentv.ui.theme.OpenTvTheme(uiSize=size) {LiveVideoSurface(stage,player,full,!full,0)}}
        fun find(view:View):androidx.media3.ui.PlayerView? {
            if(view is androidx.media3.ui.PlayerView) return view
            if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i))?.let{return it}
            return null
        }
        val original=compose.runOnIdle {find(compose.activity.window.decorView)!!}
        assertTrue("Retained native video must use SurfaceView",original.videoSurfaceView is android.view.SurfaceView)
        repeat(50) {
            compose.runOnIdle {graph.settings.setZenoTheme(app.opentv.core.ThemePreset.entries[it%6]);size=app.opentv.core.AppSettings.UiSize.entries[(it/2)%6];full=!full;session.fullscreen=full;if(!full)session.returnToGuide()}
            compose.waitForIdle()
            if(full) {
                val root=compose.onRoot().fetchSemanticsNode().boundsInRoot
                val video=compose.onNodeWithTag("persistent-live-video").fetchSemanticsNode().boundsInRoot
                assertEquals(root.width,video.width,1f);assertEquals(root.height,video.height,1f)
            }
            compose.runOnIdle {
                assertSame(original,find(compose.activity.window.decorView));assertSame(player,original.player)
                assertSame(media,player.currentMediaItem);assertEquals(1L,session.channelId)
                runBlocking{session.tune(channel,false)}
                assertSame(media,player.currentMediaItem)
            }
        }
        System.getenv("ZENO_PERFORMANCE_DIR")?.let {java.io.File(it,"surface-transitions.json").writeText("""{"transitions":50,"playerInstances":1,"playerViews":1,"mediaItemReplacements":0,"decodedVideoTested":false}""")}
    }
}
