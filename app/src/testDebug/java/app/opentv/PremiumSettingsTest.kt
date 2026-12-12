package app.opentv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import app.opentv.ui.theme.tvFocus
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.opentv.core.ServiceLocator
import app.opentv.ui.settings.*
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
class PremiumSettingsTest {
    @Test fun `branding is XENO TV across supported resource locales while GPL attribution remains`() {
        for (tag in listOf("en", "fr", "es", "ar", "de")) {
            val config = android.content.res.Configuration(compose.activity.resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag(tag))
            val context = compose.activity.createConfigurationContext(config)
            assertEquals("XENO TV", context.getString(R.string.app_name))
            assertFalse(context.getString(R.string.onboarding_add_provider_desc).contains("OpenTV"))
        }
        assertTrue(compose.activity.getString(R.string.zeno_upstream_attribution).contains("OpenTV"))
    }
    @Test fun `legacy light preference does not override the selected Zeno theme`() {
        app.opentv.ui.theme.ThemeRuntime.select(app.opentv.core.ThemePreset.BLACK_PURPLE)
        var background: androidx.compose.ui.graphics.Color? = null
        compose.setContent { app.opentv.ui.theme.OpenTvTheme(darkTheme = false) {
            background = MaterialTheme.colorScheme.background
        } }
        compose.runOnIdle { assertEquals(androidx.compose.ui.graphics.Color(0xFF101010), background) }
    }
    @Test fun `phone manager QR fits the detail pane with increased Android font scaling`() {
        compose.setContent {
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1.3f)) {
                Keyboard(); app.opentv.ui.channels.ZenoGuideTheme {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.width(620.dp).testTag("settings-controls")) {
                        app.opentv.ui.theme.CompactSettingsTheme {
                            Listening(app.opentv.pairing.ManagerServer.Session("http://192.0.2.1:4141/?t=validation-token", "192.0.2.1", 4141), {})
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("web-manager-qr").assertIsDisplayed()
        val qr = compose.onNodeWithTag("web-manager-qr").fetchSemanticsNode().boundsInRoot
        val pane = compose.onNodeWithTag("settings-controls").fetchSemanticsNode().boundsInRoot
        assertTrue(qr.width in 120f..169f); assertTrue(qr.right < pane.right)
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText(compose.activity.getString(R.string.webmanager_title)).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        System.getenv("ZENO_SCREENSHOT_DIR")?.let { dir -> compose.runOnIdle {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            java.io.File(dir, "zeno-remote-web-manager.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        } }
        val title = layouts.single()
        assertTrue("Title lines: ${title.lineCount}", title.lineCount <= 2)
        assertFalse("Title size=${title.size}, paragraph=${title.multiParagraph.width}x${title.multiParagraph.height}, constraints=${title.layoutInput.constraints}, widthOverflow=${title.didOverflowWidth}, heightOverflow=${title.didOverflowHeight}", title.hasVisualOverflow)
    }
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun reset() { ServiceLocator::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null) }
    @Before fun setup() {
        reset()
        compose.activityRule.scenario.onActivity {
            it.window.setFlags(1024, 1024)
            it.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        }
    }
    @After fun clear() { reset() }
    @Composable fun Keyboard() {
        val input = LocalInputModeManager.current
        LaunchedEffect(Unit) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
    }
    @Test fun `split pane retains supported categories and hides web manager and profiles`() {
        var selected = SettingsSection.GUIDE
        compose.setContent { Keyboard(); SettingsHubScreen(onBack = {}, content = { section, _ ->
            selected = section
            Text("Controls: ${section.name}")
        }) }
        compose.onNodeWithText("Controls: GUIDE").assertIsDisplayed()
        val categories = compose.onNodeWithTag("settings-categories").fetchSemanticsNode().boundsInRoot
        val controls = compose.onNodeWithTag("settings-controls").fetchSemanticsNode().boundsInRoot
        assertEquals(.29f, categories.width / (controls.right - categories.left), .01f)
        compose.onNodeWithText(compose.activity.getString(R.string.settings_display_title)).performClick()
        compose.onNodeWithText("Controls: DISPLAY").assertIsDisplayed()
        compose.runOnIdle { assertEquals(SettingsSection.DISPLAY, selected); assertEquals(9, visibleSettingsSections.size) }
        compose.onNodeWithTag("settings-categories").performScrollToNode(hasText(compose.activity.getString(R.string.settings_about_title)))
        compose.onNodeWithText(compose.activity.getString(R.string.settings_about_title)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.zeno_profiles)).assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.settings_webmanager_title)).assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.settings_sync_title)).assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.settings_guide_subtitle)).assertDoesNotExist()
    }
    @Test fun `all visible settings categories are reachable with D pad and restore focus after controls`() {
        compose.setContent { Keyboard(); SettingsHubScreen(onBack = {}, content = { section, _ ->
            Button(onClick = {}, modifier = androidx.compose.ui.Modifier.tvFocus()) { Text("Action: ${section.name}") }
        }) }
        fun category(section: SettingsSection) = compose.onNode(hasText(compose.activity.getString(section.title)) and hasClickAction())
        val guide = category(SettingsSection.GUIDE)
        guide.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        guide.performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionUp) }
        for ((index, section) in visibleSettingsSections.withIndex()) {
            category(section).assertIsFocused()
            category(section).performKeyInput { pressKey(Key.DirectionRight) }
            compose.onNodeWithText("Action: ${section.name}").assertIsFocused()
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            category(section).assertIsFocused()
            if (index < visibleSettingsSections.lastIndex) category(section).performKeyInput { pressKey(Key.DirectionDown) }
        }
    }
    @Test fun `every real settings category returns home then exits in exactly two Back presses`() {
        var exits=0
        compose.setContent {Keyboard(); SettingsHubScreen(onBack={exits++},content={section,done ->
            when(section) {
                SettingsSection.PROVIDERS -> ProvidersScreen(onAddSource={},onEditSource={},onBack=done)
                SettingsSection.ADDONS -> StremioAddonsScreen(onBack=done)
                SettingsSection.GUIDE -> EpgSettingsScreen(onBack=done,embedded=true)
                SettingsSection.CHANNELS -> app.opentv.ui.channels.ChannelManagerScreen(onBack=done,embedded=true)
                SettingsSection.DISPLAY -> AppSettingsScreen(onBack=done)
                SettingsSection.RECORDING -> RecordingSettingsScreen(onBack=done,saveOnExit=true)
                SettingsSection.PARENTAL -> ParentalControlsScreen(onBack=done)
                SettingsSection.TMDB -> TmdbSettingsScreen(onBack=done)
                SettingsSection.ABOUT -> AboutScreen(onBack=done)
                else -> Unit
            }
        })}
        for(section in visibleSettingsSections) {
            val label=compose.activity.getString(section.title)
            compose.onNodeWithTag("settings-categories").performScrollToNode(hasText(label))
            val category=compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("settings-categories")))
            category.performSemanticsAction(SemanticsActions.RequestFocus){it()}.performKeyInput {pressKey(Key.DirectionRight)}
            compose.waitForIdle()
            compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
            category.assertIsFocused()
            assertEquals(0,exits)
            compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
            compose.runOnIdle {assertEquals("Second Back from $section",1,exits);exits=0}
        }
        compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
        compose.runOnIdle {assertEquals(1,exits)}
    }

    @Test fun `right enters selected settings and Back restores category before leaving`() {
        var exits = 0
        compose.setContent { Keyboard(); SettingsHubScreen(onBack = { exits++ }, content = { section, _ ->
            Button(onClick = {}) { Text("Action: ${section.name}") }
        }) }
        val guide = compose.onNodeWithText(compose.activity.getString(R.string.settings_guide_title))
        guide.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        guide.performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Action: GUIDE").assertIsFocused()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        guide.assertIsFocused()
        compose.runOnIdle { assertEquals(0, exits) }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(1, exits) }
    }
    @Test fun `native settings screenshot renders existing guide source controls`() {
        compose.setContent { Keyboard(); SettingsHubScreen(onBack = {}, content = { section, done ->
            if (section == SettingsSection.GUIDE) EpgSettingsScreen(onBack = done, embedded = true)
        }) }
        compose.onNodeWithTag("update-guide-now").assertIsDisplayed()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("scanned", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        System.getenv("ZENO_SCREENSHOT_DIR")?.let { dir -> compose.runOnIdle {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            java.io.File(dir, "zeno-remote-settings.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        } }
    }
    @Test fun `guide manager has VOD Search before Refresh and no source or Me entry`() {
        val application = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val graph = ServiceLocator.get(application)
        graph.settings.setGuidePreviewVideo(false)
        graph.settings.setLiveEnabled(true); graph.settings.setMoviesEnabled(true); graph.settings.setSeriesEnabled(true)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            graph.database.clearAllTables()
            val source = graph.database.sources().insert(app.opentv.data.model.Source(name = "Fixture", kind = app.opentv.data.model.SourceKind.M3U, url = "https://example.invalid"))
            graph.database.channels().upsertAll(listOf(app.opentv.data.model.Channel(id = 1, sourceId = source, streamId = "kcbs", name = "KCBS",
                categoryId = null, logoUrl = null, epgChannelId = null, number = 2, streamUrl = "file:///fixture.ts")))
        }
        compose.setContent { Keyboard(); app.opentv.ui.MainScreen(isTelevision = true, hasSources = true, isSyncing = false,
            onPlayChannel = {}, onOpenMovie = {}, onOpenSeries = {}, onResume = { _, _, _ -> },
            onAddSource = {}, onRefresh = {}, onOpenSearch = {}, onOpenSettings = {}, onOpenProfiles = {},
            onPlayRecording = {}, onPlayCatchup = { _, _, _, _ -> }, activeProfileName = "Me") }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("KCBS").fetchSemanticsNodes().isNotEmpty() }
        val channel = compose.onNodeWithTag("guide-program-1-gap")
        channel.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        channel.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithTag("guide-folder-tools").performClick()
        compose.onNodeWithTag("guide-manager").performScrollToNode(hasText("VOD"))
        compose.onNodeWithText("VOD").assertIsDisplayed()
        compose.onNodeWithText("Me").assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.guide_cd_add_source)).assertDoesNotExist()
        val search = compose.activity.getString(R.string.nav_search)
        val refresh = compose.activity.getString(R.string.guide_cd_refresh)
        compose.onNodeWithTag("guide-manager").performScrollToNode(hasText(refresh))
        assertTrue(compose.onNodeWithText(search).fetchSemanticsNode().boundsInRoot.top < compose.onNodeWithText(refresh).fetchSemanticsNode().boundsInRoot.top)
    }
    @Test fun `leaving embedded recording controls commits through the existing save path`() {
        val graph = ServiceLocator.get(androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>())
        graph.settings.setRecordingTarget(app.opentv.core.AppSettings.RecordingTarget.INTERNAL)
        var open by mutableStateOf(true)
        compose.setContent { Keyboard(); MaterialTheme { if (open) RecordingSettingsScreen(onBack = {}, saveOnExit = true) } }
        compose.onNodeWithText(compose.activity.getString(R.string.recset_smb_label)).performScrollTo().performClick()
        compose.runOnIdle { open = false }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(app.opentv.core.AppSettings.RecordingTarget.SMB, graph.settings.recordingTarget.value) }
    }
}
