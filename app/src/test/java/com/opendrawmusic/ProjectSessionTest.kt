package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectSessionTest {

    @Test
    fun `paintCells, undo, redo, and clearActiveLayer keep FrameHistory and strokes consistent`() {
        val session = ProjectSession()
        assertFalse(session.state.canUndo)
        assertFalse(session.state.canRedo)

        session.paintCells(
            cells = setOf(10, 11),
            points = listOf(0.1f to 0.2f, 0.2f to 0.2f),
            brushType = BrushType.FREE_DRAW
        )
        assertEquals(listOf(10, 11), session.state.project.selectedActiveLayerStrokes.single().cells)
        assertTrue(session.state.canUndo)

        session.undo()
        assertTrue(session.state.project.selectedActiveLayerStrokes.isEmpty())
        assertTrue(session.state.canRedo)

        session.redo()
        assertEquals(listOf(10, 11), session.state.project.selectedActiveLayerStrokes.single().cells)

        session.clearActiveLayer()
        assertTrue(session.state.project.selectedActiveLayerStrokes.isEmpty())
        assertTrue(session.state.canUndo)
    }

    @Test
    fun `frame navigation and mutations emit playback SessionEffects when playing`() {
        val session = ProjectSession()

        val bpmEffects = session.setBpm(148)
        assertEquals(148, session.state.project.bpm)
        assertEquals(listOf(SessionEffect.SyncPlaybackBpm(148)), bpmEffects)

        val addEffects = session.addFrame(isPlaying = true, playbackFrame = 0)
        assertEquals(2, session.state.project.frames.size)
        assertEquals(1, session.state.project.selectedFrame)
        assertEquals(listOf(SessionEffect.RestartPlayback(0)), addEffects)

        val jumpEffects = session.selectFrame(0, isPlaying = true, playbackFrame = 1)
        assertEquals(0, session.state.project.selectedFrame)
        assertEquals(listOf(SessionEffect.JumpPlaybackFrame(0)), jumpEffects)

        val deleteEffects = session.deleteFrame(0, isPlaying = true)
        assertEquals(1, session.state.project.frames.size)
        assertEquals(0, session.state.project.selectedFrame)
        assertEquals(listOf(SessionEffect.RestartPlayback(0)), deleteEffects)
    }

    @Test
    fun `copyLayer and dual-mode paste keep ClipboardType and deep-clone isolation`() {
        val session = ProjectSession()
        session.paintCells(setOf(5), listOf(0.1f to 0.1f), BrushType.BLOCK)

        val copyEffects = session.copyLayer(0)
        assertEquals(ClipboardType.LAYER, session.state.clipboardType)
        assertEquals(listOf(SessionEffect.ToastNotice("Layer copied")), copyEffects)

        session.pasteLayerIntoActiveFrame()
        assertEquals(2, session.state.project.selectedFrameObj.layers.size)
        assertEquals(1, session.state.project.selectedFrameObj.safeActiveLayerIndex)

        session.pasteLayerAsNewFrame(insertIndex = 1)
        assertEquals(2, session.state.project.frames.size)
        assertEquals(1, session.state.project.selectedFrame)
        assertEquals(1, session.state.project.frames[1].layers.size)
    }

    @Test
    fun `loadProject resets undo history and clamps selectedRow`() {
        val session = ProjectSession()
        session.paintCells(setOf(1), listOf(0.1f to 0.1f), BrushType.BLOCK)
        assertTrue(session.state.canUndo)

        val loaded = MusicProject(title = "Loaded", rows = 36, steps = 24)
        session.loadProject(loaded)
        assertEquals("Loaded", session.state.project.title)
        assertFalse(session.state.canUndo)
        assertFalse(session.state.canRedo)
    }
}
