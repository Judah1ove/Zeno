package app.opentv

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.ServiceLocator
import app.opentv.data.model.Source
import app.opentv.data.model.SourceKind
import app.opentv.ui.components.*
import app.opentv.ui.settings.AppSettingsScreen
import app.opentv.ui.settings.RecordingSettingsScreen
import app.opentv.ui.settings.ProvidersScreen
import app.opentv.ui.SourcesViewModel
import app.opentv.ui.onboarding.AddSourceScreen
import app.opentv.ui.theme.OpenTvTheme
import app.opentv.ui.theme.tvFocus
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi", application = Application::class)
class RemoteControlsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Before fun setup() { ServiceLocator::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null) }
    @After fun cleanup() { ServiceLocator::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null) }
    @Composable private fun KeyboardMode() {
        val input = LocalInputModeManager.current
        LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
    }
    private fun SemanticsNodeInteraction.ok() {
        performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        performKeyInput { pressKey(Key.DirectionCenter) }
    }
    @Test fun `TV field uses the native input service and stays editable for hardware and IME text`() {
        var value by mutableStateOf("")
        var shows=0
        val nativeKeyboard=object:androidx.compose.ui.platform.SoftwareKeyboardController {
            override fun show(){shows++}; override fun hide(){}
        }
        compose.setContent {KeyboardMode();OpenTvTheme {
            CompositionLocalProvider(LocalRemoteTextEntry provides true,
                androidx.compose.ui.platform.LocalSoftwareKeyboardController provides nativeKeyboard) {
                TvOutlinedTextField(value,{value=it},singleLine=true,modifier=Modifier.testTag("field"))
            }
        }}
        val field=compose.onNodeWithTag("field")
        field.ok();compose.runOnIdle {assertEquals(1,shows)}
        field.assert(hasSetTextAction()).performTextInput("https://example.invalid/playlist.m3u")
        field.performImeAction()
        field.assertIsFocused()
        compose.runOnIdle {assertEquals("https://example.invalid/playlist.m3u",value)}
        compose.onNodeWithTag("remote-keyboard").assertDoesNotExist()
    }
    @Test fun `hardware typing accepts the first character and Enter restores D pad navigation`() {
        var value by mutableStateOf("")
        compose.setContent {KeyboardMode();OpenTvTheme {CompositionLocalProvider(LocalRemoteTextEntry provides true) {
            Column {
                TvOutlinedTextField(value,{value=it},singleLine=true,modifier=Modifier.testTag("hardware-field"))
                Button(onClick={},modifier=Modifier.testTag("hardware-next")){Text("Next")}
            }
        }}}
        val field=compose.onNodeWithTag("hardware-field")
        field.performSemanticsAction(SemanticsActions.RequestFocus){it()}
        field.performKeyInput {pressKey(Key.A);pressKey(Key.B)}
        compose.runOnIdle {assertEquals("ab",value)}
        field.performKeyInput {pressKey(Key.Enter);pressKey(Key.DirectionDown)}
        compose.onNodeWithTag("hardware-next").assertIsFocused()
    }
    @Test fun `recording toggle row responds to OK and stores its value`() {
        val graph = ServiceLocator.get(ApplicationProvider.getApplicationContext<Application>())
        graph.settings.setRecordAutoSwitch(false)
        compose.setContent { KeyboardMode(); OpenTvTheme { RecordingSettingsScreen(onBack = {}) } }
        compose.onNodeWithText(compose.activity.getString(R.string.recset_autoswitch)).ok()
        compose.onNodeWithText(compose.activity.getString(R.string.recset_autoswitch)).assertIsDisplayed()
        compose.runOnIdle { assertTrue(graph.settings.recordAutoSwitch.value) }
    }
    @Test fun `display toggle row responds to OK and persists without targeting switch`() {
        val graph = ServiceLocator.get(ApplicationProvider.getApplicationContext<Application>())
        graph.settings.setGuidePreviewVideo(false)
        compose.setContent { KeyboardMode(); OpenTvTheme { AppSettingsScreen(onBack = {}) } }
        compose.onNodeWithText(compose.activity.getString(R.string.settings_live_preview_title)).ok()
        compose.onNodeWithText(compose.activity.getString(R.string.settings_live_preview_title)).assertIsDisplayed()
        compose.runOnIdle { assertTrue(graph.settings.guidePreviewVideo.value) }
    }
    @Test fun `provider form server address supports native text input with OK`() {
        val vm = SourcesViewModel(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent { KeyboardMode(); OpenTvTheme {
            CompositionLocalProvider(LocalRemoteTextEntry provides true) { AddSourceScreen(vm, {}) }
        } }
        compose.onNodeWithText(compose.activity.getString(R.string.onboarding_server_address)).performScrollTo().ok()
        compose.onNodeWithText(compose.activity.getString(R.string.onboarding_server_address)).assert(hasSetTextAction())
        compose.onNodeWithTag("remote-keyboard").assertDoesNotExist()
    }
    @Test fun `production seek slider accepts remote directional adjustment`() {
        var value by mutableFloatStateOf(.5f)
        compose.setContent { KeyboardMode(); OpenTvTheme {
            TvSlider(value, { value = it }, modifier = Modifier.testTag("slider"))
        } }
        compose.onNodeWithTag("slider").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithTag("slider").performKeyInput { pressKey(Key.DirectionRight) }
        compose.runOnIdle { assertTrue(value > .5f) }
    }
    @Test fun `TV fields release directional focus instead of trapping it in a text cursor`() {
        compose.setContent { KeyboardMode(); OpenTvTheme {
            CompositionLocalProvider(LocalRemoteTextEntry provides true) {
                Column {
                    TvOutlinedTextField("", {}, label = { Text("Address") }, modifier = Modifier.testTag("field"))
                    Button(onClick = {}, modifier = Modifier.testTag("next")) { Text("Next") }
                }
            }
        } }
        compose.onNodeWithTag("field").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithTag("field").performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("next").assertIsFocused()
    }
    @Test fun `Back dismisses native editing once then D pad exits without losing typed text`() {
        var value by mutableStateOf("saved")
        compose.setContent {KeyboardMode();OpenTvTheme {CompositionLocalProvider(LocalRemoteTextEntry provides true) {
            Column {
                TvOutlinedTextField(value,{value=it},singleLine=true,modifier=Modifier.testTag("field"))
                Button(onClick={},modifier=Modifier.testTag("next")){Text("Next")}
            }
        }}}
        val field=compose.onNodeWithTag("field")
        field.ok();field.performTextInput("x")
        compose.activityRule.scenario.onActivity {it.onBackPressedDispatcher.onBackPressed()}
        field.assertIsFocused().performKeyInput{pressKey(Key.DirectionDown)}
        compose.onNodeWithTag("next").assertIsFocused()
        compose.runOnIdle {assertTrue(value.contains("x"))}
    }
    @Test fun `Back dismisses provider removal confirmation and restores Remove without deleting`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val graph = ServiceLocator.get(app)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            graph.database.clearAllTables()
            graph.database.sources().insert(Source(name = "Remote Fixture", kind = SourceKind.M3U, url = "https://example.invalid/list.m3u"))
        }
        compose.setContent { KeyboardMode(); OpenTvTheme { ProvidersScreen({}, {}, {}) } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Remote Fixture").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(compose.activity.getString(R.string.common_remove)).ok()
        compose.onNodeWithText(compose.activity.getString(R.string.common_cancel)).assertIsFocused()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText(compose.activity.getString(R.string.common_remove)).assertIsFocused()
        compose.onNodeWithText("Remote Fixture").assertIsDisplayed()
    }
    @Test fun `TV field trailing action remains independently activatable with OK`() {
        var used = 0
        compose.setContent { KeyboardMode(); OpenTvTheme {
            CompositionLocalProvider(LocalRemoteTextEntry provides true) {
                TvOutlinedTextField("", {}, trailingIcon = {
                    IconButton(onClick = { used++ }, modifier = Modifier.testTag("paste")) { Text("Paste") }
                })
            }
        } }
        compose.onNodeWithTag("paste").ok()
        compose.runOnIdle { assertEquals(1, used) }
        compose.onNodeWithTag("remote-keyboard").assertDoesNotExist()
    }
    @Test fun `remote focus policy skips disabled controls`() {
        compose.setContent { OpenTvTheme { Column {
            Button(onClick = {}, modifier = Modifier.tvFocus().testTag("first")) { Text("First") }
            Button(onClick = {}, enabled = false, modifier = Modifier.tvFocus().testTag("disabled")) { Text("Disabled") }
            Button(onClick = {}, modifier = Modifier.tvFocus().testTag("last")) { Text("Last") }
        } } }
        compose.onNodeWithTag("first").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithTag("first").performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("last").assertIsFocused()
    }
}
