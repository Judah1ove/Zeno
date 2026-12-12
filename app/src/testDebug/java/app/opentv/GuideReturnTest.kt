package app.opentv

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.compose.*
import app.opentv.core.ServiceLocator
import app.opentv.data.model.*
import app.opentv.player.LivePlaybackSession
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.channels.*
import app.opentv.ui.player.PlayerScreen
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], qualifiers="w960dp-h540dp-land-mdpi", application=Application::class)
class GuideReturnTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun reset() { ServiceLocator::class.java.getDeclaredField("instance").apply { isAccessible=true }.set(null,null) }
    @Before fun before() { reset() }
    @After fun after() { reset() }
    @Test fun `deep channel returns from fullscreen to programme without replacing the decoder or media item`() {
        val app=androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val graph=ServiceLocator.get(app)
        graph.settings.setGuidePreviewVideo(true)
        val now=System.currentTimeMillis()
        runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            val source=graph.database.sources().insert(Source(name="Fixture",kind=SourceKind.M3U,url="https://example.invalid/list"))
            graph.database.channels().upsertAll((1..146).map { i -> Channel(id=i.toLong(),sourceId=source,streamId="$i",name="Channel $i",displayName="Channel $i",categoryId=null,logoUrl=null,epgChannelId="c$i",number=i,streamUrl="file:///fixture-$i.ts",sortIndex=i) })
        }
        val vm=ChannelsViewModel(app).apply { guideFocusedChannelId=145 }
        var requested by mutableLongStateOf(145L)
        compose.setContent { ZenoGuideTheme {
            val nav=rememberNavController()
            NavHost(nav,startDestination="guide") {
                composable("guide") { HomeScreen(true,true,false,{ requested=it.id; nav.navigate("player") },{},{},viewModel=vm) }
                composable("player") { PlayerScreen(requested) { nav.popBackStack() } }
            }
        } }
        val target=compose.onNodeWithTag("guide-program-145-gap")
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("guide-program-145-gap").fetchSemanticsNodes().isNotEmpty() }
        target.assertIsDisplayed().assertIsFocused()
        val session=compose.runOnIdle { ViewModelProvider(compose.activity)[LivePlaybackSession::class.java] }
        compose.runOnIdle { assertEquals(0,session.controller.player.mediaItemCount) }
        target.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("fullscreen-player").assertIsDisplayed()
        compose.waitUntil(10_000) { compose.runOnIdle {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
            session.controller.player.mediaItemCount==1
        } }
        val media=compose.runOnIdle { session.controller.player.currentMediaItem }
        val controller=session.controller
        compose.onNodeWithText(compose.activity.getString(R.string.zeno_hold_ok)).assertDoesNotExist()
        compose.onNodeWithTag("fullscreen-player").performKeyInput { pressKey(Key.Back) }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("guide-program-145-gap").fetchSemanticsNodes().isNotEmpty() }
        target.assertIsDisplayed().assertIsFocused()
        compose.runOnIdle { assertEquals(145L,session.channelId); assertSame(media,session.controller.player.currentMediaItem) }
        compose.onNodeWithTag("guide-settings").assertDoesNotExist()
        target.performKeyInput { pressKey(Key.DirectionUp) }
        // There are earlier rows: Up remains programme navigation, rather than entering the channel column.
        compose.onNodeWithTag("guide-program-144-gap").assertIsFocused()
        compose.mainClock.advanceTimeBy(2500)
        compose.runOnIdle {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(2500))
            assertEquals(145L,session.channelId); assertSame(controller,session.controller)
            assertSame(media,session.controller.player.currentMediaItem)
            assertEquals(1f,session.controller.player.volume,.001f)
        }
        // A secondary control returns to the exact leaf, not an invisible focus group.
        compose.onRoot().performKeyInput {pressKey(Key.Menu)}
        compose.onNodeWithTag("guide-sidebar-settings").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus){it()}
        compose.onNodeWithTag("guide-sidebar-settings").performKeyInput{pressKey(Key.DirectionRight)}
        compose.onNodeWithTag("guide-program-144-gap").assertIsFocused().assertIsDisplayed()
        compose.onNodeWithTag("guide-channel-144").assert(SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsProperties.Focused))
        compose.onNodeWithTag("guide-program-144-gap").performKeyInput{pressKey(Key.DirectionCenter)}
        compose.waitUntil(10000){compose.runOnIdle {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
            session.channelId==144L
        }}
        compose.runOnIdle {assertSame(controller,session.controller);assertNotSame(media,session.controller.player.currentMediaItem)}
        compose.onNodeWithTag("fullscreen-player").performKeyInput{pressKey(Key.Back)}
        compose.waitUntil(15000){compose.onAllNodesWithTag("guide-program-144-gap").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("guide-program-144-gap").assertIsFocused()

    }
    @Test fun `fullscreen channel outside the active category widens the filter without first row retuning`() {
        val app=androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val graph=ServiceLocator.get(app);graph.settings.setGuidePreviewVideo(true)
        runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            val source=graph.database.sources().insert(Source(name="Fixture",kind=SourceKind.M3U,url="https://example.invalid/list"))
            graph.database.categories().upsertAll(listOf(Category(id="news",sourceId=source,name="News",kind=StreamKind.LIVE),Category(id="sports",sourceId=source,name="Sports",kind=StreamKind.LIVE)))
            graph.database.channels().upsertAll(listOf(1L,145L).map { id->Channel(id=id,sourceId=source,streamId="$id",name="Channel $id",categoryId=if(id==1L) "news" else "sports",logoUrl=null,epgChannelId=null,number=id.toInt(),streamUrl="file:///fixture-$id.ts") })
        }
        val vm=ChannelsViewModel(app).apply {selectCategory("news");guideFocusedChannelId=1}
        lateinit var navReference:androidx.navigation.NavHostController
        compose.setContent {ZenoGuideTheme {
            val nav=rememberNavController();SideEffect {navReference=nav}
            NavHost(nav,startDestination="guide") {
                composable("guide"){HomeScreen(true,true,false,{},{},{},viewModel=vm)}
                composable("player"){PlayerScreen(145){nav.popBackStack()}}
            }
        }}
        compose.waitUntil(15000){compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
        val session=compose.runOnIdle {ViewModelProvider(compose.activity)[LivePlaybackSession::class.java]}
        // Simulate a fullscreen destination opened outside the currently selected guide filter.
        compose.runOnIdle {session.fullscreen=true;navReference.navigate("player")}
        compose.waitUntil(10000){compose.runOnIdle {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
            session.channelId==145L && session.controller.player.currentMediaItem?.localConfiguration?.uri.toString().endsWith("fixture-145.ts")
        }}
        val media=compose.runOnIdle {session.controller.player.currentMediaItem}
        compose.onNodeWithTag("fullscreen-player").performKeyInput {pressKey(Key.Back)}
        compose.waitUntil(15000){compose.onAllNodesWithTag("guide-program-145-gap").fetchSemanticsNodes().isNotEmpty()}
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle {org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))}
        compose.onNodeWithTag("guide-program-145-gap").assertIsFocused().assertIsDisplayed()
        compose.runOnIdle {assertNull(vm.selectedCategory.value);assertEquals(145L,session.channelId);assertSame(media,session.controller.player.currentMediaItem)}
    }
    @Test fun `optional channel list mode restores a deep row instead of retuning the first channel`() {
        val rows=(1..146).map { i->
            val c=Channel(id=i.toLong(),sourceId=1,streamId="$i",name="Channel $i",number=i,categoryId=null,logoUrl=null,epgChannelId=null,streamUrl="file:///fixture.ts")
            ChannelsViewModel.Row(c,listOf(c),null,null,emptyList())
        }
        var focused:Long?=null
        compose.setContent {ZenoGuideTheme {ChannelList(rows,null,{}, {focused=it.primary.id},restoreChannelId=145,modifier=Modifier.size(960.dp,329.dp))}}
        compose.onNodeWithTag("guide-list-145").assertIsFocused().assertIsDisplayed()
        compose.runOnIdle {assertEquals(145L,focused)}
        compose.onNodeWithTag("guide-list-145").performKeyInput {pressKey(Key.DirectionUp)}
        compose.onNodeWithTag("guide-list-144").assertIsFocused()
    }
    @Test fun `channel list favourite control receives Right and OK without tuning its parent`() {
        val c=Channel(id=1,sourceId=1,streamId="1",name="Fixture",number=1,categoryId=null,logoUrl=null,epgChannelId=null,streamUrl="file:///fixture.ts")
        var tuned=0;var favourites=0
        compose.setContent {ZenoGuideTheme {ChannelList(listOf(ChannelsViewModel.Row(c,listOf(c),null,null,emptyList())),null,{tuned++},{},onToggleFavourite={favourites++},modifier=Modifier.size(960.dp,329.dp))}}
        compose.onNodeWithTag("guide-list-1").assertIsFocused().performKeyInput {pressKey(Key.DirectionRight)}
        val favourite=compose.onNodeWithContentDescription(compose.activity.getString(R.string.common_favourite))
        favourite.assertIsFocused().performKeyInput {pressKey(Key.DirectionCenter)}
        compose.runOnIdle {assertEquals(1,favourites);assertEquals(0,tuned)}
        favourite.performKeyInput {pressKey(Key.DirectionLeft)}
        compose.onNodeWithTag("guide-list-1").assertIsFocused().performKeyInput {pressKey(Key.DirectionCenter)}
        compose.runOnIdle {assertEquals(1,tuned)}
    }
    @Test fun `saved DVR option applies at the next intentional tune while guide return keeps its controller`() {
        val app=androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val graph=ServiceLocator.get(app);graph.settings.setLivePauseEnabled(false);graph.settings.setGuidePreviewVideo(true);graph.settings.setGuidePreviewSound(false)
        runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            val source=graph.database.sources().insert(Source(name="Fixture",kind=SourceKind.M3U,url="https://example.invalid/list"))
            graph.database.channels().upsertAll(listOf(Channel(id=1,sourceId=source,streamId="1",name="Channel 1",categoryId=null,logoUrl=null,epgChannelId=null,number=1,streamUrl="file:///fixture.ts")))
        }
        var guide by mutableStateOf(true)
        compose.setContent {ZenoGuideTheme {
            if(guide) HomeScreen(true,true,false,{},{},{},onOpenSettings={guide=false})
            else androidx.compose.material3.Button(onClick={graph.settings.setLivePauseEnabled(true);guide=true}) {androidx.compose.material3.Text("Apply DVR Setting")}
        }}
        val session=compose.runOnIdle{ViewModelProvider(compose.activity)[LivePlaybackSession::class.java]}
        val channel=runBlocking(Dispatchers.IO){graph.database.channels().byId(1)!!}
        compose.runOnIdle {runBlocking {session.tune(channel,false)}}
        val previous=session.controller
        compose.onRoot().performKeyInput {pressKey(Key.Menu)}
        compose.onNodeWithTag("guide-sidebar-settings").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus){it()}
        compose.onNodeWithTag("guide-sidebar-settings").performKeyInput{pressKey(Key.DirectionCenter)}
        compose.onNodeWithText("Apply DVR Setting").performClick()
        compose.runOnIdle {assertSame(previous,session.controller);runBlocking {session.tune(channel,false)}}
        compose.runOnIdle {assertNotSame(previous,session.controller)}
        compose.runOnIdle{assertEquals(0f,session.controller.player.volume,.001f);graph.settings.setLivePauseEnabled(false)}
    }
    @Test fun `saved captions off is applied to an existing shared fullscreen controller`() {
        val app=androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val graph=ServiceLocator.get(app);graph.settings.setSubtitlesEnabled(true)
        val session=compose.runOnIdle{ViewModelProvider(compose.activity)[LivePlaybackSession::class.java]}
        graph.settings.setSubtitlesEnabled(false)
        compose.setContent {ZenoGuideTheme{PlayerScreen(999){}}}
        compose.runOnIdle{assertTrue(session.controller.player.trackSelectionParameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_TEXT))}
    }
    @Test fun `reclaimed footer space shows more than six full height rows with programme default focus`() {
        val start=System.currentTimeMillis().let { it-it%1_800_000L }
        val rows=(1..10).map { i ->
            val c=Channel(id=i.toLong(),sourceId=1,streamId="$i",name="Channel $i",number=i,categoryId=null,logoUrl=null,epgChannelId="c$i",streamUrl="file:///fixture.ts")
            val p=Programme(feedId=1,epgChannelId="c$i",startUtcMillis=start,endUtcMillis=start+3_600_000,title="Programme $i")
            ChannelsViewModel.Row(c,listOf(c),p,null,listOf(p))
        }
        compose.setContent { ZenoGuideTheme { GuideGrid(rows,start,null,{},{},nowMillis=start,modifier=Modifier.size(960.dp,329.dp)) } }
        compose.onNodeWithText("Programme 1").assertIsFocused()
        val first=compose.onNodeWithTag("guide-channel-1").fetchSemanticsNode().boundsInRoot
        assertTrue(first.height >= 40f)
        compose.onNodeWithText("Programme 7").assertIsDisplayed()
    }
}
