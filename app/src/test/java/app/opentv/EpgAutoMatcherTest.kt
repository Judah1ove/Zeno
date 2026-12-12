package app.opentv

import app.opentv.data.repo.EpgAutoMatcher as M
import org.junit.Assert.*
import org.junit.Test

class EpgAutoMatcherTest {
    @Test fun `unique prefixes do not substitute separate network variants`() {
        assertNull(M.buildIndex(listOf("espn.us2" to "ESPN")).match(M.Input("US| ESPNClassic")))
        assertNull(M.buildIndex(listOf("cnbc.us2" to "CNBC")).match(M.Input("US| CNBCWorld")))
        assertNull(M.buildIndex(listOf("hallmarkmovies.us2" to "Hallmark Movies")).match(M.Input("US| Hallmark")))
    }
    @Test fun `actual AMC national and AMC Plus guide IDs remain distinct`() {
        val m = M.buildIndex(listOf("AMC.HD.us2" to "AMC HD", "AMC+.us2" to "AMC+"))
        assertEquals("AMC.HD.us2", m.match(M.Input("US| AMC HD", "AMC", "amc"))?.epgId)
        assertEquals("AMC+.us2", m.match(M.Input("US| AMC+", "AMC+", "amc"))?.epgId)
    }
    @Test fun `publisher numbered namespaces preserve country and local callsign identity`() {
        val m = M.buildIndex(listOf("WABC-DT.us_locals1" to "WABC-DT", "WABC-DT.uk1" to "WABC-DT"))
        assertEquals("WABC-DT.us_locals1", m.match(M.Input("US| WABC"))?.epgId)
        assertNull(m.match(M.Input("CA| WABC")))
    }
    @Test fun `quality and country decorations match exact aliases`() {
        val m = M.buildIndex(listOf("bbc.uk" to "BBC One HD"))
        assertEquals(M.Tier.EXACT, m.match(M.Input("UK| BBC ONE FHD"))?.tier)
    }
    @Test fun `word numbers and station suffixes use fallback`() {
        val m = M.buildIndex(listOf("bbc1.uk" to "BBC 1", "kcbs.us" to "KCBS"))
        assertEquals("bbc1.uk", m.match(M.Input("UK| BBC One"))?.epgId)
        assertEquals(M.Tier.FALLBACK, m.match(M.Input("KCBS-DT"))?.tier)
    }
    @Test fun `provider channel number can be removed but network digits stay meaningful`() {
        val m = M.buildIndex(listOf("cbs.us" to "CBS", "sports2.us" to "Sports 2"))
        assertEquals("cbs.us", m.match(M.Input("002 | CBS HD", number = 2))?.epgId)
        assertNull(m.match(M.Input("Sports 1")))
    }
    @Test fun `explicit provider ID wins and unavailable IDs fall back to names`() {
        val m = M.buildIndex(listOf("actual" to "CBS", "other" to "News"))
        assertEquals("other", m.match(M.Input("CBS", providerId = "other"))?.epgId)
        assertEquals("actual", m.match(M.Input("CBS", providerId = "missing"))?.epgId)
    }
    @Test fun `region resolves alias collisions without crossing countries`() {
        val m = M.buildIndex(listOf("cnn.us" to "CNN", "cnn.uk" to "CNN"))
        assertEquals("cnn.us", m.match(M.Input("US| CNN"))?.epgId)
        assertNull(m.match(M.Input("CNN")))
        assertNull(m.match(M.Input("CA| CNN")))
    }
    @Test fun `fallback ambiguity is refused and digits do not become prefixes`() {
        val m = M.buildIndex(listOf("one.uk" to "BBC 1", "another.uk" to "BBC 1", "ten.uk" to "BBC 10"))
        assertNull(m.match(M.Input("BBC One")))
        assertEquals("ten.uk", m.match(M.Input("BBC 10"))?.epgId)
    }
    @Test fun `fallback handles token order and diacritics without broad fuzzy guesses`() {
        val m = M.buildIndex(listOf("sport" to "Sport Québec", "other" to "Local News"))
        assertEquals("sport", m.match(M.Input("Quebec Sport"))?.epgId)
        assertNull(m.match(M.Input("Sports Premium")))
    }
    @Test fun `unique regional suffix still works but ambiguous regions and numeric prefixes do not`() {
        val single = M.buildIndex(listOf("london.uk" to "BBC One London"))
        assertEquals("london.uk", single.match(M.Input("BBC One"))?.epgId)
        val multiple = M.buildIndex(listOf("london.uk" to "BBC One London", "wales.uk" to "BBC One Wales"))
        assertNull(multiple.match(M.Input("BBC One")))
        assertNull(M.buildIndex(listOf("ten" to "BBC 10")).match(M.Input("BBC 1")))
    }
}
