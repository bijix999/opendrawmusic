package com.opendrawmusic

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class DarkModePaletteTest {

    private fun relativeLuminance(color: Color): Double {
        fun channel(c: Float): Double =
            if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    private fun wcagContrast(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun `light palette preserves exact Figma hexes`() {
        val light = appPalette(darkMode = false)
        assertTrue(!light.isDark)
        assertEquals(Color(0xFFFEF7FF), light.background)
        assertEquals(Color(0xFF6750A4), light.primary)
        assertEquals(Color(0xFF1D1B20), light.textPrimary)
    }

    @Test
    fun `dark palette uses brighter purple and meets WCAG 4_5 to 1 contrast`() {
        val dark = appPalette(darkMode = true)
        assertTrue(dark.isDark)
        assertEquals(Color(0xFF141218), dark.background)
        assertEquals(Color(0xFF1D1B20), dark.surface)
        assertEquals(Color(0xFF7C5DC7), dark.primary)

        val whiteOnPrimary = wcagContrast(Color.White, dark.primary)
        val textOnBg = wcagContrast(dark.textPrimary, dark.background)
        val textOnSurface = wcagContrast(dark.textPrimary, dark.surface)
        val accentOnSurface = wcagContrast(dark.primaryText, dark.surface)

        assertTrue("White on primary contrast=$whiteOnPrimary", whiteOnPrimary >= 4.5)
        assertTrue("Text on bg contrast=$textOnBg", textOnBg >= 4.5)
        assertTrue("Text on surface contrast=$textOnSurface", textOnSurface >= 4.5)
        assertTrue("Accent on surface contrast=$accentOnSurface", accentOnSurface >= 4.5)
    }
}
