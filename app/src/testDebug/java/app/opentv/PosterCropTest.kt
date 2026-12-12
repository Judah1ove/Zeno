package app.opentv

import app.opentv.ui.artwork.PosterCropping
import org.junit.Test
import org.junit.Assert.*

class PosterCropTest {
    @Test fun `portrait frame retains proportions`() {
        val crop=PosterCropping.frame(400,600)
        assertTrue(crop.usable);assertTrue(crop.portrait);assertEquals(0f,crop.horizontalBias,.001f)
    }
    @Test fun `landscape subject bias is bounded and favors the main face`() {
        assertEquals(-1f,PosterCropping.frame(1920,1080,100f).horizontalBias,.001f)
        assertEquals(1f,PosterCropping.frame(1920,1080,1800f).horizontalBias,.001f)
        assertEquals(0f,PosterCropping.frame(1920,1080,960f).horizontalBias,.001f)
    }
    @Test fun `tiny and extreme panoramas use placeholder instead of blurry zoom`() {
        assertFalse(PosterCropping.frame(64,36).usable)
        assertFalse(PosterCropping.frame(1000,60).usable)
        assertFalse(PosterCropping.frame(0,100).usable)
    }
}
