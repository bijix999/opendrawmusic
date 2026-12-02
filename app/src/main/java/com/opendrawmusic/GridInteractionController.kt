package com.opendrawmusic

import kotlin.math.abs
import kotlin.math.floor

data class GridPoint(val x: Float, val y: Float)

data class GridNoteHit(val row: Int, val midiNote: Int?)

fun squareCellSize(canvasWidth: Float, steps: Int): Float =
    canvasWidth.coerceAtLeast(0f) / steps.coerceAtLeast(1).toFloat()

fun clampedVerticalScrollOffset(offsetPx: Float, totalGridHeightPx: Float, viewportHeightPx: Float): Float {
    val maxOffset = (totalGridHeightPx - viewportHeightPx).coerceAtLeast(0f)
    return offsetPx.coerceIn(0f, maxOffset)
}

fun hitTestGridRow(viewportY: Float, verticalScrollOffsetPx: Float, cellSizePx: Float, rows: Int): Int {
    val safeCellSize = cellSizePx.coerceAtLeast(1f)
    return (((viewportY + verticalScrollOffsetPx) / safeCellSize).toInt())
        .coerceIn(0, rows.coerceAtLeast(1) - 1)
}

fun gridNoteAtViewportY(
    viewportY: Float,
    verticalScrollOffsetPx: Float,
    cellSizePx: Float,
    rows: Int,
    rootMidi: Int,
    scaleId: String
): GridNoteHit {
    val row = hitTestGridRow(viewportY, verticalScrollOffsetPx, cellSizePx, rows)
    return GridNoteHit(row, midiForLine(row + 1, rootMidi, scaleId, rows))
}

class DrawRowPreviewTracker {
    var lastTriggeredRow: Int = -1
        private set

    fun rowsToTrigger(row: Int, rows: Int, maxRowsPerEvent: Int = 8): List<Int> {
        if (row !in 0 until rows || maxRowsPerEvent <= 0) return emptyList()
        if (lastTriggeredRow < 0) {
            lastTriggeredRow = row
            return listOf(row)
        }
        val distance = abs(row - lastTriggeredRow)
        if (distance == 0) return emptyList()

        val direction = if (row > lastTriggeredRow) 1 else -1
        val count = minOf(distance, maxRowsPerEvent)
        return List(count) { index ->
            lastTriggeredRow + direction * (index + 1)
        }.also { triggeredRows ->
            lastTriggeredRow = triggeredRows.last()
        }
    }

    fun reset() {
        lastTriggeredRow = -1
    }
}

fun canActivateDrawRowPreview(
    selectedTool: String,
    isPlaying: Boolean,
    isTwoFingerPan: Boolean,
    isScrollbarDrag: Boolean = false,
    isMouseWheelScroll: Boolean = false
): Boolean =
    selectedTool == "BRUSH" && !isPlaying && !isTwoFingerPan && !isScrollbarDrag && !isMouseWheelScroll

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

/**
 * Tracks a single continuous brush gesture across automatic frame advances (Fix 17 v2, Opsi B).
 */
class CrossFrameStrokeTracker(
    private val steps: Int,
    private val rows: Int
) {
    sealed class EventResult {
        data object Ignored : EventResult()
        data class Draw(val step: Int, val row: Int, val addedCells: List<Int>) : EventResult()
        data class AdvanceEdge(
            val committedCells: Set<Int>,
            val committedPoints: List<Pair<Float, Float>>,
            val connectionLine: Int,
            val connectionCell: Int
        ) : EventResult()
    }

    val paintedCells = linkedSetOf<Int>()
    val cellsForLive = linkedSetOf<Int>()
    val points = mutableListOf<Pair<Float, Float>>()

    var relativeMode: Boolean = false
        private set
    var xRef: Float = 0f
        private set
    var lastConnectionLine: Int = 0
        private set

    fun onPoint(normX: Float, normY: Float, isBrush: Boolean, brushSize: Int = 1): EventResult {
        val clampedX = normX.coerceIn(0f, 1f)
        val clampedY = normY.coerceIn(0f, 1f)
        val row = (clampedY * rows).toInt().coerceIn(0, rows - 1)

        val step: Int
        if (relativeMode) {
            if (clampedX < xRef) {
                xRef = clampedX
                return EventResult.Ignored
            }
            val relStep = floor(((clampedX - xRef) * steps).toDouble() + 1e-5).toInt().coerceIn(0, steps - 1)
            if (relStep == 0) {
                return EventResult.Ignored
            }
            step = relStep
        } else {
            step = (clampedX * steps).toInt().coerceIn(0, steps - 1)
        }

        val added = mutableListOf<Int>()
        for (cell in expandedCells(step, row, brushSize)) {
            if (paintedCells.add(cell)) added.add(cell)
            cellsForLive.add(cell)
        }
        val pointX = if (relativeMode) (clampedX - xRef).coerceIn(0f, 1f) else clampedX
        points.add(pointX to clampedY)

        if (isBrush && step == steps - 1) {
            val commitCells = paintedCells.toSet()
            val commitPoints = points.toList()
            paintedCells.clear()
            cellsForLive.clear()
            points.clear()

            // Immediately park on step 0 of the new frame at line L (seamless connection).
            lastConnectionLine = row
            val connCell = row * steps
            paintedCells.add(connCell)
            cellsForLive.add(connCell)
            points.add(0f to clampedY)
            relativeMode = true
            xRef = clampedX

            return EventResult.AdvanceEdge(
                committedCells = commitCells,
                committedPoints = commitPoints,
                connectionLine = row,
                connectionCell = connCell
            )
        }

        return EventResult.Draw(step = step, row = row, addedCells = added)
    }

    private fun expandedCells(step: Int, row: Int, brushSize: Int): List<Int> {
        val (stepRange, rowRange) = when (brushSize) {
            2 -> (step..(step + 1).coerceAtMost(steps - 1)) to (row..(row + 1).coerceAtMost(rows - 1))
            3 -> ((step - 1).coerceAtLeast(0)..(step + 1).coerceAtMost(steps - 1)) to
                ((row - 1).coerceAtLeast(0)..(row + 1).coerceAtMost(rows - 1))
            else -> (step..step) to (row..row)
        }
        return buildList {
            for (r in rowRange) {
                for (s in stepRange) {
                    add(r * steps + s)
                }
            }
        }
    }
}

data class GridConfig(
    val projectId: String = "",
    val steps: Int = 24,
    val rows: Int = 36,
    val rootMidi: Int = 60,
    val scaleId: String = "MINOR",
    val selectedTool: String = "BRUSH",
    val brushType: BrushType = BrushType.FREE_DRAW,
    val brushSize: BrushSize = BrushSize.SMALL,
    val isPlaying: Boolean = false,
    val scrollbarTouchWidthPx: Float = 0f
)

data class GridInteractionState(
    val viewportWidthPx: Float = 0f,
    val viewportHeightPx: Float = 0f,
    val verticalScrollOffsetPx: Float = 0f,
    val cellSizePx: Float = 0f,
    val totalGridHeightPx: Float = 0f,
    val maxScrollPx: Float = 0f,
    val liveCells: Set<Int> = emptySet(),
    val livePath: List<GridPoint> = emptyList(),
    val activeDrawRow: Int = -1,
    val isActivelyDrawing: Boolean = false,
    val isAutoScrollCandidate: Boolean = false
)

sealed class GridEffect {
    data class SelectedRowChanged(val row: Int) : GridEffect()
    data class DrawRowPreview(val hit: GridNoteHit) : GridEffect()
    data object CancelDrawPreview : GridEffect()
    data object StrokeStart : GridEffect()
    data class CellsPainted(val cells: Set<Int>, val points: List<Pair<Float, Float>>) : GridEffect()
    data object AdvanceFrame : GridEffect()
}

/**
 * Pure-Kotlin deep controller owning all grid gesture tracking, edge auto-scroll,
 * cross-frame stroke ratcheting, row preview gating, two-finger pan cancellation,
 * wheel scroll, and scrollbar drag calculations.
 */
class GridInteractionController(
    initialConfig: GridConfig = GridConfig()
) {
    var config: GridConfig = initialConfig
        private set

    var state: GridInteractionState = GridInteractionState()
        private set

    private val autoScrollController = EdgeAutoScrollController()
    private val rowPreviewTracker = DrawRowPreviewTracker()
    private var strokeTracker = CrossFrameStrokeTracker(initialConfig.steps, initialConfig.rows)
    private val livePathBuffer = mutableListOf<GridPoint>()

    private var initializedProjectId: String = ""
    private var wheelScrollGate: Boolean = false
    private var isTwoFingerPan: Boolean = false
    private var isScrollbarDrag: Boolean = false
    private var rowFeedbackEnabled: Boolean = false
    private var gestureActive: Boolean = false
    private var lastPointerX: Float = 0f
    private var lastPointerY: Float = 0f
    private var previousPanMidY: Float? = null

    fun updateConfig(nextConfig: GridConfig): List<GridEffect> {
        val prev = config
        config = nextConfig
        val effects = mutableListOf<GridEffect>()

        if (prev.steps != nextConfig.steps || prev.rows != nextConfig.rows || prev.projectId != nextConfig.projectId) {
            recomputeViewportMetrics(centerIfNewProject = true, effects = effects)
        }
        if (nextConfig.isPlaying && !prev.isPlaying) {
            autoScrollController.reset()
            rowPreviewTracker.reset()
            rowFeedbackEnabled = false
            state = state.copy(
                activeDrawRow = -1,
                isActivelyDrawing = false,
                isAutoScrollCandidate = false
            )
            effects.add(GridEffect.CancelDrawPreview)
        }
        return effects
    }

    fun setViewportSize(widthPx: Float, heightPx: Float): List<GridEffect> {
        if (widthPx == state.viewportWidthPx && heightPx == state.viewportHeightPx) return emptyList()
        state = state.copy(viewportWidthPx = widthPx, viewportHeightPx = heightPx)
        val effects = mutableListOf<GridEffect>()
        recomputeViewportMetrics(centerIfNewProject = true, effects = effects)
        return effects
    }

    fun onGestureDown(x: Float, y: Float, nowNs: Long): List<GridEffect> {
        val effects = mutableListOf<GridEffect>()
        gestureActive = true
        wheelScrollGate = false
        isTwoFingerPan = false
        previousPanMidY = null
        livePathBuffer.clear()
        rowPreviewTracker.reset()
        autoScrollController.reset()
        strokeTracker = CrossFrameStrokeTracker(config.steps, config.rows)

        isScrollbarDrag = state.maxScrollPx > 0f &&
            state.viewportWidthPx > 0f &&
            x >= state.viewportWidthPx - config.scrollbarTouchWidthPx

        effects.add(GridEffect.StrokeStart)

        rowFeedbackEnabled = canActivateDrawRowPreview(
            selectedTool = config.selectedTool,
            isPlaying = config.isPlaying,
            isTwoFingerPan = false,
            isScrollbarDrag = isScrollbarDrag,
            isMouseWheelScroll = wheelScrollGate
        )
        state = state.copy(
            isActivelyDrawing = rowFeedbackEnabled,
            liveCells = emptySet(),
            livePath = emptyList()
        )
        if (!rowFeedbackEnabled) {
            effects.add(GridEffect.CancelDrawPreview)
        }

        if (!isScrollbarDrag) {
            lastPointerX = x
            lastPointerY = y
            autoScrollController.onGestureStart(y, state.viewportHeightPx, state.cellSizePx, nowNs)
            state = state.copy(isAutoScrollCandidate = true)
            updateActiveDrawRow(x, y, effects)
        }
        return effects
    }

    fun onPointerMove(x: Float, y: Float, nowNs: Long): List<GridEffect> {
        if (!gestureActive || isScrollbarDrag || isTwoFingerPan) return emptyList()
        val effects = mutableListOf<GridEffect>()
        lastPointerX = x
        lastPointerY = y
        autoScrollController.onPointerMove(y, state.viewportHeightPx, state.cellSizePx, nowNs)
        collectPoint(x, y, effects)
        return effects
    }

    fun onTwoFingerPan(midY: Float): List<GridEffect> {
        if (!gestureActive || isScrollbarDrag) return emptyList()
        val effects = mutableListOf<GridEffect>()
        if (!isTwoFingerPan) {
            isTwoFingerPan = true
            autoScrollController.reset()
            rowFeedbackEnabled = false
            rowPreviewTracker.reset()
            state = state.copy(
                activeDrawRow = -1,
                isActivelyDrawing = false,
                isAutoScrollCandidate = false
            )
            effects.add(GridEffect.CancelDrawPreview)
        }
        previousPanMidY?.let { previous ->
            val delta = midY - previous
            updateScrollOffset(state.verticalScrollOffsetPx - delta, effects)
        }
        previousPanMidY = midY
        return effects
    }

    fun onTwoFingerPanEnded() {
        previousPanMidY = null
    }

    fun onGestureUp(cancelled: Boolean = false): List<GridEffect> {
        val effects = mutableListOf<GridEffect>()
        if (!cancelled && strokeTracker.paintedCells.isNotEmpty()) {
            effects.add(
                GridEffect.CellsPainted(
                    cells = strokeTracker.paintedCells.toSet(),
                    points = strokeTracker.points.toList()
                )
            )
        }
        if (cancelled) {
            effects.add(GridEffect.CancelDrawPreview)
        }
        gestureActive = false
        isTwoFingerPan = false
        isScrollbarDrag = false
        rowFeedbackEnabled = false
        previousPanMidY = null
        livePathBuffer.clear()
        autoScrollController.reset()
        rowPreviewTracker.reset()
        state = state.copy(
            activeDrawRow = -1,
            isActivelyDrawing = false,
            isAutoScrollCandidate = false,
            liveCells = emptySet(),
            livePath = emptyList()
        )
        return effects
    }

    fun onAutoScrollTick(nowNs: Long, dtSeconds: Float): List<GridEffect> {
        if (!state.isAutoScrollCandidate || state.maxScrollPx <= 0f) return emptyList()
        val velocity = autoScrollController.stepVelocity(
            screenY = lastPointerY,
            viewportHeightPx = state.viewportHeightPx,
            cellSizePx = state.cellSizePx,
            scrollOffsetPx = state.verticalScrollOffsetPx,
            maxScrollPx = state.maxScrollPx,
            nowNs = nowNs
        )
        if (velocity == 0f) return emptyList()
        val clampedDt = dtSeconds.coerceIn(0f, 0.05f)
        val nextOffset = clampedVerticalScrollOffset(
            state.verticalScrollOffsetPx + velocity * clampedDt,
            state.totalGridHeightPx,
            state.viewportHeightPx
        )
        if (nextOffset == state.verticalScrollOffsetPx) return emptyList()
        val effects = mutableListOf<GridEffect>()
        updateScrollOffset(nextOffset, effects)
        collectPoint(lastPointerX, lastPointerY, effects)
        return effects
    }

    fun onWheelScroll(deltaY: Float): List<GridEffect> {
        if (deltaY == 0f || state.maxScrollPx <= 0f) return emptyList()
        wheelScrollGate = true
        val effects = mutableListOf<GridEffect>()
        state = state.copy(
            activeDrawRow = -1,
            isActivelyDrawing = false
        )
        effects.add(GridEffect.CancelDrawPreview)
        updateScrollOffset(state.verticalScrollOffsetPx + deltaY * 18f, effects)
        return effects
    }

    fun onScrollbarDragStart(y: Float): List<GridEffect> {
        if (state.maxScrollPx <= 0f || state.viewportHeightPx <= 0f || state.totalGridHeightPx <= 0f) {
            return emptyList()
        }
        val thumbRatio = (state.viewportHeightPx / state.totalGridHeightPx).coerceIn(0.08f, 1f)
        val thumbHeightPx = state.viewportHeightPx * thumbRatio
        val thumbTravelPx = (state.viewportHeightPx - thumbHeightPx).coerceAtLeast(1f)
        val requestedTop = y - thumbHeightPx * 0.5f
        val fraction = (requestedTop / thumbTravelPx).coerceIn(0f, 1f)
        val effects = mutableListOf<GridEffect>()
        updateScrollOffset(fraction * state.maxScrollPx, effects)
        return effects
    }

    fun onScrollbarDragDelta(deltaY: Float): List<GridEffect> {
        if (state.maxScrollPx <= 0f || state.viewportHeightPx <= 0f || state.totalGridHeightPx <= 0f) {
            return emptyList()
        }
        val thumbRatio = (state.viewportHeightPx / state.totalGridHeightPx).coerceIn(0.08f, 1f)
        val thumbHeightPx = state.viewportHeightPx * thumbRatio
        val thumbTravelPx = (state.viewportHeightPx - thumbHeightPx).coerceAtLeast(1f)
        val scrollDelta = deltaY / thumbTravelPx * state.maxScrollPx
        val effects = mutableListOf<GridEffect>()
        updateScrollOffset(state.verticalScrollOffsetPx + scrollDelta, effects)
        return effects
    }

    private fun recomputeViewportMetrics(centerIfNewProject: Boolean, effects: MutableList<GridEffect>) {
        val w = state.viewportWidthPx
        val h = state.viewportHeightPx
        val cellSize = squareCellSize(w, config.steps)
        val totalHeight = cellSize * config.rows.toFloat()
        val maxScroll = (totalHeight - h).coerceAtLeast(0f)

        val nextOffset = when {
            w <= 0f || h <= 0f -> 0f
            centerIfNewProject && initializedProjectId != config.projectId -> {
                initializedProjectId = config.projectId
                val targetCenterRow = config.rows * 0.53f
                clampedVerticalScrollOffset(targetCenterRow * cellSize - h * 0.5f, totalHeight, h)
            }
            else -> clampedVerticalScrollOffset(state.verticalScrollOffsetPx, totalHeight, h)
        }

        state = state.copy(
            cellSizePx = cellSize,
            totalGridHeightPx = totalHeight,
            maxScrollPx = maxScroll,
            verticalScrollOffsetPx = nextOffset
        )
        emitCenterRowIfValid(effects)
    }

    private fun updateScrollOffset(targetOffset: Float, effects: MutableList<GridEffect>) {
        val next = clampedVerticalScrollOffset(targetOffset, state.totalGridHeightPx, state.viewportHeightPx)
        if (next != state.verticalScrollOffsetPx) {
            state = state.copy(verticalScrollOffsetPx = next)
            emitCenterRowIfValid(effects)
        }
    }

    private fun emitCenterRowIfValid(effects: MutableList<GridEffect>) {
        val cellSize = state.cellSizePx
        val h = state.viewportHeightPx
        if (cellSize > 0f && h > 0f && config.rows > 0) {
            val centerRow = ((state.verticalScrollOffsetPx + h * 0.5f) / cellSize)
                .toInt()
                .coerceIn(0, config.rows - 1)
            effects.add(GridEffect.SelectedRowChanged(centerRow))
        }
    }

    private fun updateActiveDrawRow(x: Float, y: Float, effects: MutableList<GridEffect>) {
        val w = state.viewportWidthPx
        val h = state.viewportHeightPx
        if (x < 0f || y < 0f || x >= w || y >= h) return

        val canHighlight = canActivateDrawRowPreview(
            selectedTool = config.selectedTool,
            isPlaying = config.isPlaying,
            isTwoFingerPan = isTwoFingerPan,
            isScrollbarDrag = isScrollbarDrag,
            isMouseWheelScroll = wheelScrollGate
        )
        if (!canHighlight) {
            rowFeedbackEnabled = false
            rowPreviewTracker.reset()
            state = state.copy(activeDrawRow = -1, isActivelyDrawing = false)
            effects.add(GridEffect.CancelDrawPreview)
            return
        }
        if (!rowFeedbackEnabled) return

        val hit = gridNoteAtViewportY(
            viewportY = y,
            verticalScrollOffsetPx = state.verticalScrollOffsetPx,
            cellSizePx = state.cellSizePx,
            rows = config.rows,
            rootMidi = config.rootMidi,
            scaleId = config.scaleId
        )
        state = state.copy(activeDrawRow = hit.row, isActivelyDrawing = true)
        effects.add(GridEffect.SelectedRowChanged(hit.row))
        rowPreviewTracker.rowsToTrigger(hit.row, config.rows).forEach { previewRow ->
            effects.add(
                GridEffect.DrawRowPreview(
                    GridNoteHit(
                        row = previewRow,
                        midiNote = midiForLine(previewRow + 1, config.rootMidi, config.scaleId, config.rows)
                    )
                )
            )
        }
    }

    private fun collectPoint(x: Float, y: Float, effects: MutableList<GridEffect>) {
        val w = state.viewportWidthPx
        val h = state.viewportHeightPx
        if (x < 0f || y < 0f || x >= w || y >= h || w <= 0f) return

        updateActiveDrawRow(x, y, effects)
        val totalHeight = state.totalGridHeightPx.coerceAtLeast(1f)
        val normX = (x / w).coerceIn(0f, 1f)
        val normY = ((y + state.verticalScrollOffsetPx) / totalHeight).coerceIn(0f, 1f)
        val isBrush = config.selectedTool == "BRUSH"

        when (val result = strokeTracker.onPoint(normX, normY, isBrush, config.brushSize.level)) {
            CrossFrameStrokeTracker.EventResult.Ignored -> return
            is CrossFrameStrokeTracker.EventResult.AdvanceEdge -> {
                livePathBuffer.clear()
                effects.add(GridEffect.CellsPainted(result.committedCells, result.committedPoints))
                effects.add(GridEffect.AdvanceFrame)
                if (!isBrush) {
                    state = state.copy(liveCells = emptySet(), livePath = emptyList())
                } else {
                    when (config.brushType) {
                        BrushType.FREE_DRAW -> {
                            val connY = ((result.connectionLine + 0.5f) / config.rows.toFloat()) * totalHeight
                            livePathBuffer.add(GridPoint(0f, connY.coerceIn(0f, totalHeight - 1f)))
                            state = state.copy(liveCells = emptySet(), livePath = livePathBuffer.toList())
                        }
                        BrushType.BLOCK -> {
                            state = state.copy(liveCells = strokeTracker.cellsForLive.toSet(), livePath = emptyList())
                        }
                    }
                }
            }
            is CrossFrameStrokeTracker.EventResult.Draw -> {
                if (isBrush) {
                    when (config.brushType) {
                        BrushType.FREE_DRAW -> {
                            val liveX = if (strokeTracker.relativeMode) {
                                ((normX - strokeTracker.xRef).coerceIn(0f, 1f) * w)
                            } else {
                                x
                            }
                            val absY = toAbsoluteCanvasY(y, state.verticalScrollOffsetPx)
                            livePathBuffer.add(
                                GridPoint(
                                    liveX.coerceIn(0f, (w - 1f).coerceAtLeast(0f)),
                                    absY.coerceIn(0f, totalHeight - 1f)
                                )
                            )
                            state = state.copy(liveCells = emptySet(), livePath = livePathBuffer.toList())
                        }
                        BrushType.BLOCK -> {
                            state = state.copy(liveCells = strokeTracker.cellsForLive.toSet(), livePath = emptyList())
                        }
                    }
                }
            }
        }
    }
}
