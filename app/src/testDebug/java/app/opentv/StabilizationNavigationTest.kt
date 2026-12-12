package app.opentv

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.ServiceLocator
import app.opentv.data.model.*
import app.opentv.player.LivePlaybackSession
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.channels.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w960dp-h540dp-land-mdpi",application=Application::class)
class StabilizationNavigationTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Before fun before(){ServiceLocator::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)}
    @After fun after(){before()}
    private fun channel(id:Long)=Channel(id=id,sourceId=1,streamId="$id",name="Channel $id",number=id.toInt(),categoryId=null,logoUrl=null,epgChannelId="c$id",streamUrl="file:///fixture-$id.ts")
    private fun prime(): Pair<ChannelsViewModel,LivePlaybackSession> {
        val app=ApplicationProvider.getApplicationContext<Application>();val graph=ServiceLocator.get(app)
        graph.settings.setGuidePreviewVideo(true)
        runBlocking(Dispatchers.IO){graph.database.clearAllTables();val source=graph.database.sources().insert(Source(name="Fixture",kind=SourceKind.M3U,url="https://example.invalid/list"));graph.database.channels().upsertAll(listOf(1L,205L).map {channel(it).copy(sourceId=source)})}
        val session=compose.runOnIdle {ViewModelProvider(compose.activity)[LivePlaybackSession::class.java]}
        val playing=runBlocking(Dispatchers.IO){graph.database.channels().byId(205)!!}
        compose.runOnIdle {runBlocking {session.tune(playing,false)};session.controller.player.volume=1f}
        return ChannelsViewModel(app) to session
    }
    @Test fun `vertical moves preserve absolute time through long shows gaps and asynchronous listings`() {
        val start=System.currentTimeMillis().let {it-it%1_800_000L};val time=start+150*60_000L
        fun show(title:String,minute:Int,length:Int)=Programme(feedId=1,epgChannelId="c",title=title,startUtcMillis=start+minute*60_000L,endUtcMillis=start+(minute+length)*60_000L)
        fun row(id:Long,shows:List<Programme>)=ChannelsViewModel.Row(channel(id),listOf(channel(id)),shows.firstOrNull(),null,shows)
        var rows by mutableStateOf(listOf(row(1,listOf(show("Long show",0,360))),row(2,listOf(show("Later show",600,30))),row(3,listOf(show("Short show",120,45)))))
        var observed=0L
        compose.setContent {ZenoGuideTheme {GuideGrid(rows,start,null,{},{},nowMillis=start,restoreTimeMillis=time,onTimeAnchor={observed=it},modifier=Modifier.size(960.dp,300.dp))}}
        compose.onNodeWithText("Long show").assertIsFocused().performKeyInput {pressKey(Key.DirectionDown)}
        val gap=compose.onNodeWithTag("guide-program-2-gap-$time")
        gap.assertIsFocused().assertIsDisplayed()
        compose.runOnIdle {assertEquals(time,observed)}
        gap.performKeyInput {pressKey(Key.DirectionDown)}
        compose.onNodeWithText("Short show").assertIsFocused()
        compose.runOnIdle {assertEquals(time,observed);rows=rows.toMutableList().apply {this[2]=row(3,listOf(show("Updated show",90,180)))}}
        compose.onNodeWithText("Updated show").assertIsFocused()
        compose.onNodeWithText("Updated show").performKeyInput {pressKey(Key.DirectionUp)}
        gap.assertIsFocused();compose.runOnIdle {assertEquals(time,observed)}
        gap.performKeyInput {pressKey(Key.DirectionRight)}
        compose.runOnIdle {assertEquals(time+1_800_000L,observed)}
    }
    @Test fun `asynchronous guide listings do not steal focus from an outside control`() {
        val start=System.currentTimeMillis().let {it-it%1_800_000L}
        fun row(title:String)=ChannelsViewModel.Row(channel(1),listOf(channel(1)),null,null,listOf(Programme(feedId=1,epgChannelId="c1",title=title,startUtcMillis=start,endUtcMillis=start+3600000)))
        var rows by mutableStateOf(listOf(row("Original")))
        compose.setContent {ZenoGuideTheme {Column {
            Button(onClick={},modifier=Modifier.testTag("outside")){Text("Settings")}
            GuideGrid(rows,start,null,{},{},nowMillis=start,modifier=Modifier.size(960.dp,300.dp))
        }}}
        compose.onNodeWithText("Original").assertIsFocused()
        compose.onNodeWithTag("outside").performSemanticsAction(SemanticsActions.RequestFocus){it()}
        compose.runOnIdle {rows=listOf(row("New listings"))}
        compose.onNodeWithTag("outside").assertIsFocused()
        compose.onNodeWithText("New listings").assertIsNotFocused()
    }
    @Test fun `disabled guide preview retains the playing channel for Back`() {
        val (vm,session)=prime();var resumed=0L;var exits=0
        ServiceLocator.get(ApplicationProvider.getApplicationContext<Application>()).settings.setGuidePreviewVideo(false)
        compose.setContent {ZenoGuideTheme {HomeScreen(true,true,false,{resumed=it.id},{},{},viewModel=vm,onRequestExit={exits++})}}
        compose.waitUntil(10000){compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("guide-program-1-gap").performKeyInput {pressKey(Key.Back)}
        compose.runOnIdle {assertEquals(205L,session.channelId);assertEquals(205L,resumed);assertEquals(0,exits)}
    }
    @Test fun `held Back opens collapsed sidebar and Up then OK alone opens Settings without tuning`() {
        val (vm,session)=prime();var opened=0;var tuned=0
        compose.setContent {ZenoGuideTheme {HomeScreen(true,true,false,{tuned++},{},{},viewModel=vm,onOpenSettings={opened++})}}
        compose.waitUntil(10000){compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
        val programme=compose.onNodeWithTag("guide-program-1-gap")
        programme.performSemanticsAction(SemanticsActions.RequestFocus){it()}
        programme.performKeyInput {keyDown(Key.Back);advanceEventTime(650);keyUp(Key.Back)}
        compose.onNodeWithTag("guide-folder-channels").assertIsFocused()
        compose.onNodeWithTag("guide-settings").assertDoesNotExist()
        compose.runOnIdle {assertEquals(0,opened);assertEquals(0,tuned);assertEquals(205L,session.channelId)}
        compose.onNodeWithTag("guide-folder-channels").performKeyInput {pressKey(Key.DirectionRight)}
        programme.assertIsFocused()
        programme.performKeyInput {keyDown(Key.Back);advanceEventTime(650);keyUp(Key.Back)}
        compose.onNodeWithTag("guide-folder-channels").assertIsFocused().performKeyInput {pressKey(Key.DirectionUp)}
        compose.onNodeWithTag("guide-sidebar-settings").assertIsFocused().performKeyInput {pressKey(Key.DirectionCenter)}
        compose.runOnIdle {assertEquals(1,opened);assertEquals(0,tuned)}
    }
    @Test fun `Settings return restores playing 205 rather than browsing 1 and Back resumes exact stream`() {
        val (vm,session)=prime();var settings by mutableStateOf(false);var resumed=0L
        val media=session.controller.player.currentMediaItem;val controller=session.controller
        compose.setContent {ZenoGuideTheme {
            if(!settings) HomeScreen(true,true,false,{resumed=it.id},{},{},viewModel=vm,onOpenSettings={settings=true})
            else Button(onClick={session.returnToGuide();settings=false}){Text("Close Settings")}
        }}
        compose.waitUntil(10000){compose.onAllNodesWithTag("guide-program-1-gap").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("guide-program-1-gap").performSemanticsAction(SemanticsActions.RequestFocus){it()}
        compose.onNodeWithTag("guide-program-1-gap").performKeyInput {keyDown(Key.Back);advanceEventTime(650);keyUp(Key.Back)}
        compose.onNodeWithTag("guide-folder-channels").assertIsFocused().performKeyInput {pressKey(Key.DirectionUp)}
        compose.onNodeWithTag("guide-sidebar-settings").assertIsFocused().performKeyInput {pressKey(Key.DirectionCenter)}
        compose.onNodeWithText("Close Settings").performClick()
        compose.waitUntil(10000){compose.onAllNodesWithTag("guide-program-205-gap").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("guide-program-205-gap").assertIsFocused().performKeyInput {pressKey(Key.Back)}
        compose.runOnIdle {assertEquals(205L,resumed);assertSame(controller,session.controller);assertSame(media,session.controller.player.currentMediaItem)}
    }
    @Test fun `double Back exit window is consumed and unrelated navigation cancels it`() {
        val (_,session)=prime()
        session.fullscreenBackAt=1000;assertTrue(session.consumeExitGesture(1300))
        assertFalse(session.consumeExitGesture(1301));session.fullscreenBackAt=1000
        assertFalse(session.consumeExitGesture(1500));session.fullscreenBackAt=1000
        session.clearExitGesture();assertFalse(session.consumeExitGesture(1100))
    }
}
