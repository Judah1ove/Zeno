package app.opentv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.AppSettings
import app.opentv.data.model.*
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.channels.*
import app.opentv.ui.theme.*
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
class UiCustomizationTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val settings get()=AppSettings.get(compose.activity)
    private val imageFile get()=File(ApplicationProvider.getApplicationContext<Application>().cacheDir,"phase2-fixture.png")
    private val start=1_800_000_000_000L
    private val rows=(1L..100L).map { id ->
        val channel=Channel(id=id,sourceId=1,streamId="$id",name="Channel $id",number=id.toInt(),categoryId=null,logoUrl=null,epgChannelId="c$id",streamUrl="file:///unused")
        val programmes=(0..15).map { n -> Programme(feedId=1,epgChannelId="c$id",title="Programme $id-$n",iconUrl=imageFile.toURI().toString(),description="Programme description with metadata retained in every layout.",startUtcMillis=start+n*1_800_000L,endUtcMillis=start+(n+1)*1_800_000L) }
        ChannelsViewModel.Row(channel,listOf(channel),programmes[0],programmes[1],programmes)
    }
    @Before fun reset(){
        AppSettings::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)
        app.opentv.core.ServiceLocator::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)
        compose.activity.window.setFlags(1024,1024)
        compose.activity.window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        settings.setUiSize(AppSettings.UiSize.REGULAR);settings.setPosterOrientation(AppSettings.PosterOrientation.VERTICAL)
        val bitmap=Bitmap.createBitmap(240,360,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap);canvas.drawColor(android.graphics.Color.rgb(10,35,65))
        val paint=android.graphics.Paint().apply {color=android.graphics.Color.CYAN;textSize=30f}
        canvas.drawText("ZENO",40f,150f,paint);canvas.drawText("FIXTURE",40f,200f,paint)
        imageFile.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @After fun restore(){
        settings.setUiSize(AppSettings.UiSize.REGULAR);settings.setPosterOrientation(AppSettings.PosterOrientation.VERTICAL)
        AppSettings::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)
        app.opentv.core.ServiceLocator::class.java.getDeclaredField("instance").apply {isAccessible=true}.set(null,null)
    }
    private fun capture(name:String) {
        System.getenv("ZENO_SCREENSHOT_DIR")?.let { dir -> compose.runOnIdle {
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(dir,"phase2-$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        } }
    }
    @Test fun eightLayoutsKeepFocusIncreaseRowsAndPreserveArtworkRatios() {
        var selected=1L;var tunes=0;var anchor=start
        compose.setContent {
            val size by settings.uiSize.collectAsState()
            OpenTvTheme(uiSize=size) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val headerHeight=guideHeaderHeight(constraints.maxHeight)
                    Column {
                        GuidePreview(rows[0],rows[0].now,start,{tunes++},null,
                            modifier=Modifier.height(headerHeight))
                        GuideGrid(rows,start,null,{tunes++},{selected=it.primary.id},
                            nowMillis=start,restoreTimeMillis=start,onTimeAnchor={anchor=it},modifier=Modifier.weight(1f))
                    }
                }
            }
        }
        var previousRows=0
        var firstRows=0
        val metrics=mutableListOf<String>()
        val overlaps=mutableListOf<String>()
        AppSettings.UiSize.entries.forEach { size ->
            compose.runOnIdle {settings.setUiSize(size)}
            compose.waitForIdle()
            // A real remote repeat sequence must keep logical selection and time at every size.
            compose.onNodeWithTag("guide-program-$selected-${start}").performKeyInput {
                keyDown(androidx.compose.ui.input.key.Key.DirectionDown);keyUp(androidx.compose.ui.input.key.Key.DirectionDown)
            }
            compose.waitForIdle()
            val current=selected
            val node=compose.onNodeWithTag("guide-program-$current-${start}")
            node.assertIsFocused()
            val channels=compose.onAllNodes(SemanticsMatcher("channel") {
                it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag){""}.startsWith("guide-channel-")
            }).fetchSemanticsNodes().count {it.boundsInRoot.top>=0 && it.boundsInRoot.bottom<=540f}
            assertTrue("Progressively more rows ($size): $channels > $previousRows",channels>=previousRows)
            previousRows=channels
            if(size==AppSettings.UiSize.REGULAR) firstRows=channels
            AppSettings.PosterOrientation.entries.forEach { orientation ->
                compose.runOnIdle {settings.setPosterOrientation(orientation)}
                compose.waitForIdle()
                val artwork=compose.onNodeWithTag("guide-programme-artwork").fetchSemanticsNode().boundsInRoot
                val preview=compose.onNodeWithTag("guide-preview-video").fetchSemanticsNode().boundsInRoot
                val branding=compose.onNodeWithContentDescription("XENO TV").fetchSemanticsNode().boundsInRoot
                if(artwork.top<branding.bottom) overlaps+="$size $orientation artwork=$artwork branding=$branding"
                val ratio=if(orientation==AppSettings.PosterOrientation.VERTICAL) 2f/3f else 16f/9f
                assertEquals("$size $orientation",ratio,artwork.width/artwork.height,.025f)
                if(orientation==AppSettings.PosterOrientation.HORIZONTAL) assertTrue(artwork.width<preview.width*.65f)
                node.assertIsFocused();assertEquals(current,selected);assertEquals(start,anchor);assertEquals(0,tunes)
                capture("${size.name}-${orientation.name}")
            }
            metrics+="${size.name}: $channels channel rows"
        }
        assertTrue("Smaller Guide shows more rows",previousRows>firstRows)
        compose.runOnIdle {settings.setUiSize(AppSettings.UiSize.REGULAR)}
        compose.waitForIdle()
        compose.onNodeWithTag("guide-program-$selected-${start}").assertIsFocused()
        System.getenv("ZENO_SCREENSHOT_DIR")?.let {File(it,"density-metrics.txt").writeText(metrics.joinToString("\n"))}
        assertTrue("Artwork must stay below branding: ${overlaps.joinToString()}",overlaps.isEmpty())
    }
    @Test fun touchSizeGestureCommitsOnlyItsFinalSizeWithoutGlobalLayoutFeedback() {
        compose.setContent { val size by settings.uiSize.collectAsState(); OpenTvTheme(uiSize=size) {
            app.opentv.ui.settings.AppSettingsScreen({})
        } }
        val slider=compose.onNodeWithTag("ui-scale-slider").performScrollTo()
        val before=slider.fetchSemanticsNode().boundsInRoot
        slider.performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width*.08f,center.y))
            moveTo(androidx.compose.ui.geometry.Offset(width*.5f,center.y),100)
        }
        compose.runOnIdle { assertEquals(AppSettings.UiSize.REGULAR,settings.uiSize.value) }
        assertEquals(before,slider.fetchSemanticsNode().boundsInRoot)
        slider.performTouchInput {moveTo(androidx.compose.ui.geometry.Offset(width*.92f,center.y),100)}
        compose.runOnIdle { assertEquals(AppSettings.UiSize.REGULAR,settings.uiSize.value) }
        slider.performTouchInput {up()}
        compose.runOnIdle { assertEquals(AppSettings.UiSize.DENSE,settings.uiSize.value) }
        assertEquals(before,slider.fetchSemanticsNode().boundsInRoot)
    }
    @Test fun settingsAreRemoteSelectableAndSurviveSettingsReload() {
        compose.setContent { val size by settings.uiSize.collectAsState(); OpenTvTheme(uiSize=size) {
            app.opentv.ui.settings.AppSettingsScreen({})
        } }
        compose.onNodeWithTag("ui-scale-slider").performScrollTo()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
            .performKeyInput { repeat(5) { keyDown(androidx.compose.ui.input.key.Key.DirectionRight);keyUp(androidx.compose.ui.input.key.Key.DirectionRight) } }
        compose.waitForIdle();assertEquals(AppSettings.UiSize.DENSE,settings.uiSize.value)
        compose.onNodeWithText("Horizontal (16:9)").performScrollTo()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
            .performKeyInput {keyDown(androidx.compose.ui.input.key.Key.DirectionCenter);keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)}
        assertEquals(AppSettings.PosterOrientation.HORIZONTAL,settings.posterOrientation.value)
        assertEquals("Size must remain selected after orientation change",AppSettings.UiSize.DENSE,settings.uiSize.value)
        val stored=compose.activity.applicationContext.getSharedPreferences("opentv_settings",0).getString("ui_size",null)
        assertEquals("Persisted size before reload","DENSE",stored)
        val constructor=AppSettings::class.java.getDeclaredConstructor(android.content.Context::class.java).apply {isAccessible=true}
        val reloaded=constructor.newInstance(compose.activity)
        assertEquals(AppSettings.UiSize.DENSE,reloaded.uiSize.value)
        assertEquals(AppSettings.PosterOrientation.HORIZONTAL,reloaded.posterOrientation.value)
        capture("settings")
    }
    @Test fun regularUsesUnchangedDeviceDensityAndUnknownPreferencesFallBack() {
        var original=0f;var actual=0f
        compose.setContent { original=LocalDensity.current.density; OpenTvTheme { actual=LocalDensity.current.density } }
        compose.runOnIdle {assertEquals(original,actual,0f)}
        val prefs=compose.activity.getSharedPreferences("opentv_settings",0)
        prefs.edit().putString("ui_size","future-value").putString("poster_orientation","future-value").commit()
        val constructor=AppSettings::class.java.getDeclaredConstructor(android.content.Context::class.java).apply {isAccessible=true}
        val reloaded=constructor.newInstance(compose.activity)
        assertEquals(AppSettings.UiSize.REGULAR,reloaded.uiSize.value)
        assertEquals(AppSettings.PosterOrientation.VERTICAL,reloaded.posterOrientation.value)
    }
}
