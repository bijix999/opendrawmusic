package com.opendrawmusic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LandscapeLayoutTest {

    @Test
    fun `isLandscapeLayout detects landscape vs portrait`() {
        assertFalse(isLandscapeLayout(widthDp = 360f, heightDp = 640f))
        assertFalse(isLandscapeLayout(widthDp = 400f, heightDp = 400f))
        assertTrue(isLandscapeLayout(widthDp = 755f, heightDp = 406f)) // 1511x812 @ 320dpi
        assertTrue(isLandscapeLayout(widthDp = 1007f, heightDp = 541f)) // 1511x812 @ 240dpi
    }

    @Test
    fun `landscape 2-column grid height is at least 50 percent and at least 300dp on 1511x812`() {
        // 1511x812 at 320dpi (2.0x) -> 406dp height
        val gridAt320 = estimatedLandscapeGridHeightDp(windowHeightDp = 406f)
        assertTrue("gridAt320=$gridAt320 >= 203", gridAt320 >= 406f * 0.5f)
        assertTrue("gridAt320=$gridAt320 >= 300", gridAt320 >= 300f)

        // 1511x812 at 240dpi (1.5x) -> 541dp height
        val gridAt240 = estimatedLandscapeGridHeightDp(windowHeightDp = 541f)
        assertTrue("gridAt240=$gridAt240 >= 270.5", gridAt240 >= 541f * 0.5f)
        assertTrue("gridAt240=$gridAt240 >= 300", gridAt240 >= 300f)
    }
}
