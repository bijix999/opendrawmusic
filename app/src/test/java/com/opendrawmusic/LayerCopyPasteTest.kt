package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayerCopyPasteTest {

    private fun sampleLayer(id: String = "src-layer", instrument: String = "SF_MARIMBA", cell: Int = 42) =
        ProjectLayer(
            id = id,
            name = "Layer 1",
            instrument = instrument,
            strokes = listOf(
                ProjectStroke(
                    instrument = instrument,
                    tool = "TRUE_FREE_DRAW",
                    points = listOf(0.1f to 0.2f, 0.3f to 0.4f),
                    cells = listOf(cell)
                )
            ),
            visible = false
        )

    @Test
    fun `clipboard payload distinguishes Layer from Frame and deep-clones with fresh id`() {
        val original = sampleLayer()
        val payload = ClipboardPayload.Layer(original.deepCopy())
        val cloned1 = payload.layer.cloneForPaste("Layer 2")
        val cloned2 = payload.layer.cloneForPaste("Layer 3")

        assertNotEquals(original.id, cloned1.id)
        assertNotEquals(cloned1.id, cloned2.id)
        assertEquals("SF_MARIMBA", cloned1.instrument)
        assertEquals(false, cloned1.visible)
        assertEquals(listOf(42), cloned1.strokes.single().cells)
    }

    @Test
    fun `Mode A pasteLayerAsNewFrame inserts new frame with single cloned layer and selects it`() {
        val baseFrame = ProjectFrame(listOf(sampleLayer(id = "base", instrument = "SF_SOFT_KEY", cell = 5)))
        val project = MusicProject(frames = listOf(baseFrame), selectedFrame = 0)
        val copied = sampleLayer(id = "copied", instrument = "SF_TRUMPET", cell = 99)

        val updated = pasteLayerAsNewFrame(project, copied, insertIndex = 1)
        assertEquals(2, updated.frames.size)
        assertEquals(1, updated.selectedFrame)
        assertEquals(1, updated.frames[1].layers.size)
        assertEquals("Layer 1", updated.frames[1].layers[0].name)
        assertEquals("SF_TRUMPET", updated.frames[1].layers[0].instrument)
        assertEquals("SF_TRUMPET", updated.selectedInstrument)
        assertNotEquals("copied", updated.frames[1].layers[0].id)
        // Original frame remains untouched
        assertEquals(listOf(5), updated.frames[0].layers[0].strokes.single().cells)
    }

    @Test
    fun `Mode B pasteLayerIntoFrame appends cloned layer without overwriting existing layers`() {
        val existing = sampleLayer(id = "existing", instrument = "SF_SOFT_KEY", cell = 10)
        val project = MusicProject(frames = listOf(ProjectFrame(listOf(existing))), selectedFrame = 0)
        val copied = sampleLayer(id = "copied", instrument = "SF_BASS", cell = 77)

        val updated = pasteLayerIntoFrame(project, copied, targetFrameIndex = 0)
        val targetFrame = updated.frames[0]
        assertEquals(2, targetFrame.layers.size)
        assertEquals(1, targetFrame.safeActiveLayerIndex)
        assertEquals("Layer 2", targetFrame.layers[1].name)
        assertEquals("SF_BASS", targetFrame.layers[1].instrument)
        assertEquals("SF_BASS", updated.selectedInstrument)
        assertTrue(targetFrame.layers[0].strokes.single().cells == listOf(10))
        assertTrue(targetFrame.layers[1].strokes.single().cells == listOf(77))
    }
}
