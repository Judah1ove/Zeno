package app.opentv

import app.opentv.data.model.Source
import app.opentv.data.model.SourceKind
import app.opentv.data.remote.XtreamApi
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class XtreamEpgUrlTest {
    @Test fun `Zeno updater rejects inherited OpenTV releases and external assets`() {
        assertEquals("Judah1ove/Zeno", app.opentv.update.UpdateChecker.REPO_SLUG)
        assertFalse(app.opentv.update.UpdateChecker.isZenoArtifact("opentv.apk", "https://github.com/Judah1ove/Zeno/releases/download/v1/opentv.apk"))
        assertFalse(app.opentv.update.UpdateChecker.isZenoArtifact("zeno.apk", "https://github.com/opentvproject/opentv/releases/download/v1/zeno.apk"))
        assertTrue(app.opentv.update.UpdateChecker.isZenoArtifact("Zeno-tv.apk", "https://github.com/Judah1ove/Zeno/releases/download/v1/Zeno-tv.apk"))
    }
    private val api = XtreamApi(OkHttpClient())
    private fun source(url: String) = Source(name = "Fixture", kind = SourceKind.XTREAM, url = url, username = "a+b", password = "p&x")
    @Test fun `EPG endpoint preserves provider directory and encodes credentials once`() {
        val url = api.epgUrl(source("https://example.invalid/panel/"))
        assertEquals("/panel/xmltv.php", url.encodedPath)
        assertEquals("a+b", url.queryParameter("username")); assertEquals("p&x", url.queryParameter("password"))
    }
    @Test fun `full API address and old query do not duplicate path or credentials`() {
        val url = api.epgUrl(source("https://example.invalid/panel/player_api.php?username=old&password=old"))
        assertEquals("/panel/xmltv.php", url.encodedPath)
        assertEquals(listOf("a+b"), url.queryParameterValues("username"))
    }
    @Test fun `explicit provider XMLTV URL is used exactly`() {
        val url = "https://guide.invalid/custom.xml?key=test"
        assertEquals(url, api.epgUrl(source("https://example.invalid").copy(epgUrl = url)).toString())
    }
    @Test(expected = Exception::class) fun `plain playlist without XMLTV never guesses provider endpoint`() {
        api.epgUrl(source("https://example.invalid/playlist.m3u").copy(kind = SourceKind.M3U))
    }
}
