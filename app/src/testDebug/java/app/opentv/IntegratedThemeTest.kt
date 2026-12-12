package app.opentv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import app.opentv.core.*
import app.opentv.data.model.*
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.channels.*
import app.opentv.ui.startup.*
import app.opentv.ui.theme.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w960dp-h540dp-land-mdpi",application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IntegratedThemeTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val settings get()=AppSettings.get(compose.activity)
    private val start=1_800_000_000_000L
    private val rows=(1L..80).map {id ->
        val channel=Channel(id=id,sourceId=1,streamId="$id",name="Channel $id",number=id.toInt(),categoryId=null,logoUrl=null,epgChannelId="c$id",streamUrl="file:///unused")
        val programmes=(0..15).map {n -> Programme(feedId=1,epgChannelId="c$id",title="Programme $id-$n",description="Programme details retained in every theme.",startUtcMillis=start+n*1_800_000L,endUtcMillis=start+(n+1)*1_800_000L)}
        ChannelsViewModel.Row(channel,listOf(channel),programmes[0],programmes[1],programmes)
    }
    @Before fun before() {
        AppSettings::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)
        ServiceLocator::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)
        settings.setZenoTheme(ThemePreset.BLACK_PURPLE);settings.setUiSize(AppSettings.UiSize.REGULAR)
        compose.activity.window.setFlags(1024,1024);compose.activity.window.decorView.systemUiVisibility=4102
    }
    @After fun after() {settings.setZenoTheme(ThemePreset.BLACK_PURPLE)}
    @Test fun failedImportReturnsToEnteredProviderDetailsWithoutDuplicateIndicators() {
        val vm=androidx.lifecycle.ViewModelProvider(compose.activity)[app.opentv.ui.SourcesViewModel::class.java]
        compose.setContent {OpenTvTheme {app.opentv.ui.onboarding.AddSourceScreen(vm,{})}}
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("Fixture provider")
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("https://provider.invalid")
        compose.onAllNodes(hasSetTextAction())[2].performTextReplacement("fixture-user")
        @Suppress("UNCHECKED_CAST")
        val state=vm.javaClass.getDeclaredField("_ui").apply{isAccessible=true}.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<app.opentv.ui.SourcesViewModel.UiState>
        compose.runOnIdle {state.value=state.value.copy(syncing=true,channelLoading=ChannelLoadProgress(77,2110))}
        compose.onNodeWithText("77% · 2110 Channels").assertIsDisplayed()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(1)
        compose.runOnIdle {state.value=state.value.copy(syncing=false,syncMessage="Fixture import failed")}
        compose.onNodeWithText("Fixture provider").assertExists()
        compose.onNodeWithText("https://provider.invalid").assertExists()
        compose.onNodeWithText("fixture-user").assertExists()
        compose.onNodeWithText("Fixture import failed").assertExists()
        compose.onNodeWithTag("zeno-startup-loading").assertDoesNotExist()
    }
    private fun image(name:String):Bitmap=compose.runOnIdle {
        val view=compose.activity.findViewById<View>(android.R.id.content)
        Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {image ->
            view.draw(Canvas(image))
            System.getenv("ZENO_SCREENSHOT_DIR")?.let {File(it,"integrated-$name.png").outputStream().use {out->image.compress(Bitmap.CompressFormat.PNG,100,out)}}
        }
    }
    @Test fun allSixThemesRenderGuideSettingsPlayerVodLaunchAndImportTogether() {
        var page by mutableStateOf("guide")
        var primary:androidx.compose.ui.graphics.Color?=null
        compose.setContent {OpenTvTheme {
            primary=MaterialTheme.colorScheme.primary
            Surface(Modifier.fillMaxSize()) {
                when(page) {
                    "guide" -> ZenoGuideTheme {BoxWithConstraints(Modifier.fillMaxSize().background(GuideStyle.backdrop)) {
                        val headerHeight=guideHeaderHeight(constraints.maxHeight)
                        Column {GuidePreview(rows[0],rows[0].now,start,{},null,modifier=Modifier.height(headerHeight))
                            GuideGrid(rows,start,null,{},{},nowMillis=start,restoreTimeMillis=start,modifier=Modifier.weight(1f))}
                    }}
                    "settings" -> app.opentv.ui.settings.AppSettingsScreen({})
                    "player" -> Box(Modifier.fillMaxSize().padding(top=40.dp)) {app.opentv.ui.player.PlayerInformationBar(rows[0].primary,rows[0].now,"All Channels",start,Modifier.fillMaxWidth().height(130.dp))}
                    "movies" -> app.opentv.ui.vod.MoviesScreen({},{_,_,_->},{},false,false)
                    "launch" -> ZenoStartupGate(StartupMilestone.STARTING,null,{},{})
                    "import" -> ZenoChannelLoadingScreen(ChannelLoadProgress(77,2110))
                    "unknown" -> ZenoChannelLoadingScreen(ChannelLoadProgress(null,17))
                }
            }
        }}
        for(theme in ThemePreset.entries) {
            compose.runOnIdle {settings.setZenoTheme(theme)};compose.waitForIdle()
            for(screen in listOf("guide","settings","player","movies","launch","import","unknown")) {
                compose.runOnIdle {page=screen};compose.waitForIdle()
                if(!ThemeRuntime.palette.midnight) assertEquals(ThemeRuntime.palette.accent,primary)
                if(screen=="launch") {
                    compose.onNodeWithTag("startup-lettering").assertDoesNotExist()
                    compose.onNodeWithTag("startup-percentage").assertDoesNotExist()
                    compose.onNodeWithTag("zeno-startup-loading").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ProgressBarRangeInfo))
                    val logo=compose.onNodeWithTag("startup-logo").fetchSemanticsNode().boundsInRoot
                    assertEquals(480f,logo.center.x,1f);assertEquals(270f,logo.center.y,1f)
                }
                if(screen=="import") {compose.onNodeWithText("77% · 2110 Channels").assertIsDisplayed();compose.onAllNodesWithTag("startup-percentage").assertCountEquals(1)}
                if(screen=="unknown") {compose.onNodeWithText("17 Channels").assertIsDisplayed();compose.onAllNodes(hasText("%",substring=true)).assertCountEquals(0)}
                val bitmap=image("${theme.name}-$screen")
                if(screen=="guide" && !ThemeRuntime.palette.midnight) {
                    val box=compose.onNodeWithTag("guide-program-2-$start").fetchSemanticsNode().boundsInRoot
                    val pixel=bitmap.getPixel((box.left+8).toInt(),(box.top+8).toInt())
                    val expected=ThemeRuntime.palette.grid
                    assertTrue("$theme grid red",kotlin.math.abs(android.graphics.Color.red(pixel)-expected.red*255)<20)
                    assertTrue("$theme grid green",kotlin.math.abs(android.graphics.Color.green(pixel)-expected.green*255)<20)
                    assertTrue("$theme grid blue",kotlin.math.abs(android.graphics.Color.blue(pixel)-expected.blue*255)<20)
                }
                bitmap.recycle()
            }
        }
    }
    @Test fun remoteThemeSelectorPersistsAllChoicesAndFallbackIsNewDefault() {
        compose.setContent {OpenTvTheme {app.opentv.ui.settings.AppSettingsScreen({})}}
        val constructor=AppSettings::class.java.getDeclaredConstructor(android.content.Context::class.java).apply{isAccessible=true}
        for(theme in ThemePreset.entries) {
            compose.onNodeWithText(theme.label).performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus){it()}
                .performKeyInput {keyDown(androidx.compose.ui.input.key.Key.DirectionCenter);keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)}
            compose.waitForIdle()
            assertEquals(theme,settings.zenoTheme.value);assertEquals(theme,ThemeRuntime.palette.preset)
            assertEquals(theme,constructor.newInstance(compose.activity).zenoTheme.value)
        }
        compose.activity.getSharedPreferences("opentv_settings",0).edit().putString("zeno_theme","unknown-future-value").commit()
        assertEquals(ThemePreset.BLACK_PURPLE,constructor.newInstance(compose.activity).zenoTheme.value)
    }
}
