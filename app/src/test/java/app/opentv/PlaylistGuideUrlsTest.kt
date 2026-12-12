package app.opentv

import app.opentv.data.parser.M3uParser
import app.opentv.data.parser.PlaylistGuideUrls
import org.junit.Assert.*
import org.junit.Test

class PlaylistGuideUrlsTest {
    @Test fun `BOM single quotes and header whitespace retain the declared XMLTV URL`() {
        val parsed = M3uParser.parse("\uFEFF#EXTM3U X-TVG-URL = 'https://guide.example/feed.xml'\n", 1)
        assertEquals("https://guide.example/feed.xml", parsed.declaredEpgUrl)
    }
    @Test fun `tvg url header alias and unquoted values are accepted`() {
        assertEquals("https://guide.example/feed.xml", M3uParser.parse("#EXTM3U tvg-url=https://guide.example/feed.xml\n", 1).declaredEpgUrl)
    }
    @Test fun `relative declarations resolve against the final redirected playlist directory`() {
        assertEquals(listOf("https://provider.example/new/guide.xml?token=opaque%2Bvalue&region=us"),
            PlaylistGuideUrls.resolve("../guide.xml?token=opaque%2Bvalue&amp;region=us", "https://provider.example/new/lists/main.m3u"))
    }
    @Test fun `multiple declared URLs split without cutting commas inside a query token`() {
        assertEquals(listOf("https://a.example/guide.xml?token=a,b", "https://b.example/guide.xml"),
            PlaylistGuideUrls.absolute("https://a.example/guide.xml?token=a,b, https://b.example/guide.xml"))
    }
    @Test fun `manual invalid or unsupported schemes do not become guessed provider endpoints`() {
        assertTrue(PlaylistGuideUrls.absolute("xmltv.php").isEmpty())
        assertTrue(PlaylistGuideUrls.resolve("ftp://other.example/guide.xml", "https://provider.example/list.m3u").isEmpty())
    }
    @Test fun `empty preferred header does not hide another declared guide`() {
        val parsed = M3uParser.parse("\uFEFF #EXTM3U url-tvg=\"\" x-tvg-url='https://guide.example/feed.xml'\n", 1)
        assertEquals("https://guide.example/feed.xml", parsed.declaredEpgUrl)
    }
    @Test fun `unquoted header URLs preserve query commas and multiple declarations`() {
        val declaration = M3uParser.parse("#EXTM3U tvg-url=https://a.example/guide.xml?token=a,b,https://b.example/guide.xml\n", 1).declaredEpgUrl!!
        assertEquals(listOf("https://a.example/guide.xml?token=a,b", "https://b.example/guide.xml"), PlaylistGuideUrls.absolute(declaration))
    }
}
