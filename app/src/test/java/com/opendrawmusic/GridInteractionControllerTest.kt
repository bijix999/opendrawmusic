package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GridInteractionControllerTest {

    private fun createController(
        widthPx: Float = 480f,
        heightPx: Float = 300f,
        steps: Int = 24,
        rows: Int = 36
    ): GridInteractionController {
        val controller = GridInteractionController(
            GridConfig(
                projectId = "proj-1",
                steps = steps,
                rows = rows,
                rootMidi = 60,
                scaleId = "MINOR",
                selectedTool = "BRUSH",
                brushType = BrushType.FREE_DRAW,
                brushSize = BrushSize.SMALL,
                isPlaying = false,
                scrollbarTouchWidthPx = 24f
            )
        )
        controller.setViewportSize(widthPx, heightPx)
        return controller
    }

    @Test
    fun autoScrollMovesViewportAndTwoFingerPanCancelsAutoScrollAndPreview() {
        val controller = createController()
        val initialScroll = controller.state.verticalScrollOffsetPx
        assertTrue(controller.state.maxScrollPx > 0f)

        val downEffects = controller.onGestureDown(100f, 150f, nowNs = 1_000_000L)
        assertTrue(downEffects.any { it is GridEffect.StrokeStart })
        assertTrue(downEffects.any { it is GridEffect.DrawRowPreview })
        assertTrue(controller.state.isAutoScrollCandidate)
        assertTrue(controller.state.isActivelyDrawing)

        // Move into bottom edge zone and tick auto-scroll
        controller.onPointerMove(120f, 290f, nowNs = 2_000_000L)
        val tickEffects = controller.onAutoScrollTick(nowNs = 20_000_000L, dtSeconds = 0.05f)
        assertTrue(controller.state.verticalScrollOffsetPx > initialScroll)
        assertTrue(tickEffects.any { it is GridEffect.SelectedRowChanged })

        // Two-finger pan cancels auto-scroll and draw preview
        val panStartEffects = controller.onTwoFingerPan(200f)
        assertFalse(controller.state.isAutoScrollCandidate)
        assertFalse(controller.state.isActivelyDrawing)
        assertEquals(-1, controller.state.activeDrawRow)
        assertTrue(panStartEffects.any { it is GridEffect.CancelDrawPreview })

        val scrollBeforePanDelta = controller.state.verticalScrollOffsetPx
        controller.onTwoFingerPan(170f)
        assertTrue(controller.state.verticalScrollOffsetPx > scrollBeforePanDelta)

        // Subsequent single-finger move during two-finger pan stays ignored
        val ignoredMove = controller.onPointerMove(140f, 160f, nowNs = 30_000_000L)
        assertTrue(ignoredMove.isEmpty())
    }

    @Test
    fun scrollbarTouchIsolatesDrawingAndUpdatesScroll() {
        val controller = createController(widthPx = 480f, heightPx = 300f)
        // Touch inside right 24px scrollbar strip
        val downEffects = controller.onGestureDown(470f, 100f, nowNs = 1_000_000L)
        assertFalse(controller.state.isActivelyDrawing)
        assertFalse(controller.state.isAutoScrollCandidate)
        assertTrue(downEffects.any { it is GridEffect.CancelDrawPreview })
        assertTrue(downEffects.none { it is GridEffect.DrawRowPreview })

        // Pointer moves on canvas are ignored while scrollbar drag owns the gesture
        assertTrue(controller.onPointerMove(100f, 100f, nowNs = 2_000_000L).isEmpty())
        val upEffects = controller.onGestureUp()
        assertTrue(upEffects.none { it is GridEffect.CellsPainted })

        val dragStartEffects = controller.onScrollbarDragStart(260f)
        assertTrue(dragStartEffects.any { it is GridEffect.SelectedRowChanged })
        assertTrue(controller.state.verticalScrollOffsetPx > 0f)
    }

    @Test
    fun wheelScrollCancelsPreviewAndClampsOffset() {
        val controller = createController()
        controller.onGestureDown(100f, 150f, nowNs = 1_000_000L)
        assertTrue(controller.state.isActivelyDrawing)

        val before = controller.state.verticalScrollOffsetPx
        val wheelEffects = controller.onWheelScroll(deltaY = 2f)
        assertFalse(controller.state.isActivelyDrawing)
        assertEquals(-1, controller.state.activeDrawRow)
        assertTrue(wheelEffects.any { it is GridEffect.CancelDrawPreview })
        assertEquals((before + 36f).coerceIn(0f, controller.state.maxScrollPx), controller.state.verticalScrollOffsetPx, 0.001f)
    }

    @Test
    fun brushDragPastRightEdgeEmitsAdvanceFrameAndCommitsCleanly() {
        val controller = createController(widthPx = 480f, heightPx = 300f)
        controller.onGestureDown(100f, 150f, nowNs = 1_000_000L)

        val midEffects = controller.onPointerMove(240f, 150f, nowNs = 2_000_000L)
        assertTrue(midEffects.none { it is GridEffect.AdvanceFrame })
        assertTrue(controller.state.livePath.isNotEmpty())

        // Drag to rightmost step (step 23)
        val edgeEffects = controller.onPointerMove(479f, 150f, nowNs = 3_000_000L)
        assertTrue(edgeEffects.any { it is GridEffect.CellsPainted })
        assertTrue(edgeEffects.any { it is GridEffect.AdvanceFrame })
        assertEquals(1, controller.state.livePath.size)

        val upEffects = controller.onGestureUp()
        assertTrue(upEffects.any { it is GridEffect.CellsPainted })
        assertTrue(controller.state.livePath.isEmpty())
        assertTrue(controller.state.liveCells.isEmpty())
    }
}
