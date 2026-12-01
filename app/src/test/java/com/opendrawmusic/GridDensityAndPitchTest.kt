package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class GridDensityAndPitchTest {

    @Test
    fun defaultProjectUses32ColumnsAnd48Rows() {
        val project = MusicProject()
        assertEquals(32, DEFAULT_STEPS)
        assertEquals(48, PITCH_LINES)
        assertEquals(32, project.steps)
        assertEquals(48, project.rows)
    }

    @Test
    fun midiForLine48CentersLegacy36AndExtendsTopAndBottom() {
        // Middle zone: lines 7..42 must match legacy 36-line lines 1..36 identically across all scales & keys.
        musicalScales.forEach { scale ->
            musicalKeys.forEach { (_, root) ->
                (1..36).forEach { legacyLine ->
                    assertEquals(
                        "scale=${scale.id} root=$root legacyLine=$legacyLine",
                        midiForLine(legacyLine, root, scale.id, LEGACY_PITCH_LINES),
                        midiForLine(legacyLine + 6, root, scale.id, 48)
                    )
                }
            }
        }

        // Top 6 lines (C Pentatonic, root 48): C7(96), D7(98), E7(100), G7(103), A7(105), C8(108)
        assertEquals(108, midiForLine(1, 48, "PENTATONIC", 48))
        assertEquals(105, midiForLine(2, 48, "PENTATONIC", 48))
        assertEquals(103, midiForLine(3, 48, "PENTATONIC", 48))
        assertEquals(100, midiForLine(4, 48, "PENTATONIC", 48))
        assertEquals(98, midiForLine(5, 48, "PENTATONIC", 48))
        assertEquals(96, midiForLine(6, 48, "PENTATONIC", 48))

        // Bottom 6 lines (C Pentatonic, root 48): A2(45), G2(43), E2(40), D2(38), C2(36), A1(33)
        assertEquals(45, midiForLine(43, 48, "PENTATONIC", 48))
        assertEquals(43, midiForLine(44, 48, "PENTATONIC", 48))
        assertEquals(40, midiForLine(45, 48, "PENTATONIC", 48))
        assertEquals(38, midiForLine(46, 48, "PENTATONIC", 48))
        assertEquals(36, midiForLine(47, 48, "PENTATONIC", 48))
        assertEquals(33, midiForLine(48, 48, "PENTATONIC", 48))
    }

    @Test
    fun midiForLine48IsMonotonicallyDecreasingFromTopToBottomAndInMidiRange() {
        musicalScales.forEach { scale ->
            musicalKeys.forEach { (_, root) ->
                val pitches = (1..48).map { midiForLine(it, root, scale.id, 48)!! }
                assertTrue("All pitches in 0..127", pitches.all { it in 0..127 })
                for (i in 0 until pitches.lastIndex) {
                    assertTrue(
                        "Non-increasing pitch at scale=${scale.id} root=$root line=${i + 1}: ${pitches[i]} -> ${pitches[i + 1]}",
                        pitches[i] >= pitches[i + 1]
                    )
                }
            }
        }
    }

    @Test
    fun fromJsonRoundTrips32x48AndPreserves24x36() {
        val modern = MusicProject(title = "32x48")
        val reloadedModern = MusicProject.fromJson(modern.toJson())
        assertEquals(32, reloadedModern.steps)
        assertEquals(48, reloadedModern.rows)

        val oldV2 = MusicProject(title = "old24x36", steps = 24, rows = 36)
        val reloadedOldV2 = MusicProject.fromJson(oldV2.toJson())
        assertEquals(24, reloadedOldV2.steps)
        assertEquals(36, reloadedOldV2.rows)
    }

    @Test
    fun legacyTopLevelProjectKeeps24StepsAnd36Rows() {
        val legacyJson = JSONObject()
            .put("title", "legacy")
            .put("steps", 24)
            .put("rows", 36)
            .put("strokes", org.json.JSONArray())
            .toString()

        val reloaded = MusicProject.fromJson(legacyJson)
        assertEquals(24, reloaded.steps)
        assertEquals(36, reloaded.rows)
        assertEquals(1, reloaded.frames.size)
    }

    @Test
    fun starterProjectsUse32ColumnsAnd48Rows() {
        starterProjects().forEach { project ->
            assertEquals(32, project.steps)
            assertEquals(48, project.rows)
        }
    }

    @Test
    fun squareCellSizeUsesCanvasWidthDividedBySteps() {
        assertEquals(10f, squareCellSize(320f, 32), 0.001f)
        assertEquals(15f, squareCellSize(360f, 24), 0.001f)
    }

    @Test
    fun verticalScrollOffsetClampsAndHitTestUsesOffset() {
        assertEquals(0f, clampedVerticalScrollOffset(-20f, 480f, 300f), 0.001f)
        assertEquals(180f, clampedVerticalScrollOffset(999f, 480f, 300f), 0.001f)
        assertEquals(90f, clampedVerticalScrollOffset(90f, 480f, 300f), 0.001f)

        assertEquals(6, hitTestGridRow(viewportY = 20f, verticalScrollOffsetPx = 100f, cellSizePx = 20f, rows = 48))
        assertEquals(47, hitTestGridRow(viewportY = 1000f, verticalScrollOffsetPx = 100f, cellSizePx = 20f, rows = 48))
    }

    @Test
    fun gridNoteHitUsesScrolledViewportPositionAndActivePitchMapping() {
        val hit = gridNoteAtViewportY(
            viewportY = 20f,
            verticalScrollOffsetPx = 100f,
            cellSizePx = 20f,
            rows = 48,
            rootMidi = 48,
            scaleId = "PENTATONIC"
        )

        assertEquals(6, hit.row)
        assertEquals(93, hit.midiNote)
    }

    @Test
    fun gridNoteHitUsesScrollOffsetForModernAndLegacyGrids() {
        val modernHit = gridNoteAtViewportY(
            viewportY = 5f,
            verticalScrollOffsetPx = 95f,
            cellSizePx = 20f,
            rows = 48,
            rootMidi = 48,
            scaleId = "PENTATONIC"
        )
        val legacyHit = gridNoteAtViewportY(
            viewportY = 5f,
            verticalScrollOffsetPx = 75f,
            cellSizePx = 10f,
            rows = 36,
            rootMidi = 48,
            scaleId = "PENTATONIC"
        )

        assertEquals(5, modernHit.row)
        assertEquals(96, modernHit.midiNote)
        assertEquals(8, legacyHit.row)
        assertEquals(79, legacyHit.midiNote)
    }

    @Test
    fun drawRowPreviewTrackerDeduplicatesAndInterpolatesAtMostEightRowsPerEvent() {
        val tracker = DrawRowPreviewTracker()

        assertEquals(listOf(6), tracker.rowsToTrigger(6, rows = 48))
        assertTrue(tracker.rowsToTrigger(6, rows = 48).isEmpty())
        assertEquals((7..14).toList(), tracker.rowsToTrigger(20, rows = 48))
        assertEquals(14, tracker.lastTriggeredRow)
        assertEquals((15..20).toList(), tracker.rowsToTrigger(20, rows = 48))
        assertEquals((19 downTo 15).toList(), tracker.rowsToTrigger(15, rows = 48))
        assertTrue(tracker.rowsToTrigger(48, rows = 48).isEmpty())
    }

    @Test
    fun drawRowPreviewIsDisabledForEraserPlaybackAndTwoFingerPan() {
        assertTrue(canActivateDrawRowPreview("BRUSH", isPlaying = false, isTwoFingerPan = false))
        assertFalse(canActivateDrawRowPreview("ERASER", isPlaying = false, isTwoFingerPan = false))
        assertFalse(canActivateDrawRowPreview("BRUSH", isPlaying = true, isTwoFingerPan = false))
        assertFalse(canActivateDrawRowPreview("BRUSH", isPlaying = false, isTwoFingerPan = true))
        assertFalse(canActivateDrawRowPreview("BRUSH", isPlaying = false, isTwoFingerPan = false, isScrollbarDrag = true))
        assertFalse(canActivateDrawRowPreview("BRUSH", isPlaying = false, isTwoFingerPan = false, isMouseWheelScroll = true))
    }
}
