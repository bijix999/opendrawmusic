package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveLayoutTest {

    @Test
    fun `isLandscapeLayout activates side-rail for tablets width at least 600dp or landscape`() {
        assertFalse(isLandscapeLayout(390f, 844f))
        assertFalse(isLandscapeLayout(320f, 568f))
        assertTrue(isLandscapeLayout(844f, 390f))
        assertTrue(isLandscapeLayout(600f, 900f))
        assertTrue(isLandscapeLayout(768f, 1024f))
    }

    @Test
    fun `responsiveSideRailWidthDp clamps within 248dp to 320dp`() {
        assertEquals(248f, responsiveSideRailWidthDp(600f), 0.01f)
        assertTrue(responsiveSideRailWidthDp(844f) in 248f..320f)
        assertEquals(320f, responsiveSideRailWidthDp(1200f), 0.01f)
    }

    @Test
    fun `responsiveSectionGapDp scales elastically with screen height and stays within 6dp to 18dp`() {
        val shortGap = responsiveSectionGapDp(320f, 568f)
        val mediumGap = responsiveSectionGapDp(390f, 844f)
        val tallGap = responsiveSectionGapDp(412f, 960f)
        assertTrue(shortGap in 6f..18f)
        assertTrue(mediumGap in 6f..18f)
        assertTrue(tallGap in 6f..18f)
        assertTrue(shortGap <= mediumGap)
        assertTrue(mediumGap <= tallGap)
    }

    @Test
    fun `fontScaleClampedSp dampens oversized system font scale while preserving minimum readability`() {
        assertEquals(16f, fontScaleClampedSp(16f, fontScale = 1.0f, minSp = 11f), 0.01f)
        val damped = fontScaleClampedSp(16f, fontScale = 1.6f, minSp = 11f)
        assertTrue(damped in 11f..13.5f)
    }
}
