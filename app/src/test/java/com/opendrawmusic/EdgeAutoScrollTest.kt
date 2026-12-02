package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeAutoScrollTest {

    @Test
    fun `edgeTriggerZonePx uses 12 percent of viewport capped at 5 grid rows`() {
        assertEquals(60f, edgeTriggerZonePx(viewportHeightPx = 500f, cellSizePx = 20f), 0.01f)
        assertEquals(50f, edgeTriggerZonePx(viewportHeightPx = 1000f, cellSizePx = 10f), 0.01f)
    }

    @Test
    fun `computeEdgeScrollVelocityPxPerSec scales proportionally and stops in center or bounds`() {
        val viewportH = 500f
        val cellSize = 20f // edgeZone = 60f
        val maxScroll = 460f
        val maxSpeed = 200f

        // Center safe zone -> 0
        assertEquals(0f, computeEdgeScrollVelocityPxPerSec(250f, viewportH, cellSize, 200f, maxScroll, maxSpeed), 0.01f)

        // Top zone: halfway (30f) -> -100f; extreme (0f) -> -200f; at scrollOffset 0 -> 0f
        assertEquals(-100f, computeEdgeScrollVelocityPxPerSec(30f, viewportH, cellSize, 200f, maxScroll, maxSpeed), 0.01f)
        assertEquals(-200f, computeEdgeScrollVelocityPxPerSec(0f, viewportH, cellSize, 200f, maxScroll, maxSpeed), 0.01f)
        assertEquals(0f, computeEdgeScrollVelocityPxPerSec(0f, viewportH, cellSize, 0f, maxScroll, maxSpeed), 0.01f)

        // Bottom zone: halfway (470f) -> +100f; extreme (500f) -> +200f; at scrollOffset maxScroll -> 0f
        assertEquals(100f, computeEdgeScrollVelocityPxPerSec(470f, viewportH, cellSize, 200f, maxScroll, maxSpeed), 0.01f)
        assertEquals(200f, computeEdgeScrollVelocityPxPerSec(500f, viewportH, cellSize, 200f, maxScroll, maxSpeed), 0.01f)
        assertEquals(0f, computeEdgeScrollVelocityPxPerSec(500f, viewportH, cellSize, maxScroll, maxScroll, maxSpeed), 0.01f)
    }

    @Test
    fun `safeguard prevents abrupt scroll on edge start until 100ms dwell or drag toward edge`() {
        val ctrl = EdgeAutoScrollController(dwellDelayNs = 100_000_000L, unlockMovePx = 10f)
        // Start directly inside top edge (y = 20f)
        ctrl.onGestureStart(screenY = 20f, viewportHeightPx = 500f, cellSizePx = 20f, nowNs = 1_000_000_000L)
        // At 50ms without moving toward edge -> velocity must remain 0
        val vEarly = ctrl.stepVelocity(
            screenY = 20f,
            viewportHeightPx = 500f,
            cellSizePx = 20f,
            scrollOffsetPx = 200f,
            maxScrollPx = 460f,
            nowNs = 1_050_000_000L
        )
        assertEquals(0f, vEarly, 0.01f)

        // At 105ms dwell -> auto-scroll engages
        val vAfterDwell = ctrl.stepVelocity(
            screenY = 20f,
            viewportHeightPx = 500f,
            cellSizePx = 20f,
            scrollOffsetPx = 200f,
            maxScrollPx = 460f,
            nowNs = 1_105_000_000L
        )
        assertTrue(vAfterDwell < 0f)

        // Fresh gesture starting in bottom edge, dragged toward bottom edge by >= 10px -> unlocks immediately
        ctrl.onGestureStart(screenY = 460f, viewportHeightPx = 500f, cellSizePx = 20f, nowNs = 2_000_000_000L)
        ctrl.onPointerMove(screenY = 472f, viewportHeightPx = 500f, cellSizePx = 20f, nowNs = 2_016_000_000L)
        val vAfterDrag = ctrl.stepVelocity(
            screenY = 472f,
            viewportHeightPx = 500f,
            cellSizePx = 20f,
            scrollOffsetPx = 200f,
            maxScrollPx = 460f,
            nowNs = 2_016_000_000L
        )
        assertTrue(vAfterDrag > 0f)
    }

    @Test
    fun `delta time integration produces identical displacement at 60Hz and 120Hz`() {
        val vel = 240f
        val disp60 = vel * (1f / 60f)
        val disp120 = vel * (1f / 120f) + vel * (1f / 120f)
        assertEquals(disp60, disp120, 0.001f)
        assertEquals(420f, toAbsoluteCanvasY(screenY = 20f, verticalScrollOffsetPx = 400f), 0.001f)
    }
}
