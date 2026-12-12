package app.opentv

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.opentv.data.model.*
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.channels.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Native Compose stress fixture; timings are host measurements, never TV frame-rate claims. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w960dp-h540dp-land-mdpi",application=Application::class)
class PerformanceGuideTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Test fun largeGuideRepeatAndCompositionBudget() {
        val start=1_800_000_000_000L
        val rows=(1L..2100L).map { id ->
            val channel=Channel(id=id,sourceId=1,streamId="$id",name="Channel $id",number=id.toInt(),categoryId=null,logoUrl=null,epgChannelId="c$id",streamUrl="file:///unused")
            val programmes=(0..47).map { n -> Programme(feedId=1,epgChannelId="c$id",title="Show $id-$n",startUtcMillis=start+n*1_800_000L,endUtcMillis=start+(n+1)*1_800_000L) }
            ChannelsViewModel.Row(channel,listOf(channel),programmes.first(),programmes[1],programmes)
        }
        var focused=0L;var tuned=0;var anchor=0L
        var displayedRows by mutableStateOf(rows)
        val began=System.nanoTime()
        compose.setContent {ZenoGuideTheme {GuideGrid(displayedRows,start,null,{tuned++},{focused=it.primary.id},onProgramme={_,_->tuned++},nowMillis=start,restoreTimeMillis=start,onTimeAnchor={anchor=it},modifier=Modifier.size(960.dp,300.dp))}}
        compose.waitForIdle()
        val initialMs=(System.nanoTime()-began)/1_000_000
        val cells=compose.onAllNodes(hasTestTagPrefix("guide-program-")).fetchSemanticsNodes().size
        // Real Android repeat events arriving before focus has settled: no release/repress.
        compose.runOnUiThread {
            repeat(60){n->compose.activity.dispatchKeyEvent(KeyEvent(100,100+n*8L,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN,n))}
            compose.activity.dispatchKeyEvent(KeyEvent(100,600,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_DOWN,0))
        }
        compose.waitForIdle()
        val afterBurst=focused
        val timelineLabels=compose.onAllNodes(hasTestTagPrefix("guide-time-")).fetchSemanticsNodes().size
        assertTrue("Only viewport timeline labels and overscan should exist: $timelineLabels",timelineLabels in 4..8)
        compose.onNodeWithTag("guide-row-$focused").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.IsTraversalGroup,true))
        compose.runOnIdle {assertEquals(0,tuned);assertEquals(start,anchor)}
        val output=System.getenv("ZENO_PERFORMANCE_DIR")
        if(output!=null) File(output).apply{mkdirs()}.resolve("guide-${System.getenv("ZENO_PERFORMANCE_PHASE") ?: "after"}.json").writeText("""{"channels":2100,"programmes":100800,"initialComposeHostMs":$initialMs,"composedProgrammeCells":$cells,"repeatBurstEvents":60,"focusedChannelAfterBurst":$afterBurst,"tunes":$tuned}""")
        if(System.getenv("ZENO_PERFORMANCE_PHASE")!="before") {
            assertTrue("60 repeats must advance logical selection, not keep targeting the old focused row: $afterBurst",afterBurst>=55)
            assertTrue("Only viewport programmes should be composed: $cells",cells<150)
            fun hold(code:Int,expectedDirection:Int) {
                var previous=focused
                repeat(100){batch ->
                    compose.runOnUiThread {
                        repeat(3){i->val n=batch*3+i;compose.activity.dispatchKeyEvent(KeyEvent(1000,1000+n*50L,KeyEvent.ACTION_DOWN,code,n))}
                        if(batch%10==0) displayedRows=displayedRows.toMutableList().apply {
                            val i=(focused.toInt()-1).coerceIn(indices)
                            this[i]=this[i].copy(programmes=this[i].programmes.map {it.copy(title=it.title+" refreshed")})
                        }
                    }
                    compose.waitForIdle()
                    assertTrue("Held input stopped at batch $batch ($previous -> $focused)", (focused-previous)*expectedDirection>0)
                    previous=focused
                }
                compose.runOnUiThread {compose.activity.dispatchKeyEvent(KeyEvent(1000,16000,KeyEvent.ACTION_UP,code,0))}
                compose.waitForIdle()
                assertEquals(previous,focused)
            }
            hold(KeyEvent.KEYCODE_DPAD_DOWN,1)
            hold(KeyEvent.KEYCODE_DPAD_UP,-1)
            val beforeReverse=focused
            compose.runOnUiThread {
                repeat(50){i->for(code in listOf(KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_UP)) {
                    compose.activity.dispatchKeyEvent(KeyEvent(20000,20000+i*20L,KeyEvent.ACTION_DOWN,code,0))
                    compose.activity.dispatchKeyEvent(KeyEvent(20000,20001+i*20L,KeyEvent.ACTION_UP,code,0))
                }}
            }
            compose.waitForIdle()
            assertEquals(beforeReverse,focused);assertEquals(0,tuned);assertEquals(start,anchor)
            output?.let {File(it,"guide-stress.json").writeText("""{"channels":2100,"downRepeatEvents":300,"upRepeatEvents":300,"simulatedHoldMillisEach":15000,"directionReversals":100,"concurrentListingReplacements":20,"stalls":0,"unintendedTunes":0,"timeAnchorPreserved":true,"physicalTV":false}""")}
        }
    }
    private fun hasTestTagPrefix(prefix:String)=SemanticsMatcher("tag starts with $prefix") {it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag){""}.startsWith(prefix)}
}

