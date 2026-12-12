package app.opentv

import app.opentv.ui.player.*
import org.junit.Assert.*
import org.junit.Test

class PlayerOverlayStateTest {
    @Test fun `short OK is emitted only on release`() {
        val press = RemoteOkPress()
        press.down(100); assertEquals(OkAction.NONE, press.hold(300))
        assertEquals(OkAction.SHORT, press.up(350))
        assertEquals(OkAction.NONE, press.up(351))
    }
    @Test fun `held OK and repeats emit only one long action and no short action`() {
        val press = RemoteOkPress()
        press.down(100); press.down(200); press.down(550)
        assertEquals(OkAction.LONG, press.hold(600))
        assertEquals(OkAction.NONE, press.hold(1100))
        assertEquals(OkAction.NONE, press.up(1200))
    }
    @Test fun `long OK works even when the remote sends no repeated downs`() {
        val press = RemoteOkPress(); press.down(100)
        assertEquals(OkAction.LONG, press.up(700))
    }
    @Test fun `cancelled press cannot leak a short click`() {
        val press = RemoteOkPress(); press.down(10); press.cancel()
        assertEquals(OkAction.NONE, press.up(100))
    }
    @Test fun `Back traverses submenu options info video then permits guide navigation`() {
        val overlay = PlayerOverlayState(); overlay.expand(); overlay.panel = PlayerPanel.AUDIO
        assertTrue(overlay.back()); assertEquals(PlayerPanel.NONE, overlay.panel)
        assertEquals(OverlayLevel.OPTIONS, overlay.level)
        assertTrue(overlay.back()); assertEquals(OverlayLevel.INFORMATION, overlay.level)
        assertTrue(overlay.back()); assertEquals(OverlayLevel.VIDEO, overlay.level)
        assertFalse(overlay.back())
    }
    @Test fun `normal info needs one Back to dismiss and a separate Back to leave`() {
        val overlay = PlayerOverlayState(); overlay.information()
        assertTrue(overlay.back()); assertFalse(overlay.visible); assertFalse(overlay.back())
    }
    @Test fun `timeout only hides simple info and never dismisses expanded options`() {
        val overlay = PlayerOverlayState(); overlay.information(); overlay.timeout()
        assertEquals(OverlayLevel.VIDEO, overlay.level)
        overlay.expand(); overlay.timeout(); assertEquals(OverlayLevel.OPTIONS, overlay.level)
        overlay.panel = PlayerPanel.SUBTITLES; overlay.timeout(); assertEquals(PlayerPanel.SUBTITLES, overlay.panel)
    }
}
