package app.opentv

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.ServiceLocator
import app.opentv.core.AppSettings
import app.opentv.data.model.*
import app.opentv.data.remote.XtreamApi
import app.opentv.data.repo.EpgRepository
import app.opentv.data.parser.ChannelNameNormalizer
import app.opentv.ui.ChannelsViewModel
import app.opentv.ui.channels.HomeScreen
import app.opentv.ui.channels.ZenoGuideTheme
import app.opentv.ui.settings.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

/** Opt-in network test: downloads publisher data; no schedules are manufactured. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RealEpgVerificationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun reset() { ServiceLocator::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null) }
    @Before fun setup() {
        reset()
        compose.activityRule.scenario.onActivity {
            it.window.setFlags(1024, 1024)
            it.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        }
    }
    @After fun cleanup() { reset() }
    @Test fun `real publisher XMLTV downloads imports matches and populates the existing native guide`() {
        val url = System.getenv("ZENO_LIVE_EPG_URL")
        Assume.assumeTrue("Set ZENO_LIVE_EPG_URL for explicit public network verification", !url.isNullOrBlank())
        val app = ApplicationProvider.getApplicationContext<Application>()
        val graph = ServiceLocator.get(app)
        graph.settings.setGuidePreviewVideo(false)
        graph.settings.setChannelLayout(AppSettings.ChannelLayout.GRID)
        val responses = mutableListOf<String>()
        val client = OkHttpClient.Builder().connectTimeout(25, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(4, TimeUnit.MINUTES).eventListener(object : EventListener() {
                override fun responseHeadersEnd(call: Call, response: Response) { responses += "${response.code} ${response.request.url}" }
            }).build()
        val repo = EpgRepository(graph.database.programmes(), graph.database.epgFeeds(), graph.database.epgAliases(),
            graph.database.channels(), graph.database.sources(), XtreamApi(client), client)
        val now = System.currentTimeMillis()
        val summary = runBlocking(Dispatchers.IO) {
            graph.database.clearAllTables()
            val source = graph.database.sources().insert(Source(name = "Real-guide validation channels", kind = SourceKind.M3U, url = "https://example.invalid/fixture.m3u"))
            val names = listOf("CNN HD", "ESPN HD", "AMC HD", "Fox News", "ESPN2 HD", "ESPNEWS HD", "Unmatched validation channel")
            graph.database.channels().upsertAll(names.mapIndexed { index, name ->
                val normalized = ChannelNameNormalizer.normalize(name)
                Channel(id = index + 1L, sourceId = source, streamId = index.toString(), name = "US| $name",
                    displayName = normalized.baseName, groupKey = normalized.groupKey, qualityLabel = normalized.qualityLabel,
                    categoryId = null, logoUrl = null, epgChannelId = if (index == 0) "CNN.HD.us2" else null,
                    number = index + 1, streamUrl = "file:///metadata-verification-only.ts")
            })
            repo.addCustomFeed("Retired endpoint (failure-isolation test)", "https://epgshare01.online/epgshare01/epg_ripper_US1.xml.gz")
            repo.addCustomFeed("US national — live publisher verification", url!!)
            repo.ensureFeeds()
            // Channel identities are metadata fixtures, not an accessible playlist/provider endpoint.
            graph.database.epgFeeds().all().filter { it.providerSourceId == source }.forEach { repo.setFeedEnabled(it.id, false) }
            repo.syncAll(now, force = true)
        }
        assertEquals("Actual responses: $responses; $summary", 1, summary.feedsSucceeded)
        assertEquals(1, summary.feedsFailed)
        assertTrue(summary.programmesWritten > 10_000)
        assertEquals(7, summary.channelsTotal)
        assertEquals("Actual matching result: $summary", 6, summary.channelsMatched)
        val stored = runBlocking(Dispatchers.IO) {
            graph.database.openHelper.readableDatabase.query("SELECT COUNT(*), COUNT(DISTINCT epgChannelId) FROM programmes").use {
                assertTrue(it.moveToFirst()); it.getInt(0) to it.getInt(1)
            }
        }
        assertTrue("Imported programmes must actually persist in Room", stored.first > 10_000)
        val programmes = runBlocking(Dispatchers.IO) { repo.observeNow(now).first() }
        assertTrue(programmes.any { it.description?.isNotBlank() == true })
        val channels = runBlocking(Dispatchers.IO) { graph.database.channels().allForMatching() }
        val ids = channels.flatMap { it.epgCandidates }.toSet()
        val shown = programmes.filter { it.epgChannelId in ids }
        assertTrue(shown.isNotEmpty())
        var guide by mutableStateOf(true)
        val vm = ChannelsViewModel(app)
        compose.setContent {
            if (guide) ZenoGuideTheme { HomeScreen(true, true, false, {}, {}, {}, viewModel = vm) }
            else SettingsHubScreen(onBack = {}, content = { section, done ->
                if (section == SettingsSection.GUIDE) EpgSettingsScreen(onBack = done, embedded = true)
            })
        }
        compose.waitUntil(20_000) { shown.any { compose.onAllNodesWithText(it.title).fetchSemanticsNodes().isNotEmpty() } }
        save("zeno-tweaks-real-guide.png")
        compose.runOnIdle { guide = false }
        compose.onNodeWithTag("update-guide-now").assertIsDisplayed()
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("7 scanned", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        save("zeno-tweaks-real-epg.png")
        System.getenv("ZENO_SCREENSHOT_DIR")?.let { dir ->
            val report = JSONObject().put("verifiedAtUtcMillis", now).put("feed", url)
                .put("scope", "Temporary seven-channel fixture with real public listings; not the user's private provider lineup")
                .put("programmesImported", summary.programmesWritten).put("channelsScanned", summary.channelsTotal)
                .put("programmesStored", stored.first).put("guideChannelIdsStored", stored.second)
                .put("channelsMatched", summary.channelsMatched).put("unmatched", summary.channelsTotal - summary.channelsMatched)
                .put("sourcesUpdated", summary.feedsSucceeded).put("sourcesFailed", summary.feedsFailed)
                .put("httpResponses", JSONArray(responses)).put("exampleProgrammeTitles", JSONArray(shown.take(4).map { it.title }))
                .put("exampleListings", JSONArray(shown.take(6).map { listing -> JSONObject()
                    .put("epgId", listing.epgChannelId).put("title", listing.title)
                    .put("startUtcMillis", listing.startUtcMillis).put("endUtcMillis", listing.endUtcMillis)
                    .put("hasDescription", !listing.description.isNullOrBlank()) }))
                .put("androidRuntimeLogs", JSONArray(org.robolectric.shadows.ShadowLog.getLogsForTag("EpgRepository").map { it.msg }))
            File(dir, "Zeno-Tweaks-EPG-Results.json").writeText(report.toString(2))
        }
    }
    private fun save(name: String) {
        System.getenv("ZENO_SCREENSHOT_DIR")?.let { dir -> compose.runOnIdle {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        } }
    }
}
