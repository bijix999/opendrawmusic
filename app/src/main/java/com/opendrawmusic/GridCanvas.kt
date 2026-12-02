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
    val currentOnStrokeStart by rememberUpdatedState(callbacks.onStrokeStart)
    val currentOnCellsPainted by rememberUpdatedState(callbacks.onCellsPainted)
    val currentOnAdvanceFrame by rememberUpdatedState(callbacks.onAdvanceFrame)
    val currentOnSelectedRowChange by rememberUpdatedState(callbacks.onSelectedRowChange)
    val currentOnDrawRowPreview by rememberUpdatedState(callbacks.onDrawRowPreview)
    val currentOnCancelDrawPreview by rememberUpdatedState(callbacks.onCancelDrawPreview)
    val palette = LocalAppPalette.current
    val scrollbarTouchWidthPx = with(LocalDensity.current) { 12.dp.toPx() }
    val controller = remember { GridInteractionController() }
    var interactionState by remember { mutableStateOf(controller.state) }

    fun dispatchController(effects: List<GridEffect>) {
        interactionState = controller.state
        effects.forEach { effect ->
            when (effect) {
                is GridEffect.SelectedRowChanged -> currentOnSelectedRowChange(effect.row)
                is GridEffect.DrawRowPreview -> currentOnDrawRowPreview(effect.hit)
                GridEffect.CancelDrawPreview -> currentOnCancelDrawPreview()
                GridEffect.StrokeStart -> currentOnStrokeStart()
                is GridEffect.CellsPainted -> currentOnCellsPainted(effect.cells, effect.points)
                GridEffect.AdvanceFrame -> currentOnAdvanceFrame()
            }
        }
    }

    val liveCells = interactionState.liveCells
    val livePath = interactionState.livePath
    val verticalScrollOffsetPx = interactionState.verticalScrollOffsetPx
    val totalGridHeightPx = interactionState.totalGridHeightPx
    val maxScrollPx = interactionState.maxScrollPx
    val activeDrawRow = interactionState.activeDrawRow
    val isActivelyDrawing = interactionState.isActivelyDrawing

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

    LaunchedEffect(
        project.id,
        project.steps,
        project.rows,
        project.rootMidi,
        project.scale,
        project.selectedTool,
        brushType,
        brushSize,
        isPlaying,
        scrollbarTouchWidthPx
    ) {
        dispatchController(
            controller.updateConfig(
                GridConfig(
                    projectId = project.id,
                    steps = project.steps,
                    rows = project.rows,
                    rootMidi = project.rootMidi,
                    scaleId = project.scale,
                    selectedTool = project.selectedTool,
                    brushType = brushType,
                    brushSize = brushSize,
                    isPlaying = isPlaying,
                    scrollbarTouchWidthPx = scrollbarTouchWidthPx
                )
            )
        )
    }

    LaunchedEffect(interactionState.isAutoScrollCandidate, maxScrollPx) {
        if (!interactionState.isAutoScrollCandidate || maxScrollPx <= 0f) return@LaunchedEffect
        var prevNs = withFrameNanos { it }
        while (interactionState.isAutoScrollCandidate && interactionState.maxScrollPx > 0f) {
            val nowNs = withFrameNanos { it }
            val dtSeconds = ((nowNs - prevNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            prevNs = nowNs
            dispatchController(controller.onAutoScrollTick(nowNs, dtSeconds))
        }
    }

    Box(
        modifier = modifier
            .onSizeChanged { newSize ->
                dispatchController(controller.setViewportSize(newSize.width.toFloat(), newSize.height.toFloat()))
            }
            .onGloballyPositioned { coordinates ->
                dispatchController(controller.setViewportSize(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
            }
    ) {
        Canvas(
            modifier = Modifier
            .matchParentSize()
            .semantics { contentDescription = "note grid" }
            .background(palette.gridBackground)
            .pointerInput(project.id) {
                awaitEachGesture {
                    var gestureFinished = false
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        dispatchController(
                            controller.onGestureDown(down.position.x, down.position.y, System.nanoTime())
                        )
                        do {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }
                            if (pressedChanges.size >= 2) {
                                val midY = pressedChanges.map { it.position.y }.average().toFloat()
                                dispatchController(controller.onTwoFingerPan(midY))
                                pressedChanges.forEach { it.consume() }
                            } else {
                                controller.onTwoFingerPanEnded()
                                val nowNs = System.nanoTime()
                                event.changes.forEach { change ->
                                    if (change.pressed) {
                                        dispatchController(
                                            controller.onPointerMove(change.position.x, change.position.y, nowNs)
                                        )
                                    }
                                    change.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        gestureFinished = true
                    } finally {
                        dispatchController(controller.onGestureUp(cancelled = !gestureFinished))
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
                                dispatchController(controller.onWheelScroll(deltaY))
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
                .pointerInput(maxScrollPx) {
                    detectDragGestures(
                        onDragStart = { position ->
                            dispatchController(controller.onScrollbarDragStart(position.y))
                        },
                        onDrag = { _, dragAmount ->
                            dispatchController(controller.onScrollbarDragDelta(dragAmount.y))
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
