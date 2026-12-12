package app.opentv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.*
import app.opentv.data.model.*
import app.opentv.player.*
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.channels.GuidePreview
import app.opentv.ui.player.*
import app.opentv.ui.theme.OpenTvTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w960dp-h540dp-land-mdpi",application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class StabilityRegressionTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val app get()=ApplicationProvider.getApplicationContext<Application>()
    private val graph get()=ServiceLocator.get(app)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private fun channel(id:Long)=Channel(id=id,sourceId=1,streamId="$id",name="Channel $id",number=id.toInt(),categoryId=null,logoUrl=null,epgChannelId=null,streamUrl="file:///host-no-decoder-$id.ts")
    @Before fun setup() {
        ServiceLocator::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)
        AppSettings::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)
        graph.settings.setShowProgramPoster(true)
        graph.settings.setUiSize(AppSettings.UiSize.REGULAR)
        runBlocking(Dispatchers.IO) {graph.database.clearAllTables();graph.database.sources().insert(Source(id=1,name="Fixture",kind=SourceKind.M3U,url="file:///fixture"))}
        compose.activity.window.setFlags(1024,1024)
        compose.activity.window.decorView.systemUiVisibility=4102
    }
    @After fun teardown() {
        scope.cancel()
        graph.settings.setShowProgramPoster(true)
        graph.settings.setUiSize(AppSettings.UiSize.REGULAR)
        ServiceLocator::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)
    }
    private fun session()=compose.runOnIdle {ViewModelProvider(compose.activity)[LivePlaybackSession::class.java]}

    @Test fun stoppingPreviewAndBackgroundingCancelUnfinishedTunesEvenWithoutAMediaItem() {
        val session=session()
        repeat(3) {index ->
            lateinit var pending:Job
            compose.runOnIdle {
                pending=scope.launch(start=CoroutineStart.UNDISPATCHED) {session.tune(channel(index+1L),true)}
                assertTrue(pending.isActive)
                when(index) {0->session.stopPreview();1->session.suspendForBackground();else->session.suspendGuide(force=true)}
            }
            compose.waitUntil(5000) {compose.runOnIdle {pending.isCompleted}}
            compose.runOnIdle {
                assertTrue("An obsolete selection must be canceled, not simply ignored later",pending.isCancelled)
                assertNull(session.channelId);assertEquals(0,session.controller.player.mediaItemCount)
            }
        }
    }

    @Test fun interruptedInitialTuneResumesOnceOnForegroundAndANewerSelectionWins() {
        val session=session();val original=session.controller
        compose.runOnIdle {
            scope.launch(start=CoroutineStart.UNDISPATCHED) {session.tune(channel(20),true)}
            session.onHostStopped()
            session.onHostStopped()
            assertNull(session.channelId)
            assertTrue(session.hostBackgrounded)
            session.resumeGuide()
            assertEquals(0, original.player.mediaItemCount)
            session.onHostStarted()
            session.onHostStarted() // Repeated lifecycle entry must not create another pending restore.
            assertFalse(session.hostBackgrounded)
        }
        compose.waitUntil(15000) {compose.runOnIdle {session.channelId==20L}}
        compose.runOnIdle {
            assertSame(original,session.controller)
            scope.launch(start=CoroutineStart.UNDISPATCHED) {session.tune(channel(21),true)}
            session.suspendForBackground()
            scope.launch(start=CoroutineStart.UNDISPATCHED) {session.tune(channel(22),false)}
            session.resumeGuide()
        }
        compose.waitUntil(15000) {compose.runOnIdle {session.channelId==22L}}
        compose.runOnIdle {assertSame(original,session.controller);session.stopPreview()}
    }

    @Test fun twoHundredOverlappingSelectionsKeepOnePlayerAndOnlyTheLatestChannel() {
        val session=session();val original=session.controller.player
        val jobs=mutableListOf<Job>()
        compose.runOnIdle {repeat(200) {index -> jobs+=scope.launch(start=CoroutineStart.UNDISPATCHED) {session.tune(channel(index+1L),index!=199)} }}
        compose.waitUntil(15000) {compose.runOnIdle {session.channelId==200L && session.controller.player.mediaItemCount==1}}
        compose.runOnIdle {
            assertTrue(jobs.dropLast(1).all {it.isCancelled})
            assertSame(original,session.controller.player)
            assertEquals(200L,graph.settings.lastChannelId)
            assertEquals(channel(200).streamUrl,original.currentMediaItem!!.localConfiguration!!.uri.toString())
            session.stopPreview()
        }
    }

    @Test fun controllerReleaseIsIdempotentAndRejectsLaterPlaybackAndTrackCommands() {
        val controller=session().controller
        compose.runOnIdle {
            controller.play(PlayerController.Request("file:///obsolete","Obsolete","fixture"),true)
            controller.release();controller.release()
            controller.play(PlayerController.Request("file:///released","Released","fixture"),false)
            controller.retry();controller.stop();controller.seekBackward();controller.seekForward()
            controller.setSubtitlesEnabled(true);controller.disableText()
            assertEquals(PlayerController.State.Idle,controller.state.value)
            assertFalse(controller.isSeekable)
        }
    }

    @Test fun posterTogglePreservesDetailsAndPreviewAcrossEveryThemeAndGuideSizeAndPersists() {
        val now=1_800_000_000_000L
        val programme=Programme(feedId=1,epgChannelId="fixture",title="Program title retained",description="Program description retained",startUtcMillis=now,endUtcMillis=now+1800000)
        val row=ChannelsViewModel.Row(channel(1),listOf(channel(1)),programme,null,listOf(programme))
        compose.setContent {
            val size by graph.settings.uiSize.collectAsState()
            OpenTvTheme(uiSize=size) {GuidePreview(row,programme,now,{},null,modifier=Modifier.fillMaxWidth().height(210.dp))}
        }
        for(theme in ThemePreset.entries) for(size in AppSettings.UiSize.entries) {
            compose.runOnIdle {graph.settings.setZenoTheme(theme);graph.settings.setUiSize(size);graph.settings.setShowProgramPoster(true)}
            compose.onNodeWithTag("guide-programme-artwork").assertExists()
            val before=compose.onNodeWithTag("guide-preview-video").fetchSemanticsNode().boundsInRoot
            compose.runOnIdle {graph.settings.setShowProgramPoster(false)}
            compose.onNodeWithTag("guide-programme-artwork").assertDoesNotExist()
            compose.onNodeWithText("Program title retained").assertExists()
            compose.onNodeWithText("Program description retained").assertExists()
            assertEquals(before,compose.onNodeWithTag("guide-preview-video").fetchSemanticsNode().boundsInRoot)
            if(size==AppSettings.UiSize.REGULAR) capture("poster-off-${theme.name}")
        }
        val constructor=AppSettings::class.java.getDeclaredConstructor(android.content.Context::class.java).apply{isAccessible=true}
        assertFalse(constructor.newInstance(app).showProgramPoster.value)
        app.getSharedPreferences("opentv_settings",0).edit().remove("show_program_poster").commit()
        assertTrue("Existing installations must retain the poster by default",constructor.newInstance(app).showProgramPoster.value)
    }

    @Test fun actualPlayerUsesOnlyTheNeutralOriginalCrescentWhileBufferingAndKeepsErrors() {
        runBlocking(Dispatchers.IO) {graph.database.channels().upsertAll(listOf(channel(1)))}
        val session=session()
        compose.setContent {OpenTvTheme {PlayerScreen(1,{})}}
        compose.waitUntil(15000) {compose.runOnIdle {session.channelId==1L && session.controller.player.mediaItemCount==1}}
        @Suppress("UNCHECKED_CAST")
        val state=PlayerController::class.java.getDeclaredField("_state").apply{isAccessible=true}.get(session.controller) as MutableStateFlow<PlayerController.State>
        compose.runOnIdle {session.controller.stop();state.value=PlayerController.State.Buffering("Buffering title must never appear")}
        compose.onNodeWithTag("channel-buffering-crescent").assertIsDisplayed()
        compose.onNodeWithText("Buffering title must never appear").assertDoesNotExist()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(0)
        capture("player-buffering")
        compose.runOnIdle {state.value=PlayerController.State.Playing("Ready")}
        compose.onNodeWithTag("channel-buffering-crescent").assertDoesNotExist()
        compose.runOnIdle {state.value=PlayerController.State.Error("Channel", "Visible playback error",true)}
        compose.onNodeWithText("Visible playback error").assertIsDisplayed()
        compose.onNodeWithTag("channel-buffering-crescent").assertDoesNotExist()
    }

    @Test fun bufferingOrbitIsCenteredAndTheSatelliteMovesWhileTheXStaysPut() {
        // Start with a manual clock: the test policy cancels infinite animations under auto-advance.
        compose.mainClock.autoAdvance=false
        compose.setContent {Box(Modifier.fillMaxSize().background(Color.Black)) {ChannelBufferingIndicator()}}
        val mark=compose.onNodeWithTag("channel-buffering-crescent").fetchSemanticsNode().boundsInRoot
        val root=compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertEquals(root.center.x,mark.center.x,.5f);assertEquals(root.center.y,mark.center.y,.5f)
        fun pixels():IntArray=compose.runOnIdle {
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap));val values=IntArray(view.width*view.height)
            bitmap.getPixels(values,0,view.width,0,0,view.width,view.height);bitmap.recycle();values
        }
        compose.mainClock.advanceTimeByFrame();compose.waitForIdle()
        val low=pixels()
        compose.mainClock.advanceTimeBy(1100);compose.waitForIdle()
        val high=pixels()
        assertTrue("The satellite must move between frames",low.indices.any {low[it]!=high[it]})
        // The X itself is stationary: the frames are mostly identical, only the satellite's path changes.
        val changed=low.indices.count {low[it]!=high[it]}
        assertTrue("Only the satellite may change ($changed px)",changed<low.size/20)
        capture("buffering-orbit")
        compose.mainClock.autoAdvance=true
    }

    @Test fun diagnosticsPreservePreviousSessionAndDelegateFatalErrorsToAndroid() {
        StabilityDiagnostics.writeReport(app,"recent-events.txt","previous-session")
        StabilityDiagnostics.readPreviousExit(app)
        assertTrue(File(app.filesDir,"zeno-diagnostics/previous-events.txt").readText().contains("previous-session"))
        val original=Thread.getDefaultUncaughtExceptionHandler()
        val installed=StabilityDiagnostics::class.java.getDeclaredField("installed").apply{isAccessible=true}
        val error=IllegalStateException("must not be written")
        var delegated:Throwable?=null
        try {
            installed.setBoolean(null,false)
            Thread.setDefaultUncaughtExceptionHandler {_,thrown->delegated=thrown}
            StabilityDiagnostics.install(app)
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(),error)
            assertSame(error,delegated)
            assertFalse(File(app.filesDir,"zeno-diagnostics/last-crash.txt").readText().contains("must not be written"))
        } finally {Thread.setDefaultUncaughtExceptionHandler(original);installed.setBoolean(null,false)}
    }

    @Test fun diagnosticsAreBoundedAndExcludeExceptionMessagesAndProviderSecrets() {
        repeat(1000) {StabilityDiagnostics.record("tune_requested",it.toLong(),it.toLong())}
        assertEquals(96,StabilityDiagnostics.snapshot().lines().size)
        val secret="https://private.example/username/password?token=secret"
        StabilityDiagnostics.record(secret)
        val error=IllegalStateException(secret,IllegalArgumentException(secret))
        val summary=StabilityDiagnostics.exceptionSummary(error)
        assertFalse(summary.contains(secret));assertTrue(summary.contains("IllegalStateException"))
        repeat(20) {StabilityDiagnostics.writeReport(app,"last-crash.txt",summary)}
        val file=File(app.filesDir,"zeno-diagnostics/last-crash.txt")
        assertTrue(file.length()<=24000);assertFalse(file.readText().contains(secret))
        assertFalse(StabilityDiagnostics.snapshot().contains(secret))
    }

    private fun capture(name:String) {
        System.getenv("ZENO_SCREENSHOT_DIR")?.let {directory -> compose.runOnIdle {
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap));File(directory,"stability-$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        }}
    }
}
