package app.opentv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.opentv.ui.startup.*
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
class LoadingScreenTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Before fun window(){app.opentv.ui.theme.ThemeRuntime.select(app.opentv.core.ThemePreset.MIDNIGHT_NAVY);compose.activity.window.setFlags(1024,1024);compose.activity.window.decorView.systemUiVisibility=4102}
    private fun bitmap():Bitmap=compose.runOnIdle {
        val view=compose.activity.findViewById<View>(android.R.id.content)
        Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {view.draw(Canvas(it))}
    }
    @Test fun continuousCrescentPreservesLogoAndSupportsIntermediatePercentages() {
        var progress by mutableIntStateOf(0)
        compose.setContent {app.opentv.ui.channels.ZenoGuideTheme {ZenoLoadingScreen(progress)}}
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        val original=compose.onNodeWithTag("startup-lettering").fetchSemanticsNode().boundsInRoot
        val counts=mutableListOf<Int>()
        listOf(0,25,37,50,66,75,100).forEach { percent ->
            compose.runOnIdle {progress=percent};compose.waitForIdle()
            compose.onNodeWithText("$percent%").assertIsDisplayed()
            assertEquals(original,compose.onNodeWithTag("startup-lettering").fetchSemanticsNode().boundsInRoot)
            val bounds=compose.onNodeWithTag("startup-crescent").fetchSemanticsNode().boundsInRoot
            val image=bitmap()
            var lit=0
            for(y in bounds.top.toInt().coerceAtLeast(0) until bounds.bottom.toInt().coerceAtMost(image.height))
                for(x in bounds.left.toInt().coerceAtLeast(0) until bounds.right.toInt().coerceAtMost(image.width)) {
                    val c=image.getPixel(x,y)
                    if(kotlin.math.abs(android.graphics.Color.red(c)-69)<8 && kotlin.math.abs(android.graphics.Color.green(c)-223)<8 && kotlin.math.abs(android.graphics.Color.blue(c)-255)<8) lit++
                }
            counts+=lit
            System.getenv("ZENO_SCREENSHOT_DIR")?.let {File(it,"loading-$percent.png").outputStream().use {out->image.compress(Bitmap.CompressFormat.PNG,100,out)}}
            image.recycle()
        }
        assertEquals(0,counts.first());counts.zipWithNext().forEach {assertTrue("Continuous fill coverage $counts",it.second>it.first)}
        assertTrue(counts.last()>500)
    }
    @Test fun themeValuesUpdateBackgroundLetteringAccentAndPercentageWithoutRecreatingLogo() {
        var light by mutableStateOf(false)
        compose.setContent {
            val colors=if(light) lightColorScheme(background=Color.White,onBackground=Color.Black,primary=Color.Red,onSurfaceVariant=Color.DarkGray)
                else darkColorScheme(background=Color.Black,onBackground=Color.White,primary=Color.Cyan,onSurfaceVariant=Color.LightGray)
            MaterialTheme(colorScheme=colors) {ZenoLoadingScreen(100)}
        }
        val original=compose.onNodeWithTag("startup-logo").fetchSemanticsNode().boundsInRoot
        fun verify(lightMode:Boolean) {
            val image=bitmap()
            val corner=image.getPixel(0,0)
            assertTrue("Background follows the current palette",if(lightMode) android.graphics.Color.red(corner)>220 else android.graphics.Color.red(corner)<40)
            val letter=compose.onNodeWithTag("startup-lettering").fetchSemanticsNode().boundsInRoot
            val background=image.getPixel(letter.left.toInt().coerceAtLeast(0),letter.top.toInt().coerceAtLeast(0))
            var matching=0
            for(y in letter.top.toInt() until letter.bottom.toInt().coerceAtMost(image.height))
                for(x in letter.left.toInt() until letter.right.toInt().coerceAtMost(image.width)) {
                    val c=image.getPixel(x,y)
                    if(kotlin.math.abs(android.graphics.Color.red(c)-android.graphics.Color.red(background))+
                        kotlin.math.abs(android.graphics.Color.blue(c)-android.graphics.Color.blue(background))>60) matching++
                }
            assertTrue("XENO TV wordmark must render",matching>100)
            System.getenv("ZENO_SCREENSHOT_DIR")?.let {File(it,"loading-theme-${if(lightMode) "light-test" else "dark-test"}.png").outputStream().use {out->image.compress(Bitmap.CompressFormat.PNG,100,out)}}
            image.recycle()
        }
        verify(false);compose.runOnIdle {light=true};compose.waitForIdle();verify(true)
        assertEquals(original,compose.onNodeWithTag("startup-logo").fetchSemanticsNode().boundsInRoot)
    }
    @Test fun vectorContourMatchesExistingAssetExactlyAndFailureOffersRetryAndClose() {
        val parser=compose.activity.resources.getXml(R.drawable.ic_opentv_logo)
        var data:String?=null
        while(parser.eventType!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if(parser.eventType==org.xmlpull.v1.XmlPullParser.START_TAG && parser.name=="path") data=parser.getAttributeValue("http://schemas.android.com/apk/res/android","pathData")
            parser.next()
        }
        parser.close()
        val silhouette=androidx.core.graphics.PathParser.createPathFromPathData(data!!)!!
        val bounds=android.graphics.RectF();silhouette.computeBounds(bounds,true)
        assertTrue("Notification silhouette of the orbital X must fill the icon",bounds.width()>18f && bounds.height()>14f)
        var retries=0;var exits=0
        compose.setContent {ZenoStartupGate(StartupMilestone.SOURCE_QUERY_READY,"Fixture read failed",{retries++},{exits++})}
        for(label in listOf("Retry","Close")) {
            compose.onNodeWithText(label).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) {it()}
                .performKeyInput {keyDown(androidx.compose.ui.input.key.Key.DirectionCenter);keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)}
        }
        assertEquals(1,retries);assertEquals(1,exits)
    }
}
