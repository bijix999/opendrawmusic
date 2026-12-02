package com.opendrawmusic

enum class ClipboardType {
    NONE,
    FRAME,
    LAYER
}

sealed class SessionEffect {
    data class SyncPlaybackBpm(val bpm: Int) : SessionEffect()
    data class JumpPlaybackFrame(val frameIndex: Int) : SessionEffect()
    data class RestartPlayback(val fromFrame: Int) : SessionEffect()
    data class ToastNotice(val message: String) : SessionEffect()
}

data class ProjectSessionState(
    val project: MusicProject = MusicProject(),
    val selectedRow: Int = 20,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val clipboardType: ClipboardType = ClipboardType.NONE,
    val copiedLayerName: String? = null,
    val statusMessage: String? = null
) {
    val hasCopiedContent: Boolean
        get() = clipboardType != ClipboardType.NONE

    val hasCopiedLayer: Boolean
        get() = clipboardType == ClipboardType.LAYER
}

/**
 * Deep pure-Kotlin editing session module.
 *
 * Owns [MusicProject], [FrameHistory], [ClipboardPayload], and [selectedRow] behind one
 * command interface, enforcing frame-history synchronization, row clamping, and deep-copy
 * isolation in one place while emitting discrete [SessionEffect]s for UI/audio adapters.
 */
class ProjectSession(initialProject: MusicProject = MusicProject()) {
    private var project: MusicProject = initialProject
    private val frameHistory = FrameHistory().apply { reset(initialProject.frames.size) }
    private var clipboard: ClipboardPayload? = null
    private var selectedRow: Int = 20.coerceIn(0, initialProject.rows - 1)
    private var statusMessage: String? = null

    var state: ProjectSessionState = snapshot()
        private set

    private fun snapshot(): ProjectSessionState {
        val frameIndex = project.selectedFrame
        val activeLayerId = project.selectedActiveLayer.id
        val clipType = when (clipboard) {
            is ClipboardPayload.Frame -> ClipboardType.FRAME
            is ClipboardPayload.Layer -> ClipboardType.LAYER
            null -> ClipboardType.NONE
        }
        return ProjectSessionState(
            project = project,
            selectedRow = selectedRow,
            canUndo = frameHistory.canUndo(frameIndex, activeLayerId),
            canRedo = frameHistory.canRedo(frameIndex, activeLayerId),
            clipboardType = clipType,
            copiedLayerName = (clipboard as? ClipboardPayload.Layer)?.layer?.name,
            statusMessage = statusMessage
        )
    }

    private fun publish(
        updatedProject: MusicProject = project,
        nextRow: Int = selectedRow,
        status: String? = null,
        effects: List<SessionEffect> = emptyList()
    ): List<SessionEffect> {
        project = updatedProject
        selectedRow = nextRow.coerceIn(0, (project.rows - 1).coerceAtLeast(0))
        if (status != null) statusMessage = status
        state = snapshot()
        return effects
    }

    fun setSelectedRow(row: Int): List<SessionEffect> =
        publish(nextRow = row)

    fun setBpm(bpm: Int): List<SessionEffect> {
        if (project.bpm == bpm) return emptyList()
        return publish(
            updatedProject = project.copy(bpm = bpm, updatedAt = System.currentTimeMillis()),
            effects = listOf(SessionEffect.SyncPlaybackBpm(bpm))
        )
    }

    fun updateSettings(transform: (MusicProject) -> MusicProject): List<SessionEffect> {
        val updated = transform(project)
        if (updated == project) return emptyList()
        val effects = if (updated.bpm != project.bpm) {
            listOf(SessionEffect.SyncPlaybackBpm(updated.bpm))
        } else {
            emptyList()
        }
        return publish(
            updatedProject = updated.copy(updatedAt = System.currentTimeMillis()),
            effects = effects
        )
    }

    fun setActiveLayerInstrument(instrumentId: String): List<SessionEffect> {
        val frame = project.selectedFrameObj
        val activeIdx = frame.safeActiveLayerIndex
        val updatedLayers = frame.layers.toMutableList()
        if (activeIdx in updatedLayers.indices) {
            updatedLayers[activeIdx] = updatedLayers[activeIdx].copy(instrument = instrumentId)
        }
        val updated = project.withFrameLayers(project.selectedFrame, updatedLayers, activeIdx)
            .copy(selectedInstrument = instrumentId, updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated)
    }

    fun paintCells(
        cells: Set<Int>,
        points: List<Pair<Float, Float>>,
        brushType: BrushType
    ): List<SessionEffect> {
        if (cells.isEmpty()) return emptyList()
        val nextRow = cells.lastOrNull()?.div(project.steps) ?: selectedRow
        val activeLayer = project.selectedActiveLayer
        val before = activeLayer.strokes
        val nextStrokes = applyStrokeEdit(
            before = before,
            activeTool = project.selectedTool,
            instrument = activeLayer.instrument,
            brushToolId = brushType.toolId,
            cells = cells,
            points = points
        )
        if (nextStrokes == before) {
            return publish(nextRow = nextRow)
        }
        frameHistory.recordEdit(project.selectedFrame, activeLayer.id, before)
        val updated = project.withFrameStrokes(project.selectedFrame, nextStrokes)
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated, nextRow = nextRow)
    }

    fun undo(): List<SessionEffect> {
        val index = project.selectedFrame
        val activeLayer = project.selectedActiveLayer
        val restored = frameHistory.undo(index, activeLayer.id, activeLayer.strokes)
            ?: return publish(status = "Undo history is empty")
        val updated = project.withFrameStrokes(index, restored)
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated, status = "Undo")
    }

    fun redo(): List<SessionEffect> {
        val index = project.selectedFrame
        val activeLayer = project.selectedActiveLayer
        val restored = frameHistory.redo(index, activeLayer.id, activeLayer.strokes)
            ?: return publish(status = "Redo history is empty")
        val updated = project.withFrameStrokes(index, restored)
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated, status = "Redo")
    }

    fun clearActiveLayer(): List<SessionEffect> {
        val activeLayer = project.selectedActiveLayer
        val before = activeLayer.strokes
        if (before.isEmpty()) return emptyList()
        frameHistory.recordEdit(project.selectedFrame, activeLayer.id, before)
        val updated = project.withFrameStrokes(project.selectedFrame, emptyList())
            .copy(updatedAt = System.currentTimeMillis())
        return publish(
            updatedProject = updated,
            status = "Cleared ${activeLayer.name} (frame ${project.selectedFrame + 1})"
        )
    }

    fun selectLayer(layerIndex: Int): List<SessionEffect> {
        val frame = project.selectedFrameObj
        if (layerIndex !in frame.layers.indices) return emptyList()
        val updated = project.withFrameLayers(project.selectedFrame, frame.layers, layerIndex)
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated)
    }

    fun toggleLayerVisibility(layerIndex: Int): List<SessionEffect> {
        val frame = project.selectedFrameObj
        if (layerIndex !in frame.layers.indices) return emptyList()
        val nextLayers = frame.layers.toMutableList()
        nextLayers[layerIndex] = nextLayers[layerIndex].copy(visible = !nextLayers[layerIndex].visible)
        val updated = project.withFrameLayers(project.selectedFrame, nextLayers, frame.safeActiveLayerIndex)
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated)
    }

    fun addLayer(): List<SessionEffect> {
        val frame = project.selectedFrameObj
        val nextLayer = ProjectLayer(
            name = "Layer ${frame.layers.size + 1}",
            instrument = project.selectedInstrument
        )
        val nextLayers = frame.layers + nextLayer
        val updated = project.withFrameLayers(project.selectedFrame, nextLayers, nextLayers.lastIndex)
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated, status = "${nextLayer.name} added")
    }

    fun deleteLayer(layerIndex: Int): List<SessionEffect> {
        val frame = project.selectedFrameObj
        if (frame.layers.size <= 1 || layerIndex !in frame.layers.indices) return emptyList()
        val removed = frame.layers[layerIndex]
        frameHistory.deleteLayer(project.selectedFrame, removed.id)
        val nextLayers = frame.layers.toMutableList().apply { removeAt(layerIndex) }
        val nextActive = frame.safeActiveLayerIndex.coerceIn(0, nextLayers.lastIndex)
        val updated = project.withFrameLayers(project.selectedFrame, nextLayers, nextActive)
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated, status = "${removed.name} deleted")
    }

    fun reorderLayer(fromIndex: Int, toIndex: Int): List<SessionEffect> {
        val frame = project.selectedFrameObj
        if (fromIndex !in frame.layers.indices || toIndex !in frame.layers.indices || fromIndex == toIndex) {
            return emptyList()
        }
        val nextLayers = frame.layers.toMutableList()
        val moved = nextLayers.removeAt(fromIndex)
        nextLayers.add(toIndex, moved)
        val oldActive = frame.safeActiveLayerIndex
        val nextActive = when (oldActive) {
            fromIndex -> toIndex
            in (fromIndex + 1)..toIndex -> oldActive - 1
            in toIndex until fromIndex -> oldActive + 1
            else -> oldActive
        }
        val updated = project.withFrameLayers(project.selectedFrame, nextLayers, nextActive)
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated)
    }

    fun addFrame(isPlaying: Boolean = false, playbackFrame: Int = -1): List<SessionEffect> {
        frameHistory.addFrame()
        val updated = project.copy(
            frames = project.frames + ProjectFrame(),
            selectedFrame = project.frames.size,
            updatedAt = System.currentTimeMillis()
        )
        val effects = if (isPlaying) {
            listOf(SessionEffect.RestartPlayback(playbackFrame.coerceIn(0, updated.frames.lastIndex)))
        } else {
            emptyList()
        }
        return publish(updatedProject = updated, status = "Frame ${updated.frames.size} added", effects = effects)
    }

    fun advanceFrameOnEdge(): List<SessionEffect> {
        val (nextProject, appended) = project.advanceOrAppendEmptyFrame()
        if (appended) {
            frameHistory.ensureSize(project.frames.size)
            frameHistory.addFrame()
        }
        val updated = nextProject.copy(updatedAt = System.currentTimeMillis())
        val status = if (appended) {
            "Frame ${updated.frames.size} added"
        } else {
            "Frame ${updated.selectedFrame + 1}/${updated.frames.size}"
        }
        return publish(updatedProject = updated, status = status)
    }

    fun addFrameAt(insertIndex: Int): List<SessionEffect> {
        frameHistory.ensureSize(project.frames.size)
        val pos = insertIndex.coerceIn(0, project.frames.size)
        frameHistory.insertFrame(pos)
        val updated = project.insertFrameAt(pos, ProjectFrame())
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated, status = "Frame ${pos + 1} added")
    }

    fun selectFrame(index: Int, isPlaying: Boolean = false, playbackFrame: Int = -1): List<SessionEffect> {
        if (index !in project.frames.indices) return emptyList()
        if (index == project.selectedFrame && !isPlaying) return emptyList()
        val updated = project.copy(selectedFrame = index, updatedAt = System.currentTimeMillis())
        return if (isPlaying && index != playbackFrame) {
            publish(
                updatedProject = updated,
                status = "Playing frame ${index + 1}/${updated.frames.size}",
                effects = listOf(SessionEffect.JumpPlaybackFrame(index))
            )
        } else if (!isPlaying) {
            publish(updatedProject = updated, status = "Frame ${index + 1}/${updated.frames.size}")
        } else {
            publish(updatedProject = updated)
        }
    }

    fun deleteFrame(index: Int, isPlaying: Boolean = false): List<SessionEffect> {
        if (index !in project.frames.indices || project.frames.size <= 1) return emptyList()
        val nextFrames = project.frames.filterIndexed { i, _ -> i != index }
        val nextSelection = when {
            index < project.selectedFrame -> project.selectedFrame - 1
            index == project.selectedFrame -> (index - 1).coerceAtLeast(0)
            else -> project.selectedFrame
        }.coerceIn(0, nextFrames.lastIndex)
        frameHistory.deleteFrame(index)
        val updated = project.copy(
            frames = nextFrames,
            selectedFrame = nextSelection,
            updatedAt = System.currentTimeMillis()
        )
        val effects = if (isPlaying) {
            listOf(SessionEffect.RestartPlayback(updated.selectedFrame))
        } else {
            emptyList()
        }
        return publish(
            updatedProject = updated,
            status = "Frame deleted, ${nextFrames.size} frame(s) left",
            effects = effects
        )
    }

    fun copyFrame(index: Int): List<SessionEffect> {
        if (index !in project.frames.indices) return emptyList()
        clipboard = ClipboardPayload.Frame(project.frames[index].deepCopy())
        return publish(
            status = "Frame copied",
            effects = listOf(SessionEffect.ToastNotice("Frame copied"))
        )
    }

    fun copyLayer(layerIndex: Int): List<SessionEffect> {
        val layer = project.selectedFrameObj.layers.getOrNull(layerIndex) ?: return emptyList()
        clipboard = ClipboardPayload.Layer(layer.deepCopy())
        return publish(
            status = "Layer copied",
            effects = listOf(SessionEffect.ToastNotice("Layer copied"))
        )
    }

    fun pasteFrame(insertIndex: Int): List<SessionEffect> {
        val clip = (clipboard as? ClipboardPayload.Frame)?.frame ?: return emptyList()
        frameHistory.ensureSize(project.frames.size)
        val pos = insertIndex.coerceIn(0, project.frames.size)
        frameHistory.insertFrame(pos)
        val updated = project.insertFrameAt(pos, clip.deepCopy())
            .copy(updatedAt = System.currentTimeMillis())
        return publish(updatedProject = updated, status = "Frame pasted")
    }

    fun pasteLayerIntoActiveFrame(): List<SessionEffect> =
        pasteLayerIntoFrame(project.selectedFrame, status = "Layer pasted")

    fun pasteLayerIntoFrame(
        targetFrameIndex: Int,
        status: String = "Pasted as layer in frame ${targetFrameIndex + 1}"
    ): List<SessionEffect> {
        val clip = (clipboard as? ClipboardPayload.Layer)?.layer ?: return emptyList()
        if (targetFrameIndex !in project.frames.indices) return emptyList()
        frameHistory.ensureSize(project.frames.size)
        val updated = pasteLayerIntoFrame(project, clip, targetFrameIndex)
        return publish(updatedProject = updated, status = status)
    }

    fun pasteLayerAsNewFrame(insertIndex: Int): List<SessionEffect> {
        val clip = (clipboard as? ClipboardPayload.Layer)?.layer ?: return emptyList()
        frameHistory.ensureSize(project.frames.size)
        val pos = insertIndex.coerceIn(0, project.frames.size)
        frameHistory.insertFrame(pos)
        val updated = pasteLayerAsNewFrame(project, clip, pos)
        return publish(updatedProject = updated, status = "Pasted layer as new frame ${pos + 1}")
    }

    fun loadProject(loaded: MusicProject, status: String? = null): List<SessionEffect> {
        frameHistory.reset(loaded.frames.size)
        return publish(
            updatedProject = loaded,
            nextRow = selectedRow,
            status = status,
            effects = listOf(SessionEffect.SyncPlaybackBpm(loaded.bpm))
        )
    }

    fun importMidiAsLayers(result: MidiLayerImportResult): List<SessionEffect> {
        val nextFrames = project.frames.toMutableList()
        while (nextFrames.size < result.requiredFrameCount) {
            nextFrames.add(ProjectFrame())
        }
        frameHistory.ensureSize(nextFrames.size)
        for ((frameIdx, importedLayer) in result.layersByFrame) {
            val frame = nextFrames[frameIdx]
            val nextLayers = frame.layers + importedLayer.copy(name = "Layer ${frame.layers.size + 1}")
            val nextActive = if (frameIdx == project.selectedFrame) nextLayers.lastIndex else frame.safeActiveLayerIndex
            nextFrames[frameIdx] = ProjectFrame(layers = nextLayers, activeLayerIndex = nextActive)
        }
        val startFrameActiveInst = nextFrames[project.selectedFrame].activeLayer.instrument
        val updated = project.copy(
            frames = nextFrames,
            selectedInstrument = startFrameActiveInst,
            updatedAt = System.currentTimeMillis()
        )
        val msg = if (result.skippedNotes > 0) {
            "Imported MIDI layer: ${result.importedNotes} notes (${result.skippedNotes} out of range skipped)"
        } else {
            "Imported MIDI layer: ${result.importedNotes} notes across ${result.layersByFrame.size} frame(s)"
        }
        return publish(updatedProject = updated, status = msg)
    }
}
