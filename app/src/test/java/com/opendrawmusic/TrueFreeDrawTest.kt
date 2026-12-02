package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrueFreeDrawTest {

    @Test
    fun `eraser removes entire TRUE_FREE_DRAW stroke when any cell is touched, while trimming BRUSH`() {
        val freeStroke = ProjectStroke(
            instrument = "SF_SOFT_KEY",
            tool = "TRUE_FREE_DRAW",
            points = listOf(0.1f to 0.5f, 0.2f to 0.5f, 0.3f to 0.5f),
            cells = listOf(100, 101, 102)
        )
        val blockStroke = ProjectStroke(
            instrument = "SF_MARIMBA",
            tool = "BRUSH",
            points = listOf(0.5f to 0.5f, 0.6f to 0.5f),
            cells = listOf(200, 201)
        )

        val afterErase = applyStrokeEdit(
            before = listOf(freeStroke, blockStroke),
            activeTool = "ERASER",
            instrument = "SF_SOFT_KEY",
            brushToolId = "TRUE_FREE_DRAW",
            cells = setOf(101, 200),
            points = emptyList()
        )

        assertEquals(1, afterErase.size)
        assertEquals("BRUSH", afterErase.single().tool)
        assertEquals(listOf(201), afterErase.single().cells)
    }

    @Test
    fun `relative mode records relative x points starting at 0 for TRUE_FREE_DRAW cross-frame`() {
        val tracker = CrossFrameStrokeTracker(24, 36)
        tracker.onPoint(23.5f / 24f, 0.5f, isBrush = true)
        assertTrue(tracker.relativeMode)
        tracker.onPoint(20.0f / 24f, 0.5f, isBrush = true) // ratchet left to 20/24
        tracker.onPoint(22.0f / 24f, 0.5f, isBrush = true) // 2 steps right -> relative x = 2/24 (~0.0833)

        assertEquals(0f, tracker.points.first().first, 0.001f)
        assertEquals(2f / 24f, tracker.points.last().first, 0.001f)
    }

    @Test
    fun `toJson and fromJson preserve TRUE_FREE_DRAW tool, points, and cells`() {
        val stroke = ProjectStroke(
            instrument = "SF_SOFT_KEY",
            tool = "TRUE_FREE_DRAW",
            points = listOf(0.1f to 0.2f, 0.4f to 0.6f),
            cells = listOf(12, 13, 14)
        )
        val project = MusicProject(frames = listOf(ProjectFrame(listOf(stroke))))
        val reloaded = MusicProject.fromJson(project.toJson())
        val loadedStroke = reloaded.frames.single().strokes.single()

        assertEquals("TRUE_FREE_DRAW", loadedStroke.tool)
        assertEquals(2, loadedStroke.points.size)
        assertEquals(listOf(12, 13, 14), loadedStroke.cells)
    }

    @Test
    fun `brush type options only expose Free draw and Block and Free draw maps to TRUE_FREE_DRAW`() {
        assertEquals(listOf(BrushType.FREE_DRAW, BrushType.BLOCK), BrushType.entries)
        assertEquals("Free draw", BrushType.FREE_DRAW.label)
        assertEquals("TRUE_FREE_DRAW", BrushType.FREE_DRAW.toolId)
        assertEquals("Block", BrushType.BLOCK.label)
        assertEquals("BRUSH", BrushType.BLOCK.toolId)
    }

    @Test
    fun `legacy strokes without points synthesize cell-center points`() {
        val legacyStroke = ProjectStroke(
            instrument = "SF_BASS",
            tool = "BRUSH",
            points = emptyList(),
            cells = listOf(12, 44)
        )

        val synthesized = strokeRenderPoints(legacyStroke, 32, 48)
        assertEquals(2, synthesized.size)
        assertEquals(12.5f / 32f, synthesized[0].first, 0.001f)
        assertEquals((12 / 32).toFloat() / 48f + 0.5f / 48f, synthesized[0].second, 0.001f)
    }
}
