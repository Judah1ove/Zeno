package app.opentv

import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.*
import app.opentv.data.model.*
import app.opentv.player.LivePlaybackSession
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w960dp-h540dp-land-mdpi",application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsResizeActivityTest {
    @get:Rule val compose=createEmptyComposeRule()
    private fun reset(){ServiceLocator::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)}
    @Before fun before(){reset()}
    @After fun after(){reset()}
    @Test fun realActivityKeepsSliderFocusAndSettingsGeometryDuringOneHundredRemoteStepsAndTouchDrag() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        val graph=ServiceLocator.get(app)
        graph.settings.setResumeLastChannel(false)
        graph.settings.setGuidePreviewVideo(false)
        graph.settings.setUiSize(AppSettings.UiSize.REGULAR)
        runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            graph.database.sources().insert(Source(id=1,name="Fixture",kind=SourceKind.M3U,url="file:///fixture"))
            graph.database.channels().upsertAll(listOf(Channel(id=1,sourceId=1,streamId="1",name="Fixture",number=1,categoryId=null,logoUrl=null,epgChannelId=null,streamUrl="file:///unused")))
        }
        ActivityScenario.launch(MainActivity::class.java).use {scenario ->
            lateinit var session:LivePlaybackSession
            scenario.onActivity {session=ViewModelProvider(it)[LivePlaybackSession::class.java]}
            val original=session.controller
            compose.waitUntil(20000) {compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithTag("guide-program-1-gap").performSemanticsAction(SemanticsActions.RequestFocus){it()}.performKeyInput {pressKey(Key.Menu)}
            compose.onNodeWithTag("guide-sidebar-settings").performSemanticsAction(SemanticsActions.RequestFocus){it()}.performKeyInput {pressKey(Key.DirectionCenter)}
            val displayLabel=app.getString(R.string.settings_display_title)
            compose.onNodeWithTag("settings-categories").performScrollToNode(hasText(displayLabel))
            compose.onNodeWithText(displayLabel).performSemanticsAction(SemanticsActions.RequestFocus){it()}.performKeyInput {pressKey(Key.DirectionCenter)}
            val slider=compose.onNodeWithTag("ui-scale-slider")
            slider.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus){it()}
            compose.waitForIdle()
            val originalBounds=slider.fetchSemanticsNode().boundsInRoot
            val header=compose.onNodeWithTag("settings-header").fetchSemanticsNode().boundsInRoot
            val controls=compose.onNodeWithTag("settings-controls").fetchSemanticsNode().boundsInRoot
            repeat(10) {
                for(key in listOf(Key.DirectionRight,Key.DirectionLeft)) repeat(5) {
                    slider.performKeyInput {pressKey(key)}
                    compose.waitForIdle()
                    slider.assertIsFocused()
                    assertEquals(originalBounds,slider.fetchSemanticsNode().boundsInRoot)
                    assertEquals(header,compose.onNodeWithTag("settings-header").fetchSemanticsNode().boundsInRoot)
                    assertEquals(controls,compose.onNodeWithTag("settings-controls").fetchSemanticsNode().boundsInRoot)
                    assertSame(original,session.controller)
                }
            }
            // Start inside the track, not at the outer padding's non-interactive boundary.
            slider.performTouchInput {swipe(androidx.compose.ui.geometry.Offset(width*.08f,center.y),
                androidx.compose.ui.geometry.Offset(width*.92f,center.y),600)}
            compose.waitForIdle()
            System.getenv("ZENO_PERFORMANCE_DIR")?.let {directory ->
                java.io.File(directory,"settings-resize.txt").writeText("remoteSteps=100; originalSliderBounds=$originalBounds; afterTouchBounds=${slider.fetchSemanticsNode().boundsInRoot}; savedSize=${graph.settings.uiSize.value}; samePlayer=${session.controller===original}")
            }
            assertEquals(AppSettings.UiSize.DENSE,graph.settings.uiSize.value)
            assertEquals(originalBounds,slider.fetchSemanticsNode().boundsInRoot)
            assertSame(original,session.controller)
            compose.onNode(hasText("Show Program Poster") and hasClickAction()).performScrollTo().performClick()
            assertFalse(graph.settings.showProgramPoster.value)
            scenario.recreate();compose.waitForIdle()
            assertFalse(graph.settings.showProgramPoster.value)
            assertSame(original,session.controller)
        }
        graph.settings.setShowProgramPoster(true)
    }
}
