package com.opendrawmusic

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

const val TEMPO_SLIDER_MIN_BPM = 60
const val TEMPO_SLIDER_MAX_BPM = 200

/** Normalized 0..1 track position for [bpm] on the 60..200 BPM tempo slider. */
fun tempoSliderFractionForBpm(bpm: Int): Float =
    ((bpm - TEMPO_SLIDER_MIN_BPM).toFloat() / (TEMPO_SLIDER_MAX_BPM - TEMPO_SLIDER_MIN_BPM).toFloat())
        .coerceIn(0f, 1f)

/** Converts a normalized 0..1 track position to an integer BPM in 60..200 (step 1 BPM). */
fun bpmFromTempoSliderFraction(fraction: Float): Int =
    (TEMPO_SLIDER_MIN_BPM + (fraction.coerceIn(0f, 1f) * (TEMPO_SLIDER_MAX_BPM - TEMPO_SLIDER_MIN_BPM)).roundToInt())
        .coerceIn(TEMPO_SLIDER_MIN_BPM, TEMPO_SLIDER_MAX_BPM)

/** Three discrete brush/eraser sizes (1x1, 2x2, 3x3 cells). Resets to SMALL on app launch. */
enum class BrushSize(val level: Int, val label: String) {
    SMALL(1, "Small"),
    MEDIUM(2, "Medium"),
    LARGE(3, "Large")
}

fun sliderFractionForBrushSize(size: BrushSize): Float = when (size) {
    BrushSize.SMALL -> 0f
    BrushSize.MEDIUM -> 0.5f
    BrushSize.LARGE -> 1f
}

fun brushSizeFromSliderFraction(fraction: Float): BrushSize = when {
    fraction < 0.25f -> BrushSize.SMALL
    fraction < 0.75f -> BrushSize.MEDIUM
    else -> BrushSize.LARGE
}

enum class BrushType(val label: String, val toolId: String) {
    FREE_DRAW("Free draw", "TRUE_FREE_DRAW"),
    BLOCK("Block", "BRUSH")
}

fun isLandscapeLayout(widthDp: Float, heightDp: Float): Boolean = widthDp >= 600f || widthDp > heightDp

fun responsiveSideRailWidthDp(widthDp: Float): Float = (widthDp * 0.34f).coerceIn(248f, 320f)

fun responsiveSectionGapDp(widthDp: Float, heightDp: Float): Float =
    ((heightDp / 840f) * 16f).coerceIn(6f, if (widthDp < 340f) 10f else 18f)

fun fontScaleClampedSp(baseSp: Float, fontScale: Float, minSp: Float = 11f): Float =
    if (fontScale <= 1.05f) baseSp
    else (baseSp / (1f + (fontScale - 1f) * 0.65f)).coerceAtLeast(minSp)

fun estimatedLandscapeGridHeightDp(
    windowHeightDp: Float,
    readoutDp: Float = 22f,
    stripDp: Float = 56f,
    verticalPaddingDp: Float = 16f
): Float = (windowHeightDp - readoutDp - stripDp - verticalPaddingDp).coerceAtLeast(0f)

/** Step duration in milliseconds: 60 / BPM / 4 * 1000. */
fun stepDurationMs(bpm: Int): Double = 60_000.0 / bpm.toDouble() / 4.0

/** Audio frames per sequencer step at [sampleRate] Hz for [bpm]. */
fun framesPerStepForBpm(sampleRate: Int, bpm: Int): Int =
    (sampleRate * 60.0f / bpm.toFloat() / 4.0f).toInt().coerceAtLeast(1)

const val FRAME_CROSSFADE_DURATION_MS = 200L
const val STROKE_FADE_IN_DURATION_MS = 150L

/**
 * Computes continuous playhead position in step units [0f, maxSteps] from the current
 * [stepIndex], [elapsedMs] since step start, and [stepDurationMs]. Returns -1f when inactive.
 */
fun continuousPlayheadStep(
    stepIndex: Int,
    elapsedMs: Double,
    stepDurationMs: Double,
    maxSteps: Int = DEFAULT_STEPS
): Float {
    if (stepIndex < 0 || stepIndex >= maxSteps || stepDurationMs <= 0.0) return -1f
    val fraction = (elapsedMs / stepDurationMs).coerceIn(0.0, 1.0).toFloat()
    return (stepIndex.toFloat() + fraction).coerceIn(0f, maxSteps.toFloat())
}

/** Pixel x coordinate for [continuousStep] on a grid of width [gridWidth]. */
fun playheadXForStep(continuousStep: Float, gridWidth: Float, maxSteps: Int = DEFAULT_STEPS): Float {
    if (continuousStep < 0f || maxSteps <= 0) return -1f
    return continuousStep * (gridWidth / maxSteps.toFloat())
}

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

data class GridNoteHit(val row: Int, val midiNote: Int?)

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

/** Linear 200 ms frame crossfade alphas: (outgoingAlpha, incomingAlpha). */
fun frameCrossfadeAlphas(elapsedMs: Long, durationMs: Long = FRAME_CROSSFADE_DURATION_MS): Pair<Float, Float> {
    if (durationMs <= 0L) return 0f to 1f
    val progress = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    return (1f - progress) to progress
}

/** Linear 150 ms fade-in alpha [0f, 1f] for a committed Free-draw stroke. */
fun strokeFadeInAlpha(elapsedMs: Long, durationMs: Long = STROKE_FADE_IN_DURATION_MS): Float {
    if (durationMs <= 0L) return 1f
    return (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

data class ProjectStroke(
    val instrument: String,
    val tool: String,
    val points: List<Pair<Float, Float>>,
    val cells: List<Int>
)

fun strokeRenderPoints(stroke: ProjectStroke, steps: Int, rows: Int): List<Pair<Float, Float>> {
    if (stroke.points.isNotEmpty()) return stroke.points
    val safeSteps = steps.coerceAtLeast(1)
    val safeRows = rows.coerceAtLeast(1)
    return stroke.cells.mapNotNull { cell ->
        val step = cell % safeSteps
        val row = cell / safeSteps
        if (row !in 0 until safeRows) null
        else ((step.toFloat() + 0.5f) / safeSteps.toFloat()) to
            ((row.toFloat() + 0.5f) / safeRows.toFloat())
    }
}

/**
 * Applies a brush or eraser edit to [before] strokes.
 * Eraser removes an entire `TRUE_FREE_DRAW` stroke if any of its cells are touched,
 * while trimming individual cells from `BRUSH` block strokes.
 */
fun applyStrokeEdit(
    before: List<ProjectStroke>,
    activeTool: String,
    instrument: String,
    brushToolId: String,
    cells: Set<Int>,
    points: List<Pair<Float, Float>>
): List<ProjectStroke> {
    if (cells.isEmpty()) return before
    return if (activeTool == "ERASER") {
        before.mapNotNull { stroke ->
            if (stroke.tool == "TRUE_FREE_DRAW") {
                if (stroke.cells.any(cells::contains)) null else stroke
            } else {
                val remaining = stroke.cells.filterNot(cells::contains)
                if (remaining.isEmpty()) null else stroke.copy(cells = remaining)
            }
        }
    } else {
        before + ProjectStroke(instrument, brushToolId, points, cells.toList())
    }
}

data class ProjectLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Layer 1",
    val instrument: String = "SF_SOFT_KEY",
    val strokes: List<ProjectStroke> = emptyList(),
    val visible: Boolean = true
) {
    fun deepCopy(): ProjectLayer = copy(
        strokes = strokes.map { it.copy(points = it.points.toList(), cells = it.cells.toList()) }
    )

    fun cloneForPaste(targetName: String = name): ProjectLayer = deepCopy().copy(
        id = UUID.randomUUID().toString(),
        name = targetName
    )
}

sealed class ClipboardPayload {
    data class Frame(val frame: ProjectFrame) : ClipboardPayload()
    data class Layer(val layer: ProjectLayer) : ClipboardPayload()
}

fun pasteLayerAsNewFrame(project: MusicProject, layer: ProjectLayer, insertIndex: Int): MusicProject {
    val cloned = layer.cloneForPaste("Layer 1")
    val newFrame = ProjectFrame(layers = listOf(cloned), activeLayerIndex = 0)
    return project.insertFrameAt(insertIndex, newFrame).copy(
        selectedInstrument = cloned.instrument,
        updatedAt = System.currentTimeMillis()
    )
}

fun pasteLayerIntoFrame(project: MusicProject, layer: ProjectLayer, targetFrameIndex: Int): MusicProject {
    if (targetFrameIndex !in project.frames.indices) return project
    val existingLayers = project.frames[targetFrameIndex].layers
    val cloned = layer.cloneForPaste("Layer ${existingLayers.size + 1}")
    val nextLayers = existingLayers + cloned
    return project.withFrameLayers(targetFrameIndex, nextLayers, nextLayers.lastIndex).copy(
        updatedAt = System.currentTimeMillis()
    )
}

/**
 * One frame of the song. A frame holds an unlimited list of [layers], each with its own
 * instrument, strokes, and visibility. Visible layers play together and are exported.
 */
data class ProjectFrame(
    val layers: List<ProjectLayer> = listOf(ProjectLayer()),
    val activeLayerIndex: Int = 0
) {
    constructor(strokes: List<ProjectStroke>) : this(
        layers = listOf(
            ProjectLayer(
                name = "Layer 1",
                instrument = strokes.firstOrNull()?.instrument ?: "SF_SOFT_KEY",
                strokes = strokes,
                visible = true
            )
        ),
        activeLayerIndex = 0
    )

    val safeActiveLayerIndex: Int
        get() = activeLayerIndex.coerceIn(0, (layers.size - 1).coerceAtLeast(0))

    val activeLayer: ProjectLayer
        get() = layers.getOrElse(safeActiveLayerIndex) { ProjectLayer() }

    /** Compatibility & audio/export view: all strokes from visible layers in z-order. */
    val strokes: List<ProjectStroke>
        get() = layers.filter { it.visible }.flatMap { it.strokes }

    fun withActiveLayerStrokes(strokes: List<ProjectStroke>): ProjectFrame {
        if (layers.isEmpty()) return ProjectFrame(strokes)
        val idx = safeActiveLayerIndex
        if (layers[idx].strokes == strokes) return this
        val next = layers.toMutableList()
        next[idx] = next[idx].copy(strokes = strokes)
        return copy(layers = next, activeLayerIndex = idx)
    }

    fun deepCopy(): ProjectFrame = ProjectFrame(
        layers = layers.map { it.deepCopy() },
        activeLayerIndex = safeActiveLayerIndex
    )
}

data class MusicProject(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Untitled",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val steps: Int = DEFAULT_STEPS,
    val rows: Int = PITCH_LINES,
    val bpm: Int = 120,
    val rootMidi: Int = 48,
    val scale: String = "PENTATONIC",
    val bass: Boolean = false,
    val drum: Boolean = false,
    val arpeggio: Boolean = false,
    val showFilledCells: Boolean = false,
    val selectedInstrument: String = "SF_SOFT_KEY",
    val selectedTool: String = "BRUSH",
    /** One entry per frame, in play order. Never empty (a project always has >= 1 frame). */
    val frames: List<ProjectFrame> = listOf(ProjectFrame()),
    /** Index of the frame currently shown in the editor. Saved in the project JSON. */
    val selectedFrame: Int = 0
) {
    /** Selected frame object. */
    val selectedFrameObj: ProjectFrame
        get() = frames.getOrElse(selectedFrame) { ProjectFrame() }

    /** Strokes of all visible layers in the selected frame. */
    val selectedStrokes: List<ProjectStroke>
        get() = frames.getOrElse(selectedFrame) { ProjectFrame() }.strokes

    /** Active layer of the selected frame. */
    val selectedActiveLayer: ProjectLayer
        get() = frames.getOrElse(selectedFrame) { ProjectFrame() }.activeLayer

    /** Strokes of the active layer in the selected frame. */
    val selectedActiveLayerStrokes: List<ProjectStroke>
        get() = selectedActiveLayer.strokes

    fun withFrameStrokes(index: Int, strokes: List<ProjectStroke>): MusicProject {
        if (index !in frames.indices) return this
        val updatedFrame = frames[index].withActiveLayerStrokes(strokes)
        if (updatedFrame == frames[index]) return this
        val next = frames.toMutableList()
        next[index] = updatedFrame
        return copy(frames = next)
    }

    fun withFrameLayers(
        index: Int,
        layers: List<ProjectLayer>,
        activeLayerIndex: Int = frames.getOrNull(index)?.safeActiveLayerIndex ?: 0
    ): MusicProject {
        if (index !in frames.indices) return this
        val safeLayers = layers.ifEmpty { listOf(ProjectLayer(instrument = selectedInstrument)) }
        val safeIdx = activeLayerIndex.coerceIn(0, safeLayers.lastIndex)
        val next = frames.toMutableList()
        next[index] = ProjectFrame(layers = safeLayers, activeLayerIndex = safeIdx)
        return copy(frames = next, selectedInstrument = safeLayers[safeIdx].instrument)
    }

    /**
     * Advances to the next frame, or appends a new empty frame at the end when already
     * on the last frame (Fix 16A: drawing reaches step 23).
     */
    fun advanceOrAppendEmptyFrame(): Pair<MusicProject, Boolean> {
        return if (selectedFrame < frames.lastIndex) {
            copy(selectedFrame = selectedFrame + 1) to false
        } else {
            copy(frames = frames + ProjectFrame(), selectedFrame = frames.size) to true
        }
    }

    /**
     * Inserts [frame] at [insertIndex] and selects it (Fix 16B: menu Add/Paste before/after).
     */
    fun insertFrameAt(insertIndex: Int, frame: ProjectFrame): MusicProject {
        val pos = insertIndex.coerceIn(0, frames.size)
        val next = frames.toMutableList()
        next.add(pos, frame)
        return copy(frames = next, selectedFrame = pos)
    }

    fun toJson(): String {
        val beats = JSONObject()
            .put("bass", bass)
            .put("drum", drum)
            .put("arpeggio", arpeggio)
        val frameArray = JSONArray()
        frames.forEach { frame ->
            val layersArray = JSONArray()
            frame.layers.forEach { layer ->
                layersArray.put(
                    JSONObject()
                        .put("id", layer.id)
                        .put("name", layer.name)
                        .put("instrument", layer.instrument)
                        .put("visible", layer.visible)
                        .put("strokes", strokesToJson(layer.strokes))
                )
            }
            frameArray.put(
                JSONObject()
                    .put("activeLayerIndex", frame.safeActiveLayerIndex)
                    .put("layers", layersArray)
                    .put("strokes", strokesToJson(frame.strokes))
            )
        }
        return JSONObject()
            .put("version", 2)
            .put("id", id)
            .put("title", title)
            .put("createdAt", createdAt)
            .put("updatedAt", System.currentTimeMillis())
            .put("steps", steps)
            .put("rows", rows)
            .put("bpm", bpm.toDouble())
            .put("rootMidi", rootMidi)
            .put("scale", scale)
            .put("beats", beats)
            .put("showFilledCells", showFilledCells)
            .put("selectedInstrument", selectedInstrument)
            .put("selectedTool", selectedTool)
            .put("frames", frameArray)
            .put("selectedFrame", selectedFrame)
            .toString(2)
    }

    private fun strokesToJson(strokes: List<ProjectStroke>): JSONArray {
        val strokeArray = JSONArray()
        strokes.forEach { stroke ->
            val pointArray = JSONArray()
            stroke.points.forEach { (x, y) ->
                pointArray.put(JSONArray().put(x.toDouble()).put(y.toDouble()))
            }
            val cellsArray = JSONArray()
            stroke.cells.forEach(cellsArray::put)
            strokeArray.put(
                JSONObject()
                    .put("instrument", stroke.instrument)
                    .put("tool", stroke.tool)
                    .put("points", pointArray)
                    .put("cells", cellsArray)
            )
        }
        return strokeArray
    }

    companion object {
        /**
         * Parses a project JSON.
         *
         * Format 2 (Run 7) stores `frames`: one entry per frame, each holding that frame's
         * strokes/cells (cell = (line - 1) * steps + step over the 36 pitch lines) plus a
         * `selectedFrame` index. A legacy single-grid file (top-level `strokes`, 24 x 32)
         * loads as exactly ONE frame whose old rows 0-31 map to pitch lines 5-36 - the
         * cells move up by 4 lines ([LEGACY_LINE_OFFSET] cells), nothing is lost and
         * nothing is re-pitched (§3.1.3).
         */
        fun fromJson(json: String): MusicProject {
            val root = JSONObject(json)
            val beats = root.optJSONObject("beats") ?: JSONObject()
            val frameArray = root.optJSONArray("frames")?.takeIf { it.length() > 0 }
            val hasFrames = frameArray != null
            val parsedSteps = root.optInt("steps", if (hasFrames) DEFAULT_STEPS else 24).coerceIn(1, 64)
            val parsedRows = if (hasFrames) {
                root.optInt("rows", LEGACY_PITCH_LINES).coerceIn(1, 72)
            } else {
                LEGACY_PITCH_LINES
            }
            val nonLegacyCellBound = parsedSteps * parsedRows
            val frames: List<ProjectFrame>
            if (frameArray != null) {
                frames = buildList {
                    for (i in 0 until frameArray.length()) {
                        val entry = frameArray.optJSONObject(i) ?: continue
                        val layersArray = entry.optJSONArray("layers")
                        if (layersArray != null && layersArray.length() > 0) {
                            val parsedLayers = buildList {
                                for (li in 0 until layersArray.length()) {
                                    val layerObj = layersArray.optJSONObject(li) ?: continue
                                    val layerStrokes = strokesFromJson(layerObj.optJSONArray("strokes"), legacy = false, nonLegacyCellBound = nonLegacyCellBound)
                                    val inst = layerObj.optString("instrument").ifBlank {
                                        layerStrokes.firstOrNull()?.instrument ?: "SF_SOFT_KEY"
                                    }
                                    add(
                                        ProjectLayer(
                                            id = layerObj.optString("id").ifBlank { UUID.randomUUID().toString() },
                                            name = layerObj.optString("name").ifBlank { "Layer ${li + 1}" },
                                            instrument = inst,
                                            strokes = layerStrokes,
                                            visible = layerObj.optBoolean("visible", true)
                                        )
                                    )
                                }
                            }.ifEmpty { listOf(ProjectLayer()) }
                            val activeIdx = entry.optInt("activeLayerIndex", 0).coerceIn(0, parsedLayers.lastIndex)
                            add(ProjectFrame(layers = parsedLayers, activeLayerIndex = activeIdx))
                        } else {
                            add(ProjectFrame(strokesFromJson(entry.optJSONArray("strokes"), legacy = false, nonLegacyCellBound = nonLegacyCellBound)))
                        }
                    }
                }.ifEmpty { listOf(ProjectFrame()) }
            } else {
                frames = listOf(ProjectFrame(strokesFromJson(root.optJSONArray("strokes"), legacy = true, nonLegacyCellBound = nonLegacyCellBound)))
            }
            val selectedFrame = root.optInt("selectedFrame", 0).coerceIn(0, frames.lastIndex)
            return MusicProject(
                id = root.optString("id").ifBlank { UUID.randomUUID().toString() },
                title = root.optString("title").ifBlank { "Imported project" },
                createdAt = root.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = root.optLong("updatedAt", System.currentTimeMillis()),
                steps = parsedSteps,
                rows = parsedRows,
                bpm = root.optDouble("bpm", 120.0).toInt().coerceIn(40, 240),
                rootMidi = root.optInt("rootMidi", 48).coerceIn(0, 108),
                scale = root.optString("scale", "PENTATONIC")
                    .takeIf { id -> musicalScales.any { it.id == id } } ?: "PENTATONIC",
                bass = beats.optBoolean("bass", false),
                drum = beats.optBoolean("drum", false),
                arpeggio = beats.optBoolean("arpeggio", false),
                showFilledCells = root.optBoolean("showFilledCells", false),
                selectedInstrument = root.optString("selectedInstrument", "SF_SOFT_KEY").let { id ->
                    when {
                        instruments.any { it.id == id } -> id
                        InstrumentCatalog.isCustomId(id) || id.startsWith("sf:") -> id
                        id.isNotBlank() -> id
                        else -> "SF_SOFT_KEY"
                    }
                },
                selectedTool = root.optString("selectedTool", "BRUSH")
                    .takeIf { it == "BRUSH" || it == "ERASER" } ?: "BRUSH",
                frames = frames,
                selectedFrame = selectedFrame
            )
        }

        private fun strokesFromJson(
            array: JSONArray?,
            legacy: Boolean,
            nonLegacyCellBound: Int = PITCH_CELL_BOUND
        ): List<ProjectStroke> {
            val strokeArray = array ?: JSONArray()
            val cellBound = if (legacy) LEGACY_CELL_BOUND else nonLegacyCellBound
            return buildList {
                for (i in 0 until strokeArray.length()) {
                    val stroke = strokeArray.optJSONObject(i) ?: continue
                    val pointArray = stroke.optJSONArray("points") ?: JSONArray()
                    val points = buildList {
                        for (pointIndex in 0 until pointArray.length()) {
                            val point = pointArray.optJSONArray(pointIndex) ?: continue
                            if (point.length() >= 2) {
                                add(point.optDouble(0).toFloat() to point.optDouble(1).toFloat())
                            }
                        }
                    }
                    val cellArray = stroke.optJSONArray("cells") ?: JSONArray()
                    val cells = buildList {
                        for (cellIndex in 0 until cellArray.length()) {
                            val raw = cellArray.optInt(cellIndex, -1)
                            if (raw < 0 || raw >= cellBound) continue
                            // Legacy row r (0 = top) becomes pitch line r + 5 => cell + 96.
                            add(if (legacy) raw + LEGACY_LINE_OFFSET else raw)
                        }
                    }
                    if (cells.isNotEmpty()) {
                        add(
                            ProjectStroke(
                                instrument = stroke.optString("instrument", "SF_SOFT_KEY"),
                                tool = stroke.optString("tool", "BRUSH"),
                                points = points,
                                cells = cells.distinct()
                            )
                        )
                    }
                }
            }
        }
    }
}

/** Default grid columns: 32 steps (2 full 4/4 bars). */
const val DEFAULT_STEPS = 32

/** Run 7 36-line pitch grid row count (preserved in the center of expanded grids). */
const val LEGACY_PITCH_LINES = 36

/** Default pitch lines of the grid: 48 lines, line 1 = top = highest pitch. */
const val PITCH_LINES = 48

/** The original app's row count; its formula still governs the legacy 36-line core. */
const val LEGACY_ROWS = 32

/** Cell bound of one default 32 x 48 frame. */
const val PITCH_CELL_BOUND = DEFAULT_STEPS * PITCH_LINES

/**
 * Returns the frame index that both the grid and the frame strip should display:
 * during playback (`isPlaying && playbackFrame >= 0`) it follows [playbackFrame],
 * otherwise it follows [selectedFrame].
 */
fun displayedFrameIndex(
    selectedFrame: Int,
    frameCount: Int,
    isPlaying: Boolean,
    playbackFrame: Int
): Int {
    if (frameCount <= 0) return 0
    val raw = if (isPlaying && playbackFrame >= 0) playbackFrame else selectedFrame
    return raw.coerceIn(0, frameCount - 1)
}

/** Cell bound of a legacy 24 x 32 grid. */
const val LEGACY_CELL_BOUND = 24 * LEGACY_ROWS

/** Legacy cell (old row 0-31) -> 36-line cell: old row r lives on line r + 5. */
const val LEGACY_LINE_OFFSET = 4 * 24

data class CoreInstrument(
    val id: String,
    val name: String,
    val group: String,
    val program: Int
)

val instruments = listOf(
    CoreInstrument("SF_SOFT_KEY", "Soft Key", "Piano", 4),
    CoreInstrument("SF_MARIMBA", "Marimba", "Chromatic percussion", 12),
    CoreInstrument("SF_CHIME", "Chime", "Chromatic percussion", 10),
    CoreInstrument("SF_CELESTE", "Celeste", "Chromatic percussion", 8),
    CoreInstrument("SF_GLOCKENSPIEL", "Glockenspiel", "Chromatic percussion", 9),
    CoreInstrument("SF_VIBRAPHONE", "Vibraphone", "Chromatic percussion", 11),
    CoreInstrument("SF_XYLOPHONE", "Xylophone", "Chromatic percussion", 13),
    CoreInstrument("SF_PLUCK", "Pluck", "Guitar", 24),
    CoreInstrument("SF_BASS", "Bass", "Bass", 38),
    CoreInstrument("SF_FINGER_BASS", "Finger Bass", "Bass", 33),
    CoreInstrument("SF_8_BIT", "8 bit", "Synth lead", 80),
    CoreInstrument("SF_SAW_LEAD", "Saw Lead", "Synth lead", 81),
    CoreInstrument("SF_TONEWHEEL_ORGAN", "Tonewheel Organ", "Organ", 16),
    CoreInstrument("SF_PERCUSSIVE_ORGAN", "Percussive Organ", "Organ", 17),
    CoreInstrument("SF_ACCORDION", "Accordion", "Organ", 21),
    CoreInstrument("SF_HARMONICA", "Harmonica", "Organ", 22),
    CoreInstrument("SF_TRUMPET", "Trumpet", "Brass", 56)
)

data class MusicalScale(val id: String, val label: String, val intervals: List<Int>)

val musicalScales = listOf(
    MusicalScale("PENTATONIC", "Major pentatonic", listOf(0, 2, 4, 7, 9)),
    MusicalScale("MINOR_PENTATONIC", "Minor pentatonic", listOf(0, 3, 5, 7, 10)),
    MusicalScale("MAJOR", "Major", listOf(0, 2, 4, 5, 7, 9, 11)),
    MusicalScale("MINOR", "Minor", listOf(0, 2, 3, 5, 7, 8, 10)),
    MusicalScale("HARMONIC_MINOR", "Harmonic minor", listOf(0, 2, 3, 5, 7, 8, 11)),
    MusicalScale("DORIAN", "Dorian", listOf(0, 2, 3, 5, 7, 9, 10)),
    MusicalScale("PHRYGIAN", "Phrygian", listOf(0, 1, 3, 5, 7, 8, 10)),
    MusicalScale("LYDIAN", "Lydian", listOf(0, 2, 4, 6, 7, 9, 11)),
    MusicalScale("MIXOLYDIAN", "Mixolydian", listOf(0, 2, 4, 5, 7, 9, 10)),
    MusicalScale("BLUES", "Blues", listOf(0, 3, 5, 6, 7, 10)),
    MusicalScale("CHROMATIC", "Chromatic", (0..11).toList())
)

val musicalKeys = listOf(
    "C" to 48,
    "C#" to 49,
    "D" to 50,
    "D#" to 51,
    "E" to 52,
    "F" to 53,
    "F#" to 54,
    "G" to 55,
    "G#" to 56,
    "A" to 57,
    "A#" to 58,
    "B" to 59
)

/**
 * Original app's row -> MIDI mapping, unchanged from Run 1-6 (T15 golden tables).
 * `row` is the 0-based screen row of the legacy 32-row grid (row 0 = top).
 */
fun midiForRow(row: Int, rootMidi: Int, scaleId: String, rows: Int = LEGACY_ROWS): Int? {
    val scale = musicalScales.firstOrNull { it.id == scaleId } ?: return null
    val rowCount = rows.coerceAtLeast(1)
    val screenRow = row.coerceIn(0, rowCount - 1)
    val mapperRow = rowCount - 1 - screenRow
    val scaleLength = scale.intervals.size
    val span = 3 * scaleLength
    val degree = when {
        rowCount == 1 -> 0
        span >= rowCount -> mapperRow * span / (rowCount - 1)
        else -> mapperRow * (span + 1) / rowCount
    }
    val midi = rootMidi + 12 * (degree / scaleLength) + scale.intervals[degree % scaleLength]
    return midi.coerceIn(0, 127)
}

private fun midiFromDegree(rootMidi: Int, scale: MusicalScale, degree: Int): Int {
    val scaleLength = scale.intervals.size
    val octaveOffset = Math.floorDiv(degree, scaleLength)
    val intervalIndex = Math.floorMod(degree, scaleLength)
    return (rootMidi + 12 * octaveOffset + scale.intervals[intervalIndex]).coerceIn(0, 127)
}

private fun midiForLegacy36Line(line: Int, rootMidi: Int, scale: MusicalScale): Int {
    val l = line.coerceIn(1, LEGACY_PITCH_LINES)
    if (l >= 5) return midiForRow(l - 5, rootMidi, scale.id, LEGACY_ROWS) ?: 60
    val scaleLength = scale.intervals.size
    val span = 3 * scaleLength
    val degree = span + (5 - l)
    return midiFromDegree(rootMidi, scale, degree)
}

/**
 * Grid line -> MIDI pitch mapping (`line` is 1-based: line 1 = top = highest pitch).
 *
 * When [rows] == [LEGACY_PITCH_LINES] (36), preserves the Run 7 36-line mapping verbatim.
 * When [rows] > 36 (default 48), centers the 36-line mapping (`padTop = (rows - 36) / 2`)
 * and extends upward above `line 1..padTop` and downward below `line (padTop + 37)..rows`.
 */
fun midiForLine(line: Int, rootMidi: Int, scaleId: String, rows: Int = PITCH_LINES): Int? {
    val scale = musicalScales.firstOrNull { it.id == scaleId } ?: return null
    val rowCount = rows.coerceAtLeast(1)
    if (rowCount <= LEGACY_PITCH_LINES) {
        return midiForLegacy36Line(line, rootMidi, scale)
    }
    val l = line.coerceIn(1, rowCount)
    val padTop = (rowCount - LEGACY_PITCH_LINES) / 2
    val middleEnd = padTop + LEGACY_PITCH_LINES
    return when {
        l <= padTop -> {
            val topDegree = 3 * scale.intervals.size + 4
            val degree = topDegree + (padTop + 1 - l)
            midiFromDegree(rootMidi, scale, degree)
        }
        l <= middleEnd -> midiForLegacy36Line(l - padTop, rootMidi, scale)
        else -> {
            val degree = -(l - middleEnd)
            midiFromDegree(rootMidi, scale, degree)
        }
    }
}

fun midiNoteName(midi: Int): String {
    val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    return "${names[midi.mod(12)]}${midi / 12 - 1}"
}

fun starterProjects(): List<MusicProject> = (1..78).map { index ->
    val instrument = instruments[(index - 1) % instruments.size]
    val bpm = when (index % 3) {
        0 -> 108
        1 -> 120
        else -> 95
    }
    val cells = (0 until 8).map { beat ->
        val step = (beat * 4 + index) % DEFAULT_STEPS
        val row = 10 + ((beat * 2 + index) % 9)
        // Center legacy row into the 48-line grid (padTop + 4 = 10).
        (row + 10) * DEFAULT_STEPS + step
    }
    val points = cells.map { cell ->
        ((cell % DEFAULT_STEPS).toFloat() + 0.5f) / DEFAULT_STEPS.toFloat() to
            ((cell / DEFAULT_STEPS).toFloat() + 0.5f) / PITCH_LINES.toFloat()
    }
    MusicProject(
        id = "starter-${index.toString().padStart(2, '0')}",
        title = "Starter ${index.toString().padStart(2, '0')}",
        steps = DEFAULT_STEPS,
        rows = PITCH_LINES,
        bpm = bpm,
        selectedInstrument = instrument.id,
        frames = listOf(ProjectFrame(listOf(ProjectStroke(instrument.id, "BRUSH", points, cells))))
    )
}

object MidiExporter {
    /** Ticks per quarter note written into the MIDI header. */
    const val TICKS_PER_QUARTER = 96

    /** Ticks per grid step: four steps to the quarter note. */
    const val TICKS_PER_STEP = TICKS_PER_QUARTER / 4

    /**
     * Note length in ticks: one step.
     *
     * A drawn note occupies exactly one step, so it is released inside that step (one tick
     * before the next step begins) rather than sustained across later steps.
     */
    const val NOTE_TICKS = TICKS_PER_STEP - 1

    private data class Event(val tick: Int, val priority: Int, val bytes: ByteArray)

    private fun resolveMidiInstrument(id: String, resolver: ((String) -> Pair<Int, Int>?)? = null): Pair<Int, Int>? {
        resolver?.invoke(id)?.let { return it.first.coerceIn(0, 127) to it.second.coerceIn(0, 127) }
        instruments.firstOrNull { it.id == id }?.let { return 0 to it.program }
        if (InstrumentCatalog.isCustomId(id)) {
            val parts = id.split(":")
            if (parts.size >= 4) {
                val bank = parts[parts.size - 2].toIntOrNull() ?: return null
                val program = parts.last().toIntOrNull() ?: return null
                return bank.coerceIn(0, 127) to program.coerceIn(0, 127)
            }
        }
        return null
    }

    /**
     * Exports the WHOLE song: every frame in order (§3.2.5). Frame f starts at
     * step f * steps, so frame count N gives N * 24 steps of ticks. The Loop setting
     * is ignored (single pass).
     */
    fun export(project: MusicProject, resolver: ((String) -> Pair<Int, Int>?)? = null): ByteArray {
        val events = mutableListOf<Event>()
        val usedIds = project.frames.flatMap { frame -> frame.strokes.map { it.instrument } }
            .distinct()
            .filter { resolveMidiInstrument(it, resolver) != null }
        require(usedIds.size <= 16) { "MIDI supports at most 16 simultaneous instrument channels" }
        val channels = usedIds.mapIndexed { index, id -> id to index }.toMap()
        val microsecondsPerQuarter = (60_000_000.0 / project.bpm).toInt()
        events += Event(
            0,
            -2,
            byteArrayOf(
                0xFF.toByte(), 0x51, 0x03,
                (microsecondsPerQuarter shr 16).toByte(),
                (microsecondsPerQuarter shr 8).toByte(),
                microsecondsPerQuarter.toByte()
            )
        )
        usedIds.forEach { id ->
            val channel = channels.getValue(id)
            val (bank, program) = resolveMidiInstrument(id, resolver)!!
            if (bank != 0) {
                events += Event(0, -1, byteArrayOf((0xB0 or channel).toByte(), 0x00, bank.coerceIn(0, 127).toByte()))
                events += Event(0, -1, byteArrayOf((0xB0 or channel).toByte(), 0x20, 0x00))
            }
            events += Event(0, -1, byteArrayOf((0xC0 or channel).toByte(), program.coerceIn(0, 127).toByte()))
        }
        val ticksPerStep = TICKS_PER_STEP
        val noteTicks = NOTE_TICKS
        project.frames.forEachIndexed { frameIndex, frame ->
            val stepOffset = frameIndex * project.steps
            frame.strokes.forEach { stroke ->
                if (resolveMidiInstrument(stroke.instrument, resolver) == null) return@forEach
                val channel = channels[stroke.instrument] ?: return@forEach
                for (cell in stroke.cells) {
                    val lineIndex = cell / project.steps
                    val step = cell % project.steps
                    val note = midiForLine(lineIndex + 1, project.rootMidi, project.scale, project.rows) ?: continue
                    val startTick = (stepOffset + step) * ticksPerStep
                    events += Event(startTick, 2, byteArrayOf((0x90 or channel).toByte(), note.toByte(), 100))
                    events += Event(startTick + noteTicks, 0, byteArrayOf((0x80 or channel).toByte(), note.toByte(), 0))
                }
            }
        }
        events.sortWith(compareBy<Event> { it.tick }.thenBy { it.priority })
        val track = ByteArrayOutputStream()
        val data = DataOutputStream(track)
        var previousTick = 0
        events.forEach { event ->
            writeVariableLength(data, event.tick - previousTick)
            data.write(event.bytes)
            previousTick = event.tick
        }
        writeVariableLength(data, 0)
        data.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))

        val trackBytes = track.toByteArray()
        val output = ByteArrayOutputStream()
        val midi = DataOutputStream(output)
        midi.writeBytes("MThd")
        midi.writeInt(6)
        midi.writeShort(0)
        midi.writeShort(1)
        midi.writeShort(TICKS_PER_QUARTER)
        midi.writeBytes("MTrk")
        midi.writeInt(trackBytes.size)
        midi.write(trackBytes)
        return output.toByteArray()
    }

    private fun writeVariableLength(output: DataOutputStream, value: Int) {
        var remaining = value
        var buffer = remaining and 0x7F
        while (true) {
            remaining = remaining ushr 7
            if (remaining == 0) break
            buffer = (buffer shl 8) or ((remaining and 0x7F) or 0x80)
        }
        while (true) {
            output.writeByte(buffer and 0xFF)
            if ((buffer and 0x80) == 0) break
            buffer = buffer ushr 8
        }
    }
}

object WavExporter {
    fun export(samples: ShortArray, sampleRate: Int = 44100, channels: Int = 2): ByteArray {
        val dataSize = samples.size * 2
        val output = ByteArrayOutputStream(44 + dataSize)
        val data = DataOutputStream(output)
        data.writeBytes("RIFF")
        writeLittleEndianInt(data, 36 + dataSize)
        data.writeBytes("WAVE")
        data.writeBytes("fmt ")
        writeLittleEndianInt(data, 16)
        writeLittleEndianShort(data, 1)
        writeLittleEndianShort(data, channels)
        writeLittleEndianInt(data, sampleRate)
        writeLittleEndianInt(data, sampleRate * channels * 2)
        writeLittleEndianShort(data, channels * 2)
        writeLittleEndianShort(data, 16)
        data.writeBytes("data")
        writeLittleEndianInt(data, dataSize)
        samples.forEach { writeLittleEndianShort(data, it.toInt()) }
        return output.toByteArray()
    }

    private fun writeLittleEndianInt(output: DataOutputStream, value: Int) {
        output.writeByte(value and 0xFF)
        output.writeByte(value ushr 8 and 0xFF)
        output.writeByte(value ushr 16 and 0xFF)
        output.writeByte(value ushr 24 and 0xFF)
    }

    private fun writeLittleEndianShort(output: DataOutputStream, value: Int) {
        output.writeByte(value and 0xFF)
        output.writeByte(value ushr 8 and 0xFF)
    }
}
