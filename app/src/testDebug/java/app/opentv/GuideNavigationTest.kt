package app.opentv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.*
import app.opentv.ui.channels.GuidePreview
import app.opentv.ui.channels.GuideStyle
import app.opentv.ui.channels.GuideAmbient
import app.opentv.ui.channels.GuideAction
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import app.opentv.data.model.Channel
import app.opentv.data.model.Programme
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.channels.GuideGrid
import app.opentv.ui.channels.ZenoGuideTheme
import androidx.navigation.compose.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Remote navigation and timeline geometry checks against the actual Compose guide. */
@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    @org.junit.Before fun configureWindow() {
        app.opentv.core.ServiceLocator::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        compose.activityRule.scenario.onActivity { activity ->
            activity.window.setFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN, android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            activity.window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        }
    }
    @org.junit.After fun resetGraph() {
        app.opentv.core.ServiceLocator::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }
    @Composable private fun KeyboardMode() {
        val manager = androidx.compose.ui.platform.LocalInputModeManager.current
        LaunchedEffect(Unit) { manager.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
    }
    private val start = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse("2022-11-23 08:00")!!.time
    private fun programme(title: String, startMinute: Int, duration: Int) = Programme(
        feedId = 1, epgChannelId = "cbs", title = title,
        startUtcMillis = start + startMinute * 60_000L,
        endUtcMillis = start + (startMinute + duration) * 60_000L,
    )
    private fun row(programmes: List<Programme>) = ChannelsViewModel.Row(
        primary = Channel(id = 1, sourceId = 1, streamId = "cbs", name = "KCBS", number = 2,
            categoryId = null, logoUrl = null, epgChannelId = "cbs", streamUrl = "https://example.invalid/live.ts"),
        variants = emptyList(), now = programmes.firstOrNull(), next = programmes.getOrNull(1), programmes = programmes,
    )

    @Test fun `programme focus updates details and short OK tunes without opening context`() {
        val programmes = listOf(programme("Morning news", 0, 30), programme("Next show", 30, 30))
        var focused: Programme? = null
        var picked: Programme? = null
        var held = false
        compose.setContent {
            KeyboardMode()
            ZenoGuideTheme {
                GuideGrid(listOf(row(programmes)), start, null, {}, {},
                    onProgramme = { _, p -> picked = p },
                    onLongProgramme = { _, _, _ -> held = true },
                    onFocusProgramme = { _, p -> focused = p },
                    nowMillis = start, modifier = Modifier.size(960.dp, 300.dp))
            }
        }
        compose.onNodeWithText("Next show").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        compose.runOnIdle { assertEquals(programmes[1], focused) }
        compose.onNodeWithText("Next show").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(programmes[1], picked); assertFalse(held) }
    }

    @Test fun `half hour rollover keeps preview Down target attached and restores replaced guide focus`() {
        var window by mutableLongStateOf(start)
        var savedTime = start + 29 * 60_000L
        val guideTarget = androidx.compose.ui.focus.FocusRequester()
        val programmes = listOf(programme("Spanning rollover", 0, 60))
        val first = row(programmes)
        val second = first.copy(primary=first.primary.copy(id=2,name="Second",streamId="second"))
        val rows = listOf(first,second)
        compose.setContent {
            KeyboardMode()
            ZenoGuideTheme { Column {
                androidx.compose.material3.Button(onClick={},modifier=Modifier
                    .focusProperties { down=guideTarget }
                    .testTag("rollover-preview")) { androidx.compose.material3.Text("Preview") }
                GuideGrid(rows,window,null,{},{},programmeFocusRequester=guideTarget,
                    restoreTimeMillis=savedTime,onTimeAnchor={savedTime=it},nowMillis=window+29*60_000L,
                    modifier=Modifier.size(960.dp,300.dp))
            } }
        }
        val preview=compose.onNodeWithTag("rollover-preview")
        preview.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        compose.runOnIdle { window=start+30*60_000L }
        preview.assertIsFocused().performKeyInput {pressKey(Key.DirectionDown)}
        compose.onNodeWithTag("guide-program-1-$start").assertIsFocused()
        assertEquals(start+30*60_000L,savedTime)
        compose.runOnIdle { window=start+60*60_000L }
        compose.onNodeWithTag("guide-program-1-gap").assertIsFocused()
            .performKeyInput {pressKey(Key.DirectionDown)}
        compose.onNodeWithTag("guide-program-2-gap").assertIsFocused()
    }

    @Test fun `held OK opens context exactly once without short activation`() {
        var short = 0
        var long = 0
        val programmes = listOf(programme("Morning news", 0, 30))
        compose.setContent { KeyboardMode(); ZenoGuideTheme {
            GuideGrid(listOf(row(programmes)), start, null, {}, {}, onProgramme = { _, _ -> short++ },
                onLongProgramme = { _, _, _ -> long++ }, nowMillis = start, modifier = Modifier.size(960.dp, 300.dp))
        } }
        val item = compose.onNodeWithText("Morning news")
        item.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        item.performKeyInput { keyDown(Key.DirectionCenter); advanceEventTime(650); keyUp(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(0, short); assertEquals(1, long) }
    }

    @Test fun `guide short OK tunes and held OK menu Back restores channel without tuning`() {
        val application = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val graph = app.opentv.core.ServiceLocator.get(application)
        graph.settings.setGuidePreviewVideo(false)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            graph.database.clearAllTables()
            val source = graph.database.sources().insert(app.opentv.data.model.Source(name = "Remote fixture", kind = app.opentv.data.model.SourceKind.M3U, url = "https://example.invalid/list.m3u"))
            graph.database.channels().upsertAll(listOf(row(emptyList()).primary.copy(sourceId = source)))
        }
        var tuned = 0
        compose.setContent { KeyboardMode(); ZenoGuideTheme {
            app.opentv.ui.channels.HomeScreen(true, true, false, { tuned++ }, {}, {})
        } }
        val item = compose.onNodeWithTag("guide-program-1-gap")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty() }
        item.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        item.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, tuned); tuned = 0 }
        compose.onNodeWithTag("guide-context-menu").assertDoesNotExist()
        item.performKeyInput { keyDown(Key.DirectionCenter); advanceEventTime(650); keyUp(Key.DirectionCenter) }
        compose.onNodeWithTag("guide-context-menu").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(32)
        println(org.robolectric.shadows.ShadowLog.getLogsForTag("ZenoGuideFocus"))
        compose.onNodeWithText("Record Now").assertIsFocused()
        compose.onNodeWithText("Remind Me").assertDoesNotExist()
        compose.onNodeWithText("Record Whole Series").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, tuned) }
        compose.onNodeWithTag("guide-context-menu").performKeyInput { pressKey(Key.Back) }
        compose.onNodeWithTag("guide-context-menu").assertDoesNotExist()
        compose.onNodeWithTag("guide-program-1-gap").assertIsFocused()
        compose.runOnIdle { assertEquals(0, tuned) }
    }

    @Test fun `future programme menu orders applicable actions and remote Down changes focus`() {
        val application = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val graph = app.opentv.core.ServiceLocator.get(application)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { graph.database.clearAllTables() }
        val now = System.currentTimeMillis()
        val first = programme("Recurring Series", 30, 30).copy(startUtcMillis = now + 30 * 60_000, endUtcMillis = now + 60 * 60_000)
        val second = first.copy(startUtcMillis = now + 90 * 60_000, endUtcMillis = now + 120 * 60_000)
        var dismissed = false
        compose.setContent { KeyboardMode(); ZenoGuideTheme {
            app.opentv.ui.channels.GuideProgrammeMenu(row(listOf(first, second)), first, now, emptyList(), emptyList(),
                rememberCoroutineScope(), true, { dismissed = true }, {}, {}, { _, _, _, _ -> })
        } }
        val ordered = listOf("Record When It Starts", "Watch Channel", "Remind Me", "Auto-Switch When It Starts", "Record Whole Series", "Cancel")
        val positions = ordered.map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(positions.sorted(), positions)
        compose.onNodeWithText("Record Now").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(32)
        println(org.robolectric.shadows.ShadowLog.getLogsForTag("ZenoGuideFocus"))
        compose.onNodeWithText(ordered.first()).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertFalse("Opening hold release must not schedule a recording", dismissed) }
        compose.onNodeWithText(ordered.first()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Watch Channel").assertIsFocused()
        compose.onNodeWithTag("guide-context-menu").performKeyInput { pressKey(Key.Back) }
        compose.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun `Settings is reachable through sidebar from preview and Back restores programme focus`() {
        val application = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val graph = app.opentv.core.ServiceLocator.get(application)
        graph.settings.setGuidePreviewVideo(false)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            graph.database.clearAllTables()
            val source = graph.database.sources().insert(app.opentv.data.model.Source(name = "Remote fixture", kind = app.opentv.data.model.SourceKind.M3U, url = "https://example.invalid/list.m3u"))
            graph.database.channels().upsertAll(listOf(row(emptyList()).primary.copy(sourceId = source)))
        }
        compose.setContent { KeyboardMode(); ZenoGuideTheme {
            val nav = rememberNavController()
            NavHost(navController = nav, startDestination = "guide") {
                composable("guide") { app.opentv.ui.channels.HomeScreen(true, true, false, {}, {}, {},
                    onOpenSettings = { nav.navigate("settings") }) }
                composable("settings") { app.opentv.ui.settings.SettingsHubScreen(onBack = { nav.popBackStack() }) { _, _ ->
                    androidx.compose.material3.Text("Settings Controls")
                } }
            }
        } }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("guide-preview-video").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("guide-preview-video").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithTag("guide-preview-video").performKeyInput { pressKey(Key.Menu) }
        compose.onNodeWithTag("guide-folder-channels").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("guide-sidebar-settings").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("zeno-settings").assertIsDisplayed()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(64)
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("guide-program-1-gap").assertIsFocused()
        compose.onNodeWithText(compose.activity.getString(R.string.zeno_previous_12_hours)).assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.zeno_more_options)).assertDoesNotExist()
    }

    @Test fun `horizontal EPG browsing still brings offscreen programmes into view`() {
        val programmes = (0..5).map { programme("Show $it", it * 30, 30) }
        compose.setContent { KeyboardMode(); ZenoGuideTheme {
            GuideGrid(listOf(row(programmes)), start, null, {}, {}, nowMillis = start, modifier = Modifier.size(960.dp, 300.dp))
        } }
        compose.onNodeWithText("Show 0").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithText("Show 0").performKeyInput { repeat(5) { pressKey(Key.DirectionRight) } }
        compose.onNodeWithText("Show 5").assertIsFocused().assertIsDisplayed()
    }

    @Test fun `left from channel opens categories and guide-less channels remain selectable`() {
        var opened = false
        var selected = false
        compose.setContent {
            KeyboardMode()
            ZenoGuideTheme {
                GuideGrid(listOf(row(emptyList())), start, null, { selected = true }, {},
                    onExitLeftFromChannel = { opened = true; true },
                    nowMillis = start, modifier = Modifier.size(960.dp, 300.dp))
            }
        }
        compose.onNodeWithTag("guide-program-1-gap").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithTag("guide-program-1-gap").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.runOnIdle { assertTrue(opened) }
        compose.onNodeWithTag("guide-program-1-gap").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertTrue(selected) }
    }

    @Test fun `short programmes do not push later shows off their timeline coordinate`() {
        val programmes = listOf(programme("Short bulletin", 0, 1), programme("Main show", 1, 29), programme("Half hour", 30, 30))
        compose.setContent {
            KeyboardMode()
            MaterialTheme {
                GuideGrid(listOf(row(programmes)), start, null, {}, {},
                    nowMillis = start, modifier = Modifier.size(960.dp, 300.dp))
            }
        }
        val channel = compose.onNodeWithText("KCBS").fetchSemanticsNode().boundsInRoot
        val halfHour = compose.onNodeWithText("Half hour").fetchSemanticsNode().boundsInRoot
        // Channel width is 21.4% and 105 minutes span the remaining viewport.
        val expected = 960f * .214f + (960f * .786f / 105f * 30f)
        assertEquals(expected, halfHour.left, 2f)
        assertTrue(halfHour.left > channel.right)
    }
    @Test fun `render reference proportions with real guide components`() {
        val programmes = listOf(programme("CBS Mornings", -60, 120).copy(
            description = "Live from New York, CBS Mornings brings you the latest news, in-depth interviews and original reporting to help you start your day.",
            category = "News, Talk"), programme("The Price Is Right", 60, 60))
        val names = listOf("KCBS", "KCAL", "KNBC", "KTLA", "AMC", "ACCUWEATHER")
        val titles = listOf("CBS Mornings", "Good Day LA", "Today", "KTLA 5 Morning News at 7", "The Walking Dead", "AccuWeather Now")
        val rows = names.mapIndexed { index, name ->
            val base = row(programmes)
            base.copy(primary = base.primary.copy(id = index + 1L, streamId = name, name = name, displayName = name,
                qualityLabel = "HD", number = listOf(2, 9, 4, 5, 56, 362)[index]),
                programmes = if (index == 0) programmes else listOf(
                    programme(titles[index], 0, 30), programme("Next programme", 30, 30), programme("Later today", 60, 60)))
        }
        compose.setContent {
            KeyboardMode()
            ZenoGuideTheme {
                Box(Modifier.size(960.dp, 540.dp).background(GuideStyle.backdrop)) {
                  GuideAmbient(Modifier.fillMaxSize())
                  Column(Modifier.fillMaxSize()) {
                    GuidePreview(rows[0], programmes[0], start + 8 * 60_000L, {}, null,
                        categoryLabel = "All Channels", modifier = Modifier.height(210.dp))
                    GuideGrid(rows, start, rows[0].key, {}, {}, nowMillis = start + 8 * 60_000L,
                        modifier = Modifier.weight(1f))
                  }
                }
            }
        }
        compose.onAllNodesWithText("CBS Mornings")[1].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
        val descriptionLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText(programmes[0].description!!).performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(descriptionLayouts) }
        assertTrue("Synopsis should wrap like the reference", descriptionLayouts.single().lineCount >= 2)
        assertFalse("Synopsis should fit the info panel", descriptionLayouts.single().hasVisualOverflow)
        System.getenv("ZENO_SCREENSHOT_DIR")?.let { directory ->
            val output = java.io.File(directory, "zeno-remote-guide.png")
            output.parentFile?.mkdirs()
            compose.runOnIdle {
                val view = compose.activity.findViewById<android.view.View>(android.R.id.content)
                val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bitmap))
                output.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
        }
    }

    @Test fun `selecting a different nonempty category restores programme focus after filtered rows arrive`() {
        val application=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val graph=app.opentv.core.ServiceLocator.get(application);graph.settings.setGuidePreviewVideo(false)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            graph.database.clearAllTables()
            val source=graph.database.sources().insert(app.opentv.data.model.Source(name="Fixture",kind=app.opentv.data.model.SourceKind.M3U,url="https://example.invalid/list"))
            graph.database.categories().upsertAll(listOf("News","Sports").map {name->app.opentv.data.model.Category(id=name.lowercase(),sourceId=source,name=name,kind=app.opentv.data.model.StreamKind.LIVE)})
            graph.database.channels().upsertAll(listOf(row(emptyList()).primary.copy(sourceId=source,categoryId="news"),row(emptyList()).primary.copy(id=2,streamId="sports",name="Sports Channel",displayName="Sports Channel",sourceId=source,categoryId="sports")))
        }
        val vm=app.opentv.ui.ChannelsViewModel(application)
        compose.setContent {KeyboardMode();ZenoGuideTheme {app.opentv.ui.channels.HomeScreen(true,true,false,{},{},{},viewModel=vm)}}
        compose.waitUntil(10000){compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("guide-program-1-gap").performKeyInput{pressKey(Key.DirectionLeft)}
        compose.onNodeWithTag("guide-channel-1").assert(SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsProperties.Focused))
        compose.onNodeWithTag("guide-folder-channels").assertIsFocused().performKeyInput{pressKey(Key.DirectionCenter)}
        compose.onNodeWithText("Sports").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus){it()}
        compose.onNodeWithText("Sports").performKeyInput{pressKey(Key.DirectionCenter)}
        compose.waitUntil(10000){compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isEmpty()}
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithTag("guide-program-2-gap").assertIsFocused().assertIsDisplayed()
        compose.onNodeWithTag("guide-manager").assertDoesNotExist()
    }
    @Test fun `category menu closes on Back and favourites filters the existing catalogue`() {
        val application = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val graph = app.opentv.core.ServiceLocator.get(application)
        graph.settings.setGuidePreviewVideo(false)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            graph.database.clearAllTables()
            val sourceId = graph.database.sources().insert(app.opentv.data.model.Source(
                name = "Fixture", kind = app.opentv.data.model.SourceKind.M3U, url = "https://example.invalid/list.m3u"))
            graph.database.categories().upsertAll(listOf(app.opentv.data.model.Category(
                id = "news", sourceId = sourceId, name = "News", kind = app.opentv.data.model.StreamKind.LIVE)))
            val first = row(emptyList()).primary.copy(sourceId = sourceId, categoryId = "news")
            graph.database.channels().replaceCatalogue(sourceId, listOf(first,
                first.copy(id = 2, streamId = "kcal", name = "KCAL", displayName = "KCAL", number = 9)), System.currentTimeMillis())
        }
        val viewModel = app.opentv.ui.ChannelsViewModel(application)
        compose.setContent {
            KeyboardMode()
            ZenoGuideTheme {
                app.opentv.ui.channels.HomeScreen(true, true, false, {}, {}, {}, viewModel = viewModel)
            }
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithText("KCAL").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("guide-program-2-gap").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithTag("guide-program-2-gap").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithTag("guide-folder-channels").assertIsFocused().performKeyInput{pressKey(Key.DirectionCenter)}
        compose.onNodeWithText("News").assertIsDisplayed()
        compose.onNodeWithText("News").performKeyInput { pressKey(Key.Back) }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithTag("guide-manager").assertDoesNotExist()
        compose.onNodeWithTag("guide-program-2-gap").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithTag("guide-channel-2").assert(SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsProperties.Focused))
        compose.onNodeWithTag("guide-folder-channels").assertIsFocused().performKeyInput{pressKey(Key.DirectionCenter)}
        val favouriteLabel = application.getString(R.string.guide_favourites)
        compose.onNodeWithText(favouriteLabel).performClick()
        compose.runOnIdle { assertTrue(viewModel.favouritesOnly.value) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("KCAL").fetchSemanticsNodes().isEmpty() }
        // No provider/network call is needed to change a filter or edit favourites.
    }

}
