package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrushSizeTest {

    @Test
    fun `slider snaps cleanly to 3 discrete sizes`() {
        assertEquals(BrushSize.SMALL, brushSizeFromSliderFraction(0.0f))
        assertEquals(BrushSize.SMALL, brushSizeFromSliderFraction(0.24f))
        assertEquals(BrushSize.MEDIUM, brushSizeFromSliderFraction(0.26f))
        assertEquals(BrushSize.MEDIUM, brushSizeFromSliderFraction(0.50f))
        assertEquals(BrushSize.MEDIUM, brushSizeFromSliderFraction(0.74f))
        assertEquals(BrushSize.LARGE, brushSizeFromSliderFraction(0.76f))
        assertEquals(BrushSize.LARGE, brushSizeFromSliderFraction(1.0f))

        assertEquals(0.0f, sliderFractionForBrushSize(BrushSize.SMALL), 0.001f)
        assertEquals(0.5f, sliderFractionForBrushSize(BrushSize.MEDIUM), 0.001f)
        assertEquals(1.0f, sliderFractionForBrushSize(BrushSize.LARGE), 0.001f)
    }

    @Test
    fun `2D expansion produces 1, 4, and 9 cells in middle of grid and clamps at corners`() {
        val tSmall = CrossFrameStrokeTracker(24, 36)
        tSmall.onPoint(10.5f / 24f, 15.5f / 36f, isBrush = true, brushSize = BrushSize.SMALL.level)
        assertEquals(setOf(15 * 24 + 10), tSmall.paintedCells)

        val tMed = CrossFrameStrokeTracker(24, 36)
        tMed.onPoint(10.5f / 24f, 15.5f / 36f, isBrush = true, brushSize = BrushSize.MEDIUM.level)
        assertEquals(
            setOf(15 * 24 + 10, 15 * 24 + 11, 16 * 24 + 10, 16 * 24 + 11),
            tMed.paintedCells
        )

        val tLarge = CrossFrameStrokeTracker(24, 36)
        tLarge.onPoint(10.5f / 24f, 15.5f / 36f, isBrush = true, brushSize = BrushSize.LARGE.level)
        assertEquals(9, tLarge.paintedCells.size)
        for (r in 14..16) {
            for (s in 9..11) {
                assertTrue((r * 24 + s) in tLarge.paintedCells)
            }
        }

        // Top-left corner (0, 0) with LARGE clamps to 2x2 = 4 cells
        val tCorner = CrossFrameStrokeTracker(24, 36)
        tCorner.onPoint(0.2f / 24f, 0.2f / 36f, isBrush = true, brushSize = BrushSize.LARGE.level)
        assertEquals(setOf(0, 1, 24, 25), tCorner.paintedCells)
    }

    @Test
    fun `eraser mode expands 2D cells and never triggers step-23 advance`() {
        val tEraser = CrossFrameStrokeTracker(24, 36)
        val res = tEraser.onPoint(23.5f / 24f, 35.5f / 36f, isBrush = false, brushSize = BrushSize.LARGE.level)
        assertTrue(res is CrossFrameStrokeTracker.EventResult.Draw)
        assertEquals(setOf(34 * 24 + 22, 34 * 24 + 23, 35 * 24 + 22, 35 * 24 + 23), tEraser.paintedCells)
    }

    @Test
    fun `large brush at step 22 does not trigger step-23 advance prematurely`() {
        val t = CrossFrameStrokeTracker(24, 36)
        val res = t.onPoint(22.5f / 24f, 10.5f / 36f, isBrush = true, brushSize = BrushSize.LARGE.level)
        assertTrue(res is CrossFrameStrokeTracker.EventResult.Draw)
        assertEquals(9, t.paintedCells.size)
    }
}
