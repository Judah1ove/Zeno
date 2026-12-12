package app.opentv

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.opentv.core.ServiceLocator
import app.opentv.data.model.*
import app.opentv.ui.MainScreen
import app.opentv.ui.channels.SearchScreen
import app.opentv.ui.theme.OpenTvTheme
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemoteDestinationsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun reset() { ServiceLocator::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null) }
    private val graph get() = ServiceLocator.get(androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>())
    @Before fun setup() {
        reset()
        graph.settings.setGuidePreviewVideo(false)
        graph.settings.setLiveEnabled(true); graph.settings.setMoviesEnabled(true); graph.settings.setSeriesEnabled(true)
        graph.settings.vodSyncedAtMillis = System.currentTimeMillis()
        runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            val source = graph.database.sources().insert(Source(name = "Fixture", kind = SourceKind.XTREAM, url = "https://example.invalid"))
            graph.database.channels().upsertAll(listOf(Channel(id = 1, sourceId = source, streamId = "ab", name = "AB Channel", categoryId = null,
                logoUrl = null, epgChannelId = null, number = 1, streamUrl = "file:///fixture.ts", favourite = true)))
            graph.database.movies().upsertAll(listOf(Movie(id = 1, sourceId = source, streamId = "film", name = "Fixture Film", categoryId = null,
                posterUrl = null, rating = null, year = 2026, plot = null, durationSeconds = null, containerExtension = "mp4", streamUrl = "file:///film.mp4")))
            graph.database.series().upsertAll(listOf(Series(id = 1, sourceId = source, seriesId = "show", name = "Fixture Series", categoryId = null,
                posterUrl = null, rating = null, year = 2026, plot = null)))
        }
    }
    @After fun clear() { reset() }
    @Composable private fun Keyboard() {
        val input = LocalInputModeManager.current
        LaunchedEffect(Unit) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
    }
    private fun SemanticsNodeInteraction.ok() {
        performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        performKeyInput { pressKey(Key.DirectionCenter) }
    }
    private fun openManager() {
        val channel = compose.onNodeWithTag("guide-program-1-gap")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty() }
        channel.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        channel.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithTag("guide-folder-channels").assertIsFocused()
        compose.onNodeWithTag("guide-folder-tools").ok()
    }
    @Test fun `manager opens both VOD catalogues and recordings without losing stored favourites`() {
        var movieId = 0L; var seriesId = 0L
        compose.setContent { Keyboard(); OpenTvTheme {
            MainScreen(isTelevision = true, hasSources = true, isSyncing = false,
                onPlayChannel = {}, onOpenMovie = { movieId = it.id }, onOpenSeries = { seriesId = it.id }, onResume = { _, _, _ -> },
                onAddSource = {}, onRefresh = {}, onOpenSearch = {}, onOpenSettings = {}, onOpenProfiles = {},
                onPlayRecording = {}, onPlayCatchup = { _, _, _, _ -> }, activeProfileName = "Me")
        } }
        openManager()
        compose.onNodeWithTag("guide-folder-tools").assertIsFocused()
        val labels = listOf(R.string.nav_search, R.string.guide_cd_refresh).map { compose.activity.getString(it) } +
            listOf("VOD", compose.activity.getString(R.string.nav_recordings), "TV Guide")
        compose.onNodeWithTag("guide-manager").performScrollToNode(hasText(labels.last()))
        val tops = labels.map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(tops.sorted(), tops)
        System.getenv("ZENO_SCREENSHOT_DIR")?.let { dir -> compose.runOnIdle {
            val view = compose.activity.findViewById<android.view.View>(android.R.id.content)
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            view.draw(canvas)
            // Compose Popup is a separate Android window, outside the activity's content view.
            val manager = Class.forName("android.view.WindowManagerGlobal")
            val instance = manager.getDeclaredMethod("getInstance").invoke(null)
            val windows = manager.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as List<*>
            val popup = windows.filterIsInstance<android.view.View>().last { it.javaClass.name.endsWith("PopupLayout") }
            assertTrue(popup.width > 0 && popup.height > 0)
            popup.draw(canvas)
            java.io.File(dir, "zeno-remote-manager.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        } }
        compose.onNodeWithText("Me").assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.guide_cd_add_source)).assertDoesNotExist()
        compose.onNodeWithText("VOD").ok()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Fixture Film") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText("Fixture Film") and hasClickAction()).onFirst().ok()
        compose.runOnIdle { assertEquals(1L, movieId) }
        compose.onAllNodes(hasText(compose.activity.getString(R.string.nav_shows)) and hasClickAction()).onLast().ok()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Fixture Series") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText("Fixture Series") and hasClickAction()).onFirst().ok()
        compose.runOnIdle { assertEquals(1L, seriesId) }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        openManager()
        compose.onNodeWithTag("guide-manager").performScrollToNode(hasText(compose.activity.getString(R.string.nav_recordings)))
        compose.onNodeWithText(compose.activity.getString(R.string.nav_recordings)).ok()
        compose.onNodeWithText(compose.activity.getString(R.string.rec_empty_state)).assertIsDisplayed()
        runBlocking(Dispatchers.IO) {
            assertTrue(graph.database.channels().byId(1)!!.favourite)
            assertEquals(1, graph.catalogRepository.movieCount()); assertEquals(1, graph.catalogRepository.seriesCount())
        }
    }
    @Test fun `search keyboard and result activation work with remote OK`() {
        var tuned = 0L
        compose.setContent { Keyboard(); OpenTvTheme { SearchScreen(onPlayChannel = { tuned = it.id }, onPlayMovie = {}, onOpenSeries = {}, onBack = {}) } }
        compose.onNodeWithTag("search-query").ok()
        compose.onNodeWithTag("search-query").performTextInput("AB")
        compose.onNodeWithTag("search-query").performImeAction()
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)) }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("AB Channel") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("AB Channel") and hasClickAction()).ok()
        compose.runOnIdle { assertEquals(1L, tuned) }
    }
}
