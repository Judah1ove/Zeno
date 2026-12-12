package app.opentv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.ServiceLocator
import app.opentv.ui.channels.ZenoGuideTheme
import app.opentv.ui.components.LocalRemoteTextEntry
import app.opentv.ui.settings.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class,androidx.compose.ui.ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w960dp-h540dp-land-mdpi",application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TmdbRemoteSettingsTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Before fun setup() {
        ServiceLocator::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)
        compose.activityRule.scenario.onActivity {it.window.setFlags(1024,1024);it.window.decorView.systemUiVisibility=4102}
    }
    @After fun cleanup(){ServiceLocator::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)}
    @Composable private fun Keyboard() {val input=LocalInputModeManager.current;LaunchedEffect(Unit){input.requestInputMode(InputMode.Keyboard)}}
    private fun SemanticsNodeInteraction.ok() {performSemanticsAction(SemanticsActions.RequestFocus){it()};performKeyInput{pressKey(Key.DirectionCenter)}}
    @Test fun `TMDB rows toggle with OK and credential keyboard masks input then restores focus`() {
        val graph=ServiceLocator.get(ApplicationProvider.getApplicationContext<Application>())
        graph.settings.setTmdbArtworkEnabled(true);graph.settings.setTmdbAutomaticMatching(true)
        compose.setContent {Keyboard();CompositionLocalProvider(LocalRemoteTextEntry provides true) {ZenoGuideTheme {TmdbSettingsScreen({})}}}
        compose.onNodeWithText("Enable TMDB Artwork").ok();compose.runOnIdle {assertFalse(graph.settings.tmdbArtworkEnabled.value)}
        compose.onNodeWithText("Enable TMDB Artwork").ok();compose.runOnIdle {assertTrue(graph.settings.tmdbArtworkEnabled.value)}
        compose.onNodeWithText("TMDB API Key").ok()
        compose.onNodeWithText("TMDB API Key").performTextInput("fixture-token")
        compose.onNodeWithText("TMDB API Key").assert(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Password))
        compose.onNodeWithText("TMDB API Key").performImeAction()
        compose.onNodeWithTag("remote-keyboard").assertDoesNotExist()
        compose.onNodeWithText("TMDB API Key").assertIsFocused()
        compose.onNodeWithText("Automatic Poster Matching").performScrollTo().ok()
        compose.runOnIdle {assertFalse(graph.settings.tmdbAutomaticMatching.value)}
        compose.onNodeWithText("Clear Artwork Cache").performScrollTo().ok()
        compose.waitUntil(10000) {compose.onAllNodesWithText("Artwork cache cleared.").fetchSemanticsNodes().isNotEmpty()}
    }
    @Test fun `native TMDB integration screen fits split settings pane`() {
        compose.setContent {Keyboard();SettingsHubScreen({},content={section,done->
            if(section==SettingsSection.TMDB) TmdbSettingsScreen(done) else androidx.compose.material3.Text("Controls")
        })}
        compose.onNodeWithTag("settings-categories").performScrollToNode(hasText("TMDB Integration"))
        compose.onNodeWithText("TMDB Integration").ok()
        compose.onNodeWithTag("tmdb-settings").assertIsDisplayed()
        System.getenv("ZENO_SCREENSHOT_DIR")?.let { dir->compose.runOnIdle {
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888);view.draw(Canvas(bitmap))
            java.io.File(dir,"zeno-tweaks-tmdb-settings.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        }}
    }
}
