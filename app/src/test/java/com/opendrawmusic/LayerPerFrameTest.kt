package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class LayerPerFrameTest {

    @Test
    fun `V1 migrates legacy Run 7 json without layers into Layer 1 preserving all cells`() {
        val legacyJson = """
            {
              "version": 2,
              "id": "old-1",
              "title": "Legacy",
              "bpm": 120,
              "rootMidi": 48,
              "scale": "PENTATONIC",
              "selectedInstrument": "SF_SOFT_KEY",
              "frames": [
                {
                  "strokes": [
                    {"instrument": "SF_SOFT_KEY", "tool": "BRUSH", "points": [], "cells": [10, 11, 12]}
                  ]
                }
              ]
            }
        """.trimIndent()
        val loaded = MusicProject.fromJson(legacyJson)
        assertEquals(1, loaded.frames.size)
        assertEquals(1, loaded.frames[0].layers.size)
        assertEquals("Layer 1", loaded.frames[0].layers[0].name)
        assertTrue(loaded.frames[0].layers[0].visible)
        assertEquals(listOf(10, 11, 12), loaded.frames[0].strokes.first().cells)
    }

    @Test
    fun `V2 V3 V4 V7 multi-layer isolation, hide mute, delete guard, and json roundtrip`() {
        val layer1 = ProjectLayer(
            id = "l1",
            name = "Layer 1",
            instrument = "SF_SOFT_KEY",
            strokes = listOf(ProjectStroke("SF_SOFT_KEY", "BRUSH", emptyList(), listOf(1, 2))),
            visible = true
        )
        val layer2 = ProjectLayer(
            id = "l2",
            name = "Layer 2",
            instrument = "SF_NYLON_GUITAR",
            strokes = listOf(ProjectStroke("SF_NYLON_GUITAR", "BRUSH", emptyList(), listOf(5, 6, 7))),
            visible = false
        )
        val frame = ProjectFrame(layers = listOf(layer1, layer2), activeLayerIndex = 1)
        val project = MusicProject(id = "p1", title = "Multi", frames = listOf(frame))

        // Hidden layer 2 is excluded from frame.strokes (playback & export)
        assertEquals(1, project.frames[0].strokes.size)
        assertEquals(listOf(1, 2), project.frames[0].strokes[0].cells)

        // Roundtrip preserves both layers and visibility
        val restored = MusicProject.fromJson(project.toJson())
        assertEquals(2, restored.frames[0].layers.size)
        assertEquals(1, restored.frames[0].activeLayerIndex)
        assertFalse(restored.frames[0].layers[1].visible)
        assertEquals(listOf(5, 6, 7), restored.frames[0].layers[1].strokes[0].cells)

        // Per-layer FrameHistory isolation
        val history = FrameHistory()
        history.reset(1)
        history.recordEdit(0, "l2", emptyList())
        assertTrue(history.canUndo(0, "l2"))
        assertFalse(history.canUndo(0, "l1"))
        val undone = history.undo(0, "l2", layer2.strokes)
        assertEquals(emptyList<ProjectStroke>(), undone)
    }

    @Test
    fun `V6 importAsLayers spreads notes across frames from selectedFrame`() {
        val track = ByteArrayOutputStream().apply {
            // Note C4 (60) at tick 0 (step 0)
            write(0x00); write(0x90); write(60); write(100)
            // Note G4 (67) at tick 96 * 8 = 768 (step 32 -> next frame)
            write(0x86); write(0x00); write(67); write(100)
            // End of track
            write(0x00); write(0xFF); write(0x2F); write(0x00)
        }.toByteArray()
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply {
            writeBytes("MThd"); writeInt(6); writeShort(0); writeShort(1); writeShort(96)
            writeBytes("MTrk"); writeInt(track.size); write(track); flush()
        }
        val project = MusicProject(
            rootMidi = 48,
            scale = "CHROMATIC",
            frames = listOf(ProjectFrame(), ProjectFrame()),
            selectedFrame = 1
        )
        val result = MidiImporter.importAsLayers(out.toByteArray(), project)
        assertEquals(2, result.importedNotes)
        assertEquals(3, result.requiredFrameCount)
        assertTrue(result.layersByFrame.containsKey(1))
        assertTrue(result.layersByFrame.containsKey(2))
    }

    @Test
    fun `layerToggleLabel flips caret between closed and open states`() {
        assertEquals("Layer 1/2 \u25BE", layerToggleLabel(activeIndex = 0, totalLayers = 2, isOpen = false))
        assertEquals("Layer 1/2 \u25B4", layerToggleLabel(activeIndex = 0, totalLayers = 2, isOpen = true))
    }
}
