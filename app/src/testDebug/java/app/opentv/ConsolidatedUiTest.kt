package app.opentv

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.*
import app.opentv.data.model.*
import app.opentv.ui.channels.HomeScreen
import app.opentv.ui.settings.*
import app.opentv.ui.theme.*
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
class ConsolidatedUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val graph get()=ServiceLocator.get(ApplicationProvider.getApplicationContext<Application>())
    @Before fun before() {
        AppSettings::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)
        ServiceLocator::class.java.getDeclaredField("instance").apply{isAccessible=true}.set(null,null)
        graph.settings.setUiSize(AppSettings.UiSize.REGULAR)
        graph.settings.setChannelSort(ChannelSort.PLAYLIST)
        graph.settings.setGuidePreviewVideo(false)
        compose.activity.window.setFlags(1024,1024)
        compose.activity.window.decorView.systemUiVisibility=4102
        runBlocking(Dispatchers.IO) {graph.database.clearAllTables()}
    }
    @After fun after() {graph.epgJobs.publish(graph.epgJobs.state.value.copy(running=false));graph.settings.setUiSize(AppSettings.UiSize.REGULAR)}
    private fun SemanticsNodeInteraction.ok()=performSemanticsAction(SemanticsActions.RequestFocus){it()}.performKeyInput{pressKey(Key.DirectionCenter)}
    private fun captureSidebar(name:String) {
        System.getenv("ZENO_SCREENSHOT_DIR")?.let {directory -> compose.runOnIdle {
            val manager=Class.forName("android.view.WindowManagerGlobal")
            val instance=manager.getDeclaredMethod("getInstance").invoke(null)
            val windows=manager.getDeclaredField("mViews").apply{isAccessible=true}.get(instance) as List<*>
            val popup=windows.filterIsInstance<android.view.View>().last {it.javaClass.name.endsWith("PopupLayout")}
            val bitmap=android.graphics.Bitmap.createBitmap(popup.width,popup.height,android.graphics.Bitmap.Config.ARGB_8888)
            val canvas=android.graphics.Canvas(bitmap)
            compose.activity.findViewById<android.view.View>(android.R.id.content).draw(canvas)
            popup.draw(canvas)
            java.io.File(directory,"consolidated-sidebar-$name.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }}
    }

    @Test fun onlyApprovedLogoFamiliesAreSharedAcrossTheSixThemes() {
        val original=listOf(androidx.compose.ui.graphics.Color(0xFF0055FF),androidx.compose.ui.graphics.Color(0xFF00C8F4),androidx.compose.ui.graphics.Color(0xFF9EF8FF))
        assertEquals(original,paletteFor(ThemePreset.MIDNIGHT_NAVY).logo)
        assertEquals(original,paletteFor(ThemePreset.GLOSSY_BLUE).logo)
        assertEquals(paletteFor(ThemePreset.RETRO_BLUE).logo,paletteFor(ThemePreset.LIGHT_BLUE).logo)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF5200BC),paletteFor(ThemePreset.BLACK_PURPLE).logo.first())
        assertEquals(androidx.compose.ui.graphics.Color(0xFFA60020),paletteFor(ThemePreset.BLACK_RED).logo.first())
    }

    @Test fun displayedPercentageTracksTheAnimatedCrescentRatherThanJumpingAhead() {
        var target by mutableIntStateOf(0)
        compose.setContent {OpenTvTheme {app.opentv.ui.startup.ZenoChannelLoadingScreen(ChannelLoadProgress(target,35))}}
        compose.onNodeWithText("0% · 35 Channels").assertIsDisplayed()
        compose.mainClock.autoAdvance=false
        compose.runOnIdle {target=100}
        var sawIntermediate=false
        repeat(16) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            val fraction=compose.onNodeWithTag("zeno-startup-loading").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo].current
            if(fraction>0 && fraction<1) sawIntermediate=true
            compose.onNodeWithText("${kotlin.math.round(fraction*100).toInt()}% · 35 Channels").assertExists()
        }
        assertTrue("Animation must expose intermediate fractions",sawIntermediate)
        compose.mainClock.autoAdvance=true
        compose.onNodeWithText("100% · 35 Channels").assertExists()
    }

    @Test fun sidebarSortChangesActualGuideRowsAndRetainsSelectedChannel() {
        runBlocking(Dispatchers.IO) {
            graph.database.sources().insert(Source(id=1,name="Fixture",kind=SourceKind.M3U,url="https://fixture.invalid"))
            graph.database.categories().upsertAll(listOf(Category("news",1,"News",StreamKind.LIVE),Category("sports",1,"Sports",StreamKind.LIVE)))
            graph.database.channels().upsertAll(listOf("Zulu","Alpha","Beta").mapIndexed { i,name -> Channel(id=i+1L,sourceId=1,streamId="$i",name=name,categoryId="news",logoUrl=null,epgChannelId=null,number=3-i,sortIndex=i,streamUrl="https://fixture.invalid/$i") } + Channel(id=4,sourceId=1,streamId="sports",name="Gamma",categoryId="sports",logoUrl=null,epgChannelId=null,number=4,sortIndex=3,streamUrl="https://fixture.invalid/4"))
        }
        val vm=app.opentv.ui.ChannelsViewModel(ApplicationProvider.getApplicationContext())
        compose.setContent {OpenTvTheme {HomeScreen(isTelevision=true,hasSources=true,onPlayChannel={},onAddSource={},onRefresh={},isSyncing=false,viewModel=vm)}}
        compose.waitUntil(10000) {compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
        var current=1L
        for(option in ChannelSort.entries) {
            compose.onNodeWithTag("guide-program-$current-gap").performSemanticsAction(SemanticsActions.RequestFocus){it()}.performKeyInput {pressKey(Key.Menu)}
            compose.onNodeWithTag("guide-folder-channels").ok()
            compose.onNodeWithTag("guide-manager").performScrollToNode(hasTestTag("guide-sort-channels"))
            compose.onNodeWithTag("guide-sort-channels").ok()
            val previous=graph.settings.channelSort.value
            val initial=compose.onNodeWithTag("channel-sort-${previous.name}")
            initial.assertIsFocused()
            System.getenv("ZENO_SCREENSHOT_DIR")?.let {directory -> compose.runOnIdle {
                val manager=Class.forName("android.view.WindowManagerGlobal")
                val instance=manager.getDeclaredMethod("getInstance").invoke(null)
                val windows=manager.getDeclaredField("mViews").apply{isAccessible=true}.get(instance) as List<*>
                val bitmap=android.graphics.Bitmap.createBitmap(960,540,android.graphics.Bitmap.Config.ARGB_8888)
                val canvas=android.graphics.Canvas(bitmap)
                windows.filterIsInstance<android.view.View>().forEach {view ->
                    val position=IntArray(2);view.getLocationOnScreen(position)
                    canvas.save();canvas.translate(position[0].toFloat(),position[1].toFloat());view.draw(canvas);canvas.restore()
                }
                java.io.File(directory,"channel-sort-${option.name}.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
                bitmap.recycle()
            }}
            if(option!=previous) initial.performKeyInput {repeat((option.ordinal-previous.ordinal+ChannelSort.entries.size)%ChannelSort.entries.size) {pressKey(Key.DirectionDown)}}
            compose.onNodeWithTag("channel-sort-${option.name}").assertIsFocused().performKeyInput {pressKey(Key.DirectionCenter)}
            compose.waitUntil(10000){graph.settings.channelSort.value==option}
            compose.onNodeWithTag("guide-program-$current-gap").assertIsFocused()
            assertEquals(option,vm.channelSort.value)
        }
        compose.runOnIdle {vm.selectCategory("news")}
        compose.waitUntil(10000){compose.runOnIdle {vm.categoryGroups.value.isNotEmpty()}}
        compose.waitUntil(10000){compose.runOnIdle {vm.rows.value.size==3}}
        assertEquals(listOf(1L,2L,3L),vm.rows.value.map {it.primary.id})
        compose.runOnIdle {
            graph.settings.recordChannelViewed(1,100);graph.settings.recordChannelViewed(1,100);graph.settings.recordChannelViewed(3,200)
        }
        val expected=mapOf(ChannelSort.PLAYLIST to listOf(1L,2L,3L),ChannelSort.AZ to listOf(2L,3L,1L),
            ChannelSort.ZA to listOf(1L,3L,2L),ChannelSort.NUMBER to listOf(3L,2L,1L),
            ChannelSort.RECENT to listOf(3L,1L,2L),ChannelSort.FREQUENT to listOf(1L,3L,2L))
        for(option in ChannelSort.entries) {
            compose.runOnIdle {vm.setChannelSort(option)}
            compose.waitUntil(10000){compose.runOnIdle {vm.rows.value.map {it.primary.id}==expected[option]}}
            compose.onNodeWithTag("guide-program-1-gap").assertIsFocused()
        }
        val original=runBlocking(Dispatchers.IO) {(1L..4L).map {graph.database.channels().byId(it)!!}}
        assertEquals(listOf(0,1,2,3),original.map {it.sortIndex});assertEquals(listOf(3,2,1,4),original.map {it.number})
    }

    @Test fun sixStepReversedSliderPersistsImmediatelyAndSettingsRemainReadable() {
        compose.setContent {val size by graph.settings.uiSize.collectAsState();OpenTvTheme(uiSize=size){AppSettingsScreen({})}}
        val slider=compose.onNodeWithTag("ui-scale-slider")
        slider.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus){it()}
        val height=slider.fetchSemanticsNode().boundsInRoot.height
        for((index,percent) in listOf(100,90,80,70,60,50).withIndex()) {
            if(index>0) slider.performKeyInput{pressKey(Key.DirectionRight)}
            assertEquals(1f-index*.03f,graph.settings.uiSize.value.scale,.00001f)
            compose.onNodeWithText("Guide Size · $percent%").assertExists()
            assertEquals(height,slider.fetchSemanticsNode().boundsInRoot.height,1f)
            assertEquals(graph.settings.uiSize.value.name,compose.activity.getSharedPreferences("opentv_settings",0).getString("ui_size",null))
        }
        slider.performKeyInput{pressKey(Key.DirectionLeft)}
        assertEquals(AppSettings.UiSize.SIXTY,graph.settings.uiSize.value)
        compose.onNodeWithText("Reset to 100%").performScrollTo().ok()
        assertEquals(AppSettings.UiSize.REGULAR,graph.settings.uiSize.value)
        compose.onNodeWithText("Done").assertDoesNotExist()
    }

    @Test fun sidebarStartsCollapsedFocusesChannelsAndPreservesGuideAtAllSixScalesAndThemes() {
        runBlocking(Dispatchers.IO) {
            graph.database.sources().insert(Source(id=1,name="Fixture",kind=SourceKind.M3U,url="file:///fixture"))
            graph.database.channels().upsertAll((1L..3).map {Channel(id=it,sourceId=1,streamId="$it",name="Fixture $it",categoryId=null,logoUrl=null,epgChannelId=null,number=it.toInt(),streamUrl="file:///fixture.ts")})
        }
        var opened=0;var tunes=0
        compose.setContent {val size by graph.settings.uiSize.collectAsState();OpenTvTheme(uiSize=size) {
            HomeScreen(true,true,false,{tunes++},{},{},onOpenSettings={opened++},appActions=listOf("Search","Refresh","VOD","Recordings","TV Guide").map {it to {}})
        }}
        compose.waitUntil(15000){compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
        val programme=compose.onNodeWithTag("guide-program-1-gap")
        for((index,size) in AppSettings.UiSize.entries.withIndex()) {
            compose.runOnIdle {graph.settings.setUiSize(size);graph.settings.setZenoTheme(ThemePreset.entries[index])}
            programme.performSemanticsAction(SemanticsActions.RequestFocus){it()}.performKeyInput{pressKey(Key.Menu)}
            val channels=compose.onNodeWithTag("guide-folder-channels")
            channels.assertIsFocused()
            assertEquals("Sidebar follows Guide density",280f*size.scale,compose.onNodeWithTag("guide-manager").fetchSemanticsNode().boundsInRoot.width,2f)
            captureSidebar("${ThemePreset.entries[index]}-${size.label}")
            compose.onNodeWithText("Favourites").assertDoesNotExist();compose.onNodeWithText("VOD").assertDoesNotExist()
            compose.onNodeWithTag("guide-settings").assertDoesNotExist()
            channels.performKeyInput{pressKey(Key.DirectionUp)}
            compose.onNodeWithTag("guide-sidebar-settings").assertIsFocused().performKeyInput{pressKey(Key.DirectionCenter)}
            assertEquals(index+1,opened)
            programme.performSemanticsAction(SemanticsActions.RequestFocus){it()}.performKeyInput{pressKey(Key.Menu)}
            channels.assertIsFocused().performKeyInput{pressKey(Key.DirectionCenter)}
            compose.onNode(hasText(compose.activity.getString(R.string.guide_all_channels)) and hasClickAction()).assertExists()
            compose.onNodeWithTag("guide-folder-tools").performScrollTo().ok()
            compose.onNodeWithTag("guide-manager").performScrollToNode(hasText("VOD"))
            compose.onNodeWithText("VOD").assertIsDisplayed()
            compose.onNodeWithText("VOD").performSemanticsAction(SemanticsActions.RequestFocus){it()}.performKeyInput{pressKey(Key.DirectionRight)}
            programme.assertIsFocused()
            programme.performKeyInput{pressKey(Key.Menu)}
            channels.assertIsFocused();compose.onNodeWithText("VOD").assertDoesNotExist()
            channels.performKeyInput{pressKey(Key.DirectionRight)}
            programme.assertIsFocused();assertEquals(0,tunes)
        }
    }

    @Test fun epgSourceControlsRemainUsableDuringAnUpdateAndFourthEnableExplainsLimit() {
        runBlocking(Dispatchers.IO) {for(i in 1..4) graph.database.epgFeeds().insert(EpgFeed(name="Fixture $i",url="https://fixture.invalid/$i",enabled=i<=3))}

        var show by mutableStateOf(true)
        compose.setContent {OpenTvTheme {CompositionLocalProvider(app.opentv.ui.components.LocalRemoteTextEntry provides true) {if(show) EpgSettingsScreen({},embedded=true) else Text("Outside Settings")}}}
        val list=compose.onNodeWithTag("epg-source-list")
        compose.waitUntil(10000){compose.onAllNodesWithText("EPG Sources: 3/3 Enabled").fetchSemanticsNodes().isNotEmpty()}
        compose.runOnIdle {graph.epgJobs.publish(graph.epgJobs.state.value.copy(running=true,message="Updating fixture"))}
        compose.onNodeWithTag("update-guide-now").assertIsNotEnabled()
        list.performScrollToNode(hasText("Fixture 4"));compose.onNodeWithText("Fixture 4").performClick()
        compose.waitUntil(10000){compose.onAllNodesWithText("Only three EPG sources",substring=true).fetchSemanticsNodes().isNotEmpty()}
        assertEquals(3,runBlocking(Dispatchers.IO){graph.database.epgFeeds().enabled().size})
        compose.mainClock.autoAdvance=false
        try {
            compose.onAllNodesWithText("URL").onFirst().assertIsEnabled().performClick()
            repeat(4){compose.mainClock.advanceTimeByFrame()}
            System.getenv("ZENO_SCREENSHOT_DIR")?.let {directory -> compose.activity.runOnUiThread {
                runCatching {
                    val manager=Class.forName("android.view.WindowManagerGlobal")
                    val instance=manager.getDeclaredMethod("getInstance").invoke(null)
                    val windows=manager.getDeclaredField("mViews").apply{isAccessible=true}.get(instance) as List<*>
                    val details=StringBuilder()
                    windows.filterIsInstance<android.view.View>().forEachIndexed {index,view ->
                        details.appendLine("${view.javaClass.name}: ${view.width}x${view.height}; layout=${view.isLayoutRequested}; focus=${view.hasFocus()}")
                        if(view.width>0 && view.height>0) {
                            val bitmap=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
                            view.draw(android.graphics.Canvas(bitmap))
                            java.io.File(directory,"epg-editor-window-$index.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
                            bitmap.recycle()
                        }
                    }
                    java.io.File(directory,"epg-editor-windows.txt").writeText(details.toString())
                }
            }}
            compose.waitUntil(10000) {
                compose.mainClock.advanceTimeByFrame()
                // Room's URL lookup resumes on Android's main looper, independently of the paused
                // Compose clock used here to avoid the editor cursor's continuous animation.
                compose.runOnIdle {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                }
                compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasSetTextAction()).assertIsEnabled()
            compose.onNodeWithText(compose.activity.getString(R.string.common_cancel)).performClick()
        } finally { compose.mainClock.autoAdvance=true }
        list.performScrollToNode(hasText(compose.activity.getString(R.string.epg_add_own)))
        compose.onNodeWithText(compose.activity.getString(R.string.epg_add_own)).assertIsEnabled()
        compose.runOnIdle {show=false}
        compose.onNodeWithText("Outside Settings").assertIsDisplayed()
        assertTrue(graph.epgJobs.state.value.running)
    }
}
