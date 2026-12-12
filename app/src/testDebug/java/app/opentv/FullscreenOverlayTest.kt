package app.opentv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.ServiceLocator
import app.opentv.data.model.*
import app.opentv.ui.player.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FullscreenOverlayTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Before fun window() {
        resetGraph()
        compose.activityRule.scenario.onActivity {
            it.window.setFlags(1024, 1024)
            it.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        }
    }
    // Robolectric reuses the application singleton across methods, but resets SQLite natives.
    // Clear only this test's graph so later player/guide tests cannot inherit a stale connection.
    private fun resetGraph() {
        ServiceLocator::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }
    @org.junit.After fun clearGraph() { resetGraph() }
    @Composable private fun KeyboardMode() {
        val input = LocalInputModeManager.current
        LaunchedEffect(Unit) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
    }
    private fun startPlayer(onBack: () -> Unit = {}) {
        val graph = ServiceLocator.get(ApplicationProvider.getApplicationContext<Application>())
        runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            val sourceId = graph.database.sources().insert(Source(name = "Native test", kind = SourceKind.M3U, url = "https://example.invalid/list"))
            graph.database.categories().upsertAll(listOf(Category("entertainment", sourceId, "Entertainment", StreamKind.LIVE)))
            graph.database.channels().upsertAll(listOf(Channel(id = 1, sourceId = sourceId, streamId = "ae", name = "AE",
                qualityLabel = "HD", number = null, categoryId = "entertainment", logoUrl = null, epgChannelId = "ae",
                streamUrl = "file:///nonexistent-native-test.ts")))
        }
        compose.setContent { KeyboardMode(); MaterialTheme { PlayerScreen(1, onBack) } }
        compose.onNodeWithTag("fullscreen-player").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        // Channel metadata reaches Compose before the IO source lookup attaches its media item.
        compose.waitUntil(10_000) { compose.runOnIdle {
            playerView(compose.activity.window.decorView)?.player?.mediaItemCount == 1
        } }
    }
    private fun shortOk() = compose.onNodeWithTag("fullscreen-player").performKeyInput { pressKey(Key.DirectionCenter) }
    private fun holdOk() = compose.onNodeWithTag("fullscreen-player").performKeyInput {
        keyDown(Key.DirectionCenter); advanceEventTime(650); keyUp(Key.DirectionCenter)
    }
    private fun back() = compose.onNodeWithTag("fullscreen-player").performKeyInput { pressKey(Key.Back) }
    private fun repeatedBack() = compose.runOnIdle {
        val time = android.os.SystemClock.uptimeMillis()
        compose.activity.dispatchKeyEvent(android.view.KeyEvent(time, time, 0, 4, 0))
        compose.activity.dispatchKeyEvent(android.view.KeyEvent(time, time + 500, 0, 4, 1))
        compose.activity.dispatchKeyEvent(android.view.KeyEvent(time, time + 600, 0, 4, 2))
        compose.activity.dispatchKeyEvent(android.view.KeyEvent(time, time + 650, 1, 4, 0))
    }
    private fun playerView(view: View): PlayerView? {
        if (view is PlayerView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) playerView(view.getChildAt(i))?.let { return it }
        return null
    }
    @Test fun `short OK shows only info and Back takes exactly one layer without replacing video player`() {
        var exits = 0
        startPlayer { exits++ }
        val player = compose.runOnIdle { playerView(compose.activity.window.decorView)!!.player!! }
        compose.onNodeWithTag("player-information-bar").assertDoesNotExist()
        shortOk()
        compose.onNodeWithTag("player-information-bar").assertIsDisplayed()
        compose.onNodeWithTag("player-options-menu").assertDoesNotExist()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("AE").fetchSemanticsNodes().isNotEmpty() }
        val mediaId = compose.runOnIdle {
            assertSame(player, playerView(compose.activity.window.decorView)!!.player)
            assertEquals(1, player.mediaItemCount)
            player.currentMediaItem!!.localConfiguration!!.uri
        }
        repeatedBack()
        compose.onNodeWithTag("player-information-bar").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, exits); assertSame(player, playerView(compose.activity.window.decorView)!!.player)
            assertEquals(1, player.mediaItemCount)
            assertEquals(mediaId, player.currentMediaItem!!.localConfiguration!!.uri)
        }
        back(); compose.runOnIdle { assertEquals(1, exits) }
    }
    @Test fun `held OK options submenu Back hierarchy and focused option restoration`() {
        var exits = 0
        startPlayer { exits++ }
        holdOk()
        compose.onNodeWithTag("player-options-menu").assertIsDisplayed()
        val subtitles = compose.activity.getString(R.string.player_subtitles)
        compose.onNodeWithText(subtitles).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        shortOk()
        compose.onNodeWithText(compose.activity.getString(R.string.player_subtitles_off)).assertIsDisplayed()
        back()
        compose.onNodeWithText(subtitles).assertIsFocused()
        back()
        compose.onNodeWithTag("player-options-menu").assertDoesNotExist()
        compose.onNodeWithTag("player-information-bar").assertIsDisplayed()
        back(); compose.onNodeWithTag("player-information-bar").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, exits) }
        back(); compose.runOnIdle { assertEquals(1, exits) }
    }
    @Test fun `simple info times out but expanded options remain open`() {
        startPlayer()
        shortOk()
        compose.onNodeWithTag("player-information-bar").assertIsDisplayed()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(5_200)
        compose.onNodeWithTag("player-information-bar").assertDoesNotExist()
        holdOk(); compose.mainClock.advanceTimeBy(12_000)
        compose.onNodeWithTag("player-options-menu").assertIsDisplayed()
    }
    @Test fun `native approved information bar render uses data and missing EPG fallback`() {
        val channel = Channel(id = 1, sourceId = 1, streamId = "native", name = "AE", categoryId = "entertainment",
            qualityLabel = "HD", number = null, logoUrl = null, epgChannelId = null, streamUrl = "file:///test.ts")
        val overlay = PlayerOverlayState().apply { information() }
        val clock = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse("2026-10-20 05:39")!!.time
        compose.setContent {
            KeyboardMode()
            MaterialTheme {
                Box(Modifier.size(960.dp, 540.dp).background(Color(0xFF151F26))) {
                    PlayerOverlayChrome(overlay, channel, null, "Entertainment", clock,
                        emptyList(), remember { androidx.compose.ui.focus.FocusRequester() }, onActionFocus = {}, onInteraction = {})
                }
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.zeno_player_no_guide)).assertIsDisplayed()
        compose.onNodeWithTag("player-options-menu").assertDoesNotExist()
        saveScreenshot("zeno-remote-fullscreen-information.png")
    }
    private fun saveScreenshot(name: String) {
        System.getenv("ZENO_SCREENSHOT_DIR")?.let { dir ->
            compose.runOnIdle {
                val view = compose.activity.findViewById<View>(android.R.id.content)
                val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(image))
                java.io.File(dir, name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                image.recycle()
            }
        }
    }
}
