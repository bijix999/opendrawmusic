package com.opendrawmusic

/**
 * Per-frame undo/redo history (Run 7 §3.1.5, locked by the User 2026-11-24).
 *
 * Rules implemented here:
 *  - Every frame has its OWN independent undo and redo stacks. Undo/Redo always acts
 *    on the currently selected frame only; undoing in frame 1 never changes frame 2.
 *  - One entry = the frame's stroke list before one edit (same granularity as before:
 *    one stroke / one clear = one undo step).
 *  - Switching frames only changes which stacks the buttons use; nothing is cleared
 *    or merged. A frame's history is exactly as it was left.
 *  - Adding a frame (+) is NOT an undo entry; a new frame starts with empty stacks.
 *  - Deleting a frame discards only that frame's history; other frames' histories are
 *    untouched (the parallel lists shift together with the frames, so each history
 *    stays attached to its own frame).
 *  - History lives in MEMORY ONLY and is never written to the project JSON. After
 *    reloading a project every frame starts with an empty history.
 *
 * This class is plain Kotlin (no Android dependencies) so the isolation rules are
 * locked by JVM unit tests in [FrameHistoryTest].
 */
class FrameHistory {

    private data class LayerStacks(
        val undo: MutableList<List<ProjectStroke>> = mutableListOf(),
        val redo: MutableList<List<ProjectStroke>> = mutableListOf()
    )

    /** Per-frame, per-layer undo/redo stacks; `frameStacks[i][layerId]` belongs to frame i, layer layerId. */
    private val frameStacks = mutableListOf<MutableMap<String, LayerStacks>>()

    companion object {
        /** Same cap the pre-Run-7 undo stack had. */
        const val MAX_ENTRIES = 100
        private const val DEFAULT_LAYER_ID = "__default__"
    }

    private fun stacksFor(index: Int, layerId: String): LayerStacks {
        require(index >= 0) { "frame index must be >= 0, was $index" }
        while (frameStacks.size <= index) {
            frameStacks.add(mutableMapOf())
        }
        return frameStacks[index].getOrPut(layerId) { LayerStacks() }
    }

    /** Grows the parallel lists to [frameCount] frames (new frames start empty). */
    fun ensureSize(frameCount: Int) {
        require(frameCount >= 1) { "a project always has at least 1 frame" }
        while (frameStacks.size < frameCount) {
            frameStacks.add(mutableMapOf())
        }
    }

    /** Drops all histories and starts [frameCount] fresh empty ones (load / import). */
    fun reset(frameCount: Int) {
        frameStacks.clear()
        ensureSize(frameCount)
    }

    fun recordEdit(frameIndex: Int, before: List<ProjectStroke>) {
        recordEdit(frameIndex, DEFAULT_LAYER_ID, before)
    }

    fun recordEdit(frameIndex: Int, layerId: String, before: List<ProjectStroke>) {
        val stacks = stacksFor(frameIndex, layerId)
        stacks.undo.add(before)
        if (stacks.undo.size > MAX_ENTRIES) stacks.undo.removeAt(0)
        stacks.redo.clear()
    }

    fun canUndo(frameIndex: Int, layerId: String = DEFAULT_LAYER_ID): Boolean =
        frameIndex in frameStacks.indices && (frameStacks[frameIndex][layerId]?.undo?.isNotEmpty() == true)

    fun canRedo(frameIndex: Int, layerId: String = DEFAULT_LAYER_ID): Boolean =
        frameIndex in frameStacks.indices && (frameStacks[frameIndex][layerId]?.redo?.isNotEmpty() == true)

    fun undo(frameIndex: Int, current: List<ProjectStroke>): List<ProjectStroke>? =
        undo(frameIndex, DEFAULT_LAYER_ID, current)

    fun undo(frameIndex: Int, layerId: String, current: List<ProjectStroke>): List<ProjectStroke>? {
        val stacks = stacksFor(frameIndex, layerId)
        if (stacks.undo.isEmpty()) return null
        val previous = stacks.undo.removeAt(stacks.undo.lastIndex)
        stacks.redo.add(current)
        return previous
    }

    fun redo(frameIndex: Int, current: List<ProjectStroke>): List<ProjectStroke>? =
        redo(frameIndex, DEFAULT_LAYER_ID, current)

    fun redo(frameIndex: Int, layerId: String, current: List<ProjectStroke>): List<ProjectStroke>? {
        val stacks = stacksFor(frameIndex, layerId)
        if (stacks.redo.isEmpty()) return null
        val next = stacks.redo.removeAt(stacks.redo.lastIndex)
        stacks.undo.add(current)
        return next
    }

    fun deleteLayer(frameIndex: Int, layerId: String) {
        if (frameIndex in frameStacks.indices) {
            frameStacks[frameIndex].remove(layerId)
        }
    }

    /** Appends an empty history for a newly added frame (+ button, §3.1.5e). */
    fun addFrame() {
        frameStacks.add(mutableMapOf())
    }

    /** Inserts an empty history at [frameIndex] (menu Add/Paste before/after). */
    fun insertFrame(frameIndex: Int) {
        val pos = frameIndex.coerceIn(0, frameStacks.size)
        frameStacks.add(pos, mutableMapOf())
    }

    /**
     * Removes the history of the deleted frame and shifts the later ones down so every
     * history stays attached to its frame (§3.3.8c: only this frame's history is
     * discarded, the others are untouched).
     */
    fun deleteFrame(frameIndex: Int) {
        require(frameIndex in frameStacks.indices) { "no history for frame $frameIndex" }
        frameStacks.removeAt(frameIndex)
    }

    /** Test/introspection helper: entries currently undoable for a frame/layer. */
    fun undoSize(frameIndex: Int, layerId: String = DEFAULT_LAYER_ID): Int =
        if (frameIndex in frameStacks.indices) frameStacks[frameIndex][layerId]?.undo?.size ?: 0 else 0

    /** Test/introspection helper: entries currently redoable for a frame/layer. */
    fun redoSize(frameIndex: Int, layerId: String = DEFAULT_LAYER_ID): Int =
        if (frameIndex in frameStacks.indices) frameStacks[frameIndex][layerId]?.redo?.size ?: 0 else 0
}
