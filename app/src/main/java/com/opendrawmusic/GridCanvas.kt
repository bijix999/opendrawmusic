package com.opendrawmusic

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.concurrent.atomic.AtomicBoolean

internal data class GridCanvasState(
    val project: MusicProject,
    val displayedFrame: ProjectFrame,
    val isPlaying: Boolean,
    val outgoingStrokes: List<ProjectStroke>,
    val outgoingAlpha: Float,
    val incomingAlpha: Float,
    val fadeInCells: Set<Int>,
    val fadeInAlpha: Float,
    val playheadStep: Float,
    val instrumentOptions: List<InstrumentOption>,
    val brushType: BrushType,
    val brushSize: BrushSize
)

internal data class GridCanvasCallbacks(
    val onStrokeStart: () -> Unit,
    val onCellsPainted: (Set<Int>, List<Pair<Float, Float>>) -> Unit,
    val onAdvanceFrame: () -> Unit,
    val onSelectedRowChange: (Int) -> Unit,
    val onDrawRowPreview: (GridNoteHit) -> Unit,
    val onCancelDrawPreview: () -> Unit
)

@Composable
internal fun GridCanvas(
    state: GridCanvasState,
    callbacks: GridCanvasCallbacks,
    strokeColorFor: (ProjectStroke) -> Color,
    modifier: Modifier = Modifier
) {
    val project = state.project
    val layers = state.displayedFrame.layers
    val activeLayerIndex = state.displayedFrame.safeActiveLayerIndex
    val isPlaying = state.isPlaying
    val outgoingStrokes = state.outgoingStrokes
    val outgoingAlpha = state.outgoingAlpha
    val incomingAlpha = state.incomingAlpha
    val fadeInCells = state.fadeInCells
    val fadeInAlpha = state.fadeInAlpha
    val playheadStep = state.playheadStep
    val instrumentOptions = state.instrumentOptions
    val brushType = state.brushType
    val brushSize = state.brushSize
    var liveCells by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var livePath by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val currentOnStrokeStart by rememberUpdatedState(callbacks.onStrokeStart)
    val currentOnLiveChange by rememberUpdatedState<(Set<Int>, List<Offset>) -> Unit> { cells, path ->
        liveCells = cells
        livePath = path
    }
    val currentOnCellsPainted by rememberUpdatedState(callbacks.onCellsPainted)
    val currentOnAdvanceFrame by rememberUpdatedState(callbacks.onAdvanceFrame)
    val currentOnSelectedRowChange by rememberUpdatedState(callbacks.onSelectedRowChange)
    val currentOnDrawRowPreview by rememberUpdatedState(callbacks.onDrawRowPreview)
    val currentOnCancelDrawPreview by rememberUpdatedState(callbacks.onCancelDrawPreview)
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    val wheelScrollGate = remember { AtomicBoolean(false) }
    val outgoingCellColors = remember(outgoingStrokes, instrumentOptions, brushType) {
        if (outgoingStrokes.isEmpty()) emptyMap()
        else buildMap<Int, Color> {
            outgoingStrokes.forEach { stroke ->
                if (brushType == BrushType.FREE_DRAW) return@forEach
                val color = strokeColorFor(stroke)
                stroke.cells.forEach { put(it, color) }
            }
        }
    }
    val cellColors = remember(layers, activeLayerIndex, instrumentOptions, liveCells, brushType) {
        val colors = mutableMapOf<Int, Color>()
        layers.forEachIndexed { layerIdx, layer ->
            if (!layer.visible) return@forEachIndexed
            val layerAlpha = if (layerIdx == activeLayerIndex) 1f else 0.35f
            layer.strokes.forEach { stroke ->
                if (brushType == BrushType.FREE_DRAW) return@forEach
                val color = strokeColorFor(stroke).let { it.copy(alpha = it.alpha * layerAlpha) }
                stroke.cells.forEach { colors[it] = color }
            }
        }
        // Live brush feedback (§3.5): cells picked up so far, in the brush colour.
        if (liveCells.isNotEmpty() && project.selectedTool == "BRUSH") {
            val live = strokeColorFor(ProjectStroke(project.selectedInstrument, "BRUSH", emptyList(), emptyList()))
            liveCells.forEach { cell -> colors[cell] = live }
        }
        colors
    }
    val palette = LocalAppPalette.current
    val scrollbarTouchWidthPx = with(LocalDensity.current) { 12.dp.toPx() }
    var verticalScrollOffsetPx by remember { mutableFloatStateOf(0f) }
    var viewportWidthPx by remember { mutableFloatStateOf(0f) }
    var viewportHeightPx by remember { mutableFloatStateOf(0f) }
    var activeDrawRow by remember { mutableIntStateOf(-1) }
    var isActivelyDrawing by remember { mutableStateOf(false) }
    var isAutoScrollCandidate by remember { mutableStateOf(false) }
    var lastPointerScreenPos by remember { mutableStateOf(Offset.Zero) }
    var activeCollectCallback by remember { mutableStateOf<((Offset) -> Unit)?>(null) }
    val autoScrollController = remember { EdgeAutoScrollController() }
    var initializedProjectId by remember { mutableStateOf("") }
    val cellSizePx = squareCellSize(viewportWidthPx, project.steps)
    val totalGridHeightPx = cellSizePx * project.rows.toFloat()
    val maxScrollPx = (totalGridHeightPx - viewportHeightPx).coerceAtLeast(0f)

    LaunchedEffect(project.id, project.rows, project.steps, viewportWidthPx, viewportHeightPx) {
        verticalScrollOffsetPx = when {
            viewportWidthPx <= 0f || viewportHeightPx <= 0f -> 0f
            initializedProjectId != project.id -> {
                initializedProjectId = project.id
                val targetCenterRow = project.rows * 0.53f
                clampedVerticalScrollOffset(
                    targetCenterRow * cellSizePx - viewportHeightPx * 0.5f,
                    totalGridHeightPx,
                    viewportHeightPx
                )
            }
            else -> clampedVerticalScrollOffset(
                verticalScrollOffsetPx,
                totalGridHeightPx,
                viewportHeightPx
            )
        }
        if (cellSizePx > 0f && viewportHeightPx > 0f) {
            val centerRow = ((verticalScrollOffsetPx + viewportHeightPx * 0.5f) / cellSizePx)
                .toInt()
                .coerceIn(0, project.rows - 1)
            currentOnSelectedRowChange(centerRow)
        }
    }
    LaunchedEffect(verticalScrollOffsetPx, viewportHeightPx, cellSizePx) {
        if (cellSizePx > 0f && viewportHeightPx > 0f) {
            val centerRow = ((verticalScrollOffsetPx + viewportHeightPx * 0.5f) / cellSizePx)
                .toInt()
                .coerceIn(0, project.rows - 1)
            currentOnSelectedRowChange(centerRow)
        }
    }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            activeDrawRow = -1
            isActivelyDrawing = false
            isAutoScrollCandidate = false
            autoScrollController.reset()
            currentOnCancelDrawPreview()
        }
    }
    LaunchedEffect(isAutoScrollCandidate, maxScrollPx) {
        if (!isAutoScrollCandidate || maxScrollPx <= 0f) return@LaunchedEffect
        var prevNs = withFrameNanos { it }
        while (isAutoScrollCandidate && maxScrollPx > 0f) {
            val nowNs = withFrameNanos { it }
            val dtSeconds = ((nowNs - prevNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            prevNs = nowNs
            val velocity = autoScrollController.stepVelocity(
                screenY = lastPointerScreenPos.y,
                viewportHeightPx = viewportHeightPx,
                cellSizePx = cellSizePx,
                scrollOffsetPx = verticalScrollOffsetPx,
                maxScrollPx = maxScrollPx,
                nowNs = nowNs
            )
            if (velocity != 0f) {
                val nextOffset = clampedVerticalScrollOffset(
                    verticalScrollOffsetPx + velocity * dtSeconds,
                    totalGridHeightPx,
                    viewportHeightPx
                )
                if (nextOffset != verticalScrollOffsetPx) {
                    verticalScrollOffsetPx = nextOffset
                    activeCollectCallback?.invoke(lastPointerScreenPos)
                }
            }
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { newSize ->
                viewportWidthPx = newSize.width.toFloat()
                viewportHeightPx = newSize.height.toFloat()
            }
            .onGloballyPositioned { coordinates ->
                viewportWidthPx = coordinates.size.width.toFloat()
                viewportHeightPx = coordinates.size.height.toFloat()
            }
    ) {
        Canvas(
            modifier = Modifier
            .matchParentSize()
            .semantics { contentDescription = "note grid" }
            .background(palette.gridBackground)
            .pointerInput(project.selectedTool, project.selectedInstrument, project.rootMidi, project.scale, project.steps, project.rows, brushType, brushSize, scrollbarTouchWidthPx) {
                awaitEachGesture {
                    val tracker = CrossFrameStrokeTracker(project.steps, project.rows)
                    val rowPreviewTracker = DrawRowPreviewTracker()
                    val path = mutableListOf<Offset>()
                    val isBrush = project.selectedTool == "BRUSH"
                    var isTwoFingerPan = false
                    var isScrollbarDrag = false
                    var gestureFinished = false
                    var rowFeedbackEnabled = false
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        wheelScrollGate.set(false)
                        isScrollbarDrag = maxScrollPx > 0f &&
                            down.position.x >= size.width - scrollbarTouchWidthPx
                        currentOnStrokeStart()
                        rowFeedbackEnabled = canActivateDrawRowPreview(
                            selectedTool = project.selectedTool,
                            isPlaying = currentIsPlaying,
                            isTwoFingerPan = false,
                            isScrollbarDrag = isScrollbarDrag,
                            isMouseWheelScroll = wheelScrollGate.get()
                        )
                        isActivelyDrawing = rowFeedbackEnabled
                        if (!rowFeedbackEnabled) currentOnCancelDrawPreview()
                        fun updateActiveDrawRow(position: Offset) {
                            if (position.x < 0f || position.y < 0f || position.x >= size.width || position.y >= size.height) return
                            val canHighlight = canActivateDrawRowPreview(
                                selectedTool = project.selectedTool,
                                isPlaying = currentIsPlaying,
                                isTwoFingerPan = isTwoFingerPan,
                                isScrollbarDrag = isScrollbarDrag,
                                isMouseWheelScroll = wheelScrollGate.get()
                            )
                            if (!canHighlight) {
                                rowFeedbackEnabled = false
                                rowPreviewTracker.reset()
                                activeDrawRow = -1
                                isActivelyDrawing = false
                                currentOnCancelDrawPreview()
                                return
                            }
                            if (!rowFeedbackEnabled) return
                            val hit = gridNoteAtViewportY(
                                viewportY = position.y,
                                verticalScrollOffsetPx = verticalScrollOffsetPx,
                                cellSizePx = cellSizePx,
                                rows = project.rows,
                                rootMidi = project.rootMidi,
                                scaleId = project.scale
                            )
                            activeDrawRow = hit.row
                            isActivelyDrawing = true
                            currentOnSelectedRowChange(hit.row)
                            rowPreviewTracker.rowsToTrigger(hit.row, project.rows).forEach { previewRow ->
                                currentOnDrawRowPreview(
                                    GridNoteHit(
                                        row = previewRow,
                                        midiNote = midiForLine(
                                            previewRow + 1,
                                            project.rootMidi,
                                            project.scale,
                                            project.rows
                                        )
                                    )
                                )
                            }
                        }
                        fun collect(position: Offset) {
                            if (position.x < 0f || position.y < 0f || position.x >= size.width || position.y >= size.height) return
                            updateActiveDrawRow(position)
                            val normX = (position.x / size.width).coerceIn(0f, 1f)
                            val normY = ((position.y + verticalScrollOffsetPx) / totalGridHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                            when (val result = tracker.onPoint(normX, normY, isBrush, brushSize.level)) {
                                CrossFrameStrokeTracker.EventResult.Ignored -> return
                                is CrossFrameStrokeTracker.EventResult.AdvanceEdge -> {
                                    // Fix 17 v2 (Opsi B): commit old frame (incl. step 23), advance
                                    // to next/new frame, and show connection cell (step 0, line L)
                                    // while keeping gesture alive with relative ratchet xRef.
                                    path.clear()
                                    currentOnCellsPainted(result.committedCells, result.committedPoints)
                                    currentOnAdvanceFrame()
                                    if (!isBrush) {
                                        currentOnLiveChange(emptySet(), emptyList())
                                    } else {
                                        when (brushType) {
                                            BrushType.FREE_DRAW -> {
                                                val connY = ((result.connectionLine + 0.5f) / project.rows.toFloat()) * totalGridHeightPx
                                                path.add(Offset(0f, connY.coerceIn(0f, totalGridHeightPx.coerceAtLeast(1f) - 1f)))
                                                currentOnLiveChange(emptySet(), path.toList())
                                            }
                                            BrushType.BLOCK -> {
                                                currentOnLiveChange(tracker.cellsForLive.toSet(), emptyList())
                                            }
                                        }
                                    }
                                }
                                is CrossFrameStrokeTracker.EventResult.Draw -> {
                                    if (isBrush) {
                                        when (brushType) {
                                            BrushType.FREE_DRAW -> {
                                                val liveX = if (tracker.relativeMode) {
                                                    ((normX - tracker.xRef).coerceIn(0f, 1f) * size.width)
                                                } else {
                                                    position.x
                                                }
                                                val absY = toAbsoluteCanvasY(position.y, verticalScrollOffsetPx)
                                                path.add(Offset(
                                                    liveX.coerceIn(0f, size.width - 1f),
                                                    absY.coerceIn(0f, totalGridHeightPx.coerceAtLeast(1f) - 1f)
                                                ))
                                                currentOnLiveChange(emptySet(), path.toList())
                                            }
                                            BrushType.BLOCK -> {
                                                currentOnLiveChange(tracker.cellsForLive.toSet(), emptyList())
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        down.consume()
                        if (!isScrollbarDrag) {
                            lastPointerScreenPos = down.position
                            activeCollectCallback = ::collect
                            autoScrollController.onGestureStart(down.position.y, viewportHeightPx, cellSizePx, System.nanoTime())
                            isAutoScrollCandidate = true
                            updateActiveDrawRow(down.position)
                        }
                        var previousMidY: Float? = null
                        do {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }
                            if (isScrollbarDrag) {
                                event.changes.forEach { it.consume() }
                            } else if (pressedChanges.size >= 2) {
                                isTwoFingerPan = true
                                isAutoScrollCandidate = false
                                autoScrollController.reset()
                                rowFeedbackEnabled = false
                                rowPreviewTracker.reset()
                                activeDrawRow = -1
                                isActivelyDrawing = false
                                currentOnCancelDrawPreview()
                                val midY = pressedChanges.map { it.position.y }.average().toFloat()
                                previousMidY?.let { previous ->
                                    val delta = midY - previous
                                    verticalScrollOffsetPx = clampedVerticalScrollOffset(
                                        verticalScrollOffsetPx - delta,
                                        totalGridHeightPx,
                                        viewportHeightPx
                                    )
                                }
                                previousMidY = midY
                                pressedChanges.forEach { it.consume() }
                            } else {
                                previousMidY = null
                                event.changes.forEach { change ->
                                    if (change.pressed && !isTwoFingerPan) {
                                        lastPointerScreenPos = change.position
                                        autoScrollController.onPointerMove(change.position.y, viewportHeightPx, cellSizePx, System.nanoTime())
                                        collect(change.position)
                                    }
                                    change.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        gestureFinished = true
                        // Finger lifted: commit any cells painted on the active frame.
                        if (tracker.paintedCells.isNotEmpty()) {
                            currentOnCellsPainted(tracker.paintedCells.toSet(), tracker.points.toList())
                        }
                    } finally {
                        if (!gestureFinished) currentOnCancelDrawPreview()
                        isAutoScrollCandidate = false
                        activeCollectCallback = null
                        autoScrollController.reset()
                        rowPreviewTracker.reset()
                        activeDrawRow = -1
                        isActivelyDrawing = false
                        currentOnLiveChange(emptySet(), emptyList())
                    }
                }
            }
            .pointerInput(project.id, maxScrollPx) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { change ->
                            val deltaY = change.scrollDelta.y
                            if (deltaY != 0f && maxScrollPx > 0f) {
                                wheelScrollGate.set(true)
                                activeDrawRow = -1
                                isActivelyDrawing = false
                                currentOnCancelDrawPreview()
                                verticalScrollOffsetPx = clampedVerticalScrollOffset(
                                    verticalScrollOffsetPx + deltaY * 18f,
                                    totalGridHeightPx,
                                    viewportHeightPx
                                )
                                change.consume()
                            }
                        }
                    }
                }
            }
    ) {
        val cellWidth: Float = squareCellSize(size.width, project.steps)
        val cellHeight: Float = cellWidth
        val totalGridHeight: Float = cellHeight * project.rows.toFloat()
        if (playheadStep >= 0f && playheadStep < project.steps.toFloat()) {
            val playX = playheadXForStep(playheadStep, size.width, project.steps)
            drawRect(Color(0x183A9D7A), topLeft = Offset(playX, 0f), size = Size(cellWidth, size.height))
        }
        if (isActivelyDrawing && activeDrawRow in 0 until project.rows && project.selectedTool == "BRUSH" && !isPlaying) {
            drawRect(
                color = palette.primary.copy(alpha = 0.18f),
                topLeft = Offset(0f, activeDrawRow * cellHeight - verticalScrollOffsetPx),
                size = Size(size.width, cellHeight)
            )
        }
        if (outgoingAlpha > 0f && outgoingCellColors.isNotEmpty()) {
            outgoingCellColors.forEach { (cell, color) ->
                val row = cell / project.steps
                val step = cell % project.steps
                if (row in 0 until project.rows && step in 0 until project.steps) {
                    drawRect(
                        color.copy(alpha = color.alpha * outgoingAlpha),
                        topLeft = Offset(step.toFloat() * cellWidth + 1f, row.toFloat() * cellHeight - verticalScrollOffsetPx + 1f),
                        size = Size((cellWidth - 2f).coerceAtLeast(1f), (cellHeight - 2f).coerceAtLeast(1f))
                    )
                }
            }
        }
        cellColors.forEach { (cell, color) ->
            val row = cell / project.steps
            val step = cell % project.steps
            if (row in 0 until project.rows && step in 0 until project.steps) {
                val cellAlpha = if (cell in fadeInCells) incomingAlpha * fadeInAlpha else incomingAlpha
                drawRect(
                    color.copy(alpha = color.alpha * cellAlpha),
                    topLeft = Offset(step.toFloat() * cellWidth + 1f, row.toFloat() * cellHeight - verticalScrollOffsetPx + 1f),
                    size = Size((cellWidth - 2f).coerceAtLeast(1f), (cellHeight - 2f).coerceAtLeast(1f))
                )
            }
        }
        val liveStrokeWidth = when (brushSize) {
            BrushSize.SMALL -> 3f
            BrushSize.MEDIUM -> 6f
            BrushSize.LARGE -> 10f
        }
        if (outgoingAlpha > 0f) {
            outgoingStrokes.forEach { stroke ->
                if (brushType == BrushType.FREE_DRAW) drawFreeDrawStroke(
                    stroke,
                    liveStrokeWidth,
                    strokeColorFor = strokeColorFor,
                    alpha = outgoingAlpha,
                    gridHeightPx = totalGridHeight,
                    verticalScrollOffsetPx = verticalScrollOffsetPx,
                    steps = project.steps,
                    rows = project.rows
                )
            }
        }
        layers.forEachIndexed { layerIdx, layer ->
            if (!layer.visible) return@forEachIndexed
            val layerAlpha = if (layerIdx == activeLayerIndex) 1f else 0.35f
            layer.strokes.forEach { stroke ->
                if (brushType == BrushType.FREE_DRAW) drawFreeDrawStroke(
                    stroke,
                    liveStrokeWidth,
                    strokeColorFor = strokeColorFor,
                    alpha = incomingAlpha * layerAlpha,
                    gridHeightPx = totalGridHeight,
                    verticalScrollOffsetPx = verticalScrollOffsetPx,
                    steps = project.steps,
                    rows = project.rows
                )
            }
        }
        drawGridLines(
            palette,
            accentBeats = true,
            steps = project.steps,
            rows = project.rows,
            horizontalSpacingOverride = cellHeight,
            verticalScrollOffsetPx = verticalScrollOffsetPx
        )
        if (livePath.size == 1) {
            val pt = livePath[0]
            drawCircle(
                palette.liveStroke,
                radius = liveStrokeWidth * 0.75f,
                center = Offset(pt.x, pt.y - verticalScrollOffsetPx)
            )
        } else if (livePath.size > 1) {
            for (i in 0 until livePath.lastIndex) {
                val p0 = livePath[i]
                val p1 = livePath[i + 1]
                drawLine(
                    palette.liveStroke,
                    Offset(p0.x, p0.y - verticalScrollOffsetPx),
                    Offset(p1.x, p1.y - verticalScrollOffsetPx),
                    strokeWidth = liveStrokeWidth,
                    cap = StrokeCap.Round
                )
            }
        }
    }
    if (maxScrollPx > 0f) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(12.dp)
                .background(Color.Transparent)
                .pointerInput(maxScrollPx, viewportHeightPx, totalGridHeightPx) {
                    detectDragGestures(
                        onDragStart = { position ->
                            val thumbRatio = (viewportHeightPx / totalGridHeightPx).coerceIn(0.08f, 1f)
                            val thumbHeightPx = viewportHeightPx * thumbRatio
                            val thumbTravelPx = (viewportHeightPx - thumbHeightPx).coerceAtLeast(1f)
                            val requestedTop = position.y - thumbHeightPx * 0.5f
                            val fraction = (requestedTop / thumbTravelPx).coerceIn(0f, 1f)
                            verticalScrollOffsetPx = clampedVerticalScrollOffset(
                                fraction * maxScrollPx,
                                totalGridHeightPx,
                                viewportHeightPx
                            )
                        },
                        onDrag = { _, dragAmount ->
                            val thumbRatio = (viewportHeightPx / totalGridHeightPx).coerceIn(0.08f, 1f)
                            val thumbHeightPx = viewportHeightPx * thumbRatio
                            val thumbTravelPx = (viewportHeightPx - thumbHeightPx).coerceAtLeast(1f)
                            val scrollDelta = dragAmount.y / thumbTravelPx * maxScrollPx
                            verticalScrollOffsetPx = clampedVerticalScrollOffset(
                                verticalScrollOffsetPx + scrollDelta,
                                totalGridHeightPx,
                                viewportHeightPx
                            )
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val ratio = (size.height / totalGridHeightPx).coerceIn(0.08f, 1f)
                val thumbHeight = size.height * ratio
                val thumbTravel = (size.height - thumbHeight).coerceAtLeast(0f)
                val thumbTop = if (maxScrollPx > 0f) thumbTravel * verticalScrollOffsetPx / maxScrollPx else 0f
                drawRoundRect(
                    color = palette.textSecondary.copy(alpha = 0.22f),
                    topLeft = Offset(size.width - 4f, 0f),
                    size = Size(4f, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f)
                )
                drawRoundRect(
                    color = palette.primary.copy(alpha = 0.82f),
                    topLeft = Offset(size.width - 6f, thumbTop),
                    size = Size(6f, thumbHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f)
                )
            }
        }
    }
    }
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFreeDrawStroke(
    stroke: ProjectStroke,
    strokeWidth: Float,
    strokeColorFor: (ProjectStroke) -> Color,
    alpha: Float = 1f,
    gridHeightPx: Float = size.height,
    verticalScrollOffsetPx: Float = 0f,
    steps: Int = DEFAULT_STEPS,
    rows: Int = PITCH_LINES
) {
    val pts = strokeRenderPoints(stroke, steps, rows)
    if (pts.isEmpty()) return
    val color = strokeColorFor(stroke).let { it.copy(alpha = it.alpha * alpha) }
    if (pts.size == 1) {
        drawCircle(
            color,
            radius = strokeWidth * 0.75f,
            center = Offset(pts[0].first * size.width, pts[0].second * gridHeightPx - verticalScrollOffsetPx)
        )
        return
    }
    for (i in 0 until pts.lastIndex) {
        drawLine(
            color = color,
            start = Offset(pts[i].first * size.width, pts[i].second * gridHeightPx - verticalScrollOffsetPx),
            end = Offset(pts[i + 1].first * size.width, pts[i + 1].second * gridHeightPx - verticalScrollOffsetPx),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGridLines(
    palette: AppThemePalette,
    accentBeats: Boolean,
    steps: Int,
    rows: Int,
    horizontalSpacingOverride: Float? = null,
    verticalScrollOffsetPx: Float = 0f
) {
    val safeSteps = steps.coerceAtLeast(1)
    val verticalSpacing = size.width / safeSteps.toFloat()
    for (line in 0..safeSteps) {
        val x = line * verticalSpacing
        val strong = accentBeats && line % 4 == 0
        drawLine(
            if (strong) palette.gridBeatLine else palette.gridLine,
            Offset(x, 0f),
            Offset(x, size.height),
            strokeWidth = if (strong) 0.7f else 0.45f
        )
    }
    val safeRows = rows.coerceAtLeast(1)
    val horizontalSpacing = horizontalSpacingOverride ?: (size.height / safeRows.toFloat())
    for (line in 0..safeRows) {
        val y = if (horizontalSpacingOverride != null) {
            line * horizontalSpacing - verticalScrollOffsetPx
        } else {
            line * horizontalSpacing
        }
        drawLine(palette.gridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.617f)
    }
}
