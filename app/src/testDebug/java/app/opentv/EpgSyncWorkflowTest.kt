package app.opentv

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.opentv.data.db.OpenTvDatabase
import app.opentv.data.model.*
import app.opentv.data.remote.XtreamApi
import app.opentv.data.repo.EpgRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EpgSyncWorkflowTest {
    @Test fun `retired built in URL migrates in place while preserving disabled choice and history`() = runBlocking {
        source()
        val id = db.epgFeeds().insert(EpgFeed(name = "USA — epgshare01", url = "https://epgshare01.online/epgshare01/epg_ripper_US1.xml.gz", builtIn = true, enabled = false, lastSyncMillis = 42))
        repo.ensureFeeds()
        val feed = db.epgFeeds().all().first { it.id == id }
        assertTrue(feed.url!!.endsWith("US2.xml.gz")); assertFalse(feed.enabled); assertEquals(42L, feed.lastSyncMillis)
    }
    @Test fun `provider guide aliases precede colliding public aliases`() = runBlocking {
        source(); channel(1, "CNN")
        val provider = db.epgFeeds().insert(EpgFeed(name = "Provider", providerSourceId = 1))
        val external = db.epgFeeds().insert(EpgFeed(name = "Other", url = "https://guide.invalid/other"))
        db.epgAliases().upsertAll(listOf(EpgChannelAlias(provider, "provider.cnn", "CNN", "cnn"), EpgChannelAlias(external, "CNN.HD.us2", "CNN HD", "cnn")))
        db.programmes().upsertAll(listOf(Programme(feedId = provider, epgChannelId = "provider.cnn", title = "Provider fixture", startUtcMillis = now - 1000, endUtcMillis = now + 3600000),
            Programme(feedId = external, epgChannelId = "CNN.HD.us2", title = "Other fixture", startUtcMillis = now - 1000, endUtcMillis = now + 3600000)))
        assertEquals(1, repo.runMatcher().first)
        assertEquals("provider.cnn", db.channels().allForMatching().single().matchedEpgId)
    }
    @Test fun `manual assignment never silently falls back to a different automatic station`() = runBlocking {
        source(); channel(1, "CNN", manual = "chosen.by.user")
        val feed = db.epgFeeds().insert(EpgFeed(name = "Other", url = "https://guide.invalid/other"))
        db.epgAliases().upsertAll(listOf(EpgChannelAlias(feed, "CNN.HD.us2", "CNN HD", "cnn")))
        db.programmes().upsertAll(listOf(Programme(feedId = feed, epgChannelId = "CNN.HD.us2", title = "Other fixture", startUtcMillis = now, endUtcMillis = now + 3600000)))
        assertEquals(0, repo.runMatcher().first)
        assertEquals(listOf("chosen.by.user"), db.channels().allForMatching().single().epgCandidates)
    }
    private lateinit var db: OpenTvDatabase
    private var payload = ByteArray(0)
    private var fail = false
    private var requests = 0
    private val now = System.currentTimeMillis()
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        requests++
        if (fail) throw SocketTimeoutException("test timeout")
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(payload.toResponseBody("application/xml".toMediaType())).build()
    }.build()
    private lateinit var repo: EpgRepository
    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), OpenTvDatabase::class.java).allowMainThreadQueries().build()
        repo = EpgRepository(db.programmes(), db.epgFeeds(), db.epgAliases(), db.channels(), db.sources(), XtreamApi(client), client)
    }
    @After fun close() { db.close() }
    private suspend fun channel(id: Long, name: String, matched: String? = null, manual: String? = null) {
        db.channels().upsertAll(listOf(Channel(id = id, sourceId = 1, streamId = id.toString(), name = name,
            categoryId = null, logoUrl = null, epgChannelId = null, matchedEpgId = matched, epgOverrideId = manual,
            number = null, streamUrl = "file:///fixture.ts")))
    }
    private suspend fun source() {
        db.sources().insert(Source(id = 1, name = "Fixture playlist", kind = SourceKind.M3U, url = "https://example.invalid/playlist"))
        repo.ensureFeeds()
        // These tests supply their own guide payloads; the metadata-only playlist is not a real server.
        db.epgFeeds().all().filter { it.providerSourceId == 1L }.forEach { repo.setFeedEnabled(it.id, false) }
    }
    private fun stamp(t: Long) = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(t))
    @Test fun `cache retains all publisher future dates and stations without enlarging visible guide query`() = runBlocking {
        source()
        repeat(60) { channel(it + 1L, "Imported $it") }
        val feed = db.epgFeeds().insert(EpgFeed(name = "Complete schedule", url = "https://guide.invalid/all"))
        payload = buildString {
            append("<tv><channel id=\"later\"><display-name>Not imported yet</display-name></channel>")
            for (days in listOf(0, 8, 14, 30)) {
                val start = now + java.util.concurrent.TimeUnit.DAYS.toMillis(days.toLong())
                append("""<programme channel="later" start="${stamp(start)}" stop="${stamp(start + 3600000)}"><title>Day $days</title></programme>""")
            }
            append("</tv>")
        }.toByteArray()
        val result = repo.syncAll(now, force = true)
        assertEquals(1, result.feedsSucceeded)
        assertEquals(4, db.programmes().countForFeed(feed))
        assertEquals(listOf("Day 0", "Day 8", "Day 14", "Day 30"), db.programmes().upcoming("later", now - 1000, 10).map { it.title })
        assertTrue(repo.observeGuideWindow(now, now + 10800000).first().isEmpty())
        val requestsBefore = requests
        repo.syncAll(now + 23 * 3600000L, force = false)
        assertEquals("Automatic refresh must respect the 24-hour cache", requestsBefore, requests)
        fail = true
        repo.syncAll(now + 25 * 3600000L, force = false)
        assertEquals("A later failed refresh must retain every saved future date", 4, db.programmes().countForFeed(feed))
    }
    @Test fun `gzip refresh saves fallback assignments and replacement listings idempotently`() = runBlocking {
        source(); channel(1, "KCBS-DT")
        db.epgFeeds().insert(EpgFeed(name = "Fixture", url = "https://guide.invalid/fixture"))
        fun xml(title: String) = """<tv><channel id="kcbs.us"><display-name>KCBS</display-name></channel><programme channel="kcbs.us" start="${stamp(now - 60000)}" stop="${stamp(now + 3600000)}"><title>$title</title></programme></tv>"""
        fun gzip(text: String): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()
        payload = gzip(xml("First title"))
        val stages = mutableListOf<String>()
        val result = repo.syncAll(now, force = true, onProgress = { stages += it })
        assertEquals("Summary: $result; feeds: ${db.epgFeeds().enabled()}", 1, result.channelsMatched)
        assertEquals("Summary: $result", 1, result.fallbackMatched)
        assertEquals("kcbs.us", db.channels().allForMatching().single().matchedEpgId)
        assertTrue(stages.any { it.contains("Matching") })
        payload = gzip(xml("Updated title")); repo.syncAll(now + 1000, force = true)
        val listings = db.programmes().upcoming("kcbs.us", now, 10)
        assertEquals(1, listings.size); assertEquals("Updated title", listings.single().title)
    }
    @Test fun `failed download retains listings and manual assignment and reports retryable failure`() = runBlocking {
        source(); channel(1, "Unusual station", manual = "manual")
        val feed = db.epgFeeds().insert(EpgFeed(name = "Fixture", url = "https://guide.invalid/fixture", lastSyncMillis = now - 1000))
        db.programmes().upsertAll(listOf(Programme(feedId = feed, epgChannelId = "manual", title = "Saved show", startUtcMillis = now - 60000, endUtcMillis = now + 3600000)))
        fail = true
        val result = repo.syncAll(now, force = true)
        assertEquals(1, result.feedsFailed); assertEquals(1, result.channelsMatched)
        assertEquals(1, db.programmes().upcoming("manual", now, 10).size)
        assertEquals("manual", db.channels().allForMatching().single().epgOverrideId)
        val saved = db.epgFeeds().enabled().single()
        assertEquals(now - 1000, saved.lastSyncMillis); assertTrue(saved.lastResult.contains("timed out"))
    }
    @Test fun `expired or disabled guide data does not inflate matches or retain stale automatic ID`() = runBlocking {
        source(); channel(1, "ABC", matched = "stale")
        val feed = db.epgFeeds().insert(EpgFeed(name = "Disabled", url = "https://guide.invalid/disabled", enabled = false))
        db.programmes().upsertAll(listOf(Programme(feedId = feed, epgChannelId = "stale", title = "Hidden guide", startUtcMillis = now, endUtcMillis = now + 3600000)))
        db.epgAliases().upsertAll(listOf(EpgChannelAlias(feed, "stale", "ABC", "abc")))
        assertEquals(0, repo.runMatcher().first)
        assertTrue(db.programmes().upcoming("stale", now, 10).isEmpty())
        assertNull(db.channels().allForMatching().single().matchedEpgId)
        db.epgFeeds().setEnabled(feed, true)
        db.programmes().deleteForFeed(feed)
        db.programmes().upsertAll(listOf(Programme(feedId = feed, epgChannelId = "stale", title = "Yesterday", startUtcMillis = now - 7200000, endUtcMillis = now - 3600000)))
        assertEquals(0, repo.runMatcher().first)
    }
    @Test fun `plain M3U without declared XMLTV never receives a guessed Xtream guide URL`() = runBlocking {
        source(); repo.ensureFeeds()
        assertFalse(db.epgFeeds().forProvider(1)!!.enabled)
        val result = repo.syncAll(now, force = true)
        assertEquals(0, requests); assertEquals(0, result.feedsEnabled)
    }

    private fun repository(http: OkHttpClient) = EpgRepository(db.programmes(), db.epgFeeds(), db.epgAliases(), db.channels(), db.sources(), XtreamApi(http), http)
    private fun xmlGuide() = """<tv><channel id="CNN.HD.us2"><display-name>CNN HD</display-name></channel><programme channel="CNN.HD.us2" start="${stamp(now - 60000)}" stop="${stamp(now + 3600000)}"><title>Fixture News</title><desc>Explicit automated test data.</desc></programme></tv>"""

    @Test fun `missing M3U guide is discovered and split feeds isolate primary 404 from valid secondary`() = runBlocking {
        db.sources().insert(Source(id = 1, name = "M3U fixture", kind = SourceKind.M3U, url = "https://provider.invalid/lists/main.m3u"))
        channel(1, "CNN HD")
        val requested = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString(); requested += url
            val body = when (chain.request().url.encodedPath) {
                "/lists/main.m3u" -> "\uFEFF#EXTM3U tvg-url = '../missing.xml,https://provider.invalid/working.xml'\n"
                "/working.xml" -> xmlGuide()
                else -> "Not found"
            }
            val code = if (url.endsWith("missing.xml")) 404 else 200
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("Fixture")
                .body(body.toResponseBody("text/plain".toMediaType())).build()
        }.build()
        val summary = repository(http).syncAll(now, force = true)
        assertEquals(1, summary.feedsSucceeded); assertEquals(1, summary.feedsFailed)
        assertEquals(1, summary.channelsMatched)
        assertEquals("https://provider.invalid/missing.xml,https://provider.invalid/working.xml", db.sources().byId(1)!!.epgUrl)
        assertEquals(3, requested.size); assertTrue(requested.none { it.contains("xmltv.php") })
        assertEquals("Fixture News", db.programmes().upcoming("CNN.HD.us2", now, 10).single().title)
        assertTrue(db.epgFeeds().all().any { it.lastResult.contains("404") })
    }

    @Test fun `M3U without guide declaration reports missing metadata without requesting invented endpoint`() = runBlocking {
        db.sources().insert(Source(id = 1, name = "M3U fixture", kind = SourceKind.M3U, url = "https://provider.invalid/list.m3u"))
        channel(1, "CNN")
        payload = "#EXTM3U\n#EXTINF:-1,CNN\nhttps://provider.invalid/live.ts\n".toByteArray()
        val summary = repo.syncAll(now, force = true)
        assertEquals(1, requests); assertEquals(1, summary.feedsFailed)
        assertNull(db.sources().byId(1)!!.epgUrl)
        assertTrue(db.epgFeeds().forProvider(1)!!.lastResult.contains("declares no usable XMLTV URL"))
    }

    @Test fun `configured guide URL is authoritative and metadata adoption preserves other source fields`() = runBlocking {
        db.sources().insert(Source(id = 1, name = "Configured provider", kind = SourceKind.M3U, url = "https://provider.invalid/list.m3u", epgUrl = "https://provider.invalid/manual.xml"))
        payload = xmlGuide().toByteArray()
        val summary = repo.syncAll(now, force = true)
        assertEquals(1, summary.feedsSucceeded); assertEquals(1, requests)
        db.sources().adoptDeclaredEpgUrl(1, "https://other.invalid/guide.xml")
        assertEquals("https://provider.invalid/manual.xml", db.sources().byId(1)!!.epgUrl)
        assertEquals("Configured provider", db.sources().byId(1)!!.name)
    }

    @Test fun `exact populated TVG ID precedes a different provider alias match`() = runBlocking {
        source()
        db.channels().upsertAll(listOf(Channel(id = 1, sourceId = 1, streamId = "cnn", name = "CNN",
            categoryId = null, logoUrl = null, epgChannelId = "explicit.cnn", number = null, streamUrl = "file:///fixture.ts")))
        val provider = db.epgFeeds().insert(EpgFeed(name = "Provider", providerSourceId = 1))
        val explicitFeed = db.epgFeeds().insert(EpgFeed(name = "Explicit guide", url = "https://guide.invalid/explicit"))
        db.epgAliases().upsertAll(listOf(EpgChannelAlias(provider, "provider.cnn", "CNN", "cnn")))
        db.programmes().upsertAll(listOf(Programme(feedId = provider, epgChannelId = "provider.cnn", title = "Provider fixture", startUtcMillis = now, endUtcMillis = now + 3600000),
            Programme(feedId = explicitFeed, epgChannelId = "explicit.cnn", title = "Explicit fixture", startUtcMillis = now, endUtcMillis = now + 3600000)))
        assertEquals(1, repo.runMatcher().first)
        assertEquals("explicit.cnn", db.channels().allForMatching().single().matchedEpgId)
    }

    @Test fun `expired downloads report no usable listings instead of a successful empty update`() = runBlocking {
        source()
        db.epgFeeds().insert(EpgFeed(name = "Stale feed", url = "https://guide.invalid/stale"))
        payload = """<tv><programme channel="old" start="${stamp(now - 7200000)}" stop="${stamp(now - 3600000)}"><title>Expired Fixture</title></programme></tv>""".toByteArray()
        val summary = repo.syncAll(now, force = true)
        assertEquals(0, summary.feedsSucceeded); assertEquals(1, summary.feedsFailed)
        assertTrue(db.epgFeeds().enabled().single().lastResult.contains("no current or upcoming"))
        assertEquals(0L, db.epgFeeds().enabled().single().lastSyncMillis)
    }

    @Test fun `editing secondary provider feed changes only that URL and confirmed provider cleanup removes its feeds`() = runBlocking {
        source()
        val extra = EpgFeed(id = db.epgFeeds().insert(EpgFeed(name = "Extra", url = "https://guide.invalid/extra", providerSourceId = 1)), name = "Extra", url = "https://guide.invalid/extra", providerSourceId = 1)
        repo.replaceFeedUrl(extra, "https://guide.invalid/replacement")
        assertNull(db.sources().byId(1)!!.epgUrl)
        assertNotNull(db.epgFeeds().byUrl("https://guide.invalid/replacement"))
        repo.removeProviderFeeds(1)
        assertTrue(db.epgFeeds().all().none { it.providerSourceId == 1L })
        assertNotNull(db.sources().byId(1))
    }

    @Test fun `legacy relative EPG URL normalizes only when it equals the current playlist declaration`() = runBlocking {
        db.sources().insert(Source(id = 1, name = "Legacy fixture", kind = SourceKind.M3U, url = "https://provider.invalid/lists/main.m3u", epgUrl = "../guide.xml"))
        val requested = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requested += chain.request().url.toString()
            val text = if (chain.request().url.encodedPath.endsWith(".m3u")) "#EXTM3U url-tvg='../guide.xml'\n" else xmlGuide()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                .body(text.toResponseBody("text/plain".toMediaType())).build()
        }.build()
        assertEquals(1, repository(http).syncAll(now, force = true).feedsSucceeded)
        assertEquals("https://provider.invalid/guide.xml", db.sources().byId(1)!!.epgUrl)
        assertEquals(2, requested.size)
        db.sources().update(db.sources().byId(1)!!.copy(epgUrl = "manual-relative.xml"))
        val second = repository(http).syncAll(now + 1000, force = true)
        assertEquals(1, second.feedsFailed)
        assertEquals("manual-relative.xml", db.sources().byId(1)!!.epgUrl)
        assertTrue(db.epgFeeds().forProvider(1)!!.lastResult.contains("setting was kept"))
        assertEquals(1, db.programmes().upcoming("CNN.HD.us2", now, 10).size)
    }
}
