package com.opendrawmusic

enum class EdgeZone {
    NONE,
    TOP,
    BOTTOM
}

fun edgeTriggerZonePx(viewportHeightPx: Float, cellSizePx: Float): Float {
    if (viewportHeightPx <= 0f || cellSizePx <= 0f) return 0f
    return minOf(viewportHeightPx * 0.12f, cellSizePx * 5f).coerceAtLeast(0f)
}

fun computeEdgeZone(screenY: Float, viewportHeightPx: Float, cellSizePx: Float): EdgeZone {
    val zone = edgeTriggerZonePx(viewportHeightPx, cellSizePx)
    if (zone <= 0f) return EdgeZone.NONE
    return when {
        screenY < zone -> EdgeZone.TOP
        screenY > viewportHeightPx - zone -> EdgeZone.BOTTOM
        else -> EdgeZone.NONE
    }
}

fun computeEdgeScrollVelocityPxPerSec(
    screenY: Float,
    viewportHeightPx: Float,
    cellSizePx: Float,
    scrollOffsetPx: Float,
    maxScrollPx: Float,
    maxSpeedPxPerSec: Float = (cellSizePx * 10f).coerceAtLeast(180f)
): Float {
    if (maxScrollPx <= 0f) return 0f
    val zone = edgeTriggerZonePx(viewportHeightPx, cellSizePx)
    if (zone <= 0f) return 0f
    return when {
        screenY < zone && scrollOffsetPx > 0f -> {
            val proximity = ((zone - screenY) / zone).coerceIn(0f, 1f)
            -maxSpeedPxPerSec * proximity
        }
        screenY > viewportHeightPx - zone && scrollOffsetPx < maxScrollPx -> {
            val proximity = ((screenY - (viewportHeightPx - zone)) / zone).coerceIn(0f, 1f)
            maxSpeedPxPerSec * proximity
        }
        else -> 0f
    }
}

fun toAbsoluteCanvasY(screenY: Float, verticalScrollOffsetPx: Float): Float =
    screenY + verticalScrollOffsetPx

/**
 * Guards edge auto-scroll activation so starting a stroke directly inside an edge zone
 * requires either ~100ms dwell or drag movement toward the extreme edge before scrolling.
 */
class EdgeAutoScrollController(
    private val dwellDelayNs: Long = 100_000_000L,
    private val unlockMovePx: Float = 8f
) {
    private var entryZone: EdgeZone = EdgeZone.NONE
    private var entryScreenY: Float = 0f
    private var entryTimeNs: Long = 0L
    private var armed: Boolean = false

    fun reset() {
        entryZone = EdgeZone.NONE
        entryScreenY = 0f
        entryTimeNs = 0L
        armed = false
    }

    fun onGestureStart(screenY: Float, viewportHeightPx: Float, cellSizePx: Float, nowNs: Long) {
        val zone = computeEdgeZone(screenY, viewportHeightPx, cellSizePx)
        entryZone = zone
        entryScreenY = screenY
        entryTimeNs = nowNs
        armed = zone == EdgeZone.NONE
    }

    fun onPointerMove(screenY: Float, viewportHeightPx: Float, cellSizePx: Float, nowNs: Long) {
        val zone = computeEdgeZone(screenY, viewportHeightPx, cellSizePx)
        if (zone == EdgeZone.NONE) {
            entryZone = EdgeZone.NONE
            armed = true
            return
        }
        if (zone != entryZone) {
            entryZone = zone
            entryScreenY = screenY
            entryTimeNs = nowNs
            // Entering from safe center zone arms immediately; switching edges directly resets dwell.
            if (armed) return
        }
        if (!armed) {
            val movedTowardEdge = when (zone) {
                EdgeZone.TOP -> screenY <= entryScreenY - unlockMovePx
                EdgeZone.BOTTOM -> screenY >= entryScreenY + unlockMovePx
                EdgeZone.NONE -> false
            }
            if (movedTowardEdge) {
                armed = true
            }
        }
    }

    fun stepVelocity(
        screenY: Float,
        viewportHeightPx: Float,
        cellSizePx: Float,
        scrollOffsetPx: Float,
        maxScrollPx: Float,
        nowNs: Long,
        maxSpeedPxPerSec: Float = (cellSizePx * 10f).coerceAtLeast(180f)
    ): Float {
        val zone = computeEdgeZone(screenY, viewportHeightPx, cellSizePx)
        if (zone == EdgeZone.NONE) return 0f
        if (!armed) {
            if (nowNs - entryTimeNs >= dwellDelayNs) {
                armed = true
            } else {
                return 0f
            }
        }
        return computeEdgeScrollVelocityPxPerSec(
            screenY = screenY,
            viewportHeightPx = viewportHeightPx,
            cellSizePx = cellSizePx,
            scrollOffsetPx = scrollOffsetPx,
            maxScrollPx = maxScrollPx,
            maxSpeedPxPerSec = maxSpeedPxPerSec
        )
    }
}
