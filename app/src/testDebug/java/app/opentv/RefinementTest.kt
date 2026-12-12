package app.opentv

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.*
import app.opentv.data.model.Channel
import app.opentv.ui.ChannelsViewModel
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class RefinementTest {
    private val app get()=ApplicationProvider.getApplicationContext<Application>()
    @Before fun reset() {
        app.getSharedPreferences("opentv_settings",0).edit().clear().commit()
        AppSettings::class.java.getDeclaredField("instance").apply {isAccessible=true;set(null,null)}
    }
    @Test fun allThemesSwitchTheActualPhoneAndTvLauncherComponents() = checkLaunchers()
    @Test fun legacyComponentSwitchSequenceLeavesOneLauncherEntry() = checkLaunchers(legacy=true)
    private fun checkLaunchers(legacy:Boolean=false) {
        val settings=AppSettings.get(app)
        for(theme in ThemePreset.entries + ThemePreset.BLACK_PURPLE) {
            val sdk=android.os.Build.VERSION.SDK_INT
            try {
                if(legacy) org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.VERSION::class.java,"SDK_INT",28)
                settings.setZenoTheme(theme)
            } finally { if(legacy) org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.VERSION::class.java,"SDK_INT",sdk) }
            val expected=LauncherIcons.component(app,LauncherIcons.variant(theme))
            for(category in listOf(Intent.CATEGORY_LAUNCHER,Intent.CATEGORY_LEANBACK_LAUNCHER)) {
                val entries=app.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(app.packageName),0)
                assertEquals("$theme $category",listOf(expected.className),entries.map {it.activityInfo.name})
                val info=entries.single().activityInfo
                assertEquals("app.opentv.MainActivity",info.targetActivity)
                assertEquals(app.resources.getIdentifier("launcher_${LauncherIcons.variant(theme).lowercase()}","mipmap",app.packageName),info.icon)
                assertEquals(app.resources.getIdentifier("banner_${LauncherIcons.variant(theme).lowercase()}","drawable",app.packageName),info.banner)
                assertNotNull(info.loadIcon(app.packageManager))
                val reopen=Intent(Intent.ACTION_MAIN).addCategory(category).setComponent(expected)
                assertEquals(expected.className,app.packageManager.resolveActivity(reopen,0)?.activityInfo?.name)
            }
            // The decoder-owning activity itself must always stay enabled and explicitly launchable.
            val main=android.content.ComponentName(app.packageName,"app.opentv.MainActivity")
            assertTrue(app.packageManager.getComponentEnabledSetting(main)!=PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
            assertNotNull(app.packageManager.resolveActivity(Intent().setComponent(main),0))
        }
    }
    @Test fun originalVectorRendersFourGradientIconsAndExportsLegacyRasterFallbacks() {
        for(name in LauncherIcons.variants.map {it.lowercase()}) {
            val drawable=app.getDrawable(app.resources.getIdentifier("launcher_${name}_foreground","drawable",app.packageName))!!
            for((density,pixels) in listOf("mdpi" to 48,"hdpi" to 72,"xhdpi" to 96,"xxhdpi" to 144,"xxxhdpi" to 192)) {
                val bitmap=android.graphics.Bitmap.createBitmap(pixels,pixels,android.graphics.Bitmap.Config.ARGB_8888)
                val canvas=android.graphics.Canvas(bitmap)
                canvas.scale(pixels/72f,pixels/72f);canvas.translate(-18f,-18f)
                drawable.setBounds(0,0,108,108);drawable.draw(canvas)
                val colors=IntArray(pixels*pixels);bitmap.getPixels(colors,0,pixels,0,0,pixels,pixels)
                assertTrue("$name gradient",colors.filter {android.graphics.Color.alpha(it)>240}.toSet().size>32)
                assertEquals(0,android.graphics.Color.alpha(bitmap.getPixel(0,0)))
                System.getenv("ZENO_SCREENSHOT_DIR")?.let {directory ->
                    java.io.File(directory,"icon-$name-$density.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
                }
                bitmap.recycle()
            }
        }
    }
    private fun row(id:Long,name:String,number:Int?=null)=ChannelsViewModel.Row(
        Channel(id=id,sourceId=1,streamId="$id",name=name,categoryId="news",logoUrl=null,epgChannelId=null,number=number,streamUrl="https://fixture.invalid/$id"),
        emptyList(),null,null,emptyList()).let {it.copy(variants=listOf(it.primary))}
    @Test fun sixSortsAreStablePersistedAndDoNotMutateProviderRowsOrNumbers() {
        val original=listOf(row(1,"Zulu",4),row(2,"alpha",2),row(3,"Beta"),row(4,"alpha",1))
        val stats=mapOf(1L to AppSettings.ViewingStat(100,3),3L to AppSettings.ViewingStat(200,1))
        fun ids(sort:ChannelSort)=sortGuideRows(original,sort,stats).map {it.primary.id}
        assertEquals(listOf(1L,2L,3L,4L),ids(ChannelSort.PLAYLIST))
        assertEquals(listOf(2L,4L,3L,1L),ids(ChannelSort.AZ))
        assertEquals(listOf(1L,3L,2L,4L),ids(ChannelSort.ZA))
        assertEquals(listOf(4L,2L,1L,3L),ids(ChannelSort.NUMBER))
        assertEquals(listOf(3L,1L,2L,4L),ids(ChannelSort.RECENT))
        assertEquals(listOf(1L,3L,2L,4L),ids(ChannelSort.FREQUENT))
        assertEquals(original,sortGuideRows(original,ChannelSort.RECENT,emptyMap()))
        assertEquals(listOf(1L,4L),sortGuideRows(listOf(original[0],original[3]),ChannelSort.FREQUENT,stats).map {it.primary.id})
        val settings=AppSettings.get(app)
        assertEquals(ChannelSort.PLAYLIST,settings.channelSort.value)
        for(sort in ChannelSort.entries) {
            settings.setChannelSort(sort)
            AppSettings::class.java.getDeclaredField("instance").apply {isAccessible=true;set(null,null)}
            assertEquals(sort,AppSettings.get(app).channelSort.value)
        }
        assertEquals(listOf(4,2,null,1),original.map {it.primary.number})
    }
    @Test fun viewingStatisticsUseOnlyRecordedSuccessfulVisitsAndSurviveReload() {
        val settings=AppSettings.get(app)
        assertTrue(settings.viewingStats.value.isEmpty())
        settings.recordChannelViewed(5,100);settings.recordChannelViewed(6,200);settings.recordChannelViewed(5,300)
        AppSettings::class.java.getDeclaredField("instance").apply {isAccessible=true;set(null,null)}
        val stats=AppSettings.get(app).viewingStats.value
        assertEquals(AppSettings.ViewingStat(300,2),stats[5]);assertEquals(AppSettings.ViewingStat(200,1),stats[6])
    }
    @Test fun guideLabelsKeepCompatibilityButEachStepChangesDensityByOnlyThreePercent() {
        assertEquals(listOf("100%","90%","80%","70%","60%","50%"),AppSettings.UiSize.entries.map {it.label})
        AppSettings.UiSize.entries.forEachIndexed { index,size -> assertEquals(1f-index*.03f,size.scale,.00001f) }
    }
}
